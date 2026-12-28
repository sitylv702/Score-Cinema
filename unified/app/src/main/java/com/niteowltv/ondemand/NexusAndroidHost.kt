package com.niteowltv.ondemand

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Constraints
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import com.niteowltv.nexus.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native host for NEXUS experimental integration. Uses the EXISTING encrypted Store and
 * provider/Trakt clients. Never stores signed stream links, tokens, or raw playback URLs.
 * Actual playback remains owned by the approved CinemaPlayer and its entitlement checks.
 */
class NexusAndroidHost internal constructor(private val e: Engine) {
    private val learning = NexusWatchIntelligence()
    private val center = NexusWatchNotificationCenter(learning)
    private val controls = NexusWatchControlCenter(learning,center)
    private val scheduler = NexusWatchScheduler(learning)
    private val hydrated = mutableSetOf<String>()
    private val seeded = mutableSetOf<String>()
    private val yearRegex = Regex("\\b(18\\d\\d|19\\d\\d|20\\d\\d|21\\d\\d)\\b")
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r,"niteowl-nexus-local").apply{isDaemon=true} }
    private val busy = AtomicBoolean(false)

    private fun profile(id:String) {
        require(e.db.profiles.contains(id)) { "Profile is no longer available." }
        var shouldSeed = false
        synchronized(hydrated) {
            if(id in hydrated) return
            val j=e.db.asProfile(id) { e.db.read("nexus-watch","state")?.second?.let { JSONObject(it) } }
            // A corrupt NEXUS record cannot overwrite any existing viewing history or profile state.
            if(j!=null)runCatching {
                j.optJSONObject("watch")?.let { learning.restore(NexusStateCodec.watch(it)) }
                j.optJSONObject("notices")?.let { center.restore(NexusStateCodec.notices(it)) }
                j.optJSONObject("scheduler")?.let { scheduler.restore(NexusStateCodec.scheduler(it)) }
            }
            hydrated.add(id)
            shouldSeed = seeded.add(id) && learning.snapshot(id).stats.isEmpty()
        }
        if(shouldSeed) seedFromHistory(id)
    }
    private fun extractNames(value: Any?, limit: Int): Set<String> {
        val out = LinkedHashSet<String>()
        when (value) {
            is JSONArray -> for (i in 0 until value.length()) {
                if (out.size >= limit) break
                val elem = value.opt(i)
                val text = when (elem) {
                    is String -> elem
                    is JSONObject -> elem.optString("name")
                    else -> ""
                }.trim()
                if (text.isNotEmpty() && text.length <= 80) out.add(text)
            }
            is String -> for (part in value.split(',', ';')) {
                if (out.size >= limit) break
                val text = part.trim()
                if (text.isNotEmpty() && text.length <= 80) out.add(text)
            }
        }
        return out
    }
    private fun extractYear(row: JSONObject): Int? {
        val direct = row.optInt("year", 0)
        if (direct in 1880..2200) return direct
        for (k in listOf("releaseDate", "releaseInfo")) {
            val m = yearRegex.find(row.optString(k))?.value?.toIntOrNull()
            if (m != null && m in 1880..2200) return m
        }
        return null
    }
    private fun seedFromHistory(profileId: String) {
        runCatching {
            if (!controls.controls(profileId).historyLearningEnabled) return
            if (learning.snapshot(profileId).stats.isNotEmpty()) return
            val candidates = ArrayList<JSONObject>()
            e.db.asProfile(profileId) {
                val indexRaw = e.db.read("ui", "progressIndex")?.second
                if (indexRaw != null) {
                    val keys = runCatching { JSONArray(indexRaw) }.getOrNull()
                    if (keys != null) {
                        for (i in 0 until minOf(keys.length(), 30)) {
                            val k = keys.optString(i)
                            if (k.isBlank()) continue
                            val raw = e.db.read("ui", "progress:$k")?.second ?: continue
                            runCatching { JSONObject(raw) }.getOrNull()?.let(candidates::add)
                        }
                    }
                }
                for (bucketKey in listOf("favorites", "following")) {
                    val raw = e.db.read("ui", bucketKey)?.second ?: continue
                    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: continue
                    for (i in 0 until minOf(arr.length(), 20)) {
                        arr.optJSONObject(i)?.let(candidates::add)
                    }
                }
            }
            var changed = false
            for (row in candidates) {
                val catalog = resolveCatalog(row) ?: continue
                val season = row.optInt("episodeSeason", -1)
                val number = row.optInt("episodeNumber", -1)
                val ep = if (catalog.key.kind == WatchedKind.SERIES && season >= 0 && number >= 0) EpisodePoint(season, number) else null
                val finished = row.optBoolean("finished", false)
                val pos = row.optLong("position", 0L)
                val dur = row.optLong("duration", 0L)
                val kind = when {
                    finished -> WatchSignalKind.COMPLETED
                    pos > 0L -> WatchSignalKind.PROGRESS
                    else -> WatchSignalKind.STARTED
                }
                val pct = if (dur > 0L && pos > 0L) ((pos * 100L) / dur).toInt().coerceIn(0, 100) else if (finished) 100 else null
                val at = row.optLong("at", 0L).takeIf { it > 0L } ?: row.optLong("added", 0L).takeIf { it > 0L } ?: System.currentTimeMillis()
                val sid = ("seed:" + catalog.key.stableId + (ep?.let { ":S${it.season}E${it.episode}" } ?: "") + ":" + kind.name).take(120)
                val signal = WatchSignal(profileId, sid, catalog, kind, at, ep, pct)
                if (controls.ingestHistory(signal)) changed = true
            }
            if (changed) persist(profileId)
        }
    }
    private fun persist(id:String) {
        val data=obj("version" to 1,"watch" to NexusStateCodec.watch(learning.snapshot(id)),
            "notices" to NexusStateCodec.notices(center.snapshot(id)),
            "scheduler" to NexusStateCodec.scheduler(scheduler.snapshot(id)))
        e.db.asProfile(id) { e.db.write("nexus-watch","state",data.toString()) }
    }
    private fun resolveCatalog(row:JSONObject): CatalogTitle? {
        val raw=row.optString("playId").takeIf { it.matches(Regex("tt[0-9]+")) }
            ?:row.optString("imdbId").takeIf { it.matches(Regex("tt[0-9]+")) }
            ?:row.optString("id").takeIf { it.matches(Regex("tt[0-9]+")) }
            ?:row.optString("id").takeIf { it.matches(Regex("trakt:[0-9]+")) }
            ?:row.optString("id").takeIf { it.matches(Regex("[A-Za-z0-9_.:-]{1,96}")) }
            ?:return null
        val catalog=when { raw.startsWith("tt")->"imdb";raw.startsWith("trakt:")->"trakt";else->row.optString("owner","catalog").take(32).ifEmpty{"catalog"} }
        val id=raw.removePrefix("trakt:")
        val kind=if(row.optString("type")=="series")WatchedKind.SERIES else WatchedKind.MOVIE
        val title=row.optString("name").trim().take(200).ifBlank{return null}
        val genres=extractNames(row.opt("genres"), 20)
        val actors=(extractNames(row.opt("actors"), 20) + extractNames(row.opt("cast"), 20)).take(20).toSet()
        val directors=(extractNames(row.opt("directors"), 10) + extractNames(row.opt("director"), 10)).take(10).toSet()
        val art=if(catalog=="imdb"&&id.matches(Regex("tt[0-9]+"))) id else null
        return runCatching {
            CatalogTitle(WatchKey(kind,catalog,id),title,extractYear(row),genres,actors,directors,artworkId=art)
        }.getOrNull()
    }
    /** Playback samples are emitted on an executor; no DB writes or metadata requests on UI. */
    fun recordPlayback(profileId:String, item:JSONObject, session:String, percent:Int, completed:Boolean, started:Boolean=false) {
        if(!NexusMasterGate.isOperational(e.ctx))return
        val row=JSONObject(item.toString())
        io.execute { runCatching {
            if(!NexusMasterGate.isOperational(e.ctx))return@runCatching
            profile(profileId)
            val catalog=resolveCatalog(row)?:return@runCatching
            val episode=if(catalog.key.kind==WatchedKind.SERIES) {
                val season=row.optInt("episodeSeason",-1);val number=row.optInt("episodeNumber",-1)
                if(season>=0&&number>=0)EpisodePoint(season,number) else null
            }else null
            val action=if(completed)WatchSignalKind.COMPLETED else if(started)WatchSignalKind.STARTED else WatchSignalKind.PROGRESS
            val step=if(completed)"end" else if(started)"start" else "p${percent.coerceIn(0,100)/10}"
            val signal=WatchSignal(profileId,("nexus:"+session+":"+step).take(120),catalog,action,
                System.currentTimeMillis(),episode,percent.coerceIn(0,100))
            if(controls.ingestHistory(signal)) persist(profileId)
        } }
    }
    fun missingContent(profileId:String, item:JSONObject) {
        if(!NexusMasterGate.isOperational(e.ctx))return
        val row=JSONObject(item.toString());io.execute { runCatching {
            if(!NexusMasterGate.isOperational(e.ctx))return@runCatching
            profile(profileId);val catalog=resolveCatalog(row)?:return@runCatching
            val season=row.optInt("episodeSeason",-1);val number=row.optInt("episodeNumber",-1)
            val ep=if(catalog.key.kind==WatchedKind.SERIES&&season>=0&&number>=0)EpisodePoint(season,number)else null
            val signal=WatchSignal(profileId,"missing:"+UUID.randomUUID().toString(),catalog,
                WatchSignalKind.REQUESTED_UNAVAILABLE,System.currentTimeMillis(),ep)
            if(controls.ingestHistory(signal)) persist(profileId)
        } }
    }
    fun execute(profileId:String,op:String,a:JSONObject):Any {
        check(NexusMasterGate.isOnDemandVisible() && !com.niteowltv.player.LiveVisibility.active){"On Demand is closed"}
        profile(profileId)
        val result:Any=when(op) {
            "nexusMaster" -> {
                val enabled=NexusMasterGate.setEnabled(e.ctx,a.getBoolean("enabled"))
                if(enabled)ensureSchedule()
                obj("enabled" to enabled)
            }
            "nexusStatus" -> {
                val nowMs=System.currentTimeMillis()
                val snap=learning.snapshot(profileId)
                val gScores=mutableMapOf<String,Int>()
                for(st in snap.stats.values){
                    val w=st.relevance(nowMs)
                    if(w<=0) continue
                    for(g in st.title.genres){val clean=g.trim();if(clean.isNotEmpty())gScores[clean]=(gScores[clean]?:0)+w}
                }
                obj("masterEnabled" to NexusMasterGate.isEnabled(e.ctx),
                    "onDemandActive" to NexusMasterGate.isOnDemandVisible(),
                    "liveTvProtection" to com.niteowltv.player.LiveVisibility.active,
                    "settings" to NexusStateCodec.settingsForUi(controls.controls(profileId)),
                    "unread" to controls.unread(profileId),
                    "learnedCount" to snap.stats.size,
                    "missingCount" to snap.missingRequests.size,
                    "topGenres" to JSONArray(gScores.entries.sortedByDescending{it.value}.take(6).map{it.key}),
                    "monitored" to JSONArray(controls.monitoredShows(profileId,nowMs).take(100).map{obj(
                        "name" to it.title.title,"id" to it.title.key.id,"catalog" to it.title.key.catalog,
                        "relevance" to it.relevance(nowMs))}),
                    "nativeAllowed" to nativeAllowed())
            }
            "nexusNotices" -> NexusStateCodec.noticeList(controls.notificationHistory(profileId))
            "nexusToggle" -> {
                val choice=NexusWatchToggle.valueOf(a.getString("name"))
                controls.toggle(profileId,choice,a.getBoolean("enabled"))
                if(choice==NexusWatchToggle.NATIVE_NOTIFICATIONS && a.getBoolean("enabled")) ensureSchedule()
                persist(profileId);NexusStateCodec.settingsForUi(controls.controls(profileId))
            }
            "nexusQuiet" -> {
                controls.setQuietHours(profileId,NexusQuietHours(a.getInt("start"),a.getInt("end"),a.getBoolean("enabled")))
                persist(profileId);true
            }
            "nexusFrequency" -> {
                controls.setFrequency(profileId,NexusNotificationFrequency.valueOf(a.getString("frequency")))
                persist(profileId);true
            }
            "nexusMonitored" -> {
                val k=WatchKey(WatchedKind.SERIES,a.getString("catalog"),a.getString("id"))
                controls.setMonitored(profileId,k,a.getBoolean("enabled"));persist(profileId);true
            }
            "nexusMarkRead" -> controls.markRead(profileId,a.getString("id")).also{persist(profileId)}
            "nexusMarkAll" -> {controls.markAllRead(profileId);persist(profileId);true}
            "nexusDismiss" -> controls.dismiss(profileId,a.getString("id")).also{persist(profileId)}
            "nexusClear" -> {controls.clearHistory(profileId);persist(profileId);true}
            "nexusReset" -> {require(a.optString("confirm")=="RESET LEARNING");synchronized(hydrated){seeded.add(profileId)};controls.resetLearnedPreferences(profileId);persist(profileId);true}
            "nexusNoticeRoute" -> {
                val nav=controls.tap(profileId,a.getString("id"),
                    if(a.optBoolean("playNow"))NexusNoticeAction.PLAY_NOW else NexusNoticeAction.OPEN_DETAILS)
                obj("kind" to nav.kind.name,"item" to nav.key?.let{k->obj("type" to if(k.kind==WatchedKind.SERIES)"series" else "movie",
                    "id" to k.id,"playId" to if(k.catalog=="imdb")k.id else "","owner" to k.catalog,
                    "name" to controls.notificationHistory(profileId).firstOrNull{it.id==a.optString("id")}?.title)},
                    "episodeSeason" to nav.episode?.season,"episodeNumber" to nav.episode?.episode)
            }
            else -> error("Unsupported NEXUS action.")
        }
        return result
    }
    fun ensureSchedule(){
        if(!NexusMasterGate.mayRun(e.ctx,e.playing)){
            NexusMasterGate.pauseBackgroundWork(e.ctx)
            return
        }
        val request=OneTimeWorkRequestBuilder<NexusWatchWorker>().setInitialDelay(12,TimeUnit.SECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(e.ctx).enqueueUniqueWork(NexusMasterGate.WORK_NAME,ExistingWorkPolicy.KEEP,request)
        if(!NexusMasterGate.mayRun(e.ctx,e.playing))NexusMasterGate.pauseBackgroundWork(e.ctx)
    }
    private fun nativeAllowed():Boolean = Build.VERSION.SDK_INT<33 ||
        e.ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED

    /** Monitors verified Trakt calendar metadata. Air date alone is NOT proof of playability. */
    suspend fun monitor():Int=withContext(Dispatchers.IO) {
        if(!busy.compareAndSet(false,true))return@withContext 0
        try {
            if(!NexusMasterGate.mayRun(e.ctx,e.playing))return@withContext 0
            var total=0
            for(id in e.db.profiles.ids().take(6)) {
                if(!NexusMasterGate.mayRun(e.ctx,e.playing))return@withContext total
                if(!e.db.profiles.contains(id))continue
                profile(id)
                if(!controls.controls(id).watchIntelligenceEnabled)continue
                e.db.asProfile(id) {
                    val now=System.currentTimeMillis()
                    val opts=controls.controls(id)
                    val manager=e.ctx.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    val batteryRestricted=manager?.isPowerSaveMode == true
                    val jobs=scheduler.plan(id,now,NexusWatchWorkerState(
                        connected=true, playbackBuffering=false, playbackActive=e.playing,
                        batterySaver=batteryRestricted,appForeground=false),opts)
                        .filter{it.kind==NexusWatchJobKind.EPISODE_AND_SEASON_STATUS}
                    if(jobs.isEmpty())return@asProfile
                    for(job in jobs)scheduler.started(job,now)
                    val today=LocalDate.now(ZoneId.of("America/Los_Angeles"))
                    // Optional Trakt is preferred; without it, reuse the existing TVmaze
                    // provider's US schedule. Neither feed confers playback permission.
                    val status=runCatching{e.trakt.status()}.getOrNull()
                    if(!NexusMasterGate.mayRun(e.ctx,e.playing))return@asProfile
                    val loaded=runCatching {
                        if(status?.optBoolean("connected")==true){
                            e.trakt.calendarRefresh(obj("day" to today.toString(),"days" to 14))
                        }else{
                            // One cached/public schedule page per cycle. The approved
                            // calendar module already handles source rate limits and cache.
                            e.calendar.page(obj("source" to "maze","day" to today.toString(),"page" to 1))
                        }
                    }
                    if(!NexusMasterGate.mayRun(e.ctx,e.playing)){
                        for(job in jobs)scheduler.finished(job,now,false)
                        return@asProfile
                    }
                    val info=loaded.getOrNull()
                    if(info==null){for(job in jobs)scheduler.finished(job,now,false);persist(id);return@asProfile}
                    val monitored=controls.monitoredShows(id,now).map{it.title.key}.toSet()
                    val existingUpcoming=controls.notificationHistory(id,includeDismissed=true)
                        .filter{it.type==NexusNoticeType.UPCOMING_PREMIERE}
                        .map{it.key.stableId+":"+(it.episode?.let{"S${it.season}E${it.episode}"}?:"")}
                        .toMutableSet()
                    for(row in arrayObjects(info.optJSONArray("items")).take(180)){
                        if(!NexusMasterGate.mayRun(e.ctx,e.playing))break
                        val meta=row.optJSONObject("item")?:continue
                        val catalog=resolveCatalog(meta)?:continue
                        if(catalog.key.kind!=WatchedKind.SERIES || catalog.key !in monitored || learning.ignored(id,catalog.key))continue
                        val aired=row.optLong("at",0L)
                        val season=row.optInt("season",-1);val episode=row.optInt("number",-1)
                        if(aired<=now || aired<=0L || season<0 || episode<0)continue
                        val dedupeKey=catalog.key.stableId+":S${season}E${episode}"
                        if(dedupeKey in existingUpcoming) continue
                        val finding=NexusWatchFinding(WatchFindingKind.UPCOMING_PREMIERE,catalog,now,true,
                            EpisodePoint(season,episode),season,aired,evidenceRevision=row.optString("eventId"))
                        if(center.ingest(id,finding,now)!=null){existingUpcoming.add(dedupeKey);total++}
                    }
                    for(job in jobs)scheduler.finished(job,now,true)
                    persist(id)
                }
                // System alerts are optional; in-app history is the reliable fallback.
                for(n in controls.notificationHistory(id).filter{!it.nativeDelivered}.take(20)) {
                    if(!NexusMasterGate.mayRun(e.ctx,e.playing))return@withContext total
                    val policy=NexusSystemNoticePolicy.plan(n,controls.controls(id),System.currentTimeMillis(),e.playing,nativeAllowed(),false)
                    if(policy.deliverSystemNow && nativeNotify(n)){
                        center.markNativeDelivered(id,n.id);persist(id)
                    }
                }
            }
            total
        } finally { busy.set(false) }
    }
    private fun nativeNotify(n:NexusWatchNotice):Boolean=runCatching {
        if(!nativeAllowed())return false
        val manager=e.ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel="niteowl_nexus"
        if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel(channel,"Score Cinema NEXUS updates",NotificationManager.IMPORTANCE_LOW))
        val intent=Intent(e.ctx,Class.forName("com.niteowltv.ondemand.MainActivity"))
            .putExtra("nexus_notice_id",n.id).putExtra("nexus_profile",n.profileId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending=PendingIntent.getActivity(e.ctx,n.id.hashCode(),intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder=if(Build.VERSION.SDK_INT>=26)Notification.Builder(e.ctx,channel) else Notification.Builder(e.ctx)
        val notice=builder.setSmallIcon(com.niteowltv.ondemand.R.drawable.owl_icon)
            .setContentTitle("Score Cinema · "+n.title.take(80)).setContentText(n.type.name.replace('_',' ').lowercase().replaceFirstChar{it.uppercase()})
            .setAutoCancel(true).setContentIntent(pending).build()
        manager.notify(n.id.hashCode(),notice)
        true
    }.getOrDefault(false)
    fun takeIntentNotice(profileId:String,noticeId:String?):JSONObject? {
        if(noticeId.isNullOrBlank())return null
        profile(profileId)
        val note=controls.notificationHistory(profileId).firstOrNull{it.id==noticeId}?:return null
        controls.markRead(profileId,noticeId);persist(profileId)
        return obj("id" to note.id,"name" to note.title,"item" to obj("id" to note.key.id,
            "playId" to if(note.key.catalog=="imdb")note.key.id else "","type" to if(note.key.kind==WatchedKind.SERIES)"series" else "movie",
            "owner" to note.key.catalog,"name" to note.title))
    }
}

/** Uses WorkManager's existing dependency; Android may defer work during Doze or battery saving. */
class NexusWatchWorker(app:Context, params:WorkerParameters):CoroutineWorker(app,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO) {
        // A background-launched process has zero On Demand screen owners. Do not initialize Engine.
        if(!NexusMasterGate.mayRun(applicationContext,false))return@withContext Result.success()
        runCatching { Engine.get(applicationContext).nexus.monitor() }
            .fold(onSuccess={Result.success()},onFailure={if(NexusMasterGate.mayRun(applicationContext,false))Result.retry() else Result.success()})
    }
}
