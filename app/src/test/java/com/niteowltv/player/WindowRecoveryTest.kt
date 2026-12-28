package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class WindowRecoveryTest {
    @Test fun bufferingTimeoutIgnoresPositionDrift(){
        val watch=WindowRecovery()
        assertNull(watch.sample(0,true,null,50))
        assertNull(watch.sample(14999,true,null,100))
        assertEquals("buffering timeout",watch.sample(15000,true,null,200))
    }
    @Test fun frozenRendererWithAdvancingAudioIsDetectedIndependently(){
        val stalled=WindowRecovery();val healthy=WindowRecovery()
        for(i in 0..8){
            val t=i*2000L
            val fault=stalled.sample(t,false,1,t)
            if(i==8)assertEquals("video output stalled",fault) else assertNull(fault)
            assertNull(healthy.sample(t,false,i,t))
        }
        assertEquals(1000L,stalled.nextDelay());assertEquals(0,healthy.attempts)
    }
    @Test fun budgetSurvivesShortRecoveryButResetsAfterSustainedProgress(){
        val watch=WindowRecovery()
        assertEquals(1000L,watch.nextDelay())
        watch.sample(0,false,1,200);watch.sample(100,false,2,300)
        assertEquals(2000L,watch.nextDelay());assertEquals(4000L,watch.nextDelay());assertNull(watch.nextDelay())
        for(i in 0..16)watch.sample(1000+i*2000L,false,i,i*2000L)
        assertEquals(1000L,watch.nextDelay())
    }
    @Test fun thermalPauseClearsTimerWithoutResettingBudget(){
        val watch=WindowRecovery();watch.nextDelay();watch.sample(0,true,null,0);watch.resetSample()
        assertNull(watch.sample(90000,true,null,0));assertEquals(1,watch.attempts)
    }
}
