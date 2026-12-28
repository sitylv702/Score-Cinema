package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class ExpandedHighlightsTest {
    private val now=HighlightFreshness.instant("2026-12-07T15:00:00Z")!!
    private fun clip(league:String,title:String,date:String,description:String="",games:List<Match> = emptyList()):Highlight?{
        val source=VideoSource(league,"Official", "UCabc")
        val xml="""<feed><yt:channelId>UCabc</yt:channelId><entry><yt:videoId>video_12345</yt:videoId><title>${org.jsoup.nodes.Entities.escape(title)}</title><published>$date</published><media:description>${org.jsoup.nodes.Entities.escape(description)}</media:description></entry></feed>"""
        return HighlightCatalog.parse(xml,source,now,games).singleOrNull()
    }
    private fun nfl(id:String,a:String,b:String,start:String)=Match(id,"NFL",HighlightFreshness.instant(start)!!,Side(a,a),Side(b,b),"post","Final",emptyList(),eventTitle="Week 13")
    @Test fun datedCompilationsAndWeekdayPackagesDoNotRequireOneGame(){
        val nba=clip("NBA","NBA's Top 10 Plays of the Night | December 6, 2026","2026-12-07T04:00:00Z")!!
        assertEquals("20261206",ScheduleDates.key(nba.eventAt))
        val games=listOf(nfl("NFL/1","Chargers","Buccaneers","2026-12-06T18:00:00Z"),nfl("NFL/2","Texans","Steelers","2026-12-07T01:00:00Z"))
        val recap=clip("NFL","Best Plays From Sunday! | 2026 NFL Season Week 13","2026-12-07T05:00:00Z",games=games)!!
        assertEquals(games.last().start,recap.eventAt);assertEquals(games.first().start,recap.periodStart)
        assertNull(clip("NFL","Best Plays From Sunday! | 2026 NFL Season Week 11","2026-12-07T05:00:00Z",games=games))
        assertNull(clip("NFL","Kellen Moore Recaps Saints' Loss to Packers | December 6, 2026","2026-12-07T05:00:00Z"))
    }
    @Test fun actualDatedShortsAndWrestlingTournamentHaveTrustworthyDates(){
        val wrestling=clip("Wrestling","Nick Wayne vs The Jet in Continental Classic Gold League Match | AEW Collision, 12/5/26","2026-12-06T03:50:06Z")
        assertEquals("20261205",ScheduleDates.key(wrestling!!.eventAt))
        val boxer=clip("Boxing","Conah Walker SPARKS OUT Alexis Rocha In Two Rounds","2026-12-05T21:47:58Z","Walker wins in Wolverhampton on Saturday 5 December 2026. A world title awaits in 2027.")
        assertEquals("20261205",ScheduleDates.key(boxer!!.eventAt))
        assertNull(clip("Boxing","Cotto scores the knockout","2026-12-07T13:00:00Z"))
        assertNull(clip("UFC","Alex Pereira vs Israel Adesanya | FULL FIGHT","2026-12-07T13:00:00Z"))
    }
    @Test fun disjointShelvesKeepOtherSportsAndDifferentPlaysFromOneGame(){
        val old=now-4*HighlightFreshness.DAY
        val nfl=VideoSource("NFL","NFL","NFL");val game=HighlightGame("NFL/1","NFL","Houston","Pittsburgh")
        val all=(1..10).map{Highlight("n$it","Play $it",nfl,now,"",0,4,eventAt=old,game=game)}
        val nba=Highlight("nba","NBA full game",VideoSource("NBA","NBA","NBA"),now,"",0,1,eventAt=old)
        val list=HighlightCatalog.catalog(all+nba,"All Highlights",now)
        assertTrue(list.latest)
        assertTrue(list.top.take(2).any{it.id=="nba"})
        assertEquals(11,(list.top+list.recent).map{it.id}.distinct().size)
        assertTrue(list.recent.isNotEmpty())
        val tiny=HighlightCatalog.catalog(all.take(2),"NFL",now)
        assertEquals(1,tiny.top.size);assertEquals(1,tiny.recent.size)
    }
}
