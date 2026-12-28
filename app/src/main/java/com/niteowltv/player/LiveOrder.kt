package com.niteowltv.player

internal object LiveOrder{
    fun cycle(rows:List<HomeEvent>,id:String,step:Int,now:Long):List<HomeEvent>{
        if(rows.size<2 || step !in listOf(1,-1))return emptyList()
        val index=rows.indexOfFirst{it.id==id}
        val current=rows.getOrNull(index)?.game
        val start=if(index>=0)index else if(step>0)-1 else 0
        return (1..rows.size).map{rows[(start+it*step+rows.size)%rows.size]}.filter{item->
            item.id!=id && item.liveAt(now) &&
                (current==null || item.game==null || !ScoreVerification.same(current,item.game))
        }.distinctBy{it.id}
    }
}
