package com.niteowltv.player

/** Resolve the stored channel after a guide refresh or a Favorites reorder. */
internal object BrowserPosition {
    fun resolve(channels:List<Station>,key:String,index:Int):Int{
        if(channels.isEmpty())return 0
        if(channels.getOrNull(index)?.key==key)return index
        return channels.indexOfFirst{it.key==key}.takeIf{it>=0}?:index.coerceIn(channels.indices)
    }
}
