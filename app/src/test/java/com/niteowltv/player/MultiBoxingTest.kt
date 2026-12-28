package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class MultiBoxingTest {
    @Test fun circularNavigationStaysInTheLayout(){
        for(size in MultiLayout.sizes){
            val slots=setOf(0,size-1,size+1)
            assertEquals(size-1,MultiLayout.cycle(0,size,slots,1))
            assertEquals(0,MultiLayout.cycle(size-1,size,slots,1))
            assertEquals(size-1,MultiLayout.cycle(0,size,slots,-1))
            assertEquals(0,MultiLayout.cycle(0,size,setOf(0),-1))
        }
    }
    @Test fun currentRegionalAlternativesRequireSameTeamsAndProgram(){
        val now=1740000000000L
        val a=Station("Home Sports","Sports","a","a-url")
        val b=a.copy(name="International Sports",id="b",url="b-url")
        val c=a.copy(name="Movie Network",id="c",url="c-url")
        val d=b.copy(name="Other sports",id="d",url="d-url")
        val p=Show(now-60000,now+60000,"NFL: Patriots vs Bills","NFL")
        val guide=mapOf(a.key to listOf(p),b.key to listOf(p),c.key to listOf(p.copy(category="Movie")),d.key to listOf(p.copy(title="NFL: Dolphins vs Bills")))
        assertTrue(MultiBroadcasts.find(a,listOf(a,b),guide,emptyList(),emptyList(),now).isEmpty())
        val game=Match("NFL/14","NFL",now-60000,Side("New England Patriots","NE"),
            Side("Buffalo Bills","BUF"),"in","Q1",emptyList(),verifiedAt=now)
        val result=MultiBroadcasts.find(a,listOf(a,b,b,c,d),guide,listOf(game),emptyList(),now)
        assertEquals(listOf(b),result)
        assertTrue(MultiBroadcasts.find(a,listOf(a,b),guide,emptyList(),emptyList(),now+90000).isEmpty())
    }
    @Test fun verifiedPrefightAndSameSegmentAlternatives(){
        val now=1740000000000L
        val event=Fight("u","UFC 501","UFC",now+60000,"UPCOMING")
        val channels=(0..3).map{Station("Arena $it","Sports","s$it","url$it")}
        val titles=listOf("UFC 501 prelims","UFC 501 prelims","UFC 501 Main Card","UFC 501 Replay")
        val guide=channels.zip(titles).associate{(s,title)->s.key to listOf(Show(now-60000,now+60000,title,"MMA"))}
        assertTrue(MultiBroadcasts.find(channels[0],channels,guide,emptyList(),listOf(event),now).isEmpty())
        val active=event.copy(state="PRELIMS LIVE",verifiedAt=now)
        assertEquals(listOf(channels[1]),MultiBroadcasts.find(channels[0],channels,guide,emptyList(),listOf(active),now))
        assertTrue(MultiBroadcasts.find(channels[0],channels,emptyMap(),emptyList(),listOf(event),now).isEmpty())
    }
    @Test fun calendarUnfoldingStatusDatesAndOfficialDuplicate(){
        val ics="""BEGIN:VEVENT
DTSTART;VALUE=DATE:20261212
SUMMARY:First Boxer vs Second Boxer (time TBA)
DESCRIPTION:Status: schedu
 led.
LOCATION:London\, UK
URL:https://www.boxingschedule.info/fights/test
STATUS:CONFIRMED
END:VEVENT"""
        val f=BoxingCalendar.parse(ics).single()
        assertTrue(f.dateOnly);assertEquals("London, UK",f.venue)
        assertEquals("First Boxer",f.card.single().a.name)
        assertTrue(BoxingCalendar.parse(ics.replace("CONFIRMED","CANCELLED")).isEmpty())
        assertTrue(BoxingCalendar.parse(ics.replace("schedu\n led","completed")).isEmpty())
        assertTrue(FightData.visible(listOf(f),f.start+172800000).isEmpty())
        val official=f.copy(id="official",promotion="Matchroom Boxing")
        assertEquals(listOf(official),FightData.visible(listOf(f,official),f.start-86400000))
    }
}
