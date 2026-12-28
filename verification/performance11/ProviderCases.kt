package com.niteowltv.player
import okhttp3.mockwebserver.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class ProviderCases{
    @Test fun xtreamImport(){
        MockWebServer().use{server->
            server.start()
            val src=Source(server.url("/sub").toString(),"a b","d/e")
            val account="""{"user_info":{"auth":1,"max_connections":3,"allowed_output_formats":["m3u8"]}}"""
            val categories="""[{"category_id":"55","category_name":"Sports","sort":12}]"""
            val rows=(1..4096).joinToString(",",prefix="[",postfix="""]"""){i->
                val id=if(i==2)"two parts/2" else i.toString()
                """{"name":"Station $i","stream_id":"$id","num":$i,"category_id":"55","epg_channel_id":"epg$i","stream_icon":"https://example.invalid/$i.png","tv_archive":1,"tv_archive_duration":3,"stream_type":"live","adult":0,"added":99999,"custom_sid":"unused","unused":{"trailer":[4]}}"""
            }
            val samples=List(7){
                for(data in listOf(account,categories,rows))server.enqueue(MockResponse().setBody(data))
                val t=System.nanoTime()
                val feed=Feeds.lineup(src)
                val ms=(System.nanoTime()-t)/1000
                check(feed.channels.size==4096)
                val first=feed.channels.first()
                check(first.name=="Station 1" && first.group=="Sports" && first.id=="epg1")
                check(first.archive==3 && first.number=="1" && first.logo.endsWith("1.png"))
                check(first.url.endsWith("/sub/live/a%20b/d%2Fe/1.m3u8"))
                check(feed.channels[1].url.endsWith("two%20parts%2F2.m3u8"))
                ms
            }
            check(server.requestCount==21)
            println("XTREAM parse+transport_us=$samples median="+samples.sorted()[3])
        }
    }
}
