package com.niteowltv.ondemand

import org.junit.Assert.assertEquals
import org.junit.Test

class CinemaHealthPolicyTest {
    private val base=CinemaVideoSnapshot(true,true,false,true,true,true,82_000L,30_000L,0L,29_800L,29_900L,true,400)
    @Test fun goodPlaybackIsNotInterrupted() = assertEquals(CinemaVideoDecision.HEALTHY,CinemaHealthPolicy.decide(base))
    @Test fun audioOnlyPlaybackGetsDiagnostic() = assertEquals(CinemaVideoDecision.MISSING_VIDEO,CinemaHealthPolicy.decide(base.copy(hasVideoTrack=false)))
    @Test fun audioOnlyActualMediaIsIgnored() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(expectedVideo=false,hasVideoTrack=false)))
    @Test fun firstFrameTimeout() = assertEquals(CinemaVideoDecision.FIRST_FRAME_TIMEOUT,CinemaHealthPolicy.decide(base.copy(firstFrameSeen=false,renderedFrames=0)))
    @Test fun playbackFreeze() = assertEquals(CinemaVideoDecision.FRAME_STALL,CinemaHealthPolicy.decide(base.copy(lastFrameAtMs=10_000L)))
    @Test fun darkSceneIsNotFailure() = assertEquals(CinemaVideoDecision.HEALTHY,CinemaHealthPolicy.decide(base.copy(renderedFrames=500)))
    @Test fun bufferingIsNotFrameFailure() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(buffering=true,lastFrameAtMs=10_000L)))
    @Test fun seekingIsNotFrameFailure() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(seeking=true,lastFrameAtMs=10_000L)))
    @Test fun stoppedPlaybackIsNotFrameFailure() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(activelyPlaying=false,lastFrameAtMs=10_000L)))
    @Test fun staleProgressIsNotBlackScreen() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(lastProgressAtMs=11_000L,lastFrameAtMs=10_000L)))
    @Test fun fasterFirstFrameGraceStillWaitsAtBoundary() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(loadedAtMs=24_000L,firstFrameSeen=false,renderedFrames=0)))
    @Test fun fasterFirstFrameRecovery() = assertEquals(CinemaVideoDecision.FIRST_FRAME_TIMEOUT,CinemaHealthPolicy.decide(base.copy(loadedAtMs=23_999L,firstFrameSeen=false,renderedFrames=0)))
    @Test fun fasterAudioOnlyRecovery() = assertEquals(CinemaVideoDecision.MISSING_VIDEO,CinemaHealthPolicy.decide(base.copy(loadedAtMs=23_999L,hasVideoTrack=false)))
    @Test fun fasterFrameStallGraceStillWaitsAtBoundary() = assertEquals(CinemaVideoDecision.HEALTHY,CinemaHealthPolicy.decide(base.copy(lastFrameAtMs=22_000L)))
    @Test fun fasterFrameStallRecovery() = assertEquals(CinemaVideoDecision.FRAME_STALL,CinemaHealthPolicy.decide(base.copy(lastFrameAtMs=21_999L)))
    @Test fun nonzeroResumeRequiresActualProgress() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(lastProgressAtMs=0L,lastFrameAtMs=0L)))
    @Test fun noRecoveryInBackground() = assertEquals(CinemaVideoDecision.WAIT,CinemaHealthPolicy.decide(base.copy(foreground=false,lastFrameAtMs=0L)))
}
