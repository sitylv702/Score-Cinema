package com.niteowltv.player

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class GuideWindowTest {
    @Test fun editorialGapsAndExactBoundariesStayAccurate(){
        val a=Show(10,20,"One","","");val b=Show(25,40,"Two","","")
        val list=listOf(a,b)
        for(t in listOf(0L,20L,24L,40L))assertNull(GuideWindow.program(list,t))
        assertSame(a,GuideWindow.program(list,10));assertSame(b,GuideWindow.program(list,25))
        assertNull(GuideWindow.program(emptyList(),100))
    }
    @Test fun daySwitchKeepsPacificWallTimeAcrossBothDstBoundaries(){
        val f=SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).apply{timeZone=TimeZone.getTimeZone("America/Los_Angeles")}
        for((s,hours) in listOf("2026-03-07 12:00" to 23,"2026-10-31 12:00" to 25)){
            val start=f.parse(s)!!.time;val next=GuideWindow.day(start,1)
            assertEquals(hours*3600000L,next-start);assertEquals(start,GuideWindow.day(next,-1))
        }
    }
    @Test fun visibleListingsWakeAtBoundariesWithoutTreatingGapsAsPrograms(){
        val schedule=listOf(Show(10_000,20_000,"First",""),Show(25_000,60_000,"Second",""))
        assertEquals(10_000L,GuideWindow.nextChangeDelay(listOf(schedule),0))
        assertEquals(1_000L,GuideWindow.nextChangeDelay(listOf(schedule),19_000))
        assertEquals(5_000L,GuideWindow.nextChangeDelay(listOf(schedule),20_000))
        assertNull(GuideWindow.program(schedule,20_000))
        assertEquals("Second",GuideWindow.program(schedule,25_000)?.title)
        assertEquals(15_000L,GuideWindow.nextChangeDelay(listOf(schedule),25_000))
        assertEquals(15_000L,GuideWindow.nextChangeDelay(listOf(schedule),60_000))
    }
    @Test fun visibleStationWithSoonestChangeDeterminesWakeAndIdleIsBounded(){
        val first=listOf(Show(0,40_000,"Long program",""))
        val second=listOf(Show(0,6_000,"Ending",""),Show(6_000,20_000,"Next",""))
        assertEquals(1_000L,GuideWindow.nextChangeDelay(listOf(first,second),5_000))
        assertEquals(14_000L,GuideWindow.nextChangeDelay(listOf(first,second),6_000))
        assertEquals(15_000L,GuideWindow.nextChangeDelay(emptyList(),5_000))
        assertEquals(50L,GuideWindow.nextChangeDelay(listOf(second),5_999))
    }

}
