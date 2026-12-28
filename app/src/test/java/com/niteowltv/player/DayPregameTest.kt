package com.niteowltv.player

import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Replay the recorded TOR/CHA market. Only timing, status and missing fields are varied. */
class DayPregameTest {
    private val start=requireNotNull(GameCalendar.instant("2026-12-15T00:00Z"))
    private val at=start-3600000L
    private val game=Match("NBA/401910104","NBA",start,Side("Toronto","TOR",teamId="28"),
        Side("Charlotte","CHA",teamId="30"),"pre","",emptyList())
    private val doc get()=JSONObject(File("src/test/resources/refine/nbasum.json").readText())
    private val feed get()=requireNotNull(DayInsights.read(game,doc,at))
    private val live=game.copy(state="in",period=3,first=game.first.copy(score="72"),
        second=game.second.copy(score="70"),verifiedAt=start+5400000L)

    @Test fun recordSurvivesKickoffEmptyRefreshFailureAndStaleScore(){
        val snapshot=feed
        val (saved,markets)=DayPregame.resolve(game,at,null,snapshot)
        assertNotNull(saved)
        assertEquals("TOR -1.5   |   CHA +1.5",markets?.spread)
        assertEquals("TOR -110   |   CHA -108",markets?.money)
        assertEquals("O/U  211.5",markets?.total)
        assertEquals("Pregame close",markets?.label)
        val empty=snapshot.copy(pregame=false,lines=null,checked=live.verifiedAt)
        for(reply in listOf(empty,null)){
            val (_,after)=DayPregame.resolve(live,live.verifiedAt+60000,saved,reply)
            assertEquals(markets,after)
        }
        assertEquals(snapshot.lines,snapshot.forGame(live,live.verifiedAt).lines)
    }

    @Test fun partialRefreshPreservesMissingFieldsAndRejectsOlderOrOpeningPrices(){
        val state=feed
        val line=requireNotNull(state.lines)
        val partial=state.copy(lines=line.copy(money=null,total=null),checked=at+1000)
        val known=DayPregame.resolve(game,at,null,state).first
        val (record,all)=DayPregame.resolve(game,at+1000,known,partial)
        assertEquals(line,all)
        assertEquals(record,DayPregame.resolve(game,at+2000,record,state).first)
        val opening=state.copy(lines=line.copy(label="Pregame open"),checked=at+3000)
        assertEquals(record,DayPregame.resolve(game,at+3000,record,opening).first)
        val (_,only)=DayPregame.resolve(game,at+1000,null,partial)
        assertNull(only?.money)
        assertNull(only?.total)
        assertEquals(line.spread,only?.spread)
    }

    @Test fun eventTeamOrderLeagueAndRescheduleAreIsolated(){
        val original=feed
        val record=DayPregame.resolve(game,at,null,original).first
        for(other in listOf(game.copy(id="NBA/100"),game.copy(league="NFL"),
            game.copy(first=game.second,second=game.first),game.copy(start=start+60000),
            game.copy(first=game.first.copy(teamId="")))){
            assertNotEquals(DayPregame.key(game),DayPregame.key(other))
            assertNull(DayPregame.resolve(other,at,record,original).second)
            assertNull(original.forGame(other,at).lines)
        }
        assertNull(DayInsights.read(game.copy(start=start+60000),doc,at))
        assertNull(DayPregame.resolve(live,start+48*3600000L+1,record,null).second)
    }

    @Test fun neverSubstituteLiveOrUnverifiedOdds(){
        val original=feed
        val line=requireNotNull(original.lines)
        val record=DayPregame.resolve(game,at,null,original).first
        val playing=original.copy(pregame=false,checked=live.verifiedAt,
            lines=line.copy(label="Live odds",timestamp=live.verifiedAt))
        assertNull(DayPregame.resolve(live,live.verifiedAt,null,playing).second)
        assertNull(DayPregame.resolve(live,live.verifiedAt,"malformed",null).second)
        assertNull(DayPregame.resolve(game,at-1,null,original).second)
        assertEquals(line,DayPregame.resolve(live,live.verifiedAt,record,playing).second)
        assertEquals(line,DayPregame.resolve(live,live.verifiedAt,null,playing.copy(pregameLines=line)).second)
    }
}
