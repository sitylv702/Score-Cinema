package com.niteowltv.nexus

import java.util.ArrayDeque
import java.util.LinkedHashMap

/** Local-only execution policy. Host app owns Media3, networking, persistence, and permissions. */
enum class NexusMode { MANUAL, ASSISTED, AUTO_VERIFIED }
enum class SessionState { IDLE, OFFERED, STARTING, PLAYING, RECOVERING, STOPPED }
enum class PlaybackInstruction { NONE, OFFER, PLAY, RETRY, SWITCH, STOP }

data class PlaybackDirective(
    val instruction: PlaybackInstruction,
    val source: AuthorizedSource? = null,
    val delayMs: Long = 0,
    val resumePositionMs: Long? = null,
    val message: String
)

data class NexusLimits(
    val maxCandidates: Int = 32,
    val maxFallbacks: Int = 2,
    val maxRecoveries: Int = 9,
    val maxRetryPerSource: Int = 3
) {
    init {
        require(maxCandidates in 1..100)
        require(maxFallbacks in 0..6)
        require(maxRecoveries in 1..20)
        require(maxRetryPerSource in 1..5)
    }
}

/** Use the already-tested selector so every candidate must be authorized, entitled, playable, and an exact match. */
class VerifiedPlaylist(private val selector: SourceSelector, private val limits: NexusLimits = NexusLimits()) {
    fun rank(identity: ContentIdentity, provided: List<AuthorizedSource>): List<PlaybackChoice> {
        val left = provided.take(limits.maxCandidates).distinctBy { it.sourceId }.toMutableList()
        val result = mutableListOf<PlaybackChoice>()
        while (left.isNotEmpty()) {
            val candidate = selector.choose(identity, left) ?: break
            result += candidate
            left.removeAll { it.sourceId == candidate.source.sourceId }
        }
        return result
    }
}

/**
 * Strict finite-state playback supervisor. It returns instructions; it NEVER starts a stream or contacts a provider.
 * Recovery is bounded for each source and for the entire user-initiated session. Different verified sources cannot
 * be attempted for entitlement/DRM/auth failures. Position transfer is only permitted for seekable streams.
 */
class NexusPlaybackSupervisor(
    private val selector: SourceSelector,
    private val learner: LocalLearner,
    private val limits: NexusLimits = NexusLimits()
) {
    var state: SessionState = SessionState.IDLE
        private set
    private var order: List<PlaybackChoice> = emptyList()
    private var index = -1
    private var retries = 0
    private var fallbacks = 0
    private var recoveries = 0
    private var currentIdentity: ContentIdentity? = null
    private var originalMode: NexusMode = NexusMode.MANUAL
    val currentSource: AuthorizedSource? get() = order.getOrNull(index)?.source
    val totalRecoveryActions get() = recoveries

    fun plan(identity: ContentIdentity, candidates: List<AuthorizedSource>, mode: NexusMode): PlaybackDirective {
        // A new user request must reset all budgets. A background failure must not call plan().
        stop()
        currentIdentity = identity
        originalMode = mode
        order = VerifiedPlaylist(selector, limits).rank(identity, candidates)
        index = if (order.isEmpty()) -1 else 0
        val source = currentSource ?: return PlaybackDirective(PlaybackInstruction.NONE, message = "no verified authorized playable source")
        state = if (mode == NexusMode.AUTO_VERIFIED) SessionState.STARTING else SessionState.OFFERED
        return PlaybackDirective(if (mode == NexusMode.AUTO_VERIFIED) PlaybackInstruction.PLAY else PlaybackInstruction.OFFER,
            source, message = "verified source selected")
    }

    fun confirm(): PlaybackDirective {
        val source = currentSource
        if (state != SessionState.OFFERED || source == null)
            return PlaybackDirective(PlaybackInstruction.NONE, message = "no pending source choice")
        state = SessionState.STARTING
        return PlaybackDirective(PlaybackInstruction.PLAY, source, message = "user approved playback")
    }

    fun ready(startupMillis: Long? = null) {
        if (state == SessionState.STARTING || state == SessionState.RECOVERING) {
            currentSource?.let { learner.record(it.sourceId, true, startupMillis) }
            state = SessionState.PLAYING
            retries = 0
        }
    }

    fun fail(kind: FailureKind, active: Boolean, positionMs: Long? = null): PlaybackDirective {
        val source = currentSource
        if (!active || source == null || state !in setOf(SessionState.STARTING, SessionState.PLAYING, SessionState.RECOVERING)) {
            if (!active) stop()
            return PlaybackDirective(PlaybackInstruction.NONE, message = "no active playback to recover")
        }
        val retryable = kind in setOf(FailureKind.NETWORK_TIMEOUT, FailureKind.HTTP_SERVER_ERROR, FailureKind.STALLED)
        if (!retryable) {
            stop()
            return PlaybackDirective(PlaybackInstruction.STOP, message = "playback failed; no authorization or DRM bypass attempted")
        }
        if (recoveries >= limits.maxRecoveries) {
            stop()
            return PlaybackDirective(PlaybackInstruction.STOP, message = "overall recovery budget exhausted")
        }
        learner.record(source.sourceId, false)
        val safePosition = positionMs?.takeIf { it > 0 && source.supportsSeek }
        if (retries < limits.maxRetryPerSource) {
            val delay = (1_000L shl retries.coerceAtMost(4)).coerceAtMost(16_000L)
            retries++
            recoveries++
            state = SessionState.RECOVERING
            return PlaybackDirective(PlaybackInstruction.RETRY, source, delay, safePosition,
                "bounded transient retry $retries of ${limits.maxRetryPerSource}")
        }
        if (fallbacks < limits.maxFallbacks && index + 1 < order.size) {
            val next = order[index + 1].source
            // The next source was ranked as an exact, authorized, entitled match, but entitlement
            // MUST be reconfirmed by the Android adapter just before opening its stream.
            if (next.accessAuthorized && next.entitlementConfirmed && next.availableNow && next.streamCompatible) {
                fallbacks++
                recoveries++
                index++
                retries = 0
                state = SessionState.RECOVERING
                val resume = positionMs?.takeIf { it > 0 && source.supportsSeek && next.supportsSeek }
                return PlaybackDirective(PlaybackInstruction.SWITCH, next, 0, resume,
                    "switch to another verified source; revalidate entitlement before playback")
            }
        }
        stop()
        return PlaybackDirective(PlaybackInstruction.STOP, message = "no safe recovery options remain")
    }

    fun stop() {
        state = SessionState.STOPPED
        currentIdentity = null
        order = emptyList()
        index = -1
        recoveries = 0
        retries = 0
        fallbacks = 0
    }
}

data class HealthSample(val startupMs: Long? = null, val bufferMs: Long = 0L, val playingMs: Long = 0L) {
    init {
        require(startupMs == null || startupMs in 0..120_000)
        require(bufferMs in 0..600_000)
        require(playingMs in 0..600_000)
    }
}
data class HealthAssessment(val isDegraded: Boolean, val bufferingPercent: Int, val meanStartupMs: Long?, val sampleCount: Int)

/** Bounded, anonymized metrics. No titles, provider URLs, playback links, or credentials stored. */
class NexusHealthMonitor(private val samplesPerSource: Int = 16, private val maxSources: Int = 32) {
    init { require(samplesPerSource in 2..100 && maxSources in 1..100) }
    private val records = LinkedHashMap<String, ArrayDeque<HealthSample>>(16, 0.75f, true)
    @Synchronized fun add(sourceId: String, sample: HealthSample) {
        if (sourceId.isBlank()) return
        val deque = records.getOrPut(sourceId) { ArrayDeque() }
        deque.addLast(sample)
        while (deque.size > samplesPerSource) deque.removeFirst()
        while (records.size > maxSources) records.remove(records.keys.first())
    }
    @Synchronized fun assess(sourceId: String): HealthAssessment {
        val values = records[sourceId]?.toList().orEmpty()
        val buffered = values.sumOf { it.bufferMs }
        val total = buffered + values.sumOf { it.playingMs }
        val percent = if (total == 0L) 0 else (100 * buffered / total).toInt().coerceIn(0, 100)
        val starts = values.mapNotNull { it.startupMs }
        val mean = if (starts.isEmpty()) null else starts.sum() / starts.size
        return HealthAssessment(percent >= 25 || (mean ?: 0L) > 10_000, percent, mean, values.size)
    }
    @Synchronized fun clear() = records.clear()
}

/** Fail-closed adapter circuit breaker, to stop a broken add-on from hammering its own service. */
class NexusCircuitBreaker(
    private val clockMillis: () -> Long,
    private val failureThreshold: Int = 3,
    private val openForMs: Long = 5L * 60_000
) {
    init { require(failureThreshold in 1..20 && openForMs in 1_000L..3_600_000L) }
    private data class Entry(val errors: Int, val blockedUntil: Long)
    private val entries = mutableMapOf<String, Entry>()
    @Synchronized fun permit(adapterId: String): Boolean {
        if (adapterId.isBlank()) return false
        val entry = entries[adapterId] ?: return true
        return entry.blockedUntil <= clockMillis()
    }
    @Synchronized fun result(adapterId: String, success: Boolean) {
        if (adapterId.isBlank()) return
        if (success) { entries.remove(adapterId); return }
        val old = entries[adapterId]
        val now = clockMillis()
        val strikes = if (old == null || old.blockedUntil in 1..now) 1 else old.errors + 1
        entries[adapterId] = Entry(strikes, if (strikes >= failureThreshold) now + openForMs else 0)
    }
    @Synchronized fun reset(adapterId: String) { entries.remove(adapterId) }
}

/** A cached result may be shown in UI, but NEVER treated as a still-authorized stream. */
data class DiscoveryPreview(val content: ContentIdentity, val sourceCount: Int, val verifiedAtMs: Long, val expiresAtMs: Long)
class NexusPreviewCache(private val clockMillis: () -> Long, private val capacity: Int = 64) {
    init { require(capacity in 1..1000) }
    private val entries = LinkedHashMap<String, DiscoveryPreview>(16, .75f, true)
    @Synchronized fun store(key: String, content: ContentIdentity, sourceCount: Int, ttlMs: Long) {
        require(key.isNotBlank() && sourceCount in 0..10000 && ttlMs in 1000L..86_400_000L)
        val now = clockMillis()
        entries[key] = DiscoveryPreview(content, sourceCount, now, now + ttlMs)
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }
    @Synchronized fun read(key: String): DiscoveryPreview? {
        val item = entries[key] ?: return null
        if (clockMillis() < item.verifiedAtMs || clockMillis() >= item.expiresAtMs) {
            entries.remove(key); return null
        }
        return item
    }
    @Synchronized fun clear() { entries.clear() }
}

/** Only metadata from verified, released episodes may be suggested. Unknown airdates aren't assumed released. */
object NexusEpisodePlanner {
    fun nextReleased(current: ContentIdentity, entries: List<EpisodeEntry>, optedIntoAutoplay: Boolean, nowUtcMillis: Long): NextEpisodeDecision {
        return EpisodeHunter.next(current, entries.filter { it.releasedUtcMillis != null }, optedIntoAutoplay, nowUtcMillis)
    }
}

/** Bounded deterministic task planner; priority does not mean network access is mandatory. */
data class NexusWorkState(val isPlaybackBuffering: Boolean, val isPlaybackActive: Boolean, val isConnected: Boolean, val isAppForeground: Boolean)
class NexusMaintenancePlanner(private val gate: RefreshGate) {
    fun permitted(kind: RefreshKind, key: String, state: NexusWorkState): Boolean {
        if (!state.isConnected || !state.isAppForeground) return false
        if (state.isPlaybackBuffering && kind != RefreshKind.PLAYBACK) return false
        if (state.isPlaybackActive && kind == RefreshKind.DISCOVERY) return false
        return gate.due(key, kind, state.isPlaybackBuffering)
    }
}

/** Copy-safe, user-visible diagnostics. No query-string URLs or sensitive authorization headers. */
object NexusDiagnostics {
    private val urlPattern = Regex("(?i)https?://[^\\s)\\]}>]+")
    private val secretPattern = Regex("(?i)(token|password|api[_-]?key|authorization|secret|username|user_id)\\s*[=:]\\s*[^\\s,&]+")
    private val bearerPattern = Regex("(?i)\\bBearer\\s+[^\\s,&]+")
    fun redact(message: String): String {
        val noUrls = urlPattern.replace(message, "[private URL]")
        val noBearer = bearerPattern.replace(noUrls, "Bearer [redacted]")
        return secretPattern.replace(noBearer) { m -> m.groupValues[1] + "=[redacted]" }.take(512)
    }
}
