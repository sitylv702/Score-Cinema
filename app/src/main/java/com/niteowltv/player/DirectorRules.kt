package com.niteowltv.player

import org.json.JSONObject
import kotlin.math.abs

/** A score or a team preference never certifies an event or supplies an airing. */
internal data class GameContext(val redZone:Boolean=false,val situation:String="",val clock:Int?=null,
    val postseason:Boolean=false,val headline:String="",val venue:String="",
    val playId:String="",val scoringPlay:Boolean=false,val playType:String="",val scoringTeamId:String="",
    val possessionId:String="",val displayClock:String="",val drive:String="",val opportunity:String=""){
    companion object{
        fun read(event:JSONObject,game:JSONObject,status:JSONObject?):GameContext?{
            val situation=game.optJSONObject("situation")
            val clock=status?.optDouble("clock")?.takeIf{it.isFinite() && it>=0}?.toInt()
            val post=event.optJSONObject("season")?.optInt("type")==3
            fun value(key:String)=situation?.optString(key).orEmpty().trim().takeUnless{it.equals("null",true)}.orEmpty()
            val down=value("down").toIntOrNull()?.takeIf{it in 1..4}
            val yards=value("distance").toIntOrNull()?.takeIf{it in 0..100}
            val distance=value("downDistanceText").ifBlank{value("shortDownDistanceText")}.ifBlank{
                if(down!=null && yards!=null)listOf("1st","2nd","3rd","4th")[down-1]+" & "+yards else ""
            }
            val field=value("possessionText").takeUnless{distance.contains(it,true)}.orEmpty()
            val text=listOf(distance,field).filter{it.isNotBlank()}.joinToString(" · ")
            val last=situation?.optJSONObject("lastPlay")
            val drive=situation?.optJSONObject("drive")?:game.optJSONObject("drives")?.optJSONObject("current")
            val opportunity=when{
                situation?.optBoolean("isPowerPlay")==true->"Power play"
                situation?.optBoolean("onSecond")==true && situation.optBoolean("onThird") &&
                    situation.optBoolean("onFirst") && situation.optInt("outs",-1) in 0..1->"Bases loaded"
                else->""
            }
            val venue=game.optJSONObject("venue")?.optString("fullName").orEmpty()
            val news=game.optJSONArray("headlines")?.optJSONObject(0)?.optString("shortLinkText").orEmpty()
            if(situation==null && clock==null && !post && news.isBlank() && venue.isBlank())return null
            return GameContext(situation?.optBoolean("isRedZone")==true,text.take(96),clock,post,news.take(160),venue.take(100),
                playId=last?.optString("id").orEmpty().take(64),scoringPlay=last?.optBoolean("scoringPlay")==true,
                playType=last?.optJSONObject("type")?.optString("text").orEmpty().take(64),
                scoringTeamId=last?.optJSONObject("team")?.optString("id").orEmpty(),
                possessionId=value("possession").takeIf{(it.toLongOrNull()?:0)>0}.orEmpty(),
                displayClock=status?.optString("displayClock").orEmpty().takeIf{it.matches(Regex("""\d{1,3}:\d{2}(?:\.\d)?"""))}.orEmpty(),
                drive=drive?.optString("id").orEmpty().take(64),opportunity=opportunity)
        }
    }
}

internal data class DirectorPick(val game:Match,val weight:Int,val reason:String,val alert:Boolean,val extra:Boolean=false,val lateClose:Boolean=false)
internal data class AirPick(val pick:DirectorPick,val feed:Broadcast){
    val station get()=feed.station
    fun valid(now:Long)=GuardianPro.live(pick.game,now) && feed.current && (feed.until?:Long.MAX_VALUE)>now
}
internal object DirectorRules{
    fun teamKey(league:String,side:Side)=league+"|"+side.name.lowercase().trim()
    fun follows(g:Match,teams:Set<String>)=listOf(g.first,g.second).any{teamKey(g.league,it) in teams}
    fun rank(rows:List<Match>,favorites:Set<String>,now:Long):List<DirectorPick>{
        val live=rows.filter{GuardianPro.live(it,now) && it.second.name.isNotBlank() && Scoreboards.sport(it.league)!="Combat sports"}
        // Ambiguous same-day doubleheaders must never be automatically selected by a team name.
        val ambiguous=live.groupBy{it.league to setOf(it.first.name,it.second.name)}.filterValues{it.distinctBy{g->g.id}.size>1}
        return live.distinctBy{it.id}.mapNotNull{g->
            if((g.league to setOf(g.first.name,g.second.name)) in ambiguous)return@mapNotNull null
            val sport=Scoreboards.sport(g.league)
            val normal=when(sport){"Football"->4;"Basketball"->if(g.league=="NCAA Men")2 else 4;"Baseball"->9;"Softball"->7;"Hockey"->3;"Soccer"->2;else->0}
            val extra=normal>0 && g.period>normal || Regex("(?i)\\b(\\d*OT|overtime|extra innings|shootout)\\b").containsMatchIn(g.detail)
            val late=normal>0 && g.period>=normal
            val a=g.first.score.toIntOrNull()?.takeIf{it>=0}
            val b=g.second.score.toIntOrNull()?.takeIf{it>=0}
            val close=a!=null && b!=null && abs(a-b)<=when(sport){"Football"->8;"Basketball"->6;else->1}
            val pin=follows(g,favorites)
            val zone=sport=="Football" && g.context?.redZone==true
            val crunch=late && close && (g.context?.clock?:0) in 1..120 && sport in listOf("Basketball","Football","Hockey")
            val playoff=g.context?.postseason==true
            val reasons=listOfNotNull(if(pin)"Following" else null,if(extra && sport in listOf("Baseball","Softball"))"Extra innings" else if(extra)"Overtime" else null,
                if(zone)"Red zone" else null,if(crunch)"Final two minutes" else if(close && late)"Close game" else null,
                if(playoff)"Postseason" else null)
            val priority=(if(pin)1000 else 0)+(if(extra)180 else 0)+(if(crunch)110 else 0)+
                (if(zone)90 else 0)+(if(late && close)60 else 0)+(if(playoff)30 else 0)+(if(close)10 else 0)
            DirectorPick(g,priority,reasons.joinToString(" • ").ifEmpty{"Live"},extra || zone || close && late,extra,close && late)
        }.sortedWith(compareByDescending<DirectorPick>{it.weight}.thenBy{it.game.start})
    }
    fun broadcasts(picks:List<DirectorPick>,channels:List<Station>,shows:Map<String,List<Show>>,now:Long,
                   quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0}):List<AirPick> =
        broadcastsWithMemory(picks,channels,shows,now,quality,null)
    fun broadcastsWithMemory(picks:List<DirectorPick>,channels:List<Station>,shows:Map<String,List<Show>>,now:Long,
                  quality:(String)->Int,memory:BroadcastMemory?):List<AirPick>{
        if(picks.isEmpty())return emptyList()
        val candidates=channels.filter{shows[it.key]?.isNotEmpty()==true || GameBroadcasts.hasMatchup(it)}
        val options=picks.map{p->
            val rows=EventCoverage.games(p.game,candidates,shows,now,true,quality).filter{it.current}
            p to (memory?.rank(p.game,rows,now,true)?:rows)
        }
        val duplicates=hashSetOf<String>()
        val seen=hashSetOf<String>()
        for((_,feeds) in options)for(b in feeds)if(!seen.add(b.station.key))duplicates+=b.station.key
        return options.mapNotNull{(p,feeds)->feeds.firstOrNull{it.station.key !in duplicates}?.let{AirPick(p,it)}}
    }
    data class GridPlan(val visible:List<AirPick>,val remaining:List<AirPick>){
        val layout=MultiLayout.rankedSize(visible.size)
    }
    fun plan(rows:List<AirPick>,cap:Int,now:Long):GridPlan{
        val games=hashSetOf<String>()
        val pairings=hashSetOf<Pair<String,Set<String>>>()
        val stations=hashSetOf<String>()
        val urls=hashSetOf<String>()
        val safe=rows.filter{item->
            val id=item.pick.game.id
            val g=item.pick.game
            val opponents=g.league to setOf(g.first.name.lowercase().trim(),g.second.name.lowercase().trim())
            if(!item.valid(now) || id in games || opponents in pairings || item.station.key in stations || item.station.url in urls)false
            else{games+=id;pairings+=opponents;stations+=item.station.key;urls+=item.station.url;true}
        }
        val n=cap.coerceIn(0,MultiLayout.sizes.last())
        return GridPlan(safe.take(n),safe.drop(n))
    }
    fun grid(rows:List<AirPick>,cap:Int,now:Long):List<Station>{
        val plan=plan(rows,cap,now)
        return if(plan.layout<2)emptyList() else plan.visible.map{it.station}
    }
}

internal class DirectorNotices{
    private val seen=linkedMapOf<String,Long>()
    private var last=0L
    private val zones=linkedMapOf<String,String>()
    fun update(rows:List<Match>,now:Long){
        for(g in rows)if(g.state=="post" || GuardianPro.live(g,now) && g.context?.redZone==false)zones.remove(g.id)
    }
    fun accept(p:DirectorPick,now:Long):Boolean{
        if(!p.alert || !GuardianPro.live(p.game,now) || last!=0L && now-last<90000L)return false
        if(p.reason==DirectorType.ZONE.name){
            val token=DirectorPopup.zoneKey(p.game)?:return false
            if(zones[p.game.id]==token)return false
            if(zones.size>=64)zones.remove(zones.keys.first())
            zones[p.game.id]=token;last=now
            return true
        }
        val key=p.game.id+"|"+p.reason
        seen.entries.removeAll{now-it.value>600000L}
        if(key in seen)return false
        if(seen.size>=64)seen.remove(seen.keys.first())
        seen[key]=now;last=now
        return true
    }
}
