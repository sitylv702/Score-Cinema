package com.niteowltv.player

import android.os.Looper
import android.view.*
import android.widget.*
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Fullscreen340Test {
    private val one=Station("ESPN HD","Sports","a","https://example.invalid/one")
    private val two=Station("ESPN 2","Sports","b","https://example.invalid/two")
    private val account=Source("https://example.invalid/list",limit=2)
    private fun leases()=Connections.count(account.reservationKey())
    private fun View.nodes():Sequence<View> = sequence{
        yield(this@nodes)
        if(this@nodes is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).nodes())
    }
    private fun runScreen(block:(PlayerActivity)->Unit){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        try {
            c.windowFocusChanged(true)
            a.sources=listOf(account);a.lineup=Lineup(listOf(one,two),"",2)
            a.window.decorView.requestFocusFromTouch()
            block(a)
        }finally{c.pause().stop().destroy()}
        assertEquals(0,leases())
    }
    private fun PlayerActivity.layout(){
        val v=window.decorView
        v.measure(View.MeasureSpec.makeMeasureSpec(1536,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(864,View.MeasureSpec.EXACTLY))
        v.layout(0,0,1536,864)
    }
    private fun PlayerActivity.key(code:Int=KeyEvent.KEYCODE_DPAD_CENTER){
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
    }
    private fun PlayerActivity.field(name:String)=PlayerActivity::class.java.getDeclaredField(name).apply{isAccessible=true}
    private fun PlayerActivity.action(name:String)=window.decorView.nodes().filterIsInstance<Button>().single{it.text==name && it.isShown}
    private fun PlayerActivity.menu(touch:Boolean=false){
        if(touch)screen.performClick() else key()
        layout()
        assertFalse(window.decorView.nodes().filterIsInstance<Button>().any{it.text.toString() in listOf("Floating Window","RESTART SHOW")})
        val first=action("Recent Channels")
        if(!touch)assertTrue("Recent Channels gets initial focus",first.hasFocus())
        assertTrue(first.width>0 && first.height>0)
        val names=listOf("Recent Channels","Channels","Add to Favorites","Aspect","Info","Director","Player")
        val group=window.decorView.findViewWithTag<ViewGroup>("playback-actions")
        val buttons=group.nodes().filterIsInstance<Button>().filter{it.isShown}.toList()
        assertEquals(names,buttons.map{it.text.toString()})
        assertEquals(1,buttons.map{it.top}.distinct().size)
        val panel=window.decorView.findViewWithTag<View>("playback-controls")
        val h=findViewById<View>(android.R.id.content).height
        assertTrue("Compact premium controls",panel.height.toDouble()/h in .24.. .30)
        assertTrue(panel.findViewWithTag<View>("playback-header").isShown)
        assertFalse(window.decorView.nodes().any{it.contentDescription=="Seek in available buffer" && it.isShown})
    }
    private fun waitFor(check:()->Boolean){
        val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12)
        while(!check() && System.nanoTime()<end){
            shadowOf(Looper.getMainLooper()).idleFor(10,TimeUnit.MILLISECONDS)
            Thread.sleep(6)
        }
        assertTrue(check())
    }
    private fun PlayerActivity.guideVideo(replay:Boolean=false):OfficialGuide {
        timeline();layout()
        val guide=field("officialGuide").get(this) as OfficialGuide
        waitFor{guide.channelItems().size==2}
        layout()
        guide.grid.requestFocus()
        if(replay){
            val t=System.currentTimeMillis()
            OfficialGuide::class.java.getDeclaredMethod("play",String::class.java,Show::class.java)
                .apply{isAccessible=true}.invoke(guide,"https://example.invalid/archive",Show(t-9000,t-1000,"Test show",""))
        }else key()
        layout()
        assertTrue("Guide is fullscreen",guide.immersivePlayback)
        return guide
    }
    @Test fun guideRemoteReturnsToGridAndMovesOneLease()=runScreen{a->
        val g=a.guideVideo()
        val station=a.playing
        a.menu();a.onBackPressed()
        assertTrue(g.immersivePlayback)
        a.onBackPressed();a.layout()
        assertFalse(g.immersivePlayback)
        assertTrue(g.grid.hasFocus())
        assertEquals(station,g.selected)
        assertTrue(leases()<=1)
    }
    @Test fun liveBackRestoresSamePreviewNoPrompt()=runScreen{a->
        a.guide();a.tune(one);a.expand(true);a.layout()
        val original=a.player!!
        a.menu();a.onBackPressed();a.onBackPressed();a.layout()
        assertFalse(a.singleFullscreen())
        assertSame(original,a.player)
        assertEquals(one,a.playing)
        assertEquals(1,leases())
        assertFalse(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()?.isShowing==true)
    }
    @Test fun fiveFullscreenWatchesIgnorePreviewsAndRetainHistory()=runScreen{a->
        val stations=(1..6).map{one.copy(id="ch$it",name="Ch $it",url=one.url+"-$it")}
        val keys=stations.map{it.key}
        a.lineup=Lineup(stations,"",2)
        a.pref.edit().putString("recent","legacy").apply()
        val favorites=a.favorites().toList()
        a.guide();a.tune(stations.last());a.videoFrame(a.player!!)
        assertTrue(a.watchedChannels().isEmpty())
        a.tune(stations.first());a.videoFrame(a.player!!);a.expand(true)
        assertEquals(listOf(keys.first()),a.watchedChannels())
        for(s in stations.drop(1)){
            a.tune(s)
            assertFalse(s.key in a.watchedChannels())
            a.videoFrame(a.player!!);a.videoFrame(a.player!!)
        }
        assertEquals(keys.reversed().take(5),a.watchedChannels())
        a.tune(stations[2]);a.videoFrame(a.player!!)
        assertEquals(listOf(2,5,4,3,1).map{keys[it]},a.watchedChannels())
        assertTrue(a.recent().containsAll(keys+"legacy"))
        assertEquals(favorites,a.favorites().toList())
        a.playbackList(false)
        waitFor{org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing==true}
        val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val list=dialog.window!!.decorView.findViewWithTag<ListView>("playback-channel-list")
        assertEquals(5,list.adapter.count)
        assertTrue(list.adapter.getView(0,null,list).nodes().filterIsInstance<TextView>().any{"Ch 3" in it.text})
        dialog.dismiss()
    }
    @Test fun downAndOkUseOnePanelAndRecentTunesImmediately()=runScreen{a->
        a.guide();a.tune(two);a.expand(true);a.videoFrame(a.player!!)
        a.tune(one);a.videoFrame(a.player!!);a.layout()
        val original=a.player
        a.key(KeyEvent.KEYCODE_DPAD_DOWN);a.layout()
        val panel=a.window.decorView.findViewWithTag<View>("playback-controls")
        assertTrue(panel.isShown)
        assertTrue(a.action("Recent Channels").hasFocus())
        a.key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(a.action("Channels").hasFocus())
        a.key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(a.action("Recent Channels").hasFocus())
        a.key(KeyEvent.KEYCODE_BACK)
        assertFalse(panel.isShown)
        assertTrue(a.full);assertEquals(one,a.playing)
        a.menu()
        assertSame(panel,a.window.decorView.findViewWithTag<View>("playback-controls"))
        a.action("Recent Channels").performClick()
        waitFor{org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing==true}
        val d=org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val rows=d.window!!.decorView.findViewWithTag<ListView>("playback-channel-list")
        assertEquals(2,rows.adapter.count)
        assertEquals(1,rows.selectedItemPosition)
        rows.performItemClick(rows.adapter.getView(1,null,rows),1,1)
        assertEquals(two,a.playing)
        assertSame(original,a.player);assertEquals(1,leases());assertTrue(a.full)
        assertFalse(panel.isShown);assertFalse(d.isShowing)
    }
    @Test fun guideCatchUpStillOffersGoLive()=runScreen{a->
        val g=a.guideVideo(true)
        assertFalse(a.singleLive)
        a.menu()
        a.action("Player").performClick()
        val menu=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().listView
        assertEquals("GO LIVE",menu.adapter.getItem(0))
        menu.performItemClick(null,0,0)
        assertTrue(a.singleLive)
        assertTrue(g.immersivePlayback)
        assertEquals(1,leases())
    }
}
