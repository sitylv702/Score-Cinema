package com.niteowltv.player

import android.app.AlertDialog
import android.os.Looper
import android.view.*
import android.widget.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class InAppSports342Test {
    private val knights=Side("Vegas Golden Knights","VGK",teamId="37",record="2-1")
    private val now=GameCalendar.instant("2026-12-12T23:10:00Z")!!
    private fun headline(url:String,premium:Boolean=false):SportsDesk.Headline{
        val report=JSONObject("""{"articles":[{"headline":"Test news","published":"2026-12-12T22:00:00Z",
          "categories":[{"team":{"id":"37","displayName":"Vegas Golden Knights"}}],"premium":$premium,
          "links":{"web":{"href":"$url"}},"description":"<p>Test <b>summary</b></p>"}]}""")
        return SportsDesk.news(report,knights,now).single()
    }
    @Test fun storyNavigationRestrictedToPublisherContent(){
        val safe="https://www.espn.com/nhl/story/_/id/42/team"
        assertEquals(safe,headline(safe+"?other=value#section").source)
        assertNull(headline(safe,true).source)
        for(url in listOf("intent://sports","file:///foo","javascript:alert(1)","https://espn.com.invalid/story/",
            "https://host@www.espn.com/story/","https://espn.com:8443/story/1","https://www.espn.com/nhl/")){
            val row=headline(url)
            assertNull(row.source)
            assertEquals("Test summary",row.summary)
        }
    }
    @Test fun articleUsesOnlyBodyTextAndNeverRendersMarkup(){
        val html="""<nav>More</nav><article><div class="article-body"><p>First &amp; second</p>
            <aside><p>More stories</p></aside><script>alert(1)</script><p>Third <a href="intent://app">line</a></p>
            <iframe src="https://example.invalid"></iframe></div></article><p>Advertisement</p>"""
        assertEquals("First & second\n\nThird line",SportsDesk.articleText(html))
        assertEquals("",SportsDesk.articleText("<nav><p>Unrelated</p></nav>"))
    }
    @Test fun statisticsRespectTeamIdentityAndOnlyDisplayRealValues(){
        val data=JSONObject("""{"team":{"id":"37","displayName":"Vegas Golden Knights"},"results":{"splits":{
            "categories":[{"displayName":"Scoring","stats":[{"displayName":"Goals","value":5},
            {"displayName":"Power play","displayValue":"12.5%"},{"name":"Losses","value":0},{"displayName":"Missing"}]}]}}}""")
        assertEquals("Scoring\nGoals  •  5\nPower play  •  12.5%\nLosses  •  0",SportsDesk.statistics(data,knights).single())
        assertTrue(SportsDesk.statistics(data,knights.copy(teamId="1")).isEmpty())
        assertTrue(SportsDesk.statistics(JSONObject(),knights).isEmpty())
    }
    private fun View.views():Sequence<View> = sequence{
        yield(this@views)
        if(this@views is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).views())
    }
    private fun menu():AlertDialog=ShadowAlertDialog.getLatestAlertDialog()
    private fun rows():List<String>{
        val list=menu().listView
        return (0 until list.adapter.count).map{(list.adapter.getView(it,null,list) as TextView).text.toString()}
    }
    private fun choose(text:String){
        val list=menu().listView
        val index=rows().indexOfFirst{it.contains(text)}
        assertTrue(text,index>=0)
        list.performItemClick(list.adapter.getView(index,null,list),index,index.toLong())
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun texts()=menu().window!!.decorView.views().filterIsInstance<TextView>().map{it.text.toString()}.toList()
    private fun inside(block:(CommandCenter)->Unit){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get()
        try{
            controller.windowFocusChanged(true)
            block(host.director.desk)
            assertNull(shadowOf(host).nextStartedActivity)
        }finally{host.director.desk.close();controller.pause().stop().destroy()}
    }
    @Test fun teamMenuConsolidatesDuplicateLinksAndKeepsClubhouseInApp()=inside{desk->
        val page=TeamPage(knights,"Test standing",listOf("Home  •  1-0"),emptyList(),emptyList())
        desk.showTeam("NHL",knights,page){}
        val items=rows()
        assertEquals(1,items.count{it.startsWith("Roster")})
        assertEquals(1,items.count{it.startsWith("Schedule")})
        assertTrue(items.containsAll(listOf("Statistics","Injuries","Team news","Clubhouse","Sports Highlights")))
        assertFalse(items.any{it.contains("↗") || it.contains("ESPN") || it.contains("Replay IQ")})
        choose("Clubhouse")
        assertTrue(texts().any{it.contains("Test standing") && it.contains("Home  •  1-0")})
        menu().cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(items,rows())
    }
    @Test fun teamHighlightsOpenForSelectedClubAndBackReturnsToTeam(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get()
        try{
            controller.windowFocusChanged(true)
            val pats=Side("New England Patriots","NE",teamId="17")
            for((league,team) in listOf("NFL" to pats,"NHL" to knights)){
                host.director.desk.showTeam(league,team,null){}
                val before=rows()
                choose("Sports Highlights")
                val launch=shadowOf(host).nextStartedActivity
                assertEquals(HighlightsActivity::class.java.name,launch.component?.className)
                val scope=HighlightsActivity.teamSelection(launch)!!
                assertEquals(team.name,scope.name)
                assertEquals(team.short,scope.code)
                assertEquals(league,scope.league)
                shadowOf(host).receiveResult(launch,android.app.Activity.RESULT_CANCELED,android.content.Intent())
                shadowOf(Looper.getMainLooper()).idle()
                assertEquals(before,rows())
                assertTrue(texts().contains(team.name))
            }
            host.directorHighlights()
            assertNull(HighlightsActivity.teamSelection(shadowOf(host).nextStartedActivity))
        }finally{host.director.desk.close();controller.pause().stop().destroy()}
    }
    @Test fun injuryNotesOpenAndBackReturnsToFilteredRoster()=inside{desk->
        val people=listOf(SportsDesk.Person("Player One","C",listOf("Questionable")),SportsDesk.Person("Player Two","D",emptyList()))
        desk.roster(knights.name,people,true){}
        val only=rows()
        assertTrue(only.single().contains("Player One"))
        choose("Player One")
        assertTrue(texts().contains("C\n\nQuestionable"))
        menu().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(only,rows())
    }
    private fun readerScenario(full:Boolean)=inside{desk->
        val story=headline("https://example.invalid").copy(text=if(full)"Opening line\n\nClosing line" else "")
        desk.newsList(knights.name,listOf(story)){}
        val initial=rows()
        choose("Test news")
        val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8)
        val body=if(full)"Closing line" else "Summary\n\nTest summary"
        while(System.nanoTime()<end && texts().none{it.contains(body)}){
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertTrue(texts().any{it.contains(body)})
        val reader=menu().window!!.decorView.views()
        assertTrue(reader.none{it is android.webkit.WebView})
        assertTrue(reader.filterIsInstance<TextView>().none{it.urls.isNotEmpty()})
        menu().cancel()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(initial,rows())
    }
    @Test fun newsOpensAsNativeTextAndReturnsToList()=readerScenario(true)
    @Config(sdk=[28],qualifiers="port")
    @Test fun phoneMarksIncompleteNewsAsSummaryAndNeverOpensBrowser()=readerScenario(false)
}
