package com.niteowltv.ondemand

/**
 * NEXUS Cinema Pro: never infer a black image from pixel brightness.
 * We only act on lack of rendered video buffers while playback POSITION advances.
 * No sources are selected by this class; the host must authorize/verify them.
 */
internal enum class CinemaVideoDecision { WAIT, HEALTHY, MISSING_VIDEO, FIRST_FRAME_TIMEOUT, FRAME_STALL }

internal data class CinemaVideoSnapshot(
    val foreground:Boolean, val activelyPlaying:Boolean, val buffering:Boolean,
    val expectedVideo:Boolean, val hasVideoTrack:Boolean, val hasAudioTrack:Boolean,
    val positionMs:Long, val nowMs:Long, val loadedAtMs:Long,
    val lastFrameAtMs:Long, val lastProgressAtMs:Long,
    val firstFrameSeen:Boolean, val renderedFrames:Int,
    val seeking:Boolean=false
)

internal object CinemaHealthPolicy {
    const val FIRST_FRAME_GRACE_MS=6_000L
    const val FRAME_STALL_GRACE_MS=8_000L
    const val AUDIO_ONLY_GRACE_MS=6_000L
    const val PROGRESS_FRESH_MS=2_500L
    fun decide(s:CinemaVideoSnapshot):CinemaVideoDecision {
        if (!s.foreground || !s.activelyPlaying || s.buffering || s.seeking || !s.expectedVideo)
            return CinemaVideoDecision.WAIT
        // A stalled PLAYBACK POSITION is not evidence of a black-screen decoder.
        if (s.positionMs < 2_000L || s.lastProgressAtMs<=0L || s.nowMs-s.lastProgressAtMs>PROGRESS_FRESH_MS)
            return CinemaVideoDecision.WAIT
        if (!s.hasVideoTrack) {
            return if(s.hasAudioTrack && s.nowMs-s.loadedAtMs>AUDIO_ONLY_GRACE_MS)
                CinemaVideoDecision.MISSING_VIDEO else CinemaVideoDecision.WAIT
        }
        if (!s.firstFrameSeen && s.renderedFrames<=0) {
            return if(s.nowMs-s.loadedAtMs>FIRST_FRAME_GRACE_MS)
                CinemaVideoDecision.FIRST_FRAME_TIMEOUT else CinemaVideoDecision.WAIT
        }
        if (s.nowMs-s.lastFrameAtMs>FRAME_STALL_GRACE_MS)
            return CinemaVideoDecision.FRAME_STALL
        return CinemaVideoDecision.HEALTHY
    }
}
