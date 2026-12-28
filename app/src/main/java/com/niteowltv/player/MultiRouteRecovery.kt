package com.niteowltv.player

import android.os.SystemClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Recovery decisions use the affected window's own history and monotonic time. */
internal class MultiRouteRecovery {
    private data class Unavailable(val status:Int, val at:Long)
    private val unavailable = linkedMapOf<String, Unavailable>()
    private var attempts = 0
    var lastSegment: String? = null
        private set

    fun reject(url:String, status:Int, now:Long) {
        if (url !in unavailable && unavailable.size >= 32) unavailable.remove(unavailable.keys.first())
        unavailable[url] = Unavailable(status, now)
    }

    fun eligible(url:String, now:Long):Boolean {
        val failure = unavailable[url] ?: return true
        return failure.status != 410 && now - failure.at >= 15 * 60_000L
    }

    /** A live HLS segment can roll out of the advertised window. Reload the manifest once. */
    fun retryLiveEdge(segment:String):Boolean {
        if (lastSegment != null) return false
        lastSegment = segment
        return true
    }

    fun exhausted()=attempts>=6
    fun delayMs(metadata:Boolean, retryAfter:Long = 0L, rapid:Boolean=false):Long {
        val schedule = if (metadata) metadataDelays else transportDelays
        val wait = if(rapid && !metadata && attempts==0)200L else schedule[attempts.coerceAtMost(schedule.lastIndex)]
        if (attempts < 100) attempts++
        return maxOf(wait, retryAfter)
    }

    fun stable() {
        attempts = 0
        unavailable.clear()
        lastSegment = null
    }

    companion object {
        private val transportDelays = longArrayOf(1000, 2000, 4000, 30_000, 120_000, 300_000)
        private val metadataDelays = longArrayOf(1000, 60_000, 300_000, 900_000)

        fun equivalent(original:Station, channels:List<Station>):Station? {
            if (original.streamId.isNotBlank())
                channels.singleOrNull { it.streamId == original.streamId && it.name.equals(original.name,true) &&
                    (it.id.isBlank() || original.id.isBlank() || it.id.equals(original.id,true)) }?.let { return it }
            fun sameName(s:Station) = original.name.equals(s.name,true) && original.group.equals(s.group,true)
            if (original.id.isNotBlank()) {
                val matches = channels.filter { it.id.equals(original.id,true) }
                matches.singleOrNull { sameName(it) }?.let { return it }
                // XMLTV IDs often identify a network shared by multiple regional feeds.
                matches.singleOrNull { it.name.equals(original.name,true) }?.let { return it }
            }
            return channels.singleOrNull { sameName(it) }
        }
    }
}

/** Merge concurrent playlist refreshes and throttle unsuccessful or unchanged responses too. */
internal class MultiRouteCatalog {
    private val lock = Mutex()
    private var owner:Source? = null
    private var lastAttempt = -1L
    private var listing:Lineup? = null
    suspend fun read(source:Source, load:()->Lineup):Lineup? = lock.withLock {
        val now=SystemClock.elapsedRealtime()
        if (owner!=source || lastAttempt<0 || now-lastAttempt>=60_000) {
            owner=source
            listing=try { load() } catch (e:kotlinx.coroutines.CancellationException) { throw e }
                catch (_:Exception) { null }
            lastAttempt=SystemClock.elapsedRealtime()
        }
        listing
    }
}
