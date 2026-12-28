package com.niteowltv.ondemand

import org.junit.Assert.*
import org.junit.Test

class CinemaAudioHealthPolicyTest {
    private val m=CinemaAudioHealthMonitor()
    private fun step(now:Long,rendered:Int=0,kind:CinemaAudioKind?=CinemaAudioKind.ENGLISH,active:Boolean=true,progress:Boolean=true,manual:Boolean=false)=m.sample(now,active,progress,kind,rendered,manual)
    @Test fun missingAudioNeverVerifies(){assertEquals(CinemaAudioDecision.WAIT,step(0,-1,null));assertEquals(CinemaAudioDecision.WAIT,step(5999,-1,null));assertEquals(CinemaAudioDecision.MISSING_AUDIO,step(6000,-1,null));assertFalse(m.isFreshlyHealthy(6000))}
    @Test fun trackExistsButNoOutput(){assertEquals(CinemaAudioDecision.WAIT,step(0));assertEquals(CinemaAudioDecision.AUDIO_OUTPUT_STALL,step(6000));assertFalse(m.isFreshlyHealthy(6000))}
    @Test fun decoderCountersUnavailable(){step(0,-1);assertEquals(CinemaAudioDecision.AUDIO_OUTPUT_STALL,step(6000,-1))}
    @Test fun oneOutputIsNotProof(){step(0,50);assertEquals(CinemaAudioDecision.WAIT,step(600,51));assertEquals(CinemaAudioDecision.WAIT,step(2000,51))}
    @Test fun oneBurstOfOutputIsNotEnough(){step(0,0);step(600,50);assertEquals(CinemaAudioDecision.WAIT,step(1800,50))}
    @Test fun realOutputProgressVerifies(){step(0,50);assertEquals(CinemaAudioDecision.WAIT,step(550,56));assertEquals(CinemaAudioDecision.HEALTHY,step(1800,75));assertTrue(m.isFreshlyHealthy(1800))}
    @Test fun laterStallInvalidatesHealth(){step(0,0);step(600,8);step(1800,24);assertEquals(CinemaAudioDecision.WAIT,step(4400,24));assertFalse(m.isFreshlyHealthy(4400));assertEquals(CinemaAudioDecision.AUDIO_OUTPUT_STALL,step(7800,24))}
    @Test fun quietSceneWithBuffersIsHealthy(){step(0);step(600,20);assertEquals(CinemaAudioDecision.HEALTHY,step(1800,55))}
    @Test fun commentaryWithOutputIsNotVerified(){step(0,0,CinemaAudioKind.SECONDARY);step(600,10,CinemaAudioKind.SECONDARY);assertEquals(CinemaAudioDecision.WAIT,step(1800,40,CinemaAudioKind.SECONDARY));assertEquals(CinemaAudioDecision.SECONDARY_AUDIO,step(6000,150,CinemaAudioKind.SECONDARY))}
    @Test fun foreignLanguageFailsAutomaticButNotManual(){step(0,0,CinemaAudioKind.FOREIGN);step(600,10,CinemaAudioKind.FOREIGN);assertEquals(CinemaAudioDecision.FOREIGN_AUDIO,step(6000,150,CinemaAudioKind.FOREIGN));m.reset();step(0,0,CinemaAudioKind.FOREIGN,manual=true);step(600,10,CinemaAudioKind.FOREIGN,manual=true);assertEquals(CinemaAudioDecision.HEALTHY,step(1800,40,CinemaAudioKind.FOREIGN,manual=true))}
    @Test fun manualNarratorAllowedButStillRequiresOutput(){step(0,0,CinemaAudioKind.SECONDARY,manual=true);assertEquals(CinemaAudioDecision.AUDIO_OUTPUT_STALL,step(6000,0,CinemaAudioKind.SECONDARY,manual=true))}
    @Test fun unlabelledNormalAudioCanPlay(){step(0,0,CinemaAudioKind.UNKNOWN);step(600,10,CinemaAudioKind.UNKNOWN);assertEquals(CinemaAudioDecision.HEALTHY,step(1800,40,CinemaAudioKind.UNKNOWN))}
    @Test fun pausedBufferingOrMenuResetsGrace(){step(0);assertEquals(CinemaAudioDecision.WAIT,step(10000,active=false));assertEquals(CinemaAudioDecision.WAIT,step(11000));assertEquals(CinemaAudioDecision.WAIT,step(16000));assertEquals(CinemaAudioDecision.AUDIO_OUTPUT_STALL,step(17000))}
    @Test fun seekOrSourceResetDiscardsPreviousEvidence(){step(0);step(600,10);step(1800,40);m.reset();assertFalse(m.isFreshlyHealthy(2000));assertEquals(CinemaAudioDecision.WAIT,step(2000,400));assertEquals(CinemaAudioDecision.WAIT,step(2500,400))}
    @Test fun noPlaybackProgressIsNotAnAudioFailure(){step(0);assertEquals(CinemaAudioDecision.WAIT,step(10000,progress=false))}
    @Test fun rendererResetCannotReuseOldOutput(){step(0,0);step(600,10);assertEquals(CinemaAudioDecision.HEALTHY,step(1800,40));assertEquals(CinemaAudioDecision.WAIT,step(2000,0));assertFalse(m.isFreshlyHealthy(2000));assertEquals(CinemaAudioDecision.WAIT,step(2500,8))}
    @Test fun missingCounterCannotVerifyEvenWithPreviousOutput(){step(0,0);step(600,10);step(1800,40);assertEquals(CinemaAudioDecision.WAIT,step(2000,-1));assertFalse(m.isFreshlyHealthy(2000))}
    @Test fun freshEvidenceExpiresWithoutPolling(){step(0);step(600,10);step(1800,40);assertTrue(m.isFreshlyHealthy(2000));assertFalse(m.isFreshlyHealthy(4400))}
}
