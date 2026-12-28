package com.niteowltv.player

/** Implemented by the integrated app. Home only reads metadata, never an On Demand session. */
interface EliteFeatureSource {
    fun featuredTitles(profile:String):List<CinemaTitle>
}

internal object EliteHighlights {
    private const val LIMIT=6

    // Cycle the shorter lane too, so even the last-to-first transition stays balanced.
    fun <T> alternate(sport:List<T>,cinema:List<T>):List<T> {
        if(sport.isEmpty())return cinema.take(LIMIT)
        if(cinema.isEmpty())return sport.take(LIMIT)
        return buildList {
            repeat(minOf(LIMIT,maxOf(sport.size,cinema.size))){i->
                add(sport[i%sport.size])
                add(cinema[i%cinema.size])
            }
        }
    }

    fun fightGroup(e:HomeEvent):String? {
        e.combat?.let{return FightPosters.group(it)}
        return when {
            e.boxing || ScheduleSports.group(e.league)=="Boxing" -> "BOXING"
            e.league=="UFC" -> "UFC"
            ScheduleSports.group(e.league)=="UFC / MMA" -> "MMA"
            else -> null
        }
    }

    fun eligible(e:HomeEvent,now:Long)=e.title.isNotBlank() && e.listed(now)

    fun games(rows:List<HomeEvent>,pins:SportsFollows.Selections,now:Long):List<HomeEvent>{
        val eligible=rows.filter{eligible(it,now)}.map{it.checkedAt(now)}
        val ranked=pins.rank(eligible).distinctBy{it.fight to it.id}
        val upcoming=ranked.filter{!it.live && it.phase!=2}
        val chosen=linkedSetOf<HomeEvent>()
        fun include(e:HomeEvent?){if(e!=null && chosen.size<LIMIT)chosen.add(e)}
        include(ranked.firstOrNull{it.live})
        include(ranked.firstOrNull{pins.team(it)})
        include(upcoming.filter{fightGroup(it)==null}.minByOrNull{it.leaguePriority})
        include(upcoming.firstOrNull{fightGroup(it)=="BOXING"})
        include(upcoming.firstOrNull{fightGroup(it) in listOf("UFC","MMA")})
        include(upcoming.firstOrNull{pins.follows(it)})
        ranked.distinctBy{it.league}.forEach(::include)
        ranked.forEach(::include)
        return chosen.toList()
    }

    fun titles(titles:List<CinemaTitle>):List<CinemaTitle> {
        // Identity first, then one per editorial category before second picks. A long
        // progress history must never crowd all of the new releases out of the hero.
        val groups=titles.distinctBy{it.identity}.groupBy{it.row}.values
        val out=mutableListOf<CinemaTitle>()
        for(i in 0 until LIMIT)for(group in groups){
            val item=group.getOrNull(i)?:continue
            if(out.none{it.name.equals(item.name,true)})out+=item
            if(out.size==LIMIT)return out
        }
        return out
    }
}
