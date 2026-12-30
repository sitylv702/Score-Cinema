package com.niteowltv.ondemand

import android.content.Context
import com.google.gson.Gson
import com.nuvio.app.features.addons.*
import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.details.MetaDetailsParser
import com.nuvio.app.features.streams.StreamParser
import org.json.*
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URI
import java.net.URL
import okio.ByteString.Companion.encodeUtf8
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

fun arrayObjects(a:JSONArray?):List<JSONObject> = (0 until (a?.length()?:0)).mapNotNull { a?.optJSONObject(it) }
fun obj(vararg pairs:Pair<String,Any?>):JSONObject=JSONObject().also { j->pairs.forEach { (k,v)->j.put(k,v?:JSONObject.NULL) } }
fun String.digest()=encodeUtf8().sha256().hex()
data class Source(val url:String,val external:Boolean,val headers:Map<String,String>,val subtitles:List<Triple<String,String,String>>,val owner:String)
class Engine private constructor(val ctx:Context) {
    val db=(ctx.applicationContext as? SignatureApplication)?.store?:Store(ctx)
    private class RequestScope(val deferred:Boolean) {
        val cancelled=AtomicBoolean(false)
        val calls=ConcurrentHashMap.newKeySet<okhttp3.Call>()
    }
    private val requestScope=ThreadLocal<RequestScope>()
    private val activeRequests=ConcurrentHashMap<String,RequestScope>()
    /** A bridge request owns only its own HTTP calls, never the player's transport. */
    fun <T> request(key:String,deferDuringPlayback:Boolean=false,block:()->T):T {
        val scope=RequestScope(deferDuringPlayback);val previous=requestScope.get()
        activeRequests[key]=scope;requestScope.set(scope)
        try { return block() } finally {
            activeRequests.remove(key,scope)
            scope.calls.clear()
            if(previous==null)requestScope.remove() else requestScope.set(previous)
        }
    }
    fun cancelRequest(key:String) {
        activeRequests[key]?.let { scope->
            scope.cancelled.set(true)
            scope.calls.forEach { it.cancel() }
        }
    }
    // A bounded synchronous read from Elite Home must not open the bridge, discovery
    // workers or stream endpoints. OkHttp executes these application interceptors on the caller.
    private val homeCatalog=ThreadLocal<Boolean>()
    internal fun <T> readHomeCatalog(block:()->T):T{
        check(requestScope.get()==null && homeCatalog.get()==null)
        homeCatalog.set(true)
        try{return block()}finally{homeCatalog.remove()}
    }
    private fun homeRequestAllowed(request:Request):Boolean{
        if(!com.niteowltv.player.LiveVisibility.eliteHomeOnly || playing || request.method!="GET")return false
        val url=request.url
        return when(url.host){
            "v3-cinemeta.strem.io"->url.encodedPath in setOf("/catalog/movie/top.json","/catalog/series/top.json")
            "api.themoviedb.org"->url.encodedPath in setOf("/3/discover/movie","/3/discover/tv")
            "7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club"->
                url.encodedPath.endsWith("/manifest.json") || url.encodedPath.substringAfter("/catalog/","") in
                    setOf("movie/nfx.json","movie/amp.json","movie/dnp.json","series/nfx.json","series/amp.json","series/dnp.json",
                        "movie/hbm.json","movie/atp.json","movie/pmp.json","series/hbm.json","series/atp.json","series/pmp.json")
            else->false
        }
    }
    val http=OkHttpClient.Builder()
        .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
        .connectionPool(okhttp3.ConnectionPool(16, 5, TimeUnit.MINUTES))
        .followSslRedirects(false).addInterceptor { chain ->
        val blocked=if(homeCatalog.get()==true) !homeRequestAllowed(chain.request())
            else com.niteowltv.player.LiveVisibility.active || !NexusMasterGate.isOnDemandVisible() && requestScope.get()!=null
        if(blocked || !chain.request().url.isHttps)throw java.io.IOException("On Demand connection deferred")
        val scope=requestScope.get()
        if(Thread.currentThread().isInterrupted || scope?.cancelled?.get()==true)
            throw java.io.InterruptedIOException("Request cancelled")
        if(scope?.deferred==true && playing)
            throw java.io.InterruptedIOException("Background refresh paused during playback")
        val call=chain.call();scope?.calls?.add(call)
        try {
            if(scope?.cancelled?.get()==true){call.cancel();throw java.io.InterruptedIOException("Request cancelled")}
            if(homeCatalog.get()==true){
                chain.withConnectTimeout(2500,TimeUnit.MILLISECONDS).withReadTimeout(4000,TimeUnit.MILLISECONDS)
                    .proceed(chain.request())
            }else chain.proceed(chain.request())
        } catch(error:Exception) { scope?.calls?.remove(call);throw error }
    }.connectTimeout(8,TimeUnit.SECONDS).readTimeout(14,TimeUnit.SECONDS).callTimeout(24,TimeUnit.SECONDS).build()
    val artClient by lazy { http.newBuilder().cache(com.niteowltv.player.SharedArt.cache(ctx)).build() }
    private val streamHttp by lazy { http.newBuilder().readTimeout(35,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS).build() }
    init {
        NexusMasterGate.onExit = {
            if(!NexusMasterGate.isOnDemandVisible() || com.niteowltv.player.LiveVisibility.active){
                activeRequests.keys.forEach(::cancelRequest)
                http.dispatcher.cancelAll()
            }
        }
        com.niteowltv.player.LiveVisibility.onLiveForeground = {
            // Cancel ONLY NEXUS background work on Live TV foreground; never touch the live player.
            NexusMasterGate.pauseBackgroundWork(ctx)
        }
    }
    @Volatile var episodeQueue=JSONArray()
    val sources=ConcurrentHashMap<String,Source>()
    private val gson=Gson()
    private val gates=ConcurrentHashMap<String,FutureTask<Pair<String,Boolean>>>()
    private val staleRetryAfter=ConcurrentHashMap<String,Long>()
    private val cacheGeneration=AtomicLong(0)
    private val mLock=Any()
    val usedStale=ThreadLocal<Boolean>()
    val networks by lazy { NetworkCatalog(this) }
    val featured by lazy { FeaturedFeed(this) }
    val calendar by lazy { ReleaseCalendar(this) }
    val comingSoon by lazy { ComingSoon(this) }
    val providers by lazy { Providers(this) }
    private val profilesTrakt=java.util.concurrent.ConcurrentHashMap<String,Trakt>()
    val nexus by lazy { NexusAndroidHost(this) }
    val trakt:Trakt get(){val id=db.profileId();return profilesTrakt[id]?:synchronized(profilesTrakt){profilesTrakt[id]?:Trakt(this,id).also{profilesTrakt[id]=it}}}
    fun retireProfile(id:String){profilesTrakt.remove(id)?.close()}
    val mediaProviders by lazy { PlaybackProviders(this) }
    val playback by lazy { PlaybackLookup(this) }
    val feeds by lazy { Feeds(this) }
    @Volatile var playing=false
    private val builtin=linkedMapOf("cinema" to "https://v3-cinemeta.strem.io/manifest.json","service" to serviceManifest(),"watch" to "https://watchhub.strem.io/manifest.json")
    private fun serviceManifest():String {
        val spec="nfx,amp,dnp,hbm,atp,pmp,pcp,stz,dpe::US:1:0:0:"
        val b=java.net.URLEncoder.encode(android.util.Base64.encodeToString(spec.toByteArray(),android.util.Base64.NO_WRAP),"UTF-8")
        return "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/"+b+"/manifest.json"
    }
    val codes=mapOf("netflix" to "nfx","prime-video" to "amp","disney-plus" to "dnp","hbo-max" to "hbm","apple-tv-plus" to "atp","paramount-plus" to "pmp","peacock" to "pcp","starz" to "stz","discovery-plus" to "dpe")
    val labels=mapOf("cinema" to "Cinemeta","service" to "US Streaming Catalogs","watch" to "WatchHub")
    private fun users():MutableList<JSONObject> = arrayObjects(JSONArray(db.read("settings","addons")?.second?:"[]")).toMutableList()
    private fun all():List<JSONObject> {
        val mine=users()
        return mine+builtin.map { (id,u)->obj("key" to id,"url" to u,"label" to labels[id],"enabled" to (db.read("settings","on:"+id)?.second!="false"),"system" to true) }
    }
    fun addon(id:String):JSONObject{
        // Custom instances have UUID keys. A lookup does not need to open the
        // settings of every other provider or construct the full settings page.
        val u=builtin[id]?:return users().firstOrNull{it.optString("key")==id}?:error("This add-on was removed.")
        return obj("key" to id,"url" to u,"label" to labels[id],"enabled" to (db.read("settings","on:"+id)?.second!="false"),"system" to true)
    }
    fun enabled(id:String)=runCatching{addon(id).optBoolean("enabled",true)}.getOrDefault(false)
    fun getText(url:String):String = getText(url,http)
    private fun getText(url:String,client:OkHttpClient):String {
        require(url.toHttpUrlOrNull()?.isHttps==true){"An HTTPS endpoint is required."}
        val q=Request.Builder().url(url).header("User-Agent","NITEOWL-On-Demand/1.0 (Android; Stremio)").build()
        client.newCall(q).execute().use { r->
            if(!r.isSuccessful) error("Provider returned HTTP "+r.code+".")
            if(r.request.url.scheme!="https") error("Provider requires a secure endpoint.")
            val body=r.body?:error("Provider returned an empty response.")
            require(body.contentLength()<=16_000_000){"Provider response is too large."}
            val src=body.source(); if(src.request(16_000_001)) error("Provider response is too large.")
            return src.readUtf8()
        }
    }
    fun cached(scope:String,key:String,force:Boolean=false,loader:()->String):String {
        val bucket="cache:"+scope;val h=key.digest()
        val epoch=cacheGeneration.get()
        val gate=epoch.toString()+"|"+bucket+"|"+h
        // Join an already-running read before touching SQLite on each duplicate.
        gates[gate]?.let{job->
            val result=job.get()
            if(result.second)usedStale.set(true)
            return result.first
        }
        val before=db.read(bucket,h)
        if(!force && before!=null && Store.day(before.first)==Store.day()) return before.second
        if(before!=null && ((playing&&requestScope.get()?.deferred==true)||
            (!force&&(staleRetryAfter[gate]?:0L)>android.os.SystemClock.elapsedRealtime()))){
            usedStale.set(true);return before.second
        }
        val task=FutureTask { try {
            loader().also { if(cacheGeneration.get()==epoch) db.write(bucket,h,it);staleRetryAfter.remove(gate) } to false
        } catch(e:Exception){
            if(Thread.currentThread().isInterrupted||requestScope.get()?.cancelled?.get()==true)throw e
            if(before==null)throw e
            // An offline stale page should not immediately retry every poster's request.
            if(staleRetryAfter.size>256)staleRetryAfter.entries.removeIf{it.value<android.os.SystemClock.elapsedRealtime()}
            if(staleRetryAfter.size<512)staleRetryAfter[gate]=android.os.SystemClock.elapsedRealtime()+20_000
            before.second to true
        } }
        val job=gates.putIfAbsent(gate,task)?:task
        if(job===task) task.run()
        try { val result=job.get();if(result.second)usedStale.set(true);return result.first }
        finally { if(job.isDone)gates.remove(gate,job) }
    }
    fun clearCache(){cacheGeneration.incrementAndGet();manifestSummary.clear();staleRetryAfter.clear();db.clearCache();artClient.cache?.evictAll();http.connectionPool.evictAll()}
    fun manifest(id:String,force:Boolean=false):JSONObject {
        if(force)manifestSummary.remove(id)
        val ad=addon(id);val u=ad.getString("url")
        val json=cached(id,"manifest",force){val body=getText(u);AddonManifestParser.parse(u,body);body}
        val result=JSONObject(json)
        if(id !in builtin && (result.optString("name").contains("aiometadata",true)||result.optString("id").contains("aiometadata",true)) && db.read("addon-kind",id)?.second!="aiometa")
            db.write("addon-kind",id,"aiometa")
        return result
    }
    fun normalUrl(raw:String):String {
        val s=raw.trim().replaceFirst(Regex("^stremio://",RegexOption.IGNORE_CASE),"https://")
        val uri=URI(s);require(uri.scheme.equals("https",true)&&!uri.host.isNullOrBlank()&&uri.rawUserInfo==null){"Enter a configured HTTPS manifest URL."}
        val base=s.substringBefore('#').substringBefore('?').trimEnd('/')
        return (if(base.endsWith("/manifest.json",true)) base else base+"/manifest.json")+(uri.rawQuery?.let{"?"+it}?:"")
    }
    fun check(raw:String):JSONObject {
        val u=normalUrl(raw);val body=getText(u)
        val parsed=runCatching{AddonManifestParser.parse(u,body)}.getOrElse{error("This endpoint did not return a Stremio add-on manifest. Use its configured installation URL.")}
        require(parsed.resources.isNotEmpty()||parsed.catalogs.isNotEmpty()){"This manifest has no active resources. Save the configuration at the provider and use its install URL."}
        return obj("label" to parsed.name,"catalogs" to parsed.catalogs.size,"resources" to JSONArray(parsed.resources.map{it.name}),"manifest" to JSONObject(body),"url" to u)
    }
    fun install(checked:JSONObject,label:String,replaceId:String=""):String = synchronized(mLock) {
        val mine=users();val u=checked.getString("url"); val existing=all().firstOrNull{it.optString("url")==u}
        if(existing!=null && existing.optString("key")!=replaceId) error("This exact configured URL is already installed.")
        val row=if(replaceId.isBlank()) obj("key" to UUID.randomUUID().toString(),"enabled" to true).also{mine+=it} else mine.firstOrNull{it.optString("key")==replaceId}?:error("Select an existing custom instance.")
        val id=row.getString("key");row.put("url",u);row.put("label",label.trim().ifBlank{checked.getString("label")});row.put("system",false)
        cacheGeneration.incrementAndGet();db.purge("cache:"+id);db.purge("cache:view");db.write("settings","addons",JSONArray(mine).toString());db.write("cache:"+id,"manifest".digest(),checked.getJSONObject("manifest").toString());id
    }
    fun list():JSONArray=JSONArray(all().map{obj("id" to it.optString("key"),"label" to it.optString("label"),"system" to it.optBoolean("system"),"enabled" to it.optBoolean("enabled",true))})
    fun change(id:String,action:String,value:String)=synchronized(mLock){
        if(action=="refresh"){manifest(id,true);return@synchronized}
        if(builtin.containsKey(id)){require(action=="toggle");db.purge("cache:view");db.write("settings","on:"+id,(!enabled(id)).toString());return@synchronized}
        val mine=users();val ix=mine.indexOfFirst{it.getString("key")==id};require(ix>=0)
        when(action){
            "toggle"->mine[ix].put("enabled",!mine[ix].optBoolean("enabled",true))
            "rename"->mine[ix].put("label",value.trim().ifEmpty{error("Enter a display name.")})
            "up","down"->{val to=(ix+if(action=="up") -1 else 1).coerceIn(0,mine.lastIndex);mine.add(to,mine.removeAt(ix))}
            "remove"->{mine.removeAt(ix);cacheGeneration.incrementAndGet();db.purge("cache:"+id)}
            else->error("Unknown add-on action.")
        }
        db.purge("cache:view");db.write("settings","addons",JSONArray(mine).toString())
    }
    fun resource(id:String,kind:String,type:String,key:String,extras:JSONObject=JSONObject(),force:Boolean=false):String {
        require(type in listOf("movie","series") && kind in listOf("meta","catalog","stream","subtitles"))
        val source=addon(id)
        require(source.optBoolean("enabled",true)){"Add-on disabled."}
        val url=source.getString("url")
        val extra=extras.keys().asSequence().sorted().joinToString("&"){it.encodeAddonPathSegment()+"="+extras.getString(it).encodeAddonPathSegment()}
        val target=buildAddonResourceUrl(url,kind,type,key,extra)
        if(kind in listOf("stream","subtitles"))return getText(target,if(kind=="stream") streamHttp else http)
        return cached(id,target,force){val s=getText(target);val j=JSONObject(s);require(j.has(if(kind=="catalog") "metas" else "meta")){"Unexpected provider response."};s}
    }
    // Project only the fields needed by the existing Home release filter and
    // detail router. A full On Demand catalog still uses HomeCatalogParser.
    internal fun homePage(owner:String,raw:String):JSONObject{
        val metas=JSONObject(raw).getJSONArray("metas")
        val rows=JSONArray()
        for(i in 0 until metas.length()){
            val src=metas.optJSONObject(i)?:continue
            if(src.clean("id").isBlank() || src.clean("name").isBlank())continue
            val item=obj("owner" to owner,"releaseDate" to src.clean("released").ifEmpty{src.clean("releaseDate")},
                "releaseInfo" to src.clean("releaseInfo").ifEmpty{src.clean("year")})
            for(key in shelfFields)if(!src.isNull(key))item.put(key,src.get(key))
            src.optInt("moviedb_id").takeIf{it>0}?.let{item.put("tmdb",it)}
            src.optJSONObject("popularities")?.optDouble("moviedb")?.takeIf{it.isFinite()&&it>0}?.let{item.put("providerPopularity",it)}
            if(item.clean("banner").isBlank())item.put("banner",item.clean("background").ifEmpty{item.clean("landscapePoster")})
            arrayObjects(src.optJSONArray("trailers")).firstOrNull{it.clean("type").equals("Trailer",true)&&videoIdPattern.matches(it.clean("source"))}?.let{item.put("trailerId",it.clean("source"))}
            rows.put(item)
        }
        return obj("items" to rows,"rawCount" to metas.length())
    }
    private val shelfFields=listOf("id","type","name","poster","background","banner","logo","landscapePoster","imdbRating",
        "adult","available","unavailable","episodeId","episodeNumber","season_number","genres","runtime","status","description",
        "language","imdbId","imdb_id","playId","backdrop","backdrop_path","posterShape")
    internal fun savedCatalog(owner:String,type:String,code:String):List<JSONObject>? {
        val ad=addon(owner)
        if(!ad.optBoolean("enabled",true))return null
        val target=buildAddonResourceUrl(ad.getString("url"),"catalog",type,code,"")
        val (stamp,body)=db.read("cache:"+owner,target.digest())?:return null
        if(body.length>2_000_000 || System.currentTimeMillis()-stamp !in 0L..7*86400000L)return null
        return arrayObjects(homePage(owner,body).optJSONArray("items"))
    }
    fun catalog(id:String,type:String,code:String,extra:JSONObject,force:Boolean):JSONObject {
        val raw=resource(id,"catalog",type,code,extra,force)
        if(homeCatalog.get()==true && (id=="cinema" || id=="service"))return homePage(id,raw)
        val parsed=HomeCatalogParser.parseCatalogResponse(raw)
        val rows=JSONArray();val original=JSONObject(raw).getJSONArray("metas")
        val extras=arrayObjects(original).associateBy{it.optString("id")}
        for(it in parsed.items){
            val row=JSONObject(gson.toJson(it));val orig=extras[it.id];row.put("owner",id)
            val trailer=arrayObjects(orig?.optJSONArray("trailers")).firstOrNull{v->v.optString("type").equals("Trailer",true)&&v.optString("source").matches(Regex("[A-Za-z0-9_-]{11}"))}?.optString("source")
            if(trailer!=null)row.put("trailerId",trailer)
            if(orig?.optString("background")?.startsWith("https://")==true)row.put("background",orig.getString("background"))
            orig?.optInt("moviedb_id")?.takeIf{it>0}?.let{n->row.put("tmdb",n)};orig?.optJSONObject("popularities")?.optDouble("moviedb")?.takeIf{n->n.isFinite()&&n>0}?.let{n->row.put("providerPopularity",n)};row.put("language",orig?.optString("language",""));row.put("releaseDate",orig?.optString("released",""))
            rows.put(row)
        }
        return obj("items" to rows,"rawCount" to parsed.rawItemCount)
    }
    internal fun isMetadataAddon(owner:String)=db.read("addon-kind",owner)?.second=="aiometa" || runCatching { manifest(owner).let{it.clean("name").contains("AIOMetadata",true)||it.clean("id").contains("aiometadata",true)} }.getOrDefault(false)
    private data class ResourceSummary(val name:String,val types:Set<String>,val idPrefixes:List<String>)
    private data class ParsedManifestCache(val epoch:Long,val url:String,val resources:List<ResourceSummary>)
    private val manifestSummary=ConcurrentHashMap<String,ParsedManifestCache>()
    private fun parsedResources(id:String):List<ResourceSummary>{
        val url=addon(id).getString("url")
        val epoch=cacheGeneration.get()
        manifestSummary[id]?.takeIf{it.epoch==epoch && it.url==url}?.let{return it.resources}
        val raw=cached(id,"manifest",false){val body=getText(url);AddonManifestParser.parse(url,body);body}
        val parsed=AddonManifestParser.parse(url,raw)
        val list=parsed.resources.map{ResourceSummary(it.name,it.types.toSet(),it.idPrefixes.toList())}
        manifestSummary[id]=ParsedManifestCache(epoch,url,list)
        return list
    }
    internal fun explicitVideoPrefix(owner:String,type:String,key:String):Boolean = runCatching{
        if(owner in builtin)return@runCatching false
        parsedResources(owner).any{r->r.name=="stream"&&(r.types.isEmpty()||type in r.types)&&r.idPrefixes.any{prefix->prefix.contains(":episode:")&&key.startsWith(prefix)}}
    }.getOrDefault(false)
    internal fun hasStream(owner:String,type:String)=runCatching{
        parsedResources(owner).any{it.name=="stream"&&(it.types.isEmpty()||type in it.types)}
    }.getOrDefault(false)
    internal fun eligible(id:String,kind:String,type:String,key:String):Boolean {
        if(id=="cinema")return kind=="meta"&&key.startsWith("tt")
        if(id=="watch")return kind=="stream"&&key.startsWith("tt")
        if(id=="service") return false
        return parsedResources(id).any{it.name==kind&&(it.types.isEmpty()||type in it.types)&&(it.idPrefixes.isEmpty()||it.idPrefixes.any(key::startsWith))}
    }
    private fun backfillSeriesVideos(j:JSONObject,key:String) {
        val videos=j.optJSONArray("videos")?:JSONArray().also{j.put("videos",it)}
        if(videos.length()>=15)return
        var imdb=listOf(j.clean("playId"),j.clean("imdbId"),j.clean("id"),key).firstOrNull{it.matches(Regex("tt[0-9]+"))}.orEmpty()
        var tmdb=j.intOrNull("tmdb")?:key.takeIf{it.startsWith("tmdb:")}?.substringAfter(':')?.toIntOrNull()
        var maze=j.intOrNull("maze")?:key.takeIf{it.startsWith("maze:")}?.substringAfter(':')?.toIntOrNull()
        val existingCoords=mutableSetOf<Pair<Int,Int>>()
        for(v in arrayObjects(videos)){
            val s=v.intOrNull("season");val ep=v.intOrNull("episode")
            if(s!=null&&ep!=null)existingCoords.add(s to ep)
        }
        fun fetchJson(id:String,path:String):Any=org.json.JSONTokener(cached("meta-ep-"+id+"-"+providers.key(id).digest(),path){providers.fetch(id,path).toString()}).nextValue()
        if(providers.enabled("maze"))runCatching{
            if(maze==null&&imdb.isNotEmpty())maze=(fetchJson("maze","lookup/shows?imdb="+imdb) as JSONObject).intOrNull("id")
            val m=maze?:return@runCatching
            if(imdb.isEmpty()){
                val show=fetchJson("maze","shows/"+m) as JSONObject
                imdb=show.optJSONObject("externals")?.clean("imdb").orEmpty()
                if(imdb.matches(Regex("tt[0-9]+")))j.put("playId",imdb)
            }
            val eps=fetchJson("maze","shows/"+m+"/episodes") as JSONArray
            for(v in arrayObjects(eps)){
                val s=v.intOrNull("season")?:continue;val ep=v.intOrNull("number")?:continue
                if(ep<=0||!existingCoords.add(s to ep))continue
                val eid=if(imdb.matches(Regex("tt[0-9]+")))"$imdb:$s:$ep" else "tvmaze:episode:"+v.getInt("id")
                val row=obj("id" to eid,"season" to s,"episode" to ep,"title" to v.clean("name"),"released" to v.clean("airdate"),"mazeEpisode" to v.getInt("id"))
                v.intOrNull("runtime")?.let{if(it>0)row.put("runtime",it)}
                v.optJSONObject("image")?.clean("medium")?.takeIf{it.startsWith("https://")}?.let{row.put("thumbnail",it)}
                val sum=v.clean("summary").replace(Regex("<[^>]*>")," ").replace(Regex("\\s+")," ").trim()
                if(sum.isNotEmpty())row.put("overview",sum)
                videos.put(row)
            }
        }
        if(videos.length()==0&&providers.enabled("tmdb"))runCatching{
            if(tmdb==null&&imdb.isNotEmpty())tmdb=arrayObjects((fetchJson("tmdb","find/"+imdb+"?external_source=imdb_id") as JSONObject).optJSONArray("tv_results")).firstOrNull()?.intOrNull("id")
            val t=tmdb?:return@runCatching
            if(imdb.isEmpty()){
                imdb=(fetchJson("tmdb","tv/"+t+"/external_ids") as JSONObject).clean("imdb_id")
                if(imdb.matches(Regex("tt[0-9]+")))j.put("playId",imdb)
            }
            val details=fetchJson("tmdb","tv/"+t) as JSONObject
            val seasonNums=arrayObjects(details.optJSONArray("seasons")).mapNotNull{it.intOrNull("season_number")}.filter{it>0}.sorted().take(15)
            for(sn in seasonNums){
                val sObj=runCatching{fetchJson("tmdb","tv/"+t+"/season/"+sn) as JSONObject}.getOrNull()?:continue
                for(v in arrayObjects(sObj.optJSONArray("episodes"))){
                    val s=v.intOrNull("season_number")?:sn;val ep=v.intOrNull("episode_number")?:continue
                    if(ep<=0||!existingCoords.add(s to ep))continue
                    val eid=if(imdb.matches(Regex("tt[0-9]+")))"$imdb:$s:$ep" else "tmdb:$t:$s:$ep"
                    val row=obj("id" to eid,"season" to s,"episode" to ep,"title" to v.clean("name"),"released" to v.clean("air_date"),"tmdbEpisode" to v.optInt("id"))
                    v.intOrNull("runtime")?.let{if(it>0)row.put("runtime",it)}
                    v.clean("still_path").takeIf{it.startsWith("/")}?.let{row.put("thumbnail","https://image.tmdb.org/t/p/w500"+it)}
                    v.clean("overview").takeIf{it.isNotEmpty()}?.let{row.put("overview",it)}
                    videos.put(row)
                }
            }
        }
    }
    fun meta(owner:String,type:String,key:String):JSONObject {
        val ids=(listOf(owner)+(if(key.startsWith("tt")&&owner!="cinema"&&!isMetadataAddon(owner))listOf("cinema") else emptyList())+all().map{it.optString("key")}).distinct()
        var fallback:JSONObject?=null
        for(id in ids){if(!enabled(id))continue
            try{if(!eligible(id,"meta",type,key))continue
                val raw=resource(id,"meta",type,key)
                val m=MetaDetailsParser.parse(raw)
                val j=JSONObject(gson.toJson(m));j.put("owner",id)
                // Playback options are resolved afresh in the native process.
                val original=JSONObject(raw).getJSONObject("meta")
                require(original.clean("id")==key)
                for((from,to) in listOf("imdb_id" to "imdbId","moviedb_id" to "tmdb","tvdb_id" to "tvdb","released" to "releaseDate"))if(!original.isNull(from))j.put(to,original.get(from))
                val videos=j.optJSONArray("videos")?:JSONArray().also{j.put("videos",it)}
                if(original.clean("website").startsWith("https://"))j.put("officialSite",original.getString("website"))
                if(arrayObjects(original.optJSONArray("networks")).any{it.clean("name")=="ESPN"&&it.clean("origin_country")=="US"})j.put("originalNetwork",39)
                val byId=arrayObjects(videos).associateBy{it.clean("id")}
                for(v in arrayObjects(original.optJSONArray("videos"))){
                    val vid=v.clean("id");if(vid.isBlank())continue
                    val projected=byId[vid]?:obj("id" to vid).also{videos.put(it)}
                    for(k in listOf("released","season","episode","thumbnail","overview","title","absolute","absoluteNumber","imdbEpisode","tvdbEpisode","tmdbEpisode"))if(!v.isNull(k))projected.put(if(k=="absoluteNumber")"absolute" else k,v.get(k))
                    if(projected.clean("title").isEmpty())projected.put("title",v.clean("name"))
                }
                arrayObjects(videos).forEach{it.remove("streams")}
                if(type=="series"&&videos.length()==0){if(fallback==null)fallback=j;continue}
                if(type=="series")runCatching{backfillSeriesVideos(j,key)}
                return j
            }catch(_:Exception){}
        }
        fallback?.let{if(type=="series")runCatching{backfillSeriesVideos(it,key)};return it}
        error("No enabled metadata add-on returned details for this title.")
    }
    fun language(owner:String,type:String,key:String):String = cached("language",owner+"|"+type+"|"+key) {
        if(key.startsWith("maze:"))return@cached feeds.mazeMeta(key).optString("language","")
        val ordered=(listOf(owner)+all().map{it.optString("key")}).distinct()
        for(id in ordered) {
            val found=runCatching {
                if(!enabled(id)||!eligible(id,"meta",type,key))return@runCatching ""
                val raw=JSONObject(resource(id,"meta",type,key)).getJSONObject("meta")
                listOf("language","languages","original_language","originalLanguage").firstNotNullOfOrNull { k->
                    when(val v=raw.opt(k)){is JSONArray->(0 until v.length()).map{v.optString(it)}.joinToString(", ");is String->v;else->null}?.takeIf{it.isNotBlank()}
                }.orEmpty()
            }.getOrDefault("")
            if(found.isNotBlank())return@cached found
        }
        if(type=="series" && key.matches(Regex("tt[0-9]+")))runCatching {
            JSONObject(getText("https://api.tvmaze.com/lookup/shows?imdb="+key)).optString("language","")
        }.getOrDefault("") else ""
    }
    private val badCredentialsPattern=Regex("(?i)invalid (token|api key)|authentication (required|failed)|expired (token|subscription)|unauthorized|unauthorised")
    private val highlightsPattern=Regex("(?i)\\bhighlights?\\b")
    private val trailerPattern=Regex("(?i)\\btrailer\\b")
    private val clipPattern=Regex("(?i)\\bclip\\b")
    private val linkPattern=Regex("(?i)https?://\\S+")
    private val videoIdPattern=Regex("[A-Za-z0-9_-]{11}")
    fun discover(id:String,type:String,key:String):JSONObject {
        if(!enabled(id)||!eligible(id,"stream",type,key))return obj("items" to JSONArray(),"compatible" to false)
        val ad=addon(id);val raw=resource(id,"stream",type,key);val records=JSONArray()
        var authError=false
        var resolutionRequired=0
        val upstream=JSONObject(raw).optJSONArray("streams")?:error("Provider returned an invalid stream response.")
        // Preserve original row indexes, including malformed and non-playable entries.
        val parsed=StreamParser.indexed(raw,ad.getString("label"),id)
        for(index in 0 until upstream.length()){
            if(index%32==0 && Thread.currentThread().isInterrupted)throw CancellationException()
            val r=upstream.optJSONObject(index)?:continue
            val label=(r.clean("name")+" "+r.clean("description")+" "+r.clean("title"))
            if(badCredentialsPattern.containsMatchIn(label)){authError=true;continue}
            val kind=when{highlightsPattern.containsMatchIn(label)->"Highlights";trailerPattern.containsMatchIn(label)->"Trailer";clipPattern.containsMatchIn(label)->"Clip";else->""}
            fun display(value:String?)=value.orEmpty().replace(linkPattern,"[link]").take(400)
            val row=parsed.getOrNull(index)?:continue
            val direct=row.playableDirectUrl
            val target=direct?:row.externalOpenUrl?:row.ytId?.takeIf{it.matches(videoIdPattern)}?.let{"https://www.youtube.com/watch?v="+it}
            if(target==null){
                // Never advertise unresolved debrid/torrent objects as playable URLs.
                if(row.clientResolve!=null||!row.infoHash.isNullOrBlank())resolutionRequired++
                continue
            }
            val httpUrl=target.toHttpUrlOrNull()?:continue
            if(!httpUrl.isHttps||httpUrl.host.isBlank())continue
            if(direct==null && httpUrl.host.lowercase() in listOf("github.com","discord.com","discord.gg","ko-fi.com","patreon.com"))continue
            val sub=arrayObjects(r.optJSONArray("subtitles")).filter{it.optString("url").startsWith("https://")}.map{Triple(it.optString("url"),it.optString("lang"),it.optString("id"))}
            val token=UUID.randomUUID().toString()
            if(sources.size>3500)sources.keys.asSequence().take(400).toList().forEach{sources.remove(it)}
            sources[token]=Source(target,direct==null,row.behaviorHints.proxyHeaders?.request.orEmpty(),sub,id)
            records.put(obj("token" to token,"provider" to ad.optString("label"),"instance" to id,"name" to display(row.name),"description" to display(row.description),"kind" to kind,"fileLabel" to display(r.optJSONObject("behaviorHints")?.clean("filename")),"full" to (kind.isEmpty()&&direct!=null),"external" to (direct==null),"bytes" to row.behaviorHints.videoSize,"format" to row.streamType))
        }
        return obj("items" to records,"compatible" to true,"returned" to upstream.length(),"resolutionRequired" to resolutionRequired,"authError" to authError)
    }
    fun subtitles(type:String,key:String):List<Triple<String,String,String>> {
        val result=mutableListOf<Triple<String,String,String>>()
        for(a in all().filter{it.optBoolean("enabled",true) && !it.optBoolean("system")}) runCatching {
            val id=a.getString("key");if(eligible(id,"subtitles",type,key)) for(s in arrayObjects(JSONObject(resource(id,"subtitles",type,key)).optJSONArray("subtitles"))){
                val u=s.optString("url");if(u.startsWith("https://")) result+=Triple(u,s.optString("lang"),s.optString("id"))
            }
        };return result.distinctBy{it.first}
    }
    companion object{
        @Volatile private var instance:Engine?=null
        fun get(c:Context):Engine=instance?:synchronized(this){instance?:Engine(c.applicationContext).also{instance=it}}
    }
}
