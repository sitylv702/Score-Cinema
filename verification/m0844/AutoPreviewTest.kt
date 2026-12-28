package com.niteowltv.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.KeyEvent
import android.view.KeyEvent.*
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** TV remote replay. Uses the recorded DayReplay games and two local routes per game.
 * No player, provider, real odds lookup or network artwork is required. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutoPreviewTest {
    private class Playback:DayPlayback {
        val opens=mutableListOf<String>()
        var current:String?=null
        var stops=0
        var slow=""
        var failed=""
        val lookups=mutableListOf<String>()
        val cancelled=mutableListOf<String>()
        override suspend fun resolve(g:Match)=Broadcast(
            Station(g.id,"Sports",g.id,"https://test.invalid/"+g.id),"Live game")
        override suspend fun choices(g:Match):List<Broadcast>{
            lookups+=g.id
            if(g.id==failed)return emptyList()
            if(g.id==slow)try{delay(1500)}catch(e:CancellationException){cancelled+=g.id;throw e}
            val first=resolve(g)
            return listOf(first,first.copy(station=first.station.copy(
                name="Alternate",id="alternate",url=first.station.url+"-second")))
        }
        override fun open(b:Broadcast):Boolean{
            check(current==null)
            current=b.station.name
            opens+=b.station.name
            return true
        }
        override fun stop(){check(current!=null);current=null;stops++}
        override fun volume(level:Float){}
    }
    private fun step(ms:Long)=Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)
    private fun View.child(id:String)=requireNotNull(findViewWithTag<View>(id)){id}

    // Sample four edge centres in the native drawing. A sidebar, label, or
    // transparent foreground alone cannot pass as a visible focus outline.
    private fun ring(view:View,expected:Boolean=true){
        assertTrue("hidden view ${view.tag}",view.isShown && view.width>0 && view.height>0)
        if(expected)assertTrue("focus missing ${view.tag}",view.isFocused)
        val w=view.width
        val h=view.height
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        try{
            view.draw(Canvas(bitmap))
            fun gold(x:Int,y:Int):Boolean{
                val c=bitmap.getPixel(x,y)
                return Color.alpha(c)>200 && Color.red(c)>=190 && Color.green(c)>=145 &&
                    Color.red(c)-Color.blue(c)>=40 && Color.green(c)>Color.blue(c)
            }
            val edges=listOf<(Int)->Boolean>(
                {gold(w/2,it)}, {gold(w/2,h-1-it)}, {gold(it,h/2)}, {gold(w-1-it,h/2)})
            val painted=edges.count{check->(0 until 10).any(check)}
            assertEquals("gold edges on ${view.tag}",if(expected)4 else 0,painted)
        }finally{bitmap.recycle()}
    }

    @Test fun remotePreviewAndCancellation(){
        val doc=JSONObject(File("src/test/resources/day/snapshots.json").readText())
        val at=requireNotNull(GameCalendar.instant(doc.getString("at")))
        val matches=doc.getJSONArray("matches")
        val rows=(0 until matches.length()).map{i->
            val record=matches.getJSONObject(i)
            val body=JSONObject().put("events",JSONArray().put(record.getJSONObject("event")))
            val g=Scoreboards.parse(record.getString("league"),body.toString()).single()
            g.copy(verifiedAt=at,first=g.first.copy(logo=""),second=g.second.copy(logo="")).asEvent(at)
        }
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        val play=Playback()
        val offline=object:DayData(a){override suspend fun insights(g:Match):DayInsights?=null}
        val day=EliteGameDay(a,SportsCenter(a,SportsCenter.DAY){},offline,play){at}
        val pins=SportsFollows(a,"remote-replay")
        fun layout(){
            repeat(3){
                day.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
                day.layout(0,0,1920,1080)
                day.viewTreeObserver.dispatchOnPreDraw()
            }
        }
        fun key(code:Int){
            for(action in listOf(ACTION_DOWN,ACTION_UP))day.dispatchKeyEvent(KeyEvent(action,code))
            step(65)
        }
        fun card(i:Int)=day.child("day-card-"+rows[i].id)
        val video=day.child("day-preview")
        fun chooser()=requireNotNull(ShadowDialog.getLatestDialog()).also{
            assertTrue(it.isShowing)
            it.window!!.decorView.child("day-broadcasts")
        }
        try{
            a.setContentView(day)
            day.bind(rows,pins,false,at)
            layout()
            step(850)
            if(play.current!=null)day.preview.frame()
            assertTrue(card(0).requestFocusFromTouch())
            ring(card(0))
            val initial=play.opens.toList()
            key(KEYCODE_DPAD_DOWN)
            ring(card(1))
            assertEquals("no tune during dwell",initial,play.opens)
            step(250)
            assertEquals(initial+rows[1].id,play.opens)
            day.preview.frame()
            assertTrue(card(1).isActivated)
            key(KEYCODE_DPAD_CENTER)
            assertEquals("OK on the playing game never restarts it",initial+rows[1].id,play.opens)

            // Only the final row may resolve. Keep the old single stream until then.
            val before=play.lookups.size
            val stopped=play.stops
            repeat(6){key(KEYCODE_DPAD_DOWN)}
            ring(card(7))
            assertTrue(day.child("day-rail").scrollY>0)
            key(KEYCODE_DPAD_UP)
            ring(card(6))
            assertEquals(before,play.lookups.size)
            assertEquals(stopped,play.stops)
            assertTrue(card(1).isActivated)
            assertFalse(card(6).isActivated)
            val updated=requireNotNull(rows[6].game).copy(detail="Q4 · 02:17")
            val refresh=rows.toMutableList().apply{this[6]=updated.asEvent(at)}
            day.bind(refresh,pins,false,at)
            layout()
            step(270)
            day.preview.frame()
            assertEquals(listOf(rows[6].id),play.lookups.drop(before))
            assertEquals(updated.detail,day.preview.game?.detail)
            assertTrue(card(6).isActivated)
            assertFalse(card(1).isActivated)
            ring(card(6))

            // Slow metadata for a discarded destination must never take back the player.
            play.slow=rows[5].id
            key(KEYCODE_DPAD_UP)
            step(260)
            assertEquals(play.slow,play.lookups.last())
            key(KEYCODE_DPAD_UP)
            assertEquals(listOf(play.slow),play.cancelled)
            day.bind(rows,pins,false,at)
            layout()
            step(250)
            day.preview.frame()
            step(1700)
            assertEquals(rows[4].id,play.current)
            assertFalse(play.slow in play.opens)
            assertEquals(1,play.lookups.count{it==play.slow})
            play.slow=""
            ring(card(4))

            // Left + OK within 240 ms must target the new game without a second wait.
            key(KEYCODE_DPAD_DOWN)
            key(KEYCODE_DPAD_LEFT)
            ring(video)
            key(KEYCODE_DPAD_CENTER)
            val dlg=chooser()
            assertEquals(rows[5].id,day.preview.game?.id)
            assertEquals(rows[5].id,play.current)
            day.preview.frame()
            val committed=play.opens.toList()
            for(action in listOf(ACTION_DOWN,ACTION_UP))dlg.dispatchKeyEvent(KeyEvent(action,KEYCODE_BACK))
            step(100)
            assertFalse(dlg.isShowing)
            ring(video)
            key(KEYCODE_DPAD_RIGHT)
            ring(card(5))
            step(350)
            assertEquals(committed,play.opens)

            // No automatic match must still leave the selector and Back available.
            play.failed=rows[6].id
            key(KEYCODE_DPAD_DOWN)
            step(270)
            assertNull(play.current)
            ring(card(6))
            key(KEYCODE_DPAD_LEFT)
            key(KEYCODE_DPAD_CENTER)
            val missing=chooser()
            assertEquals(rows[6].id,day.preview.game?.id)
            missing.dismiss()
            step(100)
            ring(video)
            key(KEYCODE_DPAD_RIGHT)
            ring(card(6))

            // Leaving the page invalidates a pending selection.
            key(KEYCODE_DPAD_UP)
            val calls=play.lookups.size
            day.pause()
            step(850)
            assertEquals(calls,play.lookups.size)
            assertNull(play.current)
            assertEquals(play.opens.size,play.stops)
            println("AUTO preview up/down, 240 ms dwell, rapid scroll, stale lookup cancellation, score refresh, immediate selector, gold focus, Back and pause passed. Opens="+play.opens)
        }finally{day.pause();controller.destroy()}
    }
}
