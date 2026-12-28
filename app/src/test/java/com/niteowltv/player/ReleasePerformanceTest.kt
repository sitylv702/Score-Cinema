package com.niteowltv.player

import android.content.Context
import android.view.View
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import kotlin.system.measureNanoTime

/** Identical host workloads for the approved and candidate production source. Times are in ms. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28], qualifiers="land")
class ReleasePerformanceTest {
    private fun measure(label:String, work:()->Unit) {
        repeat(2){work()}
        val times=List(9){measureNanoTime(work)/1_000_000.0}
        println("RELEASE_BENCH "+label+" "+times.joinToString(","))
    }
    @Test fun catalogAndScreens() {
        val ctx=RuntimeEnvironment.getApplication() as Context
        val count=20000
        val rows=(1..count).map { i->
            val name=when {
                i%97==0->"KLAS Local "+i
                i%31==0->"ESPN "+i
                else->"Channel "+i
            }
            Station(name,"Group "+i%100,"s"+i,"https://example.invalid/"+i,number=i.toString())
        }
        val feed=Lineup(rows,"",0)
        val clock=System.currentTimeMillis()
        val entries=rows.filterIndexed{i,_->i%31==30}.associate { s->s.key to listOf(Show(clock-60000,clock+3600000,"New England Patriots at Buffalo Bills","NFL")) }
        val host=Robolectric.buildActivity(PlayerActivity::class.java).create()
        val player=host.get()
        player.stopped=true
        player.sources=listOf(Source("https://example.invalid/list"))
        player.lineup=feed
        player.shows=entries
        val index=CatalogIndexes.get(feed).third
        val favorites=rows.take(400).joinToString(","){index.identity(it)}
        player.pref.edit().putString("fav-order-"+sourceKey(player.sources[0]),favorites).apply()
        player.guide()
        measure("categories"){assertEquals(100,player.groupsMap()["› Group 0"]!!.size/2)}
        measure("favorites400"){assertEquals(400,player.favorites().size)}
        player.query="Patriots"
        measure("search20k"){player.renderLists()
            val deadline=System.nanoTime()+3_000_000_000L
            while(player.filtered.size!=entries.size && System.nanoTime()<deadline){
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                Thread.sleep(1)
            }
            assertEquals(entries.size,player.filtered.size)}
        val locals=LocalMarket.directoryRows(ctx,rows,"Las Vegas, NV",emptyMap())
        LocalDirectory.save(ctx,"bench",locals)
        measure("localDisk"){assertEquals(locals.size,LocalDirectory.read(ctx,"bench").size)}
        measure("guideOrder"){assertEquals(count,GuideOrder.index(rows,emptySet()).rows.size)}
        measure("broadcastCandidates"){assertEquals(entries.size,GameBroadcasts.candidates(rows,entries,clock).size)}
        val b=GameBoard(player)
        measure("gameBoardCreate"){assertTrue(GameBoard(player).childCount==b.childCount)}
        val day=GameCalendar.format(clock,"yyyyMMdd")
        val schedule=ScheduleStore(ctx.cacheDir)
        File(ctx.cacheDir,"game-days/football_nfl-"+day+".json").apply{parentFile!!.mkdirs()}.writeText("""{"events":[]}""")
        measure("cachedSchedule"){assertNotNull(runBlocking{schedule.cached(clock)})}
        val fight=FightStore(ctx)
        measure("cachedFight"){runBlocking{fight.load(false)}}
        val src=HighlightCatalog.sources.first()
        val highlights=HighlightStore(ctx)
        val date=java.time.Instant.ofEpochMilli(clock).toString()
        val xml=(1..15).joinToString("",prefix="<feed><yt:channelId>"+src.channel+"</yt:channelId>",postfix="</feed>"){i->
            "<entry><yt:channelId>"+src.channel+"</yt:channelId><yt:videoId>"+i.toString().padStart(11,'0')+"</yt:videoId><title>Patriots vs Bills Highlights</title><media:description>Game played: "+date+"</media:description><published>"+date+"</published></entry>"
        }
        File(ctx.cacheDir,"highlights-v1/"+src.channel).writeText(xml)
        measure("cachedHighlights"){assertTrue(runBlocking{highlights.cached(src)}.isNotEmpty())}
        host.destroy()
        measure("homeCreate"){val home=Robolectric.buildActivity(MainActivity::class.java).create();home.destroy()}
        val server=MockWebServer()
        val m3u=rows.joinToString("\n",prefix="#EXTM3U\n"){"#EXTINF:-1 group-title=\""+it.group+"\","+it.name+"\n"+it.url}
        server.dispatcher=object:Dispatcher(){override fun dispatch(request:RecordedRequest)=MockResponse().setBody(m3u)}
        server.start()
        try{
            val source=Source(server.url("/lineup").toString())
            measure("playlistParse20k"){assertEquals(count,Feeds.openLineup(source,true).channels.size)}
        }finally{server.shutdown()}
    }
}
