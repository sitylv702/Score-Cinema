package com.niteowltv.player

/**
 * One resident directory, scoped to the exact immutable, visibility-filtered playlist.
 * The initial snapshot contains only station metadata; volatile listings are reconciled on a worker.
 */
internal object SportsDirectory {
    data class Entry(val channels: List<Station>, val index: SportsIndex, val initial: Map<String,List<Station>>)

    @Volatile private var last: Entry? = null

    fun find(channels: List<Station>) = last?.takeIf { it.channels === channels }

    fun remember(channels: List<Station>, index: SportsIndex): Entry {
        val entry = Entry(channels, index, index.snapshot())
        last = entry
        return entry
    }

    fun trim() { last = null }
}
