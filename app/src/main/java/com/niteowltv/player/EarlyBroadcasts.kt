package com.niteowltv.player

import android.app.Activity

/** Manual access is independent of kickoff. It never grants automatic live status. */
internal fun Match.canBrowseEarly(at:Long=System.currentTimeMillis()):Boolean =
    state=="pre" || state=="epg" || state=="delayed" || state=="unconfirmed" || state=="in" && !GuardianPro.live(this,at)

internal fun HomeEvent.canBrowseEarly():Boolean =
    game?.canBrowseEarly()==true || combat?.state in setOf("UPCOMING","UNCONFIRMED","DELAYED","AWAITING UPDATE") ||
        game==null && combat==null && phase==1 && !live

internal fun Activity.earlyBroadcasts(g:Match){
    EventRequest(g.eventTitle.ifBlank{listOf(g.first.name,g.second.name).filter{it.isNotBlank()}.joinToString(" vs ")},
        game=g,info=g.detail).open(this)
}
internal fun Activity.earlyBroadcasts(f:Fight){
    EventRequest(f.title,fight=f,info=f.state).open(this)
}
internal fun Activity.earlyBroadcasts(e:HomeEvent){
    val game=e.game?:if(e.combat!=null)null else Match(e.id,e.league,e.start,
        Side(e.title,""),Side("",""),"pre",e.status,listOf(e.network).filter{it.isNotBlank()},eventTitle=e.title)
    val withNetworks=game?.let{if(e.network.isBlank() || e.network in it.networks)it else it.copy(networks=it.networks+e.network)}
    EventRequest(e.title,withNetworks,e.combat,info=e.status,rail=listOf(e)).open(this)
}

internal fun Fight.pregame():Match{
    val main=card.lastOrNull{it.section.contains("main",true)}?:card.lastOrNull()
    return Match(id,promotion,start,main?.a?:Side(title,""),main?.b?:Side("",""),"pre",state,
        broadcaster.split(',', '/', '|', ';').map{it.trim()}.filter{it.isNotEmpty()},eventTitle=title,
        dateOnly=dateOnly,verifiedAt=verifiedAt)
}
