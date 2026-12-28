package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

/** Offline, fixed-clock replay through the production scoreboard and schedule adapters. */
class EventLifecycleTest {
    private val start=GameCalendar.instant("2026-12-21T03:00:00Z")!!
    private val hour=3_600_000L
    private fun body(name:String,first:String="14",second:String="10",parent:String="")=
        """{"events":[{"id":"901","date":"2026-12-21T03:00:00Z","status":{"type":{"name":"$parent"}},
           "competitions":[{"status":{"type":{"name":"$name"}},"competitors":[
           {"homeAway":"away","team":{"displayName":"Patriots","abbreviation":"NE"},"score":"$first"},
           {"homeAway":"home","team":{"displayName":"Bills","abbreviation":"BUF"},"score":"$second"}]}]}]}"""
    private fun row(name:String,at:Long=start,first:String="14",second:String="10",parent:String="")=
        Scoreboards.parse("NFL",body(name,first,second,parent)).single().copy(verifiedAt=at)
    private fun slate(g:Match)=Slate(listOf(g),0,false)
    private fun manualOnly(g:Match,at:Long){
        assertTrue(GameFinish.listed(g,at))
        assertTrue(g.canBrowseEarly(at))
        assertFalse(GuardianPro.live(g,at))
        assertFalse(GameFinish.selectable(g,at))
    }

    @Test fun kickoffAndExpiredEvidenceNeverInventAStatus(){
        val scheduled=row("STATUS_SCHEDULED",start-5000)
        for(at in listOf(start-1,start,start+1,start+60_000,start+10*hour)){
            val observed=ScoreVerification.snapshot(scheduled,scheduled.verifiedAt,at)
            assertEquals(scheduled.id,observed.id)
            manualOnly(observed,at)
            assertTrue(ScoreVerification.tracking(observed,at))
            assertNull(GameFinish.deadline(observed,at))
        }
        val delayed=ScoreVerification.reconcile(scheduled,row("STATUS_WEATHER_DELAY",start+hour))
        assertEquals("delayed",delayed.state)
        assertEquals("Weather delay",delayed.detail)
        manualOnly(delayed,start+9*hour)
        val at=start+9*hour
        val live=ScoreVerification.reconcile(delayed,row("STATUS_IN_PROGRESS",at))
        assertTrue(GuardianPro.live(live,at))
        assertEquals(scheduled.id,live.id)
        assertTrue(GameFinish.onDate(live,at,at))
        assertTrue(GameFinish.onDate(delayed,at,at))
    }

    @Test fun breaksAndOvertimeKeepTheCompletePairUntilBothScoresRefresh(){
        var game=row("STATUS_IN_PROGRESS")
        val breaks=listOf("STATUS_HALFTIME" to "Halftime","STATUS_INTERMISSION" to "Intermission",
            "STATUS_END_PERIOD" to "End of period","STATUS_END_OF_REGULATION" to "End of regulation",
            "STATUS_OVERTIME" to "Overtime","STATUS_EXTRA_INNINGS" to "Extra innings","STATUS_SHOOTOUT" to "Shootout")
        for((name,label) in breaks){
            val at=game.verifiedAt+60_000
            game=ScoreVerification.reconcile(game,row(name,at,"17",""))
            assertEquals(label,game.detail)
            assertEquals("14",game.first.score)
            assertEquals("10",game.second.score)
            assertTrue(name,GuardianPro.live(game,at))
            assertTrue(name,GameFinish.selectable(game,at))
        }
        val refreshed=ScoreVerification.reconcile(game,row("STATUS_IN_PROGRESS",game.verifiedAt+1,"17","13"))
        assertEquals("17",refreshed.first.score)
        assertEquals("13",refreshed.second.score)
        val different=row("STATUS_IN_PROGRESS",game.verifiedAt+1,"","").copy(id="NFL/other",second=Side("Jets","NYJ"))
        assertTrue(ScoreVerification.reconcile(game,different).first.score.isEmpty())
    }

    @Test fun missingResponsePreservesIdentityWithoutRefreshingLiveProof(){
        val live=row("STATUS_IN_PROGRESS")
        val offline=Slate(emptyList(),1,true)
        val retained=offline.retaining(slate(live),false,start+GuardianPro.FRESH_MS).events.single()
        assertTrue(GuardianPro.live(retained,start+GuardianPro.FRESH_MS))
        val expiredAt=start+GuardianPro.FRESH_MS+1
        val missing=offline.retaining(slate(retained),false,expiredAt).events.single()
        assertEquals(live.id,missing.id)
        assertEquals(live.verifiedAt,missing.verifiedAt)
        assertEquals("unconfirmed",missing.state)
        assertEquals("14",missing.first.score)
        manualOnly(missing,expiredAt)
        val hold=ScoreVerification.reconcile(missing,row("STATUS_RAIN_DELAY",expiredAt+1))
        val later=Slate(emptyList(),0,false).retaining(slate(hold),true,start+hour).events.single()
        assertEquals(hold,later)
        manualOnly(later,start+hour)
        val recovered=ScoreVerification.reconcile(later,row("STATUS_IN_PROGRESS",start+hour))
        assertTrue(GuardianPro.live(recovered,start+hour))
    }

    @Test fun confirmedFinalAfterAnExtendedHoldExpiresAtExactlyFiveMinutes(){
        val at=start+11*hour
        val hold=row("STATUS_WEATHER_DELAY",start+hour)
        val result=ScoreVerification.reconcile(hold,row("STATUS_WEATHER_DELAY",at,parent="STATUS_FINAL"))
        assertEquals("post",result.state)
        assertEquals(at,result.end)
        assertEquals(at+300000L,GameFinish.deadline(result,at))
        val stale=slate(row("STATUS_IN_PROGRESS",at+120000L)).retaining(slate(result),false,at+120000L)
        assertEquals(result,stale.events.single())
        val repeated=ScoreVerification.reconcile(result,row("STATUS_FINAL",at+200000L))
        assertEquals(at,repeated.end)
        val saved=GameFinish.cacheBody(body("STATUS_FINAL"),listOf(repeated))
        val restored=ScoreVerification.snapshot(Scoreboards.parse("NFL",saved).single(),at+240000L,at+240000L)
        assertEquals(at,restored.end)
        assertTrue(GameFinish.listed(restored,at+299999L))
        assertTrue(GameFinish.selectable(restored,at+299999L))
        assertFalse(GameFinish.listed(restored,at+300000L))
        assertFalse(GameFinish.selectable(restored,at+300000L))
        assertFalse(restored.canBrowseEarly(at+300000L))
        assertTrue(Slate(emptyList(),0,false).retaining(slate(restored),false,at+300000L).events.isEmpty())
    }

    @Test fun delaysAreDistinctFromCancellationPostponementAndReplay(){
        for(name in listOf("STATUS_DELAYED","STATUS_SUSPENDED","STATUS_RAIN_DELAY","STATUS_WEATHER_HOLD")){
            val g=row(name)
            assertEquals(name,"delayed",g.state)
            manualOnly(g,start)
        }
        for(name in listOf("STATUS_CANCELED","STATUS_POSTPONED","STATUS_REPLAY")){
            val g=row(name)
            assertFalse(name,g.canBrowseEarly(start))
            assertFalse(name,GameFinish.selectable(g,start))
        }
    }
}
