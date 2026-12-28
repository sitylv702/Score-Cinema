package com.niteowltv.player

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Legacy Director pins were application-wide. Elite's old names belong to one viewer.
 * Keep unresolved names removable, without guessing a league or dropping a choice. */
internal class SportsFollows(c:Context, val viewer:String?) {
    private val prefs=c.getSharedPreferences("elite-follows",0)
    private val director=c.getSharedPreferences("player",0)
    // On Demand creates "primary" for the same user previously called "local".
    // Merge only that pair and retire the old keys atomically, so unfollow sticks.
    private val owner=when(viewer){"local"->"primary";null->"guest";else->viewer}
    init {
        if(owner=="primary")synchronized(prefs){
            val edit=prefs.edit()
            var changed=false
            for(type in listOf("clubs","teams","leagues")){
                if(!prefs.contains("$type-local"))continue
                val prior=prefs.getStringSet("$type-local",emptySet()).orEmpty()
                edit.putStringSet("$type-primary",read(type)+prior).remove("$type-local")
                changed=true
            }
            if(changed)edit.apply()
        }
    }
    private fun read(type:String)=prefs.getStringSet("$type-$owner",emptySet()).orEmpty().toSet()
    private val original get()=director.getStringSet("director-teams",emptySet()).orEmpty().toSet()
    private val stored get()=original+read("clubs")
    private fun id(key:String)=director.getString("director-id-"+key,null).orEmpty().trim()
    val clubs get()=stored.filter{'|' in it}.mapTo(linkedSetOf(),::canonicalKey)
    val legacy get()=read("teams")+original.filterNot{'|' in it}
    val leagues get()=read("leagues").mapTo(linkedSetOf(),::leagueId)
    fun summary():Selections{
        val records=stored.filter{'|' in it}
        return Selections(records.mapTo(linkedSetOf(),::canonicalKey),legacy,leagues,
            records.mapNotNull{key->id(key).takeIf{it.isNotEmpty()}?.let{canonicalKey(key) to it}}.toMap())
    }
    fun saveLeagues(values:Set<String>){
        prefs.edit().putStringSet("leagues-$owner",values.filter{it.isNotBlank()}.mapTo(linkedSetOf(),::leagueId)).apply()
    }
    fun removeName(name:String){
        prefs.edit().putStringSet("teams-$owner",read("teams")-name).apply()
        if(name in original)director.edit().putStringSet("director-teams",original-name).apply()
    }
    fun team(league:String,side:Side,follow:Boolean) {
        val l=leagueId(league)
        val key=DirectorRules.teamKey(l,side)
        val old=original
        val edit=director.edit()
        val matches=stored.filterTo(mutableSetOf()){k->
            val raw=k.substringAfter('|')
            ('|' !in k || leagueId(k.substringBefore('|'))==l) &&
                (sameName(raw,side) || side.teamId.isNotBlank() && id(k)==side.teamId)
        }
        if(follow){
            edit.putString("director-name-"+key,side.name)
            val providerId=side.teamId.ifBlank{matches.firstNotNullOfOrNull{id(it).takeIf(String::isNotBlank)}.orEmpty()}
            if(providerId.isNotBlank())edit.putString("director-id-"+key,providerId)
        }
        if(!follow && matches.any{it in old})edit.putStringSet("director-teams",old-matches)
        val chosen=read("clubs")-matches
        edit.apply()
        prefs.edit().putStringSet("clubs-$owner",if(follow)chosen+key else chosen)
            .putStringSet("teams-$owner",read("teams").filterNot{sameName(it,side)}.toSet()).apply()
    }
    fun saved(league:String)=stored.filter{'|' in it && leagueId(it.substringBefore('|'))==leagueId(league)}.map{key->
        Side(director.getString("director-name-"+key,null)?:key.substringAfter('|'),"",teamId=id(key))
    }.distinctBy{it.teamId.ifBlank{nameId(it.name)}}
    data class Selections(val keys:Set<String>,val names:Set<String>,val leagues:Set<String>,val ids:Map<String,String> = emptyMap()){
        private val raw=names.map(::nameId).toSet()
        private val teams=keys.groupBy{leagueId(it.substringBefore('|'))}.mapValues{(_,teamKeys)->
            teamKeys.mapTo(hashSetOf()){nameId(it.substringAfter('|'))}
        }
        private val providerIds=ids.mapTo(hashSetOf()){leagueId(it.key.substringBefore('|'))+"|"+it.value}
        val count=teams.values.sumOf{it.size}+raw.count{n->teams.values.none{n in it}}
        fun mayHaveTeam(l:String)=raw.isNotEmpty() || leagueId(l) in teams
        fun has(l:String,t:Side):Boolean{
            if(keys.isEmpty() && raw.isEmpty())return false
            val league=leagueId(l)
            if(t.teamId.isNotBlank() && ("$league|"+t.teamId.trim()) in providerIds)return true
            val scoped=teams[league].orEmpty()
            if(scoped.isEmpty() && raw.isEmpty())return false
            val full=nameId(t.name)
            if(full in scoped || full in raw)return true
            return t.aliases.any{it.contains(' ') && nameId(it) in scoped}
        }
        fun team(e:HomeEvent)=e.game?.let{has(it.league,it.first)||has(it.league,it.second)}==true
        private val savedLeagues=leagues.mapTo(linkedSetOf(),::leagueId)
        private val groups=savedLeagues.filter{it in aggregate}
        fun favoriteLeague(l:String):Boolean{
            val id=leagueId(l)
            return id in savedLeagues || groups.any{ScheduleSports.includes(it,id)}
        }
        fun follows(e:HomeEvent)=favoriteLeague(e.league) || team(e)
        fun accepts(choice:String,e:HomeEvent)=when(choice){
            ALL,""->true
            EliteLeagueMenu.LEAGUES->favoriteLeague(e.league)
            EliteLeagueMenu.TEAMS->team(e)
            else->ScheduleSports.includes(choice,leagueId(e.league))
        }
        fun missing(choice:String)=when{
            choice==EliteLeagueMenu.LEAGUES && leagues.isEmpty()->"No favorite leagues selected"
            choice==EliteLeagueMenu.TEAMS && count==0->"No favorite teams selected"
            else->null
        }
        // Evaluate team identity once per event, including for large all-league slates.
        // Stable ordering within each priority preserves the provider order on tied starts.
        fun rank(rows:List<HomeEvent>):List<HomeEvent>{
            if(rows.size<2)return rows.toList()
            val groups=rows.groupBy { event ->
                val phase=if(event.live)0 else if(event.phase==2)2 else 1
                phase*4 + (if(team(event))0 else 2) + (if(favoriteLeague(event.league))0 else 1)
            }
            return groups.keys.sorted().flatMapTo(ArrayList(rows.size)){key->groups.getValue(key).sortedBy{it.start}}
        }
        fun filter(rows:List<HomeEvent>,shortcut:String,now:Long=System.currentTimeMillis())=rank(rows.filter{
            it.listed(now) &&
                when(shortcut){FOLLOW->follows(it);else->accepts(shortcut,it)}
        })
        fun matches(l:String,teams:List<Side>,query:String,only:Boolean):List<Side>{
            val needle=query.trim()
            return teams.filter{(!only || has(l,it)) && (it.name.contains(needle,true)||it.short.contains(needle,true))}
        }
    }
    companion object{
        const val ALL="All Leagues"
        const val FOLLOW="Following"
        private val aggregate=setOf("NCAA","NCAA Basketball","Soccer","Boxing","UFC / MMA","College Sports")
        private val spaces=Regex("""[\s\u00a0]+""")
        private val aliases by lazy{

            buildMap{
                for((l,path) in Scoreboards.feeds){
                    put(l.lowercase(Locale.ROOT),l);put(path,l);put(path.substringAfter('/'),l)
                    put(LeagueDirectory.label(l).lowercase(Locale.ROOT),l)
                }
                put("ncaaf","NCAA Football");put("ncaam","NCAA Men");put("ncaaw","NCAA Women")
                put("epl","Premier League");put("national football league","NFL")
                put("national basketball association","NBA");put("national hockey league","NHL")
                put("major league baseball","MLB")
                for(label in aggregate)put(label.lowercase(Locale.ROOT),label)
                put("cfb","NCAA Football");put("ncaab","NCAA Basketball")
                put("college basketball","NCAA Basketball")
                put("ncaa men's basketball","NCAA Men");put("ncaa women's basketball","NCAA Women")
                put("mens college basketball","NCAA Men");put("womens college basketball","NCAA Women")
            }
        }
        fun leagueId(l:String):String{
            if(l in Scoreboards.feeds)return l
            val id=l.trim().lowercase(Locale.ROOT).replace(spaces," ").removePrefix("league:").trim()
                .substringBefore('?').trimEnd('/').removeSuffix("/scoreboard").substringAfter("/sports/").trimStart('/')
            return aliases[id]?:l.trim()
        }
        private val punctuation=Regex("[^\\p{L}\\p{N}]+")
        private fun nameId(s:String)=s.lowercase(Locale.ROOT).replace(punctuation,"")
        private fun sameName(n:String,s:Side)=nameId(n)==nameId(s.name) ||
            s.aliases.any{it.contains(' ') && nameId(it)==nameId(n)}
        private fun canonicalKey(k:String)=leagueId(k.substringBefore('|'))+"|"+k.substringAfter('|').trim().lowercase(Locale.ROOT)
        fun viewer(c:Context):String?=runCatching{
            when{
                FamilyRestrictions(c).enabled->null
                !c.getDatabasePath("ondemand-niteowl.db").exists()->"local"
                else->(c.applicationContext as? CinemaSource)?.homeViewer()
            }
        }.getOrNull()
    }
}

internal object LeagueDirectory{
    val bySport by lazy{Scoreboards.feeds.keys.filter{Scoreboards.sport(it) !in setOf("Golf","Motorsports","Tennis","Combat sports")}
        .groupBy(Scoreboards::sport).toSortedMap()}
    val leagues get()=bySport.values.flatten()
    fun label(l:String)=when(l){
        "NCAA Football"->"College Football"
        "NCAA Men"->"College Basketball · Men"
        "NCAA Women"->"College Basketball · Women"
        else->l
    }
    fun sorted(rows:List<Side>)=rows.filter{it.name.isNotBlank()}.sortedByDescending{it.teamId.isNotBlank()}
        .distinctBy{it.teamId.ifEmpty{it.name.trim().lowercase()}}.distinctBy{it.name.trim().lowercase()}.sortedBy{it.name.lowercase()}
    private val locks=Array(12){Mutex()}
    private fun file(c:Context,l:String,table:Boolean)=File(c.cacheDir,"league-v1-"+(if(table)"table-" else "clubs-")+Scoreboards.feeds.getValue(l).replace('/','_')+".json")
    fun encode(rows:List<Side>)=JSONArray(rows.map{JSONArray(listOf(it.name,it.short,it.teamId,it.logo,it.record))}).toString()
    fun decode(data:String)=JSONArray(data).deskArrays()
    private fun JSONArray.deskArrays()=List(length()){i->
        val it=getJSONArray(i)
        Side(it.getString(0),it.getString(1),it.getString(3),teamId=it.getString(2),record=it.getString(4))
    }
    suspend fun read(c:Context,l:String,table:Boolean=false,show:(List<Side>,Boolean)->Unit){
        if(l !in leagues)return
        val file=file(c,l,table)
        val cache=withContext(Dispatchers.IO){runCatching{decode(file.readText())}.getOrDefault(emptyList())}
        val expires=if(table)600000L else 86400000L
        fun fresh()=System.currentTimeMillis()-file.lastModified() in 0 until expires
        if(cache.isNotEmpty()){show(cache,!fresh());if(fresh())return}
        val result=withContext(Dispatchers.IO){
            locks[(file.name.hashCode() and Int.MAX_VALUE)%locks.size].withLock{
                if(fresh())runCatching{decode(file.readText())}.getOrNull()?.let{return@withLock it}
                val rows=if(table)SportsDesk.standings(l) else sorted(SportsDesk.teams(l))
                if(rows.isNotEmpty())runCatching{
                    val atomic=AtomicFile(file);val out=atomic.startWrite()
                    try{out.write(encode(rows).toByteArray());atomic.finishWrite(out)}
                    catch(t:Throwable){atomic.failWrite(out);throw t}
                }
                rows
            }
        }
        show(result.ifEmpty{cache},result.isEmpty())
    }
}
