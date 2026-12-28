package com.niteowltv.player

import android.os.SystemClock
import android.view.*
import android.widget.*
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Activity-scoped controller. Piggyback on the existing player watchdog, never run a background service. */
internal class SportsDirector(private val a:PlayerActivity){
    val preferences=DirectorPreferences(a.pref)
    private val favorites=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(key==null || key.startsWith("leagues-") || key.startsWith("teams-") || key.startsWith("clubs-")){
            preferences.favoriteLeagues=follows.leagues
            a.scope.launch{yield();if(!a.stopped)a.sportsPreferencesChanged()}
        }
    }
    private val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(DirectorPreferences.relevant(key)){
            preferences.refresh()
            invalidate()
            a.filterFightNotice()
        }
    }
    var follows=SportsFollows(a,null)
        private set
    private var resolving:Deferred<String?>?=null
    suspend fun resolveViewer(){
        val lookup=resolving?:a.scope.async(Dispatchers.IO){SportsFollows.viewer(a)}.also{resolving=it}
        val id=lookup.await()
        if(follows.viewer!=id){
            follows=SportsFollows(a,id)
            next=0;selection=""
        }
        preferences.favoriteLeagues=follows.leagues
    }
    fun start(){
        a.getSharedPreferences("elite-follows",0).registerOnSharedPreferenceChangeListener(favorites)
        preferences.refresh();a.pref.registerOnSharedPreferenceChangeListener(listener)
        if(enabled || a.mode==SportsCenter.MODE)a.scope.launch{resolveViewer()}
    }
    private val changes=ScoreChanges()
    private val mini=MiniScore(a)
    private val menus=lazy{CommandCenter(a,this)}
    val desk by menus
    fun stop(){a.getSharedPreferences("elite-follows",0).unregisterOnSharedPreferenceChangeListener(favorites);resolving=null;a.pref.unregisterOnSharedPreferenceChangeListener(listener);selecting?.cancel();switcher.reset();endPlayback();if(menus.isInitialized())desk.close()}
    private val schedule by lazy{ScheduleStore(a.cacheDir)}
    private val notices=DirectorNotices()
    private val lock=Mutex()
    private var refresh:Job?=null
    private var next=0L
    private var selection=""
    private var games=emptyList<Match>()
    private var feeds=emptyList<AirPick>()
    private var matched:Match?=null
    private val popup=DirectorPopup(a)
    val switcher=GameSwitch(a)
    val hasReturn get()=switcher.hasReturn
    fun returnToGame()=switcher.back()
    fun touch(e:MotionEvent)=popup.touch(e)
    private var indexed:List<Station>?=null
    private var named=emptyList<Station>()
    private var candidateGuide:Map<String,List<Show>>?=null
    private var candidateUntil=0L
    private var eligible=emptyList<Station>()
    private var currentUrl:String?=null
    private var prior=emptyMap<String,Match>()
    val enabled get()=a.pref.getBoolean("director-on",false)
    val league get()=a.pref.getString("director-league",null)?.takeIf{it in Scoreboards.feeds}?:"NFL"
    val teams get()=follows.clubs
    private fun legacyKeys(rows:List<Match>):Set<String>{
        val names=follows.legacy
        if(names.isEmpty())return emptySet()
        return rows.flatMap{g->listOf(g.first,g.second).filter{it.name in names}.map{DirectorRules.teamKey(g.league,it)}}.toSet()
    }
    fun invalidate(){prior=emptyMap();next=0;selection="";matched=null;games=emptyList();feeds=emptyList();refresh?.cancel();dismissNotice()}
    fun snapshot()=games
    fun canInterrupt()=a.directorReady() && !a.fightNoticeVisible() && !popup.visible && !switcher.busy
    fun current(item:AirPick):Boolean{
        val now=System.currentTimeMillis()
        if(!item.feed.current || (item.feed.until?:Long.MAX_VALUE)<=now || !a.eventAllowed(item.station) || a.lineup.channels!==indexed)return false
        val g=games.singleOrNull{it.id==item.pick.game.id}?:return false
        if(!GuardianPro.live(g,now) || !ScoreVerification.same(g,item.pick.game))return false
        val station=item.station
        return EventCoverage.games(g,listOf(station),mapOf(station.key to a.scheduleFor(station)),now,true).any{it.current}
    }
    fun other()=feeds.firstOrNull{it.station.url!=currentUrl && it.pick.game.id!=matched?.id && current(it)}
    fun watch(item:AirPick){
        val fresh=feeds.firstOrNull{it.pick.game.id==item.pick.game.id && current(it)}
        if(fresh==null || item.pick.game.context?.redZone==true && fresh.pick.game.context?.redZone!=true){
            dismissNotice();switcher.unavailable();return
        }
        val g=fresh.pick.game
        if(!a.singleFullscreen() || a.player==null){
            dismissNotice();a.openDirectorGame(EventRequest(g.first.name+" vs "+g.second.name,game=g,live=true,choice=fresh.feed));return
        }
        a.dismissCenterForPlayback()
        switcher.start(GameSwitch.Route(fresh.station,g,null,fresh.feed),save=true)
    }
    private var selecting:Job?=null
    private var leagueOverride:Pair<String?,String>?=null
    fun chooseLeague(value:String){leagueOverride=a.directorCategory() to value}
    val rankedCategory get()=a.directorCategory().let{category->
        leagueOverride?.takeIf{it.first==category}?.second?:category?:league
    }
    fun multi(preferred:AirPick?=null,ranked:Boolean=false){
        if(selecting?.isActive==true || a.stopped || a.isFinishing)return
        val src=a.sources.getOrNull(a.active)?:return a.message("Select a playlist first")
        val category=if(ranked)rankedCategory else preferred?.pick?.game?.league?:rankedCategory
        selecting=a.scope.launch{
            val hardware=withContext(Dispatchers.Default){a.deviceBudget()}
            if(a.stopped || a.isFinishing || a.sources.getOrNull(a.active)!=src)return@launch
            val limit=src.playbackLimit(a.lineup.simultaneousStreams)
            val occupied=(Connections.count(src.reservationKey())-(if(a.player!=null)1 else 0)).coerceAtLeast(0)
            val room=(limit-occupied).coerceAtLeast(0)
            val cap=minOf(hardware,a.decoderBudget(),room)
            val group=feeds.filter{(!ranked || ScheduleSports.includes(category,it.pick.game.league)) && current(it)}
            if(preferred!=null && !current(preferred)){a.message("Coverage changed. Refresh live games.");return@launch}
            val sorted=if(ranked)group else listOfNotNull(preferred,group.firstOrNull{it.pick.game.id==matched?.id})+group
            val plan=DirectorRules.plan(sorted,cap,System.currentTimeMillis())
            if(plan.visible.isEmpty()){
                a.message(if(cap==0)"No connection or decoder slot is available" else "No verified live games in this category")
                return@launch
            }
            if(!ranked && plan.layout==1){
                a.message("MultiView needs two available streams. Use WATCH NOW to switch games.")
                return@launch
            }
            dismissNotice()
            if(plan.layout==1){
                val item=plan.visible.single()
                if(plan.remaining.isEmpty() && a.singleFullscreen()){
                    if(a.directorStation()?.url!=item.station.url)watch(item)
                }else{
                    val g=item.pick.game
                    val rail=withContext(Dispatchers.Default){
                        HomeEvents(a).games(Slate((plan.visible+plan.remaining).map{it.pick.game},0,false),g.start)
                    }
                    if(a.stopped || a.isFinishing || !current(item))return@launch
                    if(plan.remaining.isNotEmpty())a.message("One available stream • Use Left and Right for other games")
                    a.openDirectorGame(EventRequest(g.first.name+" vs "+g.second.name,game=g,live=true,choice=item.feed,
                        rail=rail,filter=category,day=g.start))
                }
            }else{
                if(plan.remaining.isNotEmpty())a.message("Showing "+plan.visible.size+" games • Select a screen for Other live games")
                a.openDirectorGrid(plan.visible,category)
            }
        }
    }
    fun tick(ex:ExoPlayer){
        if(a.alertPair!=null)return
        if(!a.singleFullscreen() || a.stopped || !a.singleLive || a.player!==ex || !ex.isPlaying){
            if(!a.singleFullscreen())dismissNotice()
            return
        }
        if(PlaybackBudget.busy() || switcher.busy)return
        if(!hasReturn && (!enabled || NetworkPolicy.selected(a.pref).isEmpty() || !preferences.gameOn() || !preferences.topOn() && preferences.scoreMode==ScoreMode.FOLLOWED && teams.isEmpty() && follows.legacy.isEmpty()))return
        request()
    }
    fun request(){
        if(a.centerVisible || refresh?.isActive==true || SystemClock.elapsedRealtime()<next || a.stopped || !a.singleFullscreen())return
        refresh=a.scope.launch{
            val ex=a.player
            load()
            if(a.player!==ex || !a.singleFullscreen() || a.stopped || ex?.isPlaying!=true)return@launch
            if(enabled && a.directorReady() && !a.fightNoticeVisible() && !switcher.busy && a.window.decorView.hasWindowFocus()){
                val now=System.currentTimeMillis()
                val playing=(matched?:a.directorMatch())?.id
                if(NetworkPolicy.muted(a.pref,now))return@launch
                if(enhanced(playing,now))return@launch
                if(preferences.scoreOn()){
                    val favorite=teams+legacyKeys(games)
                    for(g in games){
                        if(g.id==playing || !preferences.sportOn(g.league) ||
                            feeds.any{it.pick.game.id==g.id && it.station.url==currentUrl})continue
                        val score=changes.accept(prior[g.id],g,now,playing,preferences,favorite)?:continue
                        if(popup.visible || !NetworkPolicy.game(a.pref,g,score.event,"score:"+g.first.score+"-"+g.second.score,now))continue
                        if(!NetworkPolicy.overlay(a.pref))break
                        broadcast(score.event,g,feeds.firstOrNull{it.pick.game.id==g.id && current(it)})
                        break
                    }
                }
                if(popup.visible || !preferences.topOn())return@launch
                for(row in feeds){
                    val g=row.pick.game
                    if(g.id==playing || row.station.url==currentUrl)continue
                    val cause=preferences.reason(row.pick,prior[g.id],now)?:continue
                    if(current(row) && notices.accept(row.pick.copy(reason=cause.name,alert=true),now)){
                        alert(row,cause)
                        break
                    }
                }
            }
        }
    }
    suspend fun load(force:Boolean=false,category:String?=null)=lock.withLock{
        val now=System.currentTimeMillis()
        val current=a.directorStation()
        val explicit=a.directorMatch()
        resolveViewer()
        val favorite=teams
        val program=current?.let{it.name+" "+it.group+" "+a.now(it)?.title.orEmpty()}.orEmpty()
        val inferred=Regex("(?i)\\b(NFL|NBA|MLB|NHL|WNBA|MLS|UFL|CFL|NWSL)\\b").find(program)?.value?.uppercase()
        val following=(NetworkPolicy.leagues(a.pref)+(if(preferences.scoreMode==ScoreMode.LEAGUES)follows.leagues.toList() else emptyList())+favorite.map{it.substringBefore('|')}+if(follows.legacy.isEmpty())emptyList() else listOf(league)).distinct()
        val general=enabled && preferences.gameOn()
        val broad=preferences.topOn() || preferences.scoreMode==ScoreMode.ALL
        val watched=listOfNotNull(explicit?.league,inferred).ifEmpty{listOf(league)}
        // Only use existing league snapshots to discover other active leagues.
        val sharedLeagues=if(!force && general && broad)withContext(Dispatchers.IO){
            schedule.available(now).filter{g->g.state=="in" || g.state=="pre" && now-g.start in -300000L..1800000L}
                .map{it.league}.distinct()
        }else emptyList()
        val leagues=when{
            category!=null->Scoreboards.feeds.keys.filter{ScheduleSports.includes(category,it)}
            force->listOf(league)+watched+following+listOfNotNull(switcher.original?.league)
            else->{
                val relevant=mutableSetOf<String>()
                if(general)relevant.addAll(if(broad)listOf(league)+watched+following+sharedLeagues else following)
                relevant.filter(preferences::sportOn)+listOfNotNull(switcher.original?.league,switcher.current()?.league)
            }
        }.filter{it in Scoreboards.feeds}.distinct()
        if(!force && leagues.isEmpty()){next=SystemClock.elapsedRealtime()+7000L;return@withLock}
        val identity=leagues.joinToString()+"|"+current?.key+"|"+ScheduleDates.key(now)
        if(!force && selection==identity && SystemClock.elapsedRealtime()<next)return@withLock
        next=SystemClock.elapsedRealtime()+15000
        val lineup=a.lineup.channels
        val guide=a.shows
        val day=explicit?.start?.takeIf{now-it in 0..43200000L && ScheduleDates.key(it)!=ScheduleDates.key(now)}
        val days=if(day==null)listOf(now) else listOf(now,day)
        val rows=try{
            withContext(Dispatchers.IO){
                val shared=if(force && category==null)emptyMap() else schedule.available(now,leagues.toSet()).groupBy{it.league}
                val cached=if(category!=null && leagues.size>4)schedule.initial(now)?.events.orEmpty().groupBy{it.league} else emptyMap()
                leagues.flatMap{l->days.filter{it==now || l==explicit?.league}.map{date->async{
                    val recent=shared[l]?.takeIf{date==now && it.isNotEmpty() && it.all{g->now-g.verifiedAt in 0..5500L}}
                    val known=shared[l]?:cached[l]
                    when{
                        recent!=null->recent
                        category!=null && leagues.size>4 && known!=null && known.none{g->g.state in listOf("in","unconfirmed") || g.state=="pre" && now-g.start in -300000..21600000}->known
                        category!=null && leagues.size>4->withTimeoutOrNull(3200L){schedule.load(date,setOf(l),l){}.events}?:known.orEmpty()
                        else->schedule.load(date,setOf(l),l){}.events
                    }
                }}}.awaitAll().flatten()
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
        val snapshot=rows.distinctBy{it.id}
        val wall=System.currentTimeMillis()
        val ranking=withContext(Dispatchers.Default){DirectorRules.rank(snapshot,favorite+legacyKeys(snapshot),wall)}
        val currentListing=current?.let{mapOf(it.key to a.scheduleFor(it))}.orEmpty()
        val cachedNamed=named.takeIf{indexed===lineup}
        val cachedCandidates=eligible.takeIf{cachedNamed!=null && candidateGuide===guide && wall<candidateUntil}
        var newCandidates:List<Station>?=null
        val matches=withContext(Dispatchers.Default){
            val byName=cachedNamed?:if(ranking.isEmpty())emptyList() else lineup.filter(GameBroadcasts::hasMatchup)
            val candidates=if(ranking.isEmpty())emptyList() else cachedCandidates?:
                (GameBroadcasts.candidates(lineup,guide,wall,true).filter{wall in it.show.start until it.show.end}
                    .map{it.station}+byName).distinctBy{it.key}.also{newCandidates=it}
            val airing=if(current==null)null else ranking.filter{
                EventCoverage.games(it.game,listOf(current),currentListing,wall,true).isNotEmpty()
            }.singleOrNull()?.game
            val score=GuardianReliability()
            // Exclude blocked stations before picking a winner for each game.
            val allowed=candidates.filter{a.eventAllowed(it)}
            val picks=DirectorRules.broadcastsWithMemory(ranking,allowed,guide,wall,score::score,a.tunerMemory())
            Triple(byName,airing,picks)
        }
        if(a.lineup.channels!==lineup || a.stopped || a.isFinishing || a.directorStation()?.key!=current?.key)return@withLock
        if(indexed!==lineup)candidateGuide=null
        newCandidates?.let{eligible=it;candidateGuide=guide;candidateUntil=(wall/60000L+1)*60000L}
        if(ranking.isNotEmpty()){named=matches.first;indexed=lineup}
        prior=games.associateBy{it.id}
        currentUrl=current?.url;games=snapshot;matched=matches.second
        feeds=matches.third.filter{a.eventAllowed(it.station)}
        switcher.snapshot(snapshot);a.eventSession()?.scores(snapshot)
        a.playbackScoresChanged()
        popup.update(snapshot)
        mini.update(snapshot,(matched?:explicit)?.id)
        notices.update(snapshot,wall)
        selection=identity
        next=SystemClock.elapsedRealtime()+(ScoreVerification.interval(snapshot,wall)-1000L).coerceAtLeast(5000L)
    }
    fun game()=matched?.takeIf{GuardianPro.live(it,System.currentTimeMillis()) && currentUrl==a.directorStation()?.url}
    // No provider requests on menu entry. Require one unambiguous current broadcast.
    suspend fun cachedScore(station:Station,guide:List<Show>,candidate:Match?):Match?=withContext(Dispatchers.Default){
        val wall=System.currentTimeMillis()
        val data=schedule.available(wall)+listOfNotNull(candidate)
        val current=listOf(station)
        val listing=mapOf(station.key to guide)
        data.groupBy{it.id}.values.asSequence().mapNotNull{it.maxByOrNull{m->m.verifiedAt}}
            .filter{GuardianPro.live(it,wall) && EventCoverage.games(it,current,listing,wall,true).any{b->b.current}}
            .singleOrNull()
    }
    fun available()=feeds.filter(::current)
    private fun watchAlert(row:AirPick){
        if(!current(row)){dismissNotice();switcher.unavailable();return}
        val route=GameSwitch.Route(row.station,row.pick.game,null,row.feed)
        // An alert must never use the single-player channel switch fallback.
        if(!a.alertWatch(route)){dismissNotice();a.message("No second live broadcast available")}
    }
    private fun broadcast(title:String,g:Match,row:AirPick?){
        val actions=mutableListOf<Pair<String,()->Unit>>()
        if(row!=null)actions+="WATCH NOW" to {if(current(row))watchAlert(row) else popup.dismiss()}
        actions+="DISMISS" to {popup.dismiss()}
        popup.show(title,g.detail,g,actions,ttlMs=NetworkPolicy.duration(a.pref))
    }
    private fun enhanced(playing:String?,now:Long):Boolean{
        val p=a.pref
        if(popup.visible)return false
        val finals=NetworkPolicy.extra(p,"Final scores")
        val upsets=NetworkPolicy.extra(p,"Major upsets")
        if(finals || upsets)for(g in games){
            val previous=prior[g.id]?:continue
            if(g.id==playing || !preferences.sportOn(g.league) || g.state!="post" || g.first.score.isBlank() ||
                g.second.score.isBlank() || previous.state!="in" || !ScoreVerification.same(previous,g) ||
                g.verifiedAt<=previous.verifiedAt || !GuardianPro.fresh(g.verifiedAt,now) || !GuardianPro.fresh(previous.verifiedAt,now))continue
            val upset=upsets && NetworkPolicy.upset(g)
            if(!finals && !upset)continue
            val caption=if(upset)"Major upset" else "Final"
            if(NetworkPolicy.game(p,g,caption,"final",now)){
                if(NetworkPolicy.overlay(p))popup.show(caption.uppercase(),g.first.short+" "+g.first.score+" – "+g.second.score+" "+g.second.short,
                    null,listOf("DISMISS" to {popup.dismiss()}),ttlMs=NetworkPolicy.duration(p))
                return true
            }
        }
        if(!NetworkPolicy.extra(p,"Recommended games") && !NetworkPolicy.extra(p,"MultiView opportunities"))return false
        val possible=feeds.filter{it.pick.game.id!=playing && current(it) && preferences.sportOn(it.pick.game.league) && NetworkPolicy.permits(p,it.pick.game)}
        val first=possible.firstOrNull()?:return false
        val game=first.pick.game
        val multi=NetworkPolicy.extra(p,"MultiView opportunities") && possible.distinctBy{it.station.url}.size>=2
        val title=when{multi->"MultiView opportunity";NetworkPolicy.extra(p,"Recommended games")->"Recommended game";else->return false}
        if(!NetworkPolicy.game(p,game,title,title,now))return false
        if(NetworkPolicy.overlay(p)){
            if(multi)popup.show(title,game.detail,game,listOf("REVIEW" to {popup.dismiss();desk.open()},"DISMISS" to {popup.dismiss()}),ttlMs=NetworkPolicy.duration(p))
            else broadcast(title,game,first)
        }
        return true
    }
    fun alert(row:AirPick,cause:DirectorType?=null){
        val g=row.pick.game
        val type=cause?:preferences.reason(row.pick,prior[g.id],System.currentTimeMillis())?:return
        val token=DirectorPopup.zoneKey(g)
        val title=when(type){
            DirectorType.START->"Game started"
            DirectorType.ZONE->if(token!=null)"Red Zone" else return
            DirectorType.EXTRA->if(g.league=="MLB")"Extra innings" else "Overtime"
            DirectorType.CLOSE->"Close game"
            DirectorType.OPPORTUNITY->g.context?.opportunity?.takeIf{it.isNotBlank()}?:return
            DirectorType.LIVE_SCORE->return
        }
        fun valid():Boolean{
            if(!enabled || !NetworkPolicy.permits(a.pref,g) || !preferences.allows(g.league,type) || a.stopped ||
                !a.singleFullscreen() || a.fightNoticeVisible())return false
            val latest=feeds.firstOrNull{it.pick.game.id==g.id && ScoreVerification.same(g,it.pick.game) && current(it)}?.pick?:return false
            return when(type){
                DirectorType.ZONE->DirectorPopup.zoneKey(latest.game)==token
                DirectorType.OPPORTUNITY->latest.game.context?.opportunity==title
                DirectorType.CLOSE->latest.lateClose
                DirectorType.EXTRA->latest.extra
                else->true
            }
        }
        if(!valid() || !NetworkPolicy.overlay(a.pref) && cause==null)return
        // Deduplicate new Director deliveries. Explicitly reopening a valid notice does not deliver it again.
        if(cause!=null && (!NetworkPolicy.game(a.pref,g,title,type.name+(token?:"")+g.period) || !NetworkPolicy.overlay(a.pref)))return
        val items=mutableListOf<Pair<String,()->Unit>>()
        items+="WATCH NOW" to {if(valid())watchAlert(row) else {dismissNotice();switcher.unavailable()}}
        items+="DISMISS" to {popup.dismiss()}
        popup.show(title,g.detail,g,items,redZone=type==DirectorType.ZONE,ttlMs=NetworkPolicy.duration(a.pref),stillValid=::valid)
    }
    fun summary(g:Match?,f:Fight?){
        if(!enabled || a.fightNoticeVisible() || !preferences.scoreOn() || !NetworkPolicy.overlay(a.pref) || NetworkPolicy.muted(a.pref,System.currentTimeMillis()))return
        if(g!=null && preferences.scores(g,teams) && GuardianPro.live(g,System.currentTimeMillis()))
            popup.show("LIVE",g.detail,g,emptyList(),ttlMs=NetworkPolicy.duration(a.pref))
        else if(f!=null && NetworkPolicy.fight(a.pref,f) && preferences.scoreMode==ScoreMode.ALL && preferences.sportOn(DirectorPreferences.fight(f)))
            popup.show("SCORE CINEMA",f.title,null,emptyList(),ttlMs=NetworkPolicy.duration(a.pref))
    }
    fun key(e:KeyEvent)=popup.key(e)
    fun cancelAlertInput()=popup.cancelInput()
    fun alertBack()=popup.back()
    fun dismissNotice(){popup.dismiss();mini.dismiss()}
    fun endPlayback(){
        refresh?.cancel();refresh=null;next=0;selection="";matched=null;currentUrl=null;prior=emptyMap()
        games=emptyList();feeds=emptyList();dismissNotice()
    }
}
