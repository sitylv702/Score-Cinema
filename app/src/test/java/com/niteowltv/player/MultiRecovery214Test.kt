package com.niteowltv.player

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class MultiRecovery214Test {
    @Test fun missingSegmentReloadsLiveEdgeOnceAndBackoffIsPerPane(){
        val broken=MultiRouteRecovery()
        val healthy=MultiRouteRecovery()
        assertTrue(broken.retryLiveEdge("old.ts"))
        assertFalse(broken.retryLiveEdge("next.ts"))
        val observed=List(8){broken.delayMs(false)}
        assertEquals(listOf(1000L,2000L,4000L,30_000L,120_000L,300_000L,300_000L,300_000L),observed)
        assertEquals(1000L,healthy.delayMs(false))
        val now=10_000L
        broken.reject("missing",404,now)
        broken.reject("gone",410,now)
        assertFalse(broken.eligible("missing",now+899_999))
        assertTrue(broken.eligible("missing",now+900_000))
        assertFalse(broken.eligible("gone",now+9_000_000))
        assertTrue(healthy.eligible("missing",now))
        assertTrue(broken.eligible("new",now))
        broken.stable()
        assertTrue(broken.retryLiveEdge("later.ts"))
    }

    @Test fun extensionlessVariantAndFragmentUseTheirMedia3ResourceTypes(){
        val entry="https://fixture.invalid/root.m3u8"
        fun segment(type:Int):Boolean{
            val spec=androidx.media3.datasource.DataSpec(android.net.Uri.parse("https://fixture.invalid/content?id=123"))
            val failure=androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(404,"Missing",null,emptyMap(),spec,byteArrayOf())
            val info=androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo(
                androidx.media3.exoplayer.source.LoadEventInfo(1,spec,10),
                androidx.media3.exoplayer.source.MediaLoadData(type),failure,1)
            assertEquals(androidx.media3.common.C.TIME_UNSET,MultiStreamErrors().getRetryDelayMsFor(info))
            return MultiStreamErrors.hlsSegment(failure,entry,true)
        }
        assertFalse(segment(androidx.media3.common.C.DATA_TYPE_MANIFEST))
        assertTrue(segment(androidx.media3.common.C.DATA_TYPE_MEDIA))
    }

    @Test fun providerRetryAfterIsRespected(){
        val policy=MultiRouteRecovery()
        val delay=MultiStreamErrors.retryAfterMs(mapOf("retry-after" to listOf("120")),0)
        assertEquals(120_000L,policy.delayMs(false,delay))
        assertEquals(60_000L,MultiStreamErrors.retryAfterMs(mapOf("Retry-After" to listOf("Thu, 01 Jan 1970 00:01:00 GMT")),0))
    }

    @Test fun rotatedAuthorizedUrlResolvedOnceAfter404AndRelativeUrlsUseRedirectDirectory()=runBlocking {
        val server=MockWebServer()
        val refreshes=AtomicInteger()
        var rotated=false
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(request:RecordedRequest):MockResponse=when(request.path){
                "/playlist"->MockResponse().setResponseCode(302).setHeader("Location","/subscription/list.m3u")
                "/subscription/list.m3u"->{
                    refreshes.incrementAndGet()
                    val token=if(rotated)"fresh" else "old"
                    MockResponse().setBody("#EXTM3U\n#EXTINF:-1 tvg-id=\"x\" group-title=\"Sports\",Example\nch/stream.m3u8?token=$token")
                }
                "/subscription/ch/stream.m3u8?token=old"->MockResponse().setResponseCode(404)
                "/subscription/ch/stream.m3u8?token=fresh"->MockResponse().setBody("live")
                else->MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val source=Source(server.url("/playlist").toString())
            val old=Feeds.openLineup(source,true).channels.single()
            assertEquals(server.url("/subscription/ch/stream.m3u8?token=old").toString(),old.url)
            assertTrue(runCatching{Feeds.read(old.url){it.read()}}.exceptionOrNull()?.message=="HTTP 404")
            rotated=true
            val catalog=MultiRouteCatalog()
            val replacements=(1..12).map{
                async(kotlinx.coroutines.Dispatchers.IO){
                    val feed=catalog.read(source){Feeds.openLineup(source,true)}!!
                    MultiRouteRecovery.equivalent(old,feed.channels)!!
                }
            }.awaitAll()
            assertEquals(2,refreshes.get())
            assertEquals(1,replacements.distinct().size)
            assertEquals("live",Feeds.read(replacements.first().url){it.bufferedReader().readText()})
            assertNull(MultiRouteRecovery.equivalent(old,listOf(replacements.first(),replacements.first().copy(url="ambiguous"))))
            println("Route fixture: old URL HTTP 404, rotated URL HTTP 200; 12 recoveries shared 1 metadata refresh")
        }finally{server.shutdown()}
    }

    @Test fun simultaneousRestoreQueuesAllAssignmentsAndReleasesEveryReservationOnStop(){
        val activity=org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=activity.get()
        val server=MockWebServer()
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(request:RecordedRequest)=MockResponse()
                .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.NO_RESPONSE)
        }
        server.start()
        val source=Source(server.url("/list").toString())
        try{
            host.sources=listOf(source)
            host.layoutCount=12
            host.multi()
            val channels=(0 until 12).map{Station("Station $it","Sport","$it",server.url("/$it.m3u8").toString())}
            channels.forEachIndexed{slot,station->host.attach(slot,station,followFocus=false)}
            assertEquals(channels.map{it.key},host.currentSlots())
            assertEquals(2,host.tiles.size)
            assertEquals(2,Connections.count(source.reservationKey()))
            host.attach(11,channels[6],false)
            assertEquals(channels[11],host.assigned[11])
            // The ten queued assignments never acquire a provider reservation.
            host.endMulti()
            assertEquals(0,Connections.count(source.reservationKey()))
            assertTrue(host.tiles.isEmpty())
            println("Slow-start fixture: 12 assigned / 2 simultaneously preparing / 0 reservations after close")
        }finally{activity.pause().stop().destroy();server.shutdown()}
    }

    @Test fun hlsOnlyAccountUsesAdvertisedExtensionAndEscapesCredentials(){
        val server=MockWebServer()
        server.start()
        try{
            server.enqueue(MockResponse().setBody("""{"user_info":{"auth":1,"allowed_output_formats":["m3u8"]}}"""))
            server.enqueue(MockResponse().setBody("[]"))
            server.enqueue(MockResponse().setBody("""[{"stream_id":14,"name":"Fixture"}]"""))
            val source=Source(server.url("/service/").toString(),"u/name","p?word")
            val only=Feeds.lineup(source).channels.single()
            assertTrue(only.url.endsWith("/service/live/u%2Fname/p%3Fword/14.m3u8"))
        }finally{server.shutdown()}
    }
}
