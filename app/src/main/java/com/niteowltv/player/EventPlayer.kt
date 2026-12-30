package com.niteowltv.player

import android.app.*
import android.content.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import androidx.media3.ui.PlayerView
import androidx.work.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.withLock

/** Hand off only an opaque token to Android. Never parcel a playlist URL, login or entire guide. */
internal data class EventRequest(val title:String,val game:Match?=null,val fight:Fight?=null,
                                val live:Boolean=false,val choice:Broadcast?=null,val info:String="",
                                val rail:List<HomeEvent> = emptyList(),val filter:String=ScheduleSports.ALL,val day:Long=0L){
    val key=UUID.randomUUID().toString()
    fun open(host:Activity){
        register(this)
        host.startActivity(Intent(host,PlayerActivity::class.java).putExtra("mode","event").putExtra("event-token",key))
    }
    companion object {
        private val activeRequests=linkedMapOf<String,EventRequest>()
        var latest:EventRequest?=null
        var lastHomeKey:String?=null
        @Synchronized fun register(request:EventRequest){
            latest=request
            activeRequests.remove(request.key)
            activeRequests[request.key]=request
            while(activeRequests.size>6)activeRequests.remove(activeRequests.keys.first())
        }
        @Synchronized fun find(token:String?):EventRequest?{
            if(token.isNullOrBlank())return null
            return activeRequests[token]?:latest?.takeIf{it.key==token}
        }
        @Synchronized fun remove(token:String){
            activeRequests.remove(token)
            if(latest?.key==token)latest=activeRequests.values.lastOrNull()
        }
    }
}

// Both Elite entry points share the same Media3 surface, event evidence and category order.
internal fun sportsVideo(host:PlayerActivity)=PlayerView(host).apply{
    PictureOutput.guard(this)
    useController=false
    setOnClickListener{host.playbackMenu()}
    controllerAutoShow=false
    setShowSubtitleButton(true)
    isFocusable=true
}

internal class EventTuner{
    private class Evidence(val match:Match,val at:Long,val rows:List<Broadcast>)
    private class Pool(val channels:List<Station>){
        val matchLock=kotlinx.coroutines.sync.Mutex()
        var matchedGuide:Map<String,List<Show>>?=null
        val matches=linkedMapOf<String,Evidence>()
        val named=ArrayList<Station>()
        val short=ArrayList<Station>()
        val extra8k=ArrayList<Station>()
        val keys=HashMap<String,Station>()
        class Listing(val guide:Map<String,List<Show>>,val rows:List<Station>)
        @Volatile var listing:Listing?=null
    }
    companion object{
        private val gate=kotlinx.coroutines.sync.Mutex()
        private var shared=java.lang.ref.WeakReference<Pool>(null)
        private val lookup=Regex("""(?i)\b(?:sports?|league|pay|p[ ._-]*p[ ._-]*v|nba|nfl|nhl|mlb|wnba|ncaa|ncaaf|ncaa[fbmw]?[_ .\-/]*p[ ._-]*p[ ._-]*v|p[ ._-]*p[ ._-]*v[_ .\-/]*ncaa[fbmw]?|espn|tnt|tbs|nbc|abc|fox|cbs|live|event|game|match|feed|fs[12]|rsn|sunday|pass|ticket|soccer|football|basketball|hockey|baseball|mls|ufc|mma|boxing|[wk][a-z]{3})\d*\b|^\d+$""")
    }
    @Volatile private var current:Pool?=null
    // Both entry points borrow the same immutable playlist index. A guide update
    // joins only known listing keys and never reparses every provider label.
    suspend fun gamePool(channels:List<Station>,guide:Map<String,List<Show>>):List<Station> {
        currentCoroutineContext().ensureActive()
        current?.takeIf{it.channels===channels}?.listing?.takeIf{it.guide===guide}?.let{return it.rows}
        return withContext(Dispatchers.Default){gate.withLock{
            val pool=current?.takeIf{it.channels===channels}?:shared.get()?.takeIf{it.channels===channels}?:Pool(channels).also{index->
                val groups=HashMap<String,Boolean>()
                for((i,s) in channels.withIndex()){
                    if(i and 255==0)ensureActive()
                    index.keys[s.key]=s
                    if(GameBroadcasts.hasMatchup(s))index.named.add(s)
                    else if(s.streamId.isNotBlank()){
                        val indexed=groups.getOrPut(s.group){lookup.containsMatchIn(s.group)} || lookup.containsMatchIn(s.name) ||
                            (s.name!=s.guideName && lookup.containsMatchIn(s.guideName))
                        if(indexed)index.short.add(s)
                        else if(EventPriority.has8kName(s) || ('8' in s.group && EventPriority.ppv8kCategory(SportsEvidence.text(s.group))))
                            index.extra8k.add(s)
                    }
                }
                shared=java.lang.ref.WeakReference(index)
            }
            current=pool
            if(pool.listing?.guide!==guide){
                val rows=LinkedHashSet(pool.named)
                var n=0
                for((key,items) in guide){
                    if(n++ and 255==0)ensureActive()
                    if(items.isNotEmpty())pool.keys[key]?.let{rows.add(it)}
                }
                pool.listing=Pool.Listing(guide,rows.toList())
            }
            checkNotNull(pool.listing).rows
        }}
    }
    fun contains(channels:List<Station>,s:Station):Boolean{
        val index=current?.takeIf{it.channels===channels}
        return if(index==null)s in channels else index.keys[s.key]==s
    }
    // Home switching, Home live startup and Game Day share indexed matching, including
    // simultaneous selector requests. Never cache access decisions or a quality score.
    suspend fun liveRows(g:Match,channels:List<Station>,guide:Map<String,List<Show>>,now:Long,
                         memory:BroadcastMemory?,
                         quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0}):List<Broadcast> =
        withContext(Dispatchers.Default){
            if(!GameFinish.selectable(g,now))return@withContext emptyList()
            val stations=gamePool(channels,guide)
            val pool=current?.takeIf{it.channels===channels}
            fun scan()=EventCoverage.evidence(g,stations,guide,now,true,false){ensureActive()}
            val rows=if(pool==null)scan() else pool.matchLock.withLock{
                if(pool.matchedGuide!==guide){
                    pool.matches.clear()
                    pool.matchedGuide=guide
                }
                val hit=pool.matches[g.id]?.takeIf{entry->
                    entry.match==g && now-entry.at in 0..(if(entry.rows.isEmpty())1000L else 15000L) &&
                        (now>=g.start)==(entry.at>=g.start) && entry.rows.all{b->
                            (b.until?:Long.MAX_VALUE)>now &&
                                GuideWindow.program(guide[b.station.key].orEmpty(),now)?.end==b.until
                        }
                }
                hit?.rows?:scan().also{
                    ensureActive()
                    if(it.isNotEmpty() || guide.isNotEmpty()){
                        if(pool.matches.size>=12)pool.matches.remove(pool.matches.keys.first())
                        pool.matches[g.id]=Evidence(g,now,it)
                    }
                }
            }
            ensureActive()
            val favorite=EventPriority.preferred(g,now)
            val ranked=EventPriority.day(EventCoverage.rank(rows,g.league){key->
                quality(key)+(if(key==favorite)3 else 0)
            },g.league)
            if(memory==null || ranked.size<2)ranked
            else memory.rank(g,ranked,now,true)
        }

    // Extracted from Home Live & Upcoming Sports. The UI supplies a target game,
    // the current URL and, if present, a user-confirmed station. All automatic
    // switches take this exact path. Neither UI waits for short listings here.
    suspend fun switchRows(a:PlayerActivity,g:Match,channels:List<Station>,guide:Map<String,List<Show>>,
                           now:Long,previous:String?,health:GuardianReliability,choice:Broadcast?=null):List<Broadcast> =
        withContext(Dispatchers.Default){
            val memory=a.tunerMemory()
            val saved=(choice?:memory?.first(g,channels,guide,now))?.takeIf{
                it.station.url!=previous && a.eventAllowed(it.station) && !a.director.switcher.blocked(it.station)}
            val rows=if(saved!=null)listOf(saved) else liveRows(g,channels,guide,now,memory,health::score)
            rows.filter{it.current && it.station.url!=previous &&
                !a.director.switcher.blocked(it.station) && a.eventAllowed(it.station)}
        }
    fun lookups(g:Match,channels:List<Station>,guide:Map<String,List<Show>>,wall:Long,fallback:Station?):List<Station>{
        // Keep the exact M08.2 short-guide pool for NBA. Extra entries still need event proof.
        val pool=current?.takeIf{it.channels===channels}
        val candidates=when{
            pool==null->channels
            pool.extra8k.isEmpty() || SportsEvidence.text(g.league)=="nba"->pool.short
            else->pool.short+pool.extra8k
        }
        return EventPriority.dayLookups(g,candidates.filter{GuideWindow.program(guide[it.key].orEmpty(),wall)==null},fallback)
    }
    fun feeds(g:Match,stations:List<Station>,guide:Map<String,List<Show>>,at:Long,live:Boolean,
              quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0})=
        sessionFeeds(g,stations,guide,at,live,false,emptyList(),stations,quality)
    fun sessionFeeds(g:Match,stations:List<Station>,guide:Map<String,List<Show>>,at:Long,live:Boolean,
                     active:Boolean,prior:List<Broadcast>,lineup:List<Station> = stations,
                     quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0}):List<Broadcast>{
        val favorite=EventPriority.preferred(g,at)
        val score:(String)->Int={key->quality(key)+(if(key==favorite)3 else 0)}
        val fresh=EventCoverage.matching(g,stations,guide,at,live,active,score)
        val retained=if(active)EventCoverage.retained(prior,lineup,guide,at) else emptyList()
        val feeds=if(retained.isEmpty())fresh else EventCoverage.rank((fresh+retained).distinctBy{it.station.url},g.league,score)
        return if(live)EventPriority.day(feeds,g.league) else feeds
    }
}

internal class EventPlayer(private val a:PlayerActivity,private val event:EventRequest){
    private var attempt=GuardianAttempt()
    private val health=GuardianReliability()
    private var selected=event.choice
    private var matched=emptyList<Broadcast>()
    private var work:Job?=null
    private var boundary:Job?=null
    private var dialog:AlertDialog?=null
    private var revision=0
    private var resolving=false
    private val notice=a.label("Checking broadcasts…").apply{gravity=Gravity.CENTER}
    private val screen=sportsVideo(a)
    private val frame=FrameLayout(a).apply{
        setBackgroundColor(android.graphics.Color.BLACK)
        addView(screen,-1,-1);addView(notice,-1,-1)
    }
    fun restore(){
        a.screen=screen
        a.setContentView(frame)
        screen.useController=false;screen.requestFocus()
        selected?.let(::arm)
    }
    // A manual request has its own channel picker. Neither opening the picker nor
    // updating the guide requires a live flag, a countdown, or a working decoder.
    private var early=if(!event.live && event.choice==null)
        event.game?.takeIf{it.canBrowseEarly() }?:event.fight?.takeIf{
            it.state in setOf("UPCOMING","UNCONFIRMED","DELAYED","AWAITING UPDATE")
        }?.pregame() else null
    private var picker:Dialog?=null
    private var earlyRefresh:(()->Unit)?=null
    private fun openManualPicker(target:Match,exitOnDismiss:Boolean){
        if(picker?.isShowing==true || a.isFinishing || a.isDestroyed)return
        notice.visibility=View.GONE
        val reminder:(()->Unit)?=if(event.game!=null && !target.dateOnly && target.start>System.currentTimeMillis())
            ({GameAlert.show(a,target.asEvent(System.currentTimeMillis()))}) else null
        picker=DayBroadcasts.openEarly(SportsSkin(a),target,find={
            if(a.lineup.channels.isEmpty() || a.shows.isEmpty())load()
            val stations=a.lineup.channels
            val guide=a.shows
            val memory=a.tunerMemory()
            val allow=a.eventAllowedPredicate()
            withContext(Dispatchers.Default){
                DayDiscovery.find(target,stations,guide,System.currentTimeMillis(),emptyList(),memory){ensureActive()}
                    .filter{allow(it.station)}
            }
        },choose={candidate->
            val s=candidate.station
            if(a.stopped || a.isFinishing || !a.eventAllowed(s) ||
                s.url.isBlank() || SportsEvidence.blockedEventStation(s) || s !in a.lineup.channels)false
            else{
                val same=a.player!=null && selected?.station==s && a.playing==s
                manualKey=s.key
                selected=Broadcast(s,candidate.reason,availability=AirStatus.CHECK)
                if(!same){
                    a.release()
                    a.tune(s)
                }
                true
            }
        },closed={
            picker=null
            earlyRefresh=null
            if(exitOnDismiss && selected==null && !a.isFinishing && !a.isDestroyed)a.finish()
        },reminder=reminder,onReady={hook->earlyRefresh=hook})
    }
    private fun browseEarly(){
        val g=early?:return
        openManualPicker(g,exitOnDismiss=true)
    }
    fun acceptPregame(station:Station):Boolean{
        val g=early?:return false
        if(manualKey==station.key && selected?.station==station){
            manualKey=null
            a.learnDayFeed(g,station)
        }
        return true
    }
    fun start(){
        restore()
        if(early!=null)browseEarly() else {resolve();observeRail()}
    }
    fun channels(){
        if(early!=null){browseEarly();return}
        if(dialog!=null || resolving)return
        work=a.scope.launch{
            val rows=options()
            if(a.stopped || a.isFinishing || a.mode!="event" || dialog!=null)return@launch
            if(rows.isEmpty())a.message("No matching broadcasts available") else choose(rows,true)
        }
    }
    private suspend fun load(){
        if(a.sources.isEmpty()){
            val saved=withContext(Dispatchers.IO){runCatching{a.vault.get()}.getOrDefault(emptyList())}
            if(a.stopped || a.isFinishing)return
            if(saved.isNotEmpty()){
                a.sources=saved
                a.active=a.pref.getInt("active",0).coerceIn(0,saved.lastIndex)
            }
        }
        val src=a.sources.getOrNull(a.active)?:return
        val feed=if(a.lineup.channels.isNotEmpty())a.lineup else ChannelStartup.saved(a,src)?:try{ChannelStartup.fresh(a,src)}
            catch(e:CancellationException){throw e}catch(_:Exception){return}
        if(a.stopped || a.isFinishing || a.sources.getOrNull(a.active)!=src)return
        a.lineup=feed
        GuideSync.remember(src,feed)
        val data=withContext(Dispatchers.IO){
            GuideSync.current(a,src)?.snapshot?.takeIf{it.saved>0}?:runCatching{
                val k=GuideSync.cacheIdentity(a,src,feed.guide)
                GuideCache(a.cacheDir,k).read(System.currentTimeMillis())?.also{GuideSync.adopt(a,src,feed,it,k)}
            }.getOrNull()
        }
        a.shows=GuideSync.current(a,src)?.snapshot?.entries?:data?.entries.orEmpty()
        if(a.shows.isEmpty() && withContext(Dispatchers.IO){runCatching{GuideSync.hasGuide(a,src,feed.guide)}.getOrDefault(false)}){
            GuideSync.care(a,src)
            val updated=withTimeoutOrNull(2500L){
                GuideSync.latest.firstOrNull{it!=null && it.source==src && it.snapshot.entries.isNotEmpty()}
            }
            if(updated!=null && !a.stopped && !a.isFinishing && a.sources.getOrNull(a.active)==src){
                a.shows=updated.snapshot.entries
            }
        }
    }
    private var game=event.game
    private var fight=event.fight
    private val scores by lazy{ScheduleStore(a.cacheDir)}
    private var rail=event.rail
    private var railJob:Job?=null
    private var moving:Job?=null
    private val tuner=EventTuner()
    private var manualKey:String?=null
    fun verified(station:Station):Boolean{
        val manual=manualKey==station.key && selected?.station?.key==station.key
        manualKey=null
        return manual
    }
    fun currentFeed()=selected
    fun currentFight()=fight
    fun remember(){
        if(event.rail.isNotEmpty())EventRequest.lastHomeKey=game?.let{"game:"+it.id}?:fight?.let{"fight:"+it.id}
    }
    fun scores(rows:List<Match>){
        val old=game?:return
        rows.firstOrNull{it.id==old.id && it.verifiedAt>=old.verifiedAt && ScoreVerification.same(old,it)}?.let{game=ScoreVerification.reconcile(old,it)}
    }
    private var channel:Station?=null
    val channelOnly get()=channel!=null
    fun pickStation(s:Station){
        remember();pause();early=null
        game=null;fight=null;selected=null;matched=emptyList();channel=s
        a.tune(s)
    }
    fun change(route:GameSwitch.Route){
        early=null
        channel=if(route.game==null && route.fight==null)route.station else null
        work?.cancel();boundary?.cancel();revision++;resolving=false;attempt=GuardianAttempt()
        if(game?.id!=route.game?.id)matched=emptyList()
        manualKey=null;game=route.game;fight=route.fight
        if(channelOnly){selected=null;return}
        selected=route.feed?:EventCoverage.option(route.station,a.now(route.station),"Live game")
        selected?.let(::arm)
    }
    private fun observeRail(){
        if(event.rail.isEmpty() || railJob?.isActive==true)return
        railJob=a.scope.launch{
            val service=withContext(Dispatchers.IO){HomeEvents(a)}
            val tracked=event.rail.filter{it.game!=null && it.phase!=2}.mapTo(linkedSetOf()){it.league}
            val fights=event.rail.mapNotNull{it.combat}
            if(fights.isNotEmpty())launch{
                val store=withContext(Dispatchers.IO){FightStore(a)}
                while(isActive){
                    delay(15000)
                    if(PlaybackBudget.busy())continue
                    val updates=store.refreshActive(rail.mapNotNull{it.combat}).associateBy{it.id}
                    val now=System.currentTimeMillis()
                    rail=rail.map{old->
                        val f=if(old.fight)updates[old.id]?.let{GuardianPro.verified(it,now)} else null
                        if(f==null)old else old.copy(combat=f,live=f.state.endsWith("LIVE"))
                    }.sortedWith(HomeEvents.order)
                    fight?.let{f->updates[f.id]?.let{fight=it}}
                }
            }
            if(tracked.isEmpty())return@launch
            scores.observe(event.day,listOfNotNull(game?.league).toSet(),tracked){fresh,partial->
                scores(fresh.events)
                val changed=withContext(Dispatchers.Default){
                    service.games(fresh,event.day).filter{ScheduleSports.includes(event.filter,it.league)}
                }
                val existing=rail
                val merged=(changed+if(partial)existing else existing.filter{it.fight || it.league !in tracked})
                    .distinctBy{it.fight to it.id}.sortedWith(HomeEvents.order)
                rail=GameFinish.retain(merged,existing,game,System.currentTimeMillis())
            }
        }
    }
    fun remote(e:KeyEvent):Boolean{
        if(early!=null || event.rail.isEmpty() || e.keyCode!=KeyEvent.KEYCODE_DPAD_LEFT && e.keyCode!=KeyEvent.KEYCODE_DPAD_RIGHT)return false
        if(e.action!=KeyEvent.ACTION_DOWN || e.repeatCount>0 || a.director.switcher.busy || resolving || moving?.isActive==true || dialog!=null)return true
        val previous=selected?:return true
        val current=game?.id?:fight?.id?:return true
        val step=if(e.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT)1 else -1
        val rows=rail
        val oldPlayer=a.player
        val channels=a.lineup.channels
        val listings=a.shows
        moving=a.scope.launch{
            val choices=LiveOrder.cycle(rows,current,step,System.currentTimeMillis())
            for(item in choices){
                val now=System.currentTimeMillis()
                val options=item.game?.let{g->
                    tuner.switchRows(a,g,channels,listings,now,previous.station.url,health)
                }?:withContext(Dispatchers.Default){
                    item.combat?.let{EventCoverage.fights(listOf(it),channels,listings,now,includeListings=true)[it.id]}
                        .orEmpty().filter{it.current}
                }
                if(a.stopped || a.isFinishing || !a.directorReady() || oldPlayer!==a.player || previous!==selected ||
                    channels!==a.lineup.channels || listings!==a.shows)return@launch
                val next=options.firstOrNull{it.station.url!=previous.station.url && !a.director.switcher.blocked(it.station) && a.eventAllowed(it.station)}?:continue
                val fresh=rail.firstOrNull{it.id==item.id && it.live}?:continue
                a.director.switcher.start(GameSwitch.Route(next.station,fresh.game,fresh.combat,next))
                return@launch
            }
            if(a.player===oldPlayer)a.message("No other confirmed live broadcast available")
        }
        return true
    }
    fun matchForDirector()=game
    fun score()=game?.let{GuardianPro.score(it)}?:fight?.let{GuardianPro.verified(it,System.currentTimeMillis()).state}.orEmpty()
    private var lookupGame:String?=null
    private suspend fun options(recovery:Boolean=false,recall:Boolean=false):List<Broadcast>{
        val check=System.currentTimeMillis()
        // A still-fresh verified snapshot can be used immediately. Never extend its verification time.
        val ttl=GuardianPro.FRESH_MS-5000
        game?.takeIf{!recovery && it.state!="post" && check-it.verifiedAt>ttl && it.league in Scoreboards.feeds}?.let{old->
            scores.load(old.start,setOf(old.league),old.league){}.events.firstOrNull{it.id==old.id && ScoreVerification.same(old,it)}?.let{game=ScoreVerification.reconcile(old,it)}
        }
        fight?.takeIf{check-it.verifiedAt>ttl}?.let{fight=FightStore(a).refreshActive(listOf(it)).singleOrNull()}
        val now=System.currentTimeMillis()
        val channels=a.lineup.channels
        val guide=a.shows
        if(recall && !recovery && event.live && game!=null && selected==null){
            val g=game!!
            val saved=withContext(Dispatchers.IO){a.tunerMemory()?.first(g,channels,guide,now)}
            if(saved!=null && channels===a.lineup.channels && guide===a.shows && a.eventAllowed(saved.station) &&
                !a.director.switcher.blocked(saved.station) && attempt.eligible(saved.station.url,android.os.SystemClock.elapsedRealtime())){
                matched=listOf(saved)
                return matched
            }
        }
        val pool=if(game!=null)tuner.gamePool(channels,guide) else channels
        val rows=withContext(Dispatchers.Default){
            game?.let{tuner.sessionFeeds(it,pool,guide,now,event.live || selected?.current==true,
                active=selected?.current==true,prior=matched,lineup=channels,quality=health::score).let{rows->
                    if(rows.size<2)rows else a.tunerMemory()?.rank(it,rows,now,recall && !recovery)?:rows
                }}
                ?:fight?.let{f->
                    EventCoverage.fights(listOf(f),channels,guide,now,includeListings=true)[f.id].orEmpty()
                        .filter{it.selectable}
                }.orEmpty()
        }
        val permitted=rows.filter{a.eventAllowed(it.station)}
        val match=game
        if(match!=null && lookupGame!=match.id && GuardianPro.live(match,now) && a.sources.getOrNull(a.active)?.xtream==true &&
            !recovery && permitted.firstOrNull()?.let{EventPriority.firstTier(match.league,it.station)}!=true){
            lookupGame=match.id
            val missing=withContext(Dispatchers.Default){
                tuner.lookups(match,channels,guide,now,permitted.firstOrNull()?.station)
            }.asSequence().filter{a.eventAllowed(it) && !a.director.switcher.blocked(it)}.take(12).toList()
            if(missing.isNotEmpty() && a.lineup.channels===channels && !a.stopped){
                a.dayListings(missing);a.awaitEventGuide()
                if(a.shows!==guide || a.lineup.channels!==channels)return options(recovery)
            }
        }
        if(match!=null && permitted.isNotEmpty())matched=permitted
        return permitted
    }
    fun stable(){attempt.stable()}
    fun failed(reason:String,limited:Boolean=false){
        if(early!=null){
            selected=null;manualKey=null
            a.release()
            if(!a.stopped && !a.isFinishing){
                a.message(if(limited)reason else "Playback failed. Choose another broadcast.")
                a.scope.launch{yield();if(!a.stopped && selected==null)browseEarly()}
            }
            return
        }
        val last=selected?:return
        if(a.stopped || a.isFinishing)return
        attempt.fail(last.station.url,android.os.SystemClock.elapsedRealtime())
        health.record(last.station.key,false)
        a.release()
        if(limited){info(reason);return}
        resolve(failure=true)
    }
    fun guideChanged(){
        if(early!=null){earlyRefresh?.invoke();return}
        if(game!=null)return // Only a player failure or viewer action can change a game feed.
        if(!resolving && selected!=null && a.player!=null && dialog==null)resolve(check=true)
    }
    private fun resolve(failure:Boolean=false,check:Boolean=false,manual:Broadcast?=null){
        work?.cancel()
        val owner=++revision
        val started=android.os.SystemClock.elapsedRealtime()
        resolving=true
        work=a.scope.launch{
            yield()
            if(a.lineup.channels.isEmpty())load()
            if(game==null && fight==null && event.choice!=null){
                if(!a.stopped && owner==revision && a.eventAllowed(event.choice.station)){
                    resolving=false;notice.visibility=View.GONE;pickStation(event.choice.station)
                }
                return@launch
            }
            val cold=a.lineup.channels.isEmpty() || a.shows.isEmpty()
            val rows=if(game!=null)withTimeoutOrNull(if(cold)10_000L else 6_500L){options(failure,manual==null && !check)} else options(failure)
            if(rows==null){
                if(owner==revision && !a.stopped){
                    resolving=false
                    info("The guide took too long. Select Retry or browse channels.")
                }
                return@launch
            }
            if(a.stopped || a.isFinishing || owner!=revision)return@launch
            resolving=false
            val prior=manual?:selected
            val current=rows.firstOrNull{it.station.url==prior?.station?.url && (manual==null || it.segment==manual.segment) &&
                (it.current || prior?.availability==AirStatus.CHECK)}
            if(check && current==null && prior!=null && rows.none{it.current} && a.player!=null &&
                prior.until?.let{it>System.currentTimeMillis()}!=false){
                // Loss of verification stops automatic switching, not a healthy user-selected decoder.
                arm(prior);return@launch
            }
            if(check && current!=null){selected=current;arm(current);return@launch}
            val now=android.os.SystemClock.elapsedRealtime()
            val enabled=a.pref.getBoolean("guardian-pro-recovery",true)
            val next=when{
                failure || check -> if(enabled && (!failure || prior?.current==true))rows.firstOrNull{
                    it.current && !a.director.switcher.blocked(it.station) && (!failure || it.station.url!=prior?.station?.url) && attempt.eligible(it.station.url,now) && (!failure || attempt.unused(it.station.url)) && (prior!=null && EventCoverage.compatible(prior.segment,it.segment) || check && fight!=null && current==null)
                } else null
                manual!=null -> current
                prior!=null -> current?:rows.firstOrNull{it.current && !a.director.switcher.blocked(it.station)}
                else -> rows.firstOrNull{it.current && !a.director.switcher.blocked(it.station)}
            }
            if(next==null){
                if(failure)GuardianActivity.note(GuardianActivity.Signal.FAILED)
                a.release()
                if(rows.isEmpty())info("No current broadcast could be matched in your playlist.")
                else choose(rows)
                return@launch
            }
            if(manual!=null)attempt=GuardianAttempt()
            if(failure || check)attempt.switched()
            if(next.until?.let{it<=System.currentTimeMillis()}==true){resolve(check=true);return@launch}
            // Retire the previous decoder and account lease before switching sources.
            a.release()
            if(!next.current)GuardianActivity.note(GuardianActivity.Signal.MANUAL)
            manualKey=if(manual!=null)next.station.key else null
            selected=next
            notice.visibility=View.GONE
            arm(next)
            a.tune(next.station)
            if(!failure && !check && manual==null && event.rail.isNotEmpty())a.director.summary(game,fight)
            if(failure && a.player!=null){
                a.recoveringEvent(started)
                GuardianActivity.note(GuardianActivity.Signal.ALT)
            }
            if(a.player==null && owner==revision && dialog==null && !resolving)info("Unable to open this broadcast. Check your connection limit.")
        }
    }
    private fun arm(b:Broadcast){
        boundary?.cancel()
        if(game!=null)return
        boundary=a.scope.launch{
            delay(b.until?.let{(it-System.currentTimeMillis()).coerceIn(250L,30000L)}?:30000L)
            if(PlaybackBudget.busy() && (b.until?:Long.MAX_VALUE)>System.currentTimeMillis()){arm(b);return@launch}
            guideChanged()
        }
    }
    private fun choose(rows:List<Broadcast>,keepPlaying:Boolean=false){
        val labels=rows.map{it.label+if(!attempt.eligible(it.station.url,android.os.SystemClock.elapsedRealtime()))"  ·  Retry" else ""}
        dialog=AlertDialog.Builder(a).setTitle(game?.let{it.first.name+" vs "+it.second.name}?:fight?.title?:event.title).setItems(labels.toTypedArray()){_,i->
            dialog=null;resolve(manual=rows[i])
        }.setNegativeButton("Back"){_,_->dialog=null;if(!keepPlaying)a.finish() else selected?.let(::arm)}
            .setOnCancelListener{dialog=null;if(!keepPlaying)a.finish() else selected?.let(::arm)}.show()
    }
    private fun info(message:String){
        notice.visibility=View.GONE
        val browseTarget=game?:fight?.pregame()
        val builder=AlertDialog.Builder(a)
            .setTitle(game?.let{it.first.name+" vs "+it.second.name}?:fight?.title?:event.title)
            .setMessage(listOf(event.info,message).filter(String::isNotBlank).joinToString("\n"))
            .setNegativeButton("Back"){_,_->dialog=null;a.finish()}
            .setOnCancelListener{dialog=null;a.finish()}
        if(browseTarget!=null){
            builder.setPositiveButton("Browse Channels"){_,_->
                dialog=null
                openManualPicker(browseTarget,exitOnDismiss=false)
            }
            builder.setNeutralButton("Retry"){_,_->
                dialog=null
                resolve()
            }
        }
        dialog=builder.show()
    }
    fun pause(){railJob?.cancel();moving?.cancel();revision++;work?.cancel();boundary?.cancel();resolving=false}
    fun resume(){
        if(early!=null){
            val s=selected?.station
            if(s!=null && s in a.lineup.channels && a.eventAllowed(s))a.tune(s)
            else{selected=null;browseEarly()}
            return
        }
        channel?.let{a.tune(it);return};if(dialog==null){resolve();observeRail()}}
    fun close(){pause();picker?.dismiss();picker=null;earlyRefresh=null;dialog?.dismiss();dialog=null;if(a.isFinishing)EventRequest.remove(event.key)}
}

/** One requested notification. No background sports polling. */
class GameAlert(private val context:Context,p:WorkerParameters):Worker(context,p){
    override fun doWork():Result{
        val title=inputData.getString("title")?:return Result.failure()
        val key=inputData.getString("key")?:return Result.failure()
        val time=inputData.getLong("time",0)
        if(System.currentTimeMillis()>time+900000L)return Result.success()
        val n=context.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)n.createNotificationChannel(NotificationChannel("sports-games","Game reminders",NotificationManager.IMPORTANCE_DEFAULT))
        // Do not clear an active player when reading a reminder in Elite.
        val settings=context.getSharedPreferences("player",0)
        val league=inputData.getString("league").orEmpty()
        val off=NetworkPolicy.blocked(settings)
        if(!n.areNotificationsEnabled() || "reminders" in off || !DirectorPreferences(settings).sportOn(league) ||
            inputData.getStringArray("teams").orEmpty().any{it in off} ||
            !NetworkPolicy.record(settings,key+time,title,"Scheduled for "+GameCalendar.format(inputData.getLong("start",0),"h:mm a z"),league,manual=true))return Result.success()
        val note=NotificationCompat.Builder(context,"sports-games").setSilent(settings.getBoolean(NetworkPolicy.silent,false)).setSmallIcon(com.niteowltv.player.R.drawable.owl)
            .setContentTitle(title).setContentText("Scheduled for "+GameCalendar.format(inputData.getLong("start",0),"h:mm a z"))
            .setAutoCancel(true).build()
        runCatching{n.notify(key,1,note)}
        return Result.success()
    }
    companion object{
        internal fun show(a:Activity,e:HomeEvent){
            val g=e.game?:return
            val name="game:"+g.id
            val lead=a.getSharedPreferences("player",0).getInt(NetworkPolicy.lead,-1)
            val choices=FightReminders.offsets.filter{FightReminders.target(g.start,it)>System.currentTimeMillis()}.sortedByDescending{it==lead}
            val labels=choices.map{when(it){1440->"24 hours before";60->"One hour before";15->"15 minutes before";else->"At game time"}}
            AlertDialog.Builder(a).setTitle(e.title).setItems((labels+"Remove reminder").toTypedArray()){_,i->
                val wm=WorkManager.getInstance(a)
                if(i==choices.size){wm.cancelUniqueWork(name);return@setItems}
                if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),967)
                val at=FightReminders.target(g.start,choices[i])
                wm.enqueueUniqueWork(name,ExistingWorkPolicy.REPLACE,OneTimeWorkRequestBuilder<GameAlert>()
                    .setInputData(workDataOf("title" to e.title,"time" to at,"key" to name,"start" to g.start,"league" to g.league,"teams" to arrayOf(g.first,g.second).map{"team:"+DirectorRules.teamKey(g.league,it)}.toTypedArray()))
                    .setInitialDelay((at-System.currentTimeMillis()).coerceAtLeast(0),TimeUnit.MILLISECONDS).build())
                Toast.makeText(a,"Game reminder scheduled",Toast.LENGTH_SHORT).show()
            }.show()
        }
    }
}
