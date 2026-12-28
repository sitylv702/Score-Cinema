package com.niteowltv.nexus

import java.util.Locale

/** Pure Kotlin policies. No Android hooks, network activity, credentials, or persistent data. */
internal fun normalize(value: String): String = value.lowercase(Locale.ROOT)
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex(" +"), " ")

enum class MediaKind { MOVIE, EPISODE }
enum class PlaybackMethod { INTERNAL, EXTERNAL_APP }

data class ContentIdentity(
    val kind: MediaKind,
    val title: String,
    val ids: Map<String, String> = emptyMap(), // e.g. tmdb, imdb, tvdb, trakt
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null
) {
    init {
        require(title.isNotBlank() || ids.isNotEmpty()) { "A title or stable ID is required" }
        if (kind == MediaKind.EPISODE) require(season != null && episode != null && season >= 0 && episode >= 0)
        if (kind == MediaKind.MOVIE) require(season == null && episode == null)
        require(ids.keys.none { it.isBlank() } && ids.values.none { it.isBlank() })
    }
}

data class AuthorizedSource(
    val sourceId: String,
    val content: ContentIdentity,
    val playbackMethod: PlaybackMethod,
    val accessAuthorized: Boolean,
    val entitlementConfirmed: Boolean,
    val streamCompatible: Boolean,
    val availableNow: Boolean,
    val resolutionHeight: Int? = null,
    val supportsSeek: Boolean = false,
    val latencyEstimateMs: Long? = null
) {
    init {
        require(sourceId.isNotBlank())
        require(resolutionHeight == null || resolutionHeight in 1..4320)
        require(latencyEstimateMs == null || latencyEstimateMs >= 0)
    }
}

enum class MatchKind { VERIFIED_ID, EXACT_TITLE_YEAR, NO_MATCH }
data class MatchEvidence(val kind: MatchKind, val explanation: String)

/** Do not guess from title alone when source identity is ambiguous. */
object ExactMatcher {
    fun match(request: ContentIdentity, candidate: ContentIdentity): MatchEvidence {
        if (request.kind != candidate.kind) return MatchEvidence(MatchKind.NO_MATCH, "content type differs")
        if (request.kind == MediaKind.EPISODE &&
            (request.season != candidate.season || request.episode != candidate.episode))
            return MatchEvidence(MatchKind.NO_MATCH, "episode coordinate differs")
        val reqIds = request.ids.mapKeys { it.key.lowercase(Locale.ROOT) }
        val candIds = candidate.ids.mapKeys { it.key.lowercase(Locale.ROOT) }
        val shared = reqIds.keys.intersect(candIds.keys)
        if (shared.any { reqIds[it] != candIds[it] })
            return MatchEvidence(MatchKind.NO_MATCH, "conflicting external IDs")
        if (shared.isNotEmpty()) {
            if (request.year != null && candidate.year != null && request.year != candidate.year)
                return MatchEvidence(MatchKind.NO_MATCH, "year conflicts")
            return MatchEvidence(MatchKind.VERIFIED_ID, "exact stable ID and episode coordinates")
        }
        if (request.title.isNotBlank() && candidate.title.isNotBlank() &&
            normalize(request.title) == normalize(candidate.title) &&
            request.year != null && request.year == candidate.year &&
            // If both items identify themselves differently, do not declare a title fallback verified.
            (reqIds.isEmpty() || candIds.isEmpty())) {
            return MatchEvidence(MatchKind.EXACT_TITLE_YEAR, "exact title and year; no contradicting stable IDs")
        }
        return MatchEvidence(MatchKind.NO_MATCH, "insufficient identity")
    }
}

data class SourceLearning(val successes: Int = 0, val failures: Int = 0, val averageStartMs: Long? = null)

/** Volatile local preferences; platform adapter must persist only if the user enables learning. */
class LocalLearner {
    private val records = mutableMapOf<String, SourceLearning>()
    @Synchronized fun record(sourceId: String, success: Boolean, startMs: Long? = null) {
        if (sourceId.isBlank()) return
        val old = records[sourceId] ?: SourceLearning()
        // Bounded observations, so old decisions decay instead of accumulating forever.
        val s = (old.successes / if (old.successes + old.failures >= 40) 2 else 1) + if (success) 1 else 0
        val f = (old.failures / if (old.successes + old.failures >= 40) 2 else 1) + if (!success) 1 else 0
        val avg = if (success && startMs != null && startMs in 0..120_000) {
            old.averageStartMs?.let { (it * 3 + startMs) / 4 } ?: startMs
        } else old.averageStartMs
        records[sourceId] = SourceLearning(s, f, avg)
    }
    @Synchronized fun snapshot(sourceId: String): SourceLearning = records[sourceId] ?: SourceLearning()
    @Synchronized fun clear() = records.clear()
}

data class PlaybackChoice(val source: AuthorizedSource, val evidence: MatchEvidence, val score: Int)

/** Stable, explainable selection. NEVER falls back to an unauthorized or uncertain match. */
class SourceSelector(private val learner: LocalLearner) {
    fun choose(request: ContentIdentity, sources: List<AuthorizedSource>): PlaybackChoice? {
        return sources.asSequence().filter {
            it.accessAuthorized && it.entitlementConfirmed && it.availableNow && it.streamCompatible
        }.mapNotNull { source ->
            val evidence = ExactMatcher.match(request, source.content)
            if (evidence.kind == MatchKind.NO_MATCH) null else {
                val health = learner.snapshot(source.sourceId)
                val idScore = if (evidence.kind == MatchKind.VERIFIED_ID) 200 else 80
                val quality = when {
                    (source.resolutionHeight ?: 0) >= 2160 -> 12
                    (source.resolutionHeight ?: 0) >= 1080 -> 8
                    (source.resolutionHeight ?: 0) >= 720 -> 4
                    else -> 0
                }
                val learned = health.successes.coerceAtMost(30) * 2 - health.failures.coerceAtMost(30) * 4
                val latency = (source.latencyEstimateMs ?: health.averageStartMs ?: 0L)
                val penalty = (latency / 1_000L).coerceAtMost(25).toInt()
                PlaybackChoice(source, evidence, idScore + quality + learned - penalty)
            }
        }.sortedWith(compareByDescending<PlaybackChoice> { it.score }
            .thenBy { it.source.sourceId }).firstOrNull()
    }
}

enum class FailureKind { NETWORK_TIMEOUT, HTTP_SERVER_ERROR, STALLED, AUTHORIZATION, ENTITLEMENT, DRM, MISSING_CONTENT, UNSUPPORTED_MEDIA, DECODER_ERROR, UNKNOWN }

data class RecoveryDecision(val retrySame: Boolean, val afterMs: Long, val allowDifferentVerifiedSource: Boolean, val reason: String)

/** No retries or alternate-route bypasses for authorization, entitlement, DRM, or missing content. */
object RecoveryPolicy {
    fun decide(failure: FailureKind, attempt: Int, verifiedAlternative: Boolean, playbackActive: Boolean): RecoveryDecision {
        require(attempt >= 0)
        if (!playbackActive) return RecoveryDecision(false, 0, false, "playback is inactive")
        val retryable = failure in setOf(FailureKind.NETWORK_TIMEOUT, FailureKind.HTTP_SERVER_ERROR, FailureKind.STALLED)
        if (!retryable) return RecoveryDecision(false, 0, false, "not a transient transport problem")
        if (attempt >= 3) return RecoveryDecision(false, 0, verifiedAlternative, "retry budget exhausted")
        val delay = (1_000L shl attempt).coerceAtMost(8_000)
        return RecoveryDecision(true, delay, verifiedAlternative, "bounded transport retry")
    }
}

enum class RefreshKind { PLAYBACK, CALENDAR, DISCOVERY, GUIDE }

/** Deterministic nonblocking refresh gate; Android scheduling and actual fetches live in adapters. */
class RefreshGate(private val clockMillis: () -> Long) {
    private val lastAttempts = mutableMapOf<String, Long>()
    private val failures = mutableMapOf<String, Int>()
    @Synchronized fun due(key: String, kind: RefreshKind, playbackBuffering: Boolean): Boolean {
        require(key.isNotBlank())
        if (playbackBuffering && kind != RefreshKind.PLAYBACK) return false
        val interval = when(kind) {
            RefreshKind.PLAYBACK -> 15_000L
            RefreshKind.CALENDAR -> 30L * 60_000
            RefreshKind.DISCOVERY -> 2L * 60 * 60_000
            RefreshKind.GUIDE -> 6L * 60 * 60_000
        }
        val penalty = (failures[key] ?: 0).coerceAtMost(4)
        val effective = (interval * (1L shl penalty)).coerceAtMost(24L * 60 * 60_000)
        val last = lastAttempts[key] ?: return true
        val elapsed = clockMillis() - last
        return elapsed >= effective || elapsed < 0
    }
    @Synchronized fun markAttempt(key: String) { lastAttempts[key] = clockMillis() }
    @Synchronized fun markResult(key: String, success: Boolean) {
        failures[key] = if (success) 0 else ((failures[key] ?: 0) + 1).coerceAtMost(4)
    }
}

data class EpisodeEntry(val identity: ContentIdentity, val releasedUtcMillis: Long?, val watched: Boolean)
enum class NextEpisodeAction { NONE, OFFER_TO_PLAY, AUTOPLAY_WITH_CONSENT }
data class NextEpisodeDecision(val action: NextEpisodeAction, val episode: EpisodeEntry?)

object EpisodeHunter {
    fun next(current: ContentIdentity, entries: List<EpisodeEntry>, autoplayOptIn: Boolean, nowUtcMs: Long): NextEpisodeDecision {
        if (current.kind != MediaKind.EPISODE) return NextEpisodeDecision(NextEpisodeAction.NONE, null)
        val sameShow = entries.filter { item ->
            item.identity.kind == MediaKind.EPISODE &&
            ExactMatcher.match(current.copy(season = item.identity.season, episode = item.identity.episode),item.identity).kind != MatchKind.NO_MATCH &&
            !item.watched &&
            (item.releasedUtcMillis == null || item.releasedUtcMillis <= nowUtcMs) &&
            (item.identity.season!! > current.season!! ||
                (item.identity.season == current.season && item.identity.episode!! > current.episode!!))
        }
        val next = sameShow.minWithOrNull(compareBy<EpisodeEntry> { it.identity.season }.thenBy { it.identity.episode })
            ?: return NextEpisodeDecision(NextEpisodeAction.NONE, null)
        return NextEpisodeDecision(if (autoplayOptIn) NextEpisodeAction.AUTOPLAY_WITH_CONSENT else NextEpisodeAction.OFFER_TO_PLAY,next)
    }
}
