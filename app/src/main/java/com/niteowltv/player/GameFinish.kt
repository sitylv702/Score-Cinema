package com.niteowltv.player

/** A result timestamps the scoreboard, never the end of the media stream.
 * A guide slot ending is not an official game end. Never refresh the fallback
 * clock on a repeated Final or turn yesterday's cached scores into live games. */
internal object GameFinish {
    const val WINDOW=5*60_000L
    fun same(a:Match,b:Match)=a.id==b.id && ScoreVerification.same(a,b)
    fun label(g:Match)=g.detail.takeIf{it.startsWith("Final",true)}?:"Final"
    fun record(g:Match,old:Match?,stamp:Long=g.verifiedAt):Match{
        if(g.state!="post" || g.dateOnly || g.start<=0)return g
        val prior=old?.takeIf{ScoreVerification.same(it,g)}
        val finish=when{
            // A provider correction can supply an earlier end but can never extend the window.
            prior?.state=="post"->{
                val first=prior.end.takeIf{it>prior.start}
                    ?:prior.verifiedAt.takeIf{it-prior.start in 1L..8*3600000L}?:0L
                if(g.end>g.start && g.end<=stamp && (first==0L || g.end<first))g.end else first
            }
            g.end>g.start && g.end<=stamp->g.end
            // Only a confirmed Final reaches this branch. A game already
            // tracked through a long hold or extra innings has no duration cap.
            stamp>g.start && (prior?.state in pending || stamp-g.start<=8*3600000L)->stamp
            else->0L
        }
        return if(g.end==finish)g else g.copy(end=finish)
    }
    fun recent(g:Match?,now:Long)=g!=null && g.state=="post" && !g.dateOnly && g.id.isNotBlank() &&
        g.end>g.start && now-g.end in 0 until WINDOW
    fun listed(g:Match?,now:Long)=g?.state!="post" || recent(g,now)
    fun deadline(g:Match?,now:Long)=if(recent(g,now))requireNotNull(g).end+WINDOW else null
    // Preserve the first observed Final inside the existing atomic schedule cache.
    // A later file modification time describes a refresh, not the end of the game.
    fun cacheBody(raw:String,events:List<Match>):String{
        val times=org.json.JSONObject()
        for(g in events)if(g.state=="post" && !g.dateOnly && g.end>g.start)times.put(g.id,g.end)
        if(times.length()==0)return raw
        return org.json.JSONObject(raw).put("_niteowlFinal",times).toString()
    }
    private val pending=setOf("pre","in","delayed","unconfirmed")
    // Carry only an observed, unresolved contest across the Pacific day
    // boundary. Do not promote it to live or refresh its verification time.
    fun overnight(g:Match,now:Long):Boolean{
        if(recent(g,now))return true
        if(g.dateOnly || g.state !in pending || g.verifiedAt<=0 || g.state=="pre" && g.verifiedAt<g.start)return false
        return ScheduleDates.key(g.start)==ScheduleDates.key(GameCalendar.shift(now,-1))
    }
    fun onDate(g:Match,day:Long,now:Long)=ScheduleDates.key(g.start)==ScheduleDates.key(day) ||
        ScheduleDates.key(day)==ScheduleDates.key(now) && overnight(g,now)
    fun selectable(g:Match,now:Long)=GuardianPro.live(g,now) || recent(g,now)
    fun retain(rows:List<HomeEvent>,before:List<HomeEvent>,active:Match?,now:Long):List<HomeEvent>{
        if(before.isEmpty() && active==null)return rows
        val older=before.mapNotNull{it.game}.associateBy{it.id}
        val result=rows.map{e->
            val g=e.game?:return@map e
            val previous=older[g.id]
            val old=previous?.takeIf{it.state=="post" && same(it,g)}?:active?.takeIf{it.id==g.id}?:previous
            val checked=when{
                old!=null && (old===active || old.state=="post") &&
                    (!same(old,g) || old.verifiedAt>g.verifiedAt || old.state=="post" && g.state!="post")->old
                g.state=="post" && !e.live->record(g,old,g.verifiedAt.takeIf{it>0}?:now)
                else->g
            }
            if(checked===g)e else checked.asEvent(now)
        }.toMutableList()
        val present=result.mapTo(hashSetOf()){it.id}
        if(active!=null && present.add(active.id))result.add(active.asEvent(now))
        before.filterTo(result){recent(it.game,now) && present.add(it.id)}
        return result
    }
}
