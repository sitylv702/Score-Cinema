package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// Reduced TVmaze schedules for 2026-12-14. TVmaze, CC BY-SA 4.0.
// https://api.tvmaze.com/schedule?country=US&date=2026-12-14
// https://api.tvmaze.com/schedule/web?date=2026-12-14
class FactualCatalogTest {
    private fun fixture(key:String)=JSONArray(javaClass.getResourceAsStream("/factual/$key.json")!!.bufferedReader().use{it.readText()})
    private fun checkSchedule(key:String){
        val raw=fixture(key)
        fun show(i:Int):JSONObject=raw.getJSONObject(i).let{it.optJSONObject("show")?:it.getJSONObject("_embedded").getJSONObject("show")}
        val data=FactualCatalog.compact(key,raw)
        val shows=arrayObjects(data.getJSONArray("shows"))
        assertEquals(3,shows.size)
        assertEquals(show(0).getInt("id"),shows[0].getInt("id"))
        assertFalse(shows[0].has("name"))
        assertEquals("Reality",shows[1].getString("type"))
        assertEquals("Documentary",shows[2].getString("type"))
        val dates=data.getJSONArray("episodes")
        assertEquals(2,dates.length())
        for(i in 1..2){
            val ep=raw.getJSONObject(i)
            val row=dates.getJSONArray(i-1)
            assertEquals(show(i).getInt("id"),row.getInt(0))
            assertEquals(ep.getString("airdate"),row.getString(1))
            assertEquals(ep.optInt("season"),row.getInt(2))
            assertEquals(ep.optInt("number"),row.getInt(3))
            assertEquals(ep.optString("airstamp",""),row.getString(5))
        }
    }
    @Test fun webScheduleKeepsSeriesIdentity(){checkSchedule("web")}
    @Test fun networkScheduleKeepsSeriesIdentity(){checkSchedule("air")}
    @Test fun repeatedResultsAreOneSeries(){
        val v=fixture("air").getJSONObject(1)
        val series=v.getJSONObject("show")
        for((mode,entry) in listOf("search" to v,"index" to series)){
            val data=FactualCatalog.compact(mode,JSONArray(listOf(entry,entry)))
            assertEquals(1,data.getJSONArray("shows").length())
            assertEquals(0,data.getJSONArray("episodes").length())
        }
    }
}
