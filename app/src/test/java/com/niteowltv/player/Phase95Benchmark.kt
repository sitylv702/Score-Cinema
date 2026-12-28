package com.niteowltv.player

import okhttp3.mockwebserver.*
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import kotlin.system.measureNanoTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Phase95Benchmark {
    @Test fun repeatedEntries(){
        fun record(name:String,run:()->Unit){
            run()
            val times=List(7){measureNanoTime(run)/1e6}
            println("PERF $name "+times.joinToString(","))
        }
        record("dashboard"){Robolectric.buildActivity(MainActivity::class.java).create().get().finish()}
        MockWebServer().use{server->
            val body=buildString{append("#EXTM3U\n");for(i in 1..21000)append("#EXTINF:-1 group-title=\"Group ${i%100}\",Channel $i\nhttp://example.invalid/$i\n")}
            server.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=MockResponse().setBody(body)}
            server.start()
            val source=Source(server.url("/playlist").toString())
            record("catalog"){assertEquals(21000,Feeds.openLineup(source).channels.size)}
            println("PERF requests "+server.requestCount)
        }
    }
}
