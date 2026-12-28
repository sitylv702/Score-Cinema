package com.niteowltv.player

import java.time.Instant
import java.util.TimeZone
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GuideAndLimitsTest {
    @Test fun westFeedMatchesWithoutIdAndListingsHonorOffset(){
        val west=Station("News West HD","News","","https://example.org/w")
        val east=Station("News East","News","","https://example.org/e")
        val noRegion=Station("News","News","","https://example.org/n")
        val now=Instant.parse("2026-11-30T19:30:00Z").toEpochMilli()
        val xml="""<tv><channel id="w"><display-name>News West</display-name></channel>
            <channel id="e"><display-name>News East</display-name></channel>
            <programme channel="w" start="202611301100 -08:00" stop="202611301200 -0800"><title>Western edition</title></programme>
            <programme channel="e" start="20261130140000 -0500" stop="20261130150000 -0500"><title>Eastern edition</title></programme></tv>"""
        val schedules=GuideReader.parse(xml.byteInputStream(),listOf(west,east,noRegion),now,org.kxml2.io.KXmlParser())
        assertEquals("Western edition",schedules.getValue(west.key).single().title)
        assertEquals("Eastern edition",schedules.getValue(east.key).single().title)
        assertEquals(Instant.parse("2026-11-30T19:00:00Z").toEpochMilli(),schedules.getValue(west.key).single().start)
        assertNull(schedules[noRegion.key])
    }
    @Test fun ambiguousNamesDoNotAssignTheWrongRegionalListing(){
        val s=Station("Network","News","","https://example.org/stream")
        val xml="""<tv><channel id="east"><display-name>Network</display-name></channel><channel id="west"><display-name>Network</display-name></channel><programme channel="east" start="20261130110000Z" stop="20261130120000Z"><title>Example</title></programme></tv>"""
        assertTrue(GuideReader.parse(xml.byteInputStream(),listOf(s),Instant.parse("2026-11-30T11:00:00Z").toEpochMilli(),org.kxml2.io.KXmlParser()).isEmpty())
    }
    @Test fun lasVegasObservesBothPacificOffsets(){
        assertEquals(-8*3600000,GuideReader.vegas.getOffset(Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()))
        assertEquals(-7*3600000,GuideReader.vegas.getOffset(Instant.parse("2026-06-01T12:00:00Z").toEpochMilli()))
    }
    @Test fun shortEpgUsesStreamIdAndProviderUnixTimes(){
        val server=okhttp3.mockwebserver.MockWebServer()
        server.start()
        try{
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"epg_listings":[{"title":"V2VzdCBmZWVk","start_timestamp":"1796065200","stop_timestamp":"1796067000"}]}"""))
            val show=Feeds.shortGuide(Source(server.url("/").toString(),"u","p"),Station("Local","News","","irrelevant",streamId="123")).single()
            assertEquals("West feed",show.title)
            assertEquals(1796065200000L,show.start)
            assertEquals("123",server.takeRequest().requestUrl!!.queryParameter("stream_id"))
        }finally{server.shutdown()}
    }
    @Test fun providerM3uCanDiscoverXmltvWithoutHeader(){
        val server=okhttp3.mockwebserver.MockWebServer()
        server.start()
        try{
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("#EXTM3U\n#EXTINF:-1,One\nlive.ts"))
            val feed=Feeds.lineup(Source(server.url("/iptv/get.php?username=u&password=p&type=m3u_plus").toString()))
            assertEquals(server.url("/iptv/xmltv.php?username=u&password=p").toString(),feed.guide)
        }finally{server.shutdown()}
    }

    @Test fun oldXtreamDefaultUsesProviderAndExplicitCapsSurvive(){
        val old=JSONObject().put("url","https://example.org").put("user","fixture").put("limit",1)
        val upgraded=Source.from(old)
        assertEquals(4,Feeds.connectionLimit(upgraded.limit,4))
        assertEquals(1,Feeds.connectionLimit(upgraded.limit,1))
        val explicit=Source.from(upgraded.copy(limit=1).json())
        assertEquals(1,Feeds.connectionLimit(explicit.limit,4))
        assertEquals(Int.MAX_VALUE,Feeds.connectionLimit(0,0))
    }
}
