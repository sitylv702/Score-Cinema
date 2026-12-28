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
import java.util.concurrent.TimeUnit

/** TV remote replay. Uses the recorded DayReplay games and two local routes per game.
 * No player, provider, real odds lookup or network artwork is required. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GameDayRemoteTest {
    private class Playback:DayPlayback {
        val opens=mutableListOf<String>()
        var current:String?=null
        var stops=0
        override suspend fun resolve(g:Match)=Broadcast(
            Station(g.id,"Sports",g.id,"https://test.invalid/"+g.id),"Live game")
        override suspend fun choices(g:Match):List<Broadcast>{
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

    @Test fun navigateTuneBrowseAndReturn(){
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
            step(900)
            ring(card(1))
            assertEquals(initial,play.opens)
            key(KEYCODE_DPAD_CENTER)
            step(100)
            day.preview.frame()
            assertEquals(initial+rows[1].id,play.opens)
            assertEquals(rows[1].id,play.current)
            assertTrue(card(1).isActivated)
            val opens=play.opens.toList()
            val stops=play.stops
            fun unchanged(){
                assertEquals(opens,play.opens)
                assertEquals(stops,play.stops)
                assertEquals(rows[1].id,play.current)
                assertEquals(rows[1].id,day.preview.activeGame?.id)
                assertTrue("playing marker follows the stream",card(1).isActivated)
                assertFalse("browsing has its own focus",card(6).isActivated)
            }

            // Leave the playing game and scroll beyond the first six rows.
            repeat(6){key(KEYCODE_DPAD_DOWN)}
            ring(card(7))
            assertTrue(day.child("day-rail").scrollY>0)
            key(KEYCODE_DPAD_UP)
            ring(card(6))
            val updated=requireNotNull(rows[1].game).copy(detail="Q4 · 02:17")
            val refresh=rows.toMutableList().apply{this[1]=updated.asEvent(at)}
            day.bind(refresh,pins,false,at)
            layout()
            step(1000)
            ring(card(6))
            unchanged()
            key(KEYCODE_DPAD_LEFT)
            ring(video)
            key(KEYCODE_DPAD_RIGHT)
            ring(card(6))
            unchanged()
            key(KEYCODE_DPAD_LEFT)
            key(KEYCODE_DPAD_CENTER)
            val dialog=chooser()
            val alternate=day.preview.stations().last()
            assertTrue(alternate.url.endsWith(rows[1].id+"-second"))
            val item=dialog.window!!.decorView.child("feed-"+alternate.key)
            assertTrue(item.requestFocusFromTouch())
            step(100)
            ring(item)
            unchanged()
            for(action in listOf(ACTION_DOWN,ACTION_UP))dialog.dispatchKeyEvent(KeyEvent(action,KEYCODE_BACK))
            step(100)
            assertFalse(dialog.isShowing)
            ring(video)
            key(KEYCODE_DPAD_RIGHT)
            ring(card(6))
            unchanged()

            key(KEYCODE_DPAD_LEFT)
            key(KEYCODE_DPAD_CENTER)
            val savedOutline=video.foreground
            val full=chooser().window!!.decorView.child("day-toggle-full")
            assertTrue(full.requestFocusFromTouch())
            step(50)
            ring(full)
            assertTrue(full.performClick())
            step(80)
            layout()
            assertTrue(day.preview.fullscreen)
            assertEquals(day.width,video.width)
            assertEquals(day.height,video.height)
            assertNull(video.foreground)
            ring(video,false)
            assertTrue(day.back())
            assertSame(savedOutline,video.foreground)
            layout()
            step(50)
            ring(video)
            key(KEYCODE_DPAD_RIGHT)
            ring(card(6))
            unchanged()

            repeat(6){key(KEYCODE_DPAD_UP)}
            ring(card(0))
            key(KEYCODE_DPAD_UP)
            ring(day.child("day-filter-4"))
            for(tag in listOf("day-filter-3","day-filter-2","day-filter-0","day-alerts")){
                val control=day.child(tag)
                assertTrue(control.requestFocus())
                ring(control)
            }
            step(900)
            unchanged()
            println("Game Day TV: D-pad, native gold outlines, explicit OK, scroll + score refresh, matching feeds, Back, fullscreen and focus return passed")
        }finally{day.pause();controller.destroy()}
    }
}
