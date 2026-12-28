package com.niteowltv.player

import java.util.Calendar
import java.util.TimeZone

internal object GuideWindow {
    const val STEP=1800000L
    fun floor(t:Long)=t-t%STEP
    fun day(t:Long,delta:Int,zone:TimeZone=GuideReader.vegas):Long=Calendar.getInstance(zone).apply{
        timeInMillis=t;add(Calendar.DATE,delta)
    }.timeInMillis
    // Listings arrive in chronological order from both XMLTV and the short guide.
    fun first(events:List<Show>,t:Long):Int {
        var lo=0;var hi=events.size
        while(lo<hi){val mid=(lo+hi) ushr 1;if(events[mid].start<=t)lo=mid+1 else hi=mid}
        return (lo-1).coerceAtLeast(0)
    }
    fun upcoming(events:List<Show>,t:Long,count:Int):List<Show>{
        if(count==1 && events is GuidePages.Page)return listOfNotNull(events.next(t))
        val at=first(events,t)
        val next=if(at<events.size && events[at].start<=t)at+1 else at
        return events.subList(next,minOf(events.size,next+count))
    }
    fun program(events:List<Show>,t:Long):Show?{
        if(events is GuidePages.Page)return events.program(t)
        if(events.isEmpty() || t<events[0].start)return null
        // Current and short-guide entries usually start at index zero.
        val row=if(events.size==1 || t<events[1].start)events[0] else events[first(events,t)]
        return if(t<row.end)row else null
    }
    /** Wake at the nearest visible program boundary without scanning a full provider catalog. */
    fun nextChangeDelay(schedules:Iterable<List<Show>>,now:Long,maximum:Long=15000L):Long{
        var delay=maximum
        for(events in schedules){
            val at=first(events,now)
            val event=events.getOrNull(at)
            val boundary=when{
                event==null->null
                event.start>now->event.start
                event.end>now->event.end
                else->events.getOrNull(at+1)?.start
            }
            if(boundary!=null && boundary>now)delay=minOf(delay,boundary-now)
        }
        return delay.coerceIn(50L,maximum)
    }
}
