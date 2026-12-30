package com.niteowltv.player

internal object MultiBroadcasts {
    fun find(selected:Station, channels:List<Station>, guide:Map<String,List<Show>>,
             games:List<Match>, fights:List<Fight>, now:Long):List<Station>{
        val selectedAir=GameBroadcasts.candidates(listOf(selected),guide,now,currentOnly=true)
        val selectedShow=GuideWindow.program(guide[selected.key].orEmpty(),now)
        val candidates=if(channels.size<=256)channels else channels.filter{
            !guide[it.key].isNullOrEmpty() || GameBroadcasts.hasMatchup(it) || SportsEvidence.base(it).known
        }
        val found=mutableListOf<List<Station>>()
        for(game in games.filter{GuardianPro.live(it,now)}){
            val teams=GameBroadcasts.Teams(game)
            val selectedByGuide=GameBroadcasts.matches(game,selectedAir,teams).isNotEmpty()
            val selectedByName=game.state=="in" && selectedShow==null && teams.feed(selected)
            if(!selectedByGuide && !selectedByName)continue
            val verified=EventCoverage.games(game,candidates,guide,now,true).map{it.station}
            if(verified.any{it.key==selected.key})found+=verified
        }
        for(raw in FightData.visible(fights,now)){
            val fight=GuardianPro.verified(raw,now)
            if(!fight.state.endsWith("LIVE"))continue
            if(FightData.broadcasts(fight,listOf(selected),guide,now).none{it.current})continue
            val matched=FightData.broadcasts(fight,candidates,guide,now).filter{it.current}
            for(segment in matched.filter{it.station.key==selected.key}.map{it.segment}.distinct()){
                found+=matched.filter{it.segment==segment}.map{it.station}
            }
        }
        // Multiple plausible events on this station: offer only alternatives verified for all of them.
        // The verified options already have the event-specific order.
        return found.firstOrNull().orEmpty().filter{candidate->candidate.url!=selected.url &&
            candidate.key!=selected.key && found.all{group->group.any{it.url==candidate.url}}}.distinctBy{it.url}
    }
}
