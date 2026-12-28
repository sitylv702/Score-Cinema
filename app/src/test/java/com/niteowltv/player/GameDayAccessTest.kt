package com.niteowltv.player

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.ui.PlayerView
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class GameDayAccessTest {
    private fun children(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for(i in 0 until v.childCount) yieldAll(children(v.getChildAt(i)))
    }
    @Test fun scheduledEpgPreviewAndFullscreenSurviveLiveRefresh()=preview(false)
    @Test fun maintenancePpvAndDedicatedWithOneLease()=preview(true)
    private fun preview(competing:Boolean) {
        MockWebServer().use { server ->
            server.start()
            val segmentRequested=java.util.concurrent.atomic.AtomicLong()
            val paths=java.util.concurrent.ConcurrentLinkedQueue<String>()
            val clip=File("src/androidTest/assets/fixture.ts").readBytes()
            server.dispatcher=object:Dispatcher(){
                override fun dispatch(request:RecordedRequest):MockResponse {
                    paths.add(request.path.orEmpty())
                    if (request.path?.endsWith(".ts")==true) {
                        segmentRequested.compareAndSet(0,System.nanoTime())
                        return MockResponse().setBody(okio.Buffer().write(clip))
                    }
                    return MockResponse().setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n"+
                        (1..30).joinToString("\n"){"#EXT-X-DISCONTINUITY\n#EXTINF:3,\nclip.ts"}+"\n#EXT-X-ENDLIST\n")
                }
            }
            val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
            val a=controller.get()
            val page=GameDay(a,{emptyMap()},{},{},{},{})
            val now=System.currentTimeMillis()
            val date=GameCalendar.format(now,"yyyyMMdd")
            val start=now+60000L
            val dir=File(a.cacheDir,"game-days").apply { mkdirs() }
            val schedule=File(dir,"football_nfl-$date.json")
            val station=Station("Sports fixture",if(competing)"PPV Sports" else "Sports","game",server.url("/live.m3u8").toString())
            val pool=if(competing)listOf(Station("NFL 02","NFL Sunday Ticket","alt",server.url("/alt.m3u8").toString()),station) else listOf(station)
            val eventTitle="New England Patriots vs Buffalo Bills"
            fun writeEvent(state:String) {
                val raw="""{"events":[{"competitions":[{"id":"fixture","date":"${Instant.ofEpochMilli(start)}","status":{"type":{"state":"$state"}},"competitors":[{"homeAway":"away","team":{"displayName":"New England Patriots","abbreviation":"NE"}},{"homeAway":"home","team":{"displayName":"Buffalo Bills","abbreviation":"BUF"}}]}]}]}"""
                schedule.writeText(if(state=="pre")raw else raw.replace(Instant.ofEpochMilli(start).toString(),Instant.ofEpochMilli(now-60000).toString()))
                schedule.setLastModified(now-if(state=="in")1000 else if(state=="post")0 else 2000)
            }
            val main=shadowOf(Looper.getMainLooper())
            fun waitFor(label:String, predicate:()->Boolean){
                val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12)
                while(!predicate() && System.nanoTime()<until){ main.idleFor(10,TimeUnit.MILLISECONDS);Thread.sleep(4) }
                assertTrue(label,predicate())
            }
            fun hasText(t:String)=children(a.window.decorView).filterIsInstance<TextView>().any{it.text.contains(t)}
            try {
                for(path in Scoreboards.feeds.values) for(d in 0..1) {
                    File(dir,path.replace('/','_')+"-"+GameCalendar.format(GameCalendar.shift(now,d),"yyyyMMdd")+".json").writeText("""{"events":[]}""")
                }
                writeEvent("pre")
                a.sources=listOf(Source(server.url("/list").toString(),limit=1))
                a.lineup=Lineup(pool,"",1)
                a.shows=pool.associate{it.key to listOf(Show(start,start+7200000,eventTitle,"Sports"))}
                a.mode="gameday"
                val t0=System.nanoTime()
                controller.visible().windowFocusChanged(true)
                a.window.decorView.requestFocusFromTouch()
                page.open(fromSportsCategories=true)
                val decor=a.window.decorView
                decor.measure(View.MeasureSpec.makeMeasureSpec(1536,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(864,View.MeasureSpec.EXACTLY))
                decor.layout(0,0,1536,864)
                main.idle()
                val filter=children(a.window.decorView).filterIsInstance<TextView>().single{it.text.startsWith("All Sports ▾")}
                assertSame(filter,a.window.decorView.findFocus())
                assertEquals(SportsCatalog.DAY,filter.focusSearch(View.FOCUS_LEFT)?.contentDescription)
                assertEquals("Previous five days",filter.focusSearch(View.FOCUS_RIGHT)?.contentDescription)
                filter.performClick()
                val chooser=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
                assertEquals("All Sports",chooser.listView.adapter.getItem(0))
                chooser.dismiss()
                waitFor("cached selected matchup bound"){hasText(eventTitle)}
                assertSame(filter,a.window.decorView.findFocus())
                filter.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_DOWN))
                val matchList=a.window.decorView.findFocus()
                assertTrue(matchList is android.widget.ListView)
                val bound=System.nanoTime()
                assertFalse(hasText("LIVE  "))
                waitFor("selected upcoming broadcast prepared"){a.player!=null && a.playing==station}
                val tuned=System.nanoTime()
                println("Fixture open-to-visible-matchup-binding ms="+(bound-t0)/1e6+"; selected-match-binding-to-preview-prepared ms="+(tuned-bound)/1e6)
                val p=a.player!!
                waitFor("Media3 requested the local preview video segment") { segmentRequested.get()!=0L }
                println("Fixture selected-match-binding-to-first-segment-request ms="+(segmentRequested.get()-bound)/1e6)
                if(competing){
                    val leases=Connections.count(a.sources[0].reservationKey())
                    println("TUNER Media3 loopback selected="+a.playing?.group+" first requests="+paths.take(2)+" leases="+leases)
                    assertEquals(1,leases)
                    assertTrue("/live.m3u8" in paths && "/clip.ts" in paths && "/alt.m3u8" !in paths)
                }
                val media=p.currentMediaItem
                val board=a.screen.parent as GameBoard
                val surface=a.screen
                children(board).single{it.contentDescription=="Fullscreen"}.performClick()
                assertSame(surface,board.expanded)
                assertSame(p,surface.player)
                // The provider now lists this verified game as airing and the schedule reports LIVE.
                a.shows=mapOf(station.key to listOf(Show(now-60000,start+7200000,eventTitle,"Sports")))
                writeEvent("in")
                page.resume()
                waitFor("live schedule update"){hasText("LIVE  ")}
                assertSame(surface,board.expanded)
                page.back()
                waitFor("preview restored"){board.expanded==null && surface.player===p}
                waitFor("matchup focus restored"){matchList===a.window.decorView.findFocus()}
                assertSame(media,p.currentMediaItem)
                assertEquals(station,a.playing)

                // The guide drops the slot, then the scoreboard reports Final while Media3
                // still owns the HLS item. No new lease or station switch is permitted.
                children(board).single{it.contentDescription=="Fullscreen"}.performClick()
                a.shows=emptyMap()
                writeEvent("post")
                page.resume()
                waitFor("Final reaches the schedule"){hasText("FINAL")}
                assertSame(surface,board.expanded);assertSame(p,a.player)
                assertSame(media,p.currentMediaItem);assertEquals(station,a.playing)
                page.back()
                waitFor("Final returns to same preview"){board.expanded==null && surface.player===p}
                assertSame(p,a.player);assertSame(media,p.currentMediaItem)
                assertEquals(1,Connections.count(a.sources[0].reservationKey()))
                assertFalse("/alt.m3u8" in paths)
                println("M07.2-Media3 live to Final with empty guide, same player, same item, leases=1, first requests="+paths.take(2))

                // Add a second matchup with a distinct ID and a new cache revision. No
                // automatic handoff. Only the user's selection may relinquish the old session.
                val finished=org.json.JSONObject(schedule.readText())
                writeEvent("pre")
                val next=org.json.JSONObject(schedule.readText().replace("fixture","upcoming")
                    .replace("New England Patriots","Miami Dolphins").replace("Buffalo Bills","New York Jets")
                    .replace("\"NE\"","\"MIA\"").replace("\"BUF\"","\"NYJ\""))
                finished.getJSONArray("events").put(next.getJSONArray("events").getJSONObject(0))
                schedule.writeText(finished.toString())
                schedule.setLastModified(maxOf(now+1,System.currentTimeMillis()))
                a.shows=emptyMap()
                page.resume()
                val games=matchList as android.widget.ListView
                waitFor("second game is offered alongside the completed broadcast"){games.count==3}
                assertSame(p,a.player);assertEquals(station,a.playing)
                games.requestFocusFromTouch()
                games.setSelection(2)
                games.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_DOWN))
                games.onItemSelectedListener!!.onItemSelected(games,games.getChildAt(2),2,2L)
                waitFor("unmatched upcoming game offers manual search"){
                    hasText("Miami Dolphins vs New York Jets") && hasText("Find Broadcast") && a.player==null
                }
                children(board).filterIsInstance<TextView>().single { it.text.contains("Scheduled · Find Broadcast") }.performClick()
                val dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
                val form=dialog.window!!.decorView
                children(form).filterIsInstance<android.widget.EditText>().single().setText("Sports fixture")
                val results=children(form).filterIsInstance<android.widget.ListView>().single()
                waitFor("provider search result"){results.count==1}
                assertNull(a.player)
                results.performItemClick(null,0,0)
                assertSame(surface,board.expanded)
                assertEquals(station,a.playing)
            } finally {
                page.close(); controller.pause().stop().destroy()
            }
        }
    }
    @Test fun freshScheduleRequiredForEarlyCarriageAndOnlyOnEventDate() {
        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a = controller.get()
        val page = GameDay(a,{emptyMap()},{},{},{},{})
        val now = System.currentTimeMillis()
        val game = Match("NFL/test","NFL",now,Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),"pre","",emptyList())
        val station = Station("Available channel","Sports","1","https://example.invalid/test")
        val later = Show(now+60000,now+7200000,"New England Patriots vs Buffalo Bills","Sports")
        val verified = GameDay::class.java.getDeclaredMethod("verified",Match::class.java).apply { isAccessible=true }
        fun value(field:String, content:Any) {
            GameDay::class.java.getDeclaredField(field).apply { isAccessible=true }.set(page,content)
        }
        fun channels(g:Match)=verified.invoke(page,g) as List<*>
        try {
            value("matches",mapOf(game.id to listOf(Airing(station,later))))
            value("slate",Slate(listOf(game),0,false))
            assertEquals(listOf(station),channels(game))
            assertTrue(channels(game.copy(start=GameCalendar.shift(now,1))).isEmpty())
            assertTrue(channels(game.copy(state="post")).isEmpty())
            value("slate",Slate(listOf(game),0,true))
            assertTrue(channels(game).isEmpty())
            value("matches",emptyMap<String,List<Airing>>())
            value("feeds",mapOf(game.id to listOf(station)))
            assertTrue(channels(game).isEmpty())
            value("slate",Slate(listOf(game),0,false))
            assertEquals(listOf(station),channels(game))
            value("feeds",emptyMap<String,List<Station>>())
            assertTrue(channels(game).isEmpty())
        } finally {
            page.close()
            controller.pause().stop().destroy()
        }
    }
}
