package com.niteowltv.player

import java.util.Locale

internal enum class DayTier { BEST, POSSIBLE, LEAGUE, SPORTS }
internal data class DayCandidate(val station:Station,val tier:DayTier,val reason:String,val search:String,val listed:Boolean=false)

/**
 * The picker searches the configured lineup, including stations outside the tuner's indexed pool.
 * BEST means the current game's tuner routes or a checked scheduled listing. Discovery never opens a stream.
 */
internal object DayDiscovery {
    private val aliases=mapOf(
        "NFL" to listOf("sunday ticket","redzone","red zone","nfl game pass","national football league"),
        "NBA" to listOf("nba lp","nbalp","nba tv","nbatv","national basketball association"),
        "MLB" to listOf("mlbtv","mlb tv","extra innings","major league baseball"),
        "NHL" to listOf("nhltv","nhl tv","center ice","centre ice","national hockey league"),
        "NCAA Football" to listOf("college football","ncaaf","cfb"),
        "NCAA Basketball" to listOf("college basketball","ncaab","cbb"),
        "NCAA Men" to listOf("ncaam","ncaamb","men s college basketball"),
        "NCAA Women" to listOf("ncaaw","ncaawb","women s college basketball"),
        "Premier League" to listOf("epl","english premier league"),
        "Champions League" to listOf("ucl","uefa champions league"),
        "Europa League" to listOf("uel","uefa europa league"),
        "MLS" to listOf("major league soccer","mls season pass"),
        "La Liga" to listOf("laliga"), "F1" to listOf("formula 1","formula one"),
        "NASCAR Cup" to listOf("nascar"), "PGA Tour" to listOf("pga"),
        "World Baseball Classic" to listOf("wbc baseball"),
        "FIFA World Cup" to listOf("world cup soccer"),
        "UFC" to listOf("ufc fight pass","ultimate fighting"),
        "Boxing" to listOf("boxeo","matchroom","queensberry","top rank"),
        "ONE Championship" to listOf("one fight night")
    )
    private fun normal(s:String)=GameBroadcasts.normal(s).trim()
    private val leagues=buildMap<String,String> {
        for(name in Scoreboards.feeds.keys + aliases.keys + listOf("WWE","AEW","PFL","RIZIN","Bellator",
            "BKFC","GLORY","MotoGP","Wrestling","MMA","Swimming","Cycling","Track and Field","NCAA")){
            put(normal(name),name)
            if(name.startsWith("NCAA "))put(normal(name.replace("NCAA ","College ")),name)
            for(alias in aliases[name].orEmpty())put(alias,name)
        }
    }
    private val tags=Regex("""\b("""+leagues.keys.sortedByDescending{it.length}.joinToString("|")+""")(?=\d*\b|ppv)""")
    private val leaguePass=Regex("""\bleague ?pass\d*\b""")
    private val sports=Regex("""\b(?:sports?|ppv|pay per view|deportes|espn\w*|fubo|fs[12]|beIN|tnt|tbs|tru ?tv|peacock|paramount plus|rsns?|fdsn[a-z]*|schn|chsn|snla|jazz plus|victory plus|altitude|root sports|msg\d*|yes network|sec network|btn|acc network|big ten|motor ?sports?|womens? sports|cricket|rugby|motogp|tennis|golf|soccer|football|baseball|hockey|basketball|lacrosse|softball|volleyball)\d*\b""",RegexOption.IGNORE_CASE)
    private val collegeSlot=Regex("""\bncaa(?: ppv\d*\b| *(?:\d+ *)?$)""")
    private val sideFeed=Regex("""\b(home|away|road|visitor|visiting)\b""")
    private val local=Regex("""^(?:(?:us|usa) )?(?:abc|nbc|cbs|fox|yes)(?: (?:east|west|hd|fhd|4k|national|sports))*$""")
    private val unsafe=Regex("""(?i)\b(?:https?|rtmps?|rtsp)://\S+""")

    // Evaluate league labels once per distinct category, preserving NCAA discipline and WNBA.
    private class League(g:Match){
        private val name=if(g.league=="ONE")"ONE Championship" else leagues[normal(g.league)]?:g.league
        private val college=name.startsWith("NCAA")
        private val basketball=ScheduleSports.group(name)=="NCAA Basketball"
        private val names=(leagues.filterValues{it==name || basketball && it=="NCAA Basketball"}.keys+
            normal(name)+normal(g.league)).filter{it.length>=2}.map{" $it "}
        fun belongs(value:String):Boolean{
            if(names.any{value.contains(it)})return true
            if(name=="NBA" && leaguePass.containsMatchIn(value) && !value.contains(" wnba "))return true
            if(college && (value.contains(" college sports ") || collegeSlot.containsMatchIn(value)))return true
            if(!value.any{it.isDigit()} && !value.contains("ppv"))return false
            return tags.findAll(value).any{match->
                val tag=leagues[match.groupValues[1]]
                tag==name || tag=="NCAA Basketball" && basketball
            }
        }
    }

    private class IndexedGroup(val raw:String,val norm:String,val isSports:Boolean)
    private class IndexedStation(val station:Station,val group:IndexedGroup,val label:String,val baseRawLower:String,val isSportsLabel:Boolean,val sportsKnown:Boolean)
    private class LineupIndex(val channels:List<Station>,val items:List<IndexedStation>)
    @Volatile private var cachedIndex:java.lang.ref.WeakReference<LineupIndex>?=null
    private fun lineupIndex(channels:List<Station>,checkActive:()->Unit):LineupIndex{
        cachedIndex?.get()?.takeIf{it.channels===channels}?.let{return it}
        val groups=HashMap<String,IndexedGroup>(64)
        val items=ArrayList<IndexedStation>(channels.size)
        for((i,s) in channels.withIndex()){
            if(i and 127==0)checkActive()
            if(s.url.isBlank() || SportsEvidence.blockedEventStation(s))continue
            val group=groups.getOrPut(s.group){
                val norm=GameBroadcasts.normal(s.group)
                val isSp=sports.containsMatchIn(norm) || tags.containsMatchIn(norm) || leaguePass.containsMatchIn(norm)
                IndexedGroup(s.group,norm,isSp)
            }
            val label=GameBroadcasts.normal(if(s.guideName.isBlank() || s.guideName==s.name)s.name else s.name+" "+s.guideName)
            val isSpLabel=sports.containsMatchIn(label) || tags.containsMatchIn(label) ||
                leaguePass.containsMatchIn(label) || local.matches(label.trim())
            val known=SportsEvidence.base(s).known
            val baseLower=buildString{
                append(s.name);append(' ');append(s.guideName);append(' ');append(s.number);append(' ');append(s.group)
            }.lowercase(Locale.ROOT)
            items.add(IndexedStation(s,group,label,baseLower,isSpLabel,known))
        }
        return LineupIndex(channels,items).also{if(channels.size>96)cachedIndex=java.lang.ref.WeakReference(it)}
    }

    private fun candidate(baseLower:String,s:Station,tier:DayTier,reason:String,show:Show?):DayCandidate{
        val raw=if(show==null) baseLower+" "+reason.lowercase(Locale.ROOT)
        else buildString(baseLower.length+show.title.length+show.category.length+minOf(show.description.length,1024)+reason.length+8){
            append(baseLower);append(' ');append(show.title.lowercase(Locale.ROOT));append(' ')
            append(show.category.lowercase(Locale.ROOT));append(' ');append(show.description.take(1024).lowercase(Locale.ROOT))
            append(' ');append(reason.lowercase(Locale.ROOT))
        }
        val plain=if("://" in raw)unsafe.replace(raw," ") else raw
        val folded=normal(plain)
        return DayCandidate(s,tier,reason,if(plain==folded)plain else "$plain $folded")
    }

    // The 90-minute window measures guide drift relative to kickoff, never the
    // distance from today. Look past a pregame show that overlaps kickoff.
    private const val LISTING_DRIFT=90*60_000L
    private fun scheduled(g:Match,s:Station,guide:Map<String,List<Show>>,list:List<Show>,at:Long):Show?{
        if(g.dateOnly || g.start<=0 || list.isEmpty())return null
        val teams=g.teams()
        for(index in GuideWindow.first(list,at) until list.size){
            val p=list[index]
            if(p.start-g.start>LISTING_DRIFT)break
            if(p.end<=at || g.start-p.start>LISTING_DRIFT)continue
            if(g.second.name.isNotBlank()){
                if(!teams.both(p.title) && !teams.both(p.description))continue
            }else{
                val event=teams.event?:continue
                if(!GameBroadcasts.normal(p.title).contains(event) &&
                    !GameBroadcasts.normal(p.description).contains(event))continue
            }
            val during=maxOf(at,p.start)
            // Reuse the strict conflict, chronology, matchup and replay checks.
            // A scheduled match is display evidence only and is never a live route.
            if(!BroadcastMemory.dayConflict(g,s,guide,during) &&
                EventCoverage.games(g,listOf(s),guide,during,false).isNotEmpty())
                return GuideWindow.program(list,during)
        }
        return null
    }

    fun find(g:Match,channels:List<Station>,guide:Map<String,List<Show>>,now:Long,best:List<Broadcast>,
             memory:BroadcastMemory?=null,checkActive:()->Unit={}):List<DayCandidate>{
        checkActive()
        val league=League(g)
        val teams=g.teams()
        val networks=GameBroadcasts.networkNames(g.networks)
        val early=g.canBrowseEarly(now)
        val at=if(early)maxOf(now,g.start) else now
        // An in-progress feed or earlier memory is not proof of a later event.
        val direct=if(early)emptyMap() else best.distinctBy{it.station.url}.associateBy{it.station.url}
        val groupBelongs=HashMap<String,Boolean>(64)
        val candidates=linkedMapOf<String,DayCandidate>()
        val index=lineupIndex(channels,checkActive)
        for((i,item) in index.items.withIndex()){
            if(i and 63==0)checkActive()
            val s=item.station
            val earlier=candidates[s.url]
            if(earlier?.tier==DayTier.BEST)continue
            val listings=if(guide.isEmpty())null else guide[s.key]
            val outside=early && listings is GuidePages.Page &&
                (listings.lastEnd<=at || listings.firstStart-g.start>LISTING_DRIFT)
            if(early && !outside && listings!=null){
                val program=scheduled(g,s,guide,listings,at)
                if(program!=null){
                    val reason="Scheduled "+GameCalendar.format(program.start,"MMM d h:mm a z")
                    candidates[s.url]=candidate(item.baseRawLower,s,DayTier.BEST,reason,program).copy(listed=true)
                    continue
                }
            }
            val show=if(listings==null || outside)null else GuideWindow.program(listings,at)
            val matched=direct[s.url]
            if(matched!=null && matched.station==s){
                val reason=if(matched.segment==BroadcastMemory.DAY_CHOICE)"Previously played for this game" else "Event match"
                val listed=reason=="Event match" && g.second.name.isNotBlank() && show!=null &&
                    (teams.both(show.title) || teams.both(show.description))
                candidates[s.url]=candidate(item.baseRawLower,s,DayTier.BEST,reason,show).copy(listed=listed)
                continue
            }

            val groupMatches=groupBelongs.getOrPut(item.group.raw){league.belongs(item.group.norm)}
            val label=item.label
            val program=show?.let{GameBroadcasts.normal(it.title+" "+it.category)}.orEmpty()
            val description=show?.description?.takeIf{it.isNotBlank()}?.let(GameBroadcasts::normal).orEmpty()
            val same=groupMatches || league.belongs(label) || program.isNotEmpty() && league.belongs(program)
            val provider=g.listing?.key?.let{it==s.key}==true
            val network=networks.any{label.contains(it)}
            val sides=teams.sidesNormalized(if(program.isEmpty() && description.isEmpty())label else label+program+description)
            val title=teams.event?.let{event->label.contains(event) || program.contains(event) || description.contains(event)}==true
            val role=if(same || sides>0)sideFeed.find(label)?.groupValues?.get(1) else null
            val hint=when{
                provider->"Listed channel"
                sides==2->"Both teams named"
                title->"Event named"
                role=="home"->"Home feed"
                role!=null->"Away feed"
                sides==1->"Team named"
                network->"Listed network"
                else->null
            }
            val tier=when{
                hint!=null && !EventCoverage.leagueConflict(g,s) && !BroadcastMemory.dayConflict(g,s,if(outside)emptyMap() else guide,at)->DayTier.POSSIBLE
                same->DayTier.LEAGUE
                item.group.isSports || item.isSportsLabel ||
                    program.isNotEmpty() && (sports.containsMatchIn(program) || tags.containsMatchIn(program)) ||
                    network || item.sportsKnown->DayTier.SPORTS
                else->continue
            }
            if(earlier!=null && earlier.tier<=tier)continue
            val reason=when(tier){
                DayTier.POSSIBLE->requireNotNull(hint)
                DayTier.LEAGUE->"League channel"
                else->"Sports channel"
            }
            candidates[s.url]=candidate(item.baseRawLower,s,tier,reason,show)
        }
        checkActive()
        fun bestPriority(c:DayCandidate):Int{
            val t=c.search
            val ppv=if(" ppv" in t || "pay per view" in t)4 else 0
            val nfl=if("nfl" in t || "sunday ticket" in t || "redzone" in t)3 else 0
            val listed=if(c.listed)2 else 0
            return ppv+nfl+listed
        }
        val cityTokens=listOf(g.first.name,g.second.name)
            .map{normal(it).substringBeforeLast(' ').trim()}
            .filter{it.length>=3}
        val localHints=Regex("""\b(?:abc|cbs|fox|nbc|cw|local|rsn|fdsn|msg|yes|nesn|snla|altitude|root|chsn|schn|marquee|victory)\b""")
        fun localPriority(c:DayCandidate):Int{
            val t=c.search
            val cityHit=if(cityTokens.any{it in t})3 else 0
            val netHit=if(localHints.containsMatchIn(t))2 else 0
            return cityHit+netHit
        }
        /* PPV_SPEED_RANK_V2 */
        val teamTokens=listOf(g.first.name,g.second.name)
            .flatMap{ raw ->
                val n=normal(raw)
                val last=n.substringAfterLast(' ').trim()
                listOf(n, last)
            }
            .filter{it.length>=3}
            .distinct()
        val leagueNorm=normal(g.league.toString())
        val leagueKey=when{
            "nfl" in leagueNorm -> "nfl"
            "nba" in leagueNorm -> "nba"
            "nhl" in leagueNorm -> "nhl"
            "mlb" in leagueNorm -> "mlb"
            "mls" in leagueNorm || "soccer" in leagueNorm || "epl" in leagueNorm -> "soccer"
            else -> leagueNorm.substringBefore(' ').trim()
        }
        val isSoccer=(leagueKey=="soccer")
        val localNets=listOf("cbs","fox","nbc","abc","cw","rsn","bally","fanduel","msg","nesn","yes ","sportsnet","altitude","masn","marquee","spectrum","nbc sports","root sports")

        val candGroupCache=HashMap<String,String>(64)
        fun candGroup(c:DayCandidate):String=candGroupCache.getOrPut(c.station.group){normal(c.station.group)}

        fun matchesThisGame(c:DayCandidate):Boolean{
            val t=c.search
            return teamTokens.any{it in t} || cityTokens.any{it in t}
        }

        fun isWrongGameMatchup(c:DayCandidate):Boolean{
            val t=c.search
            val hasMatchup=(" vs " in t || " v " in t || " @ " in t || " at " in t)
            return hasMatchup && !matchesThisGame(c)
        }

        fun isLeaguePpvCategory(c:DayCandidate):Boolean{
            if(leagueKey.isBlank())return false
            val grp=candGroup(c)
            val t=c.search
            val inGrp=(leagueKey in grp && ("ppv" in grp || "game" in grp || "pass" in grp || "ticket" in grp))
            val inTitle=("$leagueKey ppv" in t || "$leagueKey: ppv" in t || "ppv $leagueKey" in t)
            val wrongSoccer=(!isSoccer && ("soccer" in grp || "soccer ppv" in t))
            return (inGrp || inTitle) && !wrongSoccer
        }

        fun is8kPpvThisGame(c:DayCandidate):Boolean{
            val t=c.search
            val grp=candGroup(c)
            val is8k=("8k" in t || "8k" in grp)
            val isPpv=("ppv" in t || "ppv" in grp)
            return is8k && isPpv && matchesThisGame(c)
        }

        fun isLocalCityThisGame(c:DayCandidate):Boolean{
            val t=c.search
            val hasCity=cityTokens.any{it in t}
            val hasTeam=teamTokens.any{it in t}
            val hasLocalNet=localNets.any{it in t}
            return (hasCity && (hasLocalNet || hasTeam || c.tier==DayTier.POSSIBLE)) || (hasCity && !isWrongGameMatchup(c))
        }

        fun computeMasterScore(c:DayCandidate):Int{
            val t=c.search
            val grp=candGroup(c)
            val hitGame=matchesThisGame(c)
            val wrongGame=isWrongGameMatchup(c)
            val wrongSoccer=(!isSoccer && ("soccer" in grp || "soccer" in t || "epl" in t || "mls" in t))
            val isNextOrEnd=(t.startsWith("next ") || " next " in t || t.startsWith("end ") || " end " in t)
            val isStudio=("redzone" in t || "red zone" in t || "nfl today" in t || "pregame" in t || "postgame" in t)

            var score=0
            when{
                // Priority 1: League PPV category (e.g. NFL PPV / NBA PPV / NHL PPV)
                isLeaguePpvCategory(c) -> {
                    score=1000
                    if(hitGame)score+=300
                    if("8k" in t || "8k" in grp)score+=80
                    if(c.listed)score+=50
                }
                // Priority 2: Any 8K PPV playing THIS game
                is8kPpvThisGame(c) -> {
                    score=750
                    if(c.listed)score+=50
                }
                // Priority 3: Local city / affiliate channels playing THIS game
                isLocalCityThisGame(c) -> {
                    score=500
                    if(teamTokens.any{it in t})score+=60
                    if(localNets.any{it in t})score+=40
                    if(c.listed)score+=30
                }
                // Fallback: Other matching channels
                hitGame -> {
                    score=250
                    if("ppv" in t || "ppv" in grp)score+=60
                    if(c.listed)score+=40
                }
                else -> {
                    score=0
                }
            }
            if(wrongGame)score-=600
            if(wrongSoccer && !is8kPpvThisGame(c))score-=400
            if(isNextOrEnd)score-=150
            if(isStudio)score-=120
            return score
        }

        // Promote Priority 1 (League PPV), Priority 2 (8K PPV for this game),
        // and Priority 3 (Local city for this game) into DayTier.LEAGUE so they
        // always appear first at the top of Broadcasts in exact order.
        val promoted=candidates.values.map{ c ->
            val p1=isLeaguePpvCategory(c)
            val p2=is8kPpvThisGame(c)
            val p3=isLocalCityThisGame(c)
            if((p1 || p2 || p3) && c.tier!=DayTier.LEAGUE){
                c.copy(tier=DayTier.LEAGUE)
            } else c
        }
        val scores=HashMap<String,Int>(promoted.size*4/3+1)
        val byUrl=HashMap<String,DayCandidate>(promoted.size*4/3+1)
        for(c in promoted){
            byUrl[c.station.url]=c
            scores[c.station.url]=computeMasterScore(c)
        }
        fun masterScore(c:DayCandidate)=scores[c.station.url]?:0

        val result=ArrayList<DayCandidate>(promoted.size)
        val seenUrls=HashSet<String>(promoted.size)
        val bestDirect=direct.keys.mapNotNull{byUrl[it]?.takeIf{c->c.tier==DayTier.BEST}}
            .sortedByDescending{masterScore(it)+bestPriority(it)}
        val tierOrder=listOf(DayTier.LEAGUE)+DayTier.values().filter{it!=DayTier.LEAGUE}
        for(tier in tierOrder){
            if(tier==DayTier.BEST){
                for(c in bestDirect)if(seenUrls.add(c.station.url))result+=c
            }
            val tierCands=promoted.filter{it.tier==tier && it.station.url !in seenUrls}
            if(tierCands.isEmpty())continue
            // Pre-sort by masterScore and cap heavy EventPriority.rank to top 120 for speed
            val preSorted=tierCands.sortedByDescending{masterScore(it)}
            val headCands=preSorted.take(120)
            val tailCands=preSorted.drop(120)
            val rows=headCands.map{Broadcast(it.station,it.reason,availability=AirStatus.CHECK)}
            var count=0
            val ranked=EventPriority.rank(rows,g.league){if(count++ % 64==0)checkActive();0}
            val ordered=if((tier==DayTier.LEAGUE || tier==DayTier.POSSIBLE || tier==DayTier.BEST) && memory!=null && ranked.size>1)
                memory.dayRank(g,ranked.take(40),now)+ranked.drop(40) else ranked
            val finalHead=ordered.sortedByDescending{ b ->
                val cand=byUrl.getValue(b.station.url)
                val baseScore=masterScore(cand)
                when(tier){
                    DayTier.BEST -> baseScore + bestPriority(cand)
                    DayTier.POSSIBLE -> baseScore + localPriority(cand)
                    else -> baseScore
                }
            }
            for(b in finalHead){
                val c=byUrl.getValue(b.station.url)
                if(seenUrls.add(c.station.url))result+=c
            }
            for(c in tailCands)if(seenUrls.add(c.station.url))result+=c
            checkActive()
        }
        return result
    }
}
