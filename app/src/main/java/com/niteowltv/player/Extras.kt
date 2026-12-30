package com.niteowltv.player
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.*
import javax.crypto.spec.*

class LogoLoader(private val scope:CoroutineScope, private val client:okhttp3.OkHttpClient=Feeds.http){
    companion object {
        private val imageRequests = Semaphore(6)
        private val misses=LruCache<String,Long>(384)
        private var defaultImages:okhttp3.OkHttpClient?=null
        @Synchronized private fun imageClient(ctx:android.content.Context):okhttp3.OkHttpClient {
            defaultImages?.let{return it}
            return Feeds.http.newBuilder()
                .cache(okhttp3.Cache(java.io.File(ctx.cacheDir,"station-logos-v1"),32L*1024*1024))
                .addNetworkInterceptor(LogoCachePolicy).build().also{defaultImages=it}
        }
        private val portraits=object:LruCache<String,Bitmap>((Runtime.getRuntime().maxMemory()/48).coerceIn(2L shl 20,6L shl 20).toInt()){
            override fun sizeOf(k:String,v:Bitmap)=v.allocationByteCount
        }
        private val cache=object:LruCache<String,Bitmap>((Runtime.getRuntime().maxMemory()/32).coerceIn(3L shl 20,8L shl 20).toInt()){override fun sizeOf(k:String,v:Bitmap)=v.byteCount}; internal fun clearMemoryCache(){cache.evictAll();portraits.evictAll();FightPhotography.trim()}
        internal fun forget(url:String){cache.remove(url)}
        internal fun trim(level:Int){
            if(level==android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level==android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level>=android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)clearMemoryCache()
        } }
    // A recycled row releases the socket as soon as its last observer leaves.
    private suspend fun readLogo(images: okhttp3.OkHttpClient, url: String,target:Int): Bitmap? {
        val limit=if(target>0)3*1024*1024 else 1024*1024
        val request = okhttp3.Request.Builder().url(url).header("User-Agent","NiteOwlTV/1.0").build()
        return images.newCall(request).readCancellable { response ->
            val body = response.body
            if (!response.isSuccessful || body == null || body.contentLength() > limit)
                return@readCancellable null
            val input = body.byteStream()
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                if (out.size() + n > limit) return@readCancellable null
                out.write(chunk, 0, n)
            }
            val data = out.toByteArray()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@readCancellable null
            var sample = 1
            if(target>0){
                val longest=maxOf(bounds.outWidth,bounds.outHeight)
                if(longest<minOf(144,target/2) || minOf(bounds.outWidth,bounds.outHeight)<60)return@readCancellable null
                sample=AthleteArt.sample(longest,target)
            }else while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
            BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    private data class Binding(val url:String,val fallback:Int)
    private class Pending(val result:Deferred<Bitmap?>,var users:Int=0)
    private val downloads=mutableMapOf<String,Pending>()
    internal fun athlete(host:PlayerActivity,url:String,fallback:Int,myTeam:Boolean=false)=object:ImageView(host){
        // Only version public, validated player originals. This bypasses both the previous
        // decoded thumbnail and its week-long HTTP cache without clearing other artwork.
        private val photo=if(myTeam)AthleteArt.original(url).let{if(it.isEmpty())"" else it+"?v=413m1"} else url
        override fun setImageBitmap(bm:Bitmap?){
            super.setImageBitmap(bm)
            if(myTeam)(drawable as? android.graphics.drawable.BitmapDrawable)?.setFilterBitmap(true)
        }
        private var tier=0
        init{scaleType=ScaleType.CENTER_INSIDE;setImageResource(fallback)}
        override fun onDraw(canvas:android.graphics.Canvas){
            // A roster can include hundreds of off-screen rows. Resolve only visible faces.
            val edge=maxOf(width,height)
            val target=AthleteArt.tier(if(myTeam)maxOf(320,edge*2) else edge)
            if(target!=tier && width>0 && height>0){
                tier=target
                bindImage(this,photo,fallback,target)
            }
            super.onDraw(canvas)
        }
        override fun onDetachedFromWindow(){
            (getTag(R.id.logo_job) as? Job)?.cancel()
            tag=null;tier=0;setImageDrawable(null)
            super.onDetachedFromWindow()
        }
    }
    // The Spotlight crop is taller than the roster thumbnails. Keep its full source
    // and center it at native resolution when even the original cannot fill the panel.
    internal fun spotlight(host:PlayerActivity,url:String):ImageView{
        val full=AthleteArt.original(url)
        val face=object:ImageView(host){
            init{scaleType=ScaleType.MATRIX}
            override fun setImageBitmap(bm:Bitmap?){
                super.setImageBitmap(bm)
                position()
            }
            override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int){
                super.onSizeChanged(w,h,oldW,oldH)
                position()
            }
            private fun position(){
                val image=drawable as? android.graphics.drawable.BitmapDrawable?:return
                image.setFilterBitmap(true)
                val b=image.bitmap
                val scale=minOf(1f,maxOf(width.toFloat()/b.width,height.toFloat()/b.height))
                val w=b.width*scale;val h=b.height*scale
                imageMatrix=android.graphics.Matrix().apply{
                    setScale(w/image.intrinsicWidth,h/image.intrinsicHeight)
                    postTranslate((width-w)/2,(height-h)/2)
                }
            }
            override fun onDetachedFromWindow(){
                (getTag(R.id.logo_job) as? Job)?.cancel()
                tag=null
                super.onDetachedFromWindow()
            }
            override fun onAttachedToWindow(){
                super.onAttachedToWindow()
                if(full.isNotBlank() && drawable==null)bindImage(this,full+"?v=413m3",0,960)
            }
        }
        return face
    }
    fun bind(view:ImageView,url:String,fallback:Int=0)=bindImage(view,url,fallback,0)
    internal fun videoStill(view:ImageView,url:String)=bindImage(view,url,0,480)
    private fun bindImage(view:ImageView,url:String,fallback:Int,target:Int){
        val key=if(target>0)"portrait-413/$target/$url" else url
        val bitmaps=if(target>0)portraits else cache
        val binding=Binding(key,fallback)
        if(view.tag==binding)return
        (view.getTag(R.id.logo_job) as? Job)?.cancel();view.tag=binding;view.setImageResource(fallback)
        if(!url.startsWith("http"))return
        bitmaps.get(key)?.let{view.setImageBitmap(it);return}
        val standard=client===Feeds.http
        if(standard && (misses.get(key)?:0L)>android.os.SystemClock.elapsedRealtime()){view.tag=null;return}
        val context=view.context.applicationContext
        val download=downloads[key]?:Pending(scope.async(start=CoroutineStart.LAZY){
                val bitmap = withContext(Dispatchers.IO) {
                    try {
                        imageRequests.withPermit {
                            val images = if (standard) imageClient(context) else client
                            readLogo(images,url,target)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                }
                if(bitmap!=null)bitmaps.put(key,bitmap) else if(standard && isActive)misses.put(key,android.os.SystemClock.elapsedRealtime()+60000L)
                bitmap
        }).also{downloads[key]=it}
        download.users++
        val task=scope.launch(start=CoroutineStart.UNDISPATCHED){
            try{
                val bitmap=download.result.await()
                if(view.tag==binding){if(bitmap!=null)view.setImageBitmap(bitmap) else view.tag=null}
            }finally{
                if(--download.users==0){downloads.remove(key);download.result.cancel()}
            }
        };view.setTag(R.id.logo_job,task)
    }
}
object Backup{
    private fun derive(secret:CharArray,salt:ByteArray):SecretKeySpec{
        val spec=PBEKeySpec(secret,salt,310000,256)
        return try{SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded,"AES")}finally{spec.clearPassword()}
    }
    private fun enc(bytes:ByteArray)=Base64.encodeToString(bytes,Base64.NO_WRAP)
    fun encrypt(value:String,secret:CharArray):ByteArray{
        val salt=ByteArray(16).also{SecureRandom().nextBytes(it)};val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,derive(secret,salt))
        return JSONObject().put("format",1).put("salt",enc(salt)).put("iv",enc(c.iv)).put("ciphertext",enc(c.doFinal(value.toByteArray()))).toString().toByteArray()
    }
    fun decrypt(text:String,secret:CharArray):String{
        val o=JSONObject(text);require(o.getInt("format")==1)
        fun bytes(k:String)=Base64.decode(o.getString(k),Base64.DEFAULT)
        val salt=bytes("salt");val iv=bytes("iv");require(salt.size==16 && iv.size==12)
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,derive(secret,salt),GCMParameterSpec(128,iv));return String(c.doFinal(bytes("ciphertext")),Charsets.UTF_8)
    }
}
