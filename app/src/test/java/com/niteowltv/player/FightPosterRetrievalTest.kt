package com.niteowltv.player

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class FightPosterRetrievalTest {
    private val fight=Fight("fx","Cruz vs Smith","Combat Calendar",Instant.parse("2026-12-12T08:00:00Z").toEpochMilli(),"UPCOMING",dateOnly=true)
    private val src="https://www.boxingscene.com/schedule"
    private fun directory(date:String)=Jsoup.parse("""<script type="application/ld+json">{"@type":"CollectionPage","mainEntity":{"@type":"ItemList","itemListElement":[{"@type":"SportsEvent","name":"Paul Smith vs. Carlos Cruz","startDate":"$date","image":["https://cdn.example.test/bill-150x150.jpg","https://cdn.example.test/bill-1280x720.jpg"],"url":"https://www.boxingscene.com/events/published-bill"}]}}</script>""",src)
    @Test fun datedNestedPublisherBillingUsesLargerImageAndBothOpponents(){
        assertEquals("BOXING",FightPosters.group(fight))
        assertTrue(FightPosters.directory(fight,directory("2026-12-12")).single().url.endsWith("1280x720.jpg"))
        assertTrue(FightPosters.directory(fight,directory("2026-12-13")).isEmpty())
        assertTrue(FightPosters.directory(fight.copy(title="Lopez vs Smith"),directory("2026-12-12")).isEmpty())
    }
    @Test fun searchResultsAreLeadsAndAnArticleTimestampIsInsufficient(){
        val html="""<html><head><title>Cruz vs Smith official poster</title><meta property="og:type" content="article"><meta property="og:image" content="https://news.test/cruz-smith-poster.jpg"></head><body><main><time datetime="2026-12-12"></time><p>They have released the poster.</p></main></body></html>"""
        assertNull(FightPosters.parse(fight,"https://news.test/bill",html,true))
        assertEquals("https://news.test/cruz-smith-poster.jpg",FightPosters.parse(fight,"https://news.test/bill",html.replace("They have released the poster.","Cruz vs Smith takes place December 12, 2026."),true)?.url)
    }
}
