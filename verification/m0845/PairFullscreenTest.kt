package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.lang.reflect.Proxy
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

/** Real Activity, board layout, remote dispatch, selection, audio, failure and
 * teardown. Simulate the already playing transports and the second first-frame
 * callback. The companion AlertPairTest exercises the actual popup and open path. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PairFullscreenTest {
    private class Stream(a:PlayerActivity,station:Station) {
        private val backing=a.newTilePlayer().apply{setMediaItem(MediaItem.fromUri(station.url))}
        var released=false
        var disruptions=0
        var gain=0f
        val player=Proxy.newProxyInstance(ExoPlayer::class.java.classLoader,arrayOf(ExoPlayer::class.java)){self,m,args->
            when(m.name){
                "getVolume"->gain
                "setVolume"->{gain=args!![0] as Float;null}
                "getPlayWhenReady","isPlaying"->true
                "hashCode"->System.identityHashCode(self)
                "equals"->self===args!![0]
                "pause","stop","prepare","setMediaItem","setMediaItems","clearMediaItems"->{disruptions++;null}
                "release"->{assertFalse(released);released=true;backing.release();null}
                else->m.invoke(backing,*(args?:emptyArray()))
            }
        } as ExoPlayer
    }
    private enum class Exit { BACK_FIRST, BACK_SECOND, SECOND_FAILED }
    @Test fun backFromOriginalFullscreen()=exercise(Exit.BACK_FIRST)
    @Test fun backFromSecondaryFullscreen()=exercise(Exit.BACK_SECOND)
    @Test fun faultInSecondaryFullscreen()=exercise(Exit.SECOND_FAILED)

    private fun exercise(exit:Exit){
        val phone=BuildConfig.FLAVOR=="mobile"
        if(phone)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get()
        ctrl.windowFocusChanged(true)
        val source=Source("https://fixture.invalid/pair",limit=2)
        val account=source.reservationKey()
        val one=Station("Original","Sports","one","file:///original.ts")
        val two=Station("Guest","Sports","two","file:///guest.ts")
        val route=GameSwitch.Route(two,null,null,Broadcast(two,"Live"))
        val original=Stream(a,one)
        val guest=Stream(a,two)
        val gain=0.65f
        original.gain=gain
        val holder=a.findViewById<FrameLayout>(android.R.id.content)
        val w=if(phone)824 else 1920
        val h=if(phone)1784 else 1080
        fun layout(){
            repeat(2){
                holder.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
                holder.layout(0,0,w,h)
            }
        }
        fun send(action:Int,key:Int,count:Int=0){
            val t=SystemClock.uptimeMillis()
            assertTrue(a.dispatchKeyEvent(KeyEvent(t,t,action,key,count)))
        }
        fun press(key:Int){
            ShadowSystemClock.advanceBy(Duration.ofMillis(450))
            send(KeyEvent.ACTION_DOWN,key)
            send(KeyEvent.ACTION_UP,key)
            layout()
        }
        val ok=KeyEvent.KEYCODE_DPAD_CENTER
        val left=KeyEvent.KEYCODE_DPAD_LEFT
        val right=KeyEvent.KEYCODE_DPAD_RIGHT
        try{
            a.sources=listOf(source);a.active=0
            a.lineup=Lineup(listOf(one,two),"",2)
            a.mode="live";a.full=true;a.playing=one;a.player=original.player
            val first=PlayerView(a).apply{
                useController=false;player=original.player;isFocusableInTouchMode=true
                resizeMode=AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setPadding(2,3,4,5)
            }
            a.screen=first
            a.setContentView(first)
            a.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener{_,next->
                Shadows.shadowOf(a).setCurrentFocus(next)
            }
            layout()
            assertTrue(first.requestFocus())
            val priorFocus=a.window.decorView.findFocus()
            val originalItem=requireNotNull(original.player.currentMediaItem)
            assertTrue(Connections.take(a,account,2))
            val pair=AlertPair(a,original.player,route)
            a.alertPair=pair
            assertTrue(Connections.take(guest.player,account,2))
            AlertPair::class.java.getDeclaredField("second").apply{isAccessible=true}.set(pair,guest.player)
            AlertPair::class.java.getDeclaredMethod("mount",ExoPlayer::class.java).apply{isAccessible=true}
                .invoke(pair,guest.player)
            layout()
            val board=requireNotNull(holder.findViewWithTag<MultiBoard>("alert-pair"))
            val second=board.panes[1].getChildAt(0) as PlayerView
            fun primaryUnchanged(){
                assertTrue(a.full)
                assertSame(one,a.playing)
                assertSame(first,a.screen)
                assertSame(original.player,a.player)
                assertSame(original.player,first.player)
                assertSame(originalItem,original.player.currentMediaItem)
                assertFalse(original.released)
                assertEquals(0,original.disruptions)
                assertFalse(a.isFinishing)
            }
            fun panes(expanded:Int?,audible:Int){
                primaryUnchanged()
                assertSame(pair,a.alertPair)
                assertEquals(2,Connections.count(account))
                assertEquals(2,board.panes.size)
                assertFalse(guest.released)
                assertEquals(0,guest.disruptions)
                assertSame(guest.player,second.player)
                assertEquals(expanded,board.expanded)
                assertEquals(if(audible==0)gain else 0f,original.gain,0f)
                assertEquals(if(audible==1)gain else 0f,guest.gain,0f)
                if(expanded==null){
                    assertEquals(if(phone)0 else w/2,board.panes[1].left)
                    assertEquals(if(phone)h/2 else 0,board.panes[1].top)
                }else{
                    val v=board.panes[expanded]
                    assertEquals(0,v.left);assertEquals(0,v.top)
                    assertEquals(w,v.width);assertEquals(h,v.height)
                }
            }
            panes(null,0)
            press(right)
            press(ok) // The guest has not produced a frame.
            panes(null,0)
            pair.onRenderedFirstFrame()
            layout()
            panes(null,1)
            send(KeyEvent.ACTION_DOWN,ok)
            send(KeyEvent.ACTION_DOWN,ok,1)
            send(KeyEvent.ACTION_UP,ok)
            panes(null,1)
            press(ok);panes(1,1)
            press(left);panes(0,0)
            press(right);panes(1,1)
            press(ok);panes(null,1)
            if(exit==Exit.BACK_FIRST)press(left)
            press(ok)
            val index=if(exit==Exit.BACK_FIRST)0 else 1
            panes(index,index)
            when(exit){
                Exit.BACK_FIRST,Exit.BACK_SECOND->press(KeyEvent.KEYCODE_BACK)
                Exit.SECOND_FAILED->pair.onPlayerError(PlaybackException(
                    "Simulated secondary failure",null,PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
            }
            layout()
            primaryUnchanged()
            assertNull(a.alertPair)
            assertNull(board.parent)
            assertTrue(guest.released)
            assertEquals(1,Connections.count(account))
            assertEquals(gain,original.gain,0f)
            assertTrue(first.isShown)
            assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM,first.resizeMode)
            assertArrayEquals(intArrayOf(2,3,4,5),intArrayOf(first.paddingLeft,first.paddingTop,first.paddingRight,first.paddingBottom))
            assertSame(priorFocus,a.window.decorView.findFocus())
            println("PAIRFULL "+BuildConfig.FLAVOR+" "+exit+" first-frame gate, repeat protection, fullscreen Left/Right, OK to tiles, original lease retained")
        }finally{
            a.alertPair?.close()
            a.release()
            if(!guest.released)guest.player.release()
            Connections.drop(guest.player)
            if(!original.released)original.player.release()
            ctrl.destroy()
        }
        assertEquals(0,Connections.count(account))
    }
}
