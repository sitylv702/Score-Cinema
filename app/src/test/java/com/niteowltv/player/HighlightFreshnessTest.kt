package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class HighlightFreshnessTest {
    private val now=GameCalendar.instant("2026-12-07T08:02:00Z")!!
    private fun clip(title:String,recorded:String="",description:String="",league:String="UFC",games:List<Match> = emptyList())=
        HighlightFreshness.verify(title,description,recorded,now,now,league,games)
    @Test fun uploadAndRepostCannotProveEvent(){
        for(title in listOf("Fighter One vs Fighter Two | Highlights","UFC 200 highlights | Uploaded December 7, 2026","Fighter One vs Fighter Two | November 29, 2026 Highlights"))
            assertNull(clip(title))
        for(title in listOf("On This Day","Classic","Archive","Free Fight","Throwback","Reposted"))
            assertNull(clip("$title: Fighter One vs Fighter Two Highlights","2026-12-07T08:00:00Z"))
        assertNull(clip("1999 Finals highlights","2026-12-07T08:00:00Z"))
    }
    @Test fun cutoffAndPacificMidnight(){
        assertNull(clip("Match Highlights","2026-11-30T08:02:00Z"))
        assertNotNull(clip("Match Highlights","2026-11-30T08:02:01Z"))
        val t=clip("Game Highlights",description="Game played: 2026-12-07T07:59:00Z")!!
        val u=clip("Game Highlights",description="Game played: 2026-12-07T08:01:00Z")!!
        val source=HighlightCatalog.sources.first()
        fun v(id:String,at:Long)=Highlight(id,"Highlight $id",source,now,"",null,0,eventAt=at)
        val (today,recent)=HighlightCatalog.catalog(listOf(v("one",t),v("two",u),v("one",t)),"NFL",now)
        assertEquals(listOf("two"),today.map{it.id});assertEquals(listOf("one"),recent.map{it.id})
        assertFalse(HighlightFreshness.eligible(t,t+HighlightFreshness.WINDOW))
        assertEquals("20260307",ScheduleDates.key(GameCalendar.instant("2026-03-08T07:59:00Z")!!))
    }
    @Test fun datedMatchResolvesScheduleAndAmbiguity(){
        val played=now-3600000
        val game=Match("one","NBA",played,Side("Boston Celtics","BOS"),Side("LA Lakers","LAL"),"post","Final",emptyList())
        val title="Celtics vs Lakers | Full Game Highlights | December 6, 2026"
        assertEquals(played,clip(title,league="NBA",games=listOf(game)))
        assertNull(clip(title,league="NBA",games=listOf(game,game.copy(id="two",start=played-1))))
        assertNull(clip("UFC 250 Highlights | June 6, 2020 | December 6, 2026"))
        assertNull(clip("UFC 250 Highlights","2026-12-08T08:02:00Z"))
    }
}
