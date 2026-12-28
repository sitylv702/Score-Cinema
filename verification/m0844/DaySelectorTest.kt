package com.niteowltv.player

import android.app.Dialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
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
import java.io.File
import java.util.concurrent.TimeUnit

/** The real Game Day, discovery, dialog and manual preview path run against a
 * configured offline lineup. Only transport, guide service and video are fakes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DaySelectorTest {
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val at=java.time.Instant.parse("2026-12-21T22:00:00Z").toEpochMilli()
    private val game=Match("NFL/223","NFL",at-600000L,Side("New England Patriots","NE"),
        Side("Buffalo Bills","BUF"),"in","1st quarter",emptyList(),verifiedAt=at)
    private val metro=Station("Metro Feed 1","NFL Sunday Ticket","metro","https://test.invalid/metro")
    private val arena=Station("Arena 222","NFL PPV","arena","https://test.invalid/arena")
    private val home=Station("Patriots Home","NFL","home","https://test.invalid/home")
    private val extras=(1..15).map{n->Station("Sports Feed $n","Sports","feed-$n","https://test.invalid/sport/$n")}

    private inner class Fake(private val host:PlayerActivity):DayPlayback {
        val opened=mutableListOf<Station>()
        val remembered=mutableListOf<Station>()
        var stops=0
        override suspend fun resolve(g:Match):Broadcast?=null
        override suspend fun discover(g:Match,best:List<Broadcast>):List<DayCandidate>{
            check(GameFinish.same(game,g))
            return DayDiscovery.find(g,host.lineup.channels,host.shows,at,best)
        }
        override fun manualAllowed(g:Match,s:Station)=GameFinish.same(game,g) && s in host.lineup.channels
        override fun open(b:Broadcast):Boolean{opened+=b.station;return true}
        override fun remember(g:Match,s:Station){check(GameFinish.same(game,g));remembered+=s}
        override fun stop(){stops++}
        override fun volume(level:Float){}
    }

    private fun step(ms:Long=80){Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)}
    private fun View.child(name:String)=requireNotNull(findViewWithTag<View>(name)){"Missing $name"}
    private fun View.feed(s:Station)=child("feed-"+s.key)
    private fun View.missing(s:Station)=findViewWithTag<View>("feed-"+s.key)?.isShown!=true
    private fun key(code:Int,send:(KeyEvent)->Boolean){
        for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))send(KeyEvent(action,code))
        step()
    }
    private fun capture(panel:View){
        val folder=System.getenv("D")?.let{File(it,"render/selector")}?:return
        folder.mkdirs()
        check(panel.width>0 && panel.height>0)
        val img=Bitmap.createBitmap(panel.width,panel.height,Bitmap.Config.ARGB_8888)
        try{
            panel.draw(Canvas(img))
            File(folder,BuildConfig.FLAVOR+".png").outputStream().use{check(img.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{img.recycle()}
    }

    @Test fun emptyGuideSearchChooseAndReturn(){
        if(phone)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val host=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=host.get()
        a.lineup=Lineup(listOf(metro,arena,home)+extras,"",1)
        a.shows=emptyMap()
        val data=object:DayData(a){override suspend fun insights(g:Match):DayInsights?=null}
        val play=Fake(a)
        val day=EliteGameDay(a,SportsCenter(a,SportsCenter.DAY){},data,play){at}
        val video=day.child("day-preview")
        fun chooser():Dialog {
            if(phone)assertTrue(video.performClick()) else {
                assertTrue(video.requestFocusFromTouch())
                key(KeyEvent.KEYCODE_DPAD_CENTER,day::dispatchKeyEvent)
            }
            step(300)
            val dialog=requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(dialog.isShowing)
            return dialog
        }
        fun panel(dialog:Dialog)=requireNotNull(dialog.window).decorView.child("day-broadcasts")
        fun back(dialog:Dialog){
            key(KeyEvent.KEYCODE_BACK,dialog::dispatchKeyEvent)
            assertFalse(dialog.isShowing)
            if(!phone)assertTrue("Back restores focus to video",video.isFocused)
        }
        try{
            a.setContentView(day)
            day.bind(listOf(game.asEvent(at)),SportsFollows(a,"test-day-selector"),false,at)
            fun px(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
            val w=if(phone)1296 else 1920
            val h=if(phone)2808 else 1080
            repeat(3){
                day.measure(px(w),px(h));day.layout(0,0,w,h)
                day.viewTreeObserver.dispatchOnPreDraw()
            }
            step(900)
            assertTrue(play.opened.isEmpty())
            val first=chooser()
            val results=panel(first)
            for(section in listOf("POSSIBLE","LEAGUE","SPORTS"))
                assertTrue(results.child("day-section-"+section).isShown)
            for(s in listOf(home,arena,metro)){
                val row=results.feed(s)
                assertTrue("Uncertain feed must be labelled",row.contentDescription.toString().contains("unverified",true))
                assertTrue(row.requestFocusFromTouch())
                step()
            }
            assertTrue("Moving focus inside the list cannot tune",play.opened.isEmpty())
            capture(results)
            assertTrue(results.child("day-next-SPORTS").performClick())
            step()
            assertTrue(results.child("day-prev-SPORTS").isShown)
            assertTrue(play.opened.isEmpty())
            back(first)
            assertTrue(play.opened.isEmpty())

            val second=chooser()
            val list=panel(second)
            val search=list.child("day-broadcast-search") as EditText
            assertTrue(search.requestFocusFromTouch())
            // Search the entire configured sports lineup, including off-page rows.
            search.setText("Feed 15")
            step(400)
            assertTrue(list.feed(extras.last()).isShown)
            assertTrue(list.missing(arena))
            search.setText("aReNa")
            step(400)
            assertTrue(list.missing(metro))
            val pick=list.feed(arena)
            if(!phone){
                key(KeyEvent.KEYCODE_DPAD_DOWN,second::dispatchKeyEvent)
                assertTrue("Down from search enters filtered rows",pick.isFocused)
            }
            assertTrue(play.opened.isEmpty())
            if(phone)assertTrue(pick.performClick()) else key(KeyEvent.KEYCODE_DPAD_CENTER,second::dispatchKeyEvent)
            step(300)
            assertFalse(second.isShowing)
            assertEquals(listOf(arena),play.opened)
            assertTrue(play.remembered.isEmpty())
            day.preview.frame()
            day.preview.verified(arena.key)
            assertEquals(listOf(arena),play.remembered)
            assertEquals(game.id,day.preview.activeGame?.id)
            val third=chooser()
            assertTrue(panel(third).feed(metro).requestFocusFromTouch())
            step(350)
            back(third)
            assertEquals("Browsing cannot replace a working stream",listOf(arena),play.opened)
            assertEquals(0,play.stops)
            assertTrue(day.preview.hasFrame)
            println("SELECTOR "+BuildConfig.FLAVOR+" no EPG, unverified options, search across pages, explicit tune, verification and Back passed")
        }finally{
            day.pause()
            host.destroy()
        }
    }
}
