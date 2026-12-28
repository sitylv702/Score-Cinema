package com.niteowltv.ondemand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.*
import android.widget.*
import com.niteowltv.player.LiveVisibility
import com.niteowltv.player.SharedArt
import com.niteowltv.player.MainActivity as HomeActivity
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

/** Exercise the integrated Application, Activity, transport guard, catalog parser and real views.
 * Only the HTTP response bytes and the test database's in-memory key are supplied by the test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=SignatureApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EliteHomeConnectionTest{
    @Test fun resumedEliteHomePopulatesBothShelves(){
        val path=System.getenv("NITEOWL_M06_CAPTURE")
        org.junit.Assume.assumeTrue(!path.isNullOrEmpty())
        val folder=File(path!!)
        val tv=BuildConfig.TELEVISION
        val w=if(tv)1920 else 824
        val h=if(tv)1080 else 1784
        RuntimeEnvironment.setQualifiers(if(tv)"w960dp-h540dp-land-xhdpi" else "w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication() as SignatureApplication
        app.getSharedPreferences("interface-style",0).edit().putBoolean("signature",true).putBoolean("elite",true).commit()
        android.os.SystemClock.setCurrentTimeMillis(ReleaseDates.dayAt("2026-12-20",10))
        // AndroidKeyStore requires a device. The fixture SQLite file has no account data.
        val testKey=KeyGenerator.getInstance("AES").apply{init(128)}.generateKey()
        Store::class.java.getDeclaredField("secret\$delegate").apply{isAccessible=true}.set(app.store,lazyOf(testKey))
        val engine=Engine.get(app)
        val bodies=mutableMapOf<String,File>()
        val images=mutableMapOf<String,File>()
        val titles=mutableMapOf<String,Set<String>>()
        for(type in listOf("movie","series")){
            val names=mutableSetOf<String>()
            for((slug,tail) in listOf("nfx" to "","amp" to "-amp","dnp" to "-dnp")){
                val file=File(folder,type+tail+".json")
                bodies["/catalog/$type/$slug.json"]=file
                for(item in arrayObjects(JSONObject(file.readText()).getJSONArray("metas"))){
                    val art=File(folder,item.getString("id")+".jpg")
                    if(art.isFile){
                        images[item.optString("poster")]=art
                        names+=item.optString("name")
                    }
                }
            }
            titles[type]=names
        }
        bodies["/manifest.json"]=File(folder,"manifest.json")
        val requests=CopyOnWriteArrayList<String>()
        fun reply(r:Request,f:File?)=Response.Builder().request(r).protocol(Protocol.HTTP_1_1)
            .code(if(f!=null)200 else 404).message("Captured response")
            .body((f?.readBytes()?:byteArrayOf()).toResponseBody()).build()
        // Append after the production interceptor, so a Home/Live TV policy regression blocks the test.
        val captured=engine.http.newBuilder().addInterceptor{chain->
            val req=chain.request()
            val endpoint=bodies.keys.firstOrNull{req.url.encodedPath.endsWith(it)}?:"unknown"
            requests+=endpoint
            reply(req,bodies[endpoint])
        }.build()
        Engine::class.java.getDeclaredField("http").apply{isAccessible=true}.set(engine,captured)
        val client=SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}
        val previous=client.get(SharedArt)
        client.set(SharedArt,OkHttpClient.Builder().addInterceptor{chain->
            val req=chain.request()
            reply(req,if(req.cacheControl.onlyIfCached)null else images[req.url.toString()])
        }.build())
        val controller=Robolectric.buildActivity(HomeActivity::class.java).create().start().resume().visible()
        try{
            val a=controller.get()
            val home=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            assertEquals("elite-home",home.tag)
            assertTrue(LiveVisibility.active);assertTrue(LiveVisibility.eliteHomeOnly)
            assertFalse(NexusMasterGate.isOperational(app))
            assertTrue(runCatching{engine.getText("https://example.invalid/blocked")}.isFailure)
            assertTrue(requests.isEmpty())
            val scroll=home.findViewWithTag<ScrollView>("elite-feed")
            val history=home.findViewWithTag<ViewGroup>("watch-rail")
            val main=Shadows.shadowOf(Looper.getMainLooper())
            fun layout(){
                home.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
                home.layout(0,0,w,h);home.viewTreeObserver.dispatchOnPreDraw()
            }
            fun row(type:String):LinearLayout{
                val panel=home.findViewWithTag<ViewGroup>("releases-$type")
                return (panel.getChildAt(1) as HorizontalScrollView).getChildAt(0) as LinearLayout
            }
            val movies=row("movie");val series=row("series")
            fun tick(){main.idleFor(40,TimeUnit.MILLISECONDS);layout();Thread.sleep(12)}
            layout()
            val waitForSetup=System.nanoTime()+TimeUnit.SECONDS.toNanos(4)
            while(home.javaClass.getMethod("getViewer").invoke(home)==null && System.nanoTime()<waitForSetup)tick()
            val viewer=app.homeViewer()
            assertNotNull(viewer)
            scroll.scrollTo(0,scroll.getChildAt(0).height)
            assertTrue(history.getChildAt(0).requestFocusFromTouch())
            fun down(){
                assertTrue(home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN)))
                home.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_DOWN))
            }
            down()
            val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12)
            while((movies.childCount<6 || series.childCount<6) && System.nanoTime()<until)tick()
            repeat(8){tick()}
            println("M07-Home received="+requests.joinToString()+" movies="+movies.childCount+" series="+series.childCount)
            assertTrue(requests.isNotEmpty() && requests.size==requests.distinct().size && "unknown" !in requests)
            assertTrue(movies.hasFocus())
            fun capture(where:String){
                val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                home.draw(Canvas(bitmap))
                val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
                File(dir,"Home-$where.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
                bitmap.recycle()
            }
            capture("Movies")
            down();repeat(12){tick()};assertTrue(series.hasFocus());capture("Shows")
            for(type in listOf("movie","series")){
                val strip=row(type)
                assertTrue(strip.childCount>=6)
                val names=(0 until strip.childCount).map{
                    val tile=strip.getChildAt(it) as LinearLayout
                    assertNotNull((tile.getChildAt(0) as ImageView).drawable)
                    val name=tile.contentDescription.toString()
                    assertEquals(name,(tile.getChildAt(1) as TextView).text)
                    assertTrue(name in titles.getValue(type))
                    name
                }
                println("M07-visible $type "+names.joinToString(" | "))
                val scroller=strip.parent as HorizontalScrollView
                scroller.scrollTo(strip.width,0);assertTrue(scroller.scrollX>0)
                scroller.scrollTo(0,0)
                val listed=app.releases(viewer!!,type)
                assertTrue(listed.size>=strip.childCount)
                assertTrue(listed.all{it.profile==viewer})
                println("M07-parsed $type rows="+listed.size+" TMDB identifiers="+listed.count{JSONObject(it.entry).optInt("tmdb")>0})
            }
            assertEquals(requests.distinct().size,requests.size)
            assertTrue(app.releases("other-profile","movie").isEmpty())
            assertFalse(NexusMasterGate.isOnDemandVisible())
            engine.playing=true
            assertTrue(app.releases(viewer!!,"series").isEmpty())
            engine.playing=false
            assertFalse(NexusMasterGate.isOperational(app))
        }finally{
            controller.pause().stop().destroy()
            client.set(SharedArt,previous)
            assertFalse(LiveVisibility.eliteHomeOnly)
        }
    }
}
