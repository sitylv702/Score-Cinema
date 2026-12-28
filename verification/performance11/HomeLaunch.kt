@file:Suppress("DEPRECATION")

package com.niteowltv.ondemand

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.net.ConnectivityManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.niteowltv.player.MainActivity as Home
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
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger


/** Observe the framework's actual cancellation decision after every listener has run. */
@Implements(ViewTreeObserver::class)
class HomeDrawObserver {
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
 * Run in a fresh JVM per flavor and resolution. Reject all network requests.
 * Mirror the first allowed Home draw, then repeat after the same Activity
 * stops and restarts. No synthetic input or explicit layout request is sent.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",
    application=SignatureApplication::class,shadows=[HomeDrawObserver::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeLaunch {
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


    @Test fun coldThenReturn() {
        val mobile=System.getProperty("device")=="mobile"
        val uhd=java.lang.Boolean.getBoolean("uhd")
        val width=if(mobile)1296 else if(uhd)3840 else 1920
        val height=if(mobile)2808 else width*9/16
        val old=ProxySelector.getDefault()
        val failed=AtomicInteger()
        ProxySelector.setDefault(object:ProxySelector(){
            override fun select(uri:URI):MutableList<Proxy>{
                failed.incrementAndGet()
                if(Looper.myLooper()!=Looper.getMainLooper())Thread.sleep(30)
                throw UnknownHostException("Offline launch check")
            }
            override fun connectFailed(uri:URI,sa:SocketAddress,ioe:IOException){}
        })
        try {
            if(mobile)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
            else if(uhd)RuntimeEnvironment.setQualifiers("w960dp-h540dp-land-television-xxxhdpi")
            val app=RuntimeEnvironment.getApplication() as SignatureApplication
            val network=app.getSystemService(ConnectivityManager::class.java)!!
            check(!app.getDatabasePath("ondemand-niteowl.db").exists()){"Expected fresh app storage"}
            Shadows.shadowOf(network).apply{
                setActiveNetworkInfo(null)
                clearAllNetworks()
                setDefaultNetworkActive(false)
            }
            fun offline()=network.activeNetwork==null && network.activeNetworkInfo==null
            check(offline())
            org.robolectric.shadows.ShadowChoreographer.setPaused(true)
            org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofNanos(16_666_667))
            val main=Shadows.shadowOf(Looper.getMainLooper())
            var startAt=System.nanoTime()
            val ctl=Robolectric.buildActivity(Home::class.java).create()
            val home=ctl.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
            val banner=home.findViewWithTag<View>("home-masthead")
            val tiles=listOf("live","sports","multi","demand").map{home.findViewWithTag<ViewGroup>("card-"+it)}
            val views=tiles.map{it.getChildAt(0)}
            val labels=listOf("Live TV","Sports Center","MultiView Pro","On Demand")
            fun images()=listOf(bound(banner,"brand"),bound(banner,"ribbon"))+views.map{bound(it,"art")}
            fun rect(v:View)=Rect(0,0,v.width,v.height).apply{home.offsetDescendantRectToMyCoords(v,this)}
            var coldLayers=emptyList<Bitmap?>()
            var coldPixels=IntArray(0)
            var coldBounds=emptyList<Rect>()
            fun verify(stage:String,launch:()->Unit){
                var canceledCount=0
                var bitmap:Bitmap?=null
                var layers=emptyList<Bitmap?>()
                var areas=emptyList<Rect>()
                HomeDrawObserver.observe={observer,canceled->
                    if(home.isAttachedToWindow && home.viewTreeObserver===observer && bitmap==null){
                        if(canceled)check(++canceledCount<4000){"Runaway pre-draw loop"} else {
                            layers=images()
                            areas=(listOf(banner)+views).map{rect(it)}
                            val b=Bitmap.createBitmap(home.width,areas.maxOf{it.bottom},Bitmap.Config.ARGB_8888)
                            bitmap=b
                            home.draw(Canvas(b))
                            println("DRAW $stage $width wall_us="+(System.nanoTime()-startAt)/1000)
                        }
                    }
                }
                try{
                    launch()
                    val limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(15)
                    while(bitmap==null && System.nanoTime()<limit){
                        main.idleFor(20,TimeUnit.MILLISECONDS)
                        Thread.sleep(10)
                    }
                    val b=checkNotNull(bitmap){"No eligible $stage Home draw"}
                    val metrics=layers.map{it?.let{"${it.width}x${it.height}"}}
                    println("HOME $stage offline=${offline()} screen=${home.width}x${home.height} "+
                        "layers=$metrics canceled=$canceledCount networkBlocked=${failed.get()} label=${banner.contentDescription}")
                    check(offline() && home.width==width && home.height==height)
                    check(banner.contentDescription=="Score Cinema" && banner.width==home.width)
                    check(layers.size==6 && layers.all{it!=null}){"Missing $stage local artwork"}
                    check(layers[2]===layers[5]){"Atlas decoded more than once"}
                    check((views+banner).all{it.isAttachedToWindow && it.isShown && it.width>0 && it.height>0})
                    check(tiles.maxOf{it.width}-tiles.minOf{it.width}<=1)
                    check(tiles.map{it.contentDescription.toString()}==labels)
                    check(areas.all{it.left>=0 && it.top>=0 && it.right<=b.width && it.bottom<=b.height})
                    val path=System.getProperty("capture")?.let{File(it)}?:
                        File(System.getenv("D")?:"build","render/home/$width-$height.png")
                    val dest=if(stage=="cold")path else File(path.parentFile,"${path.nameWithoutExtension}-warm.png")
                    dest.parentFile?.mkdirs()
                    dest.outputStream().use{check(b.compress(Bitmap.CompressFormat.PNG,100,it))}
                    areas.forEachIndexed{i,r->inspect(b,r,if(i==0)"Masthead" else labels[i-1])}
                    val r=areas.first()
                    inspect(b,Rect(r.left,r.top,r.left+r.width()/6,r.bottom),"Ribbon-left")
                    inspect(b,Rect(r.right-r.width()/6,r.top,r.right,r.bottom),"Ribbon-right")
                    val pixels=IntArray(r.width()*r.height())
                    b.getPixels(pixels,0,r.width(),r.left,r.top,r.width(),r.height())
                    if(stage=="cold"){
                        coldPixels=pixels
                        coldLayers=layers
                        coldBounds=areas
                        // Compare the production binding to the decoded local file. Do this
                        // only after drawing, so the control cannot populate the Home cache.
                        val opt=BitmapFactory.Options().apply{inScaled=false;inSampleSize=if(width==1920)2 else 1}
                        val source=app.assets.open("masthead/platinum.webp").use{
                            requireNotNull(BitmapFactory.decodeStream(it,null,opt))
                        }
                        try{check(source.sameAs(layers.first()!!)){"Unexpected local Home logo"}}finally{source.recycle()}
                    }else{
                        check(layers==coldLayers && areas==coldBounds){"Logo or card bindings changed on restart"}
                        check(coldPixels.contentEquals(pixels)){"Masthead pixels changed on restart"}
                        println("RESTART six local bindings retained, same bounds, masthead pixels identical")
                    }
                }finally{
                    HomeDrawObserver.observe=null
                    bitmap?.recycle()
                }
            }
            try{
                verify("cold"){ctl.start().resume().visible()}
                ctl.pause().stop()
                startAt=System.nanoTime()
                verify("warm"){ctl.restart().start().resume().visible()}
            }finally{ctl.pause().stop().destroy()}
        }finally{ProxySelector.setDefault(old)}
    }
}
