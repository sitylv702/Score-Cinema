package com.niteowltv.player

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.view.ViewTreeObserver
import android.widget.ImageView
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Request
import java.io.File

interface CinemaSource { fun homeTitles():List<CinemaTitle>;fun homeViewer():String? }
data class CinemaTitle(val name:String,val row:String,val meta:String,val artwork:String,val profile:String,
    val entry:String,val resume:Boolean,val percent:Float,val identity:String="cinema:$name"){
    internal fun asSpotlight(a:MainActivity)=Spotlight(identity,row,name,meta,if(resume)"Resume Watching" else "More Info",
        3,artwork,progress=percent){
        a.startActivity(Intent().setClassName(a,"com.niteowltv.ondemand.MainActivity")
            .putExtra("signature-profile",profile).putExtra("signature-item",entry).putExtra("signature-resume",resume))
    }
}
internal data class Spotlight(val id:String,val label:String,val title:String,val meta:String,val action:String,val scene:Int,
    val art:String="",val logo:String="",val progress:Float=0f,val invoke:()->Unit)

internal object HomeContent {
    fun cinema(c:Context)=if(c.getDatabasePath("ondemand-niteowl.db").isFile && !FamilyRestrictions(c).enabled)
        (c.applicationContext as? CinemaSource)?.homeTitles().orEmpty() else emptyList()
    fun channels(a:MainActivity,g:HomeGuide?):List<Spotlight>{
        val p=a.getSharedPreferences("player",0)
        val source=Vault(a).cachedSources()?.getOrNull(p.getInt("active",0))?:return emptyList()
        val safe=g?.stations?:Feeds.lastKnown(source)?.channels?:return emptyList()
        val blocked=FamilyRestrictions(a)
        val hidden=p.getStringSet("hidden-channels",emptySet()).orEmpty()
        val history=p.getString("fullscreen-recent-v1-"+source.reservationKey(),null).orEmpty()
            .split(',').filter{it.isNotBlank()}.distinct().take(PlaybackChannels.LIMIT)
        val region=p.getString("market-name","").orEmpty()
        val locals=if(region.isBlank())emptyList() else LocalDirectory.read(a,sourceKey(source)).asSequence()
            .filter{it.market==region && !it.nonstop}.map{it.key}.take(12).toList()
        val requested=(history+locals).toSet()
        val matched=HashMap<String,Station>()
        val now=System.currentTimeMillis()
        val current=mutableListOf<Station>()
        fun programme(s:Station)=GuideWindow.program(g?.programs?.get(s.key).orEmpty(),now)?.takeIf{it.title.isNotBlank()}
        for(s in safe){
            if(matched.size==requested.size && (g==null || current.size>=10))break
            if(s.key in hidden || blocked.blocked(s))continue
            if(s.key in requested)matched[s.key]=s
            else if(current.size<10 && programme(s)!=null)current.add(s)
        }
        val result=mutableListOf<Spotlight>()
        val seen=HashSet<String>()
        val titles=HashSet<String>()
        fun add(s:Station,label:String,requireGuide:Boolean){
            val show=programme(s)
            if(requireGuide && show==null || !seen.add(s.key))return
            val title=show?.title?:s.name
            if(requireGuide && !titles.add(title.lowercase(java.util.Locale.US)))return
            val info=show?.let{s.name+"   •   "+GameCalendar.format(it.end,"'Ends' h:mm a")}?:s.group
            val progress=show?.let{((now-it.start).toFloat()/(it.end-it.start)).coerceIn(0f,1f)}?:0f
            result+=Spotlight(s.key,label,title,info,"Watch Live",0,show?.art.orEmpty(),s.logo,progress){
                a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode","live").putExtra("signature-channel",s.key))
            }
        }
        current.forEach{add(it,"Live Now",true)}
        history.mapNotNull{matched[it]}.forEach{add(it,"Recently Watched",false)}
        locals.mapNotNull{matched[it]}.forEach{add(it,"Local Programming",false)}
        return result
    }
}

/** Only visible Elite items may request an exact provider image on a cache miss. */
object SharedArt {
    private var disk:Cache?=null
    @Synchronized fun cache(c:Context)=disk?:Cache(File(c.cacheDir,"public-artwork"),96L*1024*1024).also{disk=it}
    private val reader by lazy { Feeds.http.newBuilder().followRedirects(false) }
    private var client:okhttp3.OkHttpClient?=null
    @Synchronized private fun local(c:Context)=client?:reader.cache(cache(c)).apply{
        val phone=c.isHandheld()
        connectTimeout(if(phone)5L else 3L,java.util.concurrent.TimeUnit.SECONDS)
        readTimeout(if(phone)8L else 5L,java.util.concurrent.TimeUnit.SECONDS)
        callTimeout(if(phone)12L else 6L,java.util.concurrent.TimeUnit.SECONDS)
    }.build().also{client=it}
    fun decode(c:Context,url:String,wide:Boolean):Bitmap?{
        if(!url.startsWith("https://"))return null
        val request=Request.Builder().url(url).cacheControl(CacheControl.FORCE_CACHE)
            .header("User-Agent","Mozilla/5.0").header("Accept","image/webp,image/jpeg,image/png,*/*").build()
        val client=local(c)
        client.newCall(request).execute().use{response->
            if(!response.isRedirect)return bitmap(response,wide,true)
            val cdn="https://live.metahub.space"+request.url.encodedPath
            if(request.url.host!="images.metahub.space" || response.header("Location")!=cdn)return null
            return client.newCall(request.newBuilder().url(cdn).build()).execute().use{bitmap(it,wide,true)}
        }
    }
    private val missed=android.util.LruCache<String,Long>(64)
    internal suspend fun visibleFeature(c:Context,url:String,wide:Boolean=true):Bitmap?{
        val uri=android.net.Uri.parse(url)
        if(uri.scheme!="https" || uri.userInfo!=null || uri.port!=-1 || uri.query!=null || uri.fragment!=null)return null
        val path=uri.path.orEmpty()
        val allowed=when(uri.host){
            "images.metahub.space"->path.matches(Regex("/(background|poster)/(small|medium|large)/tt[0-9]+/img"))
            "static.tvmaze.com"->path.startsWith("/uploads/images/")
            "images.justwatch.com"->path.matches(Regex("/poster/[0-9]+/s(332|592|718)/img"))
            "image.tmdb.org"->path.startsWith("/t/p/")
            else->false
        }
        if(!allowed || (PlaybackBudget.busy() && (c.isHandheld() || !LiveVisibility.eliteHomeOnly)) || (missed.get(url)?:0)>android.os.SystemClock.elapsedRealtime())return null
        val request=Request.Builder().url(url).header("User-Agent","Mozilla/5.0")
            .header("Accept","image/webp,image/jpeg,image/png,*/*").build()
        val result=try{
            val client=local(c)
            val (image,location)=client.newCall(request).readCancellable{
                bitmap(it,wide,allowChunked=true) to if(it.isRedirect)it.header("Location") else null
            }
            // Follow only the known same-title CDN hop, without forwarding any credentials.
            val target="https://live.metahub.space$path"
            if(image==null && uri.host=="images.metahub.space" && location==target)
                client.newCall(request.newBuilder().url(target).build()).readCancellable{bitmap(it,wide,true)}
            else image
        }
            catch(e:CancellationException){throw e}catch(_:java.io.IOException){null}
        if(result==null)missed.put(url,android.os.SystemClock.elapsedRealtime()+30_000L)
        return result
    }
    private fun bitmap(response:okhttp3.Response,wide:Boolean,allowChunked:Boolean=false):Bitmap?{
        if(!response.isSuccessful)return null
        val body=response.body?:return null
        val length=body.contentLength()
        if(length==0L || length>4_194_304L)return null
        // A CDN may stream a poster with HTTP/2 or chunked framing and no Content-Length.
        if(length<0 && (wide && !allowChunked || body.source().request(4_194_305L)))return null
        val data=body.bytes()
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(data,0,data.size,opts)
        if(opts.outWidth<=0 || opts.outHeight<=0)return null
        val max=if(wide)1440 else 440
        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>max*1.5)
            opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
        opts.inJustDecodeBounds=false
        return BitmapFactory.decodeByteArray(data,0,data.size,opts)
    }
}
internal class HomeImages(scope:CoroutineScope){
    private val parent=SupervisorJob(scope.coroutineContext[Job])
    private val tasks=CoroutineScope(scope.coroutineContext+parent)
    private val readers=Semaphore(2)
    private val downloads=Semaphore(4)
    private data class RequestKey(val url:String,val wide:Boolean,val elite:Boolean)
    private class Read(val image:Deferred<Bitmap?>,var users:Int=0)
    private val pending=HashMap<RequestKey,Read>()
    private fun read(app:Context,key:RequestKey)=tasks.async(Dispatchers.IO,start=CoroutineStart.LAZY){
        // Slow connections must not monopolize the slots for disk cache hits.
        val cached=readers.withPermit{runCatching{SharedArt.decode(app,key.url,key.wide)}.getOrNull()}
        if(cached!=null || !key.elite)cached else downloads.withPermit{
            ensureActive()
            SharedArt.visibleFeature(app,key.url,key.wide)
        }
    }
    fun loadLandscape(c:Context,v:ImageView,urls:List<String>)=tasks.launch{
        var fallback:Bitmap?=null
        var cover:Bitmap?=null
        v.scaleType=ImageView.ScaleType.CENTER_CROP
        for(url in urls){
            val bitmap=try{image(c,url,true,true)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            ensureActive()
            if(bitmap!=null && HomeGold.backdrop(bitmap)){
                v.setImageBitmap(bitmap)
                return@launch
            }
            if(bitmap!=null && bitmap.width>=180 && bitmap.height>bitmap.width)cover=bitmap
            if(bitmap!=null && bitmap.width>=280 && bitmap.width.toFloat()/bitmap.height in 1.33f..2.4f &&
                bitmap.width>(fallback?.width?:0))fallback=bitmap
        }
        if(fallback!=null)v.setImageBitmap(fallback)
        else cover?.let{v.scaleType=ImageView.ScaleType.FIT_CENTER;v.setImageBitmap(it)}
    }
    fun load(c:Context,v:ImageView,url:String,wide:Boolean,elite:Boolean=false)=tasks.launch{
        val image=image(c,url,wide,elite)
        if(isActive && image!=null && v.isAttachedToWindow)v.setImageBitmap(image)
    }
    suspend fun image(c:Context,url:String,wide:Boolean,elite:Boolean):Bitmap?{
        val key=RequestKey(url,wide,elite)
        // Share concurrent decodes only within the active home session. The last
        // cancelled subscriber releases its request without cancelling other views.
        val shared=synchronized(pending){
            pending.getOrPut(key){Read(read(c.applicationContext,key))}.also{it.users++}
        }
        try{
            return shared.image.await()
        }finally{
            val last=synchronized(pending){
                shared.users--
                if(shared.users==0)pending.remove(key) else null
            }
            last?.image?.cancel()
        }
    }
    fun bindOnVisible(c:Context,v:ImageView,url:String){
        val visible=Rect()
        val listener=object:ViewTreeObserver.OnPreDrawListener{
            override fun onPreDraw():Boolean{
                if(!parent.isActive || !v.isAttachedToWindow || v.getGlobalVisibleRect(visible)){
                    v.viewTreeObserver.removeOnPreDrawListener(this)
                    if(parent.isActive && v.isAttachedToWindow)load(c,v,url,false)
                }
                return true
            }
        }
        v.viewTreeObserver.addOnPreDrawListener(listener)
    }
    fun stop(){parent.cancel()}
}
