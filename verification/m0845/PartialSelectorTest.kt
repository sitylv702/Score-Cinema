package com.niteowltv.player

import android.app.Dialog
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The UI must not wait for a completed channel search. The controlled provider
 * never completes, even after publishing more accurate intermediate rankings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PartialSelectorTest {
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val main get()=Shadows.shadowOf(Looper.getMainLooper())
    private fun tick()=main.idleFor(20,TimeUnit.MILLISECONDS)
    private fun press(dialog:Dialog,key:Int){
        for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))dialog.dispatchKeyEvent(KeyEvent(action,key))
        tick()
    }
    private fun await(check:()->Boolean){
        val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
        while(!check() && System.nanoTime()<end){
            tick()
            Thread.sleep(4)
        }
        assertTrue("No incremental selector publication",check())
    }
    private fun station(i:Int,name:String="Metro $i")=
        Station(name,"Sports","local-$i","https://fixture.invalid/$i")
    private fun row(s:Station,tier:DayTier)=DayCandidate(s,tier,"Event match",s.name.lowercase())
    private class Held(private val cached:List<DayCandidate>):DayPlayback{
        var searches=0
        var cancelled=0
        var publish:((List<DayCandidate>)->Unit)?=null
        val starts=mutableListOf<Station>()
        override suspend fun resolve(g:Match):Broadcast?=null
        override fun cachedCandidates(g:Match)=cached
        override suspend fun discover(g:Match,best:List<Broadcast>,partial:(List<DayCandidate>)->Unit):List<DayCandidate>{
            searches++
            publish=partial
            try{awaitCancellation()}finally{cancelled++}
        }
        override fun open(b:Broadcast):Boolean{starts+=b.station;return true}
        override fun stop(){}
        override fun volume(level:Float){}
    }

    @Test fun cachedRowPromotedAcrossPagesThenPickedDuringScan()=exercise(true)
    @Test fun firstBatchWithoutCacheAndBackWhileSearching()=exercise(false)
    private fun exercise(warm:Boolean){
        if(phone)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get()
        ctrl.windowFocusChanged(true)
        val now=System.currentTimeMillis()
        val g=Match("NFL/partial","NFL",now-600000L,Side("New England Patriots","NE"),
            Side("Buffalo Bills","BUF"),"in","First quarter",emptyList(),verifiedAt=now)
        val focus=station(80)
        val spare=station(90,"Other channel")
        val early=listOf(row(focus,DayTier.POSSIBLE))
        val more=(1..11).map{row(station(it),DayTier.BEST)}
        val later=(101..260).map{row(station(it,"National $it"),DayTier.SPORTS)}
        val updated=more+row(focus,DayTier.BEST)+row(spare,DayTier.SPORTS)+later
        val fixture=Held(if(warm)early else emptyList())
        val day=DayPreview(a.scope,fixture,{now},{_,_->},{})
        var closed=0
        var owner:Dialog?=null
        try{
            a.lineup=Lineup(updated.map{it.station},"",1)
            a.shows=emptyMap()
            day.select(g,false)
            val dialog=DayBroadcasts.open(SportsSkin(a),day,g,{fail("no fullscreen")},{closed++})
            owner=dialog
            val root=requireNotNull(dialog.window).decorView
            fun find(tag:String)=root.findViewWithTag<View>(tag)
            fun feed(s:Station)=find("feed-"+s.key)
            if(warm)assertNotNull("cached channel must bind synchronously",feed(focus))
            tick()
            val emit=requireNotNull(fixture.publish)
            if(!warm){
                assertNull(feed(focus))
                emit(early)
                tick()
            }
            val initial=requireNotNull(feed(focus))
            assertTrue(initial.isShown)
            assertTrue(initial.contentDescription.toString().contains("unverified",true))
            assertEquals(1,fixture.searches)
            assertEquals(0,fixture.cancelled)
            assertTrue(fixture.starts.isEmpty())
            if(warm){
                val search=find("day-broadcast-search") as EditText
                assertTrue(search.requestFocusFromTouch())
                search.setText("MeTrO")
                tick()
                emit(early+row(spare,DayTier.SPORTS))
                tick()
                assertTrue(search.hasFocus())
                assertEquals("MeTrO",search.text.toString())
                assertNull(feed(spare))
                assertTrue(initial.requestFocusFromTouch())
                emit(updated)
                await{find("day-prev-BEST")!=null}
                assertSame("refinement replaced a held row",initial,feed(focus))
                assertTrue(initial.hasFocus())
                assertTrue(initial.contentDescription.toString().contains("unverified",true))
                assertNull(feed(spare))
                assertEquals("MeTrO",search.text.toString())
                day.guideChanged()
                tick()
                assertEquals("same snapshot must not restart discovery",1,fixture.searches)
                assertEquals(0,fixture.cancelled)
                assertTrue(fixture.starts.isEmpty())
                if(phone){assertTrue(initial.performClick());tick()}
                else press(dialog,KeyEvent.KEYCODE_DPAD_CENTER)
                assertEquals(listOf(focus),fixture.starts)
                assertEquals(focus,day.currentRoute?.station)
            }else{
                press(dialog,KeyEvent.KEYCODE_BACK)
                assertTrue(fixture.starts.isEmpty())
            }
            assertFalse(dialog.isShowing)
            assertEquals(1,closed)
            assertEquals(1,fixture.cancelled)
            assertNull(day.onBroadcastChange)
            // Replay a stale callback from the canceled scan.
            emit(updated)
            tick()
            assertFalse(dialog.isShowing)
            assertEquals(if(warm)1 else 0,fixture.starts.size)
            println("PARTIAL " + BuildConfig.FLAVOR + if(warm)
                " immediate cache, incremental search, retained focus across pages, manual tune during discovery"
                else " no cache, early options, Back cancels discovery, late publication ignored")
        }finally{
            owner?.dismiss()
            day.clear()
            ctrl.destroy()
        }
    }
}
