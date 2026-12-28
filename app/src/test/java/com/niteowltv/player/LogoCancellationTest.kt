package com.niteowltv.player

import android.os.Looper
import android.widget.ImageView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class LogoCancellationTest {
    @Test fun sharedDiskCacheExcludesSignedUrlsAndPrivateRedirects(){
        val server=MockWebServer()
        server.dispatcher=object:okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request:okhttp3.mockwebserver.RecordedRequest):MockResponse {
                if(request.path=="/redirect") return MockResponse().setResponseCode(301)
                    .setHeader("Location","/picture?access_token=private-fixture")
                    .setHeader("Cache-Control","public, max-age=3600")
                return MockResponse().setBody("logo").setHeader("Cache-Control","public, max-age=3600")
            }
        }
        server.start()
        val dir=java.nio.file.Files.createTempDirectory("station-logo-cache").toFile()
        val cache=okhttp3.Cache(dir,1024*1024)
        val client=OkHttpClient.Builder().cache(cache).addNetworkInterceptor(LogoCachePolicy).build()
        try {
            fun twice(path:String){repeat(2){
                client.newCall(okhttp3.Request.Builder().url(server.url(path)).build()).execute().use{
                    assertEquals("logo",it.body?.string())
                }
            }}
            twice("/logo.png?width=250")
            assertEquals(1,server.requestCount)
            twice("/picture?token=private-fixture")
            twice("/live/private-fixture/pw/logo")
            twice("/redirect")
            assertEquals(9,server.requestCount)
            cache.flush()
            assertEquals(listOf(server.url("/logo.png?width=250").toString()),cache.urls().asSequence().toList())
            assertFalse(dir.listFiles().orEmpty().any{it.isFile && it.readText().contains("private-fixture")})
        } finally {
            cache.close()
            dir.deleteRecursively()
            server.shutdown()
        }
    }

    @Test fun aSlowSharedRequestClosesWhenItsLastViewLeaves() {
        val server=MockWebServer()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val canceled=CountDownLatch(1)
        val client=OkHttpClient.Builder().eventListener(object: EventListener() {
            override fun canceled(call:Call) { canceled.countDown() }
        }).build()
        try {
            val loader=LogoLoader(scope,client)
            val first=ImageView(RuntimeEnvironment.getApplication())
            val second=ImageView(RuntimeEnvironment.getApplication())
            val url=server.url("/delayed-logo").toString()
            loader.bind(first,url)
            loader.bind(second,url)
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(server.takeRequest(5,TimeUnit.SECONDS))
            loader.bind(first,"")
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1,canceled.count)
            val start=System.nanoTime()
            loader.bind(second,"")
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Last view must cancel the HTTP call",canceled.await(3,TimeUnit.SECONDS))
            assertEquals(1,server.requestCount)
            println("Artwork cancellation: 2 observers, 1 HTTP request, last detach to OkHttp cancellation ms="+(System.nanoTime()-start)/1e6)
        } finally {
            scope.cancel()
            client.dispatcher.cancelAll()
            server.shutdown()
        }
    }
}
