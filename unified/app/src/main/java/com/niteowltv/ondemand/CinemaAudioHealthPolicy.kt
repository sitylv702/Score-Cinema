package com.niteowltv.ondemand

internal enum class CinemaAudioDecision {
    WAIT, HEALTHY, MISSING_AUDIO, SECONDARY_AUDIO, FOREIGN_AUDIO, AUDIO_OUTPUT_STALL;
    val failure:Boolean get()=this!=WAIT && this!=HEALTHY
}

/** Measures advancing renderer output counters, not loudness. Encoded silence is valid audio.
 * No microphone, audio capture, transcription, network call, or provider probing is involved.
 * The host resets this on source/track changes, seeks, pause and buffering.
 */
internal class CinemaAudioHealthMonitor {
    companion object {
        const val GRACE_MS=6_000L
        const val OUTPUT_FRESH_MS=2_500L
        const val VERIFY_MS=1_200L
        const val MIN_OUTPUT_BUFFERS=3L
    }
    private var activeSince=-1L
    private var previous=-1
    private var firstOutputAt=-1L
    private var lastOutputAt=-1L
    private var outputBuffers=0L
    private var advancingSamples=0
    var decision=CinemaAudioDecision.WAIT
        private set

    fun reset(){
        activeSince=-1L;previous=-1;firstOutputAt=-1L;lastOutputAt=-1L;outputBuffers=0L;advancingSamples=0
        decision=CinemaAudioDecision.WAIT
    }

    private fun result(value:CinemaAudioDecision):CinemaAudioDecision {decision=value;return value}

    fun sample(now:Long,active:Boolean,progressFresh:Boolean,kind:CinemaAudioKind?,rendered:Int,manual:Boolean):CinemaAudioDecision {
        if(!active){reset();return decision}
        if(activeSince<0){activeSince=now;previous=rendered}
        if(rendered>=0 && previous>=0 && rendered>previous){
            if(firstOutputAt<0)firstOutputAt=now
            lastOutputAt=now;advancingSamples++;outputBuffers+=(rendered.toLong()-previous.toLong())
        }else if(rendered>=0 && previous>=0 && rendered<previous){
            // Counter reset is not evidence of either good output or failure.
            activeSince=now;firstOutputAt=-1L;lastOutputAt=-1L;outputBuffers=0L;advancingSamples=0
        }
        previous=rendered
        if(!progressFresh)return result(CinemaAudioDecision.WAIT)
        val graceExpired=now-activeSince>=GRACE_MS
        if(kind==null)return result(if(graceExpired)CinemaAudioDecision.MISSING_AUDIO else CinemaAudioDecision.WAIT)
        if(!manual && !kind.automatic)return result(if(!graceExpired)CinemaAudioDecision.WAIT else if(kind==CinemaAudioKind.SECONDARY)CinemaAudioDecision.SECONDARY_AUDIO else CinemaAudioDecision.FOREIGN_AUDIO)
        val stalled=if(lastOutputAt<0)graceExpired else now-lastOutputAt>=GRACE_MS
        if(stalled)return result(CinemaAudioDecision.AUDIO_OUTPUT_STALL)
        val healthy=rendered>=0 && firstOutputAt>=0 && now-firstOutputAt>=VERIFY_MS && outputBuffers>=MIN_OUTPUT_BUFFERS && advancingSamples>=2 && now-lastOutputAt<=OUTPUT_FRESH_MS
        return result(if(healthy)CinemaAudioDecision.HEALTHY else CinemaAudioDecision.WAIT)
    }

    fun isFreshlyHealthy(now:Long)=decision==CinemaAudioDecision.HEALTHY && lastOutputAt>=0 && now-lastOutputAt<=OUTPUT_FRESH_MS
}
