package com.niteowltv.player

import android.app.Activity
import android.app.Dialog
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** External schedule entry, real event Activity and selector. A loopback-only
 * empty live HLS playlist exercises Media3 handoff, not decoder output. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EarlyAccessTest {
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val main get()=Shadows.shadowOf(Looper.getMainLooper())
    private fun await(label:String,condition:()->Boolean){
        val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8)
        while(!condition() && System.nanoTime()<end){
            main.idleFor(10,TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }
        assertTrue(label,condition())
    }
    private fun press(dialog:Dialog,code:Int){
        for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
            dialog.dispatchKeyEvent(KeyEvent(action,code))
        main.idle()
    }
    private enum class Action { BACK, CLOSE, PICK }

    @Test fun backWithoutChoosingReturnsToCaller()=exercise(Action.BACK)
    @Test fun closeWithoutChoosingReturnsToCaller()=exercise(Action.CLOSE)
    @Test fun chooseBeforeKickoffAndKeepStationThroughGuideChanges()=exercise(Action.PICK)

    private fun exercise(action:Action){
        if(phone)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        Signature.init(RuntimeEnvironment.getApplication())
        val now=System.currentTimeMillis()
        val g=Match("NFL/early","NFL",now+TimeUnit.DAYS.toMillis(6),
            Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),
            "pre","Scheduled",emptyList(),verifiedAt=now)
        val requests=AtomicInteger()
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/"){ exchange->
            requests.incrementAndGet()
            val body="#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:30\n#EXT-X-MEDIA-SEQUENCE:10\n".toByteArray()
            exchange.responseHeaders.set("Content-Type","application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200,body.size.toLong())
            exchange.responseBody.use{it.write(body)}
        }
        server.start()
        val origin="http://127.0.0.1:"+server.address.port
        val account=Source(origin+"/list",limit=1)
        val feed=Station("Metro 17","NFL Sunday Ticket","metro",origin+"/17.m3u8")
        val spare=Station("Arena 22","NFL PPV","arena",origin+"/22.m3u8")
        val caller=Robolectric.buildActivity(Activity::class.java).create().visible()
        val prior=EventRequest.latest
        try{
            val request=EventRequest("Patriots vs Bills",game=g,live=false)
            request.open(caller.get())
            val intent=requireNotNull(Shadows.shadowOf(caller.get()).nextStartedActivity)
            assertEquals(PlayerActivity::class.java.name,intent.component?.className)
            assertEquals("event",intent.getStringExtra("mode"))
            assertEquals(request.key,intent.getStringExtra("event-token"))
            val target=Robolectric.buildActivity(PlayerActivity::class.java,intent)
            val a=target.get()
            // Seed the already-loaded directory before onCreate invokes EventPlayer.start.
            a.lineup=Lineup(listOf(spare,feed),"",1)
            a.shows=emptyMap()
            try{
                target.create().visible()
                a.sources=listOf(account)
                val session=requireNotNull(a.eventSession())
                fun picker()=ShadowDialog.getLatestDialog()?.takeIf{it.isShowing}
                fun find(tag:String)=picker()?.window?.decorView?.findViewWithTag<View>(tag)
                await("No-input upcoming channel picker"){
                    find("day-broadcasts")?.isShown==true && find("feed-"+feed.key)?.isShown==true
                }
                val dialog=requireNotNull(picker())
                assertTrue(requireNotNull(find("day-broadcast-search")).isShown)
                assertTrue(requireNotNull(find("feed-"+spare.key)).isShown)
                val row=requireNotNull(find("feed-"+feed.key))
                assertTrue(row.contentDescription.toString().contains("unverified",true))
                if(!phone)assertTrue(row.requestFocusFromTouch())
                main.idleFor(350,TimeUnit.MILLISECONDS)
                assertTrue(a.shows.isEmpty())
                assertNull(session.currentFeed())
                assertNull(a.playing)
                assertNull(a.player)
                assertEquals("Opening or focusing must not fetch a stream",0,requests.get())
                when(action){
                    Action.BACK->press(dialog,KeyEvent.KEYCODE_BACK)
                    Action.CLOSE->assertTrue(requireNotNull(find("day-broadcast-close")).performClick())
                    Action.PICK->if(phone)assertTrue(row.performClick()) else press(dialog,KeyEvent.KEYCODE_DPAD_CENTER)
                }
                await("Selection or cancellation dismisses the picker"){!dialog.isShowing}
                main.idle()
                if(action==Action.PICK){
                    await("Explicit unverified feed handed to Media3"){a.playing==feed && a.player!=null}
                    assertFalse(a.isFinishing)
                    assertEquals(feed,session.currentFeed()?.station)
                    assertEquals(AirStatus.CHECK,session.currentFeed()?.availability)
                    val player=requireNotNull(a.player)
                    val item=requireNotNull(player.currentMediaItem)
                    assertEquals(feed.url,item.localConfiguration?.uri?.toString())
                    repeat(3){index->
                        a.shows=if(index==1)mapOf(feed.key to listOf(
                            Show(now-60000L,now+600000L,"Sports news","Sports")
                        )) else emptyMap()
                        session.guideChanged()
                        main.idleFor(80,TimeUnit.MILLISECONDS)
                        assertSame(player,a.player)
                        assertSame(item,player.currentMediaItem)
                        assertEquals(feed,session.currentFeed()?.station)
                        assertFalse(dialog.isShowing)
                    }
                    session.channels()
                    await("Browse again during pregame playback"){find("feed-"+spare.key)?.isShown==true}
                    val reopened=requireNotNull(picker())
                    press(reopened,KeyEvent.KEYCODE_BACK)
                    await("Back closes the reopened picker"){!reopened.isShowing}
                    assertFalse(a.isFinishing)
                    assertSame(player,a.player)
                    assertSame(item,player.currentMediaItem)
                    assertEquals(feed,session.currentFeed()?.station)
                    a.onBackPressed()
                }else{
                    assertNull(session.currentFeed())
                    assertNull(a.playing)
                    assertEquals(0,requests.get())
                }
                await("Back or Close returns to the originating schedule"){a.isFinishing}
                assertNull(a.player)
                println("EARLY "+BuildConfig.FLAVOR+" "+action+" launch six days ahead, no EPG, no automatic tune")
            }finally{target.destroy()}
        }finally{
            EventRequest.latest=prior
            caller.destroy()
            server.stop(0)
        }
    }
}
