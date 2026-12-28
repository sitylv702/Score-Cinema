package com.niteowltv.player

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class IflEventPostersTest {
    private val url="https://www.ifltv.com/new-events-1"
    private val image="https://images.squarespace-cdn.com/content/v1/fixture/event-poster.jpeg"
    private fun row(date:String,artLabel:String="Gala")="""
    <li class="list-item"><div class="list-item-media"><img alt="$artLabel" data-src="$image"></div>
    <h2 class="list-item-content__title">Gala</h2><div class="list-item-content__description">
    <p>$date - Promoter - Arena, Monaco</p><p>Fighter One (8-1) vs Fighter Two (9-0)</p>
    <p>Another One (4-2) vs Another Two (6-1) - Title bout</p><p>Unknown vs TBA</p></div></li>"""
    @Test fun artworkIsBoundToDatedCardAndItsPublishedUndercard(){
        val doc=Jsoup.parse("<h1>December 2026</h1><ul>"+row("Saturday 12th December")+row("Tuesday 1st January")+row("Sunday 13th December","Advertisement")+"</ul>",url)
        val cards=IflEventPosters.cards(doc)
        assertEquals(listOf("Fighter One vs Fighter Two","Another One vs Another Two"),cards.map{it.name})
        assertTrue(cards.all{it.images==listOf(image) && it.date==listOf("2026-12-12") && it.zone.id=="Europe/Monaco"})
    }
}
