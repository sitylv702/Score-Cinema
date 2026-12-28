package com.niteowltv.player

import kotlin.math.abs

internal object PlaybackChannels {
    const val LIMIT=5
    fun watched(keys:List<String>,key:String)=(listOf(key)+keys).distinct().take(LIMIT)

    fun resolve(keys: Iterable<String>, index: Map<String, Station>) =
        keys.mapNotNull(index::get).distinctBy { it.url }

    fun swipe(dx: Float, dy: Float, threshold: Int) = -dy >= threshold && -dy > abs(dx)*1.4f
}
