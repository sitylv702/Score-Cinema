package com.niteowltv.player

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.*
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class HighlightStore(private val ctx:Context,private val url:(VideoSource)->String={it.url},
    private val clock:()->Long=System::currentTimeMillis) {
    private val dir=File(ctx.cacheDir,"highlights-v1").apply{mkdirs()}
    private val prefs=ctx.getSharedPreferences("highlights-http-v1",0)
    private val schedule=ScheduleStore(ctx.cacheDir)
    private val scheduleLocks=java.util.concurrent.ConcurrentHashMap<String,Mutex>()
    private data class Evidence(val at:Long,val days:Int,val network:Boolean,val slate:Slate)
    private val evidence=java.util.concurrent.ConcurrentHashMap<String,Evidence>()
    private suspend fun games(league:String,now:Long,network:Boolean,days:Int):Slate=scheduleLocks.getOrPut(league){Mutex()}.withLock{
        val prior=evidence[league]
        if(prior!=null && prior.days>=days && (!network || prior.network) &&
            now<HighlightFreshness.nextPacificMidnight(prior.at) && now-prior.at in 0 until (if(prior.slate.unavailable>0)120000L else 300000L))
            return@withLock prior.slate
        val result=schedule.highlightEvidence(league,now,network,days)
        evidence[league]=Evidence(now,days,network,result)
        result
    }

    private fun linkedSources(now:Long):List<VideoSource>{
        val owners=HighlightCatalog.sources.associateBy{it.channel}
        return prefs.all.asSequence().filter{it.key.startsWith("playlist:")}.mapNotNull{(key,value)->
            val owner=owners[key.substringAfter(':').substringBefore(':')]
            if(owner==null || value !is Long || value<now-HighlightFreshness.WINDOW)null
            else owner.copy(playlist=key.substringAfterLast(':'))
        }.toList()
    }
    suspend fun cachedTeamSources(league:String)=withContext(Dispatchers.IO){
        (HighlightCoverage.teamPublishers+linkedSources(clock())).filter{
            (league==HighlightCatalog.leagues.first() || it.league==league) && (file(it).baseFile.exists() || File(dir,it.key+".verified").exists())
        }
    }
    suspend fun discover(league:String,eligible:List<Highlight>):List<VideoSource> =withContext(Dispatchers.IO){
        val now=clock()
        val families=HighlightCoverage.teams.keys.filter{league==HighlightCatalog.leagues.first() || league==it}
        val matches=coroutineScope{families.map{family->async{games(family,now,true,2).events}}.awaitAll().flatten()}
        val deferred=prefs.all.asSequence().filter{it.key.startsWith("discover:") && (it.value as? Long ?: 0L)>now}
            .map{it.key.substringAfter(':')}.toSet()
        val selected=HighlightCoverage.discoverySources(league,matches,eligible,deferred)
        val publisherLinks=linkedSources(now).filter{
            (league==HighlightCatalog.leagues.first() || it.league==league) && it.key !in deferred
        }.take(4)
        selected+publisherLinks
    }
    private fun recordPlaylists(doc:org.jsoup.nodes.Document,source:VideoSource,now:Long){
        if(source.playlist!=null || source.team!=null || source !in HighlightCatalog.sources)return
        val found=doc.getElementsByTag("media:description").asSequence().flatMap{it.wholeText().lineSequence()}
            .filter{linkLabel.containsMatchIn(it)}.flatMap{line->playlistLink.findAll(line).map{it.groupValues[1]}}
            .distinct().take(2).toList()
        if(found.isNotEmpty()){
            val editor=prefs.edit()
            for(id in found)editor.putLong("playlist:"+source.channel+":"+id,now)
            editor.apply()
        }
    }
    private fun file(s:VideoSource)=AtomicFile(File(dir,s.key))
    private data class Parsed(val stamp:Long,val size:Long,val at:Long,val clips:List<Highlight>)
    private val parsed=java.util.concurrent.ConcurrentHashMap<String,Parsed>()
    fun invalidateParsed(){parsed.clear()}
    suspend fun cached(s:VideoSource)=withContext(Dispatchers.IO){sourceLock(s.key).withLock{cachedLocked(s)}}
    private suspend fun cachedLocked(s:VideoSource):List<Highlight> =withContext(Dispatchers.IO){
        val source=file(s);val stamp=source.baseFile.lastModified();val size=source.baseFile.length();val now=clock()
        val prior=parsed[s.key]
        if(prior!=null && stamp!=0L && prior.stamp==stamp && prior.size==size && now-prior.at in 0 until 60_000L && prior.clips.isNotEmpty() && prior.clips.all{HighlightFreshness.eligible(it.eventAt,now)})
            return@withContext prior.clips.filter{HighlightFreshness.eligible(it.eventAt,now)}
        try{
            val result=VerifiedHighlightFeed(dir,s).cached(now) ?: run {
                if(stamp==0L && !File(source.baseFile.path+".bak").exists())return@withContext emptyList()
                val raw=source.openRead().bufferedReader().use{it.readText()}
                verified(raw,s,now,false).clips
            }
            parsed[s.key]=Parsed(source.baseFile.lastModified(),source.baseFile.length(),now,result)
            result
        }catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
    }
    private data class Verification(val clips:List<Highlight>,val delayed:Boolean)
    private suspend fun verified(raw:String,s:VideoSource,now:Long,network:Boolean,
        available:(suspend (List<Highlight>)->Unit)?=null):Verification{
        val doc=org.jsoup.Jsoup.parse(raw,"",org.jsoup.parser.Parser.xmlParser())
        val explicit=HighlightCatalog.parse(doc,s,now,emptyList())
        val explicitIds=explicit.mapTo(hashSetOf()){it.id}
        var unresolved=false
        var oldest=now
        val needsSchedule=doc.getElementsByTag("entry").mapNotNull{entry->
            val id=entry.getElementsByTag("yt:videoId").firstOrNull()?.text().orEmpty()
            val title=entry.getElementsByTag("title").firstOrNull()?.text().orEmpty()
            val upload=HighlightFreshness.instant(entry.getElementsByTag("published").firstOrNull()?.text().orEmpty())
            val candidate=HighlightCatalog.videoId.matches(id) &&
                (upload==null || HighlightFreshness.eligible(upload,now)) && HighlightCatalog.isCandidate(title) &&
                HighlightFreshness.mayNeedSchedule(title,entry.getElementsByTag("media:description").firstOrNull()?.wholeText().orEmpty(),
                    entry.getElementsByTag("yt:recorded").firstOrNull()?.text().orEmpty())
            if(candidate && upload!=null)oldest=minOf(oldest,upload)
            if(candidate && id !in explicitIds)unresolved=true
            if(candidate)id else null
        }.isNotEmpty()
        val scopeLeague=when(s.name){
            "Major League Soccer"->"MLS";"Premier League"->"Premier League";"UEFA"->"Champions League"
            "Bundesliga"->"Bundesliga";"LALIGA"->"La Liga";"Serie A"->"Serie A"
            "Ligue 1 McDonald's 🇬🇧"->"Ligue 1";"ESPN College Football","CFB ON FOX","CBS Sports College Football"->"NCAA Football"
            else->s.league
        }
        val days=if(scopeLeague=="NFL" || scopeLeague in HighlightCoverage.combat)7 else
            ((now-oldest)/86400000L+2L).toInt().coerceIn(2,7)
        // Publisher event dates can be verified before an optional scoreboard responds.
        // Use any in-memory scoreboard to reject known contradictions at first draw.
        if(available!=null && needsSchedule && explicit.isNotEmpty()){
            val known=evidence[scopeLeague]?.slate?.events.orEmpty()
            val first=if(known.isEmpty())explicit else HighlightCatalog.parse(doc,s,now,known)
            val proved=first.filter{it.dateBasis=="recorded" || it.dateBasis=="publisher event date" || it.game!=null}
            if(proved.isNotEmpty())available(proved)
        }
        val slate=if(needsSchedule) games(scopeLeague,now,network,days) else null
        val games=slate?.events.orEmpty()
        val clips=if(slate==null)explicit else HighlightCatalog.parse(doc,s,now,games)
        val delayed=unresolved && slate!=null && (slate.unavailable>0 || slate.stale)
        currentCoroutineContext().ensureActive()
        val retained=VerifiedHighlightFeed(dir,s).update(doc,clips,now,delayed,games)
        if(network)recordPlaylists(doc,s,now)
        parsed.remove(s.key)
        return Verification(retained,delayed)
    }
    private fun write(target:AtomicFile,xml:String){
        val stream=target.startWrite()
        try{stream.write(xml.toByteArray());target.finishWrite(stream)}
        catch(e:Exception){target.failWrite(stream);throw e}
    }
    @Volatile private var lastPruned=0L
    suspend fun purgeExpired()=withContext(Dispatchers.IO){
        val now=clock()
        if(now-lastPruned in 0 until TTL)return@withContext
        lastPruned=now
        val extra=linkedSources(now)
        val available=(HighlightCatalog.sources+HighlightCoverage.supplements(now)+HighlightCoverage.teamPublishers+extra)
            .distinctBy{it.key}.filter{file(it).baseFile.exists()}
        val removed=prefs.all.filter{it.key.startsWith("playlist:") && (it.value as? Long ?: 0L)<now-HighlightFreshness.WINDOW}
        if(removed.isNotEmpty()){
            val edit=prefs.edit()
            val keep=available.mapTo(hashSetOf()){it.key}
            for(name in removed.keys){
                edit.remove(name)
                val id=name.substringAfterLast(':')
                if(id !in keep && id.matches(Regex("PL[A-Za-z0-9_-]{10,60}"))){
                    sourceLock(id).withLock{
                        AtomicFile(File(dir,id)).delete()
                        AtomicFile(File(dir,id+".verified")).delete()
                        parsed.remove(id)
                    }
                    for(prefix in listOf("","etag:","complete:","raw-v2:","retry:","discover:"))edit.remove(prefix+id)
                }
            }
            edit.apply()
        }
        val retained=available.flatMap{cached(it)}.mapTo(hashSetOf()){it.image}
        try{
            val urls=imageHttp?.cache?.urls()?:return@withContext
            while(urls.hasNext()){
                val url=urls.next()
                if(url !in retained){urls.remove();LogoLoader.forget(url)}
            }
        }catch(_:IOException){/* Cache maintenance can retry on the next foreground refresh. */}
    }
    /** Only CuratedRefresh calls this entry point. Feed and thumbnail work share
     * a bounded section pass independent of UI filters and view lifetimes. */
    suspend fun refreshSection(force:Boolean,metadataReady:suspend ()->Unit):Boolean=coroutineScope{
        val now=clock()
        val first=(HighlightCatalog.sources+HighlightCoverage.supplements(now)).distinctBy{it.key}
        val seen=HashSet<String>()
        val videos=linkedMapOf<String,Highlight>()
        var complete=true
        suspend fun collect(sources:List<VideoSource>){
            for(batch in sources.filter{seen.add(it.key)}.chunked(2)){
                val updates=batch.map{source->async{refresh(source,null,force)}}.awaitAll()
                for(result in updates){
                    if(result.delayed)complete=false
                    for(h in result.clips)videos[h.id]=h
                }
            }
        }
        collect(first)
        val discovered=discover(HighlightCatalog.leagues.first(),videos.values.toList())
        collect(discovered+HighlightCoverage.teamPublishers+cachedTeamSources(HighlightCatalog.leagues.first()))
        metadataReady()
        val thumbnails=thumbnailClient(ctx)
        val byUrl=videos.values.sortedByDescending{it.published}.map{it.image}.filter{it.startsWith("https://")}.distinct()
        for(url in byUrl){
            ensureActive()
            val request=Request.Builder().url(url).header("User-Agent","NiteOwlTV/1.0")
            try{
                val cached=thumbnails.newCall(request.cacheControl(CacheControl.FORCE_CACHE).build()).readCancellable{it.isSuccessful}
                if(!cached){
                    thumbnails.newCall(request.removeHeader("Cache-Control").build()).readCancellable{r->
                        val src=r.body?.source()
                        if(r.isSuccessful && src!=null && !src.request(1024L*1024+1))src.skip(src.buffer.size)
                    }
                }
            }catch(e:IOException){/* Keep the cached listing when a thumbnail is unavailable. */}
        }
        val rails=HighlightCatalog.catalog(videos.values.toList(),HighlightCatalog.leagues.first(),now)
        val lengths=HighlightDurations(ctx)
        for(video in (rails.top.take(8)+rails.recent.take(8)).distinctBy{it.id}){
            if(video.duration==null)lengths.fetch(video)
        }
        purgeExpired()
        complete
    }
    data class Update(val clips:List<Highlight>,val delayed:Boolean)
    // Share the bounded publisher transport, retry policy, raw XML and conditional requests.
    // Never insert upload-only clips into the event-verified feed.
    suspend fun gallery(s:VideoSource,network:Boolean):Update=withContext(Dispatchers.IO){
        sourceLock(s.key).withLock {
            val now=clock()
            val target=file(s)
            val cached=try {
                EliteGalleryFeed.parse(target.openRead().bufferedReader().use{it.readText()},s,now)
            }catch(_:Exception){emptyList()}
            if(!network || cached.isNotEmpty() && prefs.getLong(s.key,0)>now)return@withLock Update(cached,false)
            if(prefs.getLong("backoff",0)>now || prefs.getLong("retry:"+s.key,0)>now)return@withLock Update(cached,true)
            try{
                val reply=gate.withPermit {
                    if(prefs.getLong("backoff",0)>clock())return@withPermit null
                    val req=Request.Builder().url(url(s))
                    if(cached.isNotEmpty())prefs.getString("etag:"+s.key,null)?.let{req.header("If-None-Match",it)}
                    read(req.build())
                }?:return@withLock Update(cached,true)
                if(reply.code==429 || reply.code==503){
                    prefs.edit().putLong(if(reply.code==429)"backoff" else "retry:"+s.key,now+reply.waitMs).apply()
                    return@withLock Update(cached,true)
                }
                if(reply.code==304 && cached.isNotEmpty()){
                    prefs.edit().putLong(s.key,now+TTL).apply()
                    return@withLock Update(cached,false)
                }
                if(reply.code!=200)return@withLock Update(cached,true)
                val clips=EliteGalleryFeed.parse(reply.body,s,now)
                if(clips.isEmpty())return@withLock Update(cached,true)
                ensureActive()
                write(target,reply.body)
                parsed.remove(s.key)
                prefs.edit().putBoolean("raw-v2:"+s.key,true).putLong(s.key,now+TTL)
                    .putString("etag:"+s.key,reply.etag).remove("complete:"+s.key).remove("retry:"+s.key).apply()
                Update(clips,false)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){Update(cached,true)}
        }
    }
    suspend fun refresh(s:VideoSource):Update=refresh(s,null)
    suspend fun refresh(s:VideoSource,available:(suspend (List<Highlight>)->Unit)?,force:Boolean=false):Update=withContext(Dispatchers.IO){
        sourceLock(s.key).withLock {
            val now=clock()
            parsed[s.key]?.takeIf{!force && it.clips.isNotEmpty() && now-it.at in 0..120000 && prefs.getLong(s.key,0)>now && prefs.getLong("complete:"+s.key,0)>now && it.clips.all{h->HighlightFreshness.eligible(h.eventAt,now)}}?.let{return@withLock Update(it.clips,false)}
            val has=file(s).baseFile.isFile
            if(s.team!=null || s.playlist!=null)prefs.edit().putLong("discover:"+s.key,now+if(s.team!=null)4*3600000L else TTL).apply()
            if(prefs.getLong("backoff",0)>now || prefs.getLong("retry:"+s.key,0)>now)
                return@withLock Update(cachedLocked(s),true)
            val rawCache=prefs.getBoolean("raw-v2:"+s.key,false)
            try {
                if(!force && has && rawCache && prefs.getLong(s.key,0)>now){
                    val checked=verified(file(s).openRead().bufferedReader().use{it.readText()},s,now,true,available)
                    return@withLock Update(checked.clips,checked.delayed)
                }
                // Keep publisher I/O permits separate from event-schedule lookups.
                // Otherwise a slow scoreboard can block unrelated sports feeds.
                val reply=gate.withPermit {
                    if(prefs.getLong("backoff",0)>clock())return@withPermit null
                    val req=Request.Builder().url(url(s))
                    if(has && rawCache)prefs.getString("etag:"+s.key,null)?.let{req.header("If-None-Match",it)}
                    read(req.build())
                } ?: return@withLock Update(cachedLocked(s),true)
                if(reply.code==429 || reply.code==503) {
                    // A publisher-specific 503 must not suppress all other leagues.
                    val key=if(reply.code==429)"backoff" else "retry:"+s.key
                    prefs.edit().putLong(key,now+reply.waitMs).apply()
                    return@withLock Update(cachedLocked(s),true)
                }
                if(reply.code==304 && has){
                    prefs.edit().putLong(s.key,now+TTL).apply()
                    val checked=verified(file(s).openRead().bufferedReader().use{it.readText()},s,now,true,available)
                    return@withLock Update(checked.clips,checked.delayed)
                }
                if(reply.code!=200)throw IOException("Feed unavailable")
                // Preserve full publisher XML even if some dates await verification.
                val checked=verified(reply.body,s,now,true,available)
                ensureActive()
                val target=file(s)
                write(target,reply.body)
                prefs.edit().putBoolean("raw-v2:"+s.key,true).putLong("complete:"+s.key,if(checked.delayed)0 else now+120000).putLong(s.key,now+TTL).putString("etag:"+s.key,reply.etag).remove("retry:"+s.key).apply()
                parsed[s.key]=Parsed(target.baseFile.lastModified(),target.baseFile.length(),now,checked.clips)
                Update(checked.clips,checked.delayed)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                prefs.edit().putLong("retry:"+s.key,now+300000L).apply()
                Update(cachedLocked(s),true)
            }
        }
    }
    private data class Reply(val code:Int,val body:String,val etag:String?,val waitMs:Long)
    private suspend fun read(req:Request):Reply=suspendCancellableCoroutine{cont->
        val call=http.newCall(req)
        cont.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){if(cont.isActive)cont.resumeWithException(e)}
            override fun onResponse(call:Call,response:Response){
                try {response.use{r->
                    val bytes=if(r.code==200) r.body?.source()?.let { input ->
                        if(input.request(768*1024L+1))throw IOException("Feed too large")
                        input.readByteArray()
                    } else null
                    val wait=r.header("Retry-After")?.toLongOrNull()?.coerceIn(60,86400)?.times(1000)?:900000L
                    if(cont.isActive)cont.resume(Reply(r.code,bytes?.toString(Charsets.UTF_8).orEmpty(),r.header("ETag"),wait))
                }}catch(e:Exception){if(cont.isActive)cont.resumeWithException(e)}
            }
        })
    }
    companion object{
        @Volatile private var imageHttp:OkHttpClient?=null
        fun thumbnailClient(context:Context):OkHttpClient=imageHttp?:synchronized(this){
            imageHttp?:Feeds.http.newBuilder().cache(Cache(File(context.cacheDir,"highlight-images"),12L*1024*1024)).build().also{imageHttp=it}
        }
        fun offlineThumbnails(ctx:Context)=thumbnailClient(ctx).newBuilder().addInterceptor{chain->
            chain.proceed(chain.request().newBuilder().cacheControl(CacheControl.FORCE_CACHE).build())
        }.build()
        const val TTL=30*60*1000L
        private val http=Feeds.http.newBuilder().callTimeout(12,TimeUnit.SECONDS).build()
        private val gate=Semaphore(3)
        private val linkLabel=Regex("""(?i)highlights?|recaps?|condensed games?|top plays""")
        private val playlistLink=Regex("""(?i)https://(?:www\.)?youtube\.com/playlist\?list=(PL[A-Za-z0-9_-]{10,60})(?![A-Za-z0-9_-])""")
        private val locks=Array(127){Mutex()}
        private fun sourceLock(key:String)=locks[(key.hashCode() and Int.MAX_VALUE)%locks.size]
    }
}
