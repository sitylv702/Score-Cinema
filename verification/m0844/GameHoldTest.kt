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
class GameHoldTest {
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private var at=java.time.Instant.parse("2026-12-21T22:00:00Z").toEpochMilli()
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
    @Test fun liveTransitionWithPregameVideo(){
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

        val pins=SportsFollows(a,"day-hold")
        val kickoff=at+3600000L
        val pre=game.copy(state="pre",start=kickoff,detail="Scheduled")
        fun bind(g:Match){
            day.bind(listOf(g.asEvent(at)),pins,false,at)
            fun px(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
            repeat(3){
                day.measure(px(1920),px(1080));day.layout(0,0,1920,1080)
                day.viewTreeObserver.dispatchOnPreDraw()
            }
            step(300)
        }
        try{
            a.setContentView(day)
            bind(pre)
            val card=day.child("day-card-"+game.id)
            assertTrue(card.requestFocusFromTouch())
            step(700)
            assertTrue(play.opened.isEmpty())
            key(KeyEvent.KEYCODE_DPAD_CENTER,day::dispatchKeyEvent)
            step(350)
            val chooser=requireNotNull(ShadowDialog.getLatestDialog())
            assertTrue(chooser.isShowing)
            val item=requireNotNull(chooser.window).decorView.feed(arena)
            assertTrue(item.performClick());step()
            assertFalse(chooser.isShowing)
            assertEquals(listOf(arena),play.opened)
            day.preview.frame();day.preview.verified(arena.key)
            assertTrue(card.requestFocusFromTouch())
            at=kickoff+100000
            bind(pre)
            val wait=pre.copy(state="delayed",detail="Weather delay",verifiedAt=at)
            bind(wait)
            for(part in listOf("First quarter","Halftime","Overtime")){
                at+=60000
                bind(pre.copy(state="in",detail=part,verifiedAt=at))
                assertTrue(day.child("day-card-"+game.id).hasFocus())
            }
            at+=60000
            val final=pre.copy(state="post",end=at,detail="Final",verifiedAt=at)
            bind(final)
            at+=299999
            bind(final)
            assertTrue(day.child("day-card-"+game.id).isShown)
            at++
            bind(final)
            assertTrue(day.findViewWithTag<View>("day-card-"+game.id)?.isShown!=true)
            assertTrue(day.preview.hasFrame)
            assertEquals(0,play.stops)
            assertEquals(listOf(arena),play.opened)
            println("HOLD pregame pick, delayed start, live, halftime, overtime, final grace, zero playback interruptions")
        }finally{day.pause();host.destroy()}
    }
}
