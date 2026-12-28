package com.niteowltv.player

import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class ReleaseCacheTest {
    @Test fun progressiveM3uAndOverlappingRefreshUseOneRequest()=runBlocking {
        MockWebServer().use{server->
            val page=mutableListOf<Lineup>()
            val body=(1..2400).joinToString("\n",prefix="#EXTM3U\n"){"#EXTINF:-1,Fixture "+it+"\n"+it+".ts"}
            server.enqueue(MockResponse().setBody(body).setBodyDelay(250,java.util.concurrent.TimeUnit.MILLISECONDS))
            server.start()
            val source=Source(server.url("/playlist").toString())
            val first=async(Dispatchers.IO){Feeds.openLineup(source,true){page+=it}}
            withContext(Dispatchers.IO){assertNotNull(server.takeRequest(3,java.util.concurrent.TimeUnit.SECONDS))}
            val second=async(Dispatchers.IO){Feeds.openLineup(source,true)}
            val complete=first.await()
            assertSame(complete,second.await());assertEquals(1,server.requestCount)
            assertEquals(512,page.single().channels.size);assertEquals(2400,complete.channels.size)
            assertEquals(complete.channels.take(512).map{it.key},page.single().channels.map{it.key})
            assertSame(complete,Feeds.warm(source))
        }
    }
    @Test fun concurrentScoreboardReadersShareDownloads()=runBlocking{
        val root=Files.createTempDirectory("sports-shared").toFile()
        try{
            val counts=ConcurrentHashMap<String,AtomicInteger>()
            val transport:suspend(String)->String={url->
                counts.computeIfAbsent(url){AtomicInteger()}.incrementAndGet();delay(3);"""{"events":[]}"""
            }
            val a=ScheduleStore(root,transport);val b=ScheduleStore(root,transport)
            val now=System.currentTimeMillis()
            // Explicitly prioritize this test slate. Idle prefetch can be deferred under heap pressure.
            val priority=Scoreboards.feeds.keys
            awaitAll(async{a.load(now,priority){}},async{b.load(now,priority){}})
            assertEquals(Scoreboards.feeds.size*2,counts.size)
            assertTrue(counts.values.all{it.get()==1})
        }finally{root.deleteRecursively()}
    }
    @Test fun canonicalUrisAndLastM3uFieldsArePreserved(){
        MockWebServer().use{server->
            server.start()
            val base=server.url("/dir/list.m3u")
            val links=listOf("https://example.invalid/live/1.ts","https://example.invalid/live/2.ts",
                "https://example.invalid/live/.", "https://example.invalid/live/..","https://example.invalid/live/x y.ts",
                "../relative","https://example.invalid/live/a%20b.ts","https://EXAMPLE.invalid/live/X","//cdn.example.invalid/item",
                "https://example.invalid/live/query.ts?x=1#frag")
            server.enqueue(MockResponse().setBody(links.joinToString("\n",prefix="#EXTM3U\n"){
                "#EXTINF:-1 group-title=\"Old\" group-title=\"New\" tvg-name=\"Guide Name\",\n"+it}))
            val lineup=Feeds.lineup(Source(base.toString()))
            assertEquals(links.map{base.resolve(it).toString()},lineup.channels.map{it.url})
            assertTrue(lineup.channels.all{it.name=="Guide Name" && it.group=="New"})
        }
    }
    @Test fun cachedEpgIncludesStillUsableListingsAfterNetworkFailure(){
        val root=Files.createTempDirectory("offline-guide").toFile()
        try{
            val now=System.currentTimeMillis()
            val cache=GuideCache(root,"fixture")
            val snap=GuideCache.Snapshot(now,mapOf("one" to listOf(Show(now,now+4*GuideCache.DAY,"Game","Sports"))))
            cache.write(snap)
            assertEquals(snap,cache.read(now+2*GuideCache.DAY))
            assertNull(cache.read(now+5*GuideCache.DAY))
        }finally{root.deleteRecursively()}
    }
    @Test fun replacingGuideOrPlaylistInvalidatesBroadcastCache(){
        val row=Station("ESPN","Sports","id","https://example.invalid/s")
        val list=listOf(row);val now=System.currentTimeMillis()
        val guide=mapOf(row.key to listOf(Show(now,now+3600000,"Patriots at Bills","NFL")))
        val first=GameBroadcasts.candidates(list,guide,now)
        assertEquals(1,first.size);assertSame(first,GameBroadcasts.candidates(list,guide,now))
        assertTrue(GameBroadcasts.candidates(list,emptyMap(),now).isEmpty())
        assertTrue(GameBroadcasts.candidates(emptyList(),guide,now).isEmpty())
    }
}
