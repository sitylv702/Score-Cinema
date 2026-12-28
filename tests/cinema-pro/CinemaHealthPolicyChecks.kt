package com.niteowltv.ondemand

fun main() {
    val base=CinemaVideoSnapshot(true,true,false,true,true,true,100_000L,30_000L,0L,29_000L,29_900L,true,200)
    fun checkCase(name:String, s:CinemaVideoSnapshot, want:CinemaVideoDecision) {
        val actual=CinemaHealthPolicy.decide(s)
        check(actual==want) { "$name: expected $want, got $actual" }
        println("PASS: $name")
    }
    checkCase("healthy movie",base,CinemaVideoDecision.HEALTHY)
    checkCase("video dark scene still renders",base.copy(renderedFrames=300),CinemaVideoDecision.HEALTHY)
    checkCase("background",base.copy(foreground=false),CinemaVideoDecision.WAIT)
    checkCase("paused",base.copy(activelyPlaying=false),CinemaVideoDecision.WAIT)
    checkCase("buffering",base.copy(buffering=true),CinemaVideoDecision.WAIT)
    checkCase("seeking",base.copy(seeking=true),CinemaVideoDecision.WAIT)
    checkCase("audio-only podcast",base.copy(expectedVideo=false,hasVideoTrack=false),CinemaVideoDecision.WAIT)
    checkCase("audio-only video source",base.copy(hasVideoTrack=false),CinemaVideoDecision.MISSING_VIDEO)
    checkCase("video track delay",base.copy(hasVideoTrack=false,nowMs=10_000L),CinemaVideoDecision.WAIT)
    checkCase("initial video frame absent",base.copy(firstFrameSeen=false,renderedFrames=0,nowMs=25_000L),CinemaVideoDecision.FIRST_FRAME_TIMEOUT)
    checkCase("startup frame grace",base.copy(firstFrameSeen=false,renderedFrames=0,nowMs=12_000L),CinemaVideoDecision.WAIT)
    checkCase("video frames frozen with audio advancing",base.copy(lastFrameAtMs=3_000L),CinemaVideoDecision.FRAME_STALL)
    checkCase("playback position itself stuck",base.copy(lastFrameAtMs=3_000L,lastProgressAtMs=15_000L),CinemaVideoDecision.WAIT)
    checkCase("not past source preroll",base.copy(positionMs=1_000L,lastFrameAtMs=3_000L),CinemaVideoDecision.WAIT)
    checkCase("recovery first frame returned",base.copy(firstFrameSeen=true,renderedFrames=1,lastFrameAtMs=29_990L),CinemaVideoDecision.HEALTHY)
    checkCase("video missing and no active audio",base.copy(hasVideoTrack=false,hasAudioTrack=false),CinemaVideoDecision.WAIT)
    println("PASS: 16 Cinema Pro video-health decisions")
}
