package com.niteowltv.nexus

/** Bridges private episode-completion history to the existing NEXUS Episode Hunter. */
object NexusWatchEpisodeBridge {
    fun nextVerified(
        profileId:String,
        seriesKey:WatchKey,
        current:ContentIdentity,
        knownEpisodes:List<EpisodeEntry>,
        intelligence:NexusWatchIntelligence,
        proofFor:(EpisodePoint)->NexusPlaybackProof?,
        autoplayOptIn:Boolean,
        nowUtcMs:Long
    ):NextEpisodeDecision {
        if (seriesKey.kind!=WatchedKind.SERIES || current.kind!=MediaKind.EPISODE) return NextEpisodeDecision(NextEpisodeAction.NONE,null)
        if (current.ids.entries.none {it.key.equals(seriesKey.catalog,true)&&it.value==seriesKey.id})
            return NextEpisodeDecision(NextEpisodeAction.NONE,null)
        val entries=knownEpisodes.map { e ->
            val p=EpisodePoint(e.identity.season?:0,e.identity.episode?:0)
            e.copy(watched=e.watched || intelligence.isWatched(profileId,seriesKey,p))
        }
        val decision=NexusEpisodePlanner.nextReleased(current,entries,autoplayOptIn,nowUtcMs)
        val episode=decision.episode?:return decision
        val coord=EpisodePoint(episode.identity.season?:0,episode.identity.episode?:0)
        val identityMatches=episode.identity.ids.entries.any {it.key.equals(seriesKey.catalog,true)&&it.value==seriesKey.id}
        if (!identityMatches || proofFor(coord)?.valid(episode.identity,nowUtcMs)!=true)
            return NextEpisodeDecision(NextEpisodeAction.NONE,null)
        return decision
    }
}
