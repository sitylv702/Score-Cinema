package com.niteowltv.player

import android.graphics.BitmapFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class HomePremium226Test {
    private fun row(league:String,phase:Int,time:Long=0L)=HomeEvent("$league/$phase/$time","Game",time,"",phase==0,false,emptyList(),league=league,phase=phase)
    @Test fun allSportsPrioritizesLiveThenLeagueAndKeepsEveryRow(){
        val leagues=listOf("NFL","NBA","NHL","MLB","NCAA Football","NCAA Men","WNBA","PFL","Matchroom Boxing","MLS","ATP")
        val rows=leagues.reversed().flatMap{listOf(row(it,2,1),row(it,1,3),row(it,0,4),row(it,1,2))}
        val sorted=rows.sortedWith(HomeEvents.order)
        assertEquals(leagues,sorted.map{it.league}.distinct())
        assertEquals(rows.size,sorted.size)
        assertEquals(leagues,sorted.take(leagues.size).map{it.league})
        assertTrue(sorted.take(leagues.size).all{it.live})
        assertEquals(leagues.flatMap{l->listOf(row(l,1,2),row(l,1,3),row(l,2,1))},sorted.drop(leagues.size))
        sorted.groupBy{it.league}.values.forEach{assertEquals(listOf(4L,2L,3L,1L),it.map{e->e.start})}
    }
    @Test fun pickerIncludesFamiliesAndEveryAvailableLeague(){
        val options=ScheduleSports.choices(listOf(row("Regional Boxing",1)))
        assertEquals("All Sports",options.first())
        assertEquals(options.distinct(),options)
        assertTrue(options.containsAll(Scoreboards.feeds.keys))
        for((family,league) in listOf("Soccer" to "Liga MX","Boxing" to "Regional Boxing","UFC / MMA" to "PFL","NCAA" to "NCAA Women","Motorsports" to "F1","Tennis" to "WTA","Golf" to "LPGA"))
            assertTrue(league,ScheduleSports.includes(family,league))
        assertFalse(ScheduleSports.includes("NBA","WNBA"))
        assertFalse(ScheduleSports.includes("NCAA Basketball","NCAA Football"))
    }
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test fun skylineOutputAndBitmapTiersAreNative(){
        val res=RuntimeEnvironment.getApplication().resources
        val actual=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeResource(res,R.drawable.vegas_panorama_master,actual)
        assertEquals(4096,actual.outWidth);assertEquals(698,actual.outHeight)
        assertEquals(R.drawable.vegas_panorama_hd,DashboardImage.SKY.resource(1920))
        assertEquals(R.drawable.vegas_panorama_master,DashboardImage.SKY.resource(3840))
        assertEquals(R.drawable.collage_small,DashboardImage.MULTI.resource(476))
    }
}
