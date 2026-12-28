package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class GameDayTest {
    private val start=GameCalendar.instant("2025-11-02T09:15:00Z")!!
    private val event=Match("1","NFL",start,Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),"in","3rd",listOf("CBS"))
    private fun channel(name:String,group:String)=Station(name,group,name,"http://fixture.invalid/"+name)
    private val sports=channel("CBS HD","Local")
    private val movie=channel("PPV Movies 2","Events")
    @Test fun vegasMidnightAndDst(){
        assertEquals("20251102 01:15 PST",GameCalendar.format(start,"yyyyMMdd HH:mm z"))
        assertEquals("20251101",GameCalendar.format(GameCalendar.instant("2025-11-02T06:59Z")!!,"yyyyMMdd"))
        assertEquals("20251103 12:00",GameCalendar.format(GameCalendar.shift(start,1),"yyyyMMdd HH:mm"))
    }
    @Test fun noMovieOrNetworkOnlyMatches(){
        val game=Show(start,start+10800000,"NFL Football","Sports","New England Patriots at Buffalo Bills")
        val air=GameBroadcasts.candidates(listOf(sports,movie),mapOf(sports.key to listOf(game,game.copy(title="CBS News",category="News",description="")),movie.key to listOf(game)),start)
        assertEquals(listOf(sports),GameBroadcasts.matches(event,air).map{it.station})
        assertTrue(GameBroadcasts.matches(event,air.filter{it.show.title=="CBS News"}).isEmpty())
        assertTrue(GameBroadcasts.matches(event.copy(start=start+86400000),air).isEmpty())
    }
    @Test fun boxingNeedsAnExplicitSportsListing(){
        val box=channel("Arena","Sports")
        val bout=Show(start,start+3600000,"Boxing: Fighter One vs Fighter Two","Boxing")
        val film=bout.copy(title="Movie: Fighter Three vs Fighter Four",category="Movies")
        val air=GameBroadcasts.candidates(listOf(box),mapOf(box.key to listOf(bout,film)),start)
        val events=GameBroadcasts.guideEvents(air,start)
        assertEquals(1,events.size);assertEquals("Boxing",events.single().league);assertEquals("epg",events.single().state)
    }
    @Test fun scoreboardUsesCompetitionStartStatusAndParticipantScores(){
        val raw="""{"events":[{"competitions":[{"id":"m1","date":"2025-11-02T09:15Z","status":{"type":{"state":"post","shortDetail":"Final"}},"competitors":[{"homeAway":"home","team":{"displayName":"Buffalo Bills","abbreviation":"BUF"},"score":"14"},{"homeAway":"away","team":{"displayName":"New England Patriots","abbreviation":"NE","logo":"https://example.invalid/logo"},"score":"17"}]}]}]}"""
        val game=Scoreboards.parse("NFL",raw).single();assertEquals("NE",game.first.short);assertEquals("17",game.first.score);assertEquals("post",game.state);assertEquals(start,game.start)
    }
    @Test fun validEmptyScheduleIsCachedAndFailureIsDistinguished()=runBlocking {
        val temp=Files.createTempDirectory("games-test").toFile()
        try{
            val calls=AtomicInteger()
            val store=ScheduleStore(temp){calls.incrementAndGet();"""{"events":[]}"""}
            assertEquals(0,store.load(start).unavailable)
            val newStore = ScheduleStore(temp) { error("Cached display attempted network access") }
            val readStart = System.nanoTime()
            val cached = newStore.cached(start)
            val readEnd = System.nanoTime()
            assertNotNull(cached)
            assertTrue(cached!!.events.isEmpty())
            assertNotNull(newStore.cached(start))
            println("Game Day cached empty schedule, ms: disk=" + (readEnd-readStart)/1e6 +
                " repeat=" + (System.nanoTime()-readEnd)/1e6)
            val first=calls.get();assertTrue(first>0);store.load(start);assertEquals(first,calls.get())
            temp.listFiles()!!.single().listFiles()!!.forEach{it.setLastModified(1)}
            val stale=ScheduleStore(temp){throw java.io.IOException()}.load(start)
            assertTrue(stale.stale);assertTrue(stale.events.isEmpty())
        }finally{temp.deleteRecursively()}
        Unit
    }
    @Test fun localGuideAcceptsAliasesAndRejectsOtherGames(){
        val slot=Show(start,start+3600000,"NE @ BUF","")
        fun matched(show:Show)=GameBroadcasts.matches(event,GameBroadcasts.candidates(listOf(sports),mapOf(sports.key to listOf(show)),start)).isNotEmpty()
        assertTrue(matched(slot));assertTrue(matched(slot.copy(title="Pats vs Bills")))
        assertFalse(matched(slot.copy(title="NE @ NYJ")));assertFalse(matched(slot.copy(title="Replay NE @ BUF")))
    }
    @Test fun dedicatedFeedRequiresOpponentsOnDifferentSides(){
        fun accepts(name:String)=GameBroadcasts.Teams(event).feed(channel(name,"Event feeds"))
        assertTrue(accepts("NFL 04 | NE @ BUF HD"));assertTrue(accepts("Buffalo Bills vs Pats"))
        assertFalse(accepts("NE BUF vs NYJ"));assertFalse(accepts("NE @ BUF post-game"));assertFalse(accepts("CBS HD"))
    }
    @Test fun regionalNetworkExpandsCandidatesOnly(){
        val rsn=channel("New England Sports Network HD","Regional")
        assertEquals(listOf(rsn),GameBroadcasts.networkCandidates(listOf("NESN"),listOf(sports,rsn)))
        assertFalse(GameBroadcasts.Teams(event).feed(rsn))
    }
    @Test fun clockAndZeroScoreStayWithTheirTeams(){
        val raw="""{"events":[{"competitions":[{"date":"2025-11-02T09:15Z","status":{"type":{"state":"in","shortDetail":"In Progress"},"period":3,"displayClock":"8:24"},"competitors":[{"homeAway":"home","team":{"displayName":"Buffalo Bills","abbreviation":"BUF"},"score":{"displayValue":"0"}},{"homeAway":"away","team":{"displayName":"New England Patriots","abbreviation":"NE","nickname":"Pats"},"score":17}]}]}]}"""
        val g=Scoreboards.parse("NFL",raw).single()
        assertEquals("0",g.second.score);assertEquals("17",g.first.score);assertEquals("Q3 · 8:24",g.detail)
        assertTrue("Pats" in g.first.aliases)
    }
    @Test fun indexedDedicatedFeedsPreserveMatching(){
        val channels=listOf("NE @ BUF","Buffalo Bills vs Pats","NE BUF vs NYJ","NE @ BUF post-game","CBS HD","NE @ BUF Movie").map{channel(it,"Event feeds")}
        val teams=GameBroadcasts.Teams(event)
        assertEquals(listOf(channels[0],channels[1]),GameBroadcasts.namedFeeds(channels).filter{teams.feed(it)}.map{it.station})
        assertEquals(channels.filter{teams.feed(it)},GameBroadcasts.namedFeeds(channels).filter{teams.feed(it)}.map{it.station})
    }

    @Test fun selectedLeaguePublishesBeforeLastRequestAndNeedsNoIptv()=runBlocking {
        val dir=Files.createTempDirectory("progressive-games").toFile()
        val calls=java.util.concurrent.atomic.AtomicInteger()
        var first=0
        try{
            val store=ScheduleStore(dir){url->
                calls.incrementAndGet()
                if(url.contains("soccer/esp.1"))"""{"events":[{"competitions":[{"id":"1","date":"2025-11-02T09:15Z","competitors":[{"team":{"displayName":"Fixture A"}},{"team":{"displayName":"Fixture B"}}]}]}]}"""
                else """{"events":[]}"""
            }
            val slate=store.load(start,setOf("La Liga")){if(first==0 && it.events.isNotEmpty())first=calls.get()}
            assertTrue(first in 1 until calls.get());assertEquals(1,slate.events.size)
            assertEquals("Soccer",Scoreboards.sport(slate.events.single().league))
            assertNull(slate.events.single().listing)
        }finally{dir.deleteRecursively()}
        Unit
    }
}
