package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File

class FightDataTest {
    private val now=GameCalendar.instant("2026-12-03T19:00Z")!!
    private val slot=Station("Arena HD","Sport PPV","arena","https://example.invalid/arena")
    private fun source()=File("src/main/assets/fight_ufc.json").readText()
    @Test fun sportsRouteOrder(){assertEquals(listOf("All Sports","Game Day",FIGHT,"NFL"),FightData.order(listOf("NFL","All Sports","Game Day")))}
    @Test fun capturedCardPreservesVenueStartAndNames(){
        val raw=JSONObject(source()).getJSONArray("events").getJSONObject(0)
        val f=FightData.parse(source(),"UFC",now).first{it.id.endsWith(raw.getString("id"))}
        assertEquals(raw.getString("name"),f.title);assertEquals(raw.getJSONArray("competitions").length(),f.card.size)
        assertEquals("ANB Arena",f.venue);assertEquals("Sat 07:00 PST",GameCalendar.format(f.start,"EEE HH:mm z"))
        assertTrue(f.card.any{it.section=="Main event"});assertTrue(f.card.all{it.result.isEmpty()});assertEquals("UPCOMING",f.state)}
    @Test fun elapsedScheduledStartDoesNotMeanLive(){val f=FightData.parse(source(),"UFC",GameCalendar.instant("2026-12-05T15:05Z")!!).first{it.card.isNotEmpty()};assertEquals("AWAITING UPDATE",f.state)}
    @Test fun cancelledPostponedAndClosedAreExplicit(){
        for((sourceStatus,expected) in listOf("STATUS_CANCELED" to "CANCELLED","STATUS_POSTPONED" to "POSTPONED","STATUS_FINAL" to "FINAL")){
            val j=JSONObject(source());val e=j.getJSONArray("events").getJSONObject(0)
            e.getJSONObject("status").getJSONObject("type").put("name",sourceStatus).put("state",if(expected=="FINAL")"post" else "pre")
            assertEquals(expected,FightData.parse(j.toString(),"UFC",now).first{it.card.isNotEmpty()}.state)
        }}
    @Test fun namedEpgMatchesDistinctSegmentsAndRejectsMovieOrGenericPpv(){
        val f=Fight("u","UFC 501","UFC",now,"MAIN CARD LIVE",verifiedAt=now)
        val prelim=slot.copy(name="Arena 2",url="https://example.invalid/2")
        val movie=slot.copy(name="PPV Movies",url="https://example.invalid/3")
        val generic=slot.copy(name="PPV 4",url="https://example.invalid/4")
        val main=Show(now-1,now+60000,"UFC 501 Main Card","Sports")
        val shows=mapOf(slot.key to listOf(main),prelim.key to listOf(main.copy(title="UFC 501 Prelims")),movie.key to listOf(main))
        assertEquals(listOf("Preliminary card"),FightData.broadcasts(f.copy(state="PRELIMS LIVE"),listOf(slot,prelim,movie,generic),shows,now).map{it.segment})
        assertEquals(listOf("Main card"),FightData.broadcasts(f,listOf(slot,prelim,movie,generic,slot),shows,now).map{it.segment})
        assertTrue(FightData.broadcasts(f.copy(state="CANCELLED"),listOf(slot),shows,now).isEmpty())
        assertTrue(FightData.broadcasts(f.copy(title="UFC 50"),listOf(slot),shows,now).isEmpty())}
    @Test fun scheduleCannotBeCreatedByFutureAiring(){
        val baseline=Fight("UFC/1","UFC 501","UFC",now+1000,"UPCOMING")
        val rows=listOf("FINAL","CANCELLED","POSTPONED","ON GUIDE","AWAITING UPDATE").mapIndexed{i,state->baseline.copy(id="$i",state=state)}
        val irrelevant=listOf("Countdown","Movie","Interview","Replay","Weekly Magazine").map{baseline.copy(id=it,title=it+" UFC 501")}
        assertEquals(listOf(baseline),FightData.visible(rows+irrelevant+baseline+baseline.copy(id="duplicate"),now))
        assertTrue(FightData.visible(listOf(baseline),now+2000).isEmpty())
    }
    @Test fun changedCardWithMissingDetailsStaysEmpty(){
        val j=JSONObject(source());j.getJSONArray("events").getJSONObject(0).remove("competitions")
        assertTrue(FightData.parse(j.toString(),"UFC",now).all{it.card.isEmpty()})}
    @Test fun allFourReminderTimesAreEpochBasedAcrossDst(){
        val start=GameCalendar.instant("2026-11-01T10:00Z")!!
        assertEquals(listOf(86400000L,3600000L,900000L,0L),FightReminders.offsets.map{start-FightReminders.target(start,it)})
        assertEquals("03:00 PDT",GameCalendar.format(FightReminders.target(start,1440),"HH:mm z"))}
}
