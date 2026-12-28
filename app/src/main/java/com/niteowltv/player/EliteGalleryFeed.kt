package com.niteowltv.player

import org.jsoup.Jsoup
import org.jsoup.parser.Parser

/** Publication time belongs to the clip. It is never substituted for a game date. */
internal object EliteGalleryFeed {
    val sections=listOf("All Videos","Game Recaps","Top Plays","Interviews")
    private val interview=Regex("""(?i)\b(interviews?|media (availability|day|session)|press (conference|conf)|(?:pre|post)[- ]?game (sound|media|comments|reaction|scrum)|speaks? (?:with|to)|one.on.one|locker room sound|meets the media|talks (?:about|to))\b""")
    private val recap=Regex("""(?i)\b(recaps?|game highlights|condensed game|extended highlights|full highlights|race highlights)\b|^highlights?\s*[:|]""")
    private val play=Regex("""(?i)\b(top \d+|plays?|assists?|dunks?|slams?|touchdowns?|saves?|goals?|steals?|buzzer.beater|knockouts?|home runs?|pts|threes)\b""")
    fun category(h:Highlight):Int=when {
        interview.containsMatchIn(h.title)->3
        recap.containsMatchIn(h.title) || h.priority in 0..3->1
        h.priority==4 || play.containsMatchIn(h.title)->2
        else->0
    }
    private val publishers by lazy{(HighlightCatalog.sources+HighlightCoverage.teamPublishers).distinctBy{it.key}}
    val leagues by lazy{HighlightCatalog.leagues.drop(1).filter{l->publishers.any{it.league==l}}}
    fun sport(l:String)=when(l){
        "NFL"->"Football";"NBA","WNBA"->"Basketball";"NHL"->"Hockey";"MLB"->"Baseball"
        "UFC","MMA","BKFC","Boxing","Wrestling"->"Combat Sports"
        "NCAA"->"College Sports"
        else->l
    }
    fun sources(allowed:List<String>,club:TeamHighlights?):List<VideoSource>{
        val byLeague=publishers.filter{it.league in allowed && it.team==null}.groupBy{it.league}
        val team=club?.let{t->publishers.filter{it.league==t.league && it.team!=null &&
            GameBroadcasts.normal(it.team)==GameBroadcasts.normal(t.name)}}.orEmpty()
        val primary=byLeague.values.map{it.first()}
        // One primary feed per sport in the combined view. Avoid fan-out to every franchise.
        return (team+primary+if(allowed.size==1)byLeague.values.flatten().take(5) else emptyList()).distinctBy{it.key}
    }
    fun parse(raw:String,source:VideoSource,now:Long):List<Highlight>{
        val feed=Jsoup.parse(raw,"",Parser.xmlParser()).children().first{it.tagName()=="feed"}
        fun org.jsoup.nodes.Element.field(tag:String)=children().firstOrNull{it.tagName()==tag}?.text().orEmpty().trim()
        val channels=setOf(source.channel,source.channel.drop(2))
        require(feed.field("yt:channelId") in channels)
        return feed.children().toList().filter{it.tagName()=="entry"}.mapNotNull {e->
            val id=e.field("yt:videoId")
            val title=e.field("title")
            val published=HighlightFreshness.instant(e.field("published"))?:return@mapNotNull null
            if(published !in 1..now || !HighlightCatalog.videoId.matches(id) || title.isBlank() ||
                e.field("yt:channelId").let{it.isNotEmpty() && it !in channels})return@mapNotNull null
            val seconds=e.getElementsByTag("media:content").firstOrNull()?.attr("duration")?.toIntOrNull()?.takeIf{it in 1..86400}
            Highlight(id,title,source,published,"https://i.ytimg.com/vi/$id/hqdefault.jpg",seconds,
                HighlightCatalog.rank(title,source.league)?:5,HighlightCatalog.matchup(title),dateBasis="publisher upload")
        }.distinctBy{it.id}
    }
}
