package com.niteowltv.ondemand

import org.junit.Assert.*
import org.junit.Test

class EpisodeIdentityTest {
    private val daily = EpisodeIdentity("Episode 145", "2026-12-07", 28, 145)
    private fun choose(a:EpisodeIdentity, vararg rows:EpisodeIdentity) = a.select(rows.toList(), { it }, true)

    @Test fun yearBasedDailyRequiresUniqueBroadcast(){
        val yearly = EpisodeIdentity("Episode 312", daily.date, 2026, 312)
        assertEquals(yearly,choose(daily,yearly))
        assertNull(choose(daily,yearly,yearly.copy(number=313)))
        assertNull(choose(daily,yearly.copy(date="2026-12-06")))
    }
    @Test fun reunionPartsAndSpecialsStayDistinct(){
        val third=EpisodeIdentity("Reunion Part 3","2026-08-23",17,20)
        assertNull(choose(third,third.copy(title="Reunion Part 2")))
        assertEquals(third,choose(third,third.copy(title="Reunion Part 1"),third))
        assertNull(choose(third,third.copy(title="Special")))
    }
    @Test fun conflictingDatesOverrideExternalId(){
        val id=daily.copy(ids=setOf("tvdbEpisode:22"))
        assertNull(choose(id,id.copy(date="2026-12-06")))
    }
    @Test fun absoluteNumberNeedsIndependentEvidence(){
        val ep=EpisodeIdentity("Homecoming","",null,null,111)
        val absolute=ep.copy(season=3,number=10)
        assertEquals(absolute,choose(ep,absolute))
        assertNull(choose(ep,absolute.copy(title="Leaving Town")))
    }
    @Test fun globalEpisodeIdsUseActualImdbSeriesAndCoordinates(){
        assertEquals("tt1234567:8:1",SourceIdentity.imdbVideoId(listOf("tmdb:42","tt1234567"),8,1))
        assertEquals("tt1234567:0:1",SourceIdentity.imdbVideoId(listOf("tt1234567"),0,1))
        assertNull(SourceIdentity.imdbVideoId(listOf("maze:123"),8,1))
        assertNull(SourceIdentity.imdbVideoId(listOf("tt1234567"),8,0))
        assertNull(SourceIdentity.imdbVideoId(listOf("tt1234567"),-1,1))
        assertNull(SourceIdentity.imdbVideoId(listOf("tt1234567"),null,1))
    }
    @Test fun internationalEditionAliasesRequireIdentifiedImdbEpisode(){
        assertTrue(PlaybackLookup.filenameMatchesSeries("The.Circle.US.S08E01.WEB-DL.mkv","The Circle",true))
        assertTrue(PlaybackLookup.filenameMatchesSeries("The.Circle.FR.S08E01.WEB-DL.mkv","The Circle",true))
        assertTrue(PlaybackLookup.filenameMatchesSeries("The.Circle.Australia.S08E01.mkv","The Circle",true))
        assertFalse(PlaybackLookup.filenameMatchesSeries("The.Circle.US.S08E01.WEB-DL.mkv","The Circle"))
        assertFalse(PlaybackLookup.filenameMatchesSeries("Another.Series.US.S08E01.mkv","The Circle",true))
        val episode=EpisodeIdentity("Welcome to the Circle","",8,1)
        assertFalse(PlaybackLookup.agrees("The.Circle.US.S08E02.1080p",episode))
        assertTrue(PlaybackLookup.agrees("The.Circle.US.S08E01.1080p",episode))
    }
    @Test fun embeddedFileCoordinatesAndDatesRejectWrongMedia(){
        assertFalse(PlaybackLookup.filenameMatchesSeries("Another.Series.S28E145.mp4","NFL Live"))
        assertTrue(PlaybackLookup.filenameMatchesSeries("ESPN.NFL.Live.S28E145.mp4","NFL Live"))
        assertTrue(PlaybackLookup.agrees("NFL.Live_S28E145_2026.12.07",daily))
        assertFalse(PlaybackLookup.agrees("NFL.Live_S28E144",daily))
        assertFalse(PlaybackLookup.agrees("NFL Live 2026-12-08",daily))
    }
}

