package com.niteowltv.player

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import okio.ByteString.Companion.encodeUtf8
import kotlinx.coroutines.*

/** Local, provider-scoped positive evidence. Never store URLs or account credentials.
 * One recent outcome per event. An explicit choice is independent of the learned rank. */
internal class BroadcastMemory(context:Context,source:Source){
    private val prefs=context.getSharedPreferences("broadcast-memory-v1",0)
    // Day-only choices may be unlisted. Keep them out of the Director and the
    // other players' strict history until independently matched.
    private val dayPrefs by lazy {context.getSharedPreferences("day-broadcast-memory-v1",0)}
    private val provider=sourceKey(source)
    private fun id(text:String)=text.encodeUtf8().sha256().hex()
    private fun token(g:Match)=id(listOf(provider,g.league,g.id,g.start.toString()).joinToString("\u0000"))
    private fun category(s:Station)=id(SportsEvidence.text(s.group))
    private fun channel(s:Station)=id(s.key+"\u0000"+s.group+"\u0000"+s.name)
    private fun pattern(g:Match,s:Station):String{
        var text=" "+SportsEvidence.text(s.name)+" "
        for(team in listOf(g.first,g.second))for(label in listOf(team.name,team.short)){
            if(label.isNotBlank())text=text.replace(" "+SportsEvidence.text(label)+" "," team ")
        }
        return id(numbers.replace(text.trim(),"#"))
    }
    private fun network(g:Match,s:Station)=g.networks.asSequence().filter{it.isNotBlank()}
        .map{SportsEvidence.text(it)}.filter{it.length>=2}
        .map{id(it+"|"+s.key)}.toSet()
    private fun record(key:String,store:SharedPreferences=prefs)=
        runCatching{store.getString(key,null)?.let{JSONObject(it)}}.getOrNull()
    private fun teams(g:Match):String{
        fun side(s:Side)=s.teamId.ifBlank{GameBroadcasts.normal(s.name).trim()}
        val title=if(g.second.name.isBlank())GameBroadcasts.normal(g.eventTitle) else ""
        return id(side(g.first)+"\u0000"+side(g.second)+"\u0000"+title)
    }
    fun save(g:Match,s:Station,channels:List<Station>,manual:Boolean,now:Long)=
        write(prefs,g,s,channels,manual,now)
    private fun write(store:SharedPreferences,g:Match,s:Station,channels:List<Station>,manual:Boolean,now:Long)=synchronized(lock){
        val key=token(g)
        val old=record(key,store)
        if(store!==prefs && (old?.optLong("at")?:0L)>now)return@synchronized
        val row=JSONObject().put("p",provider).put("at",now).put("league",g.league)
            .put("sport",Scoreboards.sport(g.league)).put("group",category(s)).put("pattern",pattern(g,s))
            .put("network",network(g,s).joinToString(","))
        if(manual){
            row.put("chosen",channel(s)).put("slot",channels.indexOfFirst{it.key==s.key})
            if(store!==prefs)row.put("teams",teams(g)).put("station",s.key)
        }else if(old?.has("chosen")==true){
            row.put("chosen",old.optString("chosen")).put("slot",old.optInt("slot",-1))
        }
        val edit=store.edit()
        val older=store.all.keys.filter{it!=key}.map{it to (record(it,store)?.optLong("at")?:0L)}.sortedByDescending{it.second}
        older.forEachIndexed{i,(k,ts)->if(i>=63 || now-ts>RETENTION)edit.remove(k)}
        edit.putString(key,row.toString()).apply()
    }

    /** Called only after the explicitly selected station delivers working video. */
    fun saveDay(g:Match,s:Station,channels:List<Station>,guide:Map<String,List<Show>>,now:Long){
        if(g.id.isBlank() || !(GameFinish.selectable(g,now) || g.canBrowseEarly(now)) || dayConflict(g,s,guide,now) || s !in channels)return
        write(dayPrefs,g,s,channels,true,now)
        if(EventCoverage.games(g,listOf(s),guide,now,true).any{it.current})save(g,s,channels,true,now)
    }

    fun dayFirst(g:Match,channels:List<Station>,guide:Map<String,List<Show>>,now:Long)=
        dayChoice(g,channels,guide,now,false)
    fun dayChoice(g:Match,channels:List<Station>,guide:Map<String,List<Show>>,now:Long,manualOnly:Boolean=true):Broadcast?{
        if(!GameFinish.selectable(g,now))return null
        val key=token(g)
        val manual=record(key,dayPrefs)
        if(manualOnly && manual==null)return null
        val row=manual?:record(key)?:return null
        val selected=row.optString("chosen")
        if(selected.isEmpty() || row.optString("p")!=provider || now-row.optLong("at") !in 0..RETENTION)return null
        if(manual!=null && row.optString("teams")!=teams(g))return null
        // Reordering never transfers a choice to the new owner of the old slot.
        val digest=row.optString("station")
        fun matches(s:Station)=(digest.isEmpty() || s.key==digest) && channel(s)==selected
        val station=channels.getOrNull(row.optInt("slot",-1))?.takeIf(::matches)
            ?:channels.firstOrNull(::matches)?:return null
        if(dayConflict(g,station,guide,now))return null
        // M08.4.3 records carry no participant fingerprint. Retain their strict
        // revalidation rule, including when the provider moved the channel.
        if(manual==null)return EventCoverage.games(g,listOf(station),guide,now,true).firstOrNull{it.current}
        return EventCoverage.option(station,null,DAY_CHOICE)
    }
    // Revalidate the saved slot first. A provider reorder falls back to the normal
    // shared index. No channel name, category or memory can establish event identity.
    fun first(g:Match,channels:List<Station>,guide:Map<String,List<Show>>,now:Long):Broadcast?{
        val row=record(token(g))?:return null
        val saved=row.optString("chosen")
        if(saved.isEmpty() || now-row.optLong("at") !in 0..RETENTION)return null
        val station=channels.getOrNull(row.optInt("slot",-1))?:return null
        if(channel(station)!=saved)return null
        return EventCoverage.games(g,listOf(station),guide,now,true).firstOrNull{it.current}
    }
    fun rank(g:Match,matched:List<Broadcast>,now:Long,preferChoice:Boolean)=
        ordered(g,matched,now,preferChoice,false)
    // Only reorder candidates independently identified for this new event.
    fun dayRank(g:Match,matched:List<Broadcast>,now:Long)=ordered(g,matched,now,false,true)
    private fun ordered(g:Match,matched:List<Broadcast>,now:Long,preferChoice:Boolean,day:Boolean):List<Broadcast>{
        if(matched.size<2)return matched
        val event=token(g)
        val saved=if(preferChoice)record(event)?.takeIf{now-it.optLong("at") in 0..RETENTION}?.optString("chosen") else null
        val sport=Scoreboards.sport(g.league)
        val keys=if(day)prefs.all.keys+dayPrefs.all.keys else prefs.all.keys
        val prior=keys.asSequence().filter{it!=event}.mapNotNull{key->
            if(day)record(key,dayPrefs)?:record(key) else record(key)
        }
            .filter{it.optString("p")==provider && it.optString("sport")==sport && it.optString("league")==g.league &&
                now-it.optLong("at") in 0..RETENTION}.toList()
        if(prior.isEmpty() && saved.isNullOrEmpty())return matched
        val points=matched.associateWith{b->
            val s=b.station
            val name=pattern(g,s);val group=category(s);val nets=network(g,s)
            prior.sumOf{r->
                val same=if(s.group.isNotBlank() && group==r.optString("group"))1 else 0
                same+(if(name==r.optString("pattern"))2 else 0)+
                    (if(nets.isNotEmpty() && r.optString("network").split(',').any{it in nets})3 else 0)
            }
        }
        // A stable sort leaves the tuner and Guardian ordering intact on ties.
        val ranked=EventPriority.day(matched.sortedByDescending{points[it]?:0},g.league)
        val exact=ranked.find{it.current && !saved.isNullOrEmpty() && channel(it.station)==saved}?:return ranked
        return listOf(exact)+ranked.filterNot{it===exact}
    }
    companion object{
        const val DAY_CHOICE="Previously played"
        private val pairing=Regex("""(?i)(?:\s+(?:vs\.?|v\.?|versus|at)\s+|(?<=[\p{L}\d])\s*@\s*)(?=\p{L})""")
        private val pairCodes=Regex("""\b[A-Z]{2,4}[-–—][A-Z]{2,4}\b""")
        private val nonGame=Regex("""(?i)\b(?:replay|rerun|recap|highlights?|encore|rebroadcast|off air|offline|no signal|test pattern)\b""")
        private val leagues=Regex("""\b(?:nfl|nba|wnba|nhl|mlb|ufc|mls|ncaa|ncaaf|ncaab|cfl|ufl|f1|nascar|indycar|atp|wta|pga|lpga)\b""")
        // A blank or generic guide gives no contrary evidence. This test affects
        // automatic recall only. Manual browsing never requires a positive EPG hit.
        fun dayConflict(g:Match,s:Station,guide:Map<String,List<Show>>,now:Long):Boolean{
            if(s.url.isBlank() || SportsEvidence.blockedEventStation(s))return true
            val show=GuideWindow.program(guide[s.key].orEmpty(),now)
            if(show!=null && SportsEvidence.blockedShow(show))return true
            val expected=SportsEvidence.text(g.league).substringBefore(' ')
            fun otherLeague(label:String):Boolean{
                val code=leagues.find(SportsEvidence.text(label))?.value?:return false
                if(code.startsWith("ncaa") && expected.startsWith("ncaa")){
                    return code=="ncaaf" && Scoreboards.sport(g.league)=="Basketball" ||
                        code=="ncaab" && Scoreboards.sport(g.league)=="Football"
                }
                return leagues.matches(expected) && code!=expected
            }
            fun otherGame(label:String):Boolean{
                if(label.isBlank() || g.second.name.isBlank())return false
                return (pairing.containsMatchIn(label) || pairCodes.matches(label.trim())) &&
                    !g.teams().opposed(label)
            }
            if(nonGame.containsMatchIn(s.name) || otherGame(s.name) || otherGame(s.guideName))return true
            if(show==null)return false
            return nonGame.containsMatchIn(show.title) || otherLeague(show.title) || otherLeague(show.category) ||
                otherGame(show.title) || !g.teams().both(show.title) && otherGame(show.description)
        }

        private const val RETENTION=30L*24*3600000
        private val numbers=Regex("[0-9]+")
        private val lock=Any()
    }
}

internal fun PlayerActivity.tunerMemory():BroadcastMemory?=
    sources.getOrNull(active)?.let{BroadcastMemory(applicationContext,it)}

internal fun PlayerActivity.learnFeed(g:Match,station:Station,manual:Boolean){
    val provider=sources.getOrNull(active)?:return
    val pool=lineup.channels
    val app=applicationContext
    val guide=shows
    val now=System.currentTimeMillis()
    scope.launch(Dispatchers.IO){
        if(EventCoverage.matching(g,listOf(station),guide,now,true,true).any{it.current})
            BroadcastMemory(app,provider).save(g,station,pool,manual,now)
    }
}

internal fun PlayerActivity.learnDayFeed(g:Match,station:Station){
    val provider=sources.getOrNull(active)?:return
    val pool=lineup.channels
    val app=applicationContext
    val guide=shows
    val now=System.currentTimeMillis()
    scope.launch(Dispatchers.IO){
        BroadcastMemory(app,provider).saveDay(g,station,pool,guide,now)
    }
}
