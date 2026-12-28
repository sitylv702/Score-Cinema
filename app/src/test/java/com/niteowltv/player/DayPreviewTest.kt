package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class DayPreviewTest{
    private val games=DayReplay.games()
    private val at=DayReplay.at
    private fun advance(ms:Long)=Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)
    private inner class Harness:DayPlayback{
        var clock=at
        override var retryPending=false
        var extras=0
        var slow=false
        override suspend fun choices(g:Match):List<Broadcast>{
            val row=resolve(g)?:return emptyList()
            return listOf(row,row)+List(extras){n->
                val key=g.id+"-feed"+(n+2)
                row.copy(station=row.station.copy(name=key,id=key,url=row.station.url+key))
            }
        }
        var cancelled=0
        var calls=0
        var valid=true
        var expires:Long?=null
        val opened=mutableListOf<String>()
        var current:String?=null
        var stopped=0
        var sound=-1f
        var visible=false
        var status=""
        val promotion=mutableListOf<Boolean>()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val preview=DayPreview(scope,this,{clock},{ok,s->visible=ok;status=s},promotion::add)
        override suspend fun resolve(g:Match):Broadcast?{
            calls++
            if(slow)try{delay(1200)}catch(e:CancellationException){cancelled++;throw e}
            val s=Station(g.id,"Sports",g.id,"https://test.invalid/"+g.id)
            return Broadcast(s,"Matched coverage",until=expires,availability=if(valid)AirStatus.CURRENT else AirStatus.CHECK)
        }
        override fun open(b:Broadcast):Boolean{
            assertNull(current)
            current=b.station.name;opened+=b.station.name
            return true
        }
        override fun stop(){assertNotNull(current);current=null;stopped++}
        override fun volume(level:Float){sound=level}
    }
    private fun verify(body:Harness.()->Unit){
        val h=Harness()
        try{h.body()}finally{h.preview.clear();h.scope.cancel()}
        assertNull(h.current);assertEquals(h.opened.size,h.stopped)
    }
    @Test fun debounceAndSingleOwner()=verify{
        preview.select(games[0],false);advance(800);assertEquals(0,calls)
        preview.select(games[0],true);advance(619);assertEquals(0,calls)
        preview.select(games[1],true);advance(619);assertEquals(0,calls)
        advance(1);assertEquals(1,calls);assertEquals(1f,sound);assertEquals(games[1].id,current)
        preview.guideChanged();preview.select(games[1],true);advance(700)
        assertEquals(1,opened.size)
        preview.select(games[2],true);assertNull(current)
        preview.clear();advance(710);assertEquals(1,opened.size)
    }
    @Test fun leavingBeforeFocusSettlesDoesNotAutoplay()=verify{
        preview.select(games[0],true);advance(500);preview.unfocused();advance(500)
        assertNull(current);assertEquals(0,calls)
        preview.select(games[0],true);advance(630);assertEquals(1,calls)
    }
    @Test fun inFlightSwitchCancelsOldLookup()=verify{
        slow=true;preview.select(games[0],true);advance(650);assertEquals(1,calls)
        slow=false;preview.select(games[1],true);advance(1900)
        assertEquals(1,cancelled);assertEquals(listOf(games[1].id),opened)
    }
    @Test fun unverifiedOrEndedGameCannotOpen()=verify{
        valid=false;preview.select(games[0],true);advance(650)
        assertNull(current);assertTrue(opened.isEmpty());assertTrue(preview.broadcasts().isEmpty())
        assertEquals("Broadcast unavailable • Select video for alternatives",status) // unconfirmed route supplied, no eligible feed
        valid=true;expires=at;preview.guideChanged();advance(10);assertNull(current)
        expires=null;preview.select(games[1],true);clock=at+GuardianPro.FRESH_MS+1
        advance(650);assertNull(current);assertNull(preview.game)
    }
    @Test fun promotionWaitsForFrameAndKeepsSession()=verify{
        preview.select(games[0],true);preview.full();advance(660)
        assertFalse(visible);assertFalse(preview.fullscreen);assertEquals(1f,sound)
        preview.frame();assertTrue(visible);assertTrue(preview.fullscreen);assertEquals(1f,sound)
        preview.recovering();assertFalse(visible)
        preview.frame();assertTrue(visible)
        preview.leaveFull();assertEquals(1f,sound);assertEquals(listOf(true,false),promotion)
        assertEquals(1f,sound)
        preview.full();preview.clear();assertFalse(preview.fullscreen);assertNull(preview.game)
        assertEquals(1,opened.size);assertEquals(1,stopped)
    }
    @Test fun guardianBackoffKeepsItsLeaseUntilExit()=verify{
        preview.select(games[0],true);advance(700);preview.frame()
        retryPending=true;preview.recovering();advance(30500);preview.guideChanged()
        assertFalse(visible);assertEquals(1,calls);assertEquals(0,stopped)
        retryPending=false;preview.frame()
        assertTrue(visible);assertEquals(1,opened.size)
    }
    @Test fun timeoutReleasesButGuideExpiryKeepsHealthyPlayer()=verify{
        preview.select(games[0],true);advance(23000)
        assertFalse(visible);assertEquals("Broadcast unavailable • Select video for alternatives",status);assertNull(current)
        expires=clock+3000;preview.select(games[1],true);advance(650);preview.frame()
        assertTrue(visible);clock+=3000;advance(3050)
        preview.guideChanged();advance(100)
        assertEquals(games[1].id,current);assertTrue(visible);assertEquals(1,stopped)
    }
    @Test fun manualChoicePersistsAndFailureSkipsTheBrokenRoute()=verify{
        extras=2
        val first=games[0].id
        preview.select(games[0],true);advance(620);preview.frame()
        assertFalse(preview.tuneStation(preview.stations()[1]));assertEquals(first,current)
        preview.full();assertTrue(preview.tuneStation(preview.stations()[1]));preview.frame()
        assertEquals("$first-feed2",current);assertEquals(1f,sound)
        preview.guideChanged();advance(1);assertEquals("$first-feed2",current)
        assertTrue(preview.tuneStation(preview.stations().first()));preview.frame();assertEquals(first,current)
        preview.failed();advance(1);preview.frame()
        assertEquals("$first-feed2",current);assertTrue(preview.fullscreen)
        assertTrue(preview.tuneStation(preview.stations().last()));assertEquals("$first-feed3",current)
        assertFalse(preview.tuneStation(preview.stations().first()));preview.frame()
        assertTrue(preview.tuneStation(preview.stations().first()));assertEquals("$first-feed2",current)
        preview.frame();preview.leaveFull();assertEquals("$first-feed2",current)
        assertEquals(first,preview.game?.id)
    }
    @Test fun primaryTimesOutAndAlternateDeliversFrame()=verify{
        extras=1
        preview.select(games[0],true);advance(10200);preview.frame()
        assertTrue(visible);assertEquals(games[0].id+"-feed2",current)
        assertEquals(2,opened.size);assertEquals(1,stopped)
        preview.full();repeat(2){assertTrue(preview.tuneStation(preview.stations().single()))};assertEquals(2,opened.size)
        preview.guideChanged();advance(1);assertEquals(2,opened.size)
    }
    @Test fun singleAndRateLimitedBroadcastsDoNotLoop()=verify{
        preview.select(games[0],true);advance(621);preview.frame();preview.full()
        repeat(2){assertTrue(preview.tuneStation(preview.stations().single()))};assertEquals(1,opened.size)
        extras=1;preview.failed(30000);advance(29999);assertNull(current)
        preview.guideChanged();advance(3);assertEquals(2,opened.size)
    }
    @Test fun cycleOnlyFilteredLiveGamesAndRecoverWithinDestination()=verify{
        val first=games[0];val next=games[2]
        val future=games[1].copy(state="pre",start=at+1000)
        val rows=listOf(first,future,next).map{it.asEvent(at)}
        extras=1;preview.select(first,true);advance(630);preview.frame();preview.full()
        var selected=first.id
        fun move(by:Int){preview.cycle(by,{rows},{selected=it.id},{fail("Expected an available game")})}
        move(1);advance(1);preview.frame()
        assertEquals(next.id,current);assertEquals(next.id,selected)
        assertTrue(preview.fullscreen)
        preview.failed();advance(1);preview.frame()
        assertEquals(next.id+"-feed2",current);assertEquals(next.id,preview.game?.id)
        preview.select(next.copy(period=next.period+1),true)
        advance(700);assertEquals(3,opened.size)
        move(-1);advance(1);preview.frame()
        assertEquals(first.id,current)
        preview.leaveFull()
        assertEquals(first.id,current);assertEquals(1f,sound)
    }
    @Test fun guideBurstCannotCancelManualGameChange()=verify{
        val first=games[0];val next=games[2]
        preview.select(first,true);advance(650);preview.frame();preview.full()
        slow=true
        preview.cycle(1,{listOf(first,next).map{it.asEvent(at)}},{assertEquals(next.id,it.id)},{fail()})
        advance(20);repeat(8){preview.guideChanged()};advance(1300)
        assertEquals(next.id,current);assertEquals(2,calls);assertEquals(0,cancelled)
    }
    @Test fun leavingDuringSwitchAndSingleGameNeverRetune()=verify{
        val first=games[0];preview.select(first,true);advance(650);preview.frame();preview.full()
        var unavailable=false
        preview.cycle(1,{listOf(first.asEvent(at))},{fail()},{unavailable=true})
        advance(1);assertTrue(unavailable)
        slow=true
        preview.cycle(1,{games.map{it.asEvent(at)}},{fail()},{fail()})
        advance(5);preview.leaveFull();advance(1500)
        assertEquals(first.id,current);assertEquals(1,opened.size);assertEquals(1,cancelled)
    }
    @Test fun dayRoutingUsesPlaylistGroupsAfterEventValidation(){
        fun row(group:String,name:String)=EventCoverage.option(Station(name,group,group,name+group),null,"Live game")
        val pass=row("USA | NBA LEAGUE PASS","07")
        val nba=row("NBA","NBA 1")
        val nfl=row("US NFL SUNDAY TICKET","02")
        val ppv=row("US - PPV Events","09")
        val network=row("Sports","ESPN")
        val local=row("Local Channels","CBS")
        val dedicated=row("Events","Game 3")
        fun ranked(league:String,vararg extra:Broadcast)=EventPriority.day(listOf(local,network,dedicated,ppv,*extra),league)
        assertEquals(listOf(pass,ppv,nba,dedicated,network,local),ranked("NBA",nba,pass))
        assertEquals(listOf(ppv,nfl,dedicated,network,local),ranked("NFL",nfl))
        assertEquals(listOf(ppv,dedicated,network,local),ranked("MLB"))
        assertEquals(listOf(ppv,dedicated,network,local),ranked("Premier League"))
        val lookup=EventPriority.dayLookups(games[0].copy(league="NBA"),listOf(ppv,nba,pass).map{it.station.copy(streamId=it.station.id)})
        assertEquals(listOf(pass,ppv,nba).map{it.station.group},lookup.map{it.group})
    }
    @Test fun missingAudioRequiresSustainedFailure(){
        val w=WindowRecovery()
        assertFalse(w.dayAudioMissing(0,true));assertFalse(w.dayAudioMissing(6900,true))
        assertFalse(w.dayAudioMissing(7000,false));assertFalse(w.dayAudioMissing(8000,true))
        assertTrue(w.dayAudioMissing(15000,true));w.resetSample();assertFalse(w.dayAudioMissing(16000,true))
    }
    @Test fun realEventResolverRejectsHiddenAndUnmatchedChannels(){
        val app=RuntimeEnvironment.getApplication()
        val c=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=c.get()
        try{
            a.mode=SportsCenter.MODE
            val time=System.currentTimeMillis()
            val game=games[0].copy(start=time-60000,verifiedAt=time)
            val feed=Station("NFL 10 | Buffalo Bills vs New England Patriots","NFL","10","https://test.invalid/10")
            val account=Source("https://test.invalid/m3u",limit=1)
            a.sources=listOf(account);a.active=0
            val otherGame=feed.copy(name="NFL 01 | Dallas Cowboys vs Miami Dolphins",id="8",url="https://test.invalid/8")
            val ppv=feed.copy(name="Buffalo Bills vs New England Patriots",id="11",group="PPV",url="https://test.invalid/11")
            a.lineup=Lineup(listOf(otherGame,feed.copy(name="CBS",id="9"),ppv,feed),"",1)
            val driver=DayPlayer(a){PlayerView(a)}
            val hit=requireNotNull(runBlocking{driver.resolve(game)})
            assertEquals(ppv,hit.station)
            a.pref.edit().putStringSet("hidden-channels",setOf(ppv.key)).commit()
            val alternative=runBlocking{driver.resolve(game)}?.station
            assertEquals(feed,alternative)
            println("TUNER DayPlayer first="+hit.station.group+" hiddenFirst->"+alternative?.group)
            a.pref.edit().putStringSet("hidden-channels",setOf(feed.key,ppv.key)).commit()
            assertNull(runBlocking{driver.resolve(game)})
            assertFalse(driver.open(hit))
            assertEquals(0,Connections.count(account.reservationKey()))
            a.pref.edit().remove("hidden-channels").commit()
            val other=Any()
            assertTrue(Connections.take(other,account.reservationKey(),1))
            try{assertFalse(driver.open(hit));assertNull(a.player);println("TUNER DayPlayer limit=1 occupied, second open refused, no player") }
            finally{Connections.drop(other)}
            // Local empty media exercises the Media3/connection handoff only. No decoded frame is claimed.
            val file=java.io.File(a.cacheDir,"empty-day-test.ts").apply{writeBytes(byteArrayOf())}
            val offline=hit.copy(station=feed.copy(url=android.net.Uri.fromFile(file).toString()))
            a.lineup=Lineup(listOf(offline.station),"",1)
            assertTrue(driver.open(offline))
            driver.volume(1f)
            assertEquals(1f,a.player!!.volume)
            assertEquals(1,Connections.count(account.reservationKey()))
            assertSame(a.player,a.screen.player)
            driver.stop()
            assertNull(a.player);assertNull(a.screen.player)
            assertEquals(0,Connections.count(account.reservationKey()))
        }finally{a.release();c.destroy()}
    }
}
