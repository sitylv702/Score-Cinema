package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class WeekLifecycleTest {
    @Test fun spotlightKeepsPendingAndFinalAcrossBoundary(){
        val at=1800000000000L
        val pins=SportsFollows.Selections(emptySet(),emptySet(),setOf("NFL"))
        val game=Match("NFL/19","NFL",at,Side("Patriots","NE"),Side("Bills","BUF"),"pre","Scheduled",emptyList(),verifiedAt=at-1000)
        fun list(g:Match,t:Long)=weeklyGames(listOf(g.asEvent(t)),pins,t,WeekFilter.ALL)
        for (state in listOf("pre","delayed","in","unconfirmed")){
            val g=game.copy(state=state)
            for(t in listOf(at-1,at,at+1,at+600000))assertEquals(g.id,list(g,t).single().id)
        }
        val final=game.copy(state="post",end=at+10000,verifiedAt=at+10000)
        assertEquals(game.id,list(final,final.end+299999).single().id)
        assertTrue(list(final,final.end+300000).isEmpty())
        assertTrue(list(game.copy(state="cancelled"),at).isEmpty())
    }
}
