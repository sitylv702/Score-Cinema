package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DiscoveryRegressionTest {
    private val now=Instant.parse("2026-12-07T10:00:00Z").toEpochMilli()

    @Test fun allKnownMajorLeagueTeamsHaveDistinctOfficialPublishers(){
        val sources=(HighlightCoverage.teamPublishers+HighlightCatalog.sources.filter{it.team!=null})
        assertEquals(124,sources.map{it.key}.distinct().size)
        assertEquals(HighlightCoverage.teams.values.flatten().toSet(),sources.mapNotNull{it.team}.toSet())
        assertTrue(sources.all{it.channel.matches(Regex("UC[A-Za-z0-9_-]{22}"))})
    }

    @Test fun teamDiscoveryIsBalancedAndRotatesIntoMoreTeams(){
        val first=HighlightCoverage.discoverySources("All Highlights",emptyList(),emptyList(),emptySet())
        assertEquals(mapOf("NHL" to 5,"NFL" to 5,"NBA" to 5,"MLB" to 5),first.groupingBy{it.league}.eachCount())
        val previous=first.mapTo(hashSetOf()){it.key}
        val next=HighlightCoverage.discoverySources("All Highlights",emptyList(),emptyList(),previous)
        assertEquals(20,next.size)
        assertTrue(next.none{it.key in previous})
        val game=Match("NFL/100","NFL",now-1000,Side("Buffalo Bills","BUF"),Side("New England Patriots","NE"),"post","Final",emptyList())
        assertEquals(listOf("Buffalo Bills","New England Patriots"),
            HighlightCoverage.discoverySources("NFL",listOf(game),emptyList(),emptySet()).take(2).map{it.team})
    }

    @Test fun weeklyPlaylistFeedsUseDistinctCachesAndRetireAfterSeason(){
        val playlists=HighlightCoverage.supplements(now)
        val nfl=playlists.filter{it.league=="NFL"}
        assertTrue(nfl.size>1)
        assertTrue(nfl.all{it.channel==HighlightCatalog.sources.first().channel && it.url.endsWith("playlist_id="+it.key)})
        assertEquals(nfl.size,nfl.map{it.key}.distinct().size)
        assertTrue(HighlightCoverage.supplements(Instant.parse("2027-02-01T12:00:00Z").toEpochMilli()).none{it.key in nfl.map{v->v.key}})
    }

    @Test fun officialPastResultsIndexNeedsFightersDateAndResults(){
        val row="""<div class="events_item"><a data-event-label="See Results" data-event-context="BKFC FIGHT NIGHT HERSHEY PAGUE vs RICHMAN" href="/events/bkfc-fight-night-hershey"></a>
            <div fs-cmsfilter-field="fighterA">DUSTIN PAGUE</div><div fs-cmsfilter-field="fighterB">MIKE RICHMAN</div>
            <div data-event-date-est="">December 4, 2026 8:00 PM</div></div>"""
        val game=ScheduleStore.parseBkfcResults(row+row,now).single()
        assertEquals("BKFC/bkfc-fight-night-hershey",game.id)
        assertEquals(Instant.parse("2026-12-05T01:00:00Z").toEpochMilli(),game.start)
        assertEquals("post",game.state)
        assertTrue(ScheduleStore.parseBkfcResults(row.replace("See Results","Buy Tickets"),now).isEmpty())
    }
}
