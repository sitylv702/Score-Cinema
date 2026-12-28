package com.niteowltv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.AtomicFile
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal class FightPosterStore(context:Context,private val scope:CoroutineScope){
    private val pages=OfficialFightStore(context.applicationContext)
    private val dir=File(context.cacheDir,"verified-fight-posters")
    private val assets=context.applicationContext.assets
    private val seeds by lazy{runCatching{assets.open("fight-poster-seed/index.json").bufferedReader().use{FightPosterSeed(it.readText())}}.getOrNull()}
    private suspend fun seeded(f:Fight):Bitmap?=withContext(Dispatchers.IO){
        val name=seeds?.file(f,System.currentTimeMillis())?:return@withContext null
        val id="bundle:"+name
        images.get(id)?.let{return@withContext it}
        runCatching{assets.open("fight-poster-seed/"+name).use{BitmapFactory.decodeStream(it)}}.getOrNull()?.also{images.put(id,it)}
    }
    private val active=mutableMapOf<String,Deferred<Result>>()
    private val checkedImages=HashSet<String>()
    private data class Result(val bitmap:Bitmap?,val bouts:List<Bout>,val retry:Long,val missing:Boolean=bitmap==null)
    private val gate=Semaphore(2)
    private val indexes=object:LruCache<String,Pair<Long,PosterIndex>>(20){}
    private val indexLocks=Array(12){Mutex()}
    companion object{
        private val images=object:LruCache<String,Bitmap>((Runtime.getRuntime().maxMemory()/32).toInt().coerceIn(2 shl 20,12 shl 20)){
            override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
        }
        private val http=FightPublicHttp.client
        private fun hash(text:String)=text.encodeUtf8().sha256().hex()
        private fun key(f:Fight)=hash(listOf(f.id,f.title,f.promotion,f.start).joinToString("|"))
        private const val retryInterval=10*60000L
        private const val goodInterval=4*3600000L
        private const val capacity=40L shl 20
        private val writes=Any()
        private val updated=MutableSharedFlow<String>(extraBufferCapacity=32)
    }
    private data class Record(val url:String,val page:String,val bouts:List<Bout>,val checked:Long)
    private fun record(file:File):Record?=runCatching{
        val obj=JSONObject(synchronized(writes){AtomicFile(file).readFully()}.toString(Charsets.UTF_8))
        val rows=obj.getJSONArray("bouts")
        Record(obj.getString("url"),obj.getString("page"),(0 until rows.length()).map{i->val b=rows.getJSONArray(i)
            Bout(b.getString(0),Side(b.getString(1),""),Side(b.getString(2),""),b.getString(3),b.getString(4),"","")},if(obj.optInt("format")==2 || obj.optString("url").isNotBlank())obj.getLong("checked") else 0L)
    }.getOrNull()
    private fun write(file:File,bytes:ByteArray)=synchronized(writes){
        dir.mkdirs();val cache=AtomicFile(file);val out=cache.startWrite()
        try{out.write(bytes);cache.finishWrite(out)}catch(e:Exception){cache.failWrite(out);throw e}
    }
    private fun persist(file:File,r:Record){
        val bouts=JSONArray()
        for(b in r.bouts)bouts.put(JSONArray(listOf(b.id,b.a.name,b.b.name,b.section,b.weight)))
        write(file,JSONObject().put("format",2).put("checked",r.checked).put("url",r.url).put("page",r.page).put("bouts",bouts).toString().toByteArray())
        synchronized(writes){
            val files=dir.listFiles().orEmpty().filter{it.extension in setOf("img","json")}
            var total=files.sumOf{it.length()}
            if(total>capacity || files.size>400)for((i,entry) in files.sortedByDescending{it.lastModified()}.withIndex().toList().asReversed()){
                if(total<=capacity && i<400)break
                val length=entry.length()
                if(entry.delete()){
                    total-=length
                    if(entry.extension=="img")File(dir,entry.nameWithoutExtension+".http").delete()
                }
            }
        }
    }
    private fun decode(bytes:ByteArray):Bitmap?{
        val b=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,b)
        if(b.outWidth !in 96..16384 || b.outHeight !in 64..16384)return null
        var sample=1
        while(maxOf(b.outWidth,b.outHeight)/sample>1920)sample*=2
        return BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})
    }
    private suspend fun image(url:String,network:Boolean):Bitmap?{
        if(url.isBlank())return null
        val name=hash(url)
        val file=File(dir,name+".img")
        val cached=images.get(url) ?: if(file.length() in 1..6L.shl(20)){
            runCatching{decode(file.readBytes())}.getOrNull()?.also{images.put(url,it)}
        }else null
        if(!network || !checkedImages.add(url))return cached
        val metadata=File(dir,name+".http")
        val request=Request.Builder().url(url)
        if(cached!=null){
            val tags=runCatching{JSONObject(metadata.readText())}.getOrNull()
            tags?.optString("etag")?.takeIf{it.isNotBlank()}?.let{request.header("If-None-Match",it)}
            val modified=tags?.optString("modified")?.takeIf{it.isNotBlank()} ?: if(file.lastModified()>0)
                java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.Instant.ofEpochMilli(file.lastModified()).atZone(java.time.ZoneOffset.UTC)) else null
            modified?.let{request.header("If-Modified-Since",it)}
        }
        return try{
            http.newCall(request.build()).readCancellable{r->
                if(r.code==304)return@readCancellable cached
                val body=r.body
                val mime=body?.contentType()
                // Some official image CDNs serve valid JPEGs as binary/octet-stream.
                // Validate dimensions and decode the actual bounded payload for both cases.
                val canDecode=mime==null || mime.type=="image" || mime.subtype=="octet-stream"
                if(!r.isSuccessful || body==null || !canDecode || body.source().request((6L shl 20)+1))cached else{
                    val bytes=body.bytes()
                    decode(bytes)?.also{
                        write(file,bytes)
                        val tags=JSONObject().put("etag",r.header("ETag").orEmpty()).put("modified",r.header("Last-Modified").orEmpty())
                        write(metadata,tags.toString().toByteArray())
                        images.put(url,it)
                    } ?: cached
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){cached}
    }
    private suspend fun resolve(f:Fight,id:String):Result =withContext(Dispatchers.IO){
        val now=System.currentTimeMillis()
        val file=File(dir,id+".json");val prior=record(file)
        val priorBitmap=prior?.let{image(it.url,false)}
        val direct=f.art.takeIf(FightPosters::eligibleImage)
        if(direct!=null){
            val official=image(direct,true)
            if(official!=null){
                if(prior?.url!=direct)persist(file,Record(direct,f.sourceUrl,prior?.bouts.orEmpty(),now))
                return@withContext Result(official,prior?.bouts.orEmpty(),now+goodInterval)
            }
        }
        if(prior!=null && now-prior.checked in 0 until (if(priorBitmap==null)retryInterval else goodInterval))
            return@withContext Result(priorBitmap,prior.bouts,prior.checked+if(priorBitmap==null)retryInterval else goodInterval)
        var more=prior?.bouts.orEmpty()
        var poster=prior?.url.orEmpty();var source=prior?.page.orEmpty()
        var bitmap=priorBitmap
        val visited=hashSetOf<String>()
        suspend fun detail(url:String,discovered:Boolean=false):Boolean{
            if(!visited.add(url))return false
            val html=pages.page(url,true)?:return false
            val item=FightPosters.parse(f,url,html,discovered)?:return false
            more=FightPosters.merge(more,item.bouts)
            for(candidate in item.images){
                val b=image(candidate,true)?:continue
                poster=candidate;source=url;bitmap=b;return true
            }
            return false
        }
        for(indexUrl in FightPosters.indexes(f)){
            ensureActive()
            if(f.sourceUrl!=indexUrl && FightPosters.host(f.sourceUrl)==FightPosters.host(indexUrl) && detail(f.sourceUrl))break
            if(source.isNotEmpty() && source!=indexUrl && FightPosters.host(source)==FightPosters.host(indexUrl) && detail(source))break
            val directory=directory(indexUrl)?:continue
            var found=false
            for(row in FightPosters.directory(f,directory)){
                for(candidate in row.images){
                    val b=image(candidate,true)?:continue
                    poster=candidate;source=row.page;bitmap=b;found=true;break
                }
                if(found)break
            }
            if(found || FightPosters.links(f,directory).any{detail(it,FightPosters.host(indexUrl)=="bing.com")})break
        }
        if(bitmap==null)for(listing in RegionalFightPosters.cross(f){address->pages.page(address,true)?.let{FightPosters.document(it,address)}}){
            for(candidate in listing.images){
                val b=image(candidate,true)?:continue
                poster=candidate;source=listing.page;bitmap=b;break
            }
            if(bitmap!=null)break
        }
        val r=Record(poster,source,more,now);persist(file,r)
        Result(bitmap,more,now+if(bitmap!=null)goodInterval else retryInterval)
    }
    private suspend fun directory(url:String):PosterIndex?=indexLocks[(url.hashCode() and Int.MAX_VALUE)%indexLocks.size].withLock{
        val now=android.os.SystemClock.elapsedRealtime()
        indexes.get(url)?.takeIf{now-it.first in 0 until 10*60000L}?.let{return@withLock it.second}
        val body=pages.page(url,true)?:return@withLock null
        FightPosters.index(FightPosters.document(body,url)).also{indexes.put(url,now to it)}
    }
    suspend fun refresh(listing:Fight,detail:Fight){
        val id=key(listing)
        resolve(detail,id)
        updated.emit(id)
    }

    private fun cached(f:Fight):Deferred<Result>{
        val id=key(f)
        return active[id]?:scope.async(start=CoroutineStart.LAZY){
            gate.withPermit{
                withContext(Dispatchers.IO){
                    val row=record(File(dir,id+".json"))
                    val poster=row?.let{image(it.url,false)} ?: seeded(f)
                    Result(poster,row?.bouts.orEmpty(),0)
                }
            }
        }.also{job->
            active[id]=job
            job.invokeOnCompletion{scope.launch{if(active[id]===job)active.remove(id)}}
            job.start()
        }
    }
    fun pause(){active.values.toList().forEach{it.cancel()};active.clear()}
    fun view(context:Context,f:Fight,onCard:((List<Bout>)->Unit)?=null):ImageView{
        val group=FightPosters.group(f)
        return object:ImageView(context){
            private var binding:Job?=null
            init {
                scaleType=ScaleType.FIT_CENTER
                setImageDrawable(NeutralFighter(boxing=group in setOf("BOXING","BKFC","WRESTLING"),event=true,eventLabel=group))
                contentDescription="$group · "+f.title
            }
            override fun onAttachedToWindow(){
                super.onAttachedToWindow()
                binding=scope.launch {
                    val id=key(f)
                    updated.onSubscription{emit(id)}.collect{changed->
                        if(changed==id && isAttachedToWindow){
                            val result=cached(f).await()
                            result.bitmap?.let{setImageBitmap(it);contentDescription="Event poster · "+f.title}
                            if(result.bouts.isNotEmpty())onCard?.invoke(result.bouts)
                        }
                    }
                }
            }
            override fun onDetachedFromWindow(){binding?.cancel();binding=null;super.onDetachedFromWindow()}
        }
    }
}
