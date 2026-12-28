package com.niteowltv.ondemand

import org.junit.Assert.*
import org.junit.Test

class ReleaseDatesTest {
    @Test fun pacificDatesRespectDaylightSaving(){
        assertEquals("2026-03-09",ReleaseDates.shift("2026-03-08",1))
        assertEquals(23*3600000L,ReleaseDates.dayAt("2026-03-08")-ReleaseDates.dayAt("2026-03-07"))
        assertEquals(25*3600000L,ReleaseDates.dayAt("2026-11-01")-ReleaseDates.dayAt("2026-10-31"))
        assertEquals("2026-12-06",Store.day(ReleaseDates.instant("2026-12-07T05:00:00+00:00")!!))
        assertNull(ReleaseDates.instant("2026-12-07"));assertFalse(ReleaseDates.valid("2026-02-30"))
    }
    @Test fun mapsOnlySupportedServiceNames(){
        val examples=listOf("Netflix","Amazon Prime Video","Disney+","HBO Max","Apple TV+","Paramount+","Peacock","STARZ","discovery+")
        assertEquals(9,examples.map{ReleaseDates.service(it)}.filter{it.isNotEmpty()}.distinct().size)
        for(name in listOf("VH1","A&E","History","National Geographic","ESPN","Discovery Channel","ESPN2","National Geographic Wild","HBO","Hulu","AMC+","BET+","The Zeus Network","Amazon Freevee"))assertEquals("",ReleaseDates.service(name))
    }
}
