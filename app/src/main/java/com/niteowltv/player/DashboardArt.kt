package com.niteowltv.player

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import java.util.WeakHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal enum class DashboardImage(val small:Int,val hd:Int,val master:Int,val smallWidth:Int,val hdWidth:Int){
    SKY(R.drawable.vegas_panorama_small,R.drawable.vegas_panorama_hd,R.drawable.vegas_panorama_master,960,1920),
    OWL(R.drawable.owl_brand_small,R.drawable.owl_brand_hd,R.drawable.owl_brand_master,384,768),
    LIVE(R.drawable.cinema_0_small,R.drawable.cinema_0_hd,R.drawable.cinema_0_master,484,720),
    SPORTS(R.drawable.cinema_1_small,R.drawable.cinema_1_hd,R.drawable.cinema_1_master,484,720),
    MULTI(R.drawable.collage_small,R.drawable.collage_hd,R.drawable.premium_scene2,484,720),
    ON_DEMAND(R.drawable.on_demand_card,R.drawable.on_demand_card,R.drawable.on_demand_card,340,340),
    TITLE(R.drawable.multi_title_small,R.drawable.multi_title_hd,R.drawable.multiview_metal_title,484,720);
    fun resource(pixels:Int)=when{pixels<=smallWidth->small; pixels<=hdWidth->hd;else->master}
}

/** Resource IDs identify the exact approved resolution tiers across all activities. */
internal object DashboardArt {
    private val budget=(Runtime.getRuntime().maxMemory()/6).coerceIn(8L shl 20,48L shl 20).toInt()
    private val bytes=budget.coerceAtMost(32*1024*1024)
    @Volatile private var generation=0
    private val cache=object:LruCache<Int,Bitmap>(bytes){override fun sizeOf(key:Int,value:Bitmap)=value.allocationByteCount}
    private val waiting=mutableMapOf<Int,WeakHashMap<View,Boolean>>()
    private val failedAt=mutableMapOf<Int,Long>()
    private val main=Handler(Looper.getMainLooper())
    private val worker=ThreadPoolExecutor(0,1,12,TimeUnit.SECONDS,LinkedBlockingQueue())
    private fun request(context:Context,id:Int,view:View?=null,stadiumSample:Int=0,asset:String=EliteStadium.ART){
        if(cache.get(id)!=null)return
        waiting[id]?.let { if(view!=null)it[view]=true;return }
        val now=android.os.SystemClock.uptimeMillis()
        if(failedAt[id]?.let{now-it<10000}==true)return
        val observers=WeakHashMap<View,Boolean>()
        if(view!=null)observers[view]=true
        waiting[id]=observers
        val epoch=generation
        worker.execute{
            if(epoch!=generation)return@execute
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            val bitmap=try{
                val options=BitmapFactory.Options().apply{inScaled=false;inPreferredConfig=Bitmap.Config.ARGB_8888}
                // Only the two Elite Home photographs use this tile-resolution tier.
                if(id==R.drawable.zz_elite_stadium || id==R.drawable.zz_elite_tv_grid)options.inSampleSize=if(bytes<(16 shl 20))4 else 2
                if(id==R.drawable.zz_elite_broadcasts && bytes<(16 shl 20))options.inSampleSize=2
                val decoded=if(stadiumSample==0)BitmapFactory.decodeResource(context.resources,id,options)
                else context.assets.open(asset).use{
                    options.inSampleSize=stadiumSample
                    BitmapFactory.decodeStream(it,null,options)
                }
                decoded?.also{it.prepareToDraw()}
            }catch(e:java.io.IOException){null}catch(e:OutOfMemoryError){null}catch(e:RuntimeException){null}
            main.post{
                if(epoch!=generation)return@post
                waiting.remove(id)
                if(bitmap==null)failedAt[id]=android.os.SystemClock.uptimeMillis()
                else{
                    // A master panorama can exceed a small heap's whole artwork budget.
                    // Keep its preview usable without starting a decode on every draw.
                    if(bitmap.allocationByteCount>cache.maxSize()){
                        failedAt[id]=android.os.SystemClock.uptimeMillis()
                        return@post
                    }
                    cache.put(id,bitmap)
                    observers.keys.toList().forEach{if(it.isAttachedToWindow)it.postInvalidateOnAnimation()}
                }
            }
        }
    }
    // Negative keys are reserved for the sampled stadium asset, separate from drawable IDs.
    // It shares the Home artwork budget, single-flight queue and memory-trim lifecycle.
    fun stadium(view:View,pixels:Int):Bitmap?{
        if(pixels<=0)return null
        // Permit a full-resolution banner within the existing large-display budget.
        if(pixels>1920 && cache.maxSize()<budget)cache.resize(budget)
        val sample=EliteStadium.sampleFor(pixels,cache.maxSize())
        cache.get(-sample)?.let{return it}
        request(view.context.applicationContext,-sample,view,sample)
        return null
    }
    // Isolate the full-width Home layers from the compact mastheads on other screens.
    fun homeLayer(view:View,brand:Boolean,portrait:Boolean):Bitmap?{
        val w=view.width
        if(w<=0)return null
        val sample=when{
            portrait && !brand -> if(w<=720)2 else 1
            w<=960 && !portrait -> 4
            w<=1920 && !portrait || w<=1080 && portrait || cache.maxSize()<10*1024*1024 -> 2
            else -> 1
        }
        val layer=when{brand->0;portrait->1;else->2}
        val id=-100-layer*10-sample
        cache.get(id)?.let{return it}
        val file=when(layer){0->"platinum.webp";1->"ribbon-tall.webp";else->"ribbon.webp"}
        request(view.context.applicationContext,id,view,sample,"masthead/"+file)
        return null
    }
    fun frame(view:View,resource:Int):Bitmap?{
        cache.get(resource)?.let{return it}
        request(view.context.applicationContext,resource,view)
        return null
    }
    fun preloadHome(context:Context){
        val app=context.applicationContext
        val limit=if(app.resources.displayMetrics.widthPixels>1920)budget else bytes
        if(cache.maxSize()!=limit)cache.resize(limit)
        DashboardImage.values().forEach{request(app,it.small)}
    }
    fun bitmap(view:View,image:DashboardImage,pixels:Int):Bitmap?{
        val desired=image.resource(pixels)
        val id=if(desired==image.master && cache.maxSize()<24*1024*1024)image.hd else desired
        cache.get(id)?.let{return it}
        val app=view.context.applicationContext
        val small=cache.get(image.small)
        if(small==null && id!=image.small)request(app,image.small,view)
        request(app,id,view)
        return small
    }
    fun trim(){
        ShelfImages.trim()
        generation++
        waiting.clear()
        worker.queue.clear()
        cache.evictAll()
    }
}
internal fun aspectFit(c:Canvas,bitmap:Bitmap,box:RectF,paint:Paint,target:RectF){
    val scale=minOf(box.width()/bitmap.width,box.height()/bitmap.height)
    val hw=bitmap.width*scale/2;val hh=bitmap.height*scale/2
    target.set(box.centerX()-hw,box.centerY()-hh,box.centerX()+hw,box.centerY()+hh)
    c.drawBitmap(bitmap,null,target,paint)
}
internal class DashboardPicture(c:Context,private val asset:DashboardImage,private val fill:Boolean=false):View(c){
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dst=RectF();private val frame=RectF()
    init{if(asset==DashboardImage.TITLE)paint.colorFilter=logoMatte
    }
    override fun onDraw(canvas:Canvas){
        val bmp=DashboardArt.bitmap(this,asset,width) ?: return
        frame.set(0f,0f,width.toFloat(),height.toFloat())
        if(!fill){aspectFit(canvas,bmp,frame,paint,dst);return}
        val scale=maxOf(width.toFloat()/bmp.width,height.toFloat()/bmp.height)
        val x=(width-bmp.width*scale)/2;val y=(height-bmp.height*scale)/2
        dst.set(x,y,width-x,height-y);canvas.drawBitmap(bmp,null,dst,paint)
    }
}
