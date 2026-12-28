package com.niteowltv.player

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

class StationIdentityTest{
    @Test fun savedFavoritesKeepTheExactPhaseOneStationKey(){
        for(url in listOf("https://example.org/1.ts","https://example.org/café/直播?token=a%20b")){
            val old=MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
            assertEquals(old,Station("A","B","C",url).key)
        }
    }
    @Test fun largePlaylistKeepsProviderNumbersAndEveryCategory(){
        val server=okhttp3.mockwebserver.MockWebServer();server.start()
        try{
            val count=18657
            val input=buildString{
                appendLine("#EXTM3U")
                for(i in 1..count){
                    appendLine("#EXTINF:-1 tvg-chno=\"$i\" group-title=\"Group ${i%90}\",Station $i")
                    appendLine("live/$i.ts")
                }
            }
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(input))
            val channels=Feeds.lineup(Source(server.url("/playlist").toString())).channels
            assertEquals(count,channels.size);assertEquals(90,channels.groupBy{it.group}.size)
            assertEquals(count,channels.associateBy{it.key}.size);assertEquals(count.toString(),channels.last().number)
        }finally{server.shutdown()}
    }
}
