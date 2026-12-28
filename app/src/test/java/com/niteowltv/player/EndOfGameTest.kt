package com.niteowltv.player

import android.os.Looper
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class EndOfGameTest {
    private val g=DayReplay.games().first()
    private val at=DayReplay.at
    private val final=g.copy(state="post",detail="Final",end=at)

    @Test fun officialTimeAndFallbackCheckBothEdges(){
        val event=DayReplay.input.getJSONArray("matches").getJSONObject(0).getJSONObject("event")
        val competition=event.getJSONArray("competitions").getJSONObject(0)
        competition.put("status",JSONObject("""{"type":{"state":"post","completed":true,"shortDetail":"Final"}}"""))
        competition.put("endDate",Instant.ofEpochMilli(at-60000L).toString())
        val raw=JSONObject().put("events",JSONArray().put(event))
        val ended=ScoreVerification.reconcile(g,Scoreboards.parse(g.league,raw.toString()).single().copy(verifiedAt=at))
        assertEquals(at-60_000,ended.end)
        assertTrue(GameFinish.recent(ended,at+239_999))
        assertFalse(GameFinish.recent(ended,at+240_000))
        val observed=ScoreVerification.reconcile(g,final.copy(end=0))
        assertEquals(at,observed.end)
        val update=ScoreVerification.reconcile(observed,final.copy(verifiedAt=at+900000,end=0))
        assertEquals(at,update.end)
        assertEquals(at,ScoreVerification.reconcile(observed,final.copy(verifiedAt=at+120000,end=at+120000)).end)
        competition.remove("endDate")
        val cached=GameFinish.cacheBody(raw.toString(),listOf(observed))
        val restored=Scoreboards.parse(g.league,cached).single()
        assertEquals(at,ScoreVerification.snapshot(restored,at+900000,at+900000).end)
        assertFalse(GameFinish.listed(restored,at+300000))
        val pins=SportsFollows.Selections(emptySet(),emptySet(),setOf(g.league))
        val rows=listOf(update.asEvent(at))
        assertFalse(rows.single().live)
        assertTrue(EventLabels.compact(rows.single()).contains("Final"))
        assertEquals(rows,pins.filter(rows,SportsFollows.ALL,at+299999))
        assertEquals(rows,pins.filter(rows,EliteLeagueMenu.LEAGUES,at+299999))
        assertTrue(pins.filter(rows,SportsFollows.ALL,at+300000).isEmpty())
        val saved=Slate(listOf(update),0,false)
        assertEquals(1,Slate(emptyList(),0,false).retaining(saved,false,at+299999).events.size)
        assertTrue(Slate(emptyList(),0,false).retaining(saved,false,at+300000).events.isEmpty())
        assertEquals("post",GameFinish.retain(listOf(g.asEvent(at)),rows,update,at+3600000).single().game?.state)
        val current=final.copy(start=System.currentTimeMillis()-7200000,end=System.currentTimeMillis()-60000,verifiedAt=System.currentTimeMillis())
        val item=current.asEvent(System.currentTimeMillis())
        assertEquals(listOf(item),EliteLeagueMenu.filter(listOf(item),pins,SportsFollows.ALL))
        assertTrue(EventLabels.watchable(item));assertFalse(EventLabels.fresh(item))
        assertTrue(GuardianPro.score(current).contains("Final"))
        println("M07.5-Window official="+ended.end+" observed="+observed.end+" 299999ms included; 300000ms expired, stale Live rejected; Home Final selectable")
    }

    @Test fun midnightDoesNotClearLastNightsFinal(){
        val midnight=GameCalendar.instant("2026-12-21T08:00:00Z")!!
        val previous=final.copy(start=midnight-7200000,end=midnight-120000,verifiedAt=midnight-100000)
        val today=midnight+120000
        assertTrue(GameFinish.onDate(previous,today,today))
        assertFalse(GameFinish.onDate(previous,today,midnight+180000))
        assertFalse(GameFinish.onDate(previous,today+86400000,today))
        val old=previous.copy(start=midnight-86400000,end=0)
        assertFalse(GameFinish.recent(GameFinish.record(old.copy(verifiedAt=today),old),today))
    }

    @Test fun protectedAlternatesRemainSpecificAndRanked(){
        val title="New England Patriots vs Buffalo Bills"
        fun station(id:String,group:String)=Station(id,group,id,"https://example.invalid/"+id)
        val primary=station("PPV 2","PPV Sports")
        val alternate=station("NFL 11","NFL Sunday Ticket")
        val different=station("PPV 3","PPV Sports")
        val lineup=listOf(different,alternate,primary)
        val slot=Show(g.start,at+4*3600000L,title,"Football")
        val wrong=slot.copy(title="Miami Dolphins vs New York Jets")
        val listings=lineup.associate{it.key to listOf(if(it==different)wrong else slot)}
        val tuner=EventTuner()
        val first=tuner.feeds(g,lineup,listings,at,true)
        assertEquals(listOf(primary,alternate),first.map{it.station})
        assertEquals(first,tuner.feeds(final,lineup,listings,at+299999,true))
        val later=at+7200000
        assertTrue(tuner.feeds(final,lineup,listings,later,true).isEmpty())
        val missing=listings-alternate.key
        val saved=tuner.sessionFeeds(final,lineup,missing,later,true,active=true,prior=first)
        assertEquals(first,saved)
        val changed=missing+(alternate.key to listOf(wrong))
        assertEquals(listOf(primary),tuner.sessionFeeds(final,lineup,changed,later,true,active=true,prior=first).map{it.station})
        assertTrue(EventCoverage.retained(first,lineup,emptyMap(),slot.end).isEmpty())
        assertTrue(EventCoverage.retained(first,emptyList(),emptyMap(),later).isEmpty())
        println("M07.5-Routes Final +120m "+saved.map{it.station.group}+"; missing guide retained, different game, removed channels and expired program rejected")
    }

    // The existing MPEG-TS transport fixture is deliberately one segment behind the
    // scoreboard. Media timestamps and decoded audio/video hashes must keep advancing.
    @Test fun delayedHlsDecoderContinuesThroughFinal(){
        val clip=File("src/androidTest/assets/fixture.ts").readBytes()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val server=MockWebServer()
        server.dispatcher=object:okhttp3.mockwebserver.Dispatcher(){
            override fun dispatch(r:RecordedRequest):MockResponse{
                if(r.path!!.endsWith(".ts"))return MockResponse().setBody(okio.Buffer().write(clip))
                return MockResponse().setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n"+
                    "#EXT-X-PROGRAM-DATE-TIME:"+Instant.ofEpochMilli(at-3000)+"\n#EXTINF:3,\nclip.ts\n#EXT-X-ENDLIST\n")
            }
        }
        server.start()
        var time=at-2500
        var starts=0;var stops=0
        var decoder:Process?=null
        val transport=object:DayPlayback{
            override suspend fun resolve(g:Match)=Broadcast(Station("Local","PPV Sports","local",server.url("/delayed.m3u8").toString()),"Live game",until=at)
            override fun open(b:Broadcast):Boolean{
                starts++
                decoder=ProcessBuilder("ffmpeg","-loglevel","error","-nostdin","-threads","1","-re",
                    "-i",b.station.url,"-map","0:v","-map","0:a","-f","framehash","-flush_packets","1","-")
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start()
                return true
            }
            override fun stop(){stops++;decoder?.destroy()}
            override fun volume(level:Float){}
        }
        val preview=DayPreview(scope,transport,{time},{_,_->},{})
        try{
            preview.select(g.copy(verifiedAt=time),true,true)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(20,TimeUnit.MILLISECONDS)
            val process=requireNotNull(decoder)
            val reader=process.inputStream.bufferedReader()
            val pts=longArrayOf(-1,-1)
            val hashes=Array(2){mutableSetOf<String>()}
            fun consume(until:Int){
                while(pts[0]<until){
                    val raw=reader.readLine()?:error("decoder ended at "+pts.toList())
                    if(raw.startsWith("#"))continue
                    val fields=raw.split(',').map{it.trim()}
                    val i=fields[0].toInt()
                    val sample=fields[2].toLong()
                    assertTrue(sample>pts[i]);pts[i]=sample;hashes[i].add(fields.last())
                }
            }
            consume(6);preview.frame();preview.full()
            val before=pts.toList()
            time=at
            preview.select(final,true);preview.guideChanged()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(3100,TimeUnit.MILLISECONDS)
            assertTrue(preview.fullscreen);assertSame(process,decoder)
            consume(22)
            preview.leaveFull();time+=3900000L
            preview.select(final,true);preview.guideChanged();consume(39)
            assertSame(process,decoder);assertEquals(1,starts);assertEquals(0,stops)
            assertTrue(pts[1]>before[1]);assertTrue(hashes.all{it.size>20})
            assertEquals(g.id,preview.activeGame?.id)
            println("M07.5-DelayedHLS local H264/AAC PTS(video,audio) before="+before+" after="+pts.toList()+" distinct hashes="+hashes.map{it.size}+" decoder starts="+starts+" stops="+stops+" HTTP requests="+server.requestCount)
        }finally{preview.clear();scope.cancel();decoder?.destroyForcibly();server.shutdown()}
    }
    @Test @Config(sdk=[28],qualifiers="land")
    fun fullscreenScoresAndMissingListingsCannotChangeTheChannel(){
        val c=org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val account=Source("https://example.invalid/list",limit=1)
        val station=Station("PPV 2","PPV Sports","a","https://example.invalid/a")
        val backup=Station("NFL 11","NFL Sunday Ticket","b","https://example.invalid/b")
        val wrong=Station("NFL 12","NFL Sunday Ticket","c","https://example.invalid/c")
        val now=System.currentTimeMillis()
        val live=g.copy(start=now-7200000,verifiedAt=now)
        val program=Show(live.start,now+600000,"New England Patriots vs Buffalo Bills","Sports")
        val player=EventPlayer(a,EventRequest(program.title,game=live,live=true))
        val main=Shadows.shadowOf(Looper.getMainLooper())
        fun waitFor(s:Station){
            val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(8)
            while(a.playing!=s && System.nanoTime()<until){main.idleFor(10,TimeUnit.MILLISECONDS);Thread.sleep(6)}
            assertEquals(s,a.playing)
        }
        try{
            a.sources=listOf(account);a.lineup=Lineup(listOf(wrong,backup,station),"",1);a.mode="event"
            a.shows=mapOf(station.key to listOf(program),backup.key to listOf(program),
                wrong.key to listOf(program.copy(title="New England Patriots vs Miami Dolphins")))
            player.start()
            waitFor(station)
            val p=requireNotNull(a.player)
            val item=requireNotNull(p.currentMediaItem)
            player.scores(listOf(live.copy(state="post",detail="Final",end=now-3600000)))
            player.scores(emptyList())
            a.shows=emptyMap()
            repeat(4){player.guideChanged();main.idleFor(30,TimeUnit.MILLISECONDS)}
            assertTrue(player.score().contains("Final"))
            assertSame(p,a.player);assertSame(item,p.currentMediaItem)
            assertEquals(station,a.playing);assertEquals(1,Connections.count(account.reservationKey()))
            player.failed("injected decoder stall")
            waitFor(backup)
            assertEquals(live.id,player.matchForDirector()?.id)
            assertEquals(1,Connections.count(account.reservationKey()))
            println("M07.5-Fullscreen Media3 Final +60m, 4 missing guide updates, identical player and item, explicit stall -> "+a.playing?.group+" leases=1")
        }finally{player.close();c.pause().stop().destroy()}
    }
}
