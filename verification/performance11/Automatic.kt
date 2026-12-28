package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import android.view.*
import android.graphics.Bitmap
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.niteowltv.ondemand.SignatureApplication
import com.niteowltv.ondemand.Store
import okhttp3.*
import okhttp3.mockwebserver.*
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.coroutines.*
import org.json.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.security.*
import java.util.concurrent.TimeUnit

/** Exercise the production activities. All network responses and keys are synthetic. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",application=SignatureApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Automatic{
    fun tick(){Shadows.shadowOf(Looper.getMainLooper()).idleFor(32,TimeUnit.MILLISECONDS);Thread.sleep(10)}
    fun waitFor(label:String,f:()->Boolean){
        val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(50)
        while(!f() && System.nanoTime()<end)tick()
        check(f()){label}
    }
    @Test fun offlineRestore(){
        if(System.getProperty("device")=="mobile")RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        val app=RuntimeEnvironment.getApplication() as SignatureApplication
        val provider=object:Provider("Fixture",1.0,"Fixture"){init{put("KeyStore.AndroidKeyStore",TestKeys::class.java.name)}}
        Security.insertProviderAt(provider,1)
        val art=SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}
        val before=art.get(null)
        val original=java.net.ProxySelector.getDefault()
        try{
            // All real network requests are blocked. Only loopback is used to seed disk.
            java.net.ProxySelector.setDefault(object:java.net.ProxySelector(){
                override fun select(uri:java.net.URI):MutableList<java.net.Proxy>{
                    if(uri.host=="127.0.0.1" || uri.host=="localhost")return mutableListOf(java.net.Proxy.NO_PROXY)
                    throw java.net.UnknownHostException("Offline fixture")
                }
                override fun connectFailed(uri:java.net.URI,sa:java.net.SocketAddress,ioe:java.io.IOException){}
            })
            val poster=java.io.ByteArrayOutputStream().apply{
                val b=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
                b.eraseColor(0xff445555.toInt());b.compress(Bitmap.CompressFormat.PNG,100,this);b.recycle()
            }.toByteArray()
            val seen=java.util.concurrent.atomic.AtomicInteger()
            art.set(null,OkHttpClient.Builder().addInterceptor{chain->
                val req=chain.request()
                check(req.cacheControl.onlyIfCached)
                seen.incrementAndGet()
                Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("cached").body(poster.toResponseBody()).build()
            }.build())
            val db=app.store;check(db.profiles.active()=="primary")
            val arr=JSONArray()
            repeat(3){
                val id="tt220000$it";val key="movie|$id"
                arr.put(key)
                db.write("ui","progress:"+key,JSONObject().put("type","movie").put("id",id)
                    .put("position",125000).put("duration",901000).put("at",200-it).put("name","Resume $it").toString())
            }
            db.write("ui","progressIndex",arr.toString())
            for(type in listOf("movie","series")){
                val items=JSONArray()
                repeat(14){i->items.put(JSONObject().put("id","tt${8000000+i}").put("name","Test $type $i")
                        .put("owner","cinema").put("type",type).put("availability","Cinemeta top")
                        .put("imdbRating",7).put("releaseDate",Store.day()))}
                val key=MessageDigest.getInstance("SHA-256").digest("primary|$type".toByteArray()).joinToString(""){"%02x".format(it)}
                db.write("cache:home-release-v1",key,JSONObject().put("revision",db.catalogRevision()).put("items",items).toString())
            }
            val src=MockWebServer().use{server->
                server.enqueue(MockResponse().setBody("#EXTM3U\n"+(1..600).joinToString("\n"){"#EXTINF:-1,Channel $it\nhttp://127.0.0.1/$it.ts"}))
                server.start()
                val src=Source(server.url("/saved").toString())
                Vault(app).put(listOf(src))
                PlaylistCache.write(app,src,Feeds.openLineup(src,true))
                src
            }
            fun reset(obj:Any,name:String){obj.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(null,null)}
            reset(Feeds,"cached");reset(PlaylistCache,"loaded");reset(Vault(app),"decoded");CatalogIndexes.trim()
            check(Feeds.lastKnown(src)==null)
            val t=System.nanoTime()
            val ctl=Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
            try{
                val a=ctl.get()
                val home=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
                fun count(type:String):Int{
                    val group=home.findViewWithTag<ViewGroup>("releases-"+type)
                    val row=(group.getChildAt(1) as ViewGroup).getChildAt(0) as ViewGroup
                    if(group.visibility!=View.VISIBLE)return 0
                    return (0 until row.childCount).count{((row.getChildAt(it) as ViewGroup).getChildAt(0) as ImageView).drawable!=null}
                }
                val rail=home.findViewWithTag<RecyclerView>("watch-rail")
                waitFor("poster rows and history"){count("movie")>0 && count("series")>0 && rail.adapter?.itemCount==3}
                val elapsed=(System.nanoTime()-t)/1000000
                val guide=a.javaClass.getDeclaredField("guideFeed").run{isAccessible=true;get(a) as kotlinx.coroutines.flow.StateFlow<*>}
                val feed=(guide.value as? HomeGuide)?.stations.orEmpty()
                println("AUTO home_ms=$elapsed cacheChannels=${feed.size} history=${rail.adapter?.itemCount} movie=${count("movie")} series=${count("series")} artReads=${seen.get()}")
                if(java.lang.Boolean.getBoolean("after"))check(feed.size==600)
            }finally{ctl.pause().stop().destroy()}
            fun attached(a:PlayerActivity)=a.javaClass.getDeclaredMethod("getElitePreview").run{isAccessible=true;invoke(a)!=null}
            val day=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java)
                .putExtra("mode","sports").putExtra("elite-day",true)).create().start().resume().visible()
            try{
                waitFor("Game Day offline"){day.get().lineup.channels.size==600}
                println("AUTO scoreboard=${day.get().lineup.channels.size} mode=${day.get().mode} preview=${attached(day.get())}")
                check(attached(day.get()))
            }finally{day.pause().stop().destroy()}
            check(db.read("ui","progressIndex")!!.second==arr.toString())
            check(app.homeTitles().size==3)
        }finally{Security.removeProvider("Fixture");art.set(null,before);java.net.ProxySelector.setDefault(original)}
    }
}
