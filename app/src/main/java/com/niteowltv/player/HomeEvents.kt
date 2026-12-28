package com.niteowltv.player

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class HomeEvent(val id:String,val title:String,val start:Long,val status:String,val live:Boolean,val fight:Boolean,val images:List<String>,val fighters:List<String> = emptyList(),val boxing:Boolean=false,val poster:String="",val combatants:List<String> = emptyList(),
    val league:String="",val phase:Int=1,val shortTitle:String="",val score:String="",val network:String="",val timeLabel:String="",val game:Match?=null,val combat:Fight?=null) {
    val leaguePriority=ScheduleSports.priority(league)
    fun liveAt(at:Long)=live && (game?.let{GuardianPro.live(it,at)}
        ?:combat?.let{GuardianPro.verified(it,at).state.endsWith("LIVE")}?:false)
    fun finalDeadline(at:Long):Long? {
        if(game!=null)return GameFinish.deadline(game,at)
        val card=combat?:return null
        return if(card.state=="FINAL" && card.verifiedAt>0 && at-card.verifiedAt in 0 until GameFinish.WINDOW)
            card.verifiedAt+GameFinish.WINDOW else null
    }
    fun listed(at:Long):Boolean=when{
        game?.state=="post" || combat?.state=="FINAL" || phase==2 -> finalDeadline(at)!=null
        game?.state in listOf("cancelled","postponed","replay") -> false
        combat?.state in listOf("CANCELLED","POSTPONED","REPLAY") -> false
        else -> true
    }
    fun checkedAt(at:Long):HomeEvent{
        if(!live || liveAt(at))return this
        val label=game?.let{GuardianPro.last(it)}?:"Status unconfirmed"
        return copy(live=false,phase=1,score="",timeLabel=label,status=label,
            combat=combat?.let{GuardianPro.verified(it,at)})
    }
}
internal data class HomeSchedule(val rows:List<HomeEvent>, val loading:Boolean, val incomplete:Boolean){
    private val filters=mutableMapOf<String,List<HomeEvent>>()
    fun filtered(sport:String):List<HomeEvent>{
        if(sport==ScheduleSports.ALL)return rows
        return filters.getOrPut(sport){
            val leagues=rows.asSequence().map{it.league}.distinct().filter{ScheduleSports.includes(sport,it)}.toHashSet()
            rows.filter{it.league in leagues}
        }
    }
}

internal class HomeGuide(val stations:List<Station>,val programs:Map<String,List<Show>>)
internal class HomeEvents(ctx:Context) {
    private val app=ctx.applicationContext
    private data class GuideSeed(val source:Source,val stations:List<Station>,val feed:Lineup,
        val identity:String,val snapshot:GuideCache.Snapshot?)
    companion object {private val delayed=Regex("(?i)delay|postpon|cancel|suspend|abandon")
        @Volatile private var lastGames:Pair<String,List<HomeEvent>>?=null
        fun warmGames(day:Long):List<HomeEvent>{
            val rows=lastGames?.second?:return emptyList()
            val at=System.currentTimeMillis()
            return rows.filter{e->e.game?.let{GameFinish.onDate(it,day,at) && e.listed(at)}==true}.map{it.checkedAt(at)}
        }
        val order=compareByDescending<HomeEvent>{it.live}.thenBy{it.leaguePriority}
        .thenBy{it.league}.thenBy{it.phase}.thenBy{it.start}.thenBy{it.id}}
    suspend fun watchGuide(publish:(HomeGuide?)->Unit)=coroutineScope {
        val source=withContext(Dispatchers.IO){
            val saved=runCatching{Vault(app).get()}.getOrNull().orEmpty()
            val active=app.getSharedPreferences("player",0).getInt("active",0)
            saved.getOrNull(active)?:saved.firstOrNull()
        }
        if(source==null){publish(null);return@coroutineScope}
        var watching:Job?=null
        var last:Lineup?=null
        ChannelStartup.observe(app,source){feed->
            if(last?.channels!==feed.channels || last?.guide!=feed.guide){
                last=feed
                watching?.cancelAndJoin()
                watching=launch{watchListings(source,feed,publish)}
            }
        }
        if(watching==null)publish(null)
    }
    private suspend fun watchListings(source:Source,feed:Lineup,publish:(HomeGuide?)->Unit){
        val allowed=withContext(Dispatchers.IO){
            val policy=FamilyRestrictions(app)
            val hidden=app.getSharedPreferences("player",0).getStringSet("hidden-channels",emptySet()).orEmpty()
            if(policy.enabled || hidden.isNotEmpty())feed.channels.filterNot{it.key in hidden || policy.blocked(it)} else feed.channels
        }
        // A subscription with no XMLTV still has playable channels.
        val ready=withContext(Dispatchers.IO){
            GuideSync.remember(source,feed)
            GuideSync.current(app,source)?.snapshot
        }
        publish(HomeGuide(allowed,ready?.entries.orEmpty()))
        val cached=withContext(Dispatchers.IO){
            val memory=app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            if(!PlaybackBudget.busy() && !memory.isLowRamDevice && feed.channels.size in 1..(memory.memoryClass*100)){
                val prefs=app.getSharedPreferences("player",0)
                CatalogIndexes.get(feed,prefs.getStringSet("hidden-channels",emptySet()).orEmpty(),prefs.getInt("channel-order",0))
            }
            if(!runCatching{GuideSync.hasGuide(app,source,feed.guide)}.getOrDefault(false))return@withContext null
            val identity=runCatching{GuideSync.cacheIdentity(app,source,feed.guide)}.getOrNull()?:return@withContext null
            val snapshot=GuideSync.current(app,source)?.snapshot?.takeIf{it.saved>0}?:runCatching{
                GuideCache(app.cacheDir,identity).read(System.currentTimeMillis())
            }.getOrNull()?.also{GuideSync.adopt(app,source,feed,it,identity)}
            GuideSeed(source,allowed,feed,identity,snapshot)
        }
        if(cached==null)return
        if(cached.identity==runCatching{GuideSync.cacheIdentity(app,cached.source,cached.feed.guide)}.getOrNull())
            cached.snapshot?.takeIf{it!==ready}?.let{publish(HomeGuide(cached.stations,it.entries))}
        coroutineScope{
            launch(Dispatchers.IO){
                while(isActive){
                    GuideSync.care(app,cached.source)
                    delay(60000)
                }
            }
            GuideSync.latest.filterNotNull().filter{it.source==cached.source &&
                GuideSync.current(app,it.source)?.snapshot===it.snapshot}.collect{
                if(it.snapshot!==cached.snapshot)publish(HomeGuide(cached.stations,it.snapshot.entries))
            }
        }
    }
    private val scores = ScheduleStore(ctx.cacheDir)
    private val fights = FightStore(ctx.applicationContext)
    private val timeUnknown = "Time TBA"

    fun games(s:Slate, day:Long):List<HomeEvent> {
        val key = ScheduleDates.key(day)
        val at=System.currentTimeMillis()
        return s.events.filter { g ->
            val first = ScheduleDates.key(g.start)
            GameFinish.onDate(g,day,at) || g.dateOnly && g.end > g.start && key in first..ScheduleDates.key(g.end)
        }.map { g ->
            val title = g.eventTitle.ifBlank { listOf(g.first.name, g.second.name).filter(String::isNotBlank).joinToString(" vs ") }
            val scores = listOf(g.first.score, g.second.score).takeIf { it.all(String::isNotBlank) }?.joinToString(" – ").orEmpty()
            val live = GuardianPro.live(g,at)
            val start = if (g.dateOnly) timeUnknown else GameCalendar.format(g.start,"h:mm a z")
            val status = when (g.state) {
                "in" -> listOf(if(live) "LIVE" else GuardianPro.last(g), scores, g.detail)
                "epg" -> listOf(start, if(System.currentTimeMillis() in g.start until g.end) "Guide · Unconfirmed" else "Guide")
                "post" -> listOf(GameFinish.label(g), scores)
                "delayed" -> listOf("DELAYED",g.detail.takeUnless{it.equals("Delayed",true)}.orEmpty())
                "unconfirmed","cancelled","replay","postponed" -> listOf(g.state.uppercase(), GuardianPro.last(g))
                else -> listOf(start, g.detail.takeIf { delayed.containsMatchIn(it) }.orEmpty())
            }.filter(String::isNotBlank).joinToString(" · ")
            val sides = if (Scoreboards.sport(g.league) == "Combat sports") listOf(g.first.name, g.second.name) else emptyList()

            val phase = when { live -> 0; g.state=="post" -> 2; else -> 1 }
            val compactSides=listOf(g.first,g.second).filter{it.name.isNotBlank()}
            val names=compactSides.joinToString(" vs "){side->side.aliases.firstOrNull{it.length in 2..17 && it!=side.name}?:side.short}
            val compact=if(names.length<=31)names else compactSides.joinToString(" vs "){it.short}
            val confirmed=g.listing?.name ?: g.networks.firstOrNull{it.isNotBlank()}.orEmpty()
            HomeEvent(g.id,title,g.start,status,live,false,compactSides.map{it.logo},combatants=sides,
                league=g.league,phase=phase,shortTitle=compact,score=if(live || g.state=="post")scores else "",
                game=g,network=confirmed,timeLabel=when { live -> g.detail.ifBlank{"LIVE"}; g.state=="post" -> GameFinish.label(g); g.state=="in" -> GuardianPro.last(g); else -> status })
        }
    }

    private fun fightRows(feed:List<Fight>, day:Long):List<HomeEvent> =
        FightData.onSchedule(feed,System.currentTimeMillis(),day).map(::fightEvent)

    // Extra dates are for the Elite banner only. Never merge them into the day rail.
    suspend fun nextGames():List<HomeEvent>{
        val next=ScheduleDates.dayAt(ScheduleDates.today(),1)
        return scores.cached(next)?.let{games(it,next)}.orEmpty().filter{it.game?.state=="pre"}
    }
    fun nextFights(feed:List<Fight>):List<HomeEvent>{
        val now=System.currentTimeMillis()
        val today=ScheduleDates.key(now)
        return FightData.visible(feed,now).asSequence()
            .filter{it.state=="UPCOMING" && ScheduleDates.key(it.start)>today}
            .filter{FightPosters.group(it) in setOf("BOXING","MMA","UFC")}
            .distinctBy{FightPosters.group(it)}.map(::fightEvent).toList()
    }
    internal fun fightEvent(f:Fight):HomeEvent{
        val main = f.card.firstOrNull { it.section.equals("Main event",true) } ?: f.card.singleOrNull()
        val names = listOfNotNull(main?.a?.name, main?.b?.name)
        val images = if(main == null) listOf(f.art) else listOf(main.a.logo, main.b.logo)
        val live = f.state.endsWith("LIVE") && GuardianPro.fresh(f.verifiedAt,System.currentTimeMillis())
        val status = when {
            live -> f.state
            f.state == "UPCOMING" -> if(f.dateOnly) timeUnknown else GameCalendar.format(f.start,"h:mm a z")
            else -> f.state
        }
        return HomeEvent(f.id,f.title,f.start,status,live,true,images,names,ScheduleSports.group(f.promotion)=="Boxing",f.art,names,
            league=f.promotion,phase=when{live->0; f.state=="FINAL"->2;else->1},
            shortTitle=names.joinToString(" vs "){it.substringAfterLast(' ')},combat=f,network=f.broadcaster,timeLabel=status)
    }

    // The fight calendar covers multiple dates. Keep its refresh independent of date changes.
    suspend fun watchFights(publish:(List<Fight>)->Unit) {
        CuratedRefresh.revisions(CuratedSection.FIGHTS).collectLatest{
            var rows=fights.load(false)
            publish(rows)
            while(currentCoroutineContext().isActive){
                delay(if(rows.any{EventCoverage.near(it,System.currentTimeMillis())})15000L else 60000L)
                val fresh=fights.refreshActive(rows)
                if(fresh!=rows){rows=fresh;publish(rows)}
            }
        }
    }

    private fun combineRows(games:List<HomeEvent>, fights:List<HomeEvent>,guide:List<HomeEvent>):List<HomeEvent> {
        fun pair(e:HomeEvent) = e.combatants.map { it.trim().lowercase(java.util.Locale.ROOT) }.sorted()
        val mainEvents = fights.map(::pair).filter { it.size == 2 }.toSet()
        // Broadcaster doubleheaders have separate event IDs even when the team names match.
        val official=fights+games.filterNot{it.combatants.size==2 && pair(it) in mainEvents}
        if(guide.isEmpty())return official.distinctBy{it.fight to it.id}.sortedWith(order)
        fun identity(e:HomeEvent)=e.title.lowercase(java.util.Locale.ROOT).split(" vs "," at "," @ ").map(String::trim).sorted()
        val byTitle=official.groupBy(::identity)
        val byGuide=guide.filter{it.network.isNotBlank()}.groupBy(::identity)
        val enriched=official.map{event->
            if(event.network.isNotBlank())event else byGuide[identity(event)].orEmpty()
                .firstOrNull{kotlin.math.abs(it.start-event.start)<=90*60000L}?.let{event.copy(network=it.network)}?:event
        }
        return (enriched+guide.filterNot{e->byTitle[identity(e)].orEmpty().any{kotlin.math.abs(it.start-e.start)<=90*60000}})
            .distinctBy{it.fight to it.id}.sortedWith(order)
    }

    suspend fun observe(day:Long, fightFeed:StateFlow<List<Fight>?>, guideFeed:StateFlow<HomeGuide?>, emit:(HomeSchedule)->Unit) = coroutineScope {
        var slate=Slate(emptyList(),0,false)
        var rows = emptyList<HomeEvent>()
        var cards = emptyList<HomeEvent>()
        var listings=emptyList<HomeEvent>()
        var loading = true
        var incomplete = false
        var fightsRead = false
        var merge:Job?=null
        var expireCards:Job?=null
        fun publish(){
            if(loading && slate.waitingForSports() && cards.isEmpty() && listings.isEmpty() && rows.isEmpty())return
            merge?.cancel()
            val games=rows;val fights=cards;val guide=listings
            val pending=loading || !fightsRead;val partial=incomplete
            merge=launch{
                // Carry only recent results into today's rail across a local midnight.
                val at=System.currentTimeMillis()
                val prior=lastGames?.second.orEmpty()
                val (carried,sorted)=withContext(Dispatchers.Default){
                    val previous=prior.filter{e->e.game?.let{GameFinish.onDate(it,day,at)}==true}
                    val refreshed=GameFinish.retain(games,previous,null,at)
                    val ids=refreshed.mapTo(hashSetOf()){it.id}
                    val carried=(refreshed+previous.filter{it.id !in ids && it.listed(at) && (pending || partial || games.isEmpty())})
                        .map{it.checkedAt(at)}
                    carried to combineRows(carried,fights,guide)
                }
                if(carried.isNotEmpty() || !loading)lastGames=ScheduleDates.key(day) to carried
                emit(HomeSchedule(sorted,pending,partial))
            }
        }
        launch {
            fightFeed.filterNotNull().collectLatest { source ->
                cards = withContext(Dispatchers.Default) {
                    val now=System.currentTimeMillis()
                    val before=cards.mapNotNull{it.combat}.associateBy{it.id}
                    val ids=source.mapTo(hashSetOf()){it.id}
                    val covered=(source+before.values.filter{it.id !in ids}).map{f->
                        val prior=before[f.id]
                        // Final is a transition. Later refresh timestamps must not extend grace.
                        if(prior?.state=="FINAL" && prior.start==f.start && f.state !in listOf("CANCELLED","POSTPONED"))prior
                        else GuardianPro.verified(f,now)
                    }
                    fightRows(covered,day)
                }
                fightsRead = true
                expireCards?.cancel()
                expireCards=launch{
                    while(isActive){
                        val clock=System.currentTimeMillis()
                        val at=cards.mapNotNull{e->if(e.live)e.combat?.verifiedAt?.plus(GuardianPro.FRESH_MS+1) else e.finalDeadline(clock)}.minOrNull()?:break
                        delay((at-System.currentTimeMillis()).coerceAtLeast(1L))
                        val now=System.currentTimeMillis()
                        cards=cards.map{it.checkedAt(now)}
                        publish()
                    }
                }
                publish()
            }
        }
        launch {
            guideFeed.filterNotNull().collectLatest { cached ->
                listings=if(cached.programs.isEmpty())emptyList() else withContext(Dispatchers.Default) {
                    val air=GameBroadcasts.candidates(cached.stations,cached.programs,day)
                    games(Slate(GameBroadcasts.guideEvents(air,day),0,false),day)
                }
                publish()
            }
        }
        scores.initial(day)?.let { slate=it;rows=withContext(Dispatchers.Default){games(it,day)};publish() }
        val favorites=withContext(Dispatchers.IO){
            val pins=SportsFollows(app,SportsFollows.viewer(app)).summary()
            Scoreboards.feeds.keys.filterTo(linkedSetOf(),pins::favoriteLeague)
        }
        scores.observe(day,favorites+setOf("NFL","NBA","NHL","MLB")){part,pending->
            val prior=slate
            slate=withContext(Dispatchers.Default){part.retaining(prior,pending,System.currentTimeMillis())}
            if(slate.events!=prior.events)rows=withContext(Dispatchers.Default){games(slate,day)}
            loading=pending
            incomplete=slate.unavailable>0 || slate.stale
            publish()
        }
    }
}
