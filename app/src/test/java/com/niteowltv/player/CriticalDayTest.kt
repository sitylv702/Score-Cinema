package com.niteowltv.player

import android.content.Intent
import android.view.*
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
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
class CriticalDayTest{
    private fun navigation(body:(PlayerActivity,View,()->Unit)->Unit){
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get()
        a.mode=SportsCenter.MODE;a.root()
        a.openSportsCenter(0)
        val root=a.findViewById<View>(android.R.id.content)
        val size={
            repeat(2){
                root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
                root.layout(0,0,1920,1080)
                root.viewTreeObserver.dispatchOnPreDraw()
            }
        }
        try{size();body(a,root,size)}finally{ctrl.destroy()}
    }
    private fun View.child(t:String)=requireNotNull(findViewWithTag<View>(t)){t}
    private fun PlayerActivity.backKey(){
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK))
    }
    @Test fun repeatReturn()=navigation{a,root,layout->
        val times=mutableListOf<Long>()
        repeat(6){
            val tile=root.child("Game Day")
            if(!a.isHandheld())assertTrue(tile.requestFocusFromTouch())
            tile.performClick();layout()
            val day=root.child("elite-game-day")
            if(!a.isHandheld())day.child("day-filter-2").requestFocusFromTouch()
            val t=System.nanoTime()
            a.backKey();layout()
            times+=(System.nanoTime()-t)/1000
            assertTrue(a.centerVisible && !a.isFinishing)
            assertFalse(day.isAttachedToWindow)
            assertNull(a.player)
            if(!a.isHandheld()){
                assertSame("focus after return: "+root.findFocus()?.tag,tile,root.findFocus())
                val target=tile.focusSearch(View.FOCUS_RIGHT)
                assertSame(root.child("Command Center"),target)
                assertTrue(target.requestFocus());assertTrue(target.hasFocus())
                assertTrue(target.focusSearch(View.FOCUS_LEFT).requestFocus())
                assertTrue(tile.hasFocus())
            }
        }
        println("Return microseconds "+times)
    }
    @Test fun strayBackReleaseCannotPopDay()=navigation{a,root,layout->
        root.child("Game Day").performClick();layout()
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK));layout()
        assertNotNull(root.findViewWithTag<View>("elite-game-day"))
        a.backKey();layout()
        assertNotNull(root.findViewWithTag<View>("elite-sports"))
    }
    @Test fun detachedTileCannotStrandFocus()=navigation{a,root,layout->
        if(a.isHandheld())return@navigation
        root.child("Game Day").performClick();layout()
        root.child("day-filter-2").requestFocusFromTouch()
        a.backKey();layout()
        assertSame(root.child("Game Day"),root.findFocus())
    }
    @Test fun failedMetadataDoesNotDropActiveLease(){
        val g=DayReplay.games().first()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        var starts=0;var stops=0;var attempts=0;var cancelled=false
        val transport=object:DayPlayback{
            override suspend fun resolve(g:Match):Broadcast{
                when(++attempts){
                    2->try{delay(9000)}finally{cancelled=true}
                    3->throw java.io.IOException("offline")
                }
                return Broadcast(Station(g.id,"Sports",g.id,"https://test.invalid/game"),"Feed")
            }
            override fun stop(){stops++}
            override fun open(b:Broadcast):Boolean{starts++;return true}
            override fun volume(level:Float){}
        }
        val p=DayPreview(scope,transport,{DayReplay.at},{_,_->},{})
        fun tick(ms:Long)=Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)
        try{
            p.select(g,true);tick(700);p.frame();p.guideChanged();tick(4800)
            // Healthy playback has no reason to start a speculative re-tune or another lookup.
            assertFalse(cancelled);p.guideChanged();tick(400)
            assertEquals(1,attempts);assertEquals(1,starts);assertEquals(0,stops)
            p.clear();assertEquals(1,stops)
        }finally{p.clear();scope.cancel()}
    }
    @Test fun guideBurstWhileResolving(){
        val g=DayReplay.games().first()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        var starts=0;var lookups=0;var sound=0f
        val transport=object:DayPlayback{
            override suspend fun resolve(g:Match):Broadcast{
                lookups++;delay(350)
                return Broadcast(Station(g.id,"Sports",g.id,"https://test.invalid/game"),"Feed")
            }
            override fun stop(){}
            override fun open(b:Broadcast):Boolean{starts++;return true}
            override fun volume(level:Float){sound=level}
        }
        val p=DayPreview(scope,transport,{DayReplay.at},{_,_->},{})
        fun tick(ms:Long)=Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)
        try{
            p.select(g,true);tick(630)
            repeat(10){p.guideChanged();tick(100)}
            println("Guide burst at 1630 ms opens="+starts+" lookups="+lookups)
            assertEquals(1,starts);assertEquals(1f,sound);assertTrue(lookups<=2)
        }finally{p.clear();scope.cancel()}
    }
}
