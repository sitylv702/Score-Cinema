package com.niteowltv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import okio.ByteString.Companion.encodeUtf8
import java.util.concurrent.TimeUnit

internal data class FightPhoto(val url:String,val credit:String="")
internal class FightPhotography(ctx:android.content.Context,private val scope:CoroutineScope,private val http:OkHttpClient=Feeds.http.newBuilder().callTimeout(6,TimeUnit.SECONDS).build()){
    constructor(host:PlayerActivity,http:OkHttpClient=Feeds.http.newBuilder().callTimeout(6,TimeUnit.SECONDS).build()):this(host,host.scope,http)
    private val directory=File(ctx.cacheDir,"fight-photography")
    private val credits=mutableMapOf<String,String>()
    fun creditsFor(f:Fight)=f.card.flatMap{listOf(it.a.name,it.b.name)}.distinct().mapNotNull{credits[it]}.joinToString("\n\n")
    private fun lock(s:String)=locks[(s.hashCode() and Int.MAX_VALUE)%locks.size]
    private fun path(key:String)=File(directory,key.encodeUtf8().sha256().hex())
    private fun write(file:File,data:ByteArray){
        directory.mkdirs()
        val cache=AtomicFile(file);val stream=cache.startWrite()
        try{stream.write(data);cache.finishWrite(stream)}catch(e:Exception){cache.failWrite(stream);throw e}
    }
    private var lastTrim=0L
    @Synchronized private fun trimDisk(){
        val now=System.currentTimeMillis()
        if(now-lastTrim<3600000L)return
        lastTrim=now
        var total=0L
        directory.listFiles().orEmpty().filter{it.name.length==64}.sortedByDescending{it.lastModified()}.forEach{total+=it.length();if(total>48*1024*1024)it.delete()}
    }
    private suspend fun bytes(url:String,max:Int):ByteArray?{
        if(!url.startsWith("https://"))return null
        repeat(2){attempt->
            val request=Request.Builder().url(url).header("User-Agent","NiteOwlTV/1.9.9.1 (Fight Night metadata)").build()
            try{
                return http.newCall(request).readCancellable{r->
                    if(r.code==429 || r.code==408)throw IOException("Temporary artwork service limit")
                    if(r.code in 400..499)return@readCancellable null
                    if(!r.isSuccessful)throw IOException("Image service unavailable")
                    val body=r.body?:return@readCancellable null
                    if(body.contentLength()>max)return@readCancellable null
                    body.byteStream().use{input->
                        val out=ByteArrayOutputStream();val block=ByteArray(8192)
                        while(true){val n=input.read(block);if(n<0)break;if(out.size()+n>max)return@readCancellable null;out.write(block,0,n)}
                        out.toByteArray()
                    }
                }
            }catch(e:IOException){if(attempt==0)delay(650)}
        }
        return null
    }
    private fun decode(data:ByteArray,edge:Int):Bitmap?{
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(data,0,data.size,opts)
        if(opts.outWidth<=0 || opts.outHeight<=0)return null
        val sample=AthleteArt.sample(maxOf(opts.outWidth,opts.outHeight),edge)
        return BitmapFactory.decodeByteArray(data,0,data.size,BitmapFactory.Options().apply{inSampleSize=sample})
    }
    private val verified=LruCache<String,Long>(96)
    internal suspend fun bitmap(url:String,edge:Int=960):Bitmap? {
        // Share the original disk file. Never let a thumbnail replace a hero bitmap.
        val target=when{edge<=192->192;edge<=384->384;edge<=640->640;else->960}
        val key="413|$target|$url"
        val now=System.currentTimeMillis()
        if((verified.get(key)?:0)>now)memory.get(key)?.let{return it}
        return lock(url).withLock{
            val file=path(if(url.contains("/headshots/"))"413|$url" else url)
            val cached=memory.get(key)
            val failed=synchronized(recentFailure){(recentFailure[url]?:0)>now}
            val freshUntil=file.lastModified()+7*86400000L
            val old=cached?:runCatching{decode(AtomicFile(file).readFully(),target)}.getOrNull()
            val image=if(failed || old!=null && now<freshUntil)old else {
                val raw=bytes(url,4*1024*1024)
                val fresh=raw?.let{decode(it,target)}
                if(fresh!=null){runCatching{write(file,raw)};trimDisk()}else synchronized(recentFailure){
                    recentFailure.entries.removeAll{it.value<now};recentFailure[url]=now+900000L
                }
                fresh?:old
            }
            image?.also{
                memory.put(key,it)
                verified.put(key,maxOf(file.lastModified()+7*86400000L,synchronized(recentFailure){recentFailure[url]?:0L}))
            }
        }
    }
    companion object{
        private val memory=object:LruCache<String,Bitmap>(5*1024*1024){override fun sizeOf(k:String,v:Bitmap)=v.byteCount}
        private val gate=Semaphore(3)
        private val locks=Array(31){Mutex()}
        private val recentFailure=mutableMapOf<String,Long>()
        internal fun trim(){memory.evictAll()}

        private val profession=Regex("""(?i)\b(boxer|mixed martial artist|wrestler|kickboxer|muay thai fighter)\b""")
        private val nameSeparators=Regex("[^\\p{L}\\p{N}]+")
        private fun normalized(name:String)=name.lowercase(java.util.Locale.ROOT).replace(nameSeparators," ").trim()
        fun verifiedFilename(name:String,page:JSONObject):String?{
            val n=normalized(name);val title=page.optString("title").replace(Regex("""(?i)\s+\((?:boxer|mixed martial artist|fighter|kickboxer|wrestler)\)$"""),"")
            if(!n.contains(" ") || normalized(title)!=n || !profession.containsMatchIn(page.optString("description")))return null
            val file=page.optJSONObject("pageprops")?.optString("page_image_free").orEmpty().ifBlank{page.optString("pageimage")}
            if(!(" "+normalized(file)+" ").contains(" $n ") || Regex("""(?i)\b(vs|versus|and|with|group|faceoff|weigh in)\b""").containsMatchIn(normalized(file)))return null
            return file.takeIf{it.isNotBlank()}
        }
        fun licensedPhoto(name:String,file:String,info:JSONObject):FightPhoto?{
            val meta=info.optJSONObject("extmetadata")?:return null
            fun field(key:String)=Jsoup.parse(meta.optJSONObject(key)?.optString("value").orEmpty()).text().trim()
            val license=field("LicenseShortName");val link=field("LicenseUrl")
            if(!Regex("""(?:CC BY(?:-SA)? [1-4]\.0|CC0|Public domain)""").matches(license))return null
            val author=field("Artist")
            if(license.startsWith("CC BY") && (author.isBlank() || !link.startsWith("https://creativecommons.org/")))return null
            val url=info.optString("thumburl");val source=info.optString("descriptionurl")
            if(runCatching{url.toHttpUrl().host}.getOrNull() !in setOf("upload.wikimedia.org","thumb.wikimedia.org") || !source.startsWith("https://commons.wikimedia.org/wiki/File:"))return null
            return FightPhoto(url,"$name — "+listOf(file.replace('_',' '),author,license,link,source).filter(String::isNotBlank).joinToString("\n"))
        }
    }
    private suspend fun alternative(name:String):FightPhoto?{
        if(name.trim().split(' ').size<2)return null
        val key="commons-413/$name"
        return lock(key).withLock{
            val file=path(key);val now=System.currentTimeMillis()
            val old=runCatching{JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))}.getOrNull()
            fun photo(j:JSONObject?)=j?.takeIf{it.optString("url").isNotBlank()}?.let{FightPhoto(it.getString("url"),it.getString("credit"))}
            if(old!=null && now-file.lastModified()<(if(photo(old)==null)3600000L else 7*86400000L))return@withLock photo(old)
            suspend fun page(domain:String,title:String,extra:Map<String,String>):JSONObject?{
                val builder="https://$domain/w/api.php".toHttpUrl().newBuilder()
                for((k,v) in mapOf("action" to "query","titles" to title,"format" to "json","redirects" to "1")+extra)builder.addQueryParameter(k,v)
                val raw=bytes(builder.build().toString(),256*1024)?:return null
                val pages=JSONObject(raw.toString(Charsets.UTF_8)).optJSONObject("query")?.optJSONObject("pages")?:return null
                return pages.keys().asSequence().singleOrNull()?.let(pages::getJSONObject)
            }
            val title=if(name==name.uppercase(java.util.Locale.ROOT))name.lowercase(java.util.Locale.ROOT).split(' ').joinToString(" "){it.replaceFirstChar(Char::titlecase)} else name
            val bio=page("en.wikipedia.org",title,mapOf("prop" to "pageprops|pageimages|description","piprop" to "name","pilicense" to "free"))
            val filename=bio?.let{verifiedFilename(name,it)}
            val info=filename?.let{page("commons.wikimedia.org","File:$it",mapOf("prop" to "imageinfo","iiprop" to "url|extmetadata","iiurlwidth" to "960"))?.optJSONArray("imageinfo")?.optJSONObject(0)}
            val result=if(filename!=null && info!=null)licensedPhoto(name,filename,info) else null
            if(result==null && old!=null && photo(old)!=null)return@withLock photo(old)
            val json=JSONObject()
            if(result!=null)json.put("url",result.url).put("credit",result.credit)
            runCatching{write(file,json.toString().toByteArray())}
            result
        }
    }
    private suspend fun boxingPortrait(name:String):FightPhoto? {
        if(name.trim().split(Regex("""\s+""")).size<2)return null
        val key="matchroom/$name"
        return lock(key).withLock {
            val file=path(key);val now=System.currentTimeMillis()
            val cached=runCatching{JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))}.getOrNull()
            fun restored()=cached?.takeIf{it.optString("url").isNotEmpty()}?.let{FightPhoto(it.getString("url"),it.getString("credit"))}
            if(cached!=null && now-file.lastModified()<(if(restored()==null)3600000L else 30*86400000L))return@withLock restored()
            val surname=name.trim().substringAfterLast(' ')
            val query="https://www.matchroomboxing.com/wp-json/wp/v2/search".toHttpUrl().newBuilder()
                .addQueryParameter("subtype","events").addQueryParameter("search",surname).addQueryParameter("per_page","2").build()
            val entries=bytes(query.toString(),65536)?.let{org.json.JSONArray(it.toString(Charsets.UTF_8))}
            var result:FightPhoto?=null
            for(i in 0 until (entries?.length()?:0)){
                val url=entries!!.getJSONObject(i).optString("url")
                if(!url.startsWith("https://www.matchroomboxing.com/events/"))continue
                val html=bytes(url,1024*1024)?:continue
                val sides=PromotionSchedules.boxingCard(Jsoup.parse(html.toString(Charsets.UTF_8),url)).flatMap{listOf(it.a,it.b)}
                val boxer=sides.singleOrNull{normalized(it.name)==normalized(name)}?:continue
                if(!boxer.logo.startsWith("https://www.matchroomboxing.com/app/uploads/") || !FightArtworkPolicy.usable(boxer.logo))continue
                result=FightPhoto(boxer.logo,"$name — Matchroom Boxing\n$url");break
            }
            if(result==null && restored()!=null)return@withLock restored()
            val saved=JSONObject()
            if(result!=null)saved.put("url",result.url).put("credit",result.credit)
            runCatching{write(file,saved.toString().toByteArray())}
            result
        }
    }
    // Use the existing licensed portrait cache for visible, fully named boxers only.
    internal suspend fun namedBoxer(name:String):FightPhoto?=withContext(Dispatchers.IO){
        if(name.trim().split(Regex("""\s+""")).size<2)return@withContext null
        gate.withPermit{boxingPortrait(name)?:alternative(name)}
    }
    fun bind(view:ImageView,primary:String,person:String="",boxing:Boolean=false,fallback:Int=0,poster:String=""){
        (view.getTag(R.id.logo_job) as? Job)?.cancel()
        view.scaleType=if(person.isBlank())ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_INSIDE
        if(fallback!=0)view.setImageResource(fallback) else view.setImageDrawable(NeutralFighter(boxing,person.isBlank()))
        view.contentDescription=person.ifBlank{"Event artwork"}
        val direct=primary.takeIf(FightArtworkPolicy::usable).orEmpty()
        val eventPoster=poster.takeIf(FightArtworkPolicy::usable).orEmpty()
        if(direct.isBlank() && person.isBlank() && eventPoster.isBlank())return
        if(direct.isNotBlank())memory.get(direct)?.let{view.setImageBitmap(it);if((verified.get(direct)?:0)>System.currentTimeMillis())return}
        val job=scope.launch{
            val result=withContext(Dispatchers.IO){gate.withPermit{
                try{
                    suspend fun <T> attempt(block:suspend ()->T?):T?=try{block()}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(direct.isNotBlank())attempt{bitmap(direct)}?.let{return@withPermit it to ""}
                    if(boxing && person.isNotBlank())attempt{boxingPortrait(person)}?.let{photo->attempt{bitmap(photo.url)}?.let{return@withPermit it to photo.credit}}
                    val alt=if(person.isNotBlank())attempt{alternative(person)} else null
                    if(alt!=null)attempt{bitmap(alt.url)}?.let{return@withPermit it to alt.credit}
                    eventPoster.takeIf{it.isNotBlank()}?.let{url->attempt{bitmap(url)}}?.let{it to "Official event artwork"}
                }catch(e:CancellationException){throw e}catch(e:Exception){null}
            }}
            if(result!=null){view.setImageBitmap(result.first);if(result.second.isNotBlank()){if(person.isNotBlank() && result.second!="Official event artwork")credits[person]=result.second;view.contentDescription=if(result.second=="Official event artwork")"Event artwork; individual portrait unavailable" else result.second}}
        }
        view.setTag(R.id.logo_job,job)
        val detach=object:android.view.View.OnAttachStateChangeListener{
            override fun onViewAttachedToWindow(v:android.view.View){}
            override fun onViewDetachedFromWindow(v:android.view.View){job.cancel();v.removeOnAttachStateChangeListener(this)}
        }
        view.addOnAttachStateChangeListener(detach)
        job.invokeOnCompletion{view.post{view.removeOnAttachStateChangeListener(detach)}}
    }
}
