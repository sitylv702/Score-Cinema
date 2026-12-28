package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class SportsPlayback337Test {
    private val now=1765641600000L
    private fun station(name:String)=Station(name,"Sports",name,"https://example.invalid/"+name.hashCode())
    private fun show(t:String)=Show(now-60000,now+60000,t,"Sports")
    private val f=Fight("ppv","UFC 501: Shore vs Grant","UFC",now+5*3600000L,"UPCOMING",
        card=listOf(Bout("p",Side("Ana Brook","Brook"),Side("Tess Drew","Drew"),"Preliminary card","","UPCOMING","")))
    private val game=Match("nfl/g","NFL",now-45000,Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),"in","Q1",listOf("CBS"),verifiedAt=now)
    @Test fun exactGameRejectsAnotherGameSameNetwork(){
        val a=station("CBS English HD");val b=station("CBS English FHD");val c=station("CBS Spanish 4K")
        val wrong=station("CBS West");val replay=station("Replay");val other=station("CBS")
        val title=show("NFL Patriots at Bills")
        val rows=EventCoverage.games(game,listOf(wrong,a,c,b,replay,other,b),mapOf(a.key to listOf(title),
            b.key to listOf(title),c.key to listOf(title),wrong.key to listOf(show("NFL Patriots at Jets")),
            replay.key to listOf(title)),now,true)
        assertEquals(listOf(c,b,a),rows.map{it.station})
        assertEquals("CBS",rows.first().network)
        assertEquals("4K",rows.first().resolution)
        assertEquals(a,EventCoverage.rank(rows,"NFL"){if(it==a.key)1 else -5}.first().station)
    }
    @Test fun noTeamOrNetworkFallback(){
        val s=station("CBS")
        assertTrue(EventCoverage.games(game,listOf(s),emptyMap(),now,true).isEmpty())
        assertTrue(EventCoverage.games(game,listOf(s),mapOf(s.key to listOf(show("NFL Patriots at Bills Highlights"))),now,true).isEmpty())
        assertTrue(EventCoverage.games(game.copy(state="post"),listOf(s),mapOf(s.key to listOf(show("Patriots vs Bills"))),now,true).isEmpty())
    }
    @Test fun activeGuideOverridesConflictingChannelName(){
        val s=station("Patriots vs Bills")
        assertTrue(EventCoverage.games(game,listOf(s),mapOf(s.key to listOf(show("Dolphins at Jets"))),now,true).isEmpty())
        assertTrue(EventCoverage.games(game,listOf(s),emptyMap(),now,false).isEmpty())
        assertEquals(s,EventCoverage.games(game,listOf(s),emptyMap(),now,true).single().station)
    }
    @Test fun earlyPrelimsMatchBeforeAdvertisedMainAndChangeAtBoundary(){
        val s=station("ESPN English HD")
        val next=station("ABC English 4K")
        val listings=mapOf(s.key to listOf(show("UFC 501 Early Prelims")),
            next.key to listOf(show("UFC 501 Preliminary Card").copy(start=now+60000,end=now+120000)))
        val early=f.copy(state="EARLY PRELIMS LIVE",verifiedAt=now)
        val rows=FightData.broadcasts(early,listOf(s,next),listings,now)
        assertEquals(s,rows.single().station)
        assertEquals(EventCoverage.EARLY,rows.single().segment)
        assertEquals("EARLY PRELIMS LIVE",EventCoverage.status(early,rows,now).state)
        val after=FightData.broadcasts(f.copy(state="PRELIMS LIVE",verifiedAt=now+60000),listOf(s,next),listings,now+60000)
        assertEquals(next,after.single().station)
        assertEquals(EventCoverage.PRELIM,after.single().segment)
        assertTrue(FightData.broadcasts(f,listOf(s,next),listings,now+120000).isEmpty())
    }
    @Test fun undercardAndAllVerifiedAlternates(){
        val a=station("DAZN Spanish 4K");val b=station("ESPN English SD");val c=station("ABC")
        val rows=FightData.broadcasts(f.copy(state="PRELIMS LIVE",verifiedAt=now),listOf(a,b,c,b),mapOf(a.key to listOf(show("UFC 501 Full Event")),
            b.key to listOf(show("MMA Brook vs Drew")),c.key to listOf(show("UFC 502 Brook vs Drew"))),now)
        assertEquals(listOf(b,a),rows.map{it.station})
        assertEquals(listOf("Preliminary card","Full event"),rows.map{it.segment})
        assertTrue(rows[0].label.contains("English"))
    }
    @Test fun refusesGenericReplayOrEndedCard(){
        val s=station("UFC 501 PPV")
        for(t in listOf("UFC 501 Replay","UFC 501 Countdown","UFC 502","SportsCenter","UFC 501 Recap","UFC 5010 Main card"))
            assertTrue(t,FightData.broadcasts(f,listOf(s),mapOf(s.key to listOf(show(t))),now).isEmpty())
        for(state in listOf("FINAL","CANCELLED","POSTPONED"))assertTrue(FightData.broadcasts(f.copy(state=state),listOf(s),mapOf(s.key to listOf(show("UFC 501"))),now).isEmpty())
        assertTrue(FightData.broadcasts(f.copy(title="UFC Fight Night",card=emptyList()),listOf(s),mapOf(s.key to listOf(show("UFC Fight Night"))),now).isEmpty())
        assertTrue(FightData.broadcasts(f,listOf(s),emptyMap(),now).isEmpty())
    }
    @Test fun timeUnknownOverrunAndDifferentPromotions(){
        val s=station("Alternate")
        for(title in listOf("BKFC 99","WWE Royal Rumble","PFL 101","Boxing Shore vs Grant","AEW Full Gear")){
            val event=f.copy(title=title,dateOnly=true,state="MAIN CARD LIVE",verifiedAt=now)
            val guide=mapOf(s.key to listOf(show("$title Main Card")))
            assertEquals("Main card",FightData.broadcasts(event,listOf(s),guide,now).single().segment)
            assertEquals(s,FightData.broadcasts(event.copy(dateOnly=false,start=now-14*3600000L,state="MAIN CARD LIVE"),listOf(s),guide,now).single().station)
        }
    }
    @Test fun guardianEligibilityAndSegmentBoundary(){
        val a=GuardianAttempt()
        a.fail("bob",1000)
        assertFalse(a.eligible("bob",61000))
        assertTrue(a.eligible("alt",61000))
        assertTrue(EventCoverage.compatible("Preliminary card","Full event"))
        assertFalse(EventCoverage.compatible("Preliminary card","Main card"))
        assertFalse(EventCoverage.compatible("Early prelims","Preliminary card"))
        val w=WindowRecovery()
        w.sample(0,false,1,1,GuardianPro.STALL_MS)
        assertEquals("video output stalled",w.sample(6000,false,1,6001,GuardianPro.STALL_MS))
    }
    @Test fun previewRespectsConnectionCap(){
        val preview=Any();val key="337"
        try{
            assertTrue(Connections.take(preview,key,1))
            assertFalse(Connections.take(Any(),key,1))
            assertTrue(Connections.take(preview,key,1))
            assertEquals(1,Connections.count(key))
        }finally{Connections.drop(preview)}
    }
    @Test fun sportsOrder(){
        assertEquals(listOf("All Sports","Game Day","Fight Night & PPV","Sports Highlights","NFL","NBA","MLB","NHL","UFC / MMA","Boxing","Soccer","College Sports","PPV Events","Sports Replays","24/7 Sports"),HighlightCatalog.sidebar(SportsCatalog.labels))
    }
}
