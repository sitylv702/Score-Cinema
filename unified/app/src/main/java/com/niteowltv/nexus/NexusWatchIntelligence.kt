package com.niteowltv.nexus

/**
 * NEXUS Watch Intelligence — pure Kotlin, profile-isolated decision layer.
 * The Android host owns persistence, history import, lifecycle and privacy consent.
 * No network, player, notification permission, or credentials are accessed here.
 */

enum class WatchedKind { SERIES, MOVIE }

data class WatchKey(val kind: WatchedKind, val catalog: String, val id: String) {
    init {
        require(catalog.matches(Regex("[A-Za-z0-9_.-]{1,32}")))
        require(id.matches(Regex("[A-Za-z0-9_.:-]{1,96}")))
    }
    val stableId: String get() = "${kind.name.lowercase()}:$catalog:$id"
}

data class EpisodePoint(val season: Int, val episode: Int) {
    init { require(season in 0..1000 && episode in 0..10000) }
}

data class CatalogTitle(
    val key: WatchKey,
    val title: String,
    val year: Int? = null,
    val genres: Set<String> = emptySet(),
    val actors: Set<String> = emptySet(),
    val directors: Set<String> = emptySet(),
    val sequelTo: WatchKey? = null,
    val artworkId: String? = null
) {
    init {
        require(title.isNotBlank() && title.length <= 200)
        require(year == null || year in 1880..2200)
        require(genres.size <= 30 && actors.size <= 100 && directors.size <= 40)
        require(sequelTo == null || (key.kind == WatchedKind.MOVIE && sequelTo.kind == WatchedKind.MOVIE))
        require(artworkId == null || artworkId.matches(Regex("[A-Za-z0-9_.:-]{1,120}")))
    }
}

enum class WatchSignalKind { STARTED, PROGRESS, COMPLETED, ABANDONED, REQUESTED_UNAVAILABLE, SEASON_COMPLETED }

data class WatchSignal(
    val profileId: String,
    val signalId: String,
    val item: CatalogTitle,
    val kind: WatchSignalKind,
    val observedAtMs: Long,
    val episode: EpisodePoint? = null,
    val progressPercent: Int? = null
) {
    init {
        require(profileId.matches(Regex("[A-Za-z0-9_.-]{1,64}")))
        require(signalId.matches(Regex("[A-Za-z0-9_.:-]{1,120}")))
        require(observedAtMs >= 0L)
        require(episode == null || item.key.kind == WatchedKind.SERIES)
        require(progressPercent == null || progressPercent in 0..100)
        require(kind != WatchSignalKind.SEASON_COMPLETED || episode != null)
    }
}

data class MissingTarget(val key: WatchKey, val episode: EpisodePoint? = null) {
    init { require(episode == null || key.kind == WatchedKind.SERIES) }
    val stableId: String get() = key.stableId + (episode?.let { ":${it.season}:${it.episode}" } ?: "")
}

data class WatchStats(
    val title: CatalogTitle,
    val starts: Int = 0,
    val completions: Int = 0,
    val abandons: Int = 0,
    val requestedMissing: Int = 0,
    val lastViewedAtMs: Long = 0,
    val watchedEpisodes: Set<EpisodePoint> = emptySet(),
    val completedSeasons: Set<Int> = emptySet(),
    val lastProgressPercent: Int? = null
) {
    fun relevance(nowMs: Long): Int {
        val raw = (starts.coerceAtMost(20) + 5 * completions.coerceAtMost(20) +
            6 * requestedMissing.coerceAtMost(10) - 3 * abandons.coerceAtMost(15)).coerceAtLeast(0)
        if (raw == 0) return 0
        val age = if (lastViewedAtMs > 0 && nowMs >= lastViewedAtMs) nowMs - lastViewedAtMs else Long.MAX_VALUE
        val recency = when {
            age <= 14L * 86_400_000L -> 3
            age <= 30L * 86_400_000L -> 2
            age <= 90L * 86_400_000L -> 1
            else -> 0
        }
        val stale = if (lastViewedAtMs > 0 && nowMs - lastViewedAtMs > 180L * 86_400_000L) 2 else 0
        return (raw + recency - stale).coerceAtLeast(0)
    }
}

data class WatchProfileSnapshot(
    val schemaVersion: Int = 1,
    val profileId: String,
    val stats: Map<WatchKey, WatchStats>,
    val ignoredShows: Set<WatchKey>,
    val missingRequests: Set<MissingTarget>,
    val dismissedRecommendationCounts: Map<WatchKey, Int>,
    val processedSignalIds: Set<String> = emptySet()
)

/**
 * Bounded derived-state store. The caller must import original history and persist snapshots
 * to encrypted per-profile storage. `resetPreferences` never changes original viewing history.
 */
class NexusWatchIntelligence(
    private val maxProfiles: Int = 12,
    private val maxTitlesPerProfile: Int = 1800,
    private val maxSignalIdsPerProfile: Int = 4000
) {
    init { require(maxProfiles in 1..30 && maxTitlesPerProfile in 1..10000 && maxSignalIdsPerProfile in 10..10000) }
    private data class State(
        val titles: LinkedHashMap<WatchKey, WatchStats> = LinkedHashMap(),
        val processed: LinkedHashSet<String> = LinkedHashSet(),
        val ignored: LinkedHashSet<WatchKey> = LinkedHashSet(),
        val missing: LinkedHashSet<MissingTarget> = LinkedHashSet(),
        val dismissals: LinkedHashMap<WatchKey, Int> = LinkedHashMap()
    )
    private val profiles = LinkedHashMap<String, State>()
    private fun checked(profileId: String) {
        require(profileId.matches(Regex("[A-Za-z0-9_.-]{1,64}")))
    }
    private fun state(profileId: String): State {
        checked(profileId)
        return profiles[profileId] ?: run {
            require(profiles.size < maxProfiles) { "profile limit reached" }
            State().also { profiles[profileId] = it }
        }
    }
    @Synchronized fun observe(event: WatchSignal, learningEnabled: Boolean = true): Boolean {
        if (!learningEnabled) return false
        val state = state(event.profileId)
        if (!state.processed.add(event.signalId)) return false
        while (state.processed.size > maxSignalIdsPerProfile) state.processed.remove(state.processed.first())
        val prior = state.titles[event.item.key] ?: WatchStats(event.item)
        val updated = prior.copy(
            title = event.item,
            starts = (prior.starts + if (event.kind == WatchSignalKind.STARTED) 1 else 0).coerceAtMost(999),
            completions = (prior.completions + if (event.kind == WatchSignalKind.COMPLETED) 1 else 0).coerceAtMost(999),
            abandons = (prior.abandons + if (event.kind == WatchSignalKind.ABANDONED) 1 else 0).coerceAtMost(999),
            requestedMissing = (prior.requestedMissing + if (event.kind == WatchSignalKind.REQUESTED_UNAVAILABLE) 1 else 0).coerceAtMost(999),
            lastViewedAtMs = maxOf(prior.lastViewedAtMs, event.observedAtMs),
            watchedEpisodes = if (event.kind == WatchSignalKind.COMPLETED && event.episode != null)
                (prior.watchedEpisodes + event.episode).takeLastSet(2048) else prior.watchedEpisodes,
            completedSeasons = if (event.kind == WatchSignalKind.SEASON_COMPLETED && event.episode != null)
                (prior.completedSeasons + event.episode.season).takeLastSet(100) else prior.completedSeasons,
            lastProgressPercent = if (event.observedAtMs >= prior.lastViewedAtMs)
                event.progressPercent ?: prior.lastProgressPercent else prior.lastProgressPercent
        )
        state.titles.remove(event.item.key)
        state.titles[event.item.key] = updated
        while (state.titles.size > maxTitlesPerProfile) state.titles.remove(state.titles.keys.first())
        if (event.kind == WatchSignalKind.REQUESTED_UNAVAILABLE) {
            state.missing.add(MissingTarget(event.item.key, event.episode))
            while (state.missing.size > 2000) state.missing.remove(state.missing.first())
        }
        return true
    }
    @Synchronized fun stats(profileId: String, key: WatchKey): WatchStats? = state(profileId).titles[key]
    @Synchronized fun monitoredSeries(profileId: String, nowMs: Long): List<WatchStats> = state(profileId).run {
        titles.values.filter { it.title.key.kind == WatchedKind.SERIES && it.title.key !in ignored && it.relevance(nowMs) > 0 }
            .sortedWith(compareByDescending<WatchStats> { it.relevance(nowMs) }
                .thenByDescending { it.lastViewedAtMs }).take(200)
    }
    @Synchronized fun ignored(profileId: String, key: WatchKey): Boolean = key in state(profileId).ignored
    @Synchronized fun setMonitoring(profileId: String, series: WatchKey, enabled: Boolean) {
        require(series.kind == WatchedKind.SERIES)
        if (enabled) state(profileId).ignored.remove(series) else state(profileId).ignored.add(series)
    }
    @Synchronized fun isWatched(profileId: String, key: WatchKey, point: EpisodePoint): Boolean =
        state(profileId).titles[key]?.watchedEpisodes?.contains(point) == true
    @Synchronized fun isMissing(profileId: String, target: MissingTarget): Boolean = target in state(profileId).missing
    @Synchronized fun requestedMissing(profileId: String): Set<MissingTarget> = state(profileId).missing.toSet()
    @Synchronized fun resolvedMissing(profileId: String, target: MissingTarget) { state(profileId).missing.remove(target) }
    @Synchronized fun dismissRecommendation(profileId: String, key: WatchKey) {
        val state = state(profileId)
        state.dismissals[key] = ((state.dismissals[key] ?: 0) + 1).coerceAtMost(20)
        while (state.dismissals.size > 1000) state.dismissals.remove(state.dismissals.keys.first())
    }
    @Synchronized fun dismissedCount(profileId: String, key: WatchKey): Int = state(profileId).dismissals[key] ?: 0
    @Synchronized fun snapshot(profileId: String): WatchProfileSnapshot = state(profileId).let {
        WatchProfileSnapshot(profileId = profileId, stats = it.titles.toMap(), ignoredShows = it.ignored.toSet(),
            missingRequests = it.missing.toSet(), dismissedRecommendationCounts = it.dismissals.toMap(),
            processedSignalIds = it.processed.toSet())
    }
    @Synchronized fun restore(snapshot: WatchProfileSnapshot) {
        require(snapshot.schemaVersion == 1 && snapshot.stats.size <= maxTitlesPerProfile && snapshot.ignoredShows.size <= 2000 &&
            snapshot.processedSignalIds.size <= maxSignalIdsPerProfile && snapshot.missingRequests.size <= 2000)
        val s = state(snapshot.profileId)
        // `restore` is per-profile, never merges any other profile's signals.
        s.titles.clear(); s.titles.putAll(snapshot.stats)
        s.ignored.clear(); s.ignored.addAll(snapshot.ignoredShows.filter { it.kind == WatchedKind.SERIES })
        s.missing.clear(); s.missing.addAll(snapshot.missingRequests.take(2000))
        s.dismissals.clear(); s.dismissals.putAll(snapshot.dismissedRecommendationCounts.filterValues { it in 0..20 }.toList().take(1000))
        s.processed.clear();s.processed.addAll(snapshot.processedSignalIds)
    }
    @Synchronized fun resetPreferences(profileId: String) {
        val s = state(profileId)
        s.titles.clear(); s.dismissals.clear(); s.processed.clear(); s.missing.clear()
        // Explicit Stop Monitoring choices are not silently re-enabled by resetting learning.
    }
    @Synchronized fun forgetProfile(profileId: String) { checked(profileId); profiles.remove(profileId) }
}

private fun <T> Set<T>.takeLastSet(limit: Int): Set<T> = toList().takeLast(limit).toSet()

/** No title-only guess is allowed to establish a monitored release as playable. */
data class WatchRecommendation(val item: CatalogTitle, val score: Int, val reason: String)

object NexusMovieRecommender {
    fun recommend(profileId: String, candidates: List<CatalogTitle>, intelligence: NexusWatchIntelligence, nowMs: Long, max: Int = 20): List<WatchRecommendation> {
        require(max in 1..100)
        val profile = intelligence.snapshot(profileId)
        val positive = profile.stats.values.filter { it.relevance(nowMs) > 0 }
        val liked = positive.map { it.title }
        val genreScores = mutableMapOf<String, Int>(); val actorScores = mutableMapOf<String, Int>(); val directorScores = mutableMapOf<String, Int>()
        for (s in positive) {
            val weight = s.relevance(nowMs).coerceAtMost(15)
            s.title.genres.forEach { genreScores[normalize(it)] = (genreScores[normalize(it)] ?: 0) + weight }
            s.title.actors.forEach { actorScores[normalize(it)] = (actorScores[normalize(it)] ?: 0) + weight }
            s.title.directors.forEach { directorScores[normalize(it)] = (directorScores[normalize(it)] ?: 0) + weight }
        }
        return candidates.asSequence().filter { it.key.kind == WatchedKind.MOVIE && it.key !in profile.stats.keys }
            .distinctBy { it.key }.mapNotNull { movie ->
                val sequel = movie.sequelTo != null && liked.any { it.key == movie.sequelTo }
                val matchedGenres = movie.genres
                    .map { it.trim() to (genreScores[normalize(it)] ?: 0) }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .take(3)
                val genre = matchedGenres.sumOf { it.second.coerceAtMost(20) }.coerceAtMost(45)
                val actor = movie.actors.maxOfOrNull { (actorScores[normalize(it)] ?: 0).coerceAtMost(30) } ?: 0
                val director = movie.directors.maxOfOrNull { (directorScores[normalize(it)] ?: 0).coerceAtMost(30) } ?: 0
                val dismissed = (profile.dismissedRecommendationCounts[movie.key] ?: 0) * 20
                val score = (if (sequel) 60 else 0) + genre * 2 + actor * 2 + director * 3 - dismissed
                if (score <= 0) null else WatchRecommendation(movie, score, when {
                    sequel -> "sequel to a previously watched movie"
                    director > 0 -> "preferred director"
                    actor > 0 -> "preferred actor"
                    matchedGenres.size > 1 -> "matches preferred genres (${matchedGenres.joinToString(", ") { it.first }})"
                    else -> "preferred genre"
                })
            }.sortedWith(compareByDescending<WatchRecommendation> { it.score }.thenBy { it.item.key.stableId })
            .take(max).toList()
    }
}
