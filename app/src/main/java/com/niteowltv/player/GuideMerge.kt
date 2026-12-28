package com.niteowltv.player

/** Lower-priority guides fill whole gaps, never overwrite or truncate a valid event. */
internal object GuideMerge {
    fun gaps(primary:List<Show>,fallback:List<Show>):List<Show> {
        if(primary.isEmpty())return GuideMatching.normalize(fallback)
        if(fallback.isEmpty())return primary
        val accepted=ArrayList<Show>();var position=0
        for(event in GuideMatching.normalize(fallback)){
            while(position<primary.size && primary[position].end<=event.start)position++
            if(position==primary.size || primary[position].start>=event.end)accepted.add(event)
        }
        return if(accepted.isEmpty())primary else (primary+accepted).sortedBy{it.start}
    }
    fun shifted(events:List<Show>,minutes:Int):List<Show> {
        val amount=minutes.toLong()*60_000L
        return GuideMatching.normalize(events.mapNotNull{e->
            try{e.copy(start=Math.addExact(e.start,amount),end=Math.addExact(e.end,amount))}
            catch(_:ArithmeticException){null}
        })
    }
    fun currentCount(entries:Map<String,List<Show>>,now:Long)=entries.values.count{GuideWindow.program(it,now)!=null}
}
