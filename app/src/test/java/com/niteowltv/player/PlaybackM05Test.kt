package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class PlaybackM05Test {
    @Test fun oneLeaseOnly(){
        val a=Any();val b=Any();val tv=Any()
        val key="cast-test"
        try{
            assertTrue(Connections.take(a,key,2))
            assertTrue(Connections.take(b,key,2))
            assertFalse(Connections.handoff(a,tv,key,1))
            assertTrue(Connections.handoff(a,tv,key,2))
            Connections.drop(a)
            assertEquals(2,Connections.count(key))
            assertFalse(Connections.take(a,key,2))
            Connections.drop(tv)
            assertEquals(1,Connections.count(key))
            assertTrue(Connections.take(a,key,2))
        }finally{Connections.drop(a);Connections.drop(b);Connections.drop(tv)}
    }
    @Test fun scopedHistory(){
        val attempt=GuardianAttempt()
        repeat(7){
            assertTrue(attempt.unused("feed"+it))
            attempt.fail("feed"+it,1000L);attempt.switched()
        }
        assertFalse(attempt.unused("feed0"))
        assertFalse(attempt.eligible("feed6",120999L))
        assertTrue(attempt.eligible("feed6",121000L))
        attempt.stable()
        assertTrue(attempt.unused("feed0"))
        assertTrue(GuardianPro.shouldTry("persistent black video",null))
        assertFalse(GuardianPro.shouldTry("persistent black video",429))
    }
    @Test fun noVideoTimeoutAndReset(){
        val watch=WindowRecovery()
        assertFalse(watch.missingVideo(10,true))
        assertTrue(watch.missingVideo(7010,true))
        watch.resetSample()
        assertFalse(watch.missingVideo(7011,true))
        assertFalse(watch.missingVideo(14012,false))
        watch.blackSample(1000,true)
        assertFalse(watch.visibleOutput())
        watch.blackSample(2000,false)
        assertTrue(watch.visibleOutput())
    }
    @Test fun realCategoryBeatsLabel(){
        val now=System.currentTimeMillis()
        val g=Match("NBA/01","NBA",now-5000,Side("Boston Celtics","BOS"),Side("Los Angeles Lakers","LAL"),
            "in","Live",emptyList(),verifiedAt=now)
        val rows=listOf("ESPN" to "National","NBA 04" to "NBA","NBA League Pass" to "PPV Sports",
            "ESPN 2" to "US | NBA League Pass","Wrong" to "NBA League Pass").mapIndexed{i,v->Station(v.first,v.second,i.toString(),"https://example.invalid/"+i)}
        val guide=rows.associate{it.key to listOf(Show(g.start,now+600000,if(it.id=="4")"Chicago Bulls vs Boston Celtics" else "Boston Celtics vs Los Angeles Lakers","Basketball"))}
        for(flag in listOf(true,false)){
            val got=EventTuner().feeds(g,rows,guide,now,true).map{it.station.id}
            assertEquals(listOf("3","2","1","0"),got)
        }
    }
    @Test fun fourthAlternateStillBelongsToEvent(){
        val c=org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val src=Source("https://example.invalid/live",limit=1)
        try{
            c.windowFocusChanged(true)
            val wall=System.currentTimeMillis()
            val g=Match("NFL/05","NFL",wall-5000,Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),
                "in","Live",emptyList(),verifiedAt=wall)
            val rows=(0..6).map{Station("Feed "+it,"PPV Sports","m05-"+it,"https://example.invalid/"+it)}
            val listing=Show(g.start,wall+600000,"New England Patriots vs Buffalo Bills","Football")
            a.sources=listOf(src);a.lineup=Lineup(rows,"",1);a.guide();a.tune(rows.last());a.expand(true)
            a.shows=rows.associate{it.key to listOf(if(it==rows.last())listing.copy(title="New England Patriots vs Miami Dolphins") else listing)}
            val first=rows.first()
            a.director.switcher.start(GameSwitch.Route(first,g,null,EventCoverage.option(first,listing,"Live game")),save=true)
            a.director.switcher.frame()
            assertEquals(g.id,a.director.switcher.current()?.id)
            val attempts=GuardianAttempt()
            val history=MultiRouteRecovery()
            val used=mutableSetOf(first)
            var previous=first
            repeat(5){
                val next=kotlinx.coroutines.runBlocking{a.guardianAlternative(first,previous.url,attempts,history)}!!.station
                assertTrue(used.add(next));assertNotEquals(rows.last(),next)
                previous=next;attempts.switched()
            }
            assertNull(kotlinx.coroutines.runBlocking{a.guardianAlternative(first,previous.url,attempts,history)})
            println("M05 verified-match fixture ordered "+used.map{it.id}+" rejected "+rows.last().id)
            assertEquals(1,Connections.count(src.reservationKey()))
        }finally{c.pause().stop().destroy()}
        assertEquals(0,Connections.count(src.reservationKey()))
    }
    @Test fun liveHandoffRetiresOnlyOwnedWindow(){
        val c=org.robolectric.Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val src=Source("https://example.invalid/lease",limit=2)
        val other=Any()
        val lease=Any()
        val key=src.reservationKey()
        try{
            c.windowFocusChanged(true)
            val first=Station("ESPN","TV","one","https://example.invalid/live1")
            val second=Station("FOX","TV","two","https://example.invalid/live2")
            a.sources=listOf(src);a.lineup=Lineup(listOf(first,second),"",2)
            a.guide();a.tune(first);a.expand(true)
            val media=requireNotNull(a.linkCurrent(-1))
            assertFalse(a.linkTake(LinkMedia("https://example.invalid/wrong","Different",true),lease))
            assertNotNull(a.player)
            assertTrue(Connections.take(other,key,2))
            assertTrue(a.linkTake(media,lease))
            assertNull(a.player)
            assertEquals(2,Connections.count(key))
            assertFalse(Connections.take(Any(),key,2))
            Connections.drop(lease)
            assertEquals(1,Connections.count(key))
        }finally{Connections.drop(other);Connections.drop(lease);c.pause().stop().destroy()}
        assertEquals(0,Connections.count(key))
    }
}
