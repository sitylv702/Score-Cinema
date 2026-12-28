package com.niteowltv.player

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DayInsightsTest{
    private val at=DayReplay.at
    private val game=DayReplay.games().first()
    private val doc get()=DayReplay.data(game)
    private fun first(d:JSONObject)=d.getJSONArray("pickcenter").getJSONObject(0)
    @Test fun recordedTwoWayForecastAndClose(){
        val data=requireNotNull(DayInsights.read(game,doc,at))
        assertNull("In-play model must not be labeled pregame",data.awayPercent)
        val prices=requireNotNull(data.lines)
        assertEquals("Pregame close",prices.label)
        assertEquals("BUF -2.5   |   NE +2.5",prices.spread)
        assertEquals("BUF -142   |   NE +120",prices.money)
        assertEquals("O/U  49.5",prices.total)
        assertNull(prices.timestamp)
    }
    @Test fun requiresExactGameAndSides(){
        assertNull(DayInsights.read(game.copy(id="NFL/0"),doc,at))
        assertNull(DayInsights.read(game.copy(first=game.second,second=game.first),doc,at))
        assertNull(DayInsights.read(game.copy(state="post"),doc,at))
        assertNull(DayInsights.read(game,doc,at+GuardianPro.FRESH_MS+1))
        val swapped=doc
        first(swapped).getJSONObject("awayTeamOdds").put("teamId",game.second.teamId)
        assertNull(DayInsights.read(game,swapped,at)?.lines)
    }
    @Test fun staleOrMissingProbabilityStaysEmpty(){
        val old=doc
        old.getJSONArray("winprobability").getJSONObject(0).put("playId","different")
        assertNull(DayInsights.read(game,old,at)?.awayPercent)
        val partial=doc.apply{remove("winprobability");remove("pickcenter")}
        val empty=requireNotNull(DayInsights.read(game,partial,at))
        assertNull(empty.awayPercent);assertNull(empty.lines)
        val cached=requireNotNull(DayInsights.read(game,doc,at))
        assertNull(cached.forGame(game.copy(first=game.first.copy(score="")),at).awayPercent)
        assertNull(cached.forGame(game,at+46000).awayPercent)
        assertNull(cached.forGame(game.copy(id="NFL/0"),at).lines)
        val missingTie=doc
        missingTie.getJSONArray("winprobability").getJSONObject(0).remove("tiePercentage")
        assertNull(DayInsights.read(game,missingTie,at)?.awayPercent)
    }
    @Test fun noPredictionForDrawOrMismatchedScore(){
        val other=doc
        other.getJSONArray("winprobability").getJSONObject(0).put("tiePercentage",.01)
        assertNull(DayInsights.read(game,other,at)?.awayPercent)
        assertNull(DayInsights.read(game.copy(first=game.first.copy(score="")),doc,at)?.awayPercent)
    }
    @Test fun sameIdCannotReuseReversedTeamsOrAnOldPeriod(){
        val data=requireNotNull(DayInsights.read(game,doc,at))
        assertNull(data.forGame(game.copy(first=game.second,second=game.first),at).lines)
        assertNull(data.forGame(game.copy(start=game.start+60000),at).awayPercent)
        val later=data.forGame(game.copy(period=game.period+1),at)
        assertNull(later.awayPercent);assertEquals("Pregame close",later.lines?.label)
    }
    @Test fun invalidSpreadCannotHideOtherMarkets(){
        val sample=doc
        val spread=first(sample).getJSONObject("pointSpread")
        spread.getJSONObject("away").put("close",spread.getJSONObject("home").getJSONObject("close"))
        val data=requireNotNull(DayInsights.read(game,sample,at))
        assertNull(data.lines?.spread);assertNotNull(data.lines?.money);assertNotNull(data.lines?.total)
        assertNull(data.awayPercent)
    }
    @Test fun priceStageAndTimeRequired(){
        // Exercise field validation by relocating the recorded quote, without inventing a line.
        val sample=doc
        val market=first(sample)
        val total=market.getJSONObject("total")
        market.remove("moneyline");market.remove("pointSpread")
        for(side in listOf("over","under"))total.getJSONObject(side).apply{put("live",remove("close"))}
        assertNull(DayInsights.read(game,sample,at)?.lines)
        market.put("isLive",true)
        assertNull(DayInsights.read(game,sample,at)?.lines)
        market.put("lastUpdated",DayReplay.input.getString("at"))
        val checked=requireNotNull(DayInsights.read(game,sample,at))
        assertEquals("Live odds",checked.lines?.label)
        assertNull(checked.forGame(game,at+46000).lines)
        market.put("lastUpdated","invalid")
        assertNull(DayInsights.read(game,sample,at)?.lines)
    }
}
