package com.niteowltv.player

/** Shared verification boundaries and independent per-player recovery budgets. */
internal object GuardianPro {
    const val FRESH_MS=45000L
    fun fresh(stamp:Long,now:Long)=stamp>0 && now-stamp in 0..FRESH_MS
    fun score(g:Match):String{
        if(g.state!="post" && !live(g,System.currentTimeMillis()))return last(g)
        return listOf(g.first.short,g.first.score,"–",g.second.score,g.second.short,if(g.state=="post")GameFinish.label(g) else g.detail).filter{it.isNotBlank()}.joinToString(" ")
    }
    fun last(g:Match)=if(g.verifiedAt>0)"Last update "+GameCalendar.format(g.verifiedAt,"h:mm:ss a z") else "Unconfirmed"
    fun live(g:Match,now:Long)=g.state=="in" && fresh(g.verifiedAt,now) && g.id.isNotBlank() &&
        g.first.name.isNotBlank() && (g.second.name.isNotBlank() && g.second.name!=g.first.name || g.eventTitle.isNotBlank()) &&
        !g.dateOnly && now-g.start in -8*3600000L..48*3600000L
    fun verified(f:Fight,now:Long):Fight{
        val valid=f.id.isNotBlank() && f.title.isNotBlank() && fresh(f.verifiedAt,now) &&
            now-f.start in -12*3600000L..36*3600000L && f.state !in setOf("FINAL","POSTPONED","DELAYED","CANCELLED","REPLAY")
        val active=f.card.filter{it.state.endsWith("LIVE") && it.a.name.isNotBlank() && it.b.name.isNotBlank()}
        val stage=if(valid)active.map{EventCoverage.segment(it.section)}.distinct().singleOrNull() else null
        val state=when{
            !valid && f.state.endsWith("LIVE")->"UNCONFIRMED"
            !valid->f.state
            stage==EventCoverage.EARLY->"EARLY PRELIMS LIVE"
            stage==EventCoverage.PRELIM->"PRELIMS LIVE"
            stage==EventCoverage.MAIN->"MAIN CARD LIVE"
            active.isNotEmpty()->"LIVE"
            else->f.state
        }
        if(state=="UNCONFIRMED" && state!=f.state)GuardianActivity.note(GuardianActivity.Signal.EXPIRE)
        return if(state==f.state && (valid || active.isEmpty()))f else f.copy(state=state,
            card=if(valid)f.card else f.card.map{if(it.state.endsWith("LIVE"))it.copy(state="UNCONFIRMED") else it})
    }
    fun fightAction(f:Fight,rows:List<Broadcast>,now:Long):String{
        val state=verified(f,now).state
        return when{
            state in setOf("FINAL","LISTING ENDED")->"EVENT ENDED"
            state.endsWith("LIVE") && rows.any{it.current}->if("PRELIM" in state)"WATCH PRELIMS" else "WATCH LIVE"
            rows.any{it.selectable}->"CHECK BROADCASTS"
            state=="UPCOMING"->"REMIND ME"
            else->"BROADCAST UNAVAILABLE"
        }
    }
    const val SAMPLE_MS=750L
    const val STALL_MS=6_000L
    const val STARTUP_MS=10_000L
    private const val MINUTE=60_000L
    private val quality=Regex("""(?i)(?<![\p{L}\p{N}])(?:UHD|FHD|HD|SD|4K|2160P|1080P|720P|480P)(?![\p{L}\p{N}])""")
    private val spacing=Regex("""[\s_-]+""")
    private val shifted=Regex("""(?i)(?:\+\s*\d|\b(?:time[- ]?shift|delayed|replay|catch[- ]?up|timeshift|repeat|encore)\b)""")
    private val matchup=Regex("""(?i)\S+\s+(?:vs\.?|versus|@)\s+\S+""")
    private val nonLive=Regex("""(?i)\b(?:highlights?|recap|preview|replay|repeat|encore|classic|delayed|pre[- ]?game|post[- ]?game)\b""")
    private fun clean(s:String)=spacing.replace(s.trim().lowercase()," ")
    private fun name(s:String)=clean(quality.replace(s," "))
    private fun airing(a:Show?,b:Show?):Boolean = a!=null && b!=null && clean(a.title)==clean(b.title) &&
        a.title.isNotBlank() && kotlin.math.abs(a.start-b.start)<=5*MINUTE && kotlin.math.abs(a.end-b.end)<=10*MINUTE
    private fun event(a:Show?,b:Show?):Boolean = airing(a,b) && a!=null && b!=null &&
        matchup.containsMatchIn(a.title) && !nonLive.containsMatchIn(a.title+" "+b.title) &&
        (a.category.contains("sport",true)||b.category.contains("sport",true))
    private class IndexedStation(val station:Station,val nameKey:String,val groupKey:String,val isShifted:Boolean)
    private class RouteIndex(val channels:List<Station>,val byName:Map<String,List<IndexedStation>>,val byKey:Map<String,IndexedStation>)
    @Volatile private var cachedRouteIndex:java.lang.ref.WeakReference<RouteIndex>?=null
    private fun routeIndex(channels:List<Station>):RouteIndex{
        cachedRouteIndex?.get()?.takeIf{it.channels===channels}?.let{return it}
        val byName=HashMap<String,MutableList<IndexedStation>>()
        val byKey=HashMap<String,IndexedStation>(channels.size)
        val groupNorms=HashMap<String,String>(64)
        for(s in channels){
            if(s.url.isBlank())continue
            val nKey=name(s.name)
            val gKey=groupNorms.getOrPut(s.group){name(s.group)}
            val entry=IndexedStation(s,nKey,gKey,shifted.containsMatchIn(s.name+" "+s.group))
            if(nKey.isNotEmpty())byName.getOrPut(nKey){ArrayList(2)}.add(entry)
            byKey.putIfAbsent(s.key,entry)
        }
        return RouteIndex(channels,byName,byKey).also{cachedRouteIndex=java.lang.ref.WeakReference(it)}
    }
    data class Route(val station:Station,val until:Long?=null)
    fun routes(original:Station,currentUrl:String,channels:List<Station>,guide:Map<String,List<Show>>,now:Long):List<Route> {
        val show=GuideWindow.program(guide[original.key].orEmpty(),now)
        if(shifted.containsMatchIn(original.name+" "+original.group))return emptyList()
        val key=name(original.name)
        val group=name(original.group)
        val canCross=show!=null && matchup.containsMatchIn(show.title) && !nonLive.containsMatchIn(show.title)
        val index=routeIndex(channels)
        val result=ArrayList<Route>()
        val seenUrls=HashSet<String>()
        if(key.isNotEmpty()){
            for(entry in index.byName[key].orEmpty()){
                val s=entry.station
                if(s.url==currentUrl || entry.isShifted || entry.groupKey!=group)continue
                val idMatches=original.id.isBlank() || s.id.isBlank() || original.id.equals(s.id,true)
                if(!idMatches)continue
                val listing=GuideWindow.program(guide[s.key].orEmpty(),now)
                if((show==null || listing==null || airing(show,listing)) && seenUrls.add(s.url))result.add(Route(s))
            }
        }
        if(canCross && show!=null){
            for((stationKey,showsForStation) in guide){
                if(showsForStation.isEmpty())continue
                val entry=index.byKey[stationKey]?:continue
                val s=entry.station
                if(s.url==currentUrl || entry.isShifted || s.url in seenUrls)continue
                val listing=GuideWindow.program(showsForStation,now)?:continue
                if(event(show,listing) && seenUrls.add(s.url)){
                    // Require exact current event identity, and stop using this alternate at the first boundary.
                    result.add(Route(s,minOf(show.end,listing.end)))
                }
            }
        }
        return result
    }
    private val stalls=setOf(
        "audio decoder stalled","missing audio","persistent black video","missing video","buffering timeout","repeated buffering","video output stalled","playback position stalled","startup timeout","live stream ended","Live stream ended")
    fun shouldTry(reason:String,http:Int?):Boolean = when(http){
        null->reason in stalls || reason.startsWith("Network or input failure (") || reason.startsWith("Decoder failure (")
        408,500,502,504->true
        else->false
    }
    fun expired(route:Route?,now:Long)=route?.until?.let{now>=it}==true
    private val sd=Regex("""(?i)\b(?:SD|480P)\b""")
    private val hd=Regex("""(?i)\b(?:HD|720P)\b""")
    private val uhd=Regex("""(?i)\b(?:4K|2160P|UHD)\b""")
    fun qualityRank(s:Station):Int = when {
        sd.containsMatchIn(s.name)->2
        hd.containsMatchIn(s.name)->3
        uhd.containsMatchIn(s.name)->4
        s.name.contains("FHD",true) || "1080" in s.name->5
        else->1
    }
}

/** Per-activity, bounded learning. No raw URL/credentials persisted. */
internal class GuardianReliability {
    private val scores=linkedMapOf<String,Int>()
    private val touched=mutableMapOf<String,Long>()
    fun startup(key:String,ms:Long){record(key,ms<10000L)}
    @Synchronized fun score(key:String)=if(System.currentTimeMillis()-(touched[key]?:0)>1800000L)ChannelHistory.get(key)?.rank()?:0 else scores[key]?:0
    @Synchronized fun record(key:String,healthy:Boolean){
        val previous=score(key);scores.remove(key)
        if(scores.size>=256){val first=scores.keys.first();scores.remove(first);touched.remove(first)}
        touched[key]=System.currentTimeMillis()
        scores[key]=(previous+if(healthy)1 else -3).coerceIn(-12,12)
    }
}

/** One instance per playback session/window. Never changes a healthy neighboring tile. */
internal class GuardianAttempt {
    private val failed=linkedMapOf<String,Long>()
    private var switches=0
    private val visited=hashSetOf<String>()
    fun fail(key:String,now:Long){
        if(failed.size>=32)failed.entries.removeAll{now-it.value>=120000L}
        visited.add(key)
        failed[key]=now
    }
    fun eligible(key:String,now:Long)=failed[key]?.let{now-it>=120_000L}?:true
    fun unused(key:String)=key !in visited
    fun canSwitch()=switches<3
    fun switched(){switches++}
    fun stable(){switches=0;visited.clear()}
    // A manual retry has now delivered sustained playback. Other failures still cool down.
    fun recovered(key:String){failed.remove(key);stable()}
}
