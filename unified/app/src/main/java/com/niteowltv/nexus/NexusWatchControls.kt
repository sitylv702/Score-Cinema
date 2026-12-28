package com.niteowltv.nexus

/** All requested controls have an executable domain action; Android renders them in its existing settings UI. */
enum class NexusWatchToggle {
    WATCH_INTELLIGENCE, LEARN_VIEWING_HISTORY, NEW_EPISODES, NEW_SEASONS, MOVIE_RELEASES,
    MISSING_CONTENT, SEQUELS, PERSONALIZED_RECOMMENDATIONS, ONLY_WHEN_PLAYABLE,
    SUPPRESS_DUPLICATES, DND_DURING_PLAYBACK, NATIVE_NOTIFICATIONS
}

enum class NexusWatchNavigationKind { NONE, OPEN_DETAILS, REVERIFY_AND_PLAY }

data class NexusWatchNavigation(
    val kind: NexusWatchNavigationKind,
    val key: WatchKey? = null,
    val episode: EpisodePoint? = null,
    val profileId: String? = null
)

/** A navigation plan never contains a raw media URL or grants playback entitlement. */
class NexusWatchControlCenter(
    private val learning: NexusWatchIntelligence,
    private val notices: NexusWatchNotificationCenter
) {
    fun controls(profileId: String): NexusWatchSettings = notices.settings(profileId)
    fun toggle(profileId: String, name: NexusWatchToggle, value: Boolean): NexusWatchSettings {
        val old=notices.settings(profileId)
        val newer=when(name) {
            NexusWatchToggle.WATCH_INTELLIGENCE -> old.copy(watchIntelligenceEnabled=value)
            NexusWatchToggle.LEARN_VIEWING_HISTORY -> old.copy(historyLearningEnabled=value)
            NexusWatchToggle.NEW_EPISODES -> old.copy(newEpisodeAlerts=value)
            NexusWatchToggle.NEW_SEASONS -> old.copy(newSeasonAlerts=value)
            NexusWatchToggle.MOVIE_RELEASES -> old.copy(movieReleaseAlerts=value)
            NexusWatchToggle.MISSING_CONTENT -> old.copy(missingContentAlerts=value)
            NexusWatchToggle.SEQUELS -> old.copy(sequelAlerts=value)
            NexusWatchToggle.PERSONALIZED_RECOMMENDATIONS -> old.copy(personalizedRecommendations=value)
            NexusWatchToggle.ONLY_WHEN_PLAYABLE -> old.copy(onlyNotifyWhenPlayable=value)
            NexusWatchToggle.SUPPRESS_DUPLICATES -> old.copy(suppressDuplicateNotifications=value)
            NexusWatchToggle.DND_DURING_PLAYBACK -> old.copy(doNotDisturbDuringPlayback=value)
            NexusWatchToggle.NATIVE_NOTIFICATIONS -> old.copy(nativeNotificationsEnabled=value)
        }
        notices.setSettings(profileId,newer)
        return newer
    }
    fun setQuietHours(profileId:String,hours:NexusQuietHours) {
        notices.setSettings(profileId,notices.settings(profileId).copy(quietHours=hours))
    }
    fun setFrequency(profileId:String,frequency:NexusNotificationFrequency) {
        notices.setSettings(profileId,notices.settings(profileId).copy(frequency=frequency))
    }
    fun ingestHistory(event:WatchSignal):Boolean {
        val options=notices.settings(event.profileId)
        return options.watchIntelligenceEnabled && learning.observe(event,options.historyLearningEnabled)
    }
    fun monitoredShows(profileId:String,nowMs:Long):List<WatchStats> = learning.monitoredSeries(profileId,nowMs)
    fun setMonitored(profileId:String,series:WatchKey,enabled:Boolean) = learning.setMonitoring(profileId,series,enabled)
    fun notificationHistory(profileId:String,includeDismissed:Boolean=false):List<NexusWatchNotice> = notices.history(profileId,includeDismissed)
    fun markRead(profileId:String,id:String):Boolean = notices.markRead(profileId,id)
    fun markAllRead(profileId:String) = notices.markAllRead(profileId)
    fun dismiss(profileId:String,id:String):Boolean = notices.dismiss(profileId,id)
    fun clearHistory(profileId:String) = notices.clearHistory(profileId)
    fun resetLearnedPreferences(profileId:String) = notices.resetLearnedPreferences(profileId)
    fun unread(profileId:String):Int = notices.unread(profileId)
    /** Clicking Play Now must return to the app's current entitlement/content verification path. */
    fun tap(profileId:String,id:String,action:NexusNoticeAction):NexusWatchNavigation {
        val notice=notices.history(profileId).firstOrNull{it.id==id} ?: return NexusWatchNavigation(NexusWatchNavigationKind.NONE)
        if (action !in notice.actions) return NexusWatchNavigation(NexusWatchNavigationKind.NONE)
        return when(action) {
            NexusNoticeAction.OPEN_DETAILS -> NexusWatchNavigation(NexusWatchNavigationKind.OPEN_DETAILS,notice.key,notice.episode,profileId)
            NexusNoticeAction.PLAY_NOW -> NexusWatchNavigation(NexusWatchNavigationKind.REVERIFY_AND_PLAY,notice.key,notice.episode,profileId)
        }
    }
}
