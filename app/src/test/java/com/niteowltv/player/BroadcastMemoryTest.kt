package com.niteowltv.player

import com.niteowltv.player.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.Shadows
import android.os.Looper
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class BroadcastMemoryTest{
    private val now=System.currentTimeMillis()
    private val context get()=RuntimeEnvironment.getApplication()
    private val provider=Source("https://fixture.invalid","local-user","test-value")
    private val first=Station("Game 01","PPV 8K","1","https://fixture.invalid/1")
    private val ranked=Station("ESPN 8K","US","2","https://fixture.invalid/2")
    private val manual=Station("ESPN","PPV Sports","3","https://fixture.invalid/3")
    private val other=Station("Other","PPV Sports","4","https://fixture.invalid/4")
    private val stations=listOf(first,ranked,other,manual)
    private val event=Match("NFL/345","NFL",now-600000L,Side("Oregon Ducks","ORE"),Side("Washington Huskies","WASH"),
        "in","Live",listOf("ESPN"),verifiedAt=now)
    private val listing=Show(event.start,now+1800000,"Oregon Ducks vs Washington Huskies","Sports")
    private val guide=stations.associate{it.key to listOf(listing)}
    @Test fun reopenAndRevalidate(){
        val memory=BroadcastMemory(context,provider)
        memory.save(event,manual,stations,true,now)
        val reopened=BroadcastMemory(context,provider)
        assertEquals(manual,reopened.first(event,stations,guide,now)?.station)
        val conflict=guide+(manual.key to listOf(listing.copy(title="Oregon Ducks vs Arizona Wildcats")))
        assertNull(reopened.first(event,stations,conflict,now))
        assertNull(reopened.first(event,stations,emptyMap(),now))
        assertNull(reopened.first(event,stations.reversed(),guide,now))
        assertNull(reopened.first(event.copy(id="NFL/456"),stations,guide,now))
        assertNull(BroadcastMemory(context,provider.copy(user="other")).first(event,stations,guide,now))
        val data=context.getSharedPreferences("broadcast-memory-v1",0).all.toString()
        assertFalse(data.contains("fixture.invalid") || data.contains("local-user") || data.contains("test-value"))
        val feeds=EventCoverage.games(event,stations,guide,now,true)
        assertEquals(manual,reopened.rank(event,feeds,now,true).first().station)
        assertEquals(first,reopened.rank(event,feeds,now,false).first().station)
        assertEquals(listOf(first,ranked,manual,other),reopened.rank(event.copy(id="NFL/789"),feeds,now,true).map{it.station})
        assertEquals(listOf(first,ranked,other,manual),reopened.rank(event.copy(id="NHL/789",league="NHL"),feeds,now,true).map{it.station})
    }
    @Test fun memoryHitSkipsSearchAndFallsBackOnFailure(){
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        var searches=0
        val tried=mutableListOf<Station>()
        val saved=mutableListOf<Station>()
        val fake=object:DayPlayback{
            override suspend fun recalled(g:Match)=Broadcast(manual,"Live game")
            override suspend fun resolve(g:Match):Broadcast{searches++;return Broadcast(first,"Live game")}
            override fun open(b:Broadcast):Boolean{tried.add(b.station);return true}
            override fun remember(g:Match,s:Station){saved.add(s)}
            override fun stop(){}
            override fun volume(level:Float){}
        }
        val p=DayPreview(scope,fake,{now},{_,_->},{})
        fun step(ms:Long)=Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)
        try{
            p.select(event,true,true);step(10)
            assertEquals(0,searches);assertEquals(listOf(manual),tried)
            p.failed();step(80)
            assertEquals(listOf(manual,first),tried)
            assertEquals(1,searches)
            p.frame()
            assertTrue(p.selectBroadcast(event,first))
            assertTrue(saved.isEmpty())
            p.verified(first.key)
            assertEquals(listOf(first),saved)
            p.guideChanged();p.select(event.copy(detail="Halftime"),true);step(200)
            assertEquals(2,tried.size)
        }finally{p.clear();scope.cancel()}
    }
}
