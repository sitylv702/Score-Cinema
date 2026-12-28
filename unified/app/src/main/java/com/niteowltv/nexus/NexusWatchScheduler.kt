package com.niteowltv.nexus

/**
 * The Android host runs these bounded tasks using ONE unique WorkManager worker per profile,
 * and provides its licensed metadata/Trakt/discovery clients. This planner itself never fetches.
 */
enum class NexusWatchJobKind { EPISODE_AND_SEASON_STATUS, MISSING_CONTENT, MOVIE_DISCOVERY }
data class NexusWatchJob(val profileId: String, val key: String, val kind: NexusWatchJobKind, val priority: Int)
data class NexusWatchJobState(val lastAttemptMs: Long, val failures: Int, val nextAllowedAtMs: Long)
data class NexusWatchWorkerState(
    val connected: Boolean,
    val playbackBuffering: Boolean,
    val playbackActive: Boolean,
    val batterySaver: Boolean,
    val appForeground: Boolean
)
data class NexusWatchSchedulerSnapshot(val schemaVersion: Int = 1, val profileId: String, val jobs: Map<String,NexusWatchJobState>)

class NexusWatchScheduler(
    private val intelligence: NexusWatchIntelligence,
    private val maxPerCycle: Int = 8,
    private val maxProfiles: Int = 12
) {
    init { require(maxPerCycle in 1..24 && maxProfiles in 1..30) }
    private val perProfile = mutableMapOf<String, LinkedHashMap<String,NexusWatchJobState>>()
    private fun states(profileId:String):LinkedHashMap<String,NexusWatchJobState> {
        require(profileId.matches(Regex("[A-Za-z0-9_.-]{1,64}")))
        return perProfile[profileId] ?: run {
            require(perProfile.size < maxProfiles) { "profile limit reached" }
            LinkedHashMap<String,NexusWatchJobState>().also { perProfile[profileId]=it }
        }
    }
    private fun interval(kind:NexusWatchJobKind):Long = when(kind) {
        NexusWatchJobKind.EPISODE_AND_SEASON_STATUS -> 6L*60*60_000
        NexusWatchJobKind.MISSING_CONTENT -> 2L*60*60_000
        NexusWatchJobKind.MOVIE_DISCOVERY -> 24L*60*60_000
    }
    private fun key(kind:NexusWatchJobKind,target:String) = "${kind.name}:$target"
    /** Run due work after missed OS schedules, but never while actively buffering or low battery. */
    @Synchronized fun plan(profileId:String,nowMs:Long,device:NexusWatchWorkerState,settings:NexusWatchSettings):List<NexusWatchJob> {
        require(nowMs >= 0)
        if (!settings.watchIntelligenceEnabled || !device.connected || device.playbackBuffering || device.batterySaver) return emptyList()
        // User wanted no playback lag; deferred work is retried on a later allowed worker execution.
        if (device.playbackActive) return emptyList()
        val candidate = ArrayList<NexusWatchJob>()
        intelligence.requestedMissing(profileId).forEach { target ->
            candidate.add(NexusWatchJob(profileId,key(NexusWatchJobKind.MISSING_CONTENT,target.stableId),NexusWatchJobKind.MISSING_CONTENT,200))
        }
        intelligence.monitoredSeries(profileId,nowMs).forEach { series ->
            candidate.add(NexusWatchJob(profileId,key(NexusWatchJobKind.EPISODE_AND_SEASON_STATUS,series.title.key.stableId),
                NexusWatchJobKind.EPISODE_AND_SEASON_STATUS,series.relevance(nowMs).coerceAtMost(100)))
        }
        if (settings.movieReleaseAlerts || settings.sequelAlerts || settings.personalizedRecommendations) {
            candidate.add(NexusWatchJob(profileId,key(NexusWatchJobKind.MOVIE_DISCOVERY,"relevant"),NexusWatchJobKind.MOVIE_DISCOVERY,1))
        }
        val journal = states(profileId)
        val due = candidate.distinctBy {it.key}.filter { job ->
            val record=journal[job.key]
            record==null || nowMs < record.lastAttemptMs || nowMs >= record.nextAllowedAtMs
        }.sortedWith(compareByDescending<NexusWatchJob>{it.priority}
            .thenBy{journal[it.key]?.lastAttemptMs ?: -1}
            .thenBy{it.key})
        // A large backlog of missing episodes must not starve returning series or movie checks.
        val chosen=LinkedHashMap<String,NexusWatchJob>()
        val missingBudget=maxOf(1,maxPerCycle/2)
        due.filter{it.kind==NexusWatchJobKind.MISSING_CONTENT}.take(missingBudget)
            .forEach{chosen[it.key]=it}
        if (chosen.size<maxPerCycle) due.firstOrNull{it.kind==NexusWatchJobKind.EPISODE_AND_SEASON_STATUS}
            ?.let{chosen[it.key]=it}
        if (chosen.size<maxPerCycle) due.firstOrNull{it.kind==NexusWatchJobKind.MOVIE_DISCOVERY}
            ?.let{chosen[it.key]=it}
        for (job in due) {
            if (chosen.size>=maxPerCycle) break
            chosen.putIfAbsent(job.key,job)
        }
        return chosen.values.toList()
    }
    /** Called once when Android claims the work; never claim a task you won't execute. */
    @Synchronized fun started(job:NexusWatchJob,nowMs:Long) {
        require(nowMs>=0)
        val journal=states(job.profileId)
        val prior=journal[job.key]
        val base=interval(job.kind)
        journal[job.key]=NexusWatchJobState(nowMs,prior?.failures?:0,nowMs+base)
        while(journal.size>3000)journal.remove(journal.keys.first())
    }
    /** Bounded exponential retry intervals; the OS is allowed to delay execution further. */
    @Synchronized fun finished(job:NexusWatchJob,nowMs:Long,success:Boolean) {
        require(nowMs>=0)
        val journal=states(job.profileId)
        val prior=journal[job.key]?:return
        val count=if(success)0 else (prior.failures+1).coerceAtMost(4)
        val interval=(interval(job.kind)*(1L shl count)).coerceAtMost(48L*60*60_000)
        journal[job.key]=prior.copy(failures=count,nextAllowedAtMs=maxOf(prior.lastAttemptMs,nowMs)+interval)
    }
    @Synchronized fun snapshot(profileId:String):NexusWatchSchedulerSnapshot =
        NexusWatchSchedulerSnapshot(profileId=profileId,jobs=states(profileId).toMap())
    @Synchronized fun restore(snapshot:NexusWatchSchedulerSnapshot) {
        require(snapshot.schemaVersion==1 && snapshot.jobs.size<=3000)
        require(snapshot.profileId.matches(Regex("[A-Za-z0-9_.-]{1,64}")))
        require(snapshot.jobs.values.all{it.lastAttemptMs>=0&&it.failures in 0..4&&it.nextAllowedAtMs>=it.lastAttemptMs})
        perProfile[snapshot.profileId]=LinkedHashMap(snapshot.jobs)
    }
    @Synchronized fun clearProfile(profileId:String) { perProfile.remove(profileId) }
}
