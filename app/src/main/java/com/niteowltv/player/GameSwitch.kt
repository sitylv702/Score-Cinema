package com.niteowltv.player

import android.os.SystemClock
import kotlinx.coroutines.*

/** Keep only the original route and the last good selection. Neither owns a decoder. */
internal class GameSwitch(private val a:PlayerActivity){
    data class Route(val station:Station,val game:Match?,val fight:Fight?,val feed:Broadcast?)
    private data class Change(val from:Route,val to:Route,val returning:Boolean,val save:Boolean,val retries:Int=0,val preview:DayPreview?=null)
    private var origin:Route?=null
    private var pending:Change?=null
    private var watchdog:Job?=null
    private var fallback:Job?=null
    private var applying=false
    private var last=0L
    private var active:Route?=null
    private val rejected=linkedMapOf<String,Long>()
    val busy get()=pending!=null || fallback?.isActive==true || applying || last>0 && SystemClock.elapsedRealtime()-last<350L
    val hasReturn get()=origin!=null
    val original get()=origin?.game
    fun blocked(s:Station)=SystemClock.elapsedRealtime()<(rejected[s.key]?:0L)
    fun current()=active?.takeIf{it.station.key==a.playing?.key}?.game
    fun snapshot(games:List<Match>){
        fun fresh(route:Route?):Route?{
            val old=route?.game?:return route
            val newer=games.firstOrNull{it.id==old.id && it.verifiedAt>=old.verifiedAt && ScoreVerification.same(old,it)}?:return route
            return route.copy(game=ScoreVerification.reconcile(old,newer))
        }
        active=fresh(active);origin=fresh(origin)
    }
    fun reset(){
        if(applying)return
        watchdog?.cancel();fallback?.cancel();fallback=null;pending=null;origin=null;active=null;last=0
    }
    fun unavailable(){
        GuardianActivity.note(GuardianActivity.Signal.MISSED)
        a.message("No verified broadcast available. Keeping your current game.")
    }
    fun back(){
        val route=origin?:return
        if(busy)return
        val g=route.game
        if(g!=null){
            val now=System.currentTimeMillis()
            if(!GameFinish.selectable(g,now)){
                if(g.state=="post" || g.state=="cancelled"){a.message("Original event ended or cancelled");return}
                a.scope.launch{
                    val prior=a.player
                    a.director.load(true)
                    if(prior!==a.player || a.stopped || origin?.station!==route.station)return@launch
                    val newer=origin?.game
                    if(newer!=null && GameFinish.selectable(newer,System.currentTimeMillis()))back() else unavailable()
                }
                return
            }
            val station=route.station
            if(blocked(station) || !a.eventAllowed(station) ||
                EventCoverage.games(g,listOf(station),mapOf(station.key to a.scheduleFor(station)),now,true).none{it.current}){
                findFallback(route,null);return
            }
        }
        if(route.fight!=null){
            val now=System.currentTimeMillis()
            if(!GuardianPro.verified(route.fight,now).state.endsWith("LIVE"))return unavailable()
            if(blocked(route.station) || !a.eventAllowed(route.station) ||
                FightData.broadcasts(route.fight,listOf(route.station),a.shows,now).none{it.current}){
                findFallback(route,null);return
            }
        }
        start(route,returning=true)
    }
    private fun reject(s:Station){
        rejected[s.key]=SystemClock.elapsedRealtime()+60000
        if(rejected.size>16)rejected.remove(rejected.keys.first())
    }
    // A selected event can fail before its first frame. Retry only within that same event.
    fun pendingFailure(http:Int?):Boolean{
        val change=pending?:return false
        if(fallback?.isActive==true)return true
        if(change.retries>=2 || http in setOf(429,503,509) || !a.pref.getBoolean("guardian-pro-recovery",true) ||
            change.to.game==null && change.to.fight==null)return rollback()
        reject(change.to.station)
        ChannelHistory.record(change.to.station.key,error=true)
        findFallback(change.to,change)
        return true
    }
    private fun findFallback(route:Route,change:Change?){
        val lineup=a.lineup.channels;val guide=a.shows;val player=a.player
        val from=change?.from?.station?:a.directorStation()
        val identity=origin
        fallback=a.scope.launch{
            val now=System.currentTimeMillis()
            val rows=withContext(Dispatchers.Default){
                route.game?.let{EventCoverage.games(it,lineup,guide,now,true)}
                    ?:route.fight?.let{FightData.broadcasts(it,lineup,guide,now)}.orEmpty()
            }
            if(player!==a.player || pending!==change || a.stopped || a.isFinishing || origin!==identity && change==null)return@launch
            fallback=null
            val wall=System.currentTimeMillis()
            val match=rows.firstOrNull{it.current && it.station.url!=from?.url && it.station.url!=route.station.url &&
                !blocked(it.station) && a.eventAllowed(it.station) && (it.until==null || it.until>wall) &&
                (route.feed==null || EventCoverage.compatible(route.feed.segment,it.segment))}
            if(match==null || lineup!==a.lineup.channels || guide!==a.shows ||
                route.game?.let{!GameFinish.selectable(it,wall)}==true ||
                route.fight?.let{!GuardianPro.verified(it,wall).state.endsWith("LIVE")}==true){
                if(change==null)unavailable() else rollback()
                return@launch
            }
            val alt=route.copy(station=match.station,feed=match)
            if(change==null)start(alt,returning=true) else{
                pending=change.copy(to=alt,retries=change.retries+1)
                GuardianActivity.note(GuardianActivity.Signal.ALT)
                applyRoute(alt,change.preview)
                if(a.player==null || a.playing?.url!=alt.station.url)rollback()
            }
        }
    }
    fun start(to:Route,returning:Boolean=false,save:Boolean=false,preview:DayPreview?=null){
        val previous=a.directorStation()?:return
        if(a.stopped || a.isFinishing || applying)return
        if(preview==null){
            if(busy || !a.singleFullscreen())return
        }else if(a.mode!=SportsCenter.MODE || preview.currentRoute?.station?.url!=previous.url)return
        if(!a.singleLive || a.player?.playWhenReady!=true){a.message("Resume live playback before switching games");return}
        if(to.station.url==previous.url || !a.eventAllowed(to.station) || blocked(to.station) ||
            to.feed?.until?.let{it<=System.currentTimeMillis()}==true)return unavailable()
        val session=a.eventSession()
        val from=if(preview==null)
            Route(previous,a.director.game()?:current()?:a.directorMatch(),session?.currentFight(),session?.currentFeed())
        else{
            // A newer highlight may overtake the pending first frame. Preserve the
            // last working source, never an intermediate, unrendered selection.
            val prior=pending?.takeIf{it.preview===preview}?.from
            watchdog?.cancel();fallback?.cancel();fallback=null
            prior?:Route(previous,preview.activeGame,null,preview.currentRoute)
        }
        pending=Change(from,to,returning,save,preview=preview);last=SystemClock.elapsedRealtime()
        a.director.dismissNotice()
        applyRoute(to,preview)
        if(pending==null)return
        if(a.player==null || a.playing?.url!=to.station.url){rollback();return}
        watchdog=a.scope.launch{delay(10_500L);if(pending!=null && !a.stopped)rollback()}
    }
    private fun applyRoute(route:Route,preview:DayPreview?){
        applying=true
        try{
            a.resetBlackWatch()
            if(preview==null)a.eventSession()?.change(route) else preview.changed(route)
            active=route
            a.tune(route.station)
        }finally{applying=false}
    }
    fun changing(recovery:Boolean){
        if(!applying && !recovery && !(a.mode=="event" && active?.game?.id==a.eventSession()?.matchForDirector()?.id && active?.game!=null))reset()
    }
    fun rollback():Boolean{
        if(applying)return false
        val change=pending?:return false
        watchdog?.cancel();pending=null
        fallback?.cancel();fallback=null
        reject(change.to.station)
        GuardianActivity.note(GuardianActivity.Signal.MISSED)
        if(!a.stopped && !a.isFinishing){
            applyRoute(change.from,change.preview)
            a.message("Broadcast unavailable. Restoring the previous game.")
        }
        return true
    }
    fun frame(){
        val change=pending?:return
        if(a.playing?.url!=change.to.station.url)return
        pending=null;watchdog?.cancel();watchdog=null;fallback?.cancel();fallback=null
        if(change.returning || origin?.station?.url==change.to.station.url)origin=null
        else if(change.save && origin==null)origin=change.from
        GuardianActivity.note(if(change.returning)GuardianActivity.Signal.RETURN_GAME else GuardianActivity.Signal.SWITCH)
        a.eventSession()?.remember()
        a.director.summary(change.to.game,change.to.fight)
    }
}
