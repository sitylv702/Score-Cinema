package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import android.view.*
import android.widget.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

class FightSlots338Test {
    private fun feed(n:Int,name:String,group:String="PPV Events")=
        Station(name,group,"id$n","https://example.invalid/$n",number=n.toString())
    private val lineup=listOf(
        feed(7317,"LIVE EVENT 01 - 5pm UFC 335 Oliveira v Lopes"),
        feed(7318,"LIVE EVENT 02 - (HD) UFC 335 Oliveira v Lopes"),
        feed(7352,"PPV EVENT 01: EARLY PRELIMS UFC 335 (12.12 5:00 PM ET)"),
        feed(7353,"PPV EVENT 02: EARLY PRELIMS UFC 335 (12.12 5:00 PM ET)"),
        feed(7354,"PPV EVENT 03: PRELIMS UFC 335 (12.12 7:00 PM ET)"),
        feed(7355,"PPV EVENT 04: PRELIMS UFC 335 (12.12 7:00 PM ET)"),
        feed(7356,"PPV EVENT 05: UFC 335 Oliveira vs. Lopes (12.12 9:00 PM ET)"),
        feed(7357,"PPV EVENT 06: UFC 335 Oliveira vs. Lopes (12.12 9:00 PM ET)"),
        feed(7358,"PPV EVENT 07: UFC 335 Oliveira vs. Lopes (12.12 9:00 PM ET)"))
    private val fight=Fight("335","UFC 335: Oliveira vs. Lopes","UFC",GameCalendar.instant("2026-12-13T02:00Z")!!,"UPCOMING")
    private val now=GameCalendar.instant("2026-12-13T01:35Z")!!
    private val boxing=listOf(
        feed(7309,"BOXING 01 : Bivol vs. Smith & Soro vs. Liddard","Boxing"),
        feed(7310,"BOXING 02 : Bivol vs. Smith & Soro vs. Liddard","Boxing"),
        feed(7311,"BOXING 03 | Bivol vs. Smith & Soro vs. Liddard","Boxing"),
        feed(7312,"BOXING 04 | Lara v Tszyu","Boxing"),
        feed(7315,"Boxing 7: Jake Paul vs Anthony Joshua","Boxing"))
    private val bivol=Fight("boxing","Bivol vs Smith","Matchroom Boxing",now-5*3600000L,"UPCOMING",dateOnly=true)
    @Test fun usesProviderTimesAndShowsAllNineOptionsExcludingIncorrectRegionalGuide(){
        val fight=fight.copy(state="PRELIMS LIVE",verifiedAt=now)
        val cbs=feed(1,"CA: CBS WEST","Local")
        val guide=mapOf(cbs.key to listOf(Show(now-10000,now+60000,fight.title,"Sports")))
        val channels=listOf(cbs)+lineup+lineup.last()+feed(3,"UFC 336 Oliveira v Lopes")
        val rows=EventCoverage.fights(listOf(fight),channels,guide,now,true).getValue(fight.id)
        assertEquals(lineup.map{it.number}.toSet(),rows.map{it.station.number}.toSet())
        assertEquals(9,rows.size)
        assertEquals(setOf("7354","7355"),rows.filter{it.current}.map{it.station.number}.toSet())
        assertEquals("PRELIMS LIVE",EventCoverage.status(fight,rows,now).state)
        assertEquals(3,rows.count{it.availability==AirStatus.UPCOMING})
        assertEquals(2,rows.count{it.availability==AirStatus.PREVIOUS})
        assertEquals(2,rows.count{it.segment==EventCoverage.PRELIM && it.label.contains("4:00 PM")})
        assertEquals(3,rows.count{it.segment==EventCoverage.MAIN && it.label.contains("6:00 PM")})
        assertEquals(setOf("7317","7318"),rows.filter{!it.current && it.selectable}.map{it.station.number}.toSet())
    }
    @Test fun noPrematurePlaybackAndCorrectHandoffs(){
        fun feeds(time:String):List<Broadcast>{
            val at=GameCalendar.instant(time)!!
            assertTrue(FightData.broadcasts(fight,lineup,emptyMap(),at).isEmpty())
            val confirmed=when(time){
                "2026-12-12T22:00Z"->"EARLY PRELIMS LIVE"
                "2026-12-13T00:00Z"->"PRELIMS LIVE"
                "2026-12-13T02:00Z"->"MAIN CARD LIVE"
                else->"UPCOMING"
            }
            return FightData.broadcasts(fight.copy(state=confirmed,verifiedAt=at),lineup,emptyMap(),at)
        }
        assertTrue(feeds("2026-12-12T21:59Z").isEmpty())
        assertEquals(setOf("7352","7353"),feeds("2026-12-12T22:00Z").filter{it.segment==EventCoverage.EARLY}.map{it.station.number}.toSet())
        assertEquals(setOf("7354","7355"),feeds("2026-12-13T00:00Z").filter{it.starts!=null}.map{it.station.number}.toSet())
        assertEquals(setOf("7356","7357","7358"),feeds("2026-12-13T02:00Z").filter{it.starts!=null}.map{it.station.number}.toSet())
    }
    @Test fun timeTbaListsThreeExactBoxingChannelsWithoutGuessingLive(){
        val rows=EventCoverage.fights(listOf(bivol),boxing,emptyMap(),now,true).getValue(bivol.id)
        assertEquals(listOf("7309","7310","7311"),rows.map{it.station.number})
        assertTrue(rows.all{it.availability==AirStatus.CHECK && it.selectable})
        assertEquals("UPCOMING",EventCoverage.status(bivol,rows).state)
        assertTrue(FightData.broadcasts(bivol,boxing,emptyMap(),now).isEmpty())
        assertEquals(3,FightData.broadcasts(bivol.copy(state="LIVE",verifiedAt=now),boxing,emptyMap(),now).size)
    }
    @Test fun genericGuideIsNotAConflictAndRealConflictWins(){
        val guide=mapOf(boxing.first().key to listOf(Show(now-30000,now+30000,"No information available","")),
            boxing[1].key to listOf(Show(now-30000,now+30000,"Lara vs Tszyu","Boxing")),
            boxing[2].key to listOf(Show(now-30000,now+30000,"Bivol vs Smith – Undercard","Boxing")))
        assertTrue(FightData.broadcasts(bivol,boxing,guide,now).isEmpty())
        val rows=EventCoverage.fights(listOf(bivol),boxing,guide,now,true).getValue(bivol.id)
        assertEquals(setOf("7309","7311"),rows.map{it.station.number}.toSet())
        assertEquals("CHECK BROADCASTS",GuardianPro.fightAction(bivol,rows,now))
    }
    @Test fun timezoneDaylightSavingAndWrongDates(){
        assertEquals(GameCalendar.instant("2026-07-12T21:00Z"),FightSlots.time("UFC 500 (07.12 5:00 PM ET)",GameCalendar.instant("2026-07-12T20:00Z")!!))
        assertEquals(GameCalendar.instant("2027-01-01T05:15Z"),FightSlots.time("UFC 501 (01.01 12:15 AM ET)",GameCalendar.instant("2026-12-31T23:00Z")!!))
        assertNull(FightSlots.time("5pm UFC 335",now))
        val stations=listOf(feed(1,"PPV EVENT 1: UFC 335 (11.12 5:00 PM ET)"),feed(2,"UFC 335 REPLAY"),feed(3,"PPV 4"),feed(4,"UFC 335 Standby"))
        assertTrue(EventCoverage.fights(listOf(fight),stations,emptyMap(),now,true).isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class PlaybackMenu338Test {
    private fun View.tree():Sequence<View> = sequence {
        yield(this@tree)
        if(this@tree is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).tree())
    }
    private fun layout(v:View){
        v.measure(View.MeasureSpec.makeMeasureSpec(1536,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(864,View.MeasureSpec.EXACTLY))
        v.layout(0,0,1536,864)
    }
    private fun exercise(sports:Boolean,touch:Boolean){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val account=Source("https://example.invalid/list",limit=2)
        val s=Station("Test channel","Sports","1","https://example.invalid/1")
        val decor=a.window.decorView
        try{
            c.windowFocusChanged(true)
            a.sources=listOf(account);a.lineup=Lineup(listOf(s),"",2)
            a.guide(sports);layout(decor);if(!touch)decor.requestFocusFromTouch()
            a.tune(s);a.expand(true);layout(decor)
            val engine=a.player!!
            fun ok(){
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER))
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER))
            }
            if(touch)a.screen.performClick() else ok()
            layout(decor)
            val controls=decor.tree().filterIsInstance<Button>().filter{it.isShown}.map{it.text.toString()}.toList()
            assertTrue("Channels" in controls)
            assertTrue(controls.none{it=="Floating Window" || it.equals("Restart Show",true)})
            a.onBackPressed()
            if(a.full)a.onBackPressed()
            assertFalse(a.full)
            assertSame(engine,a.player)
            assertEquals(1,Connections.count(account.reservationKey()))
        }finally{c.pause().stop().destroy()}
    }
    @Test fun okLiveControlsBackToPreview()=exercise(false,false)
    @Test fun okSportsControlsBackToPreview()=exercise(true,false)
    @Test fun tapLiveControlsBackToPreview()=exercise(false,true)

    @Test fun selectingUfcTileListsTheNinePpvChannelsAndSelectsPrelims(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val now=System.currentTimeMillis()
        val f=Fight("335","UFC 335: Oliveira vs. Lopes","UFC",now+3600000,"PRELIMS LIVE",verifiedAt=now)
        val format=java.text.SimpleDateFormat("MM.dd h:mm a 'ET'",java.util.Locale.US).apply{
            timeZone=java.util.TimeZone.getTimeZone("America/New_York")
        }
        val feeds=listOf(7317,7318,7352,7353,7354,7355,7356,7357,7358).map{n->
            val offset=when(n){7352,7353->-3;7354,7355->-1;else->1}
            val slot=when(offset){-3->"EARLY PRELIMS UFC 335";-1->"PRELIMS UFC 335";else->"UFC 335 Oliveira vs. Lopes"}
            val name=if(n<7352)"LIVE EVENT $n - UFC 335 Oliveira v Lopes" else
                "PPV EVENT 0"+(n-7351)+": "+slot+" ("+format.format(java.util.Date(now+offset*3600000L))+")"
            Station(name,"PPV Events","$n","https://example.invalid/$n",number=n.toString())
        }
        val wrong=Station("CA: CBS WEST","Local","west","https://example.invalid/west")
        val screen=FightScreen(a){}
        try{
            a.mode="fight";a.lineup=Lineup(listOf(wrong)+feeds,"",1)
            a.shows=mapOf(wrong.key to listOf(Show(now-1000,now+600000,f.title,"Sports")))
            val root=a.findViewById<ViewGroup>(android.R.id.content)
            FightScreen::class.java.getDeclaredMethod("build").apply{isAccessible=true}.invoke(screen)
            FightScreen::class.java.getDeclaredField("feeds").apply{isAccessible=true}.set(screen,listOf(f))
            screen.guideChanged()
            val main=shadowOf(android.os.Looper.getMainLooper())
            val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
            while(root.findViewWithTag<View>("335")==null && System.nanoTime()<end){main.idleFor(10,TimeUnit.MILLISECONDS);Thread.sleep(8)}
            root.findViewWithTag<View>("335").performClick()
            val list=ShadowAlertDialog.getLatestAlertDialog().listView
            assertEquals(9,list.count)
            val items=(0 until list.count).map{list.getItemAtPosition(it).toString()}
            for(s in feeds)assertTrue(s.number,items.any{it.contains("Ch. "+s.number) && it.contains(s.name)})
            assertTrue(items[0].contains("7354"))
            assertTrue(items[1].contains("7355"))
            assertTrue(items.none{it.contains("CBS")})
            list.performItemClick(list.adapter.getView(1,null,list),1,1L)
            assertEquals("7355",EventRequest.latest?.choice?.station?.number)
        }finally{screen.pause();c.pause().stop().destroy()}
    }

    @Test fun boxingTimeTbaHasNeutralCheckBroadcasts(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val now=System.currentTimeMillis()
        val f=Fight("test","Bivol vs Smith","Matchroom Boxing",now,"UPCOMING",dateOnly=true)
        val feeds=(1..3).map{Station("BOXING 0$it | Bivol vs. Smith & Soro vs. Liddard","Boxing","$it","https://example.invalid/$it")}
        val screen=FightScreen(a){}
        try{
            a.mode="fight";a.lineup=Lineup(feeds,"",1)
            val root=a.findViewById<ViewGroup>(android.R.id.content)
            FightScreen::class.java.getDeclaredMethod("build").apply{isAccessible=true}.invoke(screen)
            FightScreen::class.java.getDeclaredField("feeds").apply{isAccessible=true}.set(screen,listOf(f))
            screen.guideChanged()
            val main=shadowOf(android.os.Looper.getMainLooper())
            val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
            fun action()=root.findViewWithTag<TextView>("fight-action")
            while(action()?.text!="CHECK BROADCASTS" && System.nanoTime()<end){main.idleFor(10,TimeUnit.MILLISECONDS);Thread.sleep(8)}
            assertEquals("CHECK BROADCASTS",action().text)
            action().performClick()
            val list=ShadowAlertDialog.getLatestAlertDialog().listView
            assertEquals(3,list.count)
            assertTrue(list.getItemAtPosition(0).toString().contains("unconfirmed"))
            list.performItemClick(list.adapter.getView(1,null,list),1,1L)
            assertEquals(feeds[1],EventRequest.latest?.choice?.station)
            assertFalse(EventRequest.latest!!.live)
        }finally{screen.pause();c.pause().stop().destroy()}
    }
}
