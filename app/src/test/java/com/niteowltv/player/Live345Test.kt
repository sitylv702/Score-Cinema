package com.niteowltv.player

import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*
import org.json.JSONObject

class Live345Test{
    private val now=System.currentTimeMillis()
    private val game=Match("NFL/401","NFL",now-5000,Side("Pats","NE"),Side("Bills","BUF"),"in","Q1",emptyList(),
        verifiedAt=now,period=1,context=GameContext(false,clock=840))
    private val next=game.copy(id="NFL/402",first=Side("Jets","NYJ"),second=Side("Cowboys","DAL"))
    private val following=setOf(DirectorRules.teamKey("NFL",game.first))
    @Test fun orderedLiveOnly(){
        fun event(g:Match)=HomeEvent(g.id,g.id,g.start,g.detail,true,false,emptyList(),league=g.league,game=g)
        val third=next.copy(id="NFL/403",first=Side("Eagles","PHI"))
        val rows=listOf(game,game.copy(id="dup"),next.copy(id="final",state="post"),next.copy(id="stale",verifiedAt=now-46000),
            next.copy(id="scheduled",state="pre"),next,third).map(::event)
        assertEquals(listOf(next.id,third.id),LiveOrder.cycle(rows,game.id,1,now).map{it.id})
        assertEquals(third.id,LiveOrder.cycle(rows,game.id,-1,now).first().id)
        assertEquals(game.id,LiveOrder.cycle(rows,third.id,1,now).first().id)
        assertTrue(LiveOrder.cycle(rows.take(4),game.id,1,now).isEmpty())
    }
    @Test fun allRankedLayoutsAndCapacity(){
        val rows=(1..18).map{i->
            val g=game.copy(id="NFL/$i",first=Side("Away Team $i","A$i"),second=Side("Home Team $i","B$i"))
            val station=Station("Fixture $i","NFL","$i","https://fixture.invalid/$i")
            AirPick(DirectorPick(g,100-i,"Live",false),EventCoverage.option(station,null,"Live game"))
        }
        val expected=listOf(0,1,2,3,4,6,6,8,8,9,12,12,12,12)
        for(n in expected.indices){
            val plan=DirectorRules.plan(rows.take(n),12,now)
            assertEquals(expected[n],plan.layout)
            assertEquals(minOf(n,12),plan.visible.size)
            assertEquals(n-minOf(n,12),plan.remaining.size)
            assertEquals(rows.take(n),plan.visible+plan.remaining)
        }
        for(limit in 0..12){
            val plan=DirectorRules.plan(rows,limit,now)
            assertEquals(expected[limit],plan.layout)
            assertEquals(rows.take(limit),plan.visible)
            assertEquals(rows.drop(limit),plan.remaining)
        }
        val dupe=rows[1].copy(pick=rows.first().pick)
        val repeated=rows[2].copy(feed=rows.first().feed)
        val expired=rows[3].copy(feed=rows[3].feed.copy(until=now))
        val invalid=listOf("pre","post","unconfirmed","replay").mapIndexed{i,state->
            val item=rows[4+i];item.copy(pick=item.pick.copy(game=item.pick.game.copy(state=state)))
        }
        assertEquals(listOf(rows[0]),DirectorRules.plan(listOf(rows[0],dupe,repeated,expired)+invalid,12,now).visible)
        assertTrue(DirectorRules.plan(rows,12,now+46000L).visible.isEmpty())
        assertTrue(ScheduleSports.includes("College Sports","NCAA Men"))
        assertFalse(ScheduleSports.includes("NFL","NBA"))
        println("BENCH345 layouts="+expected.joinToString(",")+" capacity_cases=13")
    }
    @Test fun phaseEvidence(){
        fun status(s:String)=ScoreVerification.phase(JSONObject(s))
        assertEquals("pre",status("""{"state":"pre","name":"STATUS_SCHEDULED"}"""))
        assertEquals("in",status("""{"name":"STATUS_IN_PROGRESS"}"""))
        assertEquals("post",status("""{"state":"in","completed":true}"""))
        assertEquals("delayed",status("""{"state":"in","detail":"Weather delay"}"""))
        assertEquals("unconfirmed",status("{}"))
        assertFalse(GuardianPro.live(game.copy(state="pre"),now))
        assertEquals("unconfirmed",ScoreVerification.snapshot(game.copy(state="pre"),now-50000,now).state)
        assertEquals(7000L,ScoreVerification.interval(listOf(game.copy(state="pre",start=now+200000)),now))
        val last=game.copy(context=GameContext(clock=700))
        assertEquals(last,ScoreVerification.reconcile(last,game.copy(verifiedAt=now+3)))
    }
    @Test fun backedUpLeagueDoesNotHoldOtherResults()=runBlocking{
        val dir=Files.createTempDirectory("live345").toFile()
        try{
            val day=ScheduleDates.key(now);val iso=java.time.Instant.ofEpochMilli(now).toString()
            val calls=AtomicInteger();val fallback=AtomicInteger()
            val store=ScheduleStore(dir){url->
                if(!url.contains(day))"""{"events":[]}"""
                else if(url.contains("basketball/nba")){delay(2500);"""{"events":[]}"""}
                else{
                    val primary=url.contains("site.api.")
                    if(primary)calls.incrementAndGet() else fallback.incrementAndGet()
                    val value=if(primary)"pre" else "in"
                    """{"events":[{"competitions":[{"id":"401","date":"$iso","status":{"period":1,"type":{"state":"$value"}},"situation":{"isRedZone":true,"downDistanceText":"NE 12"},"competitors":[{"homeAway":"away","team":{"displayName":"Pats"}},{"homeAway":"home","team":{"displayName":"Bills"}}]}]}]}"""
                }
            }
            val begin=System.nanoTime()
            val ready=CompletableDeferred<Match>()
            val job=launch{store.observe(now,setOf("NFL"),setOf("NFL","NBA")){s,_->s.events.firstOrNull()?.let{ready.complete(it)}}}
            val live=withTimeout(1800){ready.await()}
            println("BENCH345 fast_feed_ms="+(System.nanoTime()-begin)/1e6)
            assertTrue(GuardianPro.live(live,System.currentTimeMillis()))
            assertTrue(live.context?.redZone==true)
            job.cancelAndJoin()
            List(3){async{store.load(now,setOf("NFL"),"NFL"){}}}.awaitAll()
            assertEquals(1,calls.get());assertEquals(1,fallback.get())
        }finally{dir.deleteRecursively()}
        Unit
    }

    @Test fun firstWaveAndIncompleteSchedules(){
        val box=game.copy(id="boxing",league="Boxing")
        assertTrue(Slate(listOf(box),0,false).waitingForSports())
        assertFalse(Slate(listOf(box),0,false,primaryReady=true).waitingForSports())
        assertFalse(Slate(listOf(box,game),0,false).waitingForSports())
        val old=Slate(listOf(game,next.copy(verifiedAt=now-60000)),0,false)
        val scored=game.copy(first=game.first.copy(score="7"))
        val partial=Slate(listOf(scored),1,true)
        val merged=partial.retaining(old,false,now)
        assertEquals(listOf(game.id,next.id),merged.events.map{it.id})
        assertEquals("7",merged.events.first().first.score)
        assertEquals("unconfirmed",merged.events.last().state)
        assertEquals(0,Slate(emptyList(),0,false).retaining(old,false,now).events.size)
    }
    @Test fun initialCacheCoalescesWithoutExtendingLiveStatus()=runBlocking{
        val dir=Files.createTempDirectory("day350").toFile()
        try{
            val now=System.currentTimeMillis()
            val day=ScheduleDates.key(now)
            val file=dir.resolve("game-days/football_nfl-$day.json")
            file.parentFile.mkdirs()
            val iso=java.time.Instant.ofEpochMilli(now).toString()
            file.writeText("""{"events":[{"competitions":[{"id":"350","date":"$iso","status":{"type":{"state":"in"}},"competitors":[{"homeAway":"away","team":{"displayName":"A Team"}},{"homeAway":"home","team":{"displayName":"B Team"}}]}]}]}""")
            file.setLastModified(now-60000)
            val stores=List(2){ScheduleStore(dir)}
            val rows=stores.map{async{it.initial(now)}}.awaitAll()
            assertSame(rows.first(),rows.last())
            assertEquals("unconfirmed",rows.first()!!.events.single().state)
        }finally{dir.deleteRecursively()}
        Unit
    }
}
