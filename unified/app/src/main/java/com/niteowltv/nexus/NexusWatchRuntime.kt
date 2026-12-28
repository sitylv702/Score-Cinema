package com.niteowltv.nexus

import java.util.concurrent.CancellationException

/** Implemented by the approved Android app using its existing authorized metadata clients. */
interface NexusWatchMetadataAdapter {
    /** Max is a hard per-job cap. No title guesses, fabricated premieres or availability flags. */
    suspend fun check(job:NexusWatchJob,maxResults:Int):List<NexusWatchFinding>
}
/** External source must confirm the exact identity and current access; not the release date. */
interface NexusWatchAvailabilityAdapter {
    suspend fun verify(finding:NexusWatchFinding):NexusPlaybackProof?
}
/** Native Android adapter, no cross-device dependence; in-app center works even when denied. */
interface NexusWatchSystemNotifier {
    val permitted:Boolean
    suspend fun post(notice:NexusWatchNotice):Boolean
}

data class NexusWatchRunReport(
    val jobsChecked:Int,
    val jobsFailed:Int,
    val newNotifications:Int,
    val nativePosted:Int,
    val pendingSystem:Int,
    val wasAlreadyRunning:Boolean = false
)

/**
 * One bounded on-device monitoring cycle. The Android host schedules this through ONE unique
 * WorkManager task per profile; the host also persists snapshots and reschedules after Doze.
 * No UI work, secrets, network implementation, or playback is bundled in the engine.
 */
class NexusWatchRuntime(
    private val center:NexusWatchNotificationCenter,
    private val scheduler:NexusWatchScheduler,
    private val metadata:NexusWatchMetadataAdapter,
    private val verifier:NexusWatchAvailabilityAdapter,
    private val system:NexusWatchSystemNotifier,
    private val maxFindingsPerJob:Int = 20
) {
    init { require(maxFindingsPerJob in 1..100) }
    private val activeProfiles = mutableSetOf<String>()
    private val requiresProbe = setOf(WatchFindingKind.NEW_EPISODE,WatchFindingKind.NEW_SEASON_AVAILABLE,WatchFindingKind.MOVIE_STREAMING)
    suspend fun run(profileId:String,nowMs:Long,device:NexusWatchWorkerState,summaryWindowDue:Boolean=false):NexusWatchRunReport {
        synchronized(activeProfiles) {
            if (!activeProfiles.add(profileId)) return NexusWatchRunReport(0,0,0,0,0,true)
        }
        try {
            val settings=center.settings(profileId)
            val jobs=scheduler.plan(profileId,nowMs,device,settings)
            var checked=0;var failures=0;var posted=0;var created=0
            for(job in jobs) {
                scheduler.started(job,nowMs)
                checked++
                try {
                    val findings=metadata.check(job,maxFindingsPerJob).take(maxFindingsPerJob)
                    for(finding in findings) {
                        if (!finding.metadataVerified) continue
                        val verified=if (finding.kind in requiresProbe) {
                            val proof=try { verifier.verify(finding) }
                                catch (e:CancellationException) { throw e }
                                catch (_:Exception) { null }
                            finding.copy(playbackProof=proof)
                        } else finding.copy(playbackProof=null)
                        if (center.ingest(profileId,verified,nowMs) != null) created++
                    }
                    scheduler.finished(job,nowMs,true)
                } catch (e:CancellationException) {
                    scheduler.finished(job,nowMs,false)
                    throw e
                } catch (_:Exception) {
                    scheduler.finished(job,nowMs,false)
                    failures++
                }
            }
            // Reconsider previously queued notices when the OS later permits delivery (Doze,
            // permission, quiet hours, or foreground playback). In-app notices remain available.
            for (alert in center.history(profileId).filter{!it.nativeDelivered}.take(40)) {
                val decision=NexusSystemNoticePolicy.plan(alert,settings,nowMs,device.playbackActive,
                    system.permitted,summaryWindowDue)
                if (!decision.deliverSystemNow) continue
                // Never send a delayed "playable now" alert based on an expired verification.
                // Host metadata checks will need a fresh proof and explicit revalidation to send.
                if (alert.status==NexusNoticeStatus.VERIFIED_PLAYABLE &&
                    (nowMs < alert.createdAtMs || nowMs-alert.createdAtMs>15*60_000L)) continue
                val sent=try { system.post(alert) }
                    catch (e:CancellationException) { throw e }
                    catch (_:Exception) { false }
                if (sent) { center.markNativeDelivered(profileId,alert.id);posted++ }
            }
            val pending=center.history(profileId).count {!it.nativeDelivered}
            return NexusWatchRunReport(checked,failures,created,posted,pending)
        } finally {
            synchronized(activeProfiles) { activeProfiles.remove(profileId) }
        }
    }
}
