package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Locale

class M04GuideTest {
    @Test fun diskPagesStayEquivalentWhenSeekingAcrossOverlapsGapsAndEvictions(){
        val store=GuidePages.Store()
        val schedules=List(1200){ id->
            val rows=listOf(Show(5,15,"$id first",""),Show(10,12,"$id overlap",""),
                Show(18,22,"$id next",""),Show(22,28,"$id last",""))
            rows to store.freeze(rows)
        }
        val times=listOf(0L,5,9,10,11,12,14,15,17,18,21,22,27,28,99)
        for((rows,page) in schedules){
            for(t in times+times.asReversed())assertEquals(GuideWindow.program(rows,t),GuideWindow.program(page,t))
        }
        for((rows,page) in schedules)assertEquals(rows.first(),GuideWindow.program(page,7))
        val other=GuidePages.Store().freeze(listOf(Show(5,20,"second provider","")))
        assertEquals("second provider",GuideWindow.program(other,7)?.title)
    }
    @Test fun espnParsingMatchesTheOriginalParser(){
        val old=listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX","yyyy-MM-dd'T'HH:mm:ssXXX","yyyy-MM-dd'T'HH:mmXXX")
            .map{SimpleDateFormat(it,Locale.US).apply{isLenient=false}}
        for(date in listOf("2024-02-29","2026-02-29","2026-03-08","2026-11-01","2026-12-17","bad"))
            for(time in listOf("02:15","23:59:59","25:03","00:00:00.100","20:06:60"))
                for(zone in listOf("Z","+05:30","-08:00","","Z suffix")){
                    val raw=date+"T"+time+zone
                    val original=old.firstNotNullOfOrNull{it.parse(raw,ParsePosition(0))?.time}
                    assertEquals(raw,original,GameCalendar.instant(raw))
                }
    }
}
