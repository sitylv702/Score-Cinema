package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import com.niteowltv.ondemand.SignatureApplication
import java.security.Provider
import java.security.Security
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

/** Do not guess which finishes first from elapsed time. Hold the refresh open until
 * the consumer actually publishes the cached list, then check that it replaces it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",application=SignatureApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HeldResponse {
    private fun awaitReady(label:String,f:()->Boolean) {
        val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(40)
        while(!f() && System.nanoTime()<until) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(12,TimeUnit.MILLISECONDS)
            Thread.sleep(6)
        }
        check(f()){label}
    }
    @Test fun cacheBeforeResponse() {
        if(System.getProperty("device")=="mobile")RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        val app=RuntimeEnvironment.getApplication() as SignatureApplication
        val provider=object:Provider("Fixture",1.0,"Fixture"){init{put("KeyStore.AndroidKeyStore",TestKeys::class.java.name)}}
        Security.insertProviderAt(provider,1)
        try {
            MockWebServer().use{server->
                val release=CountDownLatch(1)
                val n=AtomicInteger(0)
                fun playlist(count:Int)="#EXTM3U\n"+(1..count).joinToString("\n"){"#EXTINF:-1,Channel $it\nhttp://127.0.0.1/$it.ts"}
                server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request:RecordedRequest):MockResponse {
                        if(n.incrementAndGet()==1)return MockResponse().setBody(playlist(600))
                        if(!release.await(80,TimeUnit.SECONDS))return MockResponse().setResponseCode(504)
                        return MockResponse().setBody(playlist(710))
                    }
                }
                server.start()
                val source=Source(server.url("/held").toString())
                Vault(app).put(listOf(source))
                PlaylistCache.write(app,source,Feeds.openLineup(source,true))
                fun clear(o:Any,k:String){o.javaClass.getDeclaredField(k).apply{isAccessible=true}.set(null,null)}
                clear(Feeds,"cached");clear(PlaylistCache,"loaded")
                val home=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
                var published=0
                home.launch{HomeEvents(app).watchGuide{published=it?.stations?.size?:0}}
                try {
                    val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java)
                        .putExtra("mode","live")).create().start().resume().visible()
                    try {
                        val live=ctrl.get()
                        awaitReady("offline data") { published==600 && live.lineup.channels.size==600 && n.get()>=2 }
                        check(release.count==1L && n.get()==2)
                        check(PlaylistCache.read(app,source)?.channels?.size==600)
                        release.countDown()
                        awaitReady("new data") {published==710 && live.lineup.channels.size==710}
                        awaitReady("new disk snapshot"){PlaylistCache.read(app,source)?.channels?.size==710}
                        check(n.get()==2 && live.mode=="live")
                        println("HELD old=600 updated=710 home=true live=true persisted=true refreshes=1 input=0")
                    }finally{ctrl.pause().stop().destroy()}
                }finally{release.countDown();home.cancel()}
            }
        }finally{Security.removeProvider("Fixture")}
    }
}
