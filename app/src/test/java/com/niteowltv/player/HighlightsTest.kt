package com.niteowltv.player

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w1536dp-h865dp-land-mdpi")
class HighlightsTest {
    private val src=HighlightCatalog.sources.first()
    private val id="aBCd0123456"
    private val now=GameCalendar.instant("2026-12-06T10:00:00Z")!!
    private fun feed(title:String="Patriots vs Bills | Game Highlights",date:String="2026-12-06T08:00:00Z",vid:String=id,channel:String=src.channel)=
        """<feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/"><yt:channelId>${channel.drop(2)}</yt:channelId><entry><yt:channelId>$channel</yt:channelId><yt:videoId>$vid</yt:videoId><title>$title</title><published>$date</published><media:group><media:description>Game played: $date</media:description><media:thumbnail url="https://i3.ytimg.com/vi/$vid/hqdefault.jpg"/><media:content duration="605"/></media:group></entry></feed>"""
    private fun children(v:View):Sequence<View> = sequence { yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(children(v.getChildAt(i))) }
    @Test fun verifiedIdentityAndMetadata(){
        val h=HighlightCatalog.parse(feed(),src,now).single()
        assertEquals("Patriots vs Bills",h.matchup);assertEquals(id,h.id);assertEquals("NFL",h.source.league);assertEquals(605,h.duration);assertEquals("10:05",HighlightCatalog.duration(h.duration!!))
        assertTrue(h.image.startsWith("https://i3.ytimg.com/"));assertEquals("https://www.youtube.com/watch?v=$id",h.watchUrl)
        assertTrue(runCatching{HighlightCatalog.parse(feed(channel=HighlightCatalog.sources.last().channel),src,now)}.isFailure)
        assertTrue(HighlightCatalog.parse(feed(title="Buy merch today"),src,now).isEmpty())
        assertTrue(HighlightCatalog.parse(feed(vid="not-an-id"),src,now).isEmpty())
        assertNull(HighlightCatalog.parse(feed().replace("duration=\"605\"",""),src,now).single().duration)
    }
    @Test fun pacificGroupsRankingAndDuplicates(){
        val h=HighlightCatalog.parse(feed(),src,now).single()
        val older=HighlightCatalog.parse(feed(date="2026-12-06T07:59:59Z",vid="zBCd0123456"),src,now).single()
        val analysis=h.copy(id="bBCd0123456",title="Postgame analysis",priority=2,published=now)
        val (today,recent)=HighlightCatalog.catalog(listOf(analysis,h,h,h.copy(id="qBCd0123456"),older),"NFL",now)
        assertEquals(listOf(h,analysis),today);assertEquals(listOf(older),recent)
        assertTrue(HighlightCatalog.catalog(today,"MLB",now).top.isEmpty())
        assertEquals(listOf(SportsCatalog.ALL,SportsCatalog.DAY,FIGHT,HIGHLIGHTS),HighlightCatalog.sidebar(listOf("NFL")).take(4))
    }
    @Test fun cacheRefreshBackoffAndMalformedResponse()=runBlocking {
        MockWebServer().use{server->
            server.start()
            var clock=now
            val ctx=RuntimeEnvironment.getApplication() as android.content.Context
            val store=HighlightStore(ctx,{server.url("/videos.xml").toString()},{clock})
            server.enqueue(MockResponse().setHeader("ETag","v1").setBody(feed()))
            assertEquals(1,store.refresh(src).clips.size)
            assertEquals(1,store.refresh(src).clips.size);assertEquals(1,server.requestCount)
            server.takeRequest()
            clock+=HighlightStore.TTL+1
            server.enqueue(MockResponse().setResponseCode(304))
            assertFalse(store.refresh(src).delayed);assertEquals("v1",server.takeRequest().getHeader("If-None-Match"))
            clock+=HighlightStore.TTL+1
            server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","1800"))
            assertTrue(store.refresh(src).delayed);assertEquals(1,store.refresh(src).clips.size);assertEquals(3,server.requestCount)
            clock+=1800001
            server.enqueue(MockResponse().setBody("<html>unavailable</html>"))
            assertTrue(store.refresh(src).delayed);assertEquals(id,store.cached(src).single().id)
        }
    }
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(sdk=[28],qualifiers="w960dp-h540dp-land-mdpi")
    @Test fun cachedCardLaunchAndFocusRestoration(){
        val ctx=RuntimeEnvironment.getApplication() as android.content.Context
        val time=System.currentTimeMillis()
        val prefs=ctx.getSharedPreferences("highlights-http-v1",0)
        val folder=File(ctx.cacheDir,"highlights-v1").apply{mkdirs()}
        for(s in listOf(src)){
            val entry=feed(date=java.time.Instant.ofEpochMilli(time-100).toString(),channel=s.channel).replace(Regex("<media:thumbnail[^>]*/>"),"")
            File(folder,s.channel).writeText(entry);prefs.edit().putLong(s.channel,time+600000).commit()
        }
        val t=System.nanoTime()
        val controller=Robolectric.buildActivity(HighlightsActivity::class.java).setup()
        val a=controller.get()
        val main=shadowOf(Looper.getMainLooper())
        fun awaitCard():View {
            val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20)
            while(System.nanoTime()<deadline){
                main.idle()
                a.window.decorView.findViewWithTag<View>(id)?.let{return it}
                Thread.sleep(4)
            }
            error("Cached card did not appear")
        }
        val card=awaitCard();println("Cached Highlights activity setup to card binding ms="+(System.nanoTime()-t)/1e6)
        val filter=a.window.decorView.findViewWithTag<View>("filter:NFL")
        filter.performClick();val selected=awaitCard()
        selected.isFocusableInTouchMode=true;selected.requestFocus();selected.performClick()
        val launch=shadowOf(a).nextStartedActivity
        assertEquals(HighlightPlayerActivity::class.java.name,launch.component?.className);assertEquals(id,launch.getStringExtra("id"))
        selected.performClick();assertNull(shadowOf(a).nextStartedActivity)
        shadowOf(a).receiveResult(launch,Activity.RESULT_FIRST_USER,Intent().putExtra("unavailableVideo",id))
        assertNull(shadowOf(a).nextStartedActivity)
        controller.pause().stop().restart().start().resume()
        controller.visible().windowFocusChanged(true)
        val restored=awaitCard();main.idle()
        assertTrue(restored.isFocused)
        assertSame(restored,a.window.decorView.findFocus())
        assertTrue(children(a.window.decorView).any{it.contentDescription==SportsCatalog.DAY})
        assertTrue(card.contentDescription.contains("Highlights"))
        ctx.getSharedPreferences("highlight-progress",0).edit().putLong("restricted-"+id,Long.MAX_VALUE).commit()
        restored.performClick()
        assertNull(shadowOf(a).nextStartedActivity)
        assertTrue(children(a.window.decorView).filterIsInstance<TextView>().any{it.text.contains("unavailable inside NITEOWL")})
        controller.pause().stop().destroy()
    }
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Config(sdk=[28],qualifiers="w960dp-h540dp-land-mdpi")
    @Test fun teamRailsAndViewAllExcludeOtherGamesAndNeverFallBack(){
        val ctx=RuntimeEnvironment.getApplication() as android.content.Context
        val date=java.time.Instant.ofEpochMilli(System.currentTimeMillis()-1000).toString()
        fun entry(name:String,video:String)=feed(name,date,video).substringAfter("<entry>").substringBefore("</entry>")
        val cached=feed(date=date).substringBefore("<entry>")+
            "<entry>"+entry("Bills vs Jets | Game Highlights","qBCd0123456")+"</entry>"+
            "<entry>"+entry("Vikings vs Patriots | Game Highlights",id)+"</entry>"+
            "<entry>"+entry("New England Patriots at Miami Dolphins | Highlights","zBCd0123456")+"</entry></feed>"
        val folder=File(ctx.cacheDir,"highlights-v1").apply{mkdirs()}
        File(folder,src.channel).writeText(cached)
        val main=shadowOf(Looper.getMainLooper())
        fun checkClub(name:String,abbr:String,empty:Boolean){
            val launch=Intent(ctx,HighlightsActivity::class.java)
                .putExtra("highlights-competition","NFL").putExtra("highlights-club",name).putExtra("highlights-code",abbr)
            val controller=Robolectric.buildActivity(HighlightsActivity::class.java,launch).setup()
            val a=controller.get()
            try{
                val root=a.window.decorView
                fun tagged(tag:String)=root.findViewWithTag<View>(tag)
                fun await(check:()->Boolean){
                    val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(20)
                    while(System.nanoTime()<end){
                        main.idle()
                        assertNull(tagged("qBCd0123456"))
                        if(check())return
                        Thread.sleep(8)
                    }
                    fail("Team highlights did not settle for "+name)
                }
                assertTrue((tagged("team-highlights") as TextView).text.contains(name))
                assertNull(tagged("filter:All Highlights"))
                if(empty){
                    await{children(root).filterIsInstance<TextView>().any{it.text.contains("No recent verified highlights for "+name)}}
                    assertNull(tagged(id))
                    assertNull(tagged("zBCd0123456"))
                }else{
                    await{tagged(id)!=null && tagged("zBCd0123456")!=null}
                    for(section in 0..1){
                        tagged("view-all:"+section).performClick()
                        main.idle()
                        val list=children(root).filterIsInstance<android.widget.GridView>().single()
                        assertEquals(1,list.adapter.count)
                        assertTrue((list.adapter.getItem(0) as Highlight).id in setOf(id,"zBCd0123456"))
                        a.onBackPressed()
                    }
                    controller.pause().stop().restart().start().resume()
                    await{tagged(id)!=null && tagged("zBCd0123456")!=null}
                }
            }finally{controller.pause().stop().destroy()}
        }
        checkClub("New England Patriots","NE",false)
        checkClub("Kansas City Chiefs","KC",true)
    }
    @Test fun publisherBlockStaysInAppAndSkipsWebViewOnNextVisit(){
        val ctx=RuntimeEnvironment.getApplication() as android.content.Context
        val intent=Intent(ctx,HighlightPlayerActivity::class.java).putExtra("id",id)
        for(code in listOf(101,150)){
            val prefs=ctx.getSharedPreferences("highlight-progress",0)
            prefs.edit().clear().commit()
            val first=Robolectric.buildActivity(HighlightPlayerActivity::class.java,intent).setup()
            val player=first.get()
            assertTrue(children(player.window.decorView).any{it is android.webkit.WebView})
            player.playerError(code);player.playerError(code)
            assertEquals(Activity.RESULT_FIRST_USER,shadowOf(player).resultCode)
            val target=shadowOf(player).resultIntent
            assertEquals(id,target.getStringExtra("unavailableVideo"))
            assertNull(shadowOf(player).nextStartedActivity)
            assertTrue(player.isFinishing)
            first.pause().stop().destroy()
            val again=Robolectric.buildActivity(HighlightPlayerActivity::class.java,intent).create()
            assertFalse(children(again.get().window.decorView).any{it is android.webkit.WebView})
            assertEquals(id,shadowOf(again.get()).resultIntent.getStringExtra("unavailableVideo"))
            again.destroy()
            prefs.edit().putLong("restricted-"+id,1L).commit()
            val expired=Robolectric.buildActivity(HighlightPlayerActivity::class.java,intent).setup()
            assertNull(shadowOf(expired.get()).nextStartedActivity)
            assertTrue(children(expired.get().window.decorView).any{it is android.webkit.WebView})
            expired.pause().stop().destroy()
        }
    }
    @Test fun playerAcceptsOnlyVideoIdsAndNeverOffersExternalPlayback(){
        val ctx=RuntimeEnvironment.getApplication() as android.content.Context
        val bad=Robolectric.buildActivity(HighlightPlayerActivity::class.java,Intent().putExtra("id","https://example.invalid/")).setup()
        assertTrue(bad.get().isFinishing);bad.pause().stop().destroy()
        val player=Robolectric.buildActivity(HighlightPlayerActivity::class.java,Intent(ctx,HighlightPlayerActivity::class.java).putExtra("id",id)).setup()
        val a=player.get()
        assertTrue(a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN!=0)
        val web=children(a.window.decorView).filterIsInstance<android.webkit.WebView>().single()
        val buttons=children(a.window.decorView).filterIsInstance<TextView>().toList()
        assertFalse(buttons.any{it.text.contains("Open in YouTube")})
        val back=buttons.single{it.text=="Back"}
        for(state in listOf(-1,3,5)){a.playbackState(state);assertEquals(0f,web.alpha,0f);assertFalse(back.isShown)}
        a.playbackState(1);assertEquals(1f,web.alpha,0f)
        assertTrue(back.isShown)
        back.performClick()
        assertTrue(a.isFinishing);assertNull(shadowOf(a).nextStartedActivity)
        player.pause().stop().destroy()
    }
}
