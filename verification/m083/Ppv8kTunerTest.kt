package com.niteowltv.player

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deterministic catalog and EPG fixtures. No URL here is opened. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class Ppv8kTunerTest {
    private val now=System.currentTimeMillis()
    private fun station(id:String,group:String,name:String="Feed "+id) =
        Station(name,group,id,"https://fixture.invalid/"+id,streamId=id)
    private val premium=station("82","US | PPV 8K","Game 02 HD")
    private val named8=station("92","US | National","ESPN • 8k")
    private val ppv=station("42","US - PPV Sports")
    private val pass=station("19","NBA League Pass")
    private val football=station("30","USA / NCAAF PPV")
    private val basketball=station("31","US | NCAA PPV")
    private val network=station("55","National","ESPN HD")
    private val local=station("70","Local","CBS KLAS")
    private fun game(league:String)=Match("game/"+league,league,now-600000L,
        Side("Oregon Ducks","ORE"),Side("Washington Huskies","WASH"),"in","Live",listOf("ESPN"),verifiedAt=now)
    private val show=Show(now-600000L,now+1800000L,"Oregon Ducks vs Washington Huskies","Sports")
    private val wrong=show.copy(title="Oregon Ducks vs Arizona Wildcats")
    private fun guide(list:List<Station>)=list.associate{it.key to listOf(show)}
    private val quality:(String)->Int={when(it){premium.key->-7; named8.key->-4;else->6}}
    private fun ids(feeds:List<Broadcast>)=feeds.map{it.station.key}
    private val baseline get()=System.getProperty("reference")=="M08.2"
    private fun reference(league:String,rows:List<Station>){
        val g=game(league)
        val result=EventCoverage.games(g,rows,guide(rows),now,true,quality)
        println("CONTROL "+league+" "+ids(result))
    }
    @Test fun orderWithoutPreferredGroupAndNbaArePreserved(){
        val options=listOf(local,network,station("32","NBA","NBA TV"),named8,ppv,premium,pass)
        val match=game("NBA")
        val rows=EventCoverage.games(match,options,guide(options),now,true,quality)
        assertEquals(pass,rows.first().station)
        assertTrue(rows.indexOfFirst{it.station==ppv}<rows.indexOfFirst{it.station==premium})
        assertEquals(ids(rows),ids(EventPriority.day(rows,"NBA")))
        reference("NBA",options)
        reference("NBA",options-pass)
        reference("NBA",options-pass-ppv-premium)
        reference("NBA",listOf(station("64","Sports","NBA League Pass 8K"),ppv,premium,network,pass))
        for(league in listOf("NCAA Football","NCAA Men","NCAA Women","NCAA Basketball","NFL","NHL","MLB","WNBA","Soccer")){
            val other=when(league){"NCAA Football"->football; "NCAA Men","NCAA Women","NCAA Basketball"->basketball
                else->station("44",league)}
            val list=listOf(local,network,ppv,other)
            val old=EventCoverage.games(game(league),list,guide(list),now,true,quality)
            assertEquals(league,if(league.startsWith("NCAA"))other else ppv,old.first().station)
            reference(league,list)
        }
    }
    @Test fun matchedPriorityAndFallback()= runBlocking {
        org.junit.Assume.assumeFalse(baseline)
        for(league in listOf("NCAA Football","NCAA Men","NCAA Women","NCAA Basketball","NFL","NHL","MLB","WNBA","Soccer","Tennis","NASCAR","PGA")){
            val g=game(league)
            val second=when(league){"NCAA Football"->football; "NCAA Men","NCAA Women","NCAA Basketball"->basketball;else->ppv}
            val rows=listOf(local,network,ppv,second,named8,premium).distinct()
            val guide=guide(rows)
            val tuner=EventTuner()
            EventPriority.confirmed(g,second.key,now)
            try{
                val pool=tuner.gamePool(rows,guide)
                val hits=tuner.feeds(g,pool,guide,now,true,quality)
                assertEquals(league,listOf(premium,named8,second),hits.take(3).map{it.station})
                assertEquals("HD",hits.first().resolution)
                assertEquals(premium,EventPriority.day(hits.reversed(),league).first().station)
                assertEquals(premium,EventPriority.stations(rows,league).first())
                val blocked=GuardianAttempt().apply{fail(premium.url,now)}
                val recovery=tuner.sessionFeeds(g,pool,guide,now,true,true,hits,rows,quality)
                assertEquals(named8,recovery.first{blocked.eligible(it.station.url,now)}.station)
                blocked.fail(named8.url,now)
                assertEquals(second,recovery.first{blocked.eligible(it.station.url,now)}.station)
                val changed=guide+(premium.key to listOf(wrong))
                val fallback=tuner.feeds(g,tuner.gamePool(rows,changed),changed,now,true,quality)
                assertEquals(ids(hits.drop(1)),ids(fallback))
                val bothWrong=changed+(named8.key to listOf(wrong))
                val traditional=tuner.feeds(g,tuner.gamePool(rows,bothWrong),bothWrong,now,true,quality)
                assertEquals(ids(hits.drop(2)),ids(traditional))
                assertEquals(second,traditional.first().station)
                assertEquals(listOf(premium,named8,second),EventPriority.day(hits.reversed(),league).take(3).map{it.station})
                assertEquals(listOf(premium,named8,second),EventPriority.stations(rows,league).take(3))
                println("MATCH $league "+hits.take(3).joinToString(" > "){if(it.station==named8) named8.name else it.station.group}+" | after two failures "+traditional.first().station.group)
            }finally{EventPriority.clear()}
        }
    }
    @Test fun groupOnlyEvidenceAndTimedSlots()=runBlocking {
        org.junit.Assume.assumeFalse(baseline)
        val g=game("NFL")
        for(cat in listOf("PPV 8K","US | PPV_8K","p.p.v-8k","UK / PPV8K / Live","Pay Per View 8K")){
            val pick=premium.copy(group=cat)
            assertTrue(cat,EventPriority.firstTier("NFL",pick))
            assertFalse(cat,EventPriority.firstTier("NBA",pick))
        }
        for(cat in listOf("PPV 4K","PPV 8","PPV 18K","PPV 8KIDS","Sports 8K","PPV Sports","Movies")){
            assertFalse(cat,EventPriority.firstTier("NHL",premium.copy(group=cat,name="PPV 8K")))
        }
        val compact=station("88","PPV8K","Alpha")
        val extra=station("25","Other","North8K")
        val group=listOf(network,ppv,football,extra,compact)
        val tuner=EventTuner()
        val known=guide(group-compact-extra)
        tuner.gamePool(group,known)
        assertEquals(listOf(compact,extra),tuner.lookups(game("NCAA Football"),group,known,now,football))
        assertTrue(tuner.lookups(game("NBA"),group,known,now,pass).isEmpty())
        assertEquals(listOf(compact),tuner.lookups(g,group,known,now,extra))
        val labelOnly=station("91","Other","8K")
        val aliasOnly=station("93","Other","HD").copy(guideName="PPV 8K")
        val mixed=listOf(ppv,aliasOnly,labelOnly)
        assertEquals(listOf(labelOnly,ppv,aliasOnly),tuner.feeds(g,mixed,guide(mixed),now,true).map{it.station})
        val hidden=station("66","PPV 8K","Feed 8K • Offline")
        val unrelated=listOf(hidden,named8,ppv)
        assertEquals(listOf(ppv),tuner.feeds(g,unrelated,guide(unrelated)+(named8.key to listOf(wrong)),now,true).map{it.station})
        val invalid=station("11","PPV 8K")
        val stale=station("12","PPV 8K")
        val replay=station("13","PPV 8K","Game replay")
        val offline=station("14","PPV 8K","Offline")
        val named=station("15","PPV 8K","Oregon Ducks vs Arizona Wildcats")
        val rows=listOf(invalid,stale,replay,offline,named,ppv,premium)
        val listings=guide(rows)+(invalid.key to listOf(wrong))+(stale.key to listOf(show.copy(start=now-10800000)))
        val picks=tuner.feeds(g,tuner.gamePool(rows,listings),listings,now,true)
        assertEquals(listOf(premium,ppv),picks.map{it.station})
        assertTrue(tuner.feeds(g,rows-ppv-premium,listings,now,true).isEmpty())
        assertEquals(ppv,tuner.feeds(g,rows-premium,listings,now,true).single().station)
        assertTrue(EventCoverage.games(g,listOf(premium),emptyMap(),now,true).isEmpty())
        println("MATCH rejected wrong event, time conflict, replay, offline, conflicting channel and unchecked slot")
    }
    @Test fun directorMultiViewAndFinalBoundary(){
        org.junit.Assume.assumeFalse(baseline)
        val g=game("NFL")
        val rows=listOf(local,ppv,named8,premium)
        val listings=guide(rows)
        val picks=DirectorRules.rank(listOf(g),emptySet(),now)
        assertEquals(premium,DirectorRules.broadcasts(picks,rows,listings,now,quality).single().station)
        assertEquals(listOf(premium,named8,ppv),MultiBroadcasts.find(local,rows,listings,listOf(g),emptyList(),now))
        assertEquals(named8,DirectorRules.broadcasts(picks,rows-premium,listings,now,quality).single().station)
        val final=g.copy(state="post",end=now-300000L)
        assertTrue(EventCoverage.games(final,rows,listings,now-1,true).isNotEmpty())
        assertTrue(EventCoverage.games(final,rows,listings,now,true).isEmpty())
        assertEquals(premium,EventCoverage.matching(final,rows,listings,now,true,true,quality).first().station)
        println("MATCH Director, MultiView, Final at 299999/300000 ms and active recovery")
    }
    @Test fun fightSegmentAndWrongCard(){
        org.junit.Assume.assumeFalse(baseline)
        val f=Fight("case","UFC 501","UFC",now-300000,"MAIN CARD LIVE",verifiedAt=now)
        val wrongCard=station("80","PPV 8K")
        val prelim=station("81","PPV 8K")
        val all=listOf(wrongCard,prelim,network,ppv,named8,premium)
        val listings=all.associate{s->s.key to listOf(show.copy(title=when(s){
            wrongCard->"UFC 502 Main Card";prelim->"UFC 501 Early Prelims";else->"UFC 501 Main Card"
        },category="MMA"))}
        val matches=FightData.broadcasts(f,all,listings,now)
        assertEquals(listOf(premium,named8,ppv,network),matches.map{it.station})
        println("MATCH Fight Night "+matches.joinToString(" > "){if(it.station==named8)named8.name else it.station.group})
    }
}
