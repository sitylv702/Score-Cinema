package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class Rapid344Test {
    private fun WindowRecovery.tick(t:Long,buffering:Boolean=false,frame:Int=(t/30).toInt(),position:Long=t)=
        sample(t,buffering,frame,position,GuardianPro.STALL_MS)

    @Test fun healthyAndBriefInterruptionsNeverForceASwitch(){
        val watch=WindowRecovery()
        for(i in 0 until 28800){
            val time=i*GuardianPro.SAMPLE_MS
            assertNull(watch.tick(time,i%80==10))
            assertFalse(watch.suspect)
        }
        assertEquals(0,watch.attempts)
    }
    @Test fun persistentBufferingWarnsThenEscalatesIndependently(){
        val panes=List(12){WindowRecovery()}
        for(i in 0..6){
            for((slot,watch) in panes.withIndex()){
                val affected=slot==7 && i>2
                val failure=watch.tick(i*750L,affected)
                if(i==6 && affected)assertEquals("buffering timeout",failure) else assertNull(failure)
                assertEquals(affected && i>=4,watch.suspect)
            }
        }
        val budget=MultiRouteRecovery()
        assertEquals(200L,budget.delayMs(false,0,true))
        assertEquals(2000L,budget.delayMs(false,0,true))
        assertEquals(30000L,MultiRouteRecovery().delayMs(false,30000,true))
        assertFalse(GuardianPro.shouldTry("Network or input failure (2001)",429))
        assertTrue(GuardianPro.shouldTry("Network or input failure (2001)",null))
        assertTrue(GuardianPro.shouldTry("Decoder failure (4001)",null))
    }
    @Test fun progressingClockNeedsLongerFreezeEvidence(){
        val w=WindowRecovery()
        w.tick(0);w.tick(750)
        for(i in 2..6)assertNull(w.tick(i*750L,frame=25))
        assertEquals("video output stalled",w.tick(5250,frame=25))
        w.resetSample()
        assertFalse(w.suspect)
        assertNull(w.tick(60000,true))
    }
    @Test fun gapsSeeksAndRecoveryClearSuspicion(){
        val w=WindowRecovery()
        w.tick(0);w.tick(750);w.tick(1500,true);w.tick(2250,true)
        assertTrue(w.suspect)
        assertNull(w.tick(3000))
        assertFalse(w.suspect)
        assertNull(w.tick(10000,true))
        assertFalse(w.suspect)
        w.resetSample()
        assertNull(w.tick(40000,true))
    }
    @Test fun refuseReplayWrongRegionAndRecycledIdentity(){
        val s=Station("Channel HD","Local","LV","a",streamId="1")
        val hd=s.copy(name="Channel FHD",url="b")
        val other=s.copy(name="Different",url="c")
        val channels=listOf(s,other,hd,s.copy(name="Channel Replay",url="d"),s.copy(id="LA",url="e"))
        assertEquals(listOf(hd),GuardianPro.routes(s,s.url,channels,emptyMap(),1000L).map{it.station})
        assertNull(MultiRouteRecovery.equivalent(s,listOf(other)))
        val shows=mapOf(s.key to listOf(Show(1,5000,"News","Local")),hd.key to listOf(Show(1,5000,"Film","Movie")))
        assertTrue(GuardianPro.routes(s,s.url,channels,shows,1000L).isEmpty())
    }
    @Test fun falseFightLiveNeverEligibleForAutomaticRecovery(){
        val now=1765641600000L
        val s=Station("BOXING 01 | Bivol vs Smith","PPV","1","a")
        val b=s.copy(name="BOXING 02 | Bivol vs Smith",url="b")
        val f=Fight("fight-1","Bivol vs Smith","Boxing",now-1000,"LIVE",verifiedAt=now-46000)
        assertTrue(MultiBroadcasts.find(s,listOf(s,b),emptyMap(),emptyList(),listOf(f),now).isEmpty())
    }
    @Test fun rateProtectionRespectsAvailableBandwidthAndShortBuffers(){
        val rates=listOf(3000000,1000000,2000000)
        assertEquals(1000000,protectiveBitrate(rates,500000))
        assertEquals(2000000,protectiveBitrate(rates,2500000))
        assertEquals(3000000,protectiveBitrate(rates,0))
        assertNull(protectiveBitrate(emptyList(),500000))
        val trend=BufferTrend()
        assertEquals(-1,trend.protect())
        repeat(7){assertEquals(0,trend.sample(3500L,3200L))}
        assertEquals(1,trend.sample(3500L,3200L))
    }
    @Test fun catalogOrderKeepsStableTiesAndGuideBoundaries(){
        val rows=listOf("20","2","2","unknown").mapIndexed{i,n->Station("Item "+i,"Group","k"+i,"fixture"+i,number=n)}
        val sorted=CatalogIndexes.get(Lineup(rows,"",0),order=2).first.channels
        assertEquals(listOf(rows[1],rows[2],rows[0],rows[3]),sorted)
        val shows=listOf(Show(3,6,"A",""),Show(8,12,"B",""))
        assertNull(GuideWindow.program(shows,2))
        assertEquals("A",GuideWindow.program(shows,3)?.title)
        assertNull(GuideWindow.program(shows,6))
        assertEquals("B",GuideWindow.program(shows,8)?.title)
        assertNull(GuideWindow.program(shows,12))
    }
    @Test fun startupGapIsNotContinuousDecoderEvidence(){
        val watch=WindowRecovery()
        assertNull(watch.tick(0,true))
        assertNull(watch.tick(15000,true))
        assertFalse(watch.suspect)
        assertNull(watch.tick(15750,false))
        assertNull(watch.tick(16500,false))
        watch.resetSample()
        assertNull(watch.tick(17250,true))
        assertNull(watch.tick(18000,true))
        assertFalse(watch.suspect)
    }
    @Test fun reportedRecoveryTimesAndRebuffersClearWithHistory(){
        GuardianActivity.clear()
        GuardianActivity.recovered(1000);GuardianActivity.recovered(2000)
        GuardianActivity.rebuffer(320);GuardianActivity.rebuffer(2010)
        assertTrue("1500 ms" in GuardianActivity.describe())
        assertTrue("2330 ms" in GuardianActivity.describe())
        GuardianActivity.clear()
        assertFalse("1500 ms" in GuardianActivity.describe())
    }
}
