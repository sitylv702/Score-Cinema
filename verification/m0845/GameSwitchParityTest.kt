package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the same production switcher and PlayerActivity.tune path on Home
 * and in the dashboard. One actual Media3 instance opens local HLS manifests
 * without media segments. The error and first-frame callbacks are injected.
 * This verifies handoff and rollback, not decoder or provider startup time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameSwitchParityTest {
    @Test fun homeSession()=exercise(false)
    @Test fun gameDayDashboard()=exercise(true)

    private fun exercise(day:Boolean){
        if(BuildConfig.FLAVOR=="mobile")RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val requests=ConcurrentHashMap.newKeySet<String>()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/"){exchange->
            requests.add(exchange.requestURI.path)
            val data="#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:30\n#EXT-X-MEDIA-SEQUENCE:10\n".toByteArray()
            exchange.responseHeaders.set("Content-Type","application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200,data.size.toLong())
            exchange.responseBody.use{it.write(data)}
        }
        server.start()
        try{
            val base="http://127.0.0.1:"+server.address.port
            val source=Source("$base/list",limit=1)
            val key=source.reservationKey()
            val now=System.currentTimeMillis()
            fun route(id:String,left:String,right:String):GameSwitch.Route{
                val s=Station("Arena $id","PPV 8K",id,"$base/$id.m3u8")
                val game=Match(id,"NFL",now-360000L,Side(left,left.take(3)),Side(right,right.take(3)),
                    "in","In progress",emptyList(),verifiedAt=now)
                return GameSwitch.Route(s,game,null,Broadcast(s,"Live game",until=now+7200000L))
            }
            val initial=route("initial","New England Patriots","Buffalo Bills")
            val failing=route("failing","Seattle Seahawks","Detroit Lions")
            val next=route("next","Kansas City Chiefs","Denver Broncos")
            val rows=listOf(initial,failing,next)
            val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,
                Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
            val a=ctrl.get()
            val main=Shadows.shadowOf(Looper.getMainLooper())
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            var model:DayPreview?=null
            try{
                ctrl.windowFocusChanged(true)
                a.active=0
                a.sources=listOf(source)
                a.lineup=Lineup(rows.map{it.station},"",1)
                a.shows=rows.associate{row->
                    val g=requireNotNull(row.game)
                    row.station.key to listOf(Show(g.start,now+7200000L,g.first.name+" vs "+g.second.name,"Sports"))
                }
                a.mode=if(day)SportsCenter.MODE else "event"
                if(day){
                    a.screen=sportsVideo(a).apply{resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT}
                    a.setContentView(a.screen)
                    val transport=object:DayPlayback{
                        override suspend fun resolve(g:Match)=initial.feed
                        override fun open(b:Broadcast):Boolean{
                            assertEquals("only the initial model binding uses the fake",initial.feed,b)
                            return true
                        }
                        override fun stop(){}
                        override fun volume(level:Float){}
                    }
                    model=DayPreview(scope,transport,{now},{_,_->},{}).apply{
                        select(requireNotNull(initial.game),true,true)
                        main.idle()
                        frame()
                        verified(initial.station.key)
                        assertFalse(fullscreen)
                        assertTrue(hasFrame)
                    }
                }else{
                    val session=EventPlayer(a,EventRequest("Home",initial.game,live=true,choice=initial.feed))
                    PlayerActivity::class.java.getDeclaredField("eventPlayer").apply{isAccessible=true}.set(a,session)
                    session.restore()
                }
                val preview=model
                val switcher=a.director.switcher
                val player=a.newTilePlayer()
                a.player=player
                a.playing=initial.station
                a.screen.player=player
                player.setMediaItem(MediaItem.fromUri(initial.station.url))
                player.playWhenReady=true
                assertTrue(Connections.take(a,key,1))
                val transitions=mutableListOf<String>()
                player.addListener(object:Player.Listener{
                    override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                        mediaItem?.localConfiguration?.uri?.lastPathSegment?.let{transitions+=it}
                    }
                })
                fun current(route:GameSwitch.Route){
                    assertSame("retain Media3 instance",player,a.player)
                    assertSame("retain surface binding",player,a.screen.player)
                    assertEquals("one reservation",1,Connections.count(key))
                    assertTrue(player.playWhenReady)
                    assertEquals(route.station,a.playing)
                    assertEquals(route.station.url,player.currentMediaItem?.localConfiguration?.uri?.toString())
                    if(preview!=null){
                        assertEquals(route.game?.id,preview.activeGame?.id)
                        assertEquals(route.station,preview.currentRoute?.station)
                        assertFalse(preview.fullscreen)
                        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT,a.screen.resizeMode)
                    }else{
                        assertEquals(route.game?.id,a.eventSession()?.matchForDirector()?.id)
                        assertEquals(route.station,a.eventSession()?.currentFeed()?.station)
                    }
                }
                fun requested(route:GameSwitch.Route){
                    val path="/"+route.station.id+".m3u8"
                    val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(6)
                    while(path !in requests && System.nanoTime()<end){
                        main.idle()
                        Thread.sleep(5)
                    }
                    assertTrue("no Media3 manifest request for $path, observed $requests",path in requests)
                }
                current(initial)
                switcher.start(failing,preview=preview)
                current(failing)
                requested(failing)
                assertTrue("simulate failure before first frame",switcher.pendingFailure(503))
                current(initial)
                requested(initial)
                assertTrue(switcher.blocked(failing.station))
                assertFalse(switcher.pendingFailure(503))
                preview?.frame()
                main.idleFor(400,TimeUnit.MILLISECONDS)
                switcher.start(next,preview=preview)
                current(next)
                requested(next)
                switcher.frame()
                preview?.frame()
                assertFalse("a committed switch has no pending failure",switcher.pendingFailure(503))
                current(next)
                assertEquals(listOf("failing.m3u8","initial.m3u8","next.m3u8"),transitions)
                println("SWITCH ${BuildConfig.FLAVOR} day=$day Media3=$transitions leases=1 pre-frame simulated 503 rollback, simulated commit")
            }finally{
                a.director.switcher.reset()
                model?.clear()
                scope.cancel()
                a.release()
                ctrl.destroy()
            }
            assertEquals("reservation released",0,Connections.count(key))
        }finally{server.stop(0)}
    }
}
