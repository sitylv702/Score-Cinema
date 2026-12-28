package com.niteowltv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScheduleRefinementTest {
    private val context:Context=RuntimeEnvironment.getApplication()
    private fun ts(s:String)=GameCalendar.instant(s)!!
    private fun event(id:String,start:Long,state:String="pre")=Match(id,"NFL",start,
        Side("Away","A","away",if(state=="pre")"" else "17"),Side("Home","H","home",if(state=="pre")"" else "14"),
        state,if(state=="post")"Final" else "",emptyList())
    @Test fun pacificDateSurvivesDstAndIncludesFinalsAndMultidayCompetitions(){
        val day=ts("2026-11-01T20:00:00Z")
        assertEquals("20261102",ScheduleDates.key(ScheduleDates.dayAt(day,1)))
        assertEquals("20260309",ScheduleDates.key(ScheduleDates.dayAt(ts("2026-03-08T19:00:00Z"),1)))
        val first=event("early",ts("2026-11-01T06:50:00Z"))
        val final=event("final",ts("2026-11-02T07:50:00Z"),"post")
        val later=event("next",ts("2026-11-02T08:05:00Z"))
        val tournament=first.copy(id="tour",dateOnly=true,end=later.start,eventTitle="Championship")
        val rows=HomeEvents(context).games(Slate(listOf(first,final,tournament,later),0,false),day)
        assertEquals(listOf("final","tour"),rows.map{it.id})
        assertEquals("Final · 17 – 14",rows.first().status)
    }
    @Test fun staleLiveScoreDoesNotBecomeCurrentLiveStatusAndDoubleheadersKeepTheirIdentities(){
        val day=System.currentTimeMillis()
        val second=if(ScheduleDates.key(day+3600000)==ScheduleDates.key(day))day+3600000 else day-3600000
        val games=listOf(event("a",day,"in"),event("b",second,"in"))
        val store=HomeEvents(context)
        // Freshness is per event. An aggregate slate may have other unavailable leagues.
        assertTrue(store.games(Slate(games,0,false),day).none{it.live})
        val confirmed=games.map{it.copy(verifiedAt=day)}
        val fresh=store.games(Slate(confirmed,0,false),day)
        assertEquals(listOf("a","b"),fresh.map{it.id})
        assertTrue(fresh.all{it.live && it.status.contains("17 – 14")})
        val expired=games.map{it.copy(verifiedAt=day-GuardianPro.FRESH_MS-1000)}
        val stale=store.games(Slate(expired,1,true),day)
        assertEquals(listOf("a","b"),stale.map{it.id})
        assertTrue(stale.all{!it.live && it.status.startsWith("Last update")})
        val mixed=store.games(Slate(listOf(confirmed.first(),expired.last()),1,true),day)
        assertEquals(listOf(true,false),mixed.map{it.live})
    }
    @Test fun datedFightResultsDoNotAddPastReplaysToNormalFightNight(){
        val now=ScheduleDates.today()
        val yesterday=ScheduleDates.dayAt(now,-1)
        val final=Fight("boxing/1","A vs B","Boxing",yesterday,"FINAL")
        val next=Fight("boxing/2","C vs D","Boxing",ScheduleDates.dayAt(now,1),"UPCOMING")
        assertEquals(listOf(final),FightData.onSchedule(listOf(final,next),now,yesterday))
        assertEquals(listOf(next),FightData.visible(listOf(final,next),now))
    }
    @Test fun providerOnlySportsUseTheExistingGameDayEventID(){
        val start=ScheduleDates.today()
        val station=Station("Sports Network","Sports","qa","https://example.invalid/feed")
        val programs=mapOf(station.key to listOf(Show(start,start+7200000,"Swimming: World Championships","Swimming")))
        val game=GameBroadcasts.guideEvents(GameBroadcasts.candidates(listOf(station),programs,start),start).single()
        val result=HomeEvents(context).games(Slate(listOf(game),0,false),start).single()
        assertEquals(game.id,result.id);assertEquals("Swimming: World Championships",result.title)
        assertTrue(result.status.contains("Guide"))
    }
    @Test fun headerControlsOnlyBrightenUnderActiveWindowFocusAndPreserveTransparentInteriors(){
        val button=SkylineButton("Search")
        fun draw(vararg state:Int):Bitmap {
            button.state=state
            return Bitmap.createBitmap(180,54,Bitmap.Config.ARGB_8888).also {button.setBounds(0,0,180,54);button.draw(Canvas(it))}
        }
        val normal=draw()
        val selected=draw(android.R.attr.state_selected)
        val defocused=draw(android.R.attr.state_focused)
        val focus=draw(android.R.attr.state_focused,android.R.attr.state_window_focused)
        assertTrue(normal.sameAs(selected));assertTrue(normal.sameAs(defocused));assertFalse(normal.sameAs(focus))
        assertEquals(Color.TRANSPARENT,normal.getPixel(20,12));assertEquals(Color.TRANSPARENT,focus.getPixel(20,12))
    }
}
