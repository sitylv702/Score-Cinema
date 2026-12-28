package com.niteowltv.nexus

import java.util.Calendar
import java.util.TimeZone

enum class WatchFindingKind {
    NEW_EPISODE, NEW_SEASON_ANNOUNCED, NEW_SEASON_AVAILABLE, UPCOMING_PREMIERE,
    MOVIE_STREAMING, SEQUEL_ANNOUNCED, PERSONALIZED_MOVIE
}

/**
 * Verified source does NOT mean "aired". The Android integration must supply proof from
 * an actual provider/Media3 validation, recently recheck entitlement and support playback.
 * Content identification must have matching stable IDs, not just a similar title.
 */
data class NexusPlaybackProof(
    val source: AuthorizedSource,
    val verifiedAtMs: Long,
    val providerOrPlaybackProbeSucceeded: Boolean,
    val entitlementRechecked: Boolean
) {
    init { require(verifiedAtMs >= 0) }
    fun valid(expected: ContentIdentity?, nowMs: Long, maxAgeMs: Long = 15 * 60_000L): Boolean {
        if (expected == null || expected.ids.isEmpty() || nowMs < verifiedAtMs || nowMs - verifiedAtMs > maxAgeMs) return false
        return providerOrPlaybackProbeSucceeded && entitlementRechecked &&
            source.accessAuthorized && source.entitlementConfirmed && source.availableNow && source.streamCompatible &&
            ExactMatcher.match(expected, source.content).kind == MatchKind.VERIFIED_ID
    }
}

data class NexusWatchFinding(
    val kind: WatchFindingKind,
    val item: CatalogTitle,
    val observedAtMs: Long,
    val metadataVerified: Boolean,
    val episode: EpisodePoint? = null,
    val season: Int? = null,
    val premiereUtcMs: Long? = null,
    val expectedPlayback: ContentIdentity? = null,
    val playbackProof: NexusPlaybackProof? = null,
    val evidenceRevision: String = ""
) {
    init {
        require(observedAtMs >= 0)
        require(episode == null || item.key.kind == WatchedKind.SERIES)
        require(season == null || season in 0..1000)
        require(premiereUtcMs == null || premiereUtcMs >= 0)
        require(evidenceRevision.length <= 80 && !evidenceRevision.contains('/'))
        if (kind == WatchFindingKind.NEW_EPISODE) require(episode != null && item.key.kind == WatchedKind.SERIES)
        if (kind in setOf(WatchFindingKind.NEW_SEASON_ANNOUNCED, WatchFindingKind.NEW_SEASON_AVAILABLE))
            require(season != null && item.key.kind == WatchedKind.SERIES)
        if (kind == WatchFindingKind.UPCOMING_PREMIERE) require(premiereUtcMs != null)
        if (kind in setOf(WatchFindingKind.MOVIE_STREAMING, WatchFindingKind.SEQUEL_ANNOUNCED, WatchFindingKind.PERSONALIZED_MOVIE))
            require(item.key.kind == WatchedKind.MOVIE)
        if (kind == WatchFindingKind.SEQUEL_ANNOUNCED) require(item.sequelTo != null)
    }
}

enum class NexusNoticeType {
    NEW_EPISODE_AVAILABLE, NEW_SEASON_ANNOUNCED, NEW_SEASON_AVAILABLE,
    PREVIOUSLY_UNAVAILABLE_EPISODE_FOUND, PREVIOUSLY_UNAVAILABLE_MOVIE_FOUND,
    MOVIE_NOW_STREAMING, UPCOMING_PREMIERE, SEQUEL_ANNOUNCED, PERSONALIZED_RECOMMENDATION
}
enum class NexusNoticeStatus { ANNOUNCED, UPCOMING, VERIFIED_PLAYABLE, RECOMMENDED }
enum class NexusNoticeAction { OPEN_DETAILS, PLAY_NOW }
enum class NexusNotificationFrequency { IMMEDIATE, DAILY_SUMMARY, WEEKLY_SUMMARY }

data class NexusQuietHours(val startMinute: Int, val endMinute: Int, val enabled: Boolean = false) {
    init { require(startMinute in 0..1439 && endMinute in 0..1439) }
    fun contains(localMinute: Int): Boolean {
        if (!enabled || startMinute == endMinute) return false
        return if (startMinute < endMinute) localMinute in startMinute until endMinute
            else localMinute >= startMinute || localMinute < endMinute
    }
}

data class NexusWatchSettings(
    val watchIntelligenceEnabled: Boolean = true,
    val historyLearningEnabled: Boolean = true,
    val newEpisodeAlerts: Boolean = true,
    val newSeasonAlerts: Boolean = true,
    val movieReleaseAlerts: Boolean = true,
    val missingContentAlerts: Boolean = true,
    val sequelAlerts: Boolean = true,
    val personalizedRecommendations: Boolean = true,
    val onlyNotifyWhenPlayable: Boolean = false,
    val suppressDuplicateNotifications: Boolean = true,
    val doNotDisturbDuringPlayback: Boolean = true,
    val quietHours: NexusQuietHours = NexusQuietHours(22 * 60, 7 * 60),
    val frequency: NexusNotificationFrequency = NexusNotificationFrequency.IMMEDIATE,
    val nativeNotificationsEnabled: Boolean = true
)

data class NexusWatchNotice(
    val id: String,
    val profileId: String,
    val type: NexusNoticeType,
    val status: NexusNoticeStatus,
    val title: String,
    val key: WatchKey,
    val episode: EpisodePoint?,
    val season: Int?,
    val artworkId: String?,
    val releaseAtUtcMs: Long?,
    val createdAtMs: Long,
    val priority: Int,
    val actions: Set<NexusNoticeAction>,
    val read: Boolean = false,
    val dismissed: Boolean = false,
    val nativeDelivered: Boolean = false
) {
    init {
        require(NexusNoticeAction.OPEN_DETAILS in actions)
        require(NexusNoticeAction.PLAY_NOW !in actions || status == NexusNoticeStatus.VERIFIED_PLAYABLE)
        require(id.length <= 220)
    }
}

data class NexusNoticeStoreSnapshot(
    val schemaVersion: Int = 1,
    val profileId: String,
    val notices: List<NexusWatchNotice>,
    val previouslyEmittedIds: Set<String>,
    val settings: NexusWatchSettings = NexusWatchSettings()
)

enum class NexusSystemDeliveryReason { READY, DISABLED, PERMISSION_DENIED, QUIET_HOURS, PLAYBACK_ACTIVE, SUMMARY_SCHEDULED, ALREADY_DELIVERED, DISMISSED }
data class NexusSystemDelivery(val deliverSystemNow: Boolean, val reason: NexusSystemDeliveryReason)

/** A delivery decision is NOT an OS notification. The host must post it and acknowledge success. */
object NexusSystemNoticePolicy {
    fun localMinute(nowUtcMs: Long, zoneId: String = "America/Los_Angeles"): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone(zoneId))
        cal.timeInMillis = nowUtcMs
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }
    fun plan(
        notice: NexusWatchNotice,
        settings: NexusWatchSettings,
        nowUtcMs: Long,
        playbackActive: Boolean,
        systemPermissionGranted: Boolean,
        summaryWindowDue: Boolean = false
    ): NexusSystemDelivery = when {
        notice.dismissed -> NexusSystemDelivery(false, NexusSystemDeliveryReason.DISMISSED)
        notice.nativeDelivered -> NexusSystemDelivery(false, NexusSystemDeliveryReason.ALREADY_DELIVERED)
        !settings.watchIntelligenceEnabled || !settings.nativeNotificationsEnabled -> NexusSystemDelivery(false, NexusSystemDeliveryReason.DISABLED)
        !systemPermissionGranted -> NexusSystemDelivery(false, NexusSystemDeliveryReason.PERMISSION_DENIED)
        settings.doNotDisturbDuringPlayback && playbackActive -> NexusSystemDelivery(false, NexusSystemDeliveryReason.PLAYBACK_ACTIVE)
        settings.quietHours.contains(localMinute(nowUtcMs)) -> NexusSystemDelivery(false, NexusSystemDeliveryReason.QUIET_HOURS)
        settings.frequency != NexusNotificationFrequency.IMMEDIATE && !summaryWindowDue -> NexusSystemDelivery(false, NexusSystemDeliveryReason.SUMMARY_SCHEDULED)
        else -> NexusSystemDelivery(true, NexusSystemDeliveryReason.READY)
    }
}

/** Local notification center, per-profile preferences, idempotency and in-app history. */
class NexusWatchNotificationCenter(
    private val intelligence: NexusWatchIntelligence,
    private val maxPerProfile: Int = 250,
    private val maxProfiles: Int = 12
) {
    init { require(maxPerProfile in 10..2000 && maxProfiles in 1..30) }
    private data class State(
        var settings: NexusWatchSettings = NexusWatchSettings(),
        val notices: LinkedHashMap<String, NexusWatchNotice> = LinkedHashMap(),
        val emitted: LinkedHashSet<String> = LinkedHashSet()
    )
    private val states = mutableMapOf<String, State>()
    private fun state(profileId: String): State {
        require(profileId.matches(Regex("[A-Za-z0-9_.-]{1,64}")))
        return states[profileId] ?: run {
            require(states.size < maxProfiles) { "profile limit reached" }
            State().also { states[profileId] = it }
        }
    }
    @Synchronized fun settings(profileId: String): NexusWatchSettings = state(profileId).settings
    @Synchronized fun setSettings(profileId: String, settings: NexusWatchSettings) { state(profileId).settings = settings }

    @Synchronized fun ingest(profileId: String, finding: NexusWatchFinding, nowMs: Long): NexusWatchNotice? {
        require(nowMs >= 0L)
        val state = state(profileId)
        val settings = state.settings
        if (!settings.watchIntelligenceEnabled || !finding.metadataVerified) return null
        val key = finding.item.key
        val wasMonitored = if (key.kind == WatchedKind.SERIES) {
            !intelligence.ignored(profileId,key) &&
                intelligence.monitoredSeries(profileId,nowMs).any { it.title.key == key }
        } else true
        if (!wasMonitored) return null
        if (key.kind == WatchedKind.MOVIE && finding.kind in setOf(
                WatchFindingKind.MOVIE_STREAMING,WatchFindingKind.UPCOMING_PREMIERE)) {
            val already = intelligence.stats(profileId,key)
            val requested = intelligence.isMissing(profileId,MissingTarget(key))
            val recommended = NexusMovieRecommender.recommend(profileId,listOf(finding.item),intelligence,nowMs).isNotEmpty()
            if ((already?.completions ?: 0) > 0 || (!requested && !recommended)) return null
        }
        val episode = finding.episode
        if (episode != null && intelligence.isWatched(profileId,key,episode)) return null
        // An otherwise valid playback proof must identify THIS exact catalog title and
        // (for episodes and seasons) THIS exact series/episode, not a nearby entry.
        val expected = finding.expectedPlayback
        val catalogId = expected?.ids?.entries?.firstOrNull { it.key.equals(key.catalog, ignoreCase=true) }?.value
        val coordinatesMatch = when (finding.kind) {
            WatchFindingKind.NEW_EPISODE -> expected?.kind == MediaKind.EPISODE && episode != null &&
                expected.season == episode.season && expected.episode == episode.episode
            WatchFindingKind.NEW_SEASON_AVAILABLE -> expected?.kind == MediaKind.EPISODE &&
                expected.season == finding.season
            WatchFindingKind.MOVIE_STREAMING -> expected?.kind == MediaKind.MOVIE
            else -> true
        }
        val verified = catalogId == key.id && coordinatesMatch &&
            finding.playbackProof?.valid(expected, nowMs) == true
        val target = MissingTarget(key,episode)
        val wasMissing = intelligence.isMissing(profileId,target) ||
            (episode != null && intelligence.isMissing(profileId,MissingTarget(key)))
        val type = when (finding.kind) {
            WatchFindingKind.NEW_EPISODE -> {
                if (!verified) return null
                when {
                    wasMissing && settings.missingContentAlerts -> NexusNoticeType.PREVIOUSLY_UNAVAILABLE_EPISODE_FOUND
                    settings.newEpisodeAlerts -> NexusNoticeType.NEW_EPISODE_AVAILABLE
                    else -> return null
                }
            }
            WatchFindingKind.NEW_SEASON_ANNOUNCED -> {
                if (!settings.newSeasonAlerts) return null
                NexusNoticeType.NEW_SEASON_ANNOUNCED
            }
            WatchFindingKind.NEW_SEASON_AVAILABLE -> {
                if (!settings.newSeasonAlerts || !verified) return null
                NexusNoticeType.NEW_SEASON_AVAILABLE
            }
            WatchFindingKind.UPCOMING_PREMIERE -> {
                val enabled = if (key.kind == WatchedKind.MOVIE) settings.movieReleaseAlerts else settings.newSeasonAlerts
                if (!enabled || finding.premiereUtcMs == null || finding.premiereUtcMs < nowMs) return null
                NexusNoticeType.UPCOMING_PREMIERE
            }
            WatchFindingKind.MOVIE_STREAMING -> {
                if (!verified) return null
                when {
                    wasMissing && settings.missingContentAlerts -> NexusNoticeType.PREVIOUSLY_UNAVAILABLE_MOVIE_FOUND
                    settings.movieReleaseAlerts -> NexusNoticeType.MOVIE_NOW_STREAMING
                    else -> return null
                }
            }
            WatchFindingKind.SEQUEL_ANNOUNCED -> {
                if (!settings.sequelAlerts || finding.item.sequelTo == null ||
                    (intelligence.stats(profileId,finding.item.sequelTo)?.completions ?: 0) <= 0) return null
                NexusNoticeType.SEQUEL_ANNOUNCED
            }
            WatchFindingKind.PERSONALIZED_MOVIE -> {
                if (!settings.personalizedRecommendations) return null
                if (NexusMovieRecommender.recommend(profileId,listOf(finding.item),intelligence,nowMs).isEmpty()) return null
                NexusNoticeType.PERSONALIZED_RECOMMENDATION
            }
        }
        // No announcement is ever relabeled playable solely on the strength of an air date.
        val status = when (type) {
            NexusNoticeType.NEW_EPISODE_AVAILABLE, NexusNoticeType.NEW_SEASON_AVAILABLE,
            NexusNoticeType.PREVIOUSLY_UNAVAILABLE_EPISODE_FOUND, NexusNoticeType.PREVIOUSLY_UNAVAILABLE_MOVIE_FOUND,
            NexusNoticeType.MOVIE_NOW_STREAMING -> NexusNoticeStatus.VERIFIED_PLAYABLE
            NexusNoticeType.NEW_SEASON_ANNOUNCED, NexusNoticeType.SEQUEL_ANNOUNCED -> NexusNoticeStatus.ANNOUNCED
            NexusNoticeType.UPCOMING_PREMIERE -> NexusNoticeStatus.UPCOMING
            NexusNoticeType.PERSONALIZED_RECOMMENDATION -> NexusNoticeStatus.RECOMMENDED
        }
        if (settings.onlyNotifyWhenPlayable && status != NexusNoticeStatus.VERIFIED_PLAYABLE) return null
        val eventKey = buildString {
            append(key.stableId);append(':');append(type.name)
            episode?.let { append(":S${it.season}E${it.episode}") }
            finding.season?.let { append(":season$it") }
            finding.premiereUtcMs?.let { append(":air$it") }
        }
        // Even with duplicate suppression disabled, unchanged evidence is never reannounced.
        if (eventKey in state.emitted) return null
        val collapse = key.stableId + ":" + (episode?.let { "${it.season}-${it.episode}" } ?: finding.season ?: "movie")
        if (settings.suppressDuplicateNotifications && state.notices.values.any {
            val other = it.key.stableId + ":" + (it.episode?.let { e -> "${e.season}-${e.episode}" } ?: it.season ?: "movie")
            other == collapse && nowMs - it.createdAtMs in 0..3_600_000L && !it.dismissed &&
                it.status == NexusNoticeStatus.VERIFIED_PLAYABLE
        }) return null
        val frequencyBoost = intelligence.stats(profileId,key)?.relevance(nowMs)?.coerceAtMost(30) ?: 0
        val priority = (if (wasMissing && verified) 90 else if (verified) 70 else 25) + frequencyBoost
        val actions = if (status == NexusNoticeStatus.VERIFIED_PLAYABLE)
            setOf(NexusNoticeAction.OPEN_DETAILS,NexusNoticeAction.PLAY_NOW) else setOf(NexusNoticeAction.OPEN_DETAILS)
        val notice = NexusWatchNotice(eventKey,profileId,type,status,finding.item.title,key,episode,finding.season,
            finding.item.artworkId,finding.premiereUtcMs,nowMs,priority,actions)
        state.notices[eventKey] = notice
        state.emitted.add(eventKey)
        while (state.notices.size > maxPerProfile) state.notices.remove(state.notices.keys.first())
        while (state.emitted.size > 8000) state.emitted.remove(state.emitted.first())
        if (wasMissing && verified) {
            intelligence.resolvedMissing(profileId,target)
            if (episode != null) intelligence.resolvedMissing(profileId,MissingTarget(key))
        }
        return notice
    }
    @Synchronized fun unread(profileId: String): Int = state(profileId).notices.values.count { !it.read && !it.dismissed }
    @Synchronized fun history(profileId: String, includeDismissed: Boolean = false): List<NexusWatchNotice> =
        state(profileId).notices.values.asSequence().filter { includeDismissed || !it.dismissed }
            .sortedWith(compareByDescending<NexusWatchNotice> { it.createdAtMs }.thenByDescending { it.priority })
            .toList()
    @Synchronized fun markRead(profileId: String, id: String) = update(profileId,id) { it.copy(read=true) }
    @Synchronized fun markAllRead(profileId: String) {
        val s=state(profileId)
        s.notices.replaceAll { _, item -> item.copy(read=true) }
    }
    @Synchronized fun dismiss(profileId: String,id: String): Boolean {
        val old=state(profileId).notices[id] ?: return false
        if (old.type == NexusNoticeType.PERSONALIZED_RECOMMENDATION && !old.dismissed)
            intelligence.dismissRecommendation(profileId,old.key)
        return update(profileId,id){it.copy(dismissed=true,read=true)}
    }
    @Synchronized fun markNativeDelivered(profileId: String,id: String): Boolean = update(profileId,id){it.copy(nativeDelivered=true)}
    private fun update(profileId: String,id:String, block:(NexusWatchNotice)->NexusWatchNotice):Boolean {
        val s=state(profileId); val item=s.notices[id]?:return false
        s.notices[id]=block(item);return true
    }
    @Synchronized fun clearHistory(profileId:String) { state(profileId).notices.clear() /* preserve idempotency ledger */ }
    @Synchronized fun snapshot(profileId:String):NexusNoticeStoreSnapshot = state(profileId).let {
        NexusNoticeStoreSnapshot(profileId=profileId,notices=it.notices.values.toList(),
            previouslyEmittedIds=it.emitted.toSet(), settings=it.settings)
    }
    @Synchronized fun restore(snapshot:NexusNoticeStoreSnapshot) {
        require(snapshot.schemaVersion==1 && snapshot.notices.size<=maxPerProfile && snapshot.previouslyEmittedIds.size<=8000)
        require(snapshot.notices.all{it.profileId==snapshot.profileId})
        val s=state(snapshot.profileId)
        s.notices.clear();snapshot.notices.forEach { s.notices[it.id]=it }
        s.emitted.clear();s.emitted.addAll(snapshot.previouslyEmittedIds)
        s.settings=snapshot.settings
    }
    /** Reset preference signals only. User history, notification history and explicit ignores remain. */
    @Synchronized fun resetLearnedPreferences(profileId:String) { intelligence.resetPreferences(profileId) }
    @Synchronized fun forgetProfile(profileId:String) { state(profileId);states.remove(profileId);intelligence.forgetProfile(profileId) }
}
