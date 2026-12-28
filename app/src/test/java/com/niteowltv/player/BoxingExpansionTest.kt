package com.niteowltv.player

import android.graphics.Bitmap
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class BoxingExpansionTest{
    private val now=GameCalendar.instant("2026-12-06T12:00:00Z")!!
    private fun entry(day:String, status:String="CONFIRMED") = """
        BEGIN:VEVENT
        DTSTART:${day}T010000Z
        STATUS:$status
        SUMMARY:Boxing: North Alpha vs South Beta
        DESCRIPTION:North Alpha vs South Beta\, WBO/IBF titles\nTest Arena\nhttps://thecompanychronicle.com/fights/boxing-example
        BEGIN:VALARM
        DESCRIPTION:Reminder
        END:VALARM
        END:VEVENT
    """.trimIndent()
    @Test fun futureCardsSurviveMissingIptvAndNestedAlarm(){
        val f=BoxingDiscovery.parse(entry("20270310"),true).events.single()
        assertEquals("Test Arena",f.venue);assertTrue(f.card.single().weight.contains("titles"))
        assertEquals(listOf(f),FightData.visible(listOf(f,f),now))
        assertTrue(FightData.broadcasts(f,emptyList(),emptyMap(),now).isEmpty())
        assertTrue(FightData.visible(listOf(f,BoxingDiscovery.parse(entry("20270310","CANCELLED"),true).events.single()),now).isEmpty())
        assertTrue(FightData.visible(listOf(f.copy(state="FINAL")),now).isEmpty())
    }
    @Test fun separateNetworkMetadataAndListingVerification(){
        val today=BoxingDiscovery.parse(entry("20261220"),true).events.single()
        val duplicate=today.copy(id="other",promotion="Combat Calendar",broadcaster="Test Network")
        val f=FightData.visible(listOf(today,duplicate),now).single()
        assertEquals("Test Network",f.broadcaster);assertEquals("Dec 19 17:00",GameCalendar.format(f.start,"MMM d HH:mm"))
        val network=Station("Test Network","Boxing","t","https://example.invalid/1")
        assertTrue(FightData.broadcasts(f,listOf(network),emptyMap(),f.start-1000).isEmpty())
        val verified=Show(f.start-60000,f.start+99999,f.title,"Boxing")
        val guide=mapOf(network.key to listOf(verified))
        // A current listing alone is insufficient. The fight must also be verified live.
        assertTrue(FightData.broadcasts(f,listOf(network),guide,f.start-1000).isEmpty())
        val live=f.copy(state="LIVE",verifiedAt=f.start)
        assertEquals(network,FightData.broadcasts(live,listOf(network),guide,f.start).single().station)
    }
    @Test fun sanctionedUndercardDoesNotCreateAnotherEvent(){
        val f=BoxingDiscovery.parse(entry("20261220"),true).events.single()
        val bout=Bout("second",Side("West Fighter",""),Side("East Fighter",""),"Undercard","","","")
        val full=f.copy(card=f.card+bout)
        val sanction=f.copy(id="sanction",promotion="World Boxing Association",dateOnly=true,start=f.start+86400000L,
            title="West Fighter vs East Fighter",card=listOf(bout.copy(section="Sanctioned bout")))
        assertEquals(listOf(full),FightData.visible(listOf(sanction,full),now))
        assertEquals(listOf(sanction),FightData.visible(listOf(sanction),now))
    }
    @Test fun photographyRequiresIdentityAndLicense(){
        val bio=JSONObject().put("title","North Example").put("description","Professional boxer").put("pageprops",JSONObject().put("page_image_free","North_Example_portrait.jpg"))
        assertNotNull(FightPhotography.verifiedFilename("North Example",bio))
        assertNull(FightPhotography.verifiedFilename("South Example",bio))
        assertNull(FightPhotography.verifiedFilename("North Example",bio.put("description","American musician")))
        assertNull(FightPhotography.licensedPhoto("North Example","North Example",JSONObject()))
    }
    @Test fun promoterPosterBelongsToTheVerifiedEvent(){
        val page="https://www.matchroomboxing.com/events/alpha-vs-beta/"
        val shared="https://www.matchroomboxing.com/app/uploads/Social-Sharing-Image-Option-1.jpg.png"
        val eventArt="https://www.matchroomboxing.com/app/uploads/Alpha-Beta-BG.jpg"
        val html="""<meta property="og:title" content="Alpha vs Beta - Matchroom Boxing">
            <meta property="og:image" content="$shared">
            <section class="single-event-hero"><div class="background-image"><img data-src="$eventArt"></div></section>"""
        val doc=org.jsoup.Jsoup.parse(html,page)
        assertEquals(eventArt,PromotionSchedules.eventPoster(doc,"Alpha vs Beta"))
        assertEquals("",PromotionSchedules.eventPoster(doc,"Alpha vs Gamma"))
        doc.select(".background-image").remove()
        assertEquals("",PromotionSchedules.eventPoster(doc,"Alpha vs Beta"))
        assertFalse(FightArtworkPolicy.usable(shared))
    }
    @Test fun artworkDiskCacheAndBoundedRetry()=runBlocking{
        val host=Robolectric.buildActivity(PlayerActivity::class.java).get()
        val output=ByteArrayOutputStream()
        Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,output)
        var requests=0;var status=200
        val http=OkHttpClient.Builder().addInterceptor{chain->
            requests++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .body(output.toByteArray().toResponseBody("image/png".toMediaType())).build()
        }.build()
        val url="https://example.invalid/cache-fixture"
        assertNotNull(FightPhotography(host,http).bitmap(url));assertEquals(1,requests)
        assertNotNull(FightPhotography(host,http).bitmap(url));assertEquals(1,requests)
        host.cacheDir.resolve("fight-photography").listFiles()!!.forEach{it.setLastModified(1)}
        status=503
        val loader=FightPhotography(host,http)
        assertNotNull(loader.bitmap(url));assertEquals(3,requests)
        assertNotNull(loader.bitmap(url));assertEquals(3,requests)
        assertNull(loader.bitmap(url+"missing"));assertEquals(5,requests)
        assertNull(loader.bitmap(url+"missing"));assertEquals(5,requests)
    }
}
