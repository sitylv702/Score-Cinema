package com.niteowltv.player

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.util.Locale

internal const val HIGHLIGHTS="Sports Highlights"
internal data class VideoSource @JvmOverloads constructor(val league:String,val name:String,val channel:String,val team:String?=null,val playlist:String?=null) {
    val key get()=playlist?:channel
    val url get()=if(playlist==null)"https://www.youtube.com/feeds/videos.xml?channel_id=$channel" else "https://www.youtube.com/feeds/videos.xml?playlist_id=$playlist"
}
internal data class Highlight @JvmOverloads constructor(val id:String,val title:String,val source:VideoSource,val published:Long,
    val image:String,val duration:Int?,val priority:Int,val matchup:String?=null,val eventAt:Long=0L,val game:HighlightGame?=null,
    val periodStart:Long=eventAt,val dateBasis:String="recorded",val identifiedLeague:String?=null,val participants:List<String> = emptyList()) {
    val league get()=game?.league?:identifiedLeague?:source.league
    val eventDay by lazy { HighlightCatalog.pacificDay(eventAt) }
    val normalizedTitle by lazy { HighlightCatalog.normalTitle(title) }
    val watchUrl get()="https://www.youtube.com/watch?v=$id"
}
internal data class HighlightSections(val top:List<Highlight>,val recent:List<Highlight>,val latest:Boolean)

internal object HighlightCatalog {
    val leagues=listOf("All Highlights","NFL","NBA","MLB","NHL","UFC","Boxing","Soccer","NCAA","MMA","BKFC","Wrestling","WNBA","Tennis","Golf","Motorsports")
    val sources=listOf(
        VideoSource("NFL","NFL","UCDVYQ4Zhbm3S2dlz7P1GBDg"),
        VideoSource("NFL","New England Patriots","UCMm_V8YjmnZRhToXIqDYDuw","New England Patriots"),
        VideoSource("NBA","NBA","UCWJ2lWNubArHWmf3FIHbfcQ"),
        VideoSource("MLB","MLB","UCoLrcjPV5PbUrUyXq5mjc_A"),
        VideoSource("NHL","NHL","UCqFMzb-4AUf6WAIbl132QKA"),
        VideoSource("UFC","UFC","UCvgfXK4nTYKudb0rFR6noLA"),
        VideoSource("Boxing","Top Rank Boxing","UCbzRzJNHx7ZLlJML9BjZQVQ"),
        VideoSource("Boxing","Matchroom Boxing","UC7LReVje9aPB4B6XAsXX8WQ"),
        VideoSource("Soccer","Major League Soccer","UCSZbXT5TLLW_i-5W8FZpFsg"),
        VideoSource("NCAA","March Madness","UCKjEtnnXEHsXE9IvCb92V7g"),
        VideoSource("NCAA","ESPN College Football","UCzRWWsFjqHk1an4OnVPsl9g")
    ) + HighlightCoverage.publishers
    fun sidebar(keys:Collection<String>)=(listOf(SportsCatalog.ALL,SportsCatalog.DAY,FIGHT,HIGHLIGHTS)+keys).distinct()
    val videoId=Regex("[A-Za-z0-9_-]{11}")
    private val exclude=Regex("""(?i)\b(giveaway|merch|tickets on sale|press conference live|video game|madden|nba 2k|full game replay|full fight replay|high school|prep school|prolific prep|prep academy|movie trailer|fantasy draft simulator|commercial break)\b""")
    private val recap=Regex("""(?i)\b(highlights?|recaps?|condensed|game in \d+|best plays|top \d+|top plays|resumen|résumé|fastcast)\b""")
    private val plays=Regex("""(?i)\b(touchdowns?|td|dunks?|layups?|buzzer.beater|assists?|game.winner|saves?|goals?|hat.trick|scores?|home runs?|strikeouts?|knockouts?|knockdowns?|submissions?|finish(?:es)?|interceptions?|slam|catches|counters?|walk.off|overtime|sparks out|stops|defeats|wobbled|pins|upsets?|wins by|KOs?|TKOs?|gets? the win|shootout|final (?:seconds|moments)|(?:wild|insane|crazy) ending|every (?:throw|run|basket|shot|catch|point)|could not be stopped|top plays|best of the week|stoppage time|fastest lap|fastest pit stop|birdies?|hole.in.one)\b""")
    private val talking=Regex("""(?i)\b(interviews?|podcasts?|predictions?|commentary|press conferences?|reacts? to|reactions?|breaks? down|film room|analysis|previews?|postgame show|full show|recaps? (?:their|the|[\w’']+[’']s?) (?:loss|win)|highlights? discussion|NFL Daily|NFL Live|NBA Today|First Take|Get Up|PFT Live|FNIA|time to panic|postgame reacts?|Dan Patrick Show|fantasy football|Q&A|poster reveal|announcement|(?:speaks?|talks?) (?:with|to) (?:the )?media|1.on.1:|calls for|PFT PM|Big 12 Today|dissecting|postgame recap:|crashes .{0,30}celebration)\b""")
    private val extended=Regex("""(?i)\b(extended|long[- ]form|comprehensive)\b""")
    private val condensed=Regex("""(?i)\b(condensed|game in \d+|fastcast)\b""")
    private val wholeGame=Regex("""(?i)\b(full[- ]game|game highlights?|match highlights?|game recap|extended highlights?|full highlights?|matchday highlights?|highlights?\s*[|:–-].*\bvs\.?\s)\b""")
    private val shortPlay=Regex("""(?i)\b(top plays?|top \d+|best plays?|highlight of the|play of the|goal of the|nightly recap|final (?:moments|seconds))\b""")
    private val duel=Regex("""(?i)\s+(?:vs\.?|v\.?|versus|at|@)\s+""")
    private val playerLine=Regex("""(?i)\b(?:season[- ]high|career[- ]high|\d+[- ](?:points?|assists?|rebounds?|saves?|yards?|touchdowns?)|\d+\s+(?:points?|pts|rebounds?|assists?))\b""")
    private val soccerPackage=Regex("""(?i)(?:\|\s*[^|]{2,55}\s*[-–]\s*[^|]{2,55}\s*\|\s*(?:highlights?|resumen|résumé)|\d+\s*[-–]\s*\d+\s+[^|]{2,55}\s*\|\s*(?:highlights?|resumen|résumé))""")
    private val ringDuel=Regex("""(?i)\s+(?:vs\.?|v\.?|versus)\s+""")
    private val ring=Regex("""(?i)\b(contend(?:er|ership)|match|title|championship|AEW Collision|AEW Dynamite|iMPACT!|SmackDown|WWE Raw)\b""")
    fun rank(title:String,league:String):Int? {
        if(talking.containsMatchIn(title) || exclude.containsMatchIn(title))return null
        val action=recap.containsMatchIn(title)
        return when{
            shortPlay.containsMatchIn(title) || playerLine.containsMatchIn(title)->4
            extended.containsMatchIn(title) && action->0
            condensed.containsMatchIn(title)->3
            league=="Motorsports" && title.startsWith("Race Highlights",true)->1
            action && league in HighlightCoverage.combat->2
            league=="Wrestling" && ring.containsMatchIn(title) && ringDuel.containsMatchIn(title)->2
            (league=="Soccer" && soccerPackage.containsMatchIn(title)) || wholeGame.containsMatchIn(title) || action && matchup(title)!=null->1
            action || plays.containsMatchIn(if(league=="Wrestling")title.replace("Knockouts Division","Division",true) else title)->4
            else->null
        }
    }
    internal fun isCandidate(title:String)=title.isNotBlank() && (rank(title,"Broadcasters")!=null || ring.containsMatchIn(title) && duel.containsMatchIn(title))
    internal fun matchup(title:String):String? {
        // Associate participants only when the publisher names both in its title.
        for(part in title.split('|','•')){
            val label=part.trim().replace(Regex("""(?i)\s+(?:full game )?(?:highlights?|recap)\s*$"""),"")
            val teams=label.split(duel,limit=2)
            if(teams.size==2 && teams.all{it.length in 2..64 && it.any(Char::isLetter)})return label
        }
        return null
    }
    fun parse(xml:String,src:VideoSource,now:Long,games:List<Match> = emptyList()):List<Highlight> {
        return parse(Jsoup.parse(xml,"",Parser.xmlParser()),src,now,games)
    }
    fun parse(doc:org.jsoup.nodes.Document,src:VideoSource,now:Long,games:List<Match>):List<Highlight>{
        val feed=doc.children().firstOrNull{it.tagName()=="feed"}
            ?:throw IllegalArgumentException("Invalid feed")
        fun org.jsoup.nodes.Element.field(name:String)=children().firstOrNull{it.tagName()==name}?.text().orEmpty()
        if(src.playlist!=null)require(feed.field("yt:playlistId")==src.playlist)
        require(feed.field("yt:channelId") in setOf(src.channel,src.channel.drop(2)))
        return feed.children().toList().filter{it.tagName()=="entry"}.mapNotNull { e->
            val id=e.field("yt:videoId")
            val title=e.field("title").trim()
            val date=HighlightFreshness.instant(e.field("published"))
            val entryChannel=e.field("yt:channelId")
            // Feed-level identity is mandatory above. An absent repeated channel
            // field is not a contradiction, but an explicit different ID is.
            if(!videoId.matches(id) || (entryChannel.isNotBlank() && entryChannel !in setOf(src.channel,src.channel.drop(2))) ||
                title.isEmpty() || exclude.containsMatchIn(title) ||
                (date!=null && !HighlightFreshness.eligible(date,now))) return@mapNotNull null
            if(src.league=="NBA" && Regex("""(?i)\b(WNBA|G League|NBA 2K|HS hoops|Adidas 305)\b""").containsMatchIn(title))return@mapNotNull null
            val priority=rank(title,src.league)?:return@mapNotNull null
            val thumbnail=e.getElementsByTag("media:thumbnail").firstOrNull()?.attr("url").orEmpty()
            val image=thumbnail.takeIf{it.startsWith("https://i.ytimg.com/") || it.startsWith("https://i1.ytimg.com/") || it.startsWith("https://i2.ytimg.com/") || it.startsWith("https://i3.ytimg.com/") || it.startsWith("https://i4.ytimg.com/")}.orEmpty()
            val duration=e.getElementsByTag("media:content").firstOrNull()?.attr("duration")?.toIntOrNull()?.takeIf{it>0}
            val description=e.getElementsByTag("media:description").firstOrNull()?.wholeText().orEmpty()
            val recorded=e.field("yt:recorded")
            val league=if(src.league=="Broadcasters")broadcasterLeague(title)?:src.league else src.league
            val proof=HighlightFreshness.evidence(title,description,recorded,date,now,league,games,priority<4)?:return@mapNotNull null
            val game=proof.game?.let{HighlightGame(it.id,it.highlightLeague,it.first.name,it.second.name)}
            if(league=="Broadcasters" && game==null && !e.hasAttr("niteowl-event-time"))return@mapNotNull null
            Highlight(id,title,src,date?:proof.at,image.ifEmpty{"https://i.ytimg.com/vi/$id/hqdefault.jpg"},duration,priority,matchup(title),proof.at,game,proof.from,proof.basis,league.takeIf{it!=src.league},proof.participants)
        }
    }
    private val broadcastNames=listOf(
        "NCAA" to Regex("""(?i)\b(NCAA|college (?:basketball|football)|March Madness)\b"""),
        "WNBA" to Regex("""(?i)\bWNBA\b"""), "NBA" to Regex("""(?i)\bNBA\b"""),
        "NFL" to Regex("""(?i)\bNFL\b"""),"NHL" to Regex("""(?i)\bNHL\b"""),
        "MLB" to Regex("""(?i)\bMLB\b"""),"UFC" to Regex("""(?i)\bUFC\b"""),
        "BKFC" to Regex("""(?i)\bBKFC\b"""),"Boxing" to Regex("""(?i)\bboxing\b"""),
        "Wrestling" to Regex("""(?i)\b(WWE|AEW|NJPW|TNA Wrestling)\b"""),
        "Soccer" to Regex("""(?i)\b(Champions League|Bundesliga|Premier League|LaLiga|Serie A|MLS|soccer)\b"""))
    private fun broadcasterLeague(title:String)=broadcastNames.firstOrNull{it.second.containsMatchIn(title)}?.first

    private val titleSeparators=Regex("[^\\p{L}\\p{N}]+")
    fun normalTitle(title:String)=title.lowercase(Locale.ROOT).replace(titleSeparators," ").trim()
    fun pacificDay(time:Long)=Math.floorDiv(time+GameCalendar.zone.getOffset(time),86400000L)

    fun catalog(videos:List<Highlight>,league:String,now:Long):HighlightSections {
        val today=pacificDay(now)
        val byQuality=compareBy<Highlight>{it.priority}.thenByDescending{it.duration?:0}.thenByDescending{it.published}
        val filtered=videos.asSequence().filter{(league==leagues.first() || it.league==league) && HighlightFreshness.eligible(it.eventAt,now)}
            .sortedWith(byQuality).distinctBy{it.id}.distinctBy{Triple(it.league,it.normalizedTitle,it.eventDay)}
            .distinctBy{video->
                // Multiple providers often upload the same whole-game package. Keep distinct player clips and plays.
                if(video.game!=null && video.priority<4)"game:"+video.game.id else "video:"+video.id
            }.toList()
        fun band(h:Highlight)=when{now-h.eventAt<HighlightFreshness.DAY->0;now-h.eventAt<3*HighlightFreshness.DAY->1;else->2}
        val ordered=filtered.sortedWith(compareBy<Highlight>(::band).thenByDescending{it.eventDay}.thenBy{it.priority}.thenByDescending{it.eventAt}.thenByDescending{it.published})
        val todayItems=ordered.filter{it.eventDay==today && pacificDay(it.periodStart)==today}
        val mixed=league==leagues.first() && todayItems.map{it.league}.distinct().size<3 &&
            ordered.any{it.league !in todayItems.map(Highlight::league)}
        val candidates=if(mixed)ordered else todayItems.ifEmpty{ordered}
        val count=minOf(8,candidates.size,if(ordered.size<2)ordered.size else ordered.size-1)
        val featured=ArrayList<Highlight>(count)
        for(tier in candidates.groupBy(::band).values){
            val picks=if(league==leagues.first())tier.distinctBy{it.league}+tier else tier
            for(item in picks)if(featured.size<count && item !in featured)featured.add(item)
            if(featured.size==count)break
        }
        val ids=featured.mapTo(hashSetOf()){it.id}
        return HighlightSections(featured,ordered.filterNot{it.id in ids},featured.any{it.eventDay!=today || pacificDay(it.periodStart)!=today})
    }
    fun duration(seconds:Int)=if(seconds>=3600)String.format(Locale.US,"%d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
        else String.format(Locale.US,"%d:%02d",seconds/60,seconds%60)
}
