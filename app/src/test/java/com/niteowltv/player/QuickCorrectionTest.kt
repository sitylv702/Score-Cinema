package com.niteowltv.player

import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class QuickCorrectionTest {
    private val source=HighlightCatalog.sources.first()
    private fun time(s:String)=Instant.parse(s).toEpochMilli()
    private fun views(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(views(v.getChildAt(i)))
    }

    @Test fun midnightFallbackHandlesBothDstBoundariesAndHasNoDuplicateCards(){
        for((midnight,next) in listOf("2026-03-08T08:00:00Z" to "2026-03-09T07:00:00Z",
                                      "2026-11-01T07:00:00Z" to "2026-11-02T08:00:00Z")){
            val m=time(midnight)
            assertEquals(m,HighlightFreshness.nextPacificMidnight(m-1))
            assertEquals(time(next),HighlightFreshness.nextPacificMidnight(m))
            val clips=(1..12).map{Highlight(it.toString(),"Game $it",source,m-1,"",null,0,eventAt=m-it)}
            val before=HighlightCatalog.catalog(clips,"NFL",m-1)
            assertFalse(before.latest);assertEquals(clips.take(8),before.top);assertEquals(clips.drop(8),before.recent)
            val after=HighlightCatalog.catalog(clips+clips,"NFL",m)
            assertTrue(after.latest);assertEquals(clips.take(8),after.top);assertEquals(clips.drop(8),after.recent)
            val fresh=clips.first().copy(id="new",title="New matchup",published=m,eventAt=m,periodStart=m)
            val resumed=HighlightCatalog.catalog(clips+fresh,"NFL",m)
            assertFalse(resumed.latest);assertEquals(listOf(fresh),resumed.top);assertEquals(clips,resumed.recent)
            assertTrue(HighlightCatalog.catalog(clips,"NFL",m+HighlightFreshness.WINDOW).top.isEmpty())
        }
    }

    @Test fun verifiedScheduleProofSurvivesRestartAndPartialFeedUntilEventExpires(){
        val now=time("2026-12-07T08:05:00Z")
        val played=now-7200000
        val match=Match("one","NFL",played,Side("Buffalo Bills","BUF"),Side("New England Patriots","NE"),"post","Final",emptyList())
        val raw="""<feed><yt:channelId>${source.channel}</yt:channelId><entry><yt:videoId>uBCd0123456</yt:videoId><title>Bills vs Patriots | Game Highlights</title><published>2026-12-07T08:00:00Z</published></entry></feed>"""
        fun doc(xml:String)=Jsoup.parse(xml,"",Parser.xmlParser())
        val feed=doc(raw)
        assertTrue(HighlightCatalog.parse(feed,source,now,emptyList()).isEmpty())
        val clip=HighlightCatalog.parse(feed,source,now,listOf(match)).single()
        val dir=File(RuntimeEnvironment.getApplication().cacheDir,"proof").apply{mkdirs()}
        fun cache()=VerifiedHighlightFeed(dir,source)
        assertEquals(listOf(clip),cache().update(feed,listOf(clip),now,false,listOf(match)))
        assertEquals(listOf(clip),cache().cached(now+100))
        assertEquals(listOf(clip),cache().update(feed,emptyList(),now+200,true,emptyList()))
        assertEquals(listOf(clip),cache().update(doc(raw.substringBefore("<entry>")+"</feed>"),emptyList(),now+300,true,emptyList()))
        assertTrue(cache().cached(played+HighlightFreshness.WINDOW)!!.isEmpty())
        val recycled=doc(raw.replace("Game Highlights","Classic Game Highlights"))
        assertTrue(cache().update(recycled,emptyList(),now+400,true,emptyList()).isEmpty())
        assertTrue(cache().cached(now+500)!!.isEmpty())
    }

    @Test fun latestHeadingAndViewAllTrackTheActualTopShelf(){
        val controller=Robolectric.buildActivity(HighlightsActivity::class.java).create()
        val activity=controller.get()
        val now=System.currentTimeMillis()
        val yesterday=now-36*3600000L
        val clip=Highlight("aBCd0123456","Away vs Home | Highlights",source,now,"",null,0,eventAt=yesterday)
        val type=HighlightsActivity::class.java
        @Suppress("UNCHECKED_CAST")
        val clips=type.getDeclaredField("clips").apply{isAccessible=true}.get(activity) as MutableMap<String,List<Highlight>>
        val render=type.getDeclaredMethod("render").apply{isAccessible=true}
        clips[source.channel]=listOf(clip)
        render.invoke(activity)
        fun labels()=views(activity.window.decorView).filterIsInstance<TextView>().map{it.text.toString()}.toList()
        assertTrue("LATEST HIGHLIGHTS" in labels())
        activity.window.decorView.findViewWithTag<View>("view-all:0").performClick()
        assertTrue("‹  Latest Highlights" in labels())
        clips[source.channel]=listOf(clip,clip.copy(id="bBCd0123456",title="New game highlights",eventAt=now,periodStart=now))
        render.invoke(activity)
        assertTrue("‹  Today's Highlights" in labels())
        activity.onBackPressed()
        assertTrue("TOP HIGHLIGHTS — TODAY" in labels())
        controller.destroy()
    }

    @Test fun fightPanelsEachRenderOneFallbackAndKeepMatchupInformation(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).create()
        val host=controller.get()
        host.stopped=true
        val fight=Fight("ufc-test","Championship event","UFC",System.currentTimeMillis()+3600000,"UPCOMING","Test Arena",
            listOf(Bout("bout",Side("First Fighter","FF","https://example.invalid/a"),Side("Second Fighter","SF","https://example.invalid/b"),"Main event","Lightweight","","")),
            "https://example.invalid/poster")
        val screen=FightScreen(host){}
        fun field(name:String)=FightScreen::class.java.getDeclaredField(name).apply{isAccessible=true}
        field("events").set(screen,listOf(fight));field("selected").set(screen,fight.id)
        FightScreen::class.java.getDeclaredMethod("build").apply{isAccessible=true}.invoke(screen)
        for(name in listOf("hero","card","strip")){
            val nodes=views(field(name).get(screen) as View).toList()
            val image=nodes.filterIsInstance<ImageView>().single()
            assertTrue(image.drawable is NeutralFighter)
            assertEquals("UFC · "+fight.title,image.contentDescription)
            assertNull(image.getTag(R.id.logo_job))
            val labels=nodes.filterIsInstance<TextView>().joinToString(" "){it.text.toString()}
            if(name=="strip")assertTrue(labels.contains(fight.title)) else {
                assertTrue(labels.contains("First Fighter"));assertTrue(labels.contains("Second Fighter"))
            }
            if(name=="hero"){assertTrue(labels.contains(fight.venue));assertTrue(labels.contains("Lightweight"))}
        }
        assertTrue((FightLogo.view(host,"Matchroom Boxing").drawable as BitmapDrawable).bitmap.sameAs((host.getDrawable(R.drawable.sports_icon_7) as BitmapDrawable).bitmap))
        assertTrue(FightLogo.view(host,"PFL").drawable is NeutralFighter)
        controller.destroy()
    }
}
