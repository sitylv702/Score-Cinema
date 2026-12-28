package com.niteowltv.nexus

import java.util.concurrent.CancellationException

/** Only explicitly configured, licensed/authorized sources may be used. No scraping or credential bypass. */
interface NexusDiscoveryAdapter {
    val adapterId: String
    /** Adapter must enforce the user's subscription/permission checks and source API rules. */
    suspend fun find(request: ContentIdentity, maxResults: Int): List<AuthorizedSource>
}

data class DiscoveryOutcome(
    val best: PlaybackChoice?,
    val matchingCount: Int,
    val adaptersChecked: Int,
    val adaptersFailed: Int,
    val reason: String,
    val ranked: List<PlaybackChoice> = emptyList(),
    val adaptersSkipped: Int = 0
)

/**
 * Deterministic bounded foreground orchestration. Android's app scope provides cancellation,
 * IO dispatching, concurrency policies, cache, and lifecycle via the implementation layer.
 */
class NexusDiscoveryEngine(
    private val adapters: List<NexusDiscoveryAdapter>,
    private val selector: SourceSelector,
    private val maxAdapters: Int = 4,
    private val maxPerAdapter: Int = 12,
    private val breaker: NexusCircuitBreaker? = null
) {
    init { require(maxAdapters in 1..16 && maxPerAdapter in 1..100) }

    suspend fun discover(request: ContentIdentity): DiscoveryOutcome {
        val candidates = LinkedHashMap<String, AuthorizedSource>()
        var checked = 0
        var failures = 0
        var skipped = 0
        for (adapter in adapters.take(maxAdapters)) {
            if (!adapter.adapterId.matches(Regex("[A-Za-z0-9_.-]{1,64}"))) { failures++; continue }
            if (breaker?.permit(adapter.adapterId) == false) { skipped++; continue }
            checked++
            val found = try { adapter.find(request, maxPerAdapter).take(maxPerAdapter) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failures++; breaker?.result(adapter.adapterId, false); continue }
            breaker?.result(adapter.adapterId, true)
            for (source in found) {
                if (!source.sourceId.matches(Regex("[A-Za-z0-9_.:-]{1,100}")) || !source.accessAuthorized || !source.entitlementConfirmed) continue
                // IDs must be scoped to the adapter. An identical raw ID from two providers is NOT
                // the same playback source, and telemetry must not accidentally mix the providers.
                val uniqueId = adapter.adapterId + ":" + source.sourceId
                if (uniqueId.length > 240 || uniqueId.contains("/") || uniqueId.contains("?")) continue
                candidates.putIfAbsent(uniqueId, source.copy(sourceId = uniqueId))
            }
        }
        val eligible = candidates.values.filter {
            it.availableNow && it.streamCompatible &&
                ExactMatcher.match(request, it.content).kind != MatchKind.NO_MATCH
        }
        val ranked = VerifiedPlaylist(selector).rank(request, eligible)
        val winner = ranked.firstOrNull()
        return DiscoveryOutcome(winner, eligible.size, checked, failures,
            when {
                winner != null -> "authorized verified source found"
                checked == 0 -> "no configured discovery adapters"
                failures == checked -> "discovery adapters unavailable"
                else -> "no verified playable source available"
            }, ranked, skipped)
    }
}
