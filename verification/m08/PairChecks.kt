package com.niteowltv.player

import android.content.Intent
import android.view.*
import android.widget.FrameLayout
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.common.PlaybackException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.lang.reflect.Proxy

// Android UI and real activity actions. The two controlled media sessions never contact a provider.
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-xhdpi")
class PairChecks {
    private class Stream(a:PlayerActivity){
        val backing=a.newTilePlayer()
        var released=false
        var starts=0
        var gain=1f
        var ready=true
        val player=Proxy.newProxyInstance(ExoPlayer::class.java.classLoader,arrayOf(ExoPlayer::class.java)){o,m,params->
            when(m.name){
                "getVolume"->gain
                "setVolume"->{gain=params!![0] as Float;null}
                "getPlayWhenReady"->true
                "isPlaying"->ready
                "hashCode"->System.identityHashCode(o)
                "equals"->o===params!![0]
                "prepare","setMediaItem","setMediaItems","stop"->{starts++;null}
                "release"->{assertFalse(released);released=true;backing.release();null}
                else->m.invoke(backing,*(params?:emptyArray()))
            }
        } as ExoPlayer
    }
    @Test fun watchNow(){
        val mobile=BuildConfig.FLAVOR=="mobile"
        if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get();ctrl.windowFocusChanged(true)
        val account=Source("https://local.invalid/playlist",limit=2)
        val key=account.reservationKey()
        val one=Station("Original","Sports","A","file:///original")
        val two=Station("Second","Sports","B","file:///second")
        val route=GameSwitch.Route(two,null,null,Broadcast(two,"Game"))
        val original=Stream(a)
        val holder=a.findViewById<FrameLayout>(android.R.id.content)
        val w=if(mobile)824 else 1920
        val h=if(mobile)1784 else 1080
        fun layout(){
            repeat(2){
                holder.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
                holder.layout(0,0,w,h)
            }
        }
        fun keypress(code:Int){
            assertTrue(a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code)))
            assertTrue(a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code)))
        }
        fun mount(stream:Stream):MultiBoard{
            val pair=AlertPair(a,original.player,route)
            a.alertPair=pair
            assertTrue(Connections.take(stream.player,key,2))
            stream.gain=0f
            AlertPair::class.java.getDeclaredField("second").apply{isAccessible=true}.set(pair,stream.player)
            AlertPair::class.java.getDeclaredMethod("mount",ExoPlayer::class.java).apply{isAccessible=true}.invoke(pair,stream.player)
            layout()
            val board=holder.findViewWithTag<MultiBoard>("alert-pair")
            assertEquals(2,board.panes.size)
            assertEquals(if(mobile)0 else w/2,board.panes[1].left)
            assertEquals(if(mobile)h/2 else 0,board.panes[1].top)
            assertSame(original.player,a.screen.player)
            assertEquals(2,Connections.count(key))
            return board
        }
        try{
            a.sources=listOf(account)
            a.lineup=Lineup(listOf(one,two),"",2)
            a.mode="live";a.full=true;a.playing=one;a.player=original.player
            a.screen=PlayerView(a).apply{useController=false;player=original.player}
            a.setContentView(a.screen);layout()
            assertTrue(Connections.take(a,key,2))
            a.sources=listOf(account.copy(limit=1))
            assertTrue(a.alertWatch(route));assertNull(a.alertPair)
            a.sources=listOf(account)
            assertSame(original.player,a.player);assertEquals(0,original.starts)
            val failed=Stream(a)
            mount(failed)
            keypress(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(1f,original.gain,0f);assertEquals(0f,failed.gain,0f)
            a.alertPair!!.onPlayerError(PlaybackException("Test fault",null,PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
            assertTrue(failed.released);assertNull(a.alertPair)
            assertEquals(1,Connections.count(key));assertFalse(original.released)
            val back=Stream(a)
            mount(back)
            a.alertPair!!.onRenderedFirstFrame()
            keypress(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(0f,original.gain,0f);assertEquals(1f,back.gain,0f)
            keypress(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals(1f,original.gain,0f);assertEquals(0f,back.gain,0f)
            keypress(KeyEvent.KEYCODE_DPAD_RIGHT)
            if(mobile)a.onBackPressed() else keypress(KeyEvent.KEYCODE_BACK)
            assertTrue(back.released);assertNull(a.alertPair);assertEquals(1f,original.gain,0f)
            assertEquals(0,a.screen.paddingRight+a.screen.paddingBottom)
            assertSame(original.player,a.player);assertFalse(original.released);assertEquals(0,original.starts)
            val left=Stream(a)
            val board=mount(left)
            a.alertPair!!.onRenderedFirstFrame()
            if(mobile)board.panes[0].performClick() else keypress(KeyEvent.KEYCODE_DPAD_CENTER)
            assertTrue(left.released);assertSame(original.player,a.player);assertTrue(a.full)
            val final=Stream(a)
            val target=mount(final)
            a.alertPair!!.onRenderedFirstFrame()
            if(mobile){target.panes[1].performClick();target.panes[1].performClick()}
            else{keypress(KeyEvent.KEYCODE_DPAD_RIGHT);keypress(KeyEvent.KEYCODE_DPAD_CENTER)}
            assertNull(a.alertPair);assertSame(final.player,a.player);assertSame(final.player,a.screen.player)
            assertTrue(a.full);assertEquals(two,a.playing)
            assertEquals(0,original.starts);assertTrue(original.released);assertFalse(final.released)
            assertEquals(1f,final.gain,0f);assertEquals(0,final.starts);assertEquals(1,Connections.count(key))
            a.release();assertEquals(0,Connections.count(key));assertTrue(final.released)
            println("PAIR ${BuildConfig.FLAVOR} stream cap, first-frame gate, error, audio, Back, both fullscreen choices, lease cleanup")
        }finally{a.alertPair?.close();a.release();ctrl.destroy()}
    }
}
