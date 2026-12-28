package com.niteowltv.player
import org.junit.Assert.*
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.*

class ReleaseCalendarTest {
    @Test fun scheduleRenderingWorkload(){
        val patterns=listOf("MMM d","h:mm a z","yyyyMMdd","EEE, MMM d")
        val start=1741514400000L
        fun run():Int{var sum=0;repeat(6000){i->sum+=GameCalendar.format(start+i*3600000L,patterns[i%4]).length};return sum}
        run()
        val durations=(1..9).map{val t=System.nanoTime();assertTrue(run()>0);(System.nanoTime()-t)/1e6}.sorted()
        println("Calendar median ms="+durations[4])
        for(base in listOf(start,1762074000000L))for(i in -12..12)for(pattern in patterns){
            val ms=base+i*3600000L
            assertEquals(SimpleDateFormat(pattern,Locale.US).apply{timeZone=GameCalendar.zone}.format(Date(ms)),GameCalendar.format(ms,pattern))
        }
    }
}
