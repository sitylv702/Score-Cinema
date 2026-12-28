package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class UltraCoverageTest {
    private val eventTime=HighlightFreshness.instant("2026-12-13T02:00:00Z")!!
    private val f=Fight("wwe-x","WWE Wrestlepalooza (2026)","WWE",eventTime,"UPCOMING")
    private val url="https://www.thesmackdownhotel.com/events-results/ppv-special/wwe-wrestlepalooza-2026"
    private fun page(date:String,image:String)=
        """<html><head><meta property="og:image" content="https://www.thesmackdownhotel.com/images/wrestling/events/wwe/$image"></head><body><div class="page-header"><div class="date-location">$date | Las Vegas, Nevada</div><h1>WWE Wrestlepalooza (2026)</h1></div><div class="match-wrestlers"><div class="winning-side"><span class="wrestler-name">First</span></div><div class="losing-side"><span class="wrestler-name">Second</span></div></div></body></html>"""
    @Test fun exactEventAndDateBeforeImageOrSupplement(){
        val html=page("December 12, 2026","wrestlepalooza-2026.jpg")
        val listing=FightPosters.parse(f,url,html)!!
        assertTrue(listing.url.endsWith("wrestlepalooza-2026.jpg"))
        assertEquals("First",listing.bouts.single().a.name)
        assertNull(FightPosters.parse(f,url,page("December 11, 2026","wrestlepalooza-2026.jpg")))
        assertNull(FightPosters.parse(f,url.replace("thesmackdownhotel","unapproved"),html))
        assertNull(FightPosters.parse(f.copy(title="WWE SummerSlam"),url,html))
        assertTrue(FightPosters.parse(f,url,page("December 12, 2026","placeholder.jpg"))!!.url.isEmpty())
        assertEquals(1,FightPosters.merge(listing.bouts,listing.bouts.map{it.copy(a=it.b,b=it.a)}).size)
    }
    @Test fun leagueChannelDirectoryDoesNotClassifyCurrentGameAsArchival(){
        val game=Match("NFL/test","NFL",eventTime,Side("Houston Texans","HOU"),Side("Pittsburgh Steelers","PIT"),"post","Final",emptyList())
        val title="Houston Texans vs Pittsburgh Steelers Game Highlights | 2026 NFL Season Week 13"
        val details="Check out our other channels:\nNFL Throwback http://www.youtube.com/nflvault"
        assertEquals(eventTime,HighlightFreshness.verify(title,details,"",eventTime+10800000,eventTime+14400000,"NFL",listOf(game),complete=true))
        assertNull(HighlightFreshness.verify(title,"Classic replay from the archive.\n"+details,"",eventTime+10800000,eventTime+14400000,"NFL",listOf(game),complete=true))
        assertNull(HighlightCatalog.rank("Texans vs Steelers SNF Recap | NFL Daily","NFL"))
    }
    @Test fun packagesAheadOfCondensedAndIndividualAndNoTalk(){
        assertEquals(0,HighlightCatalog.rank("Bills vs Patriots | Extended Highlights","NFL"))
        assertEquals(1,HighlightCatalog.rank("Bills vs Patriots | Full Game Highlights","NFL"))
        assertEquals(2,HighlightCatalog.rank("Alvarez vs Smith | Fight Highlights","Boxing"))
        assertEquals(3,HighlightCatalog.rank("Bills vs Patriots | Condensed Game","NFL"))
        assertEquals(4,HighlightCatalog.rank("Top plays of the week","NFL"))
        assertNull(HighlightCatalog.rank("Podcast: Patriots game highlights reaction","NFL"))
        assertEquals(mapOf("NFL" to 32,"NBA" to 30,"NHL" to 32,"MLB" to 30),HighlightCoverage.teams.mapValues{it.value.size})
        val g=HighlightGame("NFL/1","NFL","Buffalo Bills","New England Patriots")
        val s=HighlightCatalog.sources.first()
        val a=Highlight("aBC12345678","Bills vs Patriots · Extended Highlights",s,eventTime,"",610,0,null,eventTime,g)
        val b=a.copy(id="zBC12345678",title="Bills top plays",priority=4)
        assertEquals(listOf(a),HighlightCatalog.catalog(listOf(b,a),"NFL",eventTime+100).top)
    }
}
