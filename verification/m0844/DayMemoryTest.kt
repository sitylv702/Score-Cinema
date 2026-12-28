package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Fixture channels only. Exercise the persistent, provider-scoped Game Day store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class DayMemoryTest {
    private val now=System.currentTimeMillis()
    private val source=Source("https://sports.invalid","fixture-user","fixture-pass")
    private val context get()=RuntimeEnvironment.getApplication()
    private fun memory(s:Source=source)=BroadcastMemory(context,s)
    private val game=Match("NFL/1","NFL",now-600000L,Side("New England Patriots","NE"),
        Side("Buffalo Bills","BUF"),"in","Second quarter",listOf("ESPN"),verifiedAt=now)
    private fun channel(id:String,name:String,group:String="Sports")=
        Station(name,group,id,"https://sports.invalid/fixture-user/fixture-pass/"+id)
    private val manual=channel("one","Regional Home 01")
    private val other=channel("two","Alternate Away 02")
    private val pool=listOf(other,manual)
    private fun guide(title:String,detail:String="")=mapOf(manual.key to
        listOf(Show(now-600000L,now+600000L,title,"Sports",detail)))

    @Test fun userSelectionPersistsWithoutGuideAndNeverBecomesUnrelatedEvidence(){
        memory().saveDay(game,manual,pool,emptyMap(),now)
        val fresh=memory()
        assertEquals(manual,fresh.dayFirst(game,pool.reversed(),emptyMap(),now)?.station)
        assertEquals(BroadcastMemory.DAY_CHOICE,fresh.dayFirst(game,pool,guide("No information"),now)?.segment)
        assertEquals(manual,fresh.dayFirst(game.copy(detail="Halftime"),pool,guide("Patriots vs Bills"),now)?.station)
        assertNull(fresh.first(game,pool,emptyMap(),now))
        assertNull(fresh.dayFirst(game,listOf(other),emptyMap(),now))
        assertNull(fresh.dayFirst(game,listOf(manual.copy(name="New slot")),emptyMap(),now))
        assertNull(fresh.dayFirst(game.copy(second=Side("Miami Dolphins","MIA")),pool,emptyMap(),now))
        assertNull(fresh.dayFirst(game.copy(start=game.start+60000L),pool,emptyMap(),now))
        assertNull(fresh.dayFirst(game.copy(id="NFL/2"),pool,emptyMap(),now))
        assertNull(fresh.dayFirst(game.copy(league="CFL"),pool,emptyMap(),now))
        assertNull(fresh.dayFirst(game,pool,emptyMap(),now+GuardianPro.FRESH_MS+1))
        assertNull(fresh.dayFirst(game.copy(state="post",end=now),pool,emptyMap(),now+GameFinish.WINDOW))
        assertEquals(manual,fresh.dayFirst(game.copy(state="post",end=now),pool,emptyMap(),now+GameFinish.WINDOW-1)?.station)
        assertNull(memory(source.copy(user="different")).dayFirst(game,pool,emptyMap(),now))
        val stored=context.getSharedPreferences("day-broadcast-memory-v1",0).all.toString()
        assertTrue(stored.isNotEmpty())
        for(secret in listOf("sports.invalid","fixture-user","fixture-pass",manual.name,game.first.name))
            assertFalse(stored.contains(secret))
    }

    @Test fun positiveContradictionSuppressesAutomaticRecallButDoesNotEraseSelection(){
        val m=memory()
        m.saveDay(game,manual,pool,emptyMap(),now)
        for(title in listOf("New England Patriots vs New York Jets","MIA @ BUF","NBA Basketball","Replay","Off Air")){
            assertNull(title,m.dayFirst(game,pool,guide(title),now))
        }
        assertNull(m.dayFirst(game,pool,guide("Live football","Miami Dolphins at Buffalo Bills"),now))
        assertEquals(manual,m.dayFirst(game,pool,guide("NFL Football","New England Patriots at Buffalo Bills"),now)?.station)
        assertEquals(manual,m.dayFirst(game,pool,emptyMap(),now)?.station)
        m.saveDay(game,other,pool,emptyMap(),now+5)
        m.saveDay(game,manual,pool,emptyMap(),now+1)
        assertEquals(other,memory().dayFirst(game,pool,emptyMap(),now+6)?.station)
    }

    @Test fun historyRanksFreshEvidenceOnlyAndNeverChangesLeaguePriorities(){
        val m=memory()
        val future=game.copy(id="NFL/next",second=Side("Miami Dolphins","MIA"))
        val guide=guide("New England Patriots vs Miami Dolphins")
        val top=channel("top","Game","PPV 8K")
        val labeled=channel("labeled","Game 8K")
        val lineup=pool+listOf(labeled,top)
        m.saveDay(game,manual,pool,emptyMap(),now)
        assertNull(m.dayFirst(future,lineup,emptyMap(),now))
        val matches=EventCoverage.games(future,lineup,lineup.associate{it.key to guide.getValue(manual.key)},now,true)
        assertEquals(listOf(top,labeled,manual,other),m.dayRank(future,matches,now).map{it.station})
        assertEquals(listOf(top,labeled,other,manual),m.rank(future,matches,now,false).map{it.station})
        assertFalse(m.dayRank(future,matches.filterNot{it.station==manual},now).any{it.station==manual})
        assertEquals(listOf(top,labeled,other,manual),m.dayRank(future,matches,now+31L*86400000).map{it.station})
    }

    @Test fun legacyChoicesStillRequireFreshProofAfterPlaylistReordering(){
        memory().save(game,manual,pool,true,now)
        val fresh=memory()
        assertNull(fresh.dayFirst(game,pool.reversed(),emptyMap(),now))
        assertEquals(manual,fresh.dayFirst(game,pool.reversed(),guide("New England Patriots vs Buffalo Bills"),now)?.station)
    }

    @Test fun recallAndLearnedTiersAcrossSports(){
        val leagues=Scoreboards.feeds.keys+listOf("Boxing","MMA","PFL","BKFC","ONE Championship","RIZIN",
            "Bellator","GLORY","WWE","AEW","MotoGP","Swimming","Cycling","Track and Field")
        for(league in leagues){
            val selected=game.copy(id=league+"/1",league=league)
            val m=memory()
            m.saveDay(selected,manual,pool,emptyMap(),now)
            val fresh=memory()
            assertEquals(league,manual,fresh.dayFirst(selected,pool.reversed(),emptyMap(),now)?.station)
            val next=selected.copy(id=league+"/2")
            assertNull(league,fresh.dayFirst(next,pool,emptyMap(),now))
            val first=channel("first","Game",if(league=="NBA")"NBA League Pass" else "PPV 8K")
            val second=channel("second","Game 8K","PPV")
            val college=when(league){
                "NCAA Football"->listOf(channel("college","Game 01","NCAAF PPV"))
                "NCAA Men","NCAA Women"->listOf(channel("college","Game 02","NCAA PPV"))
                else->emptyList()
            }
            val routes=(pool+college+listOf(second,first)).map{Broadcast(it,"Match")}
            val preferred=fresh.dayRank(next,routes,now).map{it.station}
            assertEquals(league,listOf(first,second)+college+listOf(manual,other),preferred)
        }
        println("DAY MEMORY provider isolation, reordered choices and priority tiers: "+leagues.size+" league fixtures")
    }
}
