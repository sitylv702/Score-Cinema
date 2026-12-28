@file:Suppress("DEPRECATION")

package com.niteowltv.ondemand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.ConnectivityManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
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
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import java.util.concurrent.ThreadPoolExecutor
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


/** Observe the framework's actual cancellation decision after every listener has run. */
@Implements(ViewTreeObserver::class)
class FirstFrameObserver {
    @RealObject private lateinit var original: ViewTreeObserver
    companion object { var observe: ((ViewTreeObserver, Boolean) -> Unit)? = null }

    @Implementation
    protected fun dispatchOnPreDraw(): Boolean {
        val canceled = Shadow.directlyOn<Boolean, ViewTreeObserver>(
            original, ViewTreeObserver::class.java, "dispatchOnPreDraw")
        observe?.invoke(original, canceled)
        return canceled
    }
}

/**
 * Fresh JVM per test. Scenarios: offline, race, instant. Use -Dbaseline=true
 * with race only to reproduce the M08.4.1 ordering failure on the prior build.
 * The test never sends input or asks the activity to perform a traversal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",
    application=SignatureApplication::class,shadows=[FirstFrameObserver::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstFrame {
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
        val scenario=System.getProperty("scenario") ?: "offline"
        require(scenario in listOf("offline","race","instant"))
        val offline=scenario=="offline"
        val race=scenario=="race"
        val pressure=java.lang.Boolean.getBoolean("pressure")
        require(!pressure || race)
        val baseline=java.lang.Boolean.getBoolean("baseline")
        require(!baseline || race)
        val mobile=System.getProperty("device")=="mobile"
        val gate=CountDownLatch(if(race)1 else 0)
        val timedOut=AtomicInteger()
        val delivered=ConcurrentHashMap.newKeySet<String>()
        val downloads=AtomicInteger()
        val blocked=AtomicInteger()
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
                    val result=answer(chain,feeds.getValue(type))
                    delivered.add(type)
                    result
                }.build()
                Engine::class.java.getDeclaredField("http").apply{isAccessible=true}.set(engine,fixture)
                val images=OkHttpClient.Builder().addInterceptor{chain->
                    // Model an immediate disk miss followed by an instant network image.
                    if(chain.request().cacheControl.onlyIfCached)
                        answer(chain,ByteArray(0)).newBuilder().code(504).build()
                    else answer(chain,picture).also{downloads.incrementAndGet()}
                }.build()
                SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}.set(SharedArt,images)
            }
            // Pace the virtual display. With automatic vsync, visible() drains
            // an unbounded number of same-tick frames before the test can release its latch.
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofNanos(16_666_667))
            val main=Shadows.shadowOf(Looper.getMainLooper())
            val ctl=Robolectric.buildActivity(Home::class.java)
            val worker=if(race){
                val cls=Class.forName("com.niteowltv.player.LocalHomeImage")
                val pool=cls.getDeclaredField("worker").apply{isAccessible=true}.get(null) as ThreadPoolExecutor
                val entered=CountDownLatch(pool.maximumPoolSize)
                repeat(pool.maximumPoolSize){
                    pool.execute{
                        entered.countDown()
                        if(!gate.await(60,TimeUnit.SECONDS))timedOut.incrementAndGet()
                    }
                }
                check(entered.await(5,TimeUnit.SECONDS)){"Could not hold all local decoder threads"}
                pool
            }else null
            ctl.create()
            var capture:Bitmap?=null
            try{
                val home=ctl.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
                val banner=home.findViewWithTag<View>("home-masthead")
                val tiles=listOf("live","sports","multi","demand").map{home.findViewWithTag<ViewGroup>("card-"+it)}
                val views=tiles.map{it.getChildAt(0)}
                fun images()=listOf(bound(banner,"brand"),bound(banner,"ribbon"))+views.map{bound(it,"art")}
                fun rect(v:View)=Rect(0,0,v.width,v.height).apply{home.offsetDescendantRectToMyCoords(v,this)}
                fun hasCard(type:String):Boolean {
                    val group=home.findViewWithTag<ViewGroup>("releases-"+type)
                    val row=(group.getChildAt(1) as HorizontalScrollView).getChildAt(0) as ViewGroup
                    val first=row.getChildAt(0) as? ViewGroup ?:return false
                    return first.isShown && (first.getChildAt(0) as? ImageView)?.drawable!=null
                }
                fun cards()=listOf(hasCard("movie"),hasCard("series"))
                var attempts=0
                var accepted=0
                var rejected=0
                var premature=0
                var firstCards=emptyList<Boolean>()
                var firstLayers=emptyList<Bitmap?>()
                var boxes=emptyList<Rect>()
                FirstFrameObserver.observe={observer,canceled->
                    if(home.isAttachedToWindow && home.viewTreeObserver===observer){
                        check(++attempts<4000){"Runaway pre-draw loop"}
                        if(canceled)rejected++ else {
                            accepted++
                            val layers=images()
                            if(layers.any{it==null})premature++
                            if(accepted==1){
                                // Mirror the first eligible native traversal into a software
                                // canvas. Never skip a blank frame while waiting for artwork.
                                firstLayers=layers
                                firstCards=cards()
                                boxes=(listOf(banner)+views).map{rect(it)}
                                val b=Bitmap.createBitmap(home.width,boxes.maxOf{it.bottom},Bitmap.Config.ARGB_8888)
                                capture=b
                                home.draw(Canvas(b))
                            }
                        }
                    }
                }
                fun until(condition:()->Boolean){
                    val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15)
                    while(!condition() && System.nanoTime()<deadline){
                        main.idleFor(20,TimeUnit.MILLISECONDS)
                        Thread.sleep(10)
                    }
                }
                ctl.start().resume().visible()
                if(race){
                    val pool=checkNotNull(worker)
                    if(pressure){
                        val level=android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                        app.onTrimMemory(level)
                        ctl.get().onTrimMemory(level)
                        val parent=home.parent as ViewGroup
                        parent.removeView(home)
                        parent.addView(home)
                        check(home.isAttachedToWindow)
                        val cls=Class.forName("com.niteowltv.player.PlaybackBudget")
                        check(cls.getDeclaredMethod("busy").invoke(cls.getDeclaredField("INSTANCE").get(null))==true)
                        println("PRESSURE critical trim and temporary detach with memory guard active")
                    }
                    until {
                        delivered.containsAll(listOf("movie","series")) && downloads.get()>=2 &&
                            (if(baseline)cards().all{it} else rejected>0)
                    }
                    println("RACE heldThreads=${pool.maximumPoolSize} queued=${pool.queue.size} " +
                        "feeds=$delivered imageResponses=${downloads.get()} rows=${cards()} " +
                        "canceled=$rejected allowed=$accepted premature=$premature")
                    check(gate.count==1L && timedOut.get()==0 && images().all{it==null})
                    check(delivered.containsAll(listOf("movie","series")) && downloads.get()>=2){
                        "Catalog requests or remote images were blocked on local decoding"
                    }
                    if(baseline) {
                        check(premature>0 && cards().all{it}){"M08.4.1 race was not reproduced"}
                        println("BASELINE Both remote rows populated while all local bindings remained empty.")
                        return
                    }
                    check(pool.queue.size==5){"Expected five distinct local resources"}
                    check(accepted==0 && rejected>0 && cards().none{it}){
                        "A Home frame or a catalog card was published ahead of the branding"
                    }
                    gate.countDown()
                }
                until { capture!=null && (offline || cards().all{it}) }
                val metrics=firstLayers.map{it?.let{"${it.width}x${it.height}"}}
                println("FIRST scenario=$scenario screen=${home.width}x${home.height} layers=$metrics " +
                    "traversals=$attempts canceled=$rejected allowed=$accepted premature=$premature " +
                    "firstRows=$firstCards finalRows=${cards()} networkBlocked=${blocked.get()}")
                val image=checkNotNull(capture){"No eligible Home frame"}
                check(premature==0 && firstLayers.size==6 && firstLayers.all{it!=null}){"First frame missed local art"}
                check(firstCards.none{it}){"Release cards were published before the first branded frame"}
                check((views+banner).all{it.isAttachedToWindow && it.isShown && it.width>0 && it.height>0})
                check(firstLayers[2]===firstLayers[5] && images()==firstLayers)
                check(banner.width==home.width)
                check(tiles.maxOf{it.width}-tiles.minOf{it.width}<=1)
                check(tiles.map{it.contentDescription.toString()}==listOf("Live TV","Sports Center","MultiView Pro","On Demand"))
                if(!mobile && home.width==1920)
                    check(metrics==listOf("1512x240","1920x192","2172x724","768x512","768x512","2172x724"))
                if(!mobile && home.width==3840)check(firstLayers[1]!!.width==3840 && firstLayers[0]!!.width==3024)
                if(offline)check(network.activeNetwork==null && network.activeNetworkInfo==null && cards().none{it})
                else check(cards().all{it}){"Catalog rows did not populate after the first branded frame"}
                check(boxes.all{it.left>=0 && it.top>=0 && it.right<=image.width && it.bottom<=image.height})
                System.getProperty("capture")?.let{path->File(path).outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}}
                boxes.forEachIndexed{i,area->inspect(image,area,if(i==0)"Masthead" else tiles[i-1].contentDescription.toString())}
                val b=boxes.first()
                inspect(image,Rect(b.left,b.top,b.left+b.width()/6,b.bottom),"Ribbon-left")
                inspect(image,Rect(b.right-b.width()/6,b.top,b.right,b.bottom),"Ribbon-right")
            }finally{
                FirstFrameObserver.observe=null
                gate.countDown()
                capture?.recycle()
                ctl.pause().stop().destroy()
            }
        }finally{
            gate.countDown()
            ProxySelector.setDefault(previous)
        }
    }
}
