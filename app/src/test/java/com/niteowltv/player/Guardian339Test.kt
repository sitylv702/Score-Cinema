package com.niteowltv.player

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Guardian339Test {
    private val now=GameCalendar.instant("2026-12-13T01:35Z")!!
    private val f=Fight("fight-1","Bivol vs Smith","Boxing",now-1000,"UPCOMING",dateOnly=true)
    private val s=Station("BOXING 01 | Bivol vs. Smith & Soro vs. Liddard","PPV","1","https://fixture.invalid/1")
    private val g=Match("NBA/1","NBA",now-500000,Side("Blue","BLU",score="77"),Side("Orange","ORA",score="80"),"in","3rd 2:01",listOf("ABC"),verifiedAt=now,period=3)
    @Test fun namesGuideAndTimeDoNotPromoteBivol(){
        val guide=mapOf(s.key to listOf(Show(now-10000,now+10000,"Live Bivol vs Smith","Boxing")))
        for(phase in listOf("UPCOMING","AWAITING UPDATE","UNCONFIRMED","LIVE")){
            val event=f.copy(state=phase)
            val rows=EventCoverage.fights(listOf(event),listOf(s),guide,now,true).getValue(f.id)
            assertTrue(rows.single().label.contains("unconfirmed"))
            assertTrue(rows.single().selectable)
            assertEquals("CHECK BROADCASTS",GuardianPro.fightAction(event,rows,now))
            assertTrue(FightData.broadcasts(event,listOf(s),guide,now).isEmpty())
        }
    }
    @Test fun independentlyReportedBoutConfirmsOnlyItsSegment(){
        val prelim=Bout("2",Side("Joe Green","Green"),Side("John Blue","Blue"),"Early preliminaries","","LIVE","")
        val card=f.copy(verifiedAt=now,start=now+3600000,card=listOf(prelim))
        val early=s.copy(name="Early Prelims Bivol vs Smith")
        val main=s.copy(name="Bivol vs Smith Main Card",url="other")
        val rows=FightData.broadcasts(card,listOf(early,main),emptyMap(),now)
        assertEquals(early,rows.single().station)
        assertEquals("WATCH PRELIMS",GuardianPro.fightAction(card,rows,now))
        assertTrue(FightData.broadcasts(card,listOf(early,main),emptyMap(),now+46000).isEmpty())
        assertEquals("EVENT ENDED",GuardianPro.fightAction(card.copy(state="FINAL"),rows,now))
        assertEquals("BROADCAST UNAVAILABLE",GuardianPro.fightAction(card,emptyList(),now))
        assertEquals("REMIND ME",GuardianPro.fightAction(f,emptyList(),now))
    }
    @Test fun replayEndAndInactiveNeverAutoPlay(){
        val event=f.copy(state="LIVE",verifiedAt=now)
        val stations=listOf("End","Replay","Offline","Ended","Standby","No signal").mapIndexed{i,flag->s.copy(name=s.name+" "+flag,url="test"+i)}
        assertTrue(FightData.broadcasts(event,stations,emptyMap(),now).isEmpty())
        assertEquals("WATCH LIVE",GuardianPro.fightAction(event,FightData.broadcasts(event,listOf(s),emptyMap(),now),now))
    }
    @Test fun rejectsOldClockReversedPeriodsAndChangedParticipants(){
        assertFalse(GuardianPro.live(g,now+45001))
        assertEquals("unconfirmed",ScoreVerification.snapshot(g,now-60000,now).state)
        assertEquals(g,ScoreVerification.reconcile(g,g.copy(verifiedAt=now-1000)))
        assertEquals(g,ScoreVerification.reconcile(g,g.copy(period=2)))
        assertEquals(g,ScoreVerification.reconcile(g,g.copy(first=Side("Wrong","WR"))))
        val final=g.copy(state="post")
        assertEquals(final,ScoreVerification.reconcile(final,g))
        for((status,result) in mapOf("STATUS_DELAYED" to "delayed","Postponed" to "postponed","Cancelled" to "cancelled","Replay" to "replay")){
            assertEquals(result,ScoreVerification.state("in",status))
        }
    }
    private val baseball="""{"dates":[{"games":[{"gamePk":22,"gameDate":"2026-12-13T01:35:00Z","status":{"abstractGameState":"Live","detailedState":"In Progress"},"teams":{"away":{"team":{"name":"Blue","abbreviation":"BLU"},"score":4},"home":{"team":{"name":"Orange","abbreviation":"ORA"},"score":3}},"linescore":{"currentInning":6,"currentInningOrdinal":"6th","inningState":"Bottom"}}]}]}"""
    @Test fun crossChecksTeamOrderAndCorrectsScore(){
        val row=ScoreVerification.official("MLB",baseball,now).single()
        val prior=g.copy(league="MLB",period=5,verifiedAt=now-1000)
        assertEquals("Bottom 6th",row.detail)
        assertEquals("4",ScoreVerification.merge(listOf(prior),listOf(row)).single().first.score)
        assertEquals(prior,ScoreVerification.merge(listOf(prior),listOf(row.copy(first=row.second,second=row.first))).single())
        val nhl="""{"games":[{"id":12,"startTimeUTC":"2026-12-13T01:35:00Z","gameState":"LIVE","awayTeam":{"abbrev":"X","name":{"default":"X team"},"score":2},"homeTeam":{"abbrev":"Y","name":{"default":"Y team"},"score":1},"periodDescriptor":{"number":2},"clock":{"timeRemaining":"14:03"}}]}"""
        assertEquals("Period 2 14:03",ScoreVerification.official("NHL",nhl,now).single().detail)
    }
    @Test fun failoverUsesSharedCacheAndBackoff()=runBlocking{
        val dir=Files.createTempDirectory("guardian-score").toFile()
        val calls=AtomicInteger()
        val store=ScheduleStore(dir){url->
            calls.incrementAndGet()
            if("statsapi.mlb.com" !in url)throw IOException("offline")
            if("date=2026-12-12" in url)baseball else """{"dates":[]}"""
        }
        try{
            val first=store.load(now,setOf("MLB"),"MLB"){}
            assertEquals("4",first.events.single().first.score)
            val count=calls.get()
            assertEquals(first.events,store.load(now,setOf("MLB"),"MLB"){}.events)
            assertEquals(count,calls.get())
        }finally{dir.deleteRecursively()}
        Unit
    }
    @Test fun signalRequiresDecoderStallRatherThanSilence(){
        val watch=WindowRecovery()
        assertFalse(watch.audio(0,1,true));assertFalse(watch.audio(14000,2,true))
        assertFalse(watch.audio(26000,2,true));assertTrue(watch.audio(30000,2,true))
        assertFalse(watch.audio(40000,2,false));assertFalse(watch.audio(40001,2,true))
    }
    @Test fun boundedHistoryAndClear(){
        GuardianActivity.clear()
        GuardianActivity.note(GuardianActivity.Signal.STALL)
        assertTrue("Playback interruption" in GuardianActivity.describe())
        GuardianActivity.clear()
        assertFalse("Playback interruption" in GuardianActivity.describe())
        assertFalse("https://" in GuardianActivity.describe())
    }
}

class PlaybackCleanupTest{
    @Test fun nativeArchiveRetainsProviderTimeZone(){
        val account=Source("https://fixture.invalid","owner","test")
        ProviderZone.register(account,"America/New_York")
        assertEquals("America/New_York",ProviderZone.zone(account)?.id)
        ProviderZone.register(account,"")
        assertNull(ProviderZone.zone(account))
    }
    @Test fun cleanupIsScopedAndIdempotent(){
        val root=Files.createTempDirectory("cleanup").toFile()
        try{
            val dir=File(root,"guardian-shift").apply{mkdirs()}
            val ring=File(dir,"live-123.ring").apply{writeText("obsolete")}
            val other=File(dir,"notes").apply{writeText("unrelated")}
            val sibling=File(root,"live-122.ring").apply{writeText("unrelated")}
            repeat(2){LegacyPlaybackCleanup.run(root)}
            assertFalse(ring.exists());assertTrue(other.isFile);assertTrue(sibling.isFile)
        }finally{root.deleteRecursively()}
    }
}
