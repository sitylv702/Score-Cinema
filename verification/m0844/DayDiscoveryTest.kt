package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

/** Configured-channel discovery with synthetic fixtures. No network, decoder or Android context. */
class DayDiscoveryTest {
    private val now=1800000000000L
    private val pats=Match("NFL/22","NFL",now-600000,Side("New England Patriots","NE"),
        Side("Buffalo Bills","BUF",aliases=listOf("Buffalo Football Club")),
        "in","1st quarter",listOf("NESN","ESPN"),verifiedAt=now)
    private fun channel(name:String,group:String="Sports",id:String=name)=
        Station(name,group,id,"https://fixture.invalid/live/$id")
    private fun show(title:String,info:String="")=Show(now-60000,now+60000,title,"",info)

    @Test fun categoriesRemainBrowsableAcrossEveryScoreboardLeague(){
        val supported=Scoreboards.feeds.keys+listOf("Boxing","MMA","WWE","AEW","PFL","RIZIN","Bellator",
            "BKFC","GLORY","ONE Championship","MotoGP","Wrestling","Swimming","Cycling","Track and Field")
        for(league in supported){
            val game=pats.copy(id="$league/8",league=league,networks=emptyList())
            val slot=channel("Arena 09","US | $league")
            val one=channel("NE feed","Sports")
            val two=channel("BUF feed","Sports")
            val list=DayDiscovery.find(game,listOf(slot,one,two),emptyMap(),now,emptyList())
            assertEquals(league,DayTier.LEAGUE,list.single{it.station==slot}.tier)
            assertEquals(league,2,list.count{it.tier==DayTier.POSSIBLE})
            assertTrue(league,list.none{it.tier==DayTier.BEST})
        }
        println("DISCOVERY ${supported.size} league labels, including ${Scoreboards.feeds.size} scoreboard feeds")
    }

    @Test fun oneSideAliasesRegionalsDescriptionsAndManualSlots(){
        val exact=channel("NE @ BUF","Sunday Ticket")
        val picked=channel("Channel 418","Other")
        val home=channel("Pats • Home")
        val away=channel("Away feed 02","NFL")
        val guideName=channel("Channel 7","US").copy(guideName="Buffalo Football Club",number="814")
        val regional=channel("New England Sports Network","USA")
        val national=channel("ESPN","USA")
        val desc=channel("Live 3","US")
        val slot=channel("Live 4","Sunday Ticket")
        val sports=channel("Arena","Golf")
        val channels=listOf(desc,sports,home,away,guideName,regional,national,slot,exact,picked,slot)
        val best=listOf(Broadcast(picked,BroadcastMemory.DAY_CHOICE),Broadcast(exact,"Live game"))
        val guide=mapOf(desc.key to listOf(show("Listing pending","NE and Buffalo Bills meet tonight")))
        val rows=DayDiscovery.find(pats,channels,guide,now,best)
        assertEquals(listOf(picked,exact),rows.filter{it.tier==DayTier.BEST}.map{it.station})
        assertTrue(rows.first().reason.contains("Previously"))
        assertEquals(setOf(desc,home,away,guideName,regional,national),rows.filter{it.tier==DayTier.POSSIBLE}.map{it.station}.toSet())
        assertEquals(slot,rows.single{it.tier==DayTier.LEAGUE}.station)
        assertEquals(sports,rows.single{it.tier==DayTier.SPORTS}.station)
        assertEquals(rows.size,rows.distinctBy{it.station.url}.size)
        assertTrue(rows.single{it.station==guideName}.search.contains("814"))
        assertTrue(rows.single{it.station==desc}.search.contains("buffalo bills"))
        assertFalse(rows.any{it.search.contains("fixture.invalid")})
    }

    @Test fun unrelatedListingsStayBrowsableWithoutBeingPromoted(){
        val conflict=channel("ESPN","NFL")
        val unrelated=channel("ESPN2","USA")
        val blocked=channel("NFL","Adult")
        val noise=channel("Arena", "Local")
        val stale=channel("Slot 04","NFL")
        val guide=mapOf(conflict.key to listOf(show("New England Patriots vs Miami Dolphins")),
            stale.key to listOf(show("Buffalo Bills vs New England Patriots").copy(end=now)))
        val rows=DayDiscovery.find(pats,listOf(noise,conflict,unrelated,blocked,stale,blocked.copy(url="")),guide,now,emptyList())
        assertEquals(setOf(conflict,stale),rows.filter{it.tier==DayTier.LEAGUE}.map{it.station}.toSet())
        assertEquals(unrelated,rows.single{it.tier==DayTier.SPORTS}.station)
        assertEquals(3,rows.size)
    }

    @Test fun noGuideProviderPrioritiesApplyWithinTiers(){
        val category=channel("Pats 1","PPV 8K")
        val labeled=channel("Pats 8K","Sports")
        val football=channel("Pats 2","NCAAF PPV")
        val basketball=channel("Pats 3","NCAA PPV")
        val pass=channel("Pats 4","NBA League Pass")
        val generic=channel("Pats 5","PPV")
        fun order(league:String,vararg items:Station)=DayDiscovery.find(pats.copy(league=league),items.toList(),
            emptyMap(),now,emptyList()).filter{it.tier==DayTier.POSSIBLE}.map{it.station}
        for(league in Scoreboards.feeds.keys-"NBA"){
            val order=order(league,generic,labeled,category)
            assertEquals(league,listOf(category,labeled,generic),order)
        }
        assertEquals(listOf(pass,category),order("NBA",category,pass))
        assertEquals(listOf(football,generic),order("NCAA Football",generic,football))
        for(league in listOf("NCAA Men","NCAA Women"))
            assertEquals(listOf(basketball,generic),order(league,generic,basketball))
    }

    @Test fun eventTitleAndCancellation(){
        val game=pats.copy(league="F1",eventTitle="Las Vegas Grand Prix",first=Side("Las Vegas Grand Prix","LV"),
            second=Side("",""),networks=emptyList())
        val race=channel("Slot 100","International")
        val entries=mapOf(race.key to listOf(show("Main event","Las Vegas Grand Prix")))
        val row=DayDiscovery.find(game,listOf(race),entries,now,emptyList()).single()
        assertEquals(DayTier.POSSIBLE,row.tier)
        assertEquals("Event named",row.reason)
        var checks=0
        try{
            DayDiscovery.find(game,List(150){channel("Arena $it","F1")},emptyMap(),now,emptyList()){
                if(++checks==3)throw CancellationException("Superseded")
            }
            fail("Discovery ignored cancellation")
        }catch(_:CancellationException){assertEquals(3,checks)}
    }

    @Test fun scheduleTargetsTheSelectedDateRatherThanTheCurrentShow(){
        val start=now+180L*86400000
        val game=pats.copy(start=start,state="pre",detail="Scheduled")
        val ppv=channel("Event 9","PPV 8K")
        val afterIntro=channel("Network 2","US")
        val regional=channel("New England Sports Network","US")
        val national=channel("ESPN","US")
        val dedicated=channel("NE @ BUF","Sunday Ticket")
        val conflict=channel("Arena","NFL")
        val slot=channel("Feed 11","Sunday Ticket")
        val listed=Show(start,start+10800000,"New England Patriots vs Buffalo Bills","Football")
        val other=listed.copy(title="New England Patriots vs Miami Dolphins",description=listed.title)
        val earlier=show("New England Patriots vs Buffalo Bills")
        val guide=mapOf(
            ppv.key to listOf(show("Miami Dolphins vs New York Jets"),listed),
            afterIntro.key to listOf(listed.copy(title="Pregame",end=start+600000),
                listed.copy(start=start+600000,title="NFL Football",description=listed.title)),
            conflict.key to listOf(earlier,other),
            national.key to listOf(show("Miami Dolphins vs New York Jets")),
            slot.key to listOf(earlier,listed.copy(start=start+7200000)))
        val rows=DayDiscovery.find(game,listOf(slot,conflict,dedicated,regional,national,afterIntro,ppv),
            guide,now,listOf(Broadcast(conflict,"Earlier route")))
        assertEquals(listOf(ppv,afterIntro),rows.filter{it.tier==DayTier.BEST}.map{it.station})
        assertTrue(rows.take(2).all{it.reason.startsWith("Scheduled ") && !it.reason.contains("live",true)})
        assertTrue(rows.take(2).all{it.search.contains("buffalo bills")})
        assertEquals(setOf(dedicated,regional,national),rows.filter{it.tier==DayTier.POSSIBLE}.map{it.station}.toSet())
        assertEquals(setOf(slot,conflict),rows.filter{it.tier==DayTier.LEAGUE}.map{it.station}.toSet())
    }

    @Test fun anyLeadTimeAndMissingGuideKeepEarlyChoicesWithoutLiveClaims(){
        val input=listOf(channel("Feed 5","NFL"),channel("Pats away"),channel("ESPN","National"))
        for(delta in listOf(-300000L,0L,1L,60000L,24*3600000L,365*86400000L)){
            val event=pats.copy(state="pre",start=now+delta)
            val rows=DayDiscovery.find(event,input,emptyMap(),now,listOf(Broadcast(input.first(),BroadcastMemory.DAY_CHOICE)))
            assertEquals(input.toSet(),rows.map{it.station}.toSet())
            assertTrue(rows.none{it.tier==DayTier.BEST || it.reason.contains("live",true)})
            assertEquals(2,rows.count{it.tier==DayTier.POSSIBLE})
        }
    }

    @Test fun futureFightHasScheduledAndPotentialChannels(){
        val g=Match("UFC/future","UFC",now+14*86400000L,Side("Alex Cruz","CRUZ"),Side("John Lee","LEE"),
            "pre","UPCOMING",listOf("DAZN"),eventTitle="UFC 329 Cruz vs Lee")
        val match=channel("Arena 88","PPV 8K")
        val faceoff=channel("Arena 89","UFC")
        val network=channel("DAZN","US")
        val airtime=Show(g.start,g.start+7200000,"UFC 329 Alex Cruz vs John Lee","MMA")
        val guide=mapOf(match.key to listOf(airtime),faceoff.key to listOf(airtime.copy(title="Replay: "+airtime.title)))
        val results=DayDiscovery.find(g,listOf(match,faceoff,network),guide,now,emptyList())
        assertEquals(match,results.single{it.tier==DayTier.BEST}.station)
        assertEquals(network,results.single{it.tier==DayTier.POSSIBLE}.station)
        assertEquals(faceoff,results.single{it.tier==DayTier.LEAGUE}.station)
    }
}
