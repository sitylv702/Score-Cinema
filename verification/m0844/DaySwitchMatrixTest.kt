package com.niteowltv.player

import android.os.Looper
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

/** Exercise the actual DayPreview state machine with a fake one-stream transport.
 * Catalog and decoder callbacks are deterministic. No network or real user preferences. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class DaySwitchMatrixTest {
    @Test fun allLeagues(){
        val now=System.currentTimeMillis()
        val clock=Shadows.shadowOf(Looper.getMainLooper())
        val leagues=Scoreboards.feeds.keys+listOf("Boxing","MMA","WWE","AEW","PFL","RIZIN","Bellator",
            "BKFC","GLORY","ONE Championship","MotoGP","Wrestling","Swimming","Cycling","Track and Field")
        for((n,league) in leagues.withIndex()){
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            val match=Match("fixture-$n",league,now-900000L,Side("North Point","NPT"),Side("Bay City","BCT"),
                "in","In progress",emptyList(),verifiedAt=now)
            val alt=match.copy(id="second-$n",first=Side("East Lake","ELK"))
            fun channel(slot:Int)=Station("Arena $slot",league,"$n-$slot","https://fixture.invalid/$n/$slot")
            val primary=channel(1);val backup=channel(2);val regional=channel(3)
            val channels=listOf(primary,backup,regional)
            val source=Source("https://test.invalid","viewer","fixture")
            fun memory()=BroadcastMemory(RuntimeEnvironment.getApplication(),source)
            val requests=mutableListOf<Station>()
            var stream:Station?=null
            val player=object:DayPlayback{
                override suspend fun resolve(g:Match)=null
                override suspend fun choices(g:Match)=if(g==match)emptyList() else listOf(Broadcast(primary,"Exact"),Broadcast(backup,"Exact"))
                override suspend fun recalled(g:Match)=memory().dayFirst(g,channels.reversed(),emptyMap(),now)
                override fun remember(g:Match,s:Station){memory().saveDay(g,s,channels,emptyMap(),now)}
                override suspend fun discover(g:Match,best:List<Broadcast>)=DayDiscovery.find(g,channels,emptyMap(),now,best)
                override fun open(b:Broadcast):Boolean{
                    assertNull(league,stream)
                    stream=b.station;requests+=b.station;return true
                }
                override fun stop(){stream=null}
                override fun volume(level:Float){}
            }
            val day=DayPreview(scope,player,{now},{_,_->},{})
            try{
                day.select(match,true,true);clock.idle()
                assertNull(league,stream)
                val options=runBlocking{day.discover(match)}
                assertTrue(league,options.isNotEmpty() && options.none{it.tier==DayTier.BEST})
                val choice=options.first{it.station==regional}
                assertTrue(league,day.pick(match,choice));day.frame()
                assertNull(league,memory().dayFirst(match,channels,emptyMap(),now))
                day.verified(regional.key)
                repeat(5){day.guideChanged();clock.idle()}
                assertEquals(league,listOf(regional),requests)
                val broken=options.first{it.station==primary}
                assertTrue(league,day.pick(match,broken));day.failed();clock.idle()
                assertEquals(league,regional,stream)
                day.frame()
                // A manually retried channel that actually works can be used for rollback
                // even within its original failure window. It is also the only saved route.
                if(n==0){
                    assertTrue(day.pick(match,broken))
                    day.frame();day.verified(primary.key)
                    val other=options.first{it.station==backup}
                    assertTrue(day.pick(match,other));day.failed();clock.idle()
                    assertEquals(primary,stream)
                    day.frame();day.verified(primary.key)
                    day.failed();clock.idle()
                    assertNull(stream)
                    clock.idleFor(119,java.util.concurrent.TimeUnit.SECONDS)
                    assertNull(stream)
                    clock.idleFor(2,java.util.concurrent.TimeUnit.SECONDS)
                    assertEquals(primary,stream)
                    day.frame()
                    assertTrue(day.pick(match,choice))
                    day.frame();day.verified(regional.key)
                    println("MATRIX confirmed manual retry, rollback and sole-feed cooldown passed")
                }
                day.select(match,true,true)
                assertEquals(league,regional,stream)
                // The same URL failed above. Use a fresh preview to test a fresh recovery history.
                day.clear();scope.cancel()
                val nextScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
                val next=DayPreview(nextScope,player,{now},{_,_->},{})
                try{
                    next.select(alt,true,true);clock.idle();assertEquals(league,primary,stream)
                    next.frame();next.failed();clock.idle();assertEquals(league,backup,stream)
                    next.frame();next.verified(backup.key)
                    next.select(match,true,true);clock.idle()
                    assertEquals(league,regional,stream)
                    assertNull(league,memory().dayFirst(alt,channels,emptyMap(),now))
                }finally{next.clear();nextScope.cancel()}
            }finally{day.clear();scope.cancel()}
            println("MATRIX $league  no guide, pick, stable, rollback, auto, recovery, recalled")
        }
        println("MATRIX TOTAL ${leagues.size}")
    }
}
