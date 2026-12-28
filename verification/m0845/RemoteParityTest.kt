package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Trigger both production remote entry points on the same station lineup and EPG.
 * A local manifest contains no segments. The initial binding, failure and first
 * frame are supplied by the fixture. Lookups, switch, rollback and player are real. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteParityTest {
    @Test fun homeRight()=runRemote(false)
    @Test fun dashboardHighlight()=runRemote(true)
    private fun runRemote(day:Boolean){
        if(BuildConfig.FLAVOR=="mobile")RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/"){exchange->
            val data="#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:30\n#EXT-X-MEDIA-SEQUENCE:10\n".toByteArray()
            exchange.responseHeaders.set("Content-Type","application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200,data.size.toLong())
            exchange.responseBody.use{it.write(data)}
        }
        server.start()
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get()
        val main=Shadows.shadowOf(Looper.getMainLooper())
        val base="http://127.0.0.1:"+server.address.port
        val source=Source("$base/list",limit=1)
        val account=source.reservationKey()
        val at=System.currentTimeMillis()
        fun event(id:String,l:String,ls:String,r:String,rs:String)=
            Match(id,"NFL",at-600000L,Side(l,ls),Side(r,rs),"in","In progress",emptyList(),verifiedAt=at)
        val games=listOf(event("start","New England Patriots","NE","Buffalo Bills","BUF"),
            event("away","Seattle Seahawks","SEA","Detroit Lions","DET"),
            event("home","Kansas City Chiefs","KC","Denver Broncos","DEN"),
            event("late","Dallas Cowboys","DAL","Miami Dolphins","MIA"))
        val stations=games.mapIndexed{i,g->Station("NFL Arena $i","PPV 8K",g.id,"$base/${g.id}.m3u8")}
        val initial=Broadcast(stations[0],"Live game",until=at+7200000L)
        var model:DayPreview?=null
        try{
            ctrl.windowFocusChanged(true)
            a.active=0
            a.sources=listOf(source)
            a.lineup=Lineup(stations,"",1)
            a.shows=games.mapIndexed{i,g->stations[i].key to listOf(
                Show(g.start,at+7200000L,g.first.name+" vs "+g.second.name,"Sports"))}.toMap()
            a.mode=if(day)SportsCenter.MODE else "event"
            if(day){
                a.screen=sportsVideo(a).apply{resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT}
                a.setContentView(a.screen)
                model=DayPreview(a.scope,DayPlayer(a){a.screen},{at},{_,_->},{}).apply{
                    changed(GameSwitch.Route(stations[0],games[0],null,initial))
                    frame()
                    verified(initial.station.key)
                    assertFalse(fullscreen)
                }
            }else{
                val session=EventPlayer(a,EventRequest("Home",games[0],live=true,choice=initial,
                    rail=games.map{it.asEvent(at)}))
                PlayerActivity::class.java.getDeclaredField("eventPlayer").apply{isAccessible=true}.set(a,session)
                session.restore()
            }
            val preview=model
            val player=a.newTilePlayer()
            a.player=player
            a.screen.player=player
            a.playing=stations[0]
            player.setMediaItem(MediaItem.fromUri(stations[0].url))
            player.playWhenReady=true
            assertTrue(Connections.take(a,account,1))
            val transitions=mutableListOf<String>()
            player.addListener(object:Player.Listener{
                override fun onMediaItemTransition(mediaItem:MediaItem?,reason:Int){
                    mediaItem?.localConfiguration?.uri?.lastPathSegment?.let{transitions+=it}
                }
            })
            var missing=false
            fun request(i:Int){
                if(preview==null){
                    val session=requireNotNull(a.eventSession())
                    assertTrue("Home ready",a.directorReady())
                    for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                        assertTrue(session.remote(KeyEvent(action,KeyEvent.KEYCODE_DPAD_RIGHT)))
                }else{
                    assertTrue(preview.highlight(games[i],{games[i]},{missing=true}))
                }
            }
            fun expect(i:Int){
                val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(6)
                while(!missing && a.playing?.key!=stations[i].key && System.nanoTime()<end){
                    main.idle()
                    if(a.playing?.key!=stations[i].key)Thread.sleep(5)
                }
                assertFalse("unavailable exact match",missing)
                assertSame(player,a.player)
                assertSame(player,a.screen.player)
                assertEquals(1,Connections.count(account))
                assertEquals("media sequence $transitions",stations[i],a.playing)
                assertEquals(stations[i].url,player.currentMediaItem?.localConfiguration?.uri?.toString())
                if(preview!=null){
                    assertEquals(games[i].id,preview.activeGame?.id)
                    assertEquals(stations[i],preview.currentRoute?.station)
                    assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT,a.screen.resizeMode)
                }else assertEquals(games[i].id,a.eventSession()?.matchForDirector()?.id)
            }
            val switches=a.director.switcher
            expect(0)
            request(1);expect(1)
            assertTrue(switches.pendingFailure(503))
            expect(0)
            preview?.frame()
            main.idleFor(400,TimeUnit.MILLISECONDS)
            // Home must pass over the rejected station on the next Right.
            // Game Day must discard the earlier highlight before it can tune.
            if(day)request(3)
            request(2);expect(2)
            switches.frame();preview?.frame()
            assertFalse(switches.pendingFailure(503))
            assertEquals(listOf("away.m3u8","start.m3u8","home.m3u8"),transitions)
            if(day){
                // Advance to a second selection while the previous first frame
                // is outstanding. A failed destination must restore the last
                // working game, never an intermediate unrendered selection.
                request(0);expect(0)
                request(3);expect(3)
                assertTrue(switches.pendingFailure(503))
                expect(2)
                assertEquals(listOf("start.m3u8","late.m3u8","home.m3u8"),transitions.takeLast(3))
            }
            println("REMOTE ${BuildConfig.FLAVOR} day=$day switches=$transitions one session, injected 503 rollback and first frame")
        }finally{
            a.director.switcher.reset()
            model?.clear()
            a.release()
            ctrl.destroy()
            server.stop(0)
        }
        assertEquals(0,Connections.count(account))
    }
}
