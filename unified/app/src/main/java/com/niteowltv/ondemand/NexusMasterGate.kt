package com.niteowltv.ondemand

import android.content.Context
import androidx.work.WorkManager
import com.niteowltv.player.LiveVisibility
import java.util.Collections
import java.util.IdentityHashMap

/**
 * The user must open On Demand before NEXUS is allowed to run.
 * This process-local foreground ownership is intentionally NOT persisted: a reboot,
 * process restart, or WorkManager startup cannot silently activate NEXUS.
 * CinemaPlayer is also an On Demand screen, so automatic recovery stays available
 * during On Demand playback, while its monitoring workers stay paused.
 */
object NexusMasterGate {
    const val WORK_NAME = "niteowl-nexus-watch-v1"
    private const val PREF = "niteowl_nexus_master_v1"
    private const val KEY = "enabled"
    private val owners = Collections.newSetFromMap(IdentityHashMap<Any,Boolean>())

    /** User can manually disable; otherwise NEXUS activates automatically inside On Demand. */
    fun isEnabled(ctx:Context):Boolean =
        ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE).getBoolean(KEY,true)

    private val suspended=java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var onExit:(()->Unit)?=null
    fun onDemandOpened(owner:Any) {
        synchronized(owners) { owners.add(owner);suspended.set(false) }
    }

    fun onDemandClosed(ctx:Context,owner:Any) {
        val empty = synchronized(owners) { owners.remove(owner) && owners.isEmpty() }
        if(empty)pauseBackgroundWork(ctx)
    }

    fun isOnDemandVisible():Boolean = synchronized(owners) { owners.isNotEmpty() }

    /** Explicit user override; does not change any other NITEOWL settings. */
    fun setEnabled(ctx:Context, enabled:Boolean):Boolean {
        check(ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit()
            .putBoolean(KEY,enabled).commit()) { "Unable to save NEXUS master preference" }
        if(!enabled) pauseBackgroundWork(ctx) else suspended.set(false)
        return enabled
    }

    fun isOperational(ctx:Context):Boolean =
        NexusMasterPolicy.mayOperate(isEnabled(ctx),isOnDemandVisible(),LiveVisibility.active)

    /** Background monitoring must yield during On Demand video playback as well. */
    fun mayRun(ctx:Context,playbackActive:Boolean):Boolean =
        NexusMasterPolicy.mayRun(isEnabled(ctx),isOnDemandVisible(),LiveVisibility.active,playbackActive)

    fun pauseBackgroundWork(ctx:Context) {
        // onPause, onStop and subsequent Live screens share a single shutdown.
        if(!suspended.compareAndSet(false,true))return
        onExit?.invoke()
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK_NAME)
    }
}
