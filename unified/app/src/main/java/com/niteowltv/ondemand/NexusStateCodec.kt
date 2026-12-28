package com.niteowltv.ondemand

import com.niteowltv.nexus.*
import org.json.JSONArray
import org.json.JSONObject

/** Versioned JSON snapshots; Store encrypts them with the app's existing Android Keystore key. */
internal object NexusStateCodec {
    private fun strings(v: Collection<String>): JSONArray = JSONArray(v.toList())
    private fun values(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optString(it)?.takeIf(String::isNotBlank) }
    private fun key(k: WatchKey) = obj("kind" to k.kind.name,"catalog" to k.catalog,"id" to k.id)
    private fun key(j: JSONObject): WatchKey = WatchKey(WatchedKind.valueOf(j.getString("kind")),j.getString("catalog"),j.getString("id"))
    private fun point(x: EpisodePoint) = obj("season" to x.season,"episode" to x.episode)
    private fun point(j: JSONObject): EpisodePoint = EpisodePoint(j.getInt("season"),j.getInt("episode"))
    private fun item(x: CatalogTitle) = obj("key" to key(x.key),"title" to x.title,"year" to x.year,
        "genres" to strings(x.genres),"actors" to strings(x.actors),"directors" to strings(x.directors),
        "artwork" to x.artworkId,"sequel" to x.sequelTo?.let(::key))
    private fun item(j: JSONObject): CatalogTitle = CatalogTitle(key(j.getJSONObject("key")),j.getString("title"),
        j.optInt("year").takeIf { it > 0 },values(j.optJSONArray("genres")).toSet(),
        values(j.optJSONArray("actors")).toSet(),values(j.optJSONArray("directors")).toSet(),
        j.optJSONObject("sequel")?.let(::key),j.optString("artwork").takeIf(String::isNotBlank))

    fun watch(s: WatchProfileSnapshot): JSONObject = obj("version" to 1,"profile" to s.profileId,
        "stats" to JSONArray(s.stats.values.map { st -> obj("item" to item(st.title),"starts" to st.starts,
            "completed" to st.completions,"abandoned" to st.abandons,"missing" to st.requestedMissing,
            "last" to st.lastViewedAtMs,"watched" to JSONArray(st.watchedEpisodes.map(::point)),
            "seasons" to JSONArray(st.completedSeasons.toList()),"progress" to st.lastProgressPercent) }),
        "ignored" to JSONArray(s.ignoredShows.map(::key)),
        "missing" to JSONArray(s.missingRequests.map { obj("key" to key(it.key),"episode" to it.episode?.let(::point)) }),
        "dismissed" to JSONArray(s.dismissedRecommendationCounts.map { (k,c) -> obj("key" to key(k),"count" to c) }),
        "processed" to strings(s.processedSignalIds))
    fun watch(j: JSONObject): WatchProfileSnapshot {
        require(j.getInt("version") == 1)
        val profile = j.getString("profile")
        val entries = arrayObjects(j.optJSONArray("stats")).take(1800).map { st ->
            val title = item(st.getJSONObject("item"))
            title.key to WatchStats(title,st.optInt("starts"),st.optInt("completed"),st.optInt("abandoned"),
                st.optInt("missing"),st.optLong("last"),
                arrayObjects(st.optJSONArray("watched")).map(::point).takeLast(2048).toSet(),
                (0 until (st.optJSONArray("seasons")?.length() ?: 0)).map { st.getJSONArray("seasons").getInt(it) }.toSet(),
                st.optInt("progress").takeIf { st.has("progress") && !st.isNull("progress") })
        }.toMap()
        return WatchProfileSnapshot(profileId=profile,stats=entries,
            ignoredShows=arrayObjects(j.optJSONArray("ignored")).map(::key).toSet(),
            missingRequests=arrayObjects(j.optJSONArray("missing")).map { v -> MissingTarget(key(v.getJSONObject("key")),v.optJSONObject("episode")?.let(::point)) }.toSet(),
            dismissedRecommendationCounts=arrayObjects(j.optJSONArray("dismissed")).associate { key(it.getJSONObject("key")) to it.getInt("count") },
            processedSignalIds=values(j.optJSONArray("processed")).toSet())
    }
    private fun settings(x: NexusWatchSettings) = obj("enabled" to x.watchIntelligenceEnabled,"learn" to x.historyLearningEnabled,
        "episode" to x.newEpisodeAlerts,"season" to x.newSeasonAlerts,"movie" to x.movieReleaseAlerts,
        "missing" to x.missingContentAlerts,"sequel" to x.sequelAlerts,"recommend" to x.personalizedRecommendations,
        "playable" to x.onlyNotifyWhenPlayable,"dedupe" to x.suppressDuplicateNotifications,
        "dnd" to x.doNotDisturbDuringPlayback,"native" to x.nativeNotificationsEnabled,
        "quiet" to obj("start" to x.quietHours.startMinute,"end" to x.quietHours.endMinute,"enabled" to x.quietHours.enabled),
        "frequency" to x.frequency.name)
    private fun settings(j: JSONObject): NexusWatchSettings {
        val q=j.optJSONObject("quiet") ?: JSONObject()
        return NexusWatchSettings(j.optBoolean("enabled",true),j.optBoolean("learn",true),
            j.optBoolean("episode",true),j.optBoolean("season",true),j.optBoolean("movie",true),
            j.optBoolean("missing",true),j.optBoolean("sequel",true),j.optBoolean("recommend",true),
            j.optBoolean("playable"),j.optBoolean("dedupe",true),j.optBoolean("dnd",true),
            NexusQuietHours(q.optInt("start",1320),q.optInt("end",420),q.optBoolean("enabled")),
            NexusNotificationFrequency.valueOf(j.optString("frequency","IMMEDIATE")),j.optBoolean("native",true))
    }
    fun notices(s: NexusNoticeStoreSnapshot): JSONObject = obj("version" to 1,"profile" to s.profileId,
        "settings" to settings(s.settings),"seen" to strings(s.previouslyEmittedIds),
        "items" to JSONArray(s.notices.map { n -> obj("id" to n.id,"profile" to n.profileId,
            "type" to n.type.name,"status" to n.status.name,"title" to n.title,"key" to key(n.key),
            "episode" to n.episode?.let(::point),"season" to n.season,"artwork" to n.artworkId,
            "release" to n.releaseAtUtcMs,"created" to n.createdAtMs,"priority" to n.priority,
            "actions" to strings(n.actions.map { it.name }),"read" to n.read,"dismissed" to n.dismissed,
            "native" to n.nativeDelivered) }))
    fun notices(j: JSONObject): NexusNoticeStoreSnapshot {
        require(j.getInt("version")==1)
        return NexusNoticeStoreSnapshot(profileId=j.getString("profile"),
            notices=arrayObjects(j.optJSONArray("items")).take(250).map { n -> NexusWatchNotice(
                n.getString("id"),n.getString("profile"),NexusNoticeType.valueOf(n.getString("type")),
                NexusNoticeStatus.valueOf(n.getString("status")),n.getString("title"),key(n.getJSONObject("key")),
                n.optJSONObject("episode")?.let(::point),n.optInt("season").takeIf{!n.isNull("season")&&n.has("season")},
                n.optString("artwork").takeIf(String::isNotBlank),n.optLong("release").takeIf{n.has("release")&&!n.isNull("release")},
                n.optLong("created"),n.optInt("priority"),values(n.optJSONArray("actions")).map(NexusNoticeAction::valueOf).toSet(),
                n.optBoolean("read"),n.optBoolean("dismissed"),n.optBoolean("native")) },
            previouslyEmittedIds=values(j.optJSONArray("seen")).takeLast(8000).toSet(),
            settings=settings(j.getJSONObject("settings")))
    }
    fun scheduler(s:NexusWatchSchedulerSnapshot):JSONObject=obj("version" to 1,"profile" to s.profileId,
        "jobs" to JSONArray(s.jobs.map { (k,v)->obj("key" to k,"last" to v.lastAttemptMs,"failures" to v.failures,"due" to v.nextAllowedAtMs) }))
    fun scheduler(j:JSONObject):NexusWatchSchedulerSnapshot {
        require(j.getInt("version")==1)
        return NexusWatchSchedulerSnapshot(profileId=j.getString("profile"),jobs=arrayObjects(j.optJSONArray("jobs")).take(3000)
            .associate { it.getString("key") to NexusWatchJobState(it.getLong("last"),it.getInt("failures"),it.getLong("due")) })
    }
    fun noticeList(rows:List<NexusWatchNotice>):JSONArray=JSONArray(rows.map { n ->obj("id" to n.id,"title" to n.title,
        "type" to n.type.name,"status" to n.status.name,"created" to n.createdAtMs,"releaseAt" to n.releaseAtUtcMs,
        "season" to n.season,"episode" to n.episode?.episode,"episodeSeason" to n.episode?.season,
        "catalog" to n.key.catalog,"contentId" to n.key.id,"kind" to n.key.kind.name,
        "artwork" to n.artworkId,"read" to n.read,"dismissed" to n.dismissed,"playNow" to (NexusNoticeAction.PLAY_NOW in n.actions)) })
    fun settingsForUi(x:NexusWatchSettings):JSONObject=settings(x)
}
