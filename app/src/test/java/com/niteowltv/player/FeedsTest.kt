package com.niteowltv.player
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class FeedsTest {
    lateinit var server:MockWebServer
    @Before fun start(){server=MockWebServer();server.start()}
    @After fun stop(){server.shutdown()}
    fun reply(content:String){server.enqueue(MockResponse().setBody(content))}
    @Test fun m3uPreservesGroupNumberAndGuide(){
        reply("#EXTM3U x-tvg-url=\"guide.xml\"\n#EXTINF:-1 tvg-id=\"one\" tvg-chno=\"19\" group-title=\"Sports\",Channel One\nstream.ts")
        val list=Feeds.lineup(Source(server.url("/tv/list.m3u").toString(),limit=3))
        assertEquals(server.url("/tv/guide.xml").toString(),list.guide)
        assertEquals(3,list.limit);val s=list.channels.single();assertEquals("Sports",s.group);assertEquals("19",s.number);assertEquals(server.url("/tv/stream.ts").toString(),s.url)
    }
    @Test fun directHlsDoesNotListSegmentsAsChannels(){
        reply("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\n0.ts\n#EXTINF:6,\n1.ts")
        val url=server.url("/live.m3u8").toString();assertEquals(url,Feeds.lineup(Source(url)).channels.single().url)
    }
    @Test fun xtreamUsesLiveApiAndCapsConnections(){
        reply("""{"user_info":{"auth":1,"max_connections":"2"}}""")
        reply("""[{"category_id":"9","category_name":"Sports"}]""")
        reply("""[{"name":"Fixture","stream_id":22,"category_id":"9","epg_channel_id":"test","tv_archive":1,"tv_archive_duration":7}]""")
        val catalog=Feeds.lineup(Source(server.url("/").toString(),"test user","a/b",limit=8))
        assertEquals(2,catalog.limit);val s=catalog.channels.single();assertEquals("Sports",s.group);assertEquals(7,s.archive)
        assertTrue(s.url.endsWith("/live/test%20user/a%2Fb/22.ts"))
        assertEquals("get_live_categories",run{server.takeRequest();server.takeRequest().requestUrl!!.queryParameter("action")})
        assertEquals("get_live_streams",server.takeRequest().requestUrl!!.queryParameter("action"))
    }
    @Test fun rejectEmptyPlaylist(){reply("#EXTM3U\n");assertThrows(IllegalStateException::class.java){Feeds.lineup(Source(server.url("/empty").toString()))}}
    @Test fun connectionReservationSurvivesRetuneAndReleases(){val a=Any();val b=Any();try{assertTrue(Connections.take(a,"one",1));assertTrue(Connections.take(a,"one",1));assertFalse(Connections.take(b,"one",1));Connections.drop(a);assertTrue(Connections.take(b,"one",1))}finally{Connections.drop(a);Connections.drop(b)}}
}
