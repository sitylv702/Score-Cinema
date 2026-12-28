package com.niteowltv.ondemand

/** NEXUS has no right to activate outside an actively opened On Demand screen. */
object NexusMasterPolicy {
    fun mayOperate(masterEnabled:Boolean, onDemandVisible:Boolean, liveActive:Boolean):Boolean =
        masterEnabled && onDemandVisible && !liveActive

    fun mayRun(masterEnabled:Boolean,onDemandVisible:Boolean,liveActive:Boolean,playbackActive:Boolean):Boolean =
        mayOperate(masterEnabled,onDemandVisible,liveActive) && !playbackActive
}
