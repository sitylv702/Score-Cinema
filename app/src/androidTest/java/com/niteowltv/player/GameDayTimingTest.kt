package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class GameDayTimingTest {
    private fun descendants(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(descendants(v.getChildAt(i)))
    }
    @Test fun cachedGameToViewAndSelectionToRenderedFrame() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        val clip = inst.context.assets.open("fixture.ts").use { it.readBytes() }
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = if (request.path?.endsWith(".ts") == true)
                    MockResponse().setBody(Buffer().write(clip))
                else MockResponse().setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n" +
                    (1..30).joinToString("\n") { "#EXT-X-DISCONTINUITY\n#EXTINF:3,\nclip.ts" } + "\n#EXT-X-ENDLIST\n")
            }
            server.start()
            val now = System.currentTimeMillis()
            val stamp = Instant.ofEpochMilli(minOf(now+60000, GameCalendar.shift(now,1) - 12*3600000L - 1).coerceAtLeast(now)).toString()
            val fixture = """{"events":[{"competitions":[{"id":"pregame","date":"$stamp","status":{"type":{"state":"pre"}},"competitors":[{"homeAway":"away","team":{"displayName":"New England Patriots","abbreviation":"NE"}},{"homeAway":"home","team":{"displayName":"Buffalo Bills","abbreviation":"BUF"}}]}]}]}"""
            val start = AtomicLong()
            val row = AtomicLong()
            val frame = AtomicLong()
            val savedCache = mutableMapOf<File,Pair<ByteArray,Long>?>()
            var page: GameDay? = null
            val scenario = ActivityScenario.launch<PlayerActivity>(Intent(ctx, PlayerActivity::class.java).putExtra("mode","settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            try {
                scenario.onActivity { a ->
                    val c = Station("Test sports","Sports","gd",server.url("/test.m3u8").toString())
                    a.sources=listOf(Source(server.url("/playlist").toString(), limit=2))
                    a.lineup=Lineup(listOf(c),"",2)
                    a.shows=mapOf(c.key to listOf(Show(now-30000,now+7200000,"New England Patriots vs Buffalo Bills","Sports")))
                    val folder=File(a.cacheDir,"game-days").apply { mkdirs() }
                    for(path in Scoreboards.feeds.values) for(day in 0..1) {
                        val date=GameCalendar.format(GameCalendar.shift(now,day),"yyyyMMdd")
                        val file=File(folder,path.replace('/','_')+"-"+date+".json")
                        savedCache[file]=if(file.isFile) file.readBytes() to file.lastModified() else null
                        file.writeText(if(path=="football/nfl" && day==0) fixture else """{"events":[]}""")
                    }
                    a.mode="gameday"
                    start.set(SystemClock.elapsedRealtime())
                    page=GameDay(a,{emptyMap()},{},{},{},{})
                    page!!.open()
                    // Observe the draw that first exposes the selected matchup, then the first rendered frame.
                    a.screen.viewTreeObserver.addOnDrawListener {
                        if(row.get()==0L && descendants(a.window.decorView).filterIsInstance<TextView>().any { it.isShown && it.text.toString()=="New England Patriots vs Buffalo Bills" })
                            row.compareAndSet(0,SystemClock.elapsedRealtime())
                    }
                }
                val deadline=SystemClock.elapsedRealtime()+35000
                while(SystemClock.elapsedRealtime()<deadline && frame.get()==0L) {
                    scenario.onActivity { a ->
                        val rendered=a.player?.videoDecoderCounters?.renderedOutputBufferCount ?: 0
                        if(rendered>0 && a.screen.videoSurfaceView?.isShown==true) frame.compareAndSet(0,SystemClock.elapsedRealtime())
                    }
                    SystemClock.sleep(20)
                }
                assertTrue("schedule never drawn",row.get()>0)
                assertTrue("no rendered output",frame.get()>=row.get())
                Log.i("GameDayTiming","open-to-first-selected-match-draw="+(row.get()-start.get())+" ms; selected-match-draw-to-first-observed-rendered-buffer="+(frame.get()-row.get())+" ms")
            } finally {
                scenario.onActivity { page?.close() }
                scenario.close()
                savedCache.forEach { (file,previous) ->
                    if(previous==null) file.delete() else {
                        file.writeBytes(previous.first)
                        file.setLastModified(previous.second)
                    }
                }
            }
        }
    }
}
