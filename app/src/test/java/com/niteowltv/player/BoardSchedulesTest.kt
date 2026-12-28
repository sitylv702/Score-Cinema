package com.niteowltv.player

import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class BoardSchedulesTest{
    private val raw by lazy{javaClass.getResourceAsStream("/refine/nfl.json")!!.bufferedReader().use{it.readText()}}
    private val date=GameCalendar.instant("2026-12-14T20:00Z")!!
    @Test fun concurrentReadsShareWindowAndRespectLocalBoundaries()=runBlocking{
        val reads=AtomicInteger()
        val cache=BoardSchedules{url->
            reads.incrementAndGet()
            if(!url.contains("/nfl/"))throw java.io.IOException()
            delay(25);raw
        }
        val rows=(1..8).map{async{cache.month("NFL",date,date)}}.awaitAll()
        assertEquals(1,reads.get());assertTrue(rows.all{it?.single()?.id=="NFL/401873123"})
        assertNull(cache.month("NBA",date,date));assertNull(cache.month("NBA",date,date))
        assertEquals(2,reads.get());assertEquals(rows.first(),cache.peek("NFL",date,date))
        val next=GameCalendar.shift(date,1)
        assertTrue(cache.month("NFL",next,next)!!.isEmpty())
    }
    @Test fun cancellationDoesNotPoisonRetry()=runBlocking{
        val probe=CompletableDeferred<Unit>()
        var calls=0
        val cache=BoardSchedules{if(++calls==1){probe.complete(Unit);awaitCancellation()};raw}
        val task=launch{cache.month("NFL",date,date)}
        probe.await();task.cancelAndJoin()
        assertEquals(1,cache.month("NFL",date,date)?.size)
    }
    @Test fun providerWeekIdentityAndPhase(){
        val doc=JSONObject("""{"leagues":[{"abbreviation":"NFL","season":{"year":2026},"calendar":[{"value":"2","entries":[{"label":"Week 14","value":"14","startDate":"2026-12-09T08:00Z","endDate":"2026-12-16T07:59Z"}]}]}]}""")
        val w=NflCalendar.weeks(doc,2026).single()
        assertTrue(NflCalendar.weeks(doc,2025).isEmpty())
        assertEquals(w,NflCalendar.applicable(listOf(w),date))
        assertTrue(NflCalendar.finals(JSONObject(raw),w)!!.isEmpty())
        assertNull(NflCalendar.finals(JSONObject(raw),w.copy(number=15)))
        assertNull(NflCalendar.finals(JSONObject(raw),w.copy(type=3)))
        assertNull(NflCalendar.finals(JSONObject(raw),w.copy(year=2025)))
    }
}
