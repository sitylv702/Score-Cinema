package com.niteowltv.player

import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class Guide214Test {
    private fun descendants(view:View):Sequence<View> = sequence{
        yield(view)
        if(view is ViewGroup)for(i in 0 until view.childCount)yieldAll(descendants(view.getChildAt(i)))
    }
    private fun measuredLayout(view:View){
        view.measure(View.MeasureSpec.makeMeasureSpec(1536,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(865,View.MeasureSpec.EXACTLY))
        view.layout(0,0,1536,865)
    }
    private fun waitFor(condition:()->Boolean){
        val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(15)
        while(!condition() && System.nanoTime()<until){
            shadowOf(Looper.getMainLooper()).idleFor(1,TimeUnit.MILLISECONDS)
            Thread.sleep(3)
        }
        assertTrue(condition())
    }

    @Test fun firstGuideBindUsesMatchingLocalRevisionAndDropsClearedOrReplacedFiles(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get();host.stopped=true
        val now=System.currentTimeMillis()
        val source=Source("https://example.invalid/opening")
        val oldUrl="https://example.invalid/guide-1"
        val newUrl="https://example.invalid/guide-2"
        val channel=Station("Reachable channel","News","one","https://example.invalid/stream")
        host.sources=listOf(source);host.lineup=Lineup(listOf(channel),oldUrl,1)
        val cache=GuideCache(host.cacheDir,GuideSync.cacheIdentity(host,source,oldUrl))
        val show=Show(now-1000,now+3600000,"Existing current program","News","Cached summary")
        try{
            cache.write(GuideCache.Snapshot(now,mapOf(channel.key to listOf(show))))
            fun title():String?{
                host.root()
                val g=OfficialGuide(host,{},{},listOf(channel))
                try{
                    g.open()
                    val title=GuideWindow.program(g.listings(channel.key),now)?.title
                    if(title!=null)assertTrue(descendants(host.page).filterIsInstance<android.widget.TextView>().any{it.text==title})
                    return title
                }finally{g.close()}
            }
            assertEquals(show.title,title())
            assertTrue(host.shows.isEmpty())
            host.lineup=host.lineup.copy(guide=newUrl);assertNull(title())
            host.lineup=host.lineup.copy(guide=oldUrl)
            host.sources=listOf(Source("https://example.invalid/other"));assertNull(title())
            host.sources=listOf(source)
            cache.write(GuideCache.Snapshot(now,mapOf(channel.key to listOf(show.copy(title="Changed current program")))))
            assertEquals("Changed current program",title())
            assertNull(cache.opening(now+GuideCache.DAY+2))
            val file=GuideCache::class.java.getDeclaredField("file").apply{isAccessible=true}.get(cache) as java.io.File
            assertTrue(file.delete())
            assertNull(title())
            cache.write(GuideCache.Snapshot(now,mapOf(channel.key to listOf(show))))
            GuideCache.trimOpening()
            assertNull(cache.opening(now))
            assertEquals(show.title,cache.read(now+1000)?.entries?.get(channel.key)?.single()?.title)
        }finally{controller.pause().stop().destroy()}
    }

    @Test fun indexedWindowsHaveCorrectBoundsProfileAndReplacement(){
        val now=System.currentTimeMillis()
        val epoch=GuideWindow.floor(now)-48*GuideWindow.STEP
        val context=RuntimeEnvironment.getApplication()
        val index=GuideListingIndex(context,"test-index-a")
        val other=GuideListingIndex(context,"test-index-b")
        val byStation=(0 until 500).associate{station->"s$station" to List(96){i->
            Show(epoch+i*GuideWindow.STEP,epoch+(i+1)*GuideWindow.STEP,"Program $station/$i","News","Description")
        }}
        index.replace(GuideCache.Snapshot(now,byStation,mapOf("s0" to "KTNV Las Vegas")))
        assertEquals(mapOf("s0" to "KTNV Las Vegas"),index.metadata(now,now)?.identities)
        assertNull(index.metadata(now,now-1));assertNull(other.metadata(now,now))
        val keys=(100..108).map{"s$it"}
        val from=epoch+50*GuideWindow.STEP+1
        val until=epoch+57*GuideWindow.STEP
        val times=(0 until 17).map{
            val begin=System.nanoTime()
            val rows=index.window(keys,from,until,keys.first())
            val ms=(System.nanoTime()-begin)/1e6
            assertEquals(keys.toSet(),rows.keys)
            assertEquals(byStation.getValue(keys.first()).subList(50,60),rows[keys.first()])
            assertEquals(byStation.getValue(keys.last()).subList(50,57),rows[keys.last()])
            ms
        }.drop(2).sorted()
        println("Guide native SQLite 48000 listings / 9 stations / 3.5 hours / 15 samples median_ms=${times[times.size/2]} p95_ms=${times.last()}")
        index.replace(GuideCache.Snapshot(now+1,mapOf("s0" to byStation.getValue("s0"))))
        index.replace(GuideCache.Snapshot(now,byStation))
        assertTrue(index.window(keys,from,until,keys.first()).isEmpty())
        assertNull(index.metadata(now+1,now))
        assertNotNull(index.metadata(now+1,now+1))
    }

    @Test fun guideCachedLayoutAndFullscreenTickDoNotShowProgramBars(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get();host.stopped=true
        val rows=(1..1000).map{Station("Channel $it",if(it%4==0)"News" else "General","c$it","https://example.invalid/$it")}
        val now=System.currentTimeMillis()
        val fixture=Show(now-GuideWindow.STEP,now+GuideWindow.STEP,"Fixture current program","News","Summary")
        host.lineup=Lineup(rows,"",1)
        host.shows=rows.associate{it.key to listOf(fixture)}
        var guide:OfficialGuide?=null
        try{
            fun open():OfficialGuide{
                guide?.close();host.root();host.mode="timeline"
                val g=OfficialGuide(host,{},{});guide=g;g.open()
                waitFor{g.grid.adapter.count==rows.size}
                measuredLayout(host.page)
                assertTrue(g.grid.childCount in 1..12)
                return g
            }
            open()
            // Extras are published after the initial local-priority rows.
            waitFor{
                val field=OfficialGuide::class.java.getDeclaredField("directory").apply{isAccessible=true}
                field.get(null)!=null
            }
            val opens=mutableListOf<Double>();val switches=mutableListOf<Double>()
            repeat(11){
                val t=System.nanoTime();val g=open();opens+=(System.nanoTime()-t)/1e6
                val button=descendants(host.page).first{it.contentDescription=="News"}
                val categoryStart=System.nanoTime();button.performClick();measuredLayout(host.page);switches+=(System.nanoTime()-categoryStart)/1e6
                assertEquals(250,g.grid.adapter.count)
            }
            fun summary(values:List<Double>)=values.drop(1).sorted().let{"median_ms=${(it[4]+it[5])/2} p95_ms=${it.last()}"}
            println("Guide Robolectric warmed, 1000 stations, guide construction through 1536x865 layout, 10 samples ${summary(opens)}; News switch through layout ${summary(switches)}")
            val g=guide!!
            val frame=host.page.getChildAt(0) as GuideFrame
            assertTrue(g.listings(g.selected?.key).contains(fixture))
            assertFalse("Inactive previews must not inflate a Media3 surface to display Guide rows",
                (0 until frame.childCount).any{frame.getChildAt(it) is androidx.media3.ui.PlayerView})
            assertFalse((0 until frame.childCount).map(frame::getChildAt).any{it is ProgressBar})
            g.grid.requestFocus();g.grid.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER))
            assertSame(host.screen,frame.expanded)
            shadowOf(Looper.getMainLooper()).idleFor(31,TimeUnit.SECONDS)
            g.changed()
            assertEquals(listOf(host.screen),(0 until frame.childCount).map(frame::getChildAt).filter{it.visibility==View.VISIBLE})
            assertTrue(g.back());assertNull(frame.expanded)
            host.guide(true)
            assertFalse((host.page.getChildAt(0) as ViewGroup).let{board->(0 until board.childCount).any{board.getChildAt(it) is ProgressBar}})
        }finally{guide?.close();controller.pause().stop().destroy()}
    }
}
