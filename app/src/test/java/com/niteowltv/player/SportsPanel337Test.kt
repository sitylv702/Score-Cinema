package com.niteowltv.player

import android.view.*
import android.widget.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

private fun View.nodes():Sequence<View> =sequence {
    yield(this@nodes)
    if(this@nodes is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).nodes())
}
private fun View.layoutTv(){
    measure(View.MeasureSpec.makeMeasureSpec(1536,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(864,View.MeasureSpec.EXACTLY))
    layout(0,0,1536,864)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class SportsPanel337Test{
    @Test fun nativeSportsMenuAndGameDayHaveSameRowsAndBounds(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        var destination:String?=null
        val day=GameDay(a,{SportsCatalog.labels.associateWith{emptyList()}},{destination=it},{},{},{})
        try{
            val root=a.findViewById<ViewGroup>(android.R.id.content)
            a.guide(true)
            val sports=root.getChildAt(0) as ViewGroup
            sports.layoutTv()
            val panel=sports.nodes().filterIsInstance<SportsPanel>().single()
            day.open(true)
            val games=root.getChildAt(0) as GameBoard
            games.layoutTv()
            val other=games.nodes().filterIsInstance<SportsPanel>().single()
            assertEquals(panel.width,other.width)
            assertEquals(panel.height,other.height)
            assertEquals(panel.list.height,other.list.height)
            val names=HighlightCatalog.sidebar(SportsCatalog.labels)
            for((i,name) in names.withIndex()){
                val row=other.list.adapter.getView(i,null,other.list)
                assertEquals(name,row.contentDescription)
                if(name==FIGHT || name==HIGHLIGHTS){
                    other.list.performItemClick(row,i,i.toLong())
                    assertEquals(name,destination)
                }
            }
        }finally{day.close();c.pause().stop().destroy()}
    }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Preview337Test{
    @Test fun backFromFullscreenLeavesOneAudiblePreview(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val account=Source("https://example.invalid/list",limit=2)
        val one=Station("Test 1","Sports","1","https://example.invalid/one")
        val two=one.copy(name="Test 2",url="https://example.invalid/two")
        try{
            a.sources=listOf(account);a.lineup=Lineup(listOf(one,two),"",2)
            a.guide()
            val root=a.findViewById<ViewGroup>(android.R.id.content)
            root.layoutTv()
            a.tune(one);a.expand(true)
            val first=a.player!!
            a.onBackPressed()
            assertFalse(a.full)
            assertSame(first,a.player)
            assertEquals(1,Connections.count(account.reservationKey()))
            a.position=1;a.tune(two)
            assertEquals(1f,a.player!!.volume,0f)
            assertEquals(1,Connections.count(account.reservationKey()))
        }finally{c.pause().stop().destroy()}
        assertEquals(0,Connections.count(account.reservationKey()))
    }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class HomeEvent337Test{
    @Test fun homeCardUsesDedicatedEventIntentAndRestoresExactFocus(){
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        val a=c.get()
        try{
            c.windowFocusChanged(true);a.window.decorView.requestFocusFromTouch()
            val m=Match("nfl/test","NFL",System.currentTimeMillis()-10,Side("Patriots","NE"),Side("Bills","BUF"),"in","Q1",listOf("CBS"),verifiedAt=System.currentTimeMillis())
            val e=HomeEvent(m.id,"Patriots vs Bills",m.start,"LIVE",true,false,emptyList(),game=m)
            val display=MainActivity::class.java.getDeclaredMethod("showSchedule",HomeSchedule::class.java).apply{isAccessible=true}
            display.invoke(a,HomeSchedule(listOf(e),false,false))
            val root=a.findViewById<ViewGroup>(android.R.id.content)
            val tile=root.findViewWithTag<View>("game:"+m.id)
            a.window.decorView.layoutTv()
            assertTrue(tile.requestFocus());assertSame(tile,a.window.decorView.findFocus());tile.performClick()
            val next=org.robolectric.Shadows.shadowOf(a).nextStartedActivity
            assertEquals("event",next.getStringExtra("mode"))
            assertEquals(m.id,EventRequest.latest?.game?.id)
            val layout=root.nodes().filterIsInstance<EliteHome>().single()
            assertTrue(layout.buttons.getValue(HomeItem.SPORTS).requestFocus())
            assertTrue(layout.restoreReturningCard())
            assertSame(tile,a.window.decorView.findFocus())
        }finally{c.pause().stop().destroy()}
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class EventPlayback337Test {
    private fun waitFor(predicate:()->Boolean){
        val main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        val until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
        while(!predicate() && System.nanoTime()<until){main.idleFor(10,java.util.concurrent.TimeUnit.MILLISECONDS);Thread.sleep(8)}
        assertTrue(predicate())
    }
    @Test fun fullscreenGameRecoversToSameEventAndFinishesOnBack(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val account=Source("https://example.invalid/guide",limit=1)
        val hd=Station("CBS English HD","NFL","a","https://example.invalid/a")
        val alt=Station("Local Spanish HD","NFL","b","https://example.invalid/b")
        val wrong=Station("CBS English 4K","NFL","c","https://example.invalid/c")
        val now=System.currentTimeMillis()
        val match=Match("test","NFL",now-10000,Side("Patriots","NE"),Side("Bills","BUF"),"in","Q1",listOf("CBS"),verifiedAt=System.currentTimeMillis())
        val air=Show(match.start,now+60000,"Patriots vs Bills","Sports")
        val player=EventPlayer(a,EventRequest("Patriots vs Bills",game=match,live=true))
        try{
            a.sources=listOf(account);a.lineup=Lineup(listOf(wrong,alt,hd),"",1);a.mode="event"
            a.shows=mapOf(hd.key to listOf(air),alt.key to listOf(air),wrong.key to listOf(air.copy(title="Patriots vs Jets")))
            player.start()
            // Equal-tier, equal-quality feeds retain provider order without a language lock.
            waitFor{a.playing==alt}
            assertEquals(1,Connections.count(account.reservationKey()))
            assertTrue(a.window.decorView.nodes().none{it is GameBoard})
            assertSame(a.player,a.screen.player)
            player.failed("video output stalled")
            waitFor{a.playing==hd}
            assertEquals(1,Connections.count(account.reservationKey()))
            a.onBackPressed()
            assertTrue(a.isFinishing)
            assertEquals(0,Connections.count(account.reservationKey()))
        }finally{player.close();c.pause().stop().destroy()}
    }
    @Test fun selectedFightFeedStartsAndWrongSegmentIsNotAnAutomaticFallback(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val account=Source("https://example.invalid/guide",limit=1)
        val prelim=Station("ESPN English HD","UFC","a","https://example.invalid/early")
        val main=Station("Network English 4K","UFC","b","https://example.invalid/main")
        val now=System.currentTimeMillis()
        val f=Fight("test","UFC 501","UFC",now+3600000,"EARLY PRELIMS LIVE",verifiedAt=now)
        val air=Show(now-30000,now+60000,"UFC 501 Early prelims","Sports")
        val player=EventPlayer(a,EventRequest(f.title,fight=f,choice=EventCoverage.option(prelim,air,EventCoverage.EARLY)))
        try{
            a.sources=listOf(account);a.lineup=Lineup(listOf(main,prelim),"",1);a.mode="event"
            a.shows=mapOf(prelim.key to listOf(air),main.key to listOf(air.copy(title="UFC 501 Main Card")))
            player.start();waitFor{a.playing==prelim}
            assertSame(a.player,a.screen.player)
            player.failed("buffering timeout")
            waitFor{ShadowAlertDialog.getLatestAlertDialog()?.isShowing==true}
            assertNull(a.player)
            assertEquals(0,Connections.count(account.reservationKey()))
        }finally{player.close();c.pause().stop().destroy()}
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class FightWindow337Test{
    @Test fun watchNowOpensVerifiedOptionsAndPassesChosenFeed(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val now=System.currentTimeMillis()
        val f=Fight("test","UFC 501","UFC",now+3600000,"EARLY PRELIMS LIVE",verifiedAt=now)
        val feeds=listOf(Station("DAZN Spanish 4K","Sports","a","https://example.invalid/a"),
            Station("ABC English HD","Sports","b","https://example.invalid/b"),
            Station("ESPN English","Sports","c","https://example.invalid/c"))
        val screen=FightScreen(a){}
        try{
            a.mode="fight";a.lineup=Lineup(feeds,"",1)
            a.shows=feeds.associate{it.key to listOf(Show(now-1000,now+600000,if(it==feeds.last())"UFC 502" else "UFC 501 Early Prelims","Sports"))}
            val root=a.findViewById<ViewGroup>(android.R.id.content)
            FightScreen::class.java.getDeclaredMethod("build").apply{isAccessible=true}.invoke(screen)
            FightScreen::class.java.getDeclaredField("feeds").apply{isAccessible=true}.set(screen,listOf(f))
            screen.guideChanged()
            val main=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            val end=System.nanoTime()+10000000000L
            fun action()=root.findViewWithTag<TextView>("fight-action")
            while(action()?.text!="WATCH PRELIMS" && System.nanoTime()<end){main.idleFor(10,java.util.concurrent.TimeUnit.MILLISECONDS);Thread.sleep(10)}
            assertEquals("WATCH PRELIMS",action().text)
            action().performClick()
            val list=ShadowAlertDialog.getLatestAlertDialog().listView
            assertEquals(2,list.count)
            assertTrue(list.getItemAtPosition(0).toString().contains("DAZN Spanish 4K"))
            assertTrue(list.getItemAtPosition(1).toString().contains("Early prelims"))
            list.performItemClick(list.adapter.getView(1,null,list),1,1L)
            assertEquals(feeds[1],EventRequest.latest?.choice?.station)
            assertEquals("event",org.robolectric.Shadows.shadowOf(a).nextStartedActivity.getStringExtra("mode"))
        }finally{screen.pause();c.pause().stop().destroy()}
    }
}
