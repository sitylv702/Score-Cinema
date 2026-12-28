package com.niteowltv.player

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okio.ByteString.Companion.encodeUtf8

/** One source-scoped schedule for every Live TV surface. */
internal object GuideSync {
    data class Update(val source:Source,val snapshot:GuideCache.Snapshot,val revision:Long=0)
    data class CatalogSource(val id:String,val label:String,val channels:Map<String,List<String>>)
    data class Diagnostics(val total:Int,val matched:Int,val withCurrent:Int,val ambiguous:Int,val updated:Long,val error:String?,
        val xmlChannels:Int=0,val xmlPrograms:Int=0,val relevantPrograms:Int=0,val usablePrograms:Int=0)
    private data class Task(val revision:Long,val result:Deferred<GuideCache.Snapshot>)
    private data class State(val update:Update,val feed:Lineup,val generation:Long,val legacyExpires:Long=0)
    private data class GuideSource(val id:String,val label:String,val url:String)
    private data class Target(val feed:Lineup,val generation:Long)
    private data class Counts(val channels:Int=0,val programs:Int=0,val relevant:Int=0,val usable:Int=0)
    private data class Retry(val at:Long,val misses:Int=0)
    private data class ShortKey(val source:Source,val channel:String,val revision:Long)
    private data class CacheProbe(val generation:Long,val revision:Long,val at:Long,val legacy:Boolean=false)
    private const val LEGACY="legacy-cache:"
    private class Care(var selected:Station?=null,var offered:Long=0,var job:Job?=null,var processed:String?=null)
    private class RefreshFailure(message:String):IllegalStateException(message)
    val importProgress=MutableStateFlow<Pair<Source,Int>?>(null)
    val latest=MutableStateFlow<Update?>(null)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val jobs=mutableMapOf<Source,Task>()
    private val shortJobs=mutableMapOf<Pair<Source,String>,Task>()
    private val shortAttempt=LinkedHashMap<ShortKey,Retry>()
    private val fullRetry=mutableMapOf<Source,Retry>()
    private val gapRetry=mutableMapOf<Source,Retry>()
    private val cacheProbes=mutableMapOf<Source,CacheProbe>()
    private val changedCatalogs=mutableSetOf<Source>()
    private val careLock=Any()
    private val caring=LinkedHashMap<Source,Care>()
    private val remembered=LinkedHashMap<Source,Lineup>()
    private val generations=mutableMapOf<Source,Long>()
    private val states=LinkedHashMap<Source,State>()
    private val channelCatalogs=mutableMapOf<Source,List<CatalogSource>>()
    private val issues=mutableMapOf<Source,Map<String,String>>()
    private val failures=mutableMapOf<Source,String>()
    private val attempted=mutableMapOf<Source,Long>()
    private val counts=mutableMapOf<Source,Counts>()
    private val successfulRefresh=mutableMapOf<Source,Long>()
    private val background=Semaphore(1)
    private val foreground=Semaphore(2)
    private val fullStarts=Mutex()
    private val shortStarts=Mutex()
    private var lastFullStart=0L
    private var lastShortStart=0L
    private val mutations=Mutex()
    private val writer=Dispatchers.IO.limitedParallelism(1)

    private fun waiting(at:Long,interval:Long,now:Long)=at>0 && now-at in 0 until interval
    private fun fullDelay(misses:Int)=longArrayOf(5,15,30,60)[(misses-1).coerceIn(0,3)]*60_000L
    private fun shortDelay(misses:Int)=longArrayOf(2,5,15,30)[(misses-1).coerceIn(0,3)]*60_000L
    private fun gapDelay(misses:Int)=longArrayOf(15,30,60)[(misses-1).coerceIn(0,2)]*60_000L
    private suspend fun pace(short:Boolean){
        (if(short)shortStarts else fullStarts).withLock{
            val now=System.currentTimeMillis();val last=if(short)lastShortStart else lastFullStart
            val interval=if(short)250L else 1_000L
            if(waiting(last,interval,now))delay(interval-(now-last))
            if(short)lastShortStart=System.currentTimeMillis() else lastFullStart=System.currentTimeMillis()
        }
    }
    private fun stopCare(source:Source){synchronized(careLock){caring.remove(source)?.job?.cancel()}}

    @Synchronized fun remember(source:Source,feed:Lineup){
        val old=remembered[source]
        // A transient empty catalog is not an authoritative replacement for working channels.
        if(old?.channels?.isNotEmpty()==true && feed.channels.isEmpty())return
        var reset:Update?=null
        val changed=old==null || old.guide!=feed.guide ||
            (old.channels!==feed.channels && old.channels!=feed.channels)
        if(changed)generations[source]=(generations[source]?:0L)+1L
        if(old!=null && changed){
            val revision=states[source]?.update?.revision?:jobs[source]?.revision?:0L
            jobs.remove(source)?.result?.cancel()
            shortJobs.filterKeys{it.first==source}.keys.toList().forEach{shortJobs.remove(it)?.result?.cancel()}
            attempted.remove(source)
            fullRetry.remove(source);gapRetry.remove(source);cacheProbes.remove(source);changedCatalogs.add(source)
            shortAttempt.keys.removeAll{it.source==source};stopCare(source)
            if(old.guide!=feed.guide){
                states.remove(source);channelCatalogs.remove(source);issues.remove(source);counts.remove(source)
                failures.remove(source);successfulRefresh.remove(source)
                reset=Update(source,GuideCache.Snapshot(0,emptyMap()),revision)
            }else{
                states[source]?.let{retain(source,it.copy(feed=feed))}
                failures[source]="The channel catalog changed. A fresh guide check is needed."
            }
        }
        remembered.remove(source);remembered[source]=feed
        reset?.let{retain(source,State(it,feed,generations[source]?:0L));latest.value=it}
        while(remembered.size>3){
            val evicted=remembered.keys.first();remembered.remove(evicted)
            jobs.remove(evicted)?.result?.cancel()
            shortJobs.filterKeys{it.first==evicted}.keys.toList().forEach{shortJobs.remove(it)?.result?.cancel()}
            fullRetry.remove(evicted);gapRetry.remove(evicted);cacheProbes.remove(evicted);changedCatalogs.remove(evicted)
            attempted.remove(evicted);shortAttempt.keys.removeAll{it.source==evicted};stopCare(evicted)
        }
    }
    fun cacheIdentity(ctx:Context,source:Source,guide:String)=identity(source,guide,GuidePreferences.get(ctx,source).cacheRevision)
    private fun identity(source:Source,guide:String,revision:Long)=sourceKey(source)+"|"+guide+"|epg321|"+revision
    fun hasGuide(ctx:Context,source:Source,guide:String):Boolean {
        val config=GuidePreferences.get(ctx,source)
        return guide.isNotBlank() || config.extraSources.any{extra->extra.enabled && (config.fallbackEnabled || config.mappings.values.any{it.sourceId==extra.id})}
    }
    fun current(ctx:Context,source:Source):Update? {
        val revision=runCatching{GuidePreferences.get(ctx,source).revision}.getOrNull()?:return null
        return synchronized(this){states[source]?.takeIf{it.feed.guide==remembered[source]?.guide}?.update?.takeIf{it.revision==revision}}
    }
    fun adopt(ctx:Context,source:Source,feed:Lineup,snapshot:GuideCache.Snapshot,expectedIdentity:String=cacheIdentity(ctx,source,feed.guide)){
        adoptCached(ctx,source,feed,snapshot,expectedIdentity,null)
    }
    private fun usable(snapshot:GuideCache.Snapshot?)=snapshot!=null && snapshot.saved>0 && snapshot.entries.values.any{it.isNotEmpty()}
    private fun adoptCached(ctx:Context,source:Source,feed:Lineup,snapshot:GuideCache.Snapshot,expectedIdentity:String,generation:Long?){
        if(!usable(snapshot))return
        val revision=GuidePreferences.get(ctx,source).revision
        synchronized(this){
            if(expectedIdentity!=cacheIdentity(ctx,source,feed.guide) || remembered[source]?.guide!=feed.guide)return
            if(generation!=null && generations[source]!=generation)return
            val old=states[source]
            val previous=old?.update?.takeIf{it.revision==revision}?.snapshot
            if(usable(previous) && previous!!.saved>=snapshot.saved && old?.generation==generations[source])return
            val update=Update(source,snapshot,revision)
            // Public disk adoptions need one IO bounds check against the authoritative lineup.
            retain(source,State(update,remembered[source]?:feed,generation?:-1L));latest.value=update
        }
    }
    private fun target(source:Source):Target?=synchronized(this){remembered[source]?.let{Target(it,generations[source]?:0L)}}
    private fun checkTarget(app:Context,source:Source,target:Target,revision:Long){
        synchronized(this){
            if(generations[source]!=target.generation || remembered[source]?.guide!=target.feed.guide ||
                GuidePreferences.get(app,source).revision!=revision)throw CancellationException("EPG settings or catalog changed")
        }
    }
    private fun inWindow(events:List<Show>,now:Long,pages:GuidePages.Store):List<Show>{
        val floor=now-7*86_400_000L
        val ceiling=now+4*86_400_000L
        if(events is GuidePages.Page){
            if(events.lastEnd<=floor || events.firstStart>=ceiling)return emptyList()
            if(events.firstStart>=floor && events.lastEnd<=ceiling)return events
            return pages.freeze(events.filter{it.start<ceiling && it.end>floor})
        }
        return GuideMatching.normalize(events).filter{it.start<ceiling && it.end>floor}
    }
    private fun bounded(snapshot:GuideCache.Snapshot?,feed:Lineup,now:Long):GuideCache.Snapshot?{
        if(snapshot==null || now-snapshot.saved !in 0..GuideCache.RETENTION)return null
        val keys=feed.channels.mapTo(HashSet()){it.key}
        val rows=HashMap<String,List<Show>>()
        val pages=GuidePages.Store()
        for((key,events) in snapshot.entries)if(key in keys){
            if(!legacyValid(snapshot.origins[key],now))continue
            val valid=inWindow(events,now,pages)
            if(valid.isNotEmpty())rows[key]=valid
        }
        if(rows.isEmpty())return null
        if(rows==snapshot.entries)return snapshot
        return GuideCache.Snapshot(snapshot.saved,rows,snapshot.identities.filterKeys{it in rows},
            snapshot.origins.filterKeys{it in rows},snapshot.matches.filterKeys{it in rows})
    }
    private fun legacyAllowed(feed:Lineup,config:GuidePreferences.Config)=
        config.cacheRevision==0L && config.mappings.isEmpty() && config.offsetMinutes==0 && feed.guide.isNotBlank()
    private fun legacySaved(origin:String?)=origin?.takeIf{it.startsWith(LEGACY)}?.removePrefix(LEGACY)
        ?.toLongOrNull()?.takeIf{it in 1..Long.MAX_VALUE-GuideCache.RETENTION}
    private fun legacyValid(origin:String?,now:Long)=origin?.startsWith(LEGACY)!=true ||
        legacySaved(origin)?.let{now-it in 0..GuideCache.RETENTION}==true
    /** Provenance is per channel: never mix an older provider cache into a backup/short schedule. */
    private fun missingLegacy(current:GuideCache.Snapshot?,legacy:GuideCache.Snapshot?):GuideCache.Snapshot?{
        val missing=legacy?.entries.orEmpty().filterKeys{current?.entries?.get(it).isNullOrEmpty()}
        val unlabelled=current!=null && current.origins.isEmpty()
        if(missing.isEmpty() && !unlabelled)return current
        val rows=HashMap(current?.entries.orEmpty());rows.putAll(missing)
        val names=HashMap(current?.identities.orEmpty());val origins=HashMap(current?.origins.orEmpty())
        val matches=HashMap(current?.matches.orEmpty())
        // Previously imported unlabelled rows remain unverified legacy, never a newly confirmed match.
        if(unlabelled)for(key in current!!.entries.keys){
            val saved=if(legacy?.entries?.containsKey(key)==true)minOf(current.saved,legacy.saved) else current.saved
            origins[key]=LEGACY+saved
        }
        for(key in missing.keys){
            legacy!!.identities[key]?.let{names[key]=it}
            origins[key]=LEGACY+legacy.saved;matches.remove(key)
        }
        val saved=origins.values.mapNotNull(::legacySaved).minOrNull()?:current!!.saved
        return GuideCache.Snapshot(minOf(current?.saved?:saved,saved),rows,names,origins,matches)
    }
    /** Hydrate the exact account/guide cache before fetching; migration never becomes a fresh success. */
    private fun cached(app:Context,source:Source,target:Target,config:GuidePreferences.Config):GuideCache.Snapshot?{
        val feed=target.feed;val now=System.currentTimeMillis();val key=identity(source,feed.guide,config.cacheRevision)
        val allowed=legacyAllowed(feed,config)
        fun warm(snapshot:GuideCache.Snapshot?):GuideCache.Snapshot?{
            val checked=System.currentTimeMillis()
            if(!usable(snapshot) || checked-snapshot!!.saved !in 0..GuideCache.RETENTION)return null
            val known=synchronized(this){states[source]?.takeIf{it.update.snapshot===snapshot}}
            return if(known?.generation==target.generation && (known.legacyExpires==0L || checked<known.legacyExpires))snapshot
                else bounded(snapshot,feed,checked)
        }
        val memory=current(app,source)?.snapshot;val initial=warm(memory)
        val probe=synchronized(this){
            checkTarget(app,source,target,config.revision)
            val old=cacheProbes[source]?.takeIf{it.generation==target.generation && it.revision==config.revision}
            val legacy=allowed && old?.legacy!=true
            val disk=initial==null && (old==null || !waiting(old.at,5*60_000L,now))
            if(disk || legacy)cacheProbes[source]=CacheProbe(target.generation,config.revision,now,legacy || old?.legacy==true)
            disk to legacy
        }
        val disk=if(probe.first)bounded(GuideCache(app.cacheDir,key).read(now),feed,now) else null
        val legacy=if(probe.second)bounded(GuideCache(app.cacheDir,sourceKey(source)+"|"+feed.guide).read(now),feed,now) else null
        // Disk IO can race a fresh publication. Rebase on the latest snapshot and compare-and-set.
        while(true){
            checkTarget(app,source,target,config.revision)
            val before=current(app,source)?.snapshot
            val existing=warm(before)?:disk
            val available=legacy?.takeIf{System.currentTimeMillis()-it.saved in 0..GuideCache.RETENTION}
            val recovered=if(allowed)missingLegacy(existing,available) else existing
            val adopted=synchronized(this){
                checkTarget(app,source,target,config.revision)
                if(current(app,source)?.snapshot!==before)false else{
                    if(recovered!==before || states[source]?.generation!=target.generation){
                        if(recovered!=null || before!=null){
                            val update=Update(source,recovered?:GuideCache.Snapshot(0,emptyMap()),config.revision)
                            retain(source,State(update,feed,target.generation));latest.value=update
                        }
                        if(recovered!==existing && recovered!=null){
                            successfulRefresh.remove(source)
                            failures[source]="Saved guide listings from the previous version are being used while a fresh guide is requested."
                        }
                    }
                    true
                }
            }
            if(adopted)return recovered
        }
    }
    private fun retain(source:Source,state:State){
        val expiry=state.update.snapshot.origins.values.mapNotNull(::legacySaved).minOrNull()?.plus(GuideCache.RETENTION)?:0L
        states.remove(source);states[source]=state.copy(legacyExpires=expiry)
        while(states.size>3){
            val key=states.keys.first();states.remove(key);channelCatalogs.remove(key);issues.remove(key);failures.remove(key)
            counts.remove(key);successfulRefresh.remove(key)
        }
    }
    @Synchronized fun catalogs(source:Source)=channelCatalogs[source].orEmpty()
    fun diagnostics(ctx:Context,source:Source):Diagnostics {
        val state=synchronized(this){states[source]}
        val snapshot=current(ctx,source)?.snapshot
        val total=synchronized(this){remembered[source]?.channels?.size}?:state?.feed?.channels?.size?:0
        val problem=synchronized(this){issues[source].orEmpty()}
        val parsed=synchronized(this){counts[source]?:Counts()}
        return Diagnostics(total,snapshot?.entries?.count{it.value.isNotEmpty()}?:0,
            GuideMerge.currentCount(snapshot?.entries.orEmpty(),System.currentTimeMillis()),
            problem.values.count{it=="ambiguous_name" || it=="ambiguous_id" || it=="conflicting_feed"},
            snapshot?.saved?:0,synchronized(this){failures[source]},parsed.channels,parsed.programs,parsed.relevant,parsed.usable)
    }
    @Synchronized fun failureMessage(source:Source)=failures[source]?:"Guide refresh unavailable. Check Coverage & diagnostics in EPG Sync & Repair."
    @Synchronized fun refreshSummary(source:Source,snapshot:GuideCache.Snapshot):String{
        val channels=snapshot.entries.count{it.value.isNotEmpty()}
        if(channels==0)return failureMessage(source)
        val warning=failures[source]
        if(successfulRefresh[source]!=snapshot.saved)return "Showing saved listings for $channels channels."+(warning?.let{" "+it}?:"")
        return "Guide refreshed for $channels channels."+(warning?.let{" "+it}?:"")
    }
    private fun refreshPrefs(ctx:Context)=ctx.applicationContext.getSharedPreferences("guide-sync-clock-v1",Context.MODE_PRIVATE)
    private fun clockKey(ctx:Context,source:Source,guide:String)=cacheIdentity(ctx,source,guide).encodeUtf8().sha256().hex()

    /** A UI tick only offers a reference. Settings, hashes, disk and schedule checks stay on IO. */
    fun care(ctx:Context,source:Source,selected:Station?=null){
        val app=ctx.applicationContext;val now=System.currentTimeMillis()
        synchronized(careLock){
            val care=caring.getOrPut(source){Care()}
            val changed=selected!=null && care.selected?.url!=selected.url
            if(selected!=null)care.selected=selected
            if(care.job?.isActive==true || !changed && waiting(care.offered,15_000L,now))return
            care.offered=now
            val job=scope.launch(start=CoroutineStart.LAZY){
                try{
                    if(changed)delay(300) // Coalesce rapid channel changes before starting a request.
                    careOnce(app,source,care)
                }catch(e:CancellationException){throw e}catch(_:Exception){/* Keep the saved guide visible. */}
            }
            care.job=job
            job.invokeOnCompletion{error->
                val next=synchronized(careLock){
                    if(care.job===job)care.job=null
                    if(error==null && caring[source]===care && care.selected?.url!=care.processed){
                        care.offered=0;care.selected
                    }else null
                }
                if(next!=null)GuideSync.care(app,source,next)
            }
            job.start()
            while(caring.size>3){val oldest=caring.keys.first();caring.remove(oldest)?.job?.cancel()}
        }
    }
    private fun needsAttention(events:List<Show>,now:Long):Boolean{
        val current=GuideWindow.program(events,now)?:return true
        if(FightSlots.generic(current) || current.end-current.start>86400000L ||
            events.any{it!==current && it.start<current.end && it.end>current.start})return true
        if(current.end-now>=20*60_000L)return false
        val next=GuideWindow.upcoming(events,now,1).firstOrNull()
        return next==null || next.start>current.end
    }
    private suspend fun careOnce(app:Context,source:Source,care:Care){
        val selected=synchronized(careLock){care.selected.also{care.processed=it?.url}}
        val config=GuidePreferences.get(app,source)
        if(!config.automatic)return
        val target=target(source)?:return
        cached(app,source,target,config)
        if(selected!=null && needsAttention(current(app,source)?.snapshot?.entries?.get(selected.key).orEmpty(),System.currentTimeMillis())){
            try{short(app,source,selected).await()}catch(e:CancellationException){throw e}catch(_:Exception){}
        }
        checkTarget(app,source,target,config.revision)
        val now=System.currentTimeMillis()
        val missing=selected!=null && needsAttention(current(app,source)?.snapshot?.entries?.get(selected.key).orEmpty(),now)
        val priority=missing && hasGuide(app,source,target.feed.guide) && synchronized(this){
            jobs[source]?.result?.isActive!=true && !waiting(attempted[source]?:0L,15*60_000L,now) &&
                fullRetry[source]?.let{waiting(it.at,fullDelay(it.misses),now)}!=true &&
                gapRetry[source]?.let{waiting(it.at,gapDelay(it.misses),now)}!=true
        }
        if(!due(app,source,now) && !priority)return
        val task=refresh(app,source,automatic=true)
        // A large XML feed must not hold up a later selected-channel care request.
        scope.launch{
            try{
                val snapshot=task.await()
                synchronized(this@GuideSync){
                    checkTarget(app,source,target,config.revision)
                    if(selected!=null && needsAttention(snapshot.entries[selected.key].orEmpty(),System.currentTimeMillis()))
                        gapRetry[source]=Retry(System.currentTimeMillis(),((gapRetry[source]?.misses?:0)+1).coerceAtMost(3))
                    else gapRetry.remove(source)
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }

    fun due(ctx:Context,source:Source,now:Long=System.currentTimeMillis()):Boolean {
        val config=runCatching{GuidePreferences.get(ctx,source)}.getOrNull()?:return false
        if(!config.automatic)return false
        val feed=synchronized(this){remembered[source]}?:return false
        synchronized(this){
            if(jobs[source]?.result?.isActive==true)return false
            if(waiting(attempted[source]?:0L,5*60_000L,now))return false
            fullRetry[source]?.let{if(waiting(it.at,fullDelay(it.misses),now))return false}
        }
        if(!hasGuide(ctx,source,feed.guide))return false
        // A failed backup may leave a warning after a good primary refresh; it is not a retry clock.
        if(synchronized(this){source in fullRetry || source in changedCatalogs})return true
        // The old zero-channel bug may have written a recent success clock with no usable data.
        if(!usable(current(ctx,source)?.snapshot))return true
        val last=refreshPrefs(ctx).getLong(clockKey(ctx,source,feed.guide),0)
        return now-last !in 0 until config.refreshHours*60*60_000L
    }

    /** Policy changes keep their cache namespace/clock; only the in-memory CAS revision changes. */
    suspend fun policyChanged(ctx:Context,source:Source,previousRevision:Long){
        val app=ctx.applicationContext;val config=GuidePreferences.get(app,source)
        if(previousRevision==Long.MAX_VALUE || config.revision!=previousRevision+1)return
        synchronized(this){
            if(GuidePreferences.get(app,source).revision!=config.revision)return
            jobs.remove(source)?.result?.cancel()
            shortJobs.filterKeys{it.first==source}.keys.toList().forEach{shortJobs.remove(it)?.result?.cancel()}
            stopCare(source);cacheProbes.remove(source)
            shortAttempt.keys.removeAll{it.source==source}
            states[source]?.takeIf{it.update.revision==previousRevision && it.feed.guide==remembered[source]?.guide}?.let{
                val update=it.update.copy(revision=config.revision)
                retain(source,it.copy(update=update));latest.value=update
            }
        }
    }
    /** Old network generations cannot restore a corrected mapping. */
    fun invalidate(ctx:Context,source:Source){
        val revision=GuidePreferences.get(ctx,source).revision
        synchronized(this){
            jobs.remove(source)?.result?.cancel()
            shortJobs.filterKeys{it.first==source}.keys.toList().forEach{shortJobs.remove(it)?.result?.cancel()}
            states.remove(source);channelCatalogs.remove(source);issues.remove(source);failures.remove(source);attempted.remove(source)
            counts.remove(source);successfulRefresh.remove(source)
            shortAttempt.keys.removeAll{it.source==source}
            fullRetry.remove(source);gapRetry.remove(source);cacheProbes.remove(source);changedCatalogs.remove(source);stopCare(source)
            val reset=Update(source,GuideCache.Snapshot(0,emptyMap()),revision)
            remembered[source]?.let{retain(source,State(reset,it,generations[source]?:0L))}
            latest.value=reset
        }
    }
    fun index(app:Context,identity:String,snapshot:GuideCache.Snapshot)=scope.launch(writer){
        try{GuideListingIndex(app,identity).replace(snapshot)}catch(_:android.database.sqlite.SQLiteException){}
    }
    private suspend fun publish(app:Context,source:Source,target:Target,config:GuidePreferences.Config,snapshot:GuideCache.Snapshot){
        val feed=target.feed
        withContext(writer){
            val ctx=currentCoroutineContext()
            fun guard(){ctx.ensureActive();checkTarget(app,source,target,config.revision)}
            guard()
            val key=identity(source,feed.guide,config.cacheRevision)
            // Commit the complete snapshot before making the update observable. The SQLite
            // viewport is a derived index, never the only copy of any provider's listings.
            GuideCache(app.cacheDir,key).write(snapshot,::guard)
            synchronized(this@GuideSync){
                guard()
                val update=Update(source,snapshot,config.revision)
                retain(source,State(update,feed,target.generation))
                latest.value=update
            }
            try{GuideListingIndex(app,key).replace(snapshot,::guard)}
            catch(e:CancellationException){throw e}
            catch(_:Exception){synchronized(this@GuideSync){failures[source]="Guide saved. Window index unavailable."}}
        }
    }
    private fun sources(feed:Lineup,c:GuidePreferences.Config):List<GuideSource> = buildList {
        if(feed.guide.isNotBlank())add(GuideSource(GuidePreferences.PRIMARY,"Provider guide",feed.guide))
        for(extra in c.extraSources)if(extra.enabled && (c.fallbackEnabled || c.mappings.values.any{it.sourceId==extra.id}))
            add(GuideSource(extra.id,extra.name,extra.url))
    }
    private fun eligible(feed:Lineup,c:GuidePreferences.Config,id:String)=feed.channels.filter{station->
        val rule=c.mappings[station.key]
        rule?.disabled!=true && (rule?.channelId.isNullOrBlank() || rule?.sourceId==id) &&
            (id==GuidePreferences.PRIMARY || c.fallbackEnabled || rule?.sourceId==id && !rule.channelId.isBlank())
    }
    private fun options(c:GuidePreferences.Config,id:String)=GuideReader.Options(
        manualIds=c.mappings.filterValues{it.sourceId==id && it.channelId.isNotBlank() && !it.disabled}.mapValues{it.value.channelId},
        offsetsMinutes=c.mappings.mapValues{it.value.offsetMinutes},globalOffsetMinutes=c.offsetMinutes,
        matchNames=c.matchNames,trustIds=id==GuidePreferences.PRIMARY)
    /** Only reuse per-stream provider rows for the exact current stream and settings. */
    private fun retainedShort(source:Source,feed:Lineup,config:GuidePreferences.Config,
        snapshot:GuideCache.Snapshot?,now:Long):Map<String,List<Show>> {
        if(!source.xtream || snapshot==null || now-snapshot.saved !in 0..GuideCache.RETENTION)return emptyMap()
        val candidates=snapshot.origins.filterValues{it=="short"}.keys
        if(candidates.isEmpty())return emptyMap()
        val streams=HashMap<String,String>();val conflicting=HashSet<String>()
        for(station in feed.channels){
            val key=station.key
            if(key !in candidates || station.streamId.isBlank())continue
            val rule=config.mappings[key]
            if(rule?.disabled==true || !rule?.channelId.isNullOrBlank())continue
            val previous=streams.putIfAbsent(key,station.streamId)
            if(previous!=null && previous!=station.streamId)conflicting.add(key)
        }
        val result=LinkedHashMap<String,List<Show>>()
        for((key,stream) in streams){
            if(key in conflicting || snapshot.matches[key]!=stream)continue
            val rows=GuideMatching.normalize(snapshot.entries[key].orEmpty())
                .filter{it.end>now && it.start<now+4*86_400_000L}
            if(rows.isNotEmpty())result[key]=rows
        }
        return result
    }
    private fun unavailable(definition:GuideSource,report:GuideReader.Report):String{
        val label=if(definition.id==GuidePreferences.PRIMARY)"Provider guide" else "Backup guide"
        return when{
            report.programsSeen==0 && report.channels.isEmpty()->"$label returned no channel identities or programmes."
            report.programsSeen==0->"$label returned channel names but no programmes."
            report.matches.isEmpty() && report.issues.values.any{it=="ambiguous_id" || it=="ambiguous_name"}->
                "$label has multiple matching channel IDs or names. Check channel assignments."
            report.matches.isEmpty() && report.issues.values.any{it=="conflicting_feed"}->
                "$label conflicts with the playlist's country, regional feed or local affiliate. Check channel assignments."
            report.relevantPrograms==0->"$label contains programmes, but their channel IDs and names do not match this playlist."
            report.matches.isEmpty()->"$label programmes could not be matched to enabled channels. Check channel assignments."
            report.usablePrograms==0->"$label has no usable programme dates, times or titles for the matched channels."
            else->"$label has no usable matching schedules after programme validation."
        }
    }

    @Synchronized fun refresh(ctx:Context,source:Source,automatic:Boolean=false):Deferred<GuideCache.Snapshot>{
        val app=ctx.applicationContext;val config=GuidePreferences.get(app,source)
        if(automatic && !config.automatic)return CompletableDeferred(current(app,source)?.snapshot?:GuideCache.Snapshot(0,emptyMap()))
        jobs[source]?.let{if(it.revision==config.revision)return it.result else it.result.cancel()}
        val task=scope.async(start=CoroutineStart.LAZY){
            synchronized(this@GuideSync){attempted[source]=System.currentTimeMillis()}
            var activeTarget:Target?=null
            try{background.withPermit{
                val target=target(source)?:run{remember(source,Feeds.openLineup(source));target(source)}
                    ?:throw RefreshFailure("The playlist could not be loaded. Open Live TV and try again.")
                activeTarget=target
                val feed=target.feed
                if(feed.channels.isEmpty())throw RefreshFailure("The playlist has no loaded channels. Open Live TV and try again.")
                val previous=cached(app,source,target,config)
                val pages=GuidePages.Store(app.cacheDir)
                val feeds=sources(feed,config)
                if(feeds.isEmpty())throw RefreshFailure("No guide source is configured. Add one in EPG Sync & Repair.")
                val rows=LinkedHashMap<String,List<Show>>()
                // Keep the provider tier separate until the latest per-stream repair is merged.
                // A backup can finish after short() and must not overwrite that provider event.
                val primaryRows=HashMap<String,List<Show>>()
                val names=HashMap<String,String>();val origins=HashMap<String,String>();val matches=HashMap<String,String>()
                val reports=LinkedHashMap<String,GuideReader.Report>();val catalogs=ArrayList<CatalogSource>()
                val failed=ArrayList<String>();val freshKeys=HashSet<String>()
                var succeeded=0;var enabledSources=0;var keptCurrent=false;var keptCached=false
                for(definition in feeds){
                    currentCoroutineContext().ensureActive()
                    checkTarget(app,source,target,config.revision)
                    val stations=eligible(feed,config,definition.id)
                    if(stations.isEmpty())continue
                    enabledSources++
                    // A complete primary near-term schedule needs no automatic backup download.
                    if(automatic && definition.id!=GuidePreferences.PRIMARY && stations.all{
                        needsAttention(rows[it.key].orEmpty(),System.currentTimeMillis()).not()
                    })continue
                    val ctx=currentCoroutineContext()
                    val report=GuideReader.Report().apply{
                        directory=app.cacheDir
                        active={ctx.isActive}
                        progress={n->if(ctx.isActive)importProgress.value=source to n}
                    }
                    val guideNames=HashMap<String,String>()
                    var fresh=false
                    val fetched=try{
                        pace(false);checkTarget(app,source,target,config.revision)
                        Feeds.fetchGuide(definition.url,stations,guideNames,LocalMarket.callsigns(app),options(config,definition.id),report).also{
                            catalogs.add(CatalogSource(definition.id,definition.label,report.channels))
                        }
                    }catch(e:CancellationException){throw e}catch(_:Exception){
                        val label=if(definition.id==GuidePreferences.PRIMARY)"Provider guide" else "Backup guide"
                        failed.add("$label could not be downloaded or read.")
                        null
                    }
                    reports[definition.id]=report
                    val validFetched=fetched.orEmpty()
                    val events=if(validFetched.isNotEmpty()){
                        succeeded++;fresh=true;freshKeys.addAll(validFetched.keys);validFetched
                    }else{
                        if(fetched!=null)failed.add(unavailable(definition,report))
                        val keys=stations.mapTo(HashSet()){it.key}
                        previous?.entries.orEmpty().filterKeys{
                            it in keys && (previous?.origins?.get(it)==definition.id ||
                                definition.id==GuidePreferences.PRIMARY && previous?.origins?.isEmpty()==true &&
                                config.cacheRevision==0L && config.mappings.isEmpty() && config.offsetMinutes==0)
                        }.also{if(it.isNotEmpty())keptCached=true}
                    }
                    val recovered=HashMap(events)
                    // Preserve only an unexpired old event whose exact identity is confirmed again.
                    for(station in stations){
                        val key=station.key;val matched=report.matches[key]?:continue
                        if(previous?.origins?.get(key)!=definition.id || previous.matches[key]!=matched)continue
                        val at=System.currentTimeMillis()
                        if(GuideWindow.program(recovered[key].orEmpty(),at)!=null)continue
                        val event=GuideWindow.program(previous.entries[key].orEmpty(),at)?:continue
                        val old=recovered[key].orEmpty();val merged=GuideMerge.gaps(old,listOf(event))
                        if(merged!=old){recovered[key]=if(old is GuidePages.Page || previous.entries[key] is GuidePages.Page)pages.freeze(merged) else merged;keptCurrent=true}
                    }
                    for((key,schedule) in recovered){
                        val valid=if(fresh)schedule else inWindow(schedule,System.currentTimeMillis(),pages)
                        if(valid.isEmpty())continue
                        val prior=rows[key]
                        rows[key]=if(prior==null)valid else {
                            val merged=GuideMerge.gaps(prior,valid)
                            if(prior is GuidePages.Page || valid is GuidePages.Page)pages.freeze(merged) else merged
                        }
                        if(definition.id==GuidePreferences.PRIMARY)primaryRows[key]=rows.getValue(key)
                        if(prior==null){
                            if(fresh){origins[key]=definition.id;matches[key]=report.matches[key]?:previous?.matches?.get(key).orEmpty()}
                            else{
                                previous?.origins?.get(key)?.let{origins[key]=it}
                                previous?.matches?.get(key)?.let{matches[key]=it}
                            }
                            names[key]=guideNames[key]?:previous?.identities?.get(key).orEmpty()
                        }
                    }
                }
                val problem=HashMap<String,String>();reports.values.forEach{problem.putAll(it.issues)};freshKeys.forEach{problem.remove(it)}
                currentCoroutineContext().ensureActive()
                synchronized(this@GuideSync){
                    checkTarget(app,source,target,config.revision)
                    val known=channelCatalogs[source].orEmpty().associateByTo(LinkedHashMap()){it.id}
                    catalogs.filter{it.channels.isNotEmpty()}.forEach{known[it.id]=it}
                    channelCatalogs[source]=known.values.toList();issues[source]=problem
                    counts[source]=Counts(reports.values.sumOf{it.channels.size},reports.values.sumOf{it.programsSeen},
                        reports.values.sumOf{it.relevantPrograms},reports.values.sumOf{it.usablePrograms})
                }
                if(enabledSources==0)throw RefreshFailure("No channels are enabled for the configured guides. Check channel assignments.")
                if(succeeded==0 || rows.values.none{it.isNotEmpty()})
                    throw RefreshFailure(failed.distinct().take(3).joinToString(" ").ifBlank{"No usable matching programme listings were returned."})
                synchronized(this@GuideSync){
                    checkTarget(app,source,target,config.revision)
                    if(failed.isNotEmpty())failures[source]="Some guide sources did not provide usable listings. "+failed.distinct().take(3).joinToString(" ")+
                        if(keptCached)" Saved listings were kept where available." else ""
                    else if(keptCurrent)failures[source]="Some listings are cached while the provider restores its schedule."
                    else failures.remove(source)
                }
                mutations.withLock{
                    val current=current(app,source)?.snapshot?:previous
                    // A successful backup must not erase other channels recovered from the old guide.
                    // Keep the original age in the origin; a new fetch must never renew that cache.
                    var keptLegacy=false
                    if(legacyAllowed(feed,config) && current!=null){
                        val now=System.currentTimeMillis()
                        val legacyKeys=current.origins.filterValues{it.startsWith(LEGACY) && legacyValid(it,now)}.keys
                        if(legacyKeys.isNotEmpty()){
                            val keys=feed.channels.mapTo(HashSet()){it.key}
                            for(key in legacyKeys)if(key in keys && rows[key].isNullOrEmpty()){
                                val events=inWindow(current.entries[key].orEmpty(),now,pages)
                                if(events.isEmpty())continue
                                rows[key]=events;origins[key]=current.origins.getValue(key);matches.remove(key)
                                current.identities[key]?.let{names[key]=it};keptLegacy=true
                            }
                        }
                    }
                    for((key,events) in retainedShort(source,feed,config,current,System.currentTimeMillis())){
                        val primary=primaryRows[key].orEmpty()
                        if(primary.isEmpty()){
                            // Origins describe a whole channel, not each event. Keep this schedule
                            // provider-only so a backup gap cannot become a trusted short next time.
                            rows[key]=events;origins[key]="short";matches[key]=current!!.matches.getValue(key)
                            current.identities[key]?.let{names[key]=it}?:names.remove(key)
                        }else{
                            // Primary overlaps win; a known short still fills missing time.
                            rows[key]=GuideMerge.gaps(GuideMerge.gaps(primary,events),rows[key].orEmpty())
                        }
                    }
                    val snapshot=GuideCache.Snapshot(System.currentTimeMillis(),rows,names,origins,matches)
                    publish(app,source,target,config,snapshot)
                    synchronized(this@GuideSync){
                        checkTarget(app,source,target,config.revision)
                        if(keptLegacy)failures[source]=(failures[source]?.plus(" ")?:"")+"Saved listings were kept where available."
                        successfulRefresh[source]=snapshot.saved
                        GuardianActivity.note(GuardianActivity.Signal.EPG)
                        fullRetry.remove(source);changedCatalogs.remove(source)
                        refreshPrefs(app).edit().putLong(clockKey(app,source,feed.guide),snapshot.saved).apply()
                    }
                    snapshot
                }
            }}catch(e:CancellationException){throw e}catch(e:Exception){
                activeTarget?.let{checkTarget(app,source,it,config.revision)}
                val reason=if(e is RefreshFailure)e.message.orEmpty() else "Guide refresh could not be completed."
                val message=reason+if(usable(current(app,source)?.snapshot))" Previously saved listings remain available." else " No usable cached listings were found."
                synchronized(this@GuideSync){
                    activeTarget?.let{checkTarget(app,source,it,config.revision)}
                    if(GuidePreferences.get(app,source).revision!=config.revision)throw CancellationException("EPG settings changed")
                    failures[source]=message
                    fullRetry[source]=Retry(System.currentTimeMillis(),((fullRetry[source]?.misses?:0)+1).coerceAtMost(4))
                }
                throw RefreshFailure(message)
            }
        }
        jobs[source]=Task(config.revision,task)
        task.invokeOnCompletion{synchronized(this){if(jobs[source]?.result===task){
            jobs.remove(source)
            if(importProgress.value?.first==source)importProgress.value=null
        }}}
        task.start();return task
    }
    /** Small selected-stream request; shared, throttled and gap-only. */
    @Synchronized fun short(ctx:Context,source:Source,station:Station):Deferred<GuideCache.Snapshot>{
        val app=ctx.applicationContext;val config=GuidePreferences.get(app,source);val key=source to station.key
        shortJobs[key]?.let{if(it.revision==config.revision)return it.result else it.result.cancel()}
        val task=scope.async(start=CoroutineStart.LAZY){
            val target=target(source)?:return@async current(app,source)?.snapshot?:GuideCache.Snapshot(0,emptyMap())
            val feed=target.feed
            val now=System.currentTimeMillis()
            val memory=current(app,source)?.snapshot?.takeIf{it.saved>0 && now-it.saved in 0..GuideCache.RETENTION &&
                synchronized(this@GuideSync){states[source]?.generation==target.generation}}
            val rule=config.mappings[station.key];var fallback=memory?:GuideCache.Snapshot(0,emptyMap())
            if(!config.automatic || !source.xtream || station.streamId.isBlank() || rule?.disabled==true || !rule?.channelId.isNullOrBlank())return@async fallback
            if(!needsAttention(fallback.entries[station.key].orEmpty(),now))return@async fallback
            val throttle=ShortKey(source,station.key,config.revision)
            synchronized(this@GuideSync){
                val previous=shortAttempt[throttle]
                if(previous!=null && waiting(previous.at,shortDelay(previous.misses),now))return@async fallback
                shortAttempt[throttle]=Retry(now,previous?.misses?:0)
                while(shortAttempt.size>256)shortAttempt.remove(shortAttempt.keys.first())
            }
            // The cheap throttle precedes disk hydration and a channel membership check.
            if(feed.channels.none{it.url==station.url && it.streamId==station.streamId})return@async fallback
            val previous=memory?:cached(app,source,target,config)
            fallback=previous?:fallback
            if(!needsAttention(fallback.entries[station.key].orEmpty(),System.currentTimeMillis()))return@async fallback
            fun record(missing:Boolean){synchronized(this@GuideSync){
                checkTarget(app,source,target,config.revision)
                val misses=if(missing)((shortAttempt[throttle]?.misses?:0)+1).coerceAtMost(4) else 0
                shortAttempt[throttle]=Retry(System.currentTimeMillis(),misses)
            }}
            val fetched=try{foreground.withPermit{
                pace(true);checkTarget(app,source,target,config.revision);Feeds.fetchShortGuide(source,station)
            }}catch(e:CancellationException){throw e}catch(_:Exception){record(true);return@async fallback}
            val events=GuideMerge.shifted(fetched,config.offsetMinutes+(rule?.offsetMinutes?:0))
                .filter{it.end>now-7*86_400_000L && it.start<now+4*86_400_000L}
            if(events.isEmpty()){record(true);return@async fallback}
            mutations.withLock{
                currentCoroutineContext().ensureActive()
                checkTarget(app,source,target,config.revision)
                val current=current(app,source)?.snapshot?.takeIf{it.saved>0}?:previous
                val old=current?.entries?.get(station.key).orEmpty()
                val reliable=old.filterNot{FightSlots.generic(it) || it.end-it.start>86400000L}
                val combined=GuideMerge.gaps(GuideMatching.normalize(reliable),events)
                if(GuideWindow.program(events,now)!=null && GuideWindow.program(combined,now)==GuideWindow.program(events,now))
                    GuardianActivity.note(GuardianActivity.Signal.EPG)
                record(needsAttention(combined,System.currentTimeMillis()))
                if(combined==old)return@withLock current?:fallback
                val entries=HashMap(current?.entries.orEmpty());entries[station.key]=combined
                val origins=HashMap(current?.origins.orEmpty());val matches=HashMap(current?.matches.orEmpty())
                if(station.key !in origins){origins[station.key]="short";matches[station.key]=station.streamId}
                val snapshot=GuideCache.Snapshot(System.currentTimeMillis(),entries,current?.identities.orEmpty(),origins,matches)
                publish(app,source,target,config,snapshot);snapshot
            }
        }
        shortJobs[key]=Task(config.revision,task)
        task.invokeOnCompletion{synchronized(this){if(shortJobs[key]?.result===task)shortJobs.remove(key)}}
        task.start();return task
    }
}
