package com.niteowltv.player

import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*

/** Uses the Activity's existing account lease, station policy, decoder and Guardian recovery. */
internal interface DayPlayback{
    suspend fun recalled(g:Match):Broadcast?=null
    fun remember(g:Match,s:Station){}
    suspend fun resolve(g:Match):Broadcast?
    suspend fun choices(g:Match):List<Broadcast> = listOfNotNull(resolve(g))
    suspend fun recover(g:Match,prior:List<Broadcast>)=choices(g)
    fun stillMatches(g:Match,b:Broadcast)=true
    fun allowed(b:Broadcast)=true
    val automatic:Boolean get()=true
    val canRetune:Boolean get()=false
    val lookingUp:Boolean get()=false
    fun open(b:Broadcast):Boolean
    fun openManual(b:Broadcast)=open(b)
    fun manualAllowed(g:Match,s:Station)=true
    suspend fun discover(g:Match,best:List<Broadcast>):List<DayCandidate> =
        best.map{DayCandidate(it.station,DayTier.BEST,"Event match",it.station.name.lowercase())}
    fun cachedCandidates(g:Match):List<DayCandidate> = emptyList()
    suspend fun discover(g:Match,best:List<Broadcast>,partial:(List<DayCandidate>)->Unit)=discover(g,best)
    fun volume(level:Float)
    val retryPending:Boolean get()=false
    val needsGuide:Boolean get()=false
    fun cancelLookup(){}
    fun stop()
}

internal class DayPlayer(private val a:PlayerActivity,private val target:()->PlayerView):DayPlayback{
    private val tuner=EventTuner()
    private val health=GuardianReliability()
    private class Picker(val game:Match,val at:Long,val rows:List<DayCandidate>,val complete:Boolean)
    private val recent=linkedMapOf<String,Picker>()
    private var poolRef:List<Station>?=null
    private var guideRef:Map<String,List<Show>>?=null
    private val usable get()=a.mode==SportsCenter.MODE && !a.stopped && !a.isFinishing
    val needsLineup get()=a.lineup.channels.isEmpty()
    override val needsGuide get()=a.shows.isEmpty() && a.dayGuideLoading
    override val lookingUp get()=a.dayLookingUp
    override val canRetune get()=a.player?.playerError==null && a.player!=null && !retryPending && a.alertPair==null
    override val automatic get()=a.dayGuardian
    override fun allowed(b:Broadcast)=!a.director.switcher.blocked(b.station) && a.eventAllowed(b.station)
    override suspend fun recalled(g:Match):Broadcast?{
        val channels=a.lineup.channels
        val guide=a.shows
        val found=withContext(Dispatchers.IO){a.tunerMemory()?.dayFirst(g,channels,guide,System.currentTimeMillis())}?:return null
        return found.takeIf{usable && a.lineup.channels===channels && a.shows===guide && allowed(it)}
    }
    override fun remember(g:Match,s:Station){
        recent.remove(g.id)
        a.learnDayFeed(g,s)
    }
    override suspend fun resolve(g:Match)=choices(g).firstOrNull()
    override suspend fun choices(g:Match)=switchRows(g,null)
    override suspend fun recover(g:Match,prior:List<Broadcast>):List<Broadcast>{
        if(!usable)return emptyList()
        val channels=a.lineup.channels
        val guide=a.shows
        val wall=System.currentTimeMillis()
        val feeds=withContext(Dispatchers.Default){
            val pool=tuner.gamePool(channels,guide)
            val rows=tuner.sessionFeeds(g,pool,guide,wall,true,true,prior,channels,health::score)
            a.tunerMemory()?.rank(g,rows,wall,false)?:rows
        }
        if(!usable || a.lineup.channels!==channels || a.shows!==guide)return emptyList()
        return feeds.filter{it.current && allowed(it)}
    }
    override fun stillMatches(g:Match,b:Broadcast):Boolean{
        // The worker checks event, program and edition. A key handler only checks
        // current membership and expiry. A guide change cannot evict a healthy feed.
        return usable && (b.until?:Long.MAX_VALUE)>System.currentTimeMillis() &&
            tuner.contains(a.lineup.channels,b.station)
    }
    suspend fun switchRows(g:Match,previous:String?):List<Broadcast>{
        if(!usable)return emptyList()
        if(a.lineup.channels.isEmpty()){
            a.awaitLineupAndGuide(4000L)
            if(!usable || a.lineup.channels.isEmpty())return emptyList()
        }
        val channels=a.lineup.channels
        val guide=a.shows
        // Retain a manually confirmed Game Day preference even if the provider
        // never published the matchup. It cannot establish a different game.
        val rows=withContext(Dispatchers.Default){
            val choice=a.tunerMemory()?.dayChoice(g,channels,guide,System.currentTimeMillis())
            ensureActive()
            tuner.switchRows(a,g,channels,guide,System.currentTimeMillis(),previous,health,choice)
        }
        return if(usable && a.lineup.channels===channels && a.shows===guide)rows else emptyList()
    }
    fun switchTo(day:DayPreview,g:Match,b:Broadcast){
        if(!usable)return
        a.screen=target()
        a.director.switcher.start(GameSwitch.Route(b.station,g,null,b),preview=day)
    }
    override fun manualAllowed(g:Match,s:Station):Boolean =
        usable && s.url.isNotBlank() && !SportsEvidence.blockedEventStation(s) && a.eventAllowed(s) &&
            tuner.contains(a.lineup.channels,s)

    // Keep a bounded, immediately paintable first page. Full catalogs are returned
    // to the live picker only. Never let cached access outlive a policy or guide change.
    private fun cached(g:Match):Picker?{
        if(!usable || poolRef!==a.lineup.channels || guideRef!==a.shows)return null
        val wall=System.currentTimeMillis()
        return recent[g.id]?.takeIf{GameFinish.same(it.game,g) && it.game.start==g.start &&
            wall-it.at in 0..1200000L && g.canBrowseEarly(wall)==g.canBrowseEarly(it.at)}
    }
    override fun cachedCandidates(g:Match)=cached(g)?.rows.orEmpty().filter{a.eventAllowed(it.station)}
    override suspend fun discover(g:Match,best:List<Broadcast>)=discover(g,best){}
    override suspend fun discover(g:Match,best:List<Broadcast>,partial:(List<DayCandidate>)->Unit):List<DayCandidate>{
        if(!usable)return emptyList()
        if(a.lineup.channels.isEmpty()){
            a.awaitLineupAndGuide(5000L)
            if(!usable || a.lineup.channels.isEmpty())return emptyList()
        }
        if(a.shows.isEmpty() && a.dayGuideLoading){
            a.awaitLineupAndGuide(2500L)
            if(!usable)return emptyList()
        }
        for(pass in 0..1){
            val channels=a.lineup.channels
            val guide=a.shows
            if(channels.isEmpty())return emptyList()
            val wall=System.currentTimeMillis()
            if(poolRef!==channels || guideRef!==guide){
                recent.clear();poolRef=channels;guideRef=guide
            }
            val hit=cached(g)
            val allow=a.eventAllowedPredicate()
            fun valid()=usable && a.lineup.channels===channels && a.shows===guide
            var visible=emptyList<DayCandidate>()
            fun publish(rows:List<DayCandidate>){
                if(!valid())return
                visible=(rows.asSequence().take(64).filter{allow(it.station)}+visible.asSequence())
                    .distinctBy{it.station.url}.take(64).toList()
                if(visible.isNotEmpty())partial(visible)
            }
            if(hit!=null){
                publish(hit.rows)
                if(hit.complete && best.all{b->hit.rows.any{it.station==b.station && it.tier==DayTier.BEST}})
                    return cachedCandidates(g)
            }
            val memory=a.tunerMemory()
            // Make direct routes and a small local sample browsable even before the
            // full catalog scan completes; skip redundant work for small playlists.
            if(hit==null && channels.size>96){
                val quick=withContext(Dispatchers.Default){
                    val seed=best.map{it.station}+listOfNotNull(g.listing?.takeIf{it in channels})+channels.take(96)
                    DayDiscovery.find(g,seed,emptyMap(),wall,best,null){ensureActive()}
                }
                if(!valid())continue
                publish(quick)
            }
            val strong=if(GameFinish.selectable(g,wall)){
                val known=best.firstOrNull{it.segment==BroadcastMemory.DAY_CHOICE}?:recalled(g)
                listOfNotNull(known)+tuner.liveRows(g,channels,guide,wall,memory,health::score)
            }else emptyList()
            if(!valid())continue
            if(strong.isNotEmpty()){
                val strongRows=withContext(Dispatchers.Default){
                    DayDiscovery.find(g,strong.map{it.station},guide,wall,strong,memory){ensureActive()}
                }
                if(!valid())continue
                publish(strongRows)
            }
            val (rows,permitted)=withContext(Dispatchers.Default){
                val found=DayDiscovery.find(g,channels,guide,wall,strong,memory){ensureActive()}
                found to found.filter{allow(it.station)}
            }
            if(!valid()){
                if(pass==0)continue
                return emptyList()
            }
            if(rows.isNotEmpty() || (!a.dayLookingUp && guide.isNotEmpty())){
                if(recent.size>=6)recent.remove(recent.keys.first())
                recent[g.id]=Picker(g,wall,rows.take(512),rows.size<=512)
            }
            return permitted
        }
        return emptyList()
    }
    override fun open(b:Broadcast)=tune(b,false)
    override fun openManual(b:Broadcast)=tune(b,true)
    private fun tune(b:Broadcast,manual:Boolean):Boolean{
        if(a.mode!=SportsCenter.MODE || a.stopped || a.isFinishing ||
            !a.eventAllowed(b.station) || !manual && !allowed(b))return false
        a.screen=target()
        a.tune(b.station)
        return (a.player!=null || retryPending) && a.playing?.key==b.station.key
    }
    override fun volume(level:Float){a.player?.volume=level}
    override val retryPending get()=a.dayRetryPending
    override fun cancelLookup(){a.cancelDayListings()}
    override fun stop(){a.director.switcher.reset();a.release();a.playing=null}
}

/** A single focus owner survives score refreshes. Every switch invalidates outstanding work. */
internal class DayPreview(private val scope:CoroutineScope,private val player:DayPlayback,private val now:()->Long,
    private val display:(Boolean,String)->Unit,private val expand:(Boolean)->Unit){
    private var move:Job?=null
    private var request:Job?=null
    private var timeout:Job?=null
    private var attached=false
    val activeGame get()=game?.takeIf{attached}
    private var generation=0
    private var armed=false
    private var focusedAt=0L
    private var openedAt=0L
    private var lookupRunning=false
    private var guidePending=false
    private var waiting=false
    private var ready=false
    private var opened:Broadcast?=null
    // A manual handoff keeps the last good route, never a second connection.
    private var rollback:Broadcast?=null
    private var manual=false
    val pendingManual get()=manual
    private var validated=false
    private var verifiedPick:String?=null
    var onBroadcastChange:(()->Unit)?=null
    val currentRoute get()=opened
    val hasFrame get()=ready
    val searching get()=waiting || lookupRunning || resume?.isActive==true
    private var wantedFull=false
    private var due=0L
    private var routes=emptyList<Broadcast>()
    private val history=GuardianAttempt()
    private var resume:Job?=null
    private var blockedUntil=0L
    private var searchUntil=0L
    private fun elapsed()=android.os.SystemClock.elapsedRealtime()
    var channel:(Broadcast,Int,Int)->Unit={_,_,_->}
    var fullscreen=false;private set
    var game:Match?=null;private set
    val volume get()=1f
    fun select(g:Match,activate:Boolean,explicit:Boolean=false){
        if(game!=null && (g.id!=game?.id || game?.let{!ScoreVerification.same(it,g)}==true))clear()
        game=g
        if(attached)return // metadata only, including Final, until explicit exit or a different selection
        if(!GameFinish.selectable(g,now())){clear();return}
        if(activate && explicit && armed && opened==null && !lookupRunning && resume?.isActive!=true){
            due=elapsed();searchUntil=due+5000
            resolve()
        }else if(activate && !armed){
            armed=true
            focusedAt=elapsed();due=focusedAt+(if(explicit)0 else 250);searchUntil=due+5000
            resolve()
        }
    }
    private var deferredGuide:Job?=null
    fun guideChanged(){
        // Keep discovery live even while a healthy stream is pinned or no route is armed.
        onBroadcastChange?.invoke()
        if(!armed || opened!=null || !history.canSwitch() || player.retryPending || resume?.isActive==true)return
        val switching=move
        if(switching?.isActive!=true){
            // A burst of EPG publications cannot starve a match already in progress.
            if(lookupRunning){guidePending=true;return}
            if(waiting && elapsed()<due)return
            resolve();return
        }
        // Guide callbacks must not invalidate a manual game change. Coalesce bursts.
        if(deferredGuide?.isActive==true)return
        deferredGuide=scope.launch{
            val id=generation
            switching.join()
            deferredGuide=null
            if(isActive && id==generation)guideChanged()
        }
    }
    fun unfocused(){
        if(!attached && armed && opened==null && !wantedFull){
            lookupRunning=false;guidePending=false
            generation++;request?.cancel();timeout?.cancel();resume?.cancel();waiting=false;armed=false;player.cancelLookup()
            display(false,"")
        }
    }
    fun full(){
        if(fullscreen){leaveFull();return}
        val g=game?:return
        if(!attached && !GameFinish.selectable(g,now())){clear();return}
        wantedFull=true
        if(ready)promote() else if(!armed)select(g,true) else if(!waiting && opened==null)resolve()
    }
    private fun promote(){
        if(fullscreen || !wantedFull || !ready)return
        fullscreen=true;wantedFull=false
        player.volume(volume);expand(true);announce()
    }
    fun leaveFull(){
        move?.cancel();move=null
        wantedFull=false
        if(!fullscreen)return
        fullscreen=false;expand(false)
    }
    fun frame(){
        if(opened==null || game==null)return
        if(!ready){
            val frameAt=elapsed()
            android.util.Log.i("NiteOwlGameDay","First video frame: selectionMs="+(frameAt-focusedAt)+
                " sourceMs="+(frameAt-openedAt))
        }
        timeout?.cancel();ready=true;display(true,"")
        onBroadcastChange?.invoke()
        if(fullscreen)announce() else promote()
    }
    fun verified(key:String){
        if(opened?.station?.key!=key || !ready)return
        val route=opened?:return
        history.recovered(route.station.url);rollback=null;validated=true
        verifiedPick=route.station.url
        manual=false
        val g=game?:return
        player.remember(g,route.station)
    }
    fun recovering(){
        if(opened==null)return
        ready=false;display(false,"Reconnecting…");watch()
    }
    private fun watch(){
        timeout?.cancel()
        timeout=scope.launch{
            // A provider backoff can outlast first-frame timeout. Leave its owner in control.
            var checks=0
            do{delay(9500)}while(player.retryPending && ++checks<4)
            if(opened!=null && !ready)failed()
        }
    }
    private fun retire(){
        timeout?.cancel()
        if(opened!=null){
            opened=null
            try{player.stop()}catch(_:RuntimeException){android.util.Log.w("NiteOwlGameDay","Preview release failed")}
        }
        ready=false
    }
    private fun unavailable(){
        val message=if(routes.isEmpty())"No exact match • Select video to browse channels" else "Broadcast unavailable • Select video for alternatives"
        retire();leaveFull();display(false,message);onBroadcastChange?.invoke()
        // A one-feed outage can recover after Guardian's exclusion window.
        // Recheck fresh event evidence first, with no rapid retries or second stream.
        val retryChoice=verifiedPick?.let{!history.eligible(it,elapsed())}==true
        if(armed && player.automatic && history.canSwitch() && (retryChoice || routes.any{!history.eligible(it.station.url,elapsed())})){
            timeout?.cancel()
            timeout=scope.launch{
                delay(120_000L)
                if(armed && opened==null && !waiting && game?.let{attached || GameFinish.selectable(it,now())}==true)resolve()
            }
        }
    }
    fun clear(){
        history.stable()
        deferredGuide?.cancel();deferredGuide=null
        lookupRunning=false;guidePending=false
        generation++;request?.cancel();waiting=false;armed=false;attached=false;game=null;player.cancelLookup()
        retire();leaveFull()
        resume?.cancel();resume=null;routes=emptyList();rollback=null;manual=false;validated=false;verifiedPick=null
        display(false,"")
    }
    fun owns(uri:String)=opened?.station?.url==uri
    private fun available():List<Broadcast>{
        val wall=now()
        val g=game?:return emptyList()
        if(!attached && !GameFinish.selectable(g,wall))return emptyList()
        return routes.filter{it.current && (it.until?:Long.MAX_VALUE)>wall && (it.starts?:0L)<=wall &&
            history.eligible(it.station.url,elapsed()) && player.allowed(it) && player.stillMatches(g,it)}
    }
    private fun announce(){
        val b=opened?:return
        val rows=available()
        val index=rows.indexOfFirst{it.station.url==b.station.url}
        if(index>=0)channel(b,index+1,rows.size)
    }
    fun stations()=available().map{it.station}
    // Reuse the event tuner's ranked output. Browsing neither opens a URL nor
    // modifies Guardian history. Recheck EPG and access again on explicit selection.
    fun broadcasts()=available()
    suspend fun refreshBroadcasts(match:Match){
        val token=generation
        val initial=opened?:return
        if(!ready || !attached || player.retryPending || resume?.isActive==true)return
        val rows=try{withTimeoutOrNull(3500){player.recover(match,routes)}}
            catch(e:CancellationException){throw e}catch(_:Exception){null}
        if(token!=generation || initial!==opened || rows.isNullOrEmpty() ||
            game?.let{GameFinish.same(it,match)}!=true || onBroadcastChange==null)return
        val fresh=rows.distinctBy{it.station.url}
        if(fresh!=routes){routes=fresh;onBroadcastChange?.invoke()}
    }
    private suspend fun firstChoices(g:Match):List<Broadcast>{
        val recalled=player.recalled(g)
        if(recalled!=null && history.eligible(recalled.station.url,elapsed()) && player.allowed(recalled) && player.stillMatches(g,recalled))
            return listOf(recalled)
        if(player is DayPlayer)return player.switchRows(g,opened?.station?.url)
        return player.choices(g)
    }
    fun hasWarmCache(match:Match):Boolean = player.cachedCandidates(match).isNotEmpty()
    fun cycleBroadcast(direction:Int,missing:()->Unit){
        val current=game?:return
        if(!fullscreen || elapsed()<blockedUntil || resume?.isActive==true)return
        fun step(rows:List<Broadcast>):Boolean{
            if(rows.size<2)return false
            val idx=rows.indexOfFirst{it.station.url==opened?.station?.url}
            val next=rows[(if(idx<0)0 else idx+direction+rows.size)%rows.size]
            if(owns(next.station.url))return false
            rollback=opened
            start(next,true)
            return true
        }
        if(step(available()))return
        move?.cancel()
        val owner=generation
        move=scope.launch{
            val fresh=try{withTimeoutOrNull(4000L){player.recover(current,routes)}}
                catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(!isActive || !fullscreen || generation!=owner || game?.let{GameFinish.same(it,current)}!=true)return@launch
            if(!fresh.isNullOrEmpty())routes=(routes+fresh).distinctBy{it.station.url}
            if(!step(available()))missing()
        }
    }
    fun cachedCandidates(match:Match):List<DayCandidate>{
        val cached=player.cachedCandidates(match)
        if(cached.isNotEmpty() || game?.let{GameFinish.same(it,match) && it.start==match.start}!=true)return cached
        // Reuse the active route without reading the guide on the UI thread.
        // The worker can upgrade the label once it has checked current listings.
        return broadcasts().take(8).map{b->
            DayCandidate(b.station,DayTier.BEST,if(b.segment==BroadcastMemory.DAY_CHOICE)
                "Previously played for this game" else "Event match",b.station.name.lowercase())
        }
    }
    suspend fun discover(match:Match)=discover(match){}
    suspend fun discover(match:Match,partial:(List<DayCandidate>)->Unit):List<DayCandidate>{
        val same=game?.let{GameFinish.same(match,it) && it.start==match.start}==true
        return player.discover(match,if(same)broadcasts() else emptyList(),partial)
    }
    /** The explicit selector is independent of the automatic evidence threshold.
     * A CHECK route never becomes a confirmed fallback merely by being displayed. */
    fun pick(match:Match,candidate:DayCandidate):Boolean{
        val current=game?:match
        val s=candidate.station
        if(!GameFinish.same(current,match) || current.start!=match.start ||
            (!attached && !GameFinish.selectable(current,now()) && !current.canBrowseEarly(now())) ||
            elapsed()<blockedUntil || !player.manualAllowed(current,s))return false
        if(owns(s.url) && resume?.isActive!=true){
            if(validated){verifiedPick=s.url;player.remember(current,s)}else manual=true
            return true
        }
        generation++
        move?.cancel();move=null;request?.cancel();resume?.cancel();resume=null
        deferredGuide?.cancel();deferredGuide=null;timeout?.cancel();player.cancelLookup()
        waiting=false;lookupRunning=false;guidePending=false
        game=current;armed=true;wantedFull=false;focusedAt=elapsed()
        due=focusedAt;searchUntil=due+5000L
        if(ready)rollback=opened
        val route=routes.firstOrNull{it.station==s && it.current && player.stillMatches(current,it)}
            ?:Broadcast(s,candidate.reason,availability=AirStatus.CHECK)
        start(route,true)
        return attached && opened===route && resume?.isActive!=true
    }
    fun tuneStation(station:Station):Boolean{
        if(!fullscreen)return false
        return selectBroadcast(game?:return false,station)
    }
    fun selectBroadcast(match:Match,station:Station):Boolean{
        val current=game?:return false
        if(!GameFinish.same(match,current) || elapsed()<blockedUntil || resume?.isActive==true || player.retryPending)return false
        val route=available().find{it.station.url==station.url && it.station.key==station.key}?:return false
        if(owns(route.station.url)){
            if(validated){verifiedPick=route.station.url;player.remember(current,route.station)}else manual=true
            return true
        }
        if(!ready || !attached)return false
        move?.cancel();move=null
        rollback=opened
        start(route,true)
        return true
    }

    var routeChanged:((Match)->Unit)?=null
    fun cancelMove(){move?.cancel();move=null}
    fun highlight(target:Match,latest:()->Match?,missing:()->Unit):Boolean{
        val driver=player as? DayPlayer?:return false
        val previous=opened?:return false
        if(!attached || !driver.canRetune || resume?.isActive==true)return false
        cancelMove()
        val token=generation
        focusedAt=elapsed()
        move=scope.launch{
            val rows=try{withTimeoutOrNull(6500L){driver.switchRows(target,previous.station.url)}}
                catch(e:CancellationException){throw e}catch(_:Exception){null}
            if(!isActive || generation!=token || previous!==opened)return@launch
            val g=latest()?.takeIf{GameFinish.same(it,target) && it.start==target.start && GameFinish.selectable(it,now())}?:return@launch
            val next=rows?.firstOrNull()
            if(next==null){missing();return@launch}
            driver.switchTo(this@DayPreview,g,next)
        }
        return true
    }
    // UI binding only. GameSwitch owns the media item, first-frame deadline,
    // fallback and rollback for both the Home rail and the scoreboard.
    fun changed(route:GameSwitch.Route){
        val next=route.game?:return
        val feed=route.feed?:return
        generation++;request?.cancel();timeout?.cancel();resume?.cancel();resume=null
        waiting=false;lookupRunning=false;guidePending=false
        rollback=null;manual=false;validated=false;verifiedPick=null
        history.stable()
        game=next;opened=feed;openedAt=elapsed()
        ready=false;armed=true;attached=true;routes=listOf(feed);due=openedAt;searchUntil=due+5000L
        routeChanged?.invoke(next)
        display(false,"Switching Broadcast…")
        onBroadcastChange?.invoke()
    }

    // Resolve with the existing stream still attached. Recheck the filtered list and the
    // event identity after asynchronous guide work before handing off the one lease.
    fun cycle(direction:Int,events:()->List<HomeEvent>,commit:(Match)->Unit,missing:()->Unit,dashboard:Boolean=false){
        val wide=fullscreen
        val current=game?:return
        if((!wide && !dashboard) || elapsed()<blockedUntil || resume?.isActive==true)return
        move?.cancel()
        val owner=generation
        val began=elapsed()
        move=scope.launch{
            for(row in LiveOrder.cycle(events(),current.id,direction,now())){
                val g=row.game?:continue
                val remaining=6000L-(elapsed()-began)
                if(remaining<=0L)break
                val feeds=try{withTimeoutOrNull(remaining.coerceAtMost(3000L)){firstChoices(g)}?:continue}
                    catch(e:CancellationException){currentCoroutineContext().ensureActive();continue}catch(_:Exception){continue}
                if(!isActive || fullscreen!=wide || game?.id!=current.id || generation!=owner)return@launch
                val next=events().firstOrNull{it.id==row.id && it.live}?.game?:continue
                if(!ScoreVerification.same(g,next) || g.start!=next.start || !GuardianPro.live(next,now()))continue
                if(player is DayPlayer && feeds.isNotEmpty()){
                    focusedAt=began
                    player.switchTo(this@DayPreview,next,feeds.first())
                    return@launch
                }
                val valid=feeds.filter{it.current && !owns(it.station.url) && (it.starts?:0)<=now() &&
                    (it.until?:Long.MAX_VALUE)>now() && history.eligible(it.station.url,elapsed()) && player.allowed(it)}
                    .distinctBy{it.station.url}
                if(valid.isEmpty())continue
                lookupRunning=false;guidePending=false
                generation++;request?.cancel();waiting=false
                focusedAt=began
                rollback=null;verifiedPick=null;attached=false;armed=true;routes=valid;game=next;due=elapsed();searchUntil=due+5000
                commit(next)
                start(valid.first())
                return@launch
            }
            if(isActive && fullscreen==wide && generation==owner)missing()
        }
    }
    fun failed(cooldown:Long=0L){
        val target=opened?:return
        if(resume?.isActive==true)return
        history.fail(target.station.url,elapsed())
        lookupRunning=false;guidePending=false
        generation++;request?.cancel();waiting=false
        if(cooldown>0)blockedUntil=maxOf(blockedUntil,elapsed()+cooldown)
        recovering()
        display(false,"Switching Broadcast…")
        // Yield out of the Media3 callback before releasing the player.
        resume=scope.launch{
            yield()
            if(opened!==target)return@launch
            retire()
            val original=rollback
            rollback=null
            delay((blockedUntil-elapsed()).coerceAtLeast(0))
            resume=null
            // A failed user choice should first return to the previously working
            // feed, even when automatic alternatives are disabled by preference.
            if(original!=null){
                val back=available().firstOrNull{it.station.url==original.station.url}
                if(back!=null){start(back);return@launch}
                val active=game
                if(active!=null && original.station.url!=target.station.url &&
                    history.eligible(original.station.url,elapsed()) && player.manualAllowed(active,original.station)){
                    start(original,manualOpen=true);return@launch
                }
            }
            if(!player.automatic || !history.canSwitch()){unavailable();return@launch}
            history.switched()
            val next=available().firstOrNull()
            if(next!=null && cooldown==0L){
                GuardianActivity.note(GuardianActivity.Signal.ALT);start(next)
            }else resolve()
        }
    }
    private fun start(b:Broadcast,explicit:Boolean=false,manualOpen:Boolean=explicit){
        if(explicit)history.stable()
        manual=explicit;validated=false
        val switching=opened!=null || fullscreen
        // PlayerActivity.tune replaces a MediaItem in the current player and account lease.
        // A failed source still retires fully through the Guardian path.
        if(opened!=null && player.canRetune){
            timeout?.cancel();ready=false
        }else retire()
        opened=b;openedAt=elapsed()
        display(false,if(switching)"Switching Broadcast…" else "Finding Broadcast…")
        val started=try{(if(manualOpen)player.openManual(b) else player.open(b)).also{if(it)player.volume(volume)}}catch(_:RuntimeException){false}
        if(!started){failed();return}
        if(!ready)watch()
        attached=true
        onBroadcastChange?.invoke()
        if(fullscreen)announce()
    }
    private fun resolve(){
        val id=++generation
        request?.cancel()
        waiting=true
        request=scope.launch{
            delay((maxOf(due,blockedUntil)-elapsed()).coerceAtLeast(0))
            val g=game?:return@launch
            if(!attached && !GameFinish.selectable(g,now())){clear();return@launch}
            if(opened==null)display(false,"Finding Broadcast…")
            lookupRunning=true
            val result=try{withTimeoutOrNull(3000L){
                if(!attached)firstChoices(g) else {
                    // A confirmed user choice can be the only usable route when the guide
                    // is incomplete. After cooldown, recheck the game, provider and access.
                    val url=verifiedPick
                    val saved=if(url!=null && history.eligible(url,elapsed()))player.recalled(g)?.takeIf{
                        it.station.url==url && player.allowed(it) && player.stillMatches(g,it)
                    }else null
                    if(saved!=null)listOf(saved) else player.recover(g,routes)
                }
            }}
                catch(e:CancellationException){currentCoroutineContext().ensureActive();null}catch(_:Exception){null}
            if(!isActive || generation!=id)return@launch
            lookupRunning=false;waiting=false
            val changed=guidePending;guidePending=false
            // A metadata timeout alone is not a playback error.
            if(result==null && opened?.let{player.allowed(it) && (it.until?:Long.MAX_VALUE)>now()}==true)return@launch
            if(result.isNullOrEmpty() && changed && elapsed()<searchUntil){
                delay(80);if(isActive && generation==id)resolve()
                return@launch
            }
            if(!result.isNullOrEmpty() || !attached && routes.isEmpty())routes=result.orEmpty().distinctBy{it.station.url}
            val rows=available()
            val existing=rows.firstOrNull{owns(it.station.url)}
            when{
                existing!=null->opened=existing
                rows.isNotEmpty()->start(rows.first())
                player.lookingUp && (player !is DayPlayer || player.needsLineup || player.needsGuide) && elapsed()<searchUntil->{
                    retire();display(false,"Finding Broadcast…")
                    // Guide publication normally wakes us immediately. Do not rescan
                    // the identical lineup on a fixed polling interval.
                    val remaining=(searchUntil-elapsed()).coerceAtLeast(0)
                    delay(remaining)
                    if(isActive && generation==id){
                        waiting=false
                        if(player.lookingUp)unavailable() else resolve()
                    }
                }
                else->unavailable()
            }
        }
    }
}
