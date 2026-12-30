package com.niteowltv.player

import android.content.Context
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Xml
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.FilterInputStream
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import java.security.KeyStore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.util.zip.GZIPInputStream

data class Source(val url:String,val user:String="",val pass:String="",val guide:String="",val limit:Int=0,val favoritesId:String="") {
    val xtream get() = user.isNotBlank()
    fun json()=JSONObject().put("url",url).put("user",user).put("pass",pass).put("guide",guide).put("limit",limit).put("limitVersion",3).put("favoritesId",favoritesId)
    companion object {
        fun from(o:JSONObject):Source{
            val user=o.optString("user")
            val saved=o.optInt("limit",0).coerceIn(0,16)
            val version=o.optInt("limitVersion",0)
            // M3U forms through 1.5.0 silently prefilled one. They did not record its provenance.
            val implicitOne=saved==1 && (version==0 || (user.isBlank() && version<3))
            return Source(o.getString("url"),user,o.optString("pass"),o.optString("guide"),if(implicitOne)0 else saved,o.optString("favoritesId"))
        }
    }
}
internal fun Source.displayHost()=android.net.Uri.parse(url).host?.takeIf{it.isNotBlank()}?:"Subscription"
data class Station(val name:String,val group:String,val id:String,val url:String,val logo:String="",val number:String="",val archive:Int=0,val streamId:String="", val guideName:String="") {
    @Volatile internal var favoriteIdentity:String?=null
    internal var directoryKey:String?=null
    @Volatile internal var sportsMark:Int=-1
    @Volatile internal var sportsEvidence:SportsEvidence.Base?=null
    val key:String by lazy { directoryKey?:url.encodeUtf8().sha256().hex() }
}
data class Show(val start:Long,val end:Long,val title:String,val category:String,val description:String="",val art:String="")
data class Lineup(val channels:List<Station>,val guide:String,val limit:Int,val reported:Int=0,val providerActive:Int?=null,val simultaneousStreams:Int?=null)

class Vault(context:Context) {
    private val prefs=context.getSharedPreferences("subscriptions",0)
    private data class Decoded(val prefs:android.content.SharedPreferences,val ciphertext:String,val sources:List<Source>)
    companion object {
        private val keyLock=Any()
        @Volatile private var decoded:Decoded?=null
        internal fun hasAccountPath(segments:List<String>):Boolean = decoded?.sources.orEmpty().any { source ->
            (source.pass.isNotEmpty() && source.pass in segments) ||
                (source.user.isNotEmpty() && source.user in segments)
        }
    }
    internal fun key():SecretKey = synchronized(keyLock){
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey("subscriptions",null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("subscriptions",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()); generateKey()
        }
    }
    // Only inspect preferences after this exact preferences object has already been loaded.
    internal fun cachedSources():List<Source>? {
        val known=decoded ?: return null
        return known.sources.takeIf { known.prefs===prefs && known.ciphertext==prefs.getString("data",null) }
    }
    @Synchronized fun get():List<Source> {
        val raw=prefs.getString("data",null)?:return emptyList()
        decoded?.let{if(it.prefs===prefs && it.ciphertext==raw)return it.sources}
        val b=Base64.decode(raw,0); val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b.copyOfRange(0,12)))
        val arr=JSONArray(String(c.doFinal(b.copyOfRange(12,b.size)),Charsets.UTF_8))
        return (0 until arr.length()).map { Source.from(arr.getJSONObject(it)) }.also{decoded=Decoded(prefs,raw,it)}
    }
    @Synchronized fun put(list:List<Source>) {
        val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key())
        val bytes=c.iv+c.doFinal(JSONArray(list.map{it.json()}).toString().toByteArray())
        val sealed=Base64.encodeToString(bytes,Base64.NO_WRAP)
        check(prefs.edit().putString("data",sealed).commit())
        decoded=Decoded(prefs,sealed,list.toList())
    }
}
object Feeds {
    val http=OkHttpClient.Builder()
        .dispatcher(okhttp3.Dispatcher().apply{maxRequests=64;maxRequestsPerHost=12})
        .connectionPool(okhttp3.ConnectionPool(10,5,TimeUnit.MINUTES))
        .connectTimeout(12,TimeUnit.SECONDS)
        .readTimeout(35,TimeUnit.SECONDS)
        .build()
    fun <T> read(url:String, client:OkHttpClient=http, fn:(InputStream)->T):T = client.newCall(Request.Builder().url(url).header("User-Agent","NiteOwlTV/1.0").build()).execute().use {
        check(it.isSuccessful) { "HTTP ${it.code}" }; fn(it.body!!.byteStream())
    }
    fun endpoint(s:Source,file:String,action:String?=null):String {
        val b=s.url.trimEnd('/').toHttpUrl().newBuilder().addPathSegment(file).addQueryParameter("username",s.user).addQueryParameter("password",s.pass)
        action?.let{b.addQueryParameter("action",it)}; return b.build().toString()
    }
    // Only the last successful catalog is kept in memory. Explicit connects bypass it.
    private data class Cached(val source:Source,val feed:Lineup,val at:Long)
    @Volatile private var cached:Cached?=null
    fun warm(source:Source):Lineup?=cached?.takeIf{it.source==source && android.os.SystemClock.elapsedRealtime()-it.at in 0 until 120000L}?.feed
    fun lastKnown(source:Source)=cached?.takeIf{it.source==source}?.feed
    private val loading=mutableMapOf<Source,java.util.concurrent.FutureTask<Lineup>>()
    // Reuse immutable station identities across a disk restore and its revalidation.
    // A disk read never gains a fresh network TTL or replaces a newer success.
    internal fun restore(source:Source,feed:Lineup):Lineup=synchronized(loading){
        lastKnown(source)?:feed.also{cached=Cached(source,feed,-120000L)}
    }
    fun openLineup(source:Source,force:Boolean=false,progress:((Int)->Unit)?=null,firstPage:((Lineup)->Unit)?=null):Lineup {
        val task=synchronized(loading) {
            if(!force)warm(source)?.let{return it}
            loading.getOrPut(source){java.util.concurrent.FutureTask {
                val result=lineup(source,progress,firstPage)
                checkImport()
                val previous=lastKnown(source)
                val feed=if(previous!=null && previous.channels==result.channels)result.copy(channels=previous.channels) else result
                synchronized(loading){cached=Cached(source,feed,android.os.SystemClock.elapsedRealtime())};feed
            }}
        }
        // run() executes on exactly one caller. Other workers wait for that same result.
        task.run()
        return try{task.get()}catch(e:java.util.concurrent.ExecutionException){throw (e.cause?:e)}
        finally{synchronized(loading){if(task.isDone && loading[source]===task)loading.remove(source)}}
    }
    private val catalogClient by lazy { http.newBuilder().callTimeout(90,TimeUnit.SECONDS).build() }
    private fun checkImport(){
        if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("Playlist cancelled")
    }

    // Materialize a single flat record. Ignore large nested extensions without retaining them.
    internal fun records(input:InputStream,accept:(JSONObject)->Unit)=records(input,null,accept)
    private fun records(input:InputStream,keep:Set<String>?,accept:(JSONObject)->Unit){
        JsonReader(input.bufferedReader()).use{json->
            json.beginArray()
            while(json.hasNext()){
                checkImport()
                json.beginObject()
                val fields=JSONObject()
                while(json.hasNext()){
                    val name=json.nextName()
                    if(keep!=null && name !in keep){json.skipValue();continue}
                    when(json.peek()){
                        JsonToken.STRING,JsonToken.NUMBER->fields.put(name,json.nextString())
                        JsonToken.BOOLEAN->fields.put(name,json.nextBoolean())
                        else->json.skipValue()
                    }
                }
                json.endObject()
                accept(fields)
            }
            json.endArray()
            require(json.peek()==JsonToken.END_DOCUMENT){"Invalid playlist trailer"}
        }
    }

    fun lineup(s:Source,progress:((Int)->Unit)?=null,firstPage:((Lineup)->Unit)?=null):Lineup {
        val seen=HashSet<Station>()
        if(!s.xtream) return catalogClient.newCall(Request.Builder().url(s.url).header("User-Agent","NiteOwlTV/1.0").build()).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            val input = requireNotNull(response.body).byteStream()
            val address=response.request.url
            val channels=ArrayList<Station>(); var meta=""; var guide=s.guide; var direct=false
            val attr=Regex("""([\w-]+)="([^"]*)"""".trimIndent())
            val matcher=attr.toPattern().matcher("")
            var lastDirectory=""
            fun channelUrl(line:String):String? {
                val start=lastDirectory.length
                if(start>0 && line.length>start && line.startsWith(lastDirectory)){
                    var simple=true
                    for(i in start until line.length){
                        val ch=line[i]
                        if(ch !in 'a'..'z' && ch !in 'A'..'Z' && ch !in '0'..'9' && ch!='_' && ch!='-' && ch!='.' && ch!='~'){simple=false;break}
                    }
                    if(simple && !(line[start]=='.' && (line.length==start+1 || line.length==start+2 && line[start+1]=='.')))return line
                }
                val resolved=address.resolve(line)?.toString()?:return null
                if(resolved==line && (line.startsWith("http://") || line.startsWith("https://")) && '?' !in line && '#' !in line)
                    lastDirectory=line.substring(0,line.lastIndexOf('/')+1)
                return resolved
            }
            input.bufferedReader().forEachLine { raw ->
                checkImport()
                if(raw.trimStart().startsWith("<"))throw IOException("Expected M3U playlist")
                val line=raw.trim().removePrefix("\uFEFF")
                when {
                    line.startsWith("#EXT-X-") -> direct=true
                    line.startsWith("#EXTM3U") && guide.isEmpty() -> guide=attr.findAll(line).firstOrNull{it.groupValues[1] in listOf("x-tvg-url","url-tvg","tvg-url")}?.groupValues?.get(2)?.substringBefore(',').orEmpty()
                    line.startsWith("#EXTINF") -> meta=line
                    line.isNotEmpty() && !line.startsWith("#") && !direct -> {
                        val url=channelUrl(line)
                        if(url!=null){
                            var group="Other";var id="";var name:String?=null;var logo="";var number=""
                            matcher.reset(meta)
                            while(matcher.find()){
                                when(matcher.group(1)){
                                    "group-title"->group=matcher.group(2)!!
                                    "tvg-id"->id=matcher.group(2)!!
                                    "tvg-name"->name=matcher.group(2)!!
                                    "tvg-logo"->logo=matcher.group(2)!!
                                    "tvg-chno"->number=matcher.group(2)!!
                                }
                            }
                            val row=Station(meta.substringAfterLast(',',"").ifBlank{name.orEmpty()},group,id,url,logo,number,guideName=name.orEmpty())
                            if(!seen.add(row)){meta="";return@forEachLine}
                            channels+=if(number.isNotBlank() && row.name.isNotBlank())row else row.copy(
                                name=row.name.ifBlank{"Channel ${channels.size+1}"},number=number.ifBlank{(channels.size+1).toString()})
                            if(channels.size%512==0)progress?.invoke(channels.size)
                        }
                        if(url!=null && channels.size==512 && firstPage!=null)
                            firstPage(Lineup(channels.toList(),"",connectionLimit(s.limit,0)))
                        meta=""
                    }
                }
            }
            if(!direct && meta.isNotBlank())throw IOException("Incomplete playlist entry")
            if(direct) {channels.clear();channels+=Station("Live stream","Live","",s.url)}
            check(channels.isNotEmpty()){"No playable channels"}
            val sourceAddress=s.url.toHttpUrl()
            if(guide.isBlank() && sourceAddress.pathSegments.lastOrNull()=="get.php" && sourceAddress.queryParameter("username")!=null && sourceAddress.queryParameter("password")!=null){
                guide=sourceAddress.newBuilder().setPathSegment(sourceAddress.pathSegments.lastIndex,"xmltv.php").query(null)
                    .addQueryParameter("username",sourceAddress.queryParameter("username")).addQueryParameter("password",sourceAddress.queryParameter("password")).build().toString()
            }
            Lineup(channels,if(guide.isBlank()) "" else address.resolve(guide)?.toString().orEmpty(),connectionLimit(s.limit,0))
        }
        val server=s.url.trimEnd('/').toHttpUrl()
        val live=server.newBuilder().addPathSegment("live").addPathSegment(s.user).addPathSegment(s.pass).build()
        val prefix=if(live.query==null && live.fragment==null)live.toString()+"/" else null
        fun consume(action:String,visit:(JSONObject)->Unit)=read(endpoint(s,"player_api.php",action),catalogClient){
            val keep=if(action=="get_live_categories")setOf("category_id","category_name")
                else setOf("stream_id","category_id","name","epg_channel_id","stream_icon","num","tv_archive","tv_archive_duration")
            records(it,keep,visit)
        }
        val response=read(endpoint(s,"player_api.php"),catalogClient){JSONObject(it.bufferedReader().readText())}
        ProviderZone.register(s,response.optJSONObject("server_info")?.optString("timezone").orEmpty())
        val account=response.getJSONObject("user_info"); check(account.optInt("auth")==1){"Provider rejected login"}
        val formats=account.optJSONArray("allowed_output_formats")
        val outputs=(0 until (formats?.length()?:0)).map { formats!!.optString(it).lowercase(Locale.ROOT) }
        val extension=if("m3u8" in outputs && "ts" !in outputs && "mpegts" !in outputs)"m3u8" else "ts"
        val groups=HashMap<String,String>()
        consume("get_live_categories"){groups[it.optString("category_id")]=it.optString("category_name")}
        val counts=AccountCounters.parse(account)
        val reported=counts.maximum?:0
        val stations=ArrayList<Station>()
        consume("get_live_streams"){o->
            val id=o.getString("stream_id")
            require(id.isNotBlank()){"Missing stream identifier"}
            val url=if(prefix!=null && id.all{it in '0'..'9'})"$prefix$id.$extension"
                else live.newBuilder().addPathSegment("$id.$extension").build().toString()
            val station=Station(o.optString("name"),groups[o.optString("category_id")]?:"Other",o.optString("epg_channel_id"),url,o.optString("stream_icon"),o.optString("num"),if(o.optInt("tv_archive")==1)o.optInt("tv_archive_duration") else 0,id)
            if(!seen.add(station))return@consume
            stations.add(station)
            if(stations.size%512==0)progress?.invoke(stations.size)
            if(stations.size==512 && firstPage!=null)
                firstPage(Lineup(stations.toList(),"",connectionLimit(s.limit,reported),reported,counts.active,counts.simultaneousStreams))
        }
        check(stations.isNotEmpty()){"No playable channels"}
        return Lineup(stations,s.guide.ifBlank{endpoint(s,"xmltv.php")},connectionLimit(s.limit,reported),reported,counts.active,counts.simultaneousStreams)
    }
    fun connectionLimit(configured:Int,reported:Int)=listOf(configured,reported).filter{it>0}.minOrNull()?:Int.MAX_VALUE

    private val accountClient by lazy {http.newBuilder().followRedirects(false).callTimeout(5,TimeUnit.SECONDS).build()}
    internal fun accountCounters(source:Source):AccountCounters?{
        val account=source.accountSource()?:return null
        val req=Request.Builder().url(endpoint(account,"player_api.php")).header("Cache-Control","no-cache").build()
        return accountClient.newCall(req).execute().use{response->
            if(!response.isSuccessful)return@use null
            val info=JSONObject(response.body?.string()?:"").optJSONObject("user_info")?:return@use null
            if(info.optString("auth")=="0")null else AccountCounters.parse(info)
        }
    }

    private val guideClient by lazy {http.newBuilder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(25,TimeUnit.SECONDS).callTimeout(12,TimeUnit.MINUTES).build()}
    private val shortGuideClient by lazy {http.newBuilder().connectTimeout(6,TimeUnit.SECONDS).readTimeout(8,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS).build()}
    internal fun guide(url:String,channels:List<Station>,identities:MutableMap<String,String>?=null,verified:Set<String>?=null,
        options:GuideReader.Options=GuideReader.Options(),report:GuideReader.Report?=null) = read(url,guideClient){raw ->
        val input=raw.buffered()
        input.mark(2)
        val gzip=input.read()==31 && input.read()==139
        input.reset()
        GuideReader.parse(if(gzip) GZIPInputStream(input) else input,channels,identities=identities,verified=verified,options=options,report=report)
    }

    /** Cancellation closes the actual HTTP call, not just the screen awaiting its result. */
    private suspend fun <T> guideRequest(url:String,client:OkHttpClient,maxBytes:Long,parse:(InputStream)->T):T = suspendCancellableCoroutine{waiting->
        // Keep the provider request identity used by the working 3.0.15 feed path.
        // App release numbers must not silently change the HTTP client contract.
        val call=client.newCall(Request.Builder().url(url).header("User-Agent","NiteOwlTV/1.0").build())
        waiting.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){if(waiting.isActive)waiting.resumeWithException(IOException("Guide request unavailable"))}
            override fun onResponse(call:Call,response:Response){
                try{
                    val result=response.use{reply->
                        check(reply.isSuccessful){"Guide HTTP ${reply.code}"}
                        val body=checkNotNull(reply.body){"Empty guide response"}
                        check(body.contentLength()<=maxBytes){"Guide response is too large"}
                        val guarded=object:FilterInputStream(body.byteStream()){
                            var count=0L
                            fun record(n:Int){if(!waiting.isActive)throw IOException("Guide request cancelled");if(n>0){count+=n;check(count<=maxBytes){"Guide response is too large"}}}
                            override fun read():Int {val n=super.read();record(if(n<0)0 else 1);return n}
                            override fun read(b:ByteArray,off:Int,len:Int):Int {val n=`in`.read(b,off,len);record(n);return n}
                        }
                        parse(guarded)
                    }
                    if(waiting.isActive)waiting.resume(result)
                }catch(e:Exception){if(waiting.isActive)waiting.resumeWithException(e)}
            }
        })
    }
    internal suspend fun fetchGuide(url:String,channels:List<Station>,identities:MutableMap<String,String>,verified:Set<String>,
        options:GuideReader.Options,report:GuideReader.Report):Map<String,List<Show>> = guideRequest(url,guideClient,Long.MAX_VALUE){raw->
        val buffered=raw.buffered();buffered.mark(2);val gzip=buffered.read()==31 && buffered.read()==139;buffered.reset()
        val decoded=if(gzip)GZIPInputStream(buffered) else buffered
        decoded.use{GuideReader.parse(it,channels,identities=identities,verified=verified,options=options,report=report)}
    }
    internal suspend fun fetchShortGuide(source:Source,station:Station):List<Show>{
        val url=endpoint(source,"player_api.php","get_short_epg").toHttpUrl().newBuilder()
            .addQueryParameter("stream_id",station.streamId).addQueryParameter("limit","8").build().toString()
        return guideRequest(url,shortGuideClient,1024L*1024){input->parseShortGuide(JSONObject(input.bufferedReader().readText()).optJSONArray("epg_listings"))}
    }

    fun shortGuide(source:Source,station:Station):List<Show>{
        val url=endpoint(source,"player_api.php","get_short_epg").toHttpUrl().newBuilder()
            .addQueryParameter("stream_id",station.streamId).addQueryParameter("limit","8").build()
        val listings=read(url.toString(),shortGuideClient){JSONObject(it.bufferedReader().readText()).optJSONArray("epg_listings")}
        return parseShortGuide(listings)
    }
    internal fun parseShortGuide(listings:JSONArray?):List<Show>{
        if(listings==null)return emptyList()
        return (0 until listings.length()).mapNotNull{i->
            val item=listings.optJSONObject(i)?:return@mapNotNull null
            fun epoch(field:String):Long {
                val value=item.optLong(field)
                return if(value in 1..9999999999L)value*1000 else value
            }
            fun text(field:String):String {
                val raw=item.optString(field)
                return raw.decodeBase64()?.utf8()?.takeIf{it.isNotBlank() && it.none{c->c=='\uFFFD'||(c<' ' && c!='\n' && c!='\t')}}?:raw
            }
            val start=epoch("start_timestamp");val end=epoch("stop_timestamp");val title=text("title")
            if(start>0 && end>start && title.isNotBlank()) Show(start,end,title,"",text("description")) else null
        }.let(GuideMatching::normalize)
    }
}

// Accessed on the catalog worker. Keep indexes only for the latest immutable lineup.
internal object CatalogIndexes {
    private class Numbered(val station:Station,val number:Long)
    private data class Cached(val source:Lineup,val hidden:Set<String>,val order:Int,
        val data:Triple<Lineup,Map<String,List<Station>>,FavoriteIndex>)
    @Volatile private var cached:Cached?=null

    // A foreground hit must never wait behind a worker sorting a different playlist.
    fun peek(feed:Lineup,hidden:Set<String>,order:Int):Triple<Lineup,Map<String,List<Station>>,FavoriteIndex>? {
        val current=cached ?: return null
        return current.data.takeIf { current.source===feed && current.order==order && current.hidden==hidden }
    }
    @Synchronized fun get(feed:Lineup,hidden:Set<String> = emptySet(),order:Int=0):Triple<Lineup,Map<String,List<Station>>,FavoriteIndex>{
        cached?.let { current ->
            if (current.source.channels === feed.channels && current.hidden==hidden && current.order==order) {
                if (current.source === feed) return current.data
                val rows=current.data.first.channels
                val view=if(rows===feed.channels)feed else feed.copy(channels=rows)
                val data=Triple(view,current.data.second,current.data.third)
                cached=current.copy(source=feed,data=data)
                return data
            }
        }
        val visible=if(hidden.isEmpty())feed.channels else feed.channels.filter{it.key !in hidden}
        val sorted=when(order){
            // Sort the decorated list in place. Numeric keys stay unboxed, including absent values.
            1->visible.mapTo(ArrayList<Pair<String,Station>>(visible.size)){it.name.lowercase(Locale.ROOT) to it}
                .apply{sortWith(Comparator{a,b->a.first.compareTo(b.first)})}.map{it.second}
            2->visible.mapTo(ArrayList<Numbered>(visible.size)){Numbered(it,it.number.toLongOrNull()?:Long.MAX_VALUE)}
                .apply{sortWith(Comparator{a,b->a.number.compareTo(b.number)})}.map{it.station}
            else->visible
        }
        val view=if(sorted===feed.channels)feed else feed.copy(channels=sorted)
        val built=Triple(view,sorted.groupBy{it.group},FavoriteIndex(sorted))
        cached=Cached(feed,hidden.toSet(),order,built)
        return built
    }
    fun trim(){cached=null}
}
