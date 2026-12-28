package com.niteowltv.player

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountConnectionsTest {
    @Test fun onlyAmbiguousLegacyDefaultsMigrate(){
        val playlist=Source("https://example.invalid/get.php",limit=1)
        val old=playlist.json().put("limitVersion",2)
        assertEquals(0,Source.from(old).limit)
        assertEquals(1,Source.from(playlist.json()).limit)
        assertEquals(4,Source.from(old.put("limit",4)).limit)
        assertEquals(1,Source.from(Source(playlist.url,"u","p",limit=1).json().put("limitVersion",2)).limit)
    }
    @Test fun distinguishConfirmedStreamCapsFromDeviceCountsAndGenericAccountMetadata(){
        val source=Source("https://account.invalid/get.php")
        val ambiguous=AccountCounters.parse(JSONObject().put("max_devices",1).put("max_connections",1).put("active_cons",1))
        assertNull(ambiguous.simultaneousStreams)
        assertEquals(Int.MAX_VALUE,source.playbackLimit(ambiguous.simultaneousStreams))
        val confirmed=AccountCounters.parse(JSONObject().put("max_devices",1).put("max_connections",1)
            .put("max_streams","4").put("max_simultaneous_streams",3))
        assertEquals(3,source.playbackLimit(confirmed.simultaneousStreams))
        assertEquals(2,source.copy(limit=2).playbackLimit(confirmed.simultaneousStreams))
        assertEquals(1,source.copy(limit=1).playbackLimit(null))
    }
    @Test fun parseMissingInvalidAndAccountWideValues(){
        for(raw in listOf("","-1","bogus","0","1.5")){
            val c=AccountCounters.parse(JSONObject().put("max_connections",raw))
            assertNull(c.maximum);assertNull(c.active)
            assertEquals(Int.MAX_VALUE,Feeds.connectionLimit(0,c.maximum?:0))
        }
        val c=AccountCounters.parse(JSONObject().put("max_connections","4").put("active_cons",0))
        assertEquals(4,c.maximum);assertEquals(0,c.active)
        assertNull(Source("https://example.invalid/list.m3u").accountSource())
    }
    @Test fun playlistAccountRefreshReadsBothCountersAtOriginalProvider(){
        val server=MockWebServer();server.start()
        try{
            val playlist=Source(server.url("/tv/get.php?username=u&password=p&type=m3u_plus").toString())
            val direct=Source(server.url("/tv").toString(),"u","p")
            assertEquals(direct.reservationKey(),playlist.reservationKey())
            for(max in listOf(1,2,4,8)){
                server.enqueue(MockResponse().setBody("""{"user_info":{"auth":1,"max_connections":"$max","active_cons":"1"}}"""))
                val counts=Feeds.accountCounters(playlist)!!
                assertEquals(max,counts.maximum);assertEquals(1,counts.active)
                val req=server.takeRequest().requestUrl!!
                assertEquals("/tv/player_api.php",req.encodedPath);assertEquals("u",req.queryParameter("username"));assertNull(req.queryParameter("type"))
            }
        }finally{server.shutdown()}
    }
    @Test fun deviceMetadataDoesNotPreemptASecondStreamDecision(){
        val server=MockWebServer()
        server.start()
        val src=Source(server.url("/").toString(),"fixture","fixture",limit=16)
        val first=Any();val second=Any()
        try{
            server.enqueue(MockResponse().setBody("""{"user_info":{"auth":1,"max_connections":"1","active_cons":"0"}}"""))
            val counters=Feeds.accountCounters(src)!!
            assertEquals(1,counters.maximum);assertEquals(0,counters.active)
            assertTrue(Connections.take(first,src.reservationKey(),src.multiWindowCap))
            assertTrue(Connections.take(second,src.reservationKey(),src.multiWindowCap))
            for(status in listOf(200,403,429)){
                server.enqueue(MockResponse().setResponseCode(status).setBody("fixture"))
                val response=runCatching{Feeds.read(server.url("/channel2.ts").toString()){it.read()}}
                assertEquals(status==200,response.isSuccess)
                assertEquals(status!=200,MultiStreamErrors.terminal(status))
            }
            assertEquals(1,src.copy(limit=1).multiWindowCap)
        }finally{Connections.drop(first);Connections.drop(second);server.shutdown()}
    }
    @Test fun oneTwoFourAndEightReservationsSurviveSwitchReplaceAndRemove(){
        for(cap in listOf(1,2,4,8)){
            val owners=List(cap+1){Any()};val key="fixture-$cap";val preview=Any()
            try{
                assertTrue(Connections.take(preview,key,cap));Connections.drop(preview)
                for(i in 0 until cap){assertTrue(Connections.take(owners[i],key,cap));assertTrue(Connections.take(owners[i],key,cap))}
                assertEquals(cap,Connections.count(key));assertFalse(Connections.take(owners.last(),key,cap))
                Connections.drop(owners.first());assertTrue(Connections.take(owners.last(),key,cap))
            }finally{owners.forEach{Connections.drop(it)};Connections.drop(preview)}
            assertEquals(0,Connections.count(key))
        }
    }
}
