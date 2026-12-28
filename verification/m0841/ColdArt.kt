@file:Suppress("DEPRECATION")

package com.niteowltv.ondemand

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.net.ConnectivityManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import com.niteowltv.player.Feeds as LiveFeeds
import com.niteowltv.player.MainActivity as Home
import com.niteowltv.player.SharedArt
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator

/**
 * Run each case in its own process. The host never sends a key, changes focus,
 * opens another screen, requests a bitmap, forces layout or invalidates a view.
 * Offline/trim start with empty app storage, no engine setup and no provider.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",application=SignatureApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ColdArt {
    private fun field(target:Any, name:String):Any? =
        target.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(target)

    private fun bound(view:View,name:String):Bitmap? =
        field(view,name)?.let{field(it,"bitmap") as? Bitmap}?.takeUnless{it.isRecycled}

    // Sample the image interiors, excluding borders, gradients near labels and text.
    private fun inspect(image:Bitmap, area:Rect, name:String) {
        val colors=hashSetOf<Int>()
        var lo=765
        var hi=0
        for(i in 1..38)for(j in 1..18){
            val x=area.left + area.width()*i/40
            val y=area.top + area.height()*j/32
            val p=image.getPixel(x,y)
            val brightness=((p shr 16) and 255)+((p shr 8) and 255)+(p and 255)
            lo=minOf(lo,brightness);hi=maxOf(hi,brightness)
            colors.add(p and 0x00f8f8f8)
        }
        println("PIXELS $name $area bins=${colors.size} range=$lo..$hi")
        check(colors.size>=15 && hi-lo>=90){"Missing or flat artwork in $name"}
    }

    @Test fun initialHome() {
        val run=System.getProperty("scenario") ?: "offline"
        require(run in listOf("offline","trim","held","replay","late"))
        val mobile=System.getProperty("device")=="mobile"
        val offline=run=="offline" || run=="trim" || run=="late"
        val held=run=="held"
        val release=CountDownLatch(if(held)1 else 0)
        val blocked=AtomicInteger()
        val pending=ConcurrentHashMap.newKeySet<String>()
        val delivered=AtomicInteger()
        val previous=ProxySelector.getDefault()
        // Reject unmatched JVM requests before DNS, including weather. No server is contacted.
        ProxySelector.setDefault(object:ProxySelector(){
            override fun select(uri:URI):MutableList<Proxy>{
                blocked.incrementAndGet()
                // A zero-latency failure can spin internal client retries in a test JVM.
                if (Looper.myLooper()!=Looper.getMainLooper()) Thread.sleep(30)
                throw UnknownHostException("Disconnected test network")
            }
            override fun connectFailed(uri:URI,sa:SocketAddress,ioe:IOException) {}
        })
        try {
            if(mobile)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
            else if(java.lang.Boolean.getBoolean("uhd"))RuntimeEnvironment.setQualifiers("w960dp-h540dp-land-television-xxxhdpi")
            val app=RuntimeEnvironment.getApplication() as SignatureApplication
            val network=app.getSystemService(ConnectivityManager::class.java)!!
            check(!app.getDatabasePath("ondemand-niteowl.db").exists()){"Expected fresh app storage"}
            if(offline){
                Shadows.shadowOf(network).apply{
                    setActiveNetworkInfo(null)
                    clearAllNetworks()
                    setDefaultNetworkActive(false)
                }
                check(network.activeNetwork==null && network.activeNetworkInfo==null)
            }else{
                // Reproduce the previous release's catalog replay in the connected cases only.
                val dir=File(System.getenv("D"),"feeds")
                val feeds=mapOf("movie" to File(dir,"films").readBytes(),"series" to File(dir,"shows").readBytes())
                val picture=File(dir,"films-medium").readBytes()
                val key=KeyGenerator.getInstance("AES").apply{init(128)}.generateKey()
                Store::class.java.getDeclaredField("secret\$delegate").apply{isAccessible=true}.set(app.store,lazyOf(key))
                app.store.write("settings","on:service","false")
                fun answer(chain:Interceptor.Chain,bytes:ByteArray)=Response.Builder()
                    .request(chain.request()).protocol(Protocol.HTTP_1_1).message("replay").code(200).body(bytes.toResponseBody()).build()
                val sports=Interceptor { chain->answer(chain,"""{"events":[]}""".toByteArray()) }
                OkHttpClient::class.java.getDeclaredField("interceptors").apply{isAccessible=true}.set(LiveFeeds.http,listOf(sports))
                val engine=Engine.get(app)
                val fixture=engine.http.newBuilder().addInterceptor{chain->
                    val type=chain.request().url.pathSegments[1]
                    pending.add(type)
                    if(!release.await(60,TimeUnit.SECONDS))throw IOException("Test gate timed out")
                    delivered.incrementAndGet()
                    answer(chain,feeds.getValue(type))
                }.build()
                Engine::class.java.getDeclaredField("http").apply{isAccessible=true}.set(engine,fixture)
                val images=OkHttpClient.Builder().addInterceptor{chain->answer(chain,picture)}.build()
                SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}.set(SharedArt,images)
            }
            val main=Shadows.shadowOf(Looper.getMainLooper())
            val ctl=Robolectric.buildActivity(Home::class.java)
            val start=System.nanoTime()
            fun elapsed()=(System.nanoTime()-start)/1_000_000
            // Hold the local worker only for the deterministic memory-trim race.
            val gate=CountDownLatch(if(run=="trim" || run=="late")1 else 0)
            val worker=if(run=="trim" || run=="late"){
                val c=Class.forName("com.niteowltv.player.LocalHomeImage")
                c.getDeclaredField("worker").apply{isAccessible=true}.get(null) as java.util.concurrent.ThreadPoolExecutor
            }else null
            worker?.execute{gate.await(90,TimeUnit.SECONDS)}
            ctl.create()
            try{
                val activity=ctl.get()
                val home=activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
                val banner=home.findViewWithTag<View>("home-masthead")
                val tiles=listOf("live","sports","multi","demand").map{home.findViewWithTag<ViewGroup>("card-"+it)}
                val views=tiles.map{it.getChildAt(0)}
                fun images()=listOf(bound(banner,"brand"),bound(banner,"ribbon"))+views.map{bound(it,"art")}
                fun drawn()=listOf(!(field(banner,"dst") as RectF).isEmpty)+views.map{!(field(it,"src") as Rect).isEmpty}
                var frameworkFrames=0
                var traversals=0
                var firstReadyTraversal=-1
                var captured:Bitmap?=null
                fun rect(v:View)=Rect(0,0,v.width,v.height).apply{home.offsetDescendantRectToMyCoords(v,this)}
                home.viewTreeObserver.addOnDrawListener{frameworkFrames++}
                home.viewTreeObserver.addOnPreDrawListener{
                    traversals++
                    // Robolectric has no physical display surface. Mirror only a traversal
                    // scheduled by the app/framework into a native software bitmap. Never
                    // issue a draw from the polling loop or prod the window for a frame.
                    if(firstReadyTraversal<0 && home.isAttachedToWindow && images().all{it!=null} &&
                        (views+banner).all{it.isShown && it.width>0 && it.height>0}){
                        firstReadyTraversal=traversals
                        val b=Bitmap.createBitmap(home.width,views.maxOf{rect(it).bottom},Bitmap.Config.ARGB_8888)
                        home.draw(Canvas(b))
                        captured=b
                    }
                    true
                }
                ctl.start().resume().visible()
                if(run=="late" || run=="trim"){
                    check(worker!!.queue.size==5){"The five local decodes were not dispatched before the initial draw"}
                    check(images().all{it==null})
                    app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
                    activity.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
                    val parent=home.parent as ViewGroup
                    if(run=="trim")parent.removeView(home)
                    gate.countDown()
                    val stop=elapsed()+10000
                    while(images().any{it==null} && elapsed()<stop){
                        main.idleFor(20,TimeUnit.MILLISECONDS)
                        Thread.sleep(10)
                    }
                    check(images().all{it!=null}){"Result discarded while detached"}
                    if(run=="trim")parent.addView(home)
                }
                val visibleAt=elapsed()
                var readyAt=-1L
                var before=drawn()
                do{
                    main.idleFor(20,TimeUnit.MILLISECONDS)
                    before=drawn()
                    if(images().all{it!=null} && home.width>0 && home.height>0 && (!held || pending.size==2)){
                        if(readyAt<0)readyAt=elapsed()
                        if(captured!=null && before.all{it})break
                    }
                    Thread.sleep(10)
                }while(elapsed()-visibleAt<12000)
                val layers=images()
                val metrics=layers.map{it?.let{"${it.width}x${it.height}"}}
                println("BOUND run=$run screen=${home.width}x${home.height} layers=$metrics activityVisibleMs=$visibleAt boundMs=$readyAt drawnAtTraversal=$before frameworkFrames=$frameworkFrames traversals=$traversals firstReadyTraversal=$firstReadyTraversal blocked=${blocked.get()} catalogs=$pending delivered=${delivered.get()}")
                if(run=="late")check(firstReadyTraversal>1)
                check(layers[2]===layers[5])
                check(readyAt>=0 && layers.all{it!=null}){"Artwork did not bind by itself"}
                check((views+banner).all{it.isAttachedToWindow && it.isShown && it.width>0 && it.height>0})
                check(banner.width==home.width)
                check(tiles.maxOf{it.width}-tiles.minOf{it.width}<=1)
                check(tiles.map{it.contentDescription.toString()}==listOf("Live TV","Sports Center","MultiView Pro","On Demand"))
                if(!mobile && home.width==1920){
                    check(metrics==listOf("1512x240","1920x192","2172x724","768x512","768x512","2172x724"))
                }
                if(!mobile && home.width==3840)check(layers[1]!!.width==3840 && layers[0]!!.width==3024)
                if(held)check(pending.containsAll(listOf("movie","series")) && delivered.get()==0)
                if(offline)check(network.activeNetwork==null && delivered.get()==0)
                val boxes=(listOf(banner)+views).map{rect(it)}
                check(boxes.all{it.left>=0 && it.top>=0 && it.right<=home.width && it.bottom<=home.height})
                check(firstReadyTraversal>0){"No automatic traversal with bound artwork"}
                val image=checkNotNull(captured)
                try{
                    System.getProperty("capture")?.let{path->File(path).outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}}
                    check(drawn().all{it})
                    boxes.forEachIndexed{i,area->inspect(image,area,if(i==0)"Masthead" else tiles[i-1].contentDescription.toString())}
                    val b=boxes.first()
                    inspect(image,Rect(b.left,b.top,b.left+b.width()/6,b.bottom),"Ribbon-left")
                    inspect(image,Rect(b.right-b.width()/6,b.top,b.right,b.bottom),"Ribbon-right")
                    check(images()==layers)
                }finally{image.recycle()}
                if(!offline){
                    if(held)check(delivered.get()==0)
                    release.countDown()
                    fun hasCard(k:String):Boolean{
                        val group=home.findViewWithTag<ViewGroup>("releases-"+k)
                        val row=(group.getChildAt(1) as HorizontalScrollView).getChildAt(0) as ViewGroup
                        val first=row.getChildAt(0) as? ViewGroup ?:return false
                        return first.isShown && (first.getChildAt(0) as? ImageView)?.drawable!=null
                    }
                    val until=elapsed()+10000
                    while(elapsed()<until && !(hasCard("movie") && hasCard("series"))){
                        main.idleFor(20,TimeUnit.MILLISECONDS)
                        Thread.sleep(10)
                    }
                    check(hasCard("movie") && hasCard("series") && images()==layers){"Catalog rows failed or artwork changed"}
                    println("REPLAY New Movies + New Shows populated. Local layers unchanged.")
                }
            }finally{gate.countDown();release.countDown();ctl.pause().stop().destroy()}
        }finally{release.countDown();ProxySelector.setDefault(previous)}
    }
}
