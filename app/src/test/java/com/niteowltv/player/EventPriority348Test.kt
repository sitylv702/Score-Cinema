package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import kotlinx.coroutines.runBlocking
import android.os.Looper
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class EventPriority348Test{
    private val now=System.currentTimeMillis()
    private val game=Match("NFL/348","NFL",now-600000,
        Side("New England Patriots","NE"),Side("Buffalo Bills","BUF"),"in","Q2",listOf("CBS"),verifiedAt=now)
    private val title="New England Patriots vs Buffalo Bills"
    private val show=Show(game.start,now+600000,title,"Football")
    private fun station(id:String,n:String,g:String="Sports")=Station(n,g,id,"https://example.invalid/"+id)
    private val ppv=station("ppv","PPV 2 Spanish | $title","Entertainment")
    private val nfl=station("dedicated","NFL 11 | $title","Other")
    private val espn=station("national","ESPN HD")
    private val sky=station("international","UK | Sky Sports NFL UHD")
    private val cbs=station("local","CBS KLAS Las Vegas English FHD","Local channels")
    private val feeds=listOf(cbs,sky,espn,nfl,ppv)
    private val guide=feeds.take(3).associate{it.key to listOf(show)}
    private fun matches(list:List<Station>,listings:Map<String,List<Show>> =guide)=
        EventCoverage.games(game,list,listings,now,true).map{it.station}

    @Test fun allTiersAndWrongCategory(){
        assertEquals(feeds.reversed(),matches(feeds))
        assertEquals(feeds.reversed(),matches(feeds,guide+(ppv.key to listOf(show.copy(title="No Information")))))
        val picks=DirectorRules.rank(listOf(game),emptySet(),now)
        assertEquals(ppv,DirectorRules.broadcasts(picks,feeds,guide,now){if(it==cbs.key)10 else 0}.single().station)
        assertEquals(nfl,DirectorRules.broadcasts(picks,feeds-ppv,guide,now).single().station)
        assertEquals(listOf(ppv,nfl,espn,sky),MultiBroadcasts.find(cbs,feeds,guide,listOf(game),emptyList(),now))
        assertEquals(cbs,feeds.first())
    }
    @Test fun leagueSlotsMustHaveExactCoverage(){
        for(league in listOf("NBA","MLB","NHL","NFL")){
            val slot=station("slot"+league,"$league 02","Miscellaneous")
            val g=game.copy(league=league)
            val rows=EventCoverage.games(g,listOf(cbs,slot),guide+(slot.key to listOf(show)),now,true)
            assertEquals(slot,rows.first().station)
            assertTrue(EventCoverage.games(g,listOf(slot),emptyMap(),now,true).isEmpty())
        }
    }
    @Test fun excludesWrongMatchAndStaleOrRestrictedEvidence(){
        val wrong=station("bad","PPV Patriots vs Jets")
        val replay=station("replay","PPV $title replay")
        val restricted=station("restricted","PPV $title","Adult")
        val other=station("other","NBA | $title")
        val list=listOf(other,wrong,restricted,replay,ppv,nfl)
        val updated=guide+(ppv.key to listOf(show.copy(title="Patriots vs Miami Dolphins")))
        assertEquals(listOf(nfl),matches(list,updated))
        assertTrue(EventCoverage.games(game.copy(verifiedAt=now-60000),list,guide,now,true).isEmpty())
        assertTrue(EventCoverage.games(game.copy(state="post"),list,guide,now,true).isEmpty())
    }
    @Test fun measuredPlaybackOverridesPromotionalLabelsWithinTier(){
        val a=station("sample1","PPV 1 4K 60fps")
        val b=station("sample2","PPV 2 HD")
        val rows=listOf(a,b).map{EventCoverage.option(it,show,"Live game")}
        try{
            EventPriority.observe(b.key,1080,30f,false)
            assertEquals(b,EventCoverage.rank(rows,"NFL").first().station)
            EventPriority.observe(a.key,720,30f,false)
            assertEquals(b,EventCoverage.rank(rows,"NFL").first().station)
            EventPriority.observe(a.key,1080,60f,false)
            assertEquals(a,EventCoverage.rank(rows,"NFL").first().station)
            EventPriority.observe(a.key,1080,60f,true)
            assertEquals(b,EventCoverage.rank(rows,"NFL").first().station)
            assertEquals(a,EventCoverage.rank(rows,"NFL"){if(it==b.key)-8 else 0}.first().station)
        }finally{EventPriority.clear()}
    }
    @Test fun verifiedFightUsesPpvWithoutChangingSegment(){
        val f=Fight("fight","UFC 501","UFC",now-300000,"MAIN CARD LIVE",verifiedAt=now)
        val card=station("card","PPV UFC 501 Main Card","Entertainment")
        val pre=station("pre","PPV UFC 501 Early Prelims")
        val g=listOf(espn,card,pre).associate{it.key to listOf(show.copy(title=if(it===pre)"UFC 501 Early Prelims" else "UFC 501 Main Card",category="MMA"))}
        val result=FightData.broadcasts(f,listOf(espn,pre,card),g,now)
        assertEquals(listOf(card,espn),result.map{it.station})
    }
    @Test fun exactManualChannelThenRankedRecoveryAndReturn(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val source=Source("https://example.invalid/list",limit=1)
        try{
            c.windowFocusChanged(true)
            a.sources=listOf(source);a.lineup=Lineup(feeds,"",1)
            a.guide();a.tune(cbs);a.expand(true);a.shows=guide
            val p=a.player!!
            assertEquals(cbs,a.playing)
            assertEquals(cbs.url,p.currentMediaItem!!.localConfiguration!!.uri.toString())
            fun alternate(s:Station,uri:String,attempt:GuardianAttempt)=runBlocking{
                a.guardianAlternative(s,uri,attempt,MultiRouteRecovery())?.station
            }
            assertNull(alternate(cbs,cbs.url,GuardianAttempt()))
            val switch=a.director.switcher
            switch.start(GameSwitch.Route(ppv,game,null,EventCoverage.option(ppv,null,"Live game")),save=true)
            assertEquals(ppv,a.playing)
            switch.frame()
            val attempt=GuardianAttempt()
            assertEquals(nfl,alternate(ppv,ppv.url,attempt))
            assertEquals(espn,alternate(ppv,nfl.url,attempt))
            assertEquals(1,Connections.count(source.reservationKey()))
            shadowOf(Looper.getMainLooper()).idleFor(400,TimeUnit.MILLISECONDS)
            switch.back()
            assertEquals(cbs,a.playing)
            assertSame(p,a.player)
        }finally{c.pause().stop().destroy()}
        assertEquals(0,Connections.count(source.reservationKey()))
    }

    private val hoops=game.copy(league="NBA",id="NBA/349",first=Side("Boston Celtics","BOS"),
        second=Side("Los Angeles Lakers","LAL"),networks=listOf("NBC Sports Boston","ESPN"))
    private val basketball=show.copy(title="Boston Celtics vs Los Angeles Lakers",category="Basketball")
    private val lp=station("pass","NBA League Pass 03","Other")
    private val rsn=station("rsn","NBC Sports Boston","NBA")
    private val pay=station("pay","PPV 1 | Boston Celtics vs Los Angeles Lakers","NBA")
    private val choices=listOf(pay,espn,rsn,lp)
    private val listings=choices.associate{it.key to listOf(basketball)}
    @Test fun leagueChannelIsSpecificButNotTheLeaguePassCategory(){
        val pass=station("category","BOS at LAL","NBA League Pass")
        val paid=station("paid","BOS vs LAL","PPV Sports")
        val tv=station("league","NBA TV","US Sports")
        // lp has only a channel label, and ESPN has a better historical score.
        val input=listOf(espn,rsn,tv,lp,paid,pass)
        assertEquals(listOf(pass,paid,lp,tv,espn,rsn),EventPriority.stations(input,"NBA"))
        val schedule=input.associate{it.key to listOf(basketball)}
        assertEquals(listOf(pass,paid,lp,tv,espn,rsn),
            EventCoverage.games(hoops,input,schedule,now,true){if(it==espn.key)12 else 0}.map{it.station})
    }
    @Test fun nbaOrderSharedAcrossSelectionDirectorAndMultiView(){
        val national=station("nbatv","NBA TV","NBA")
        val extra=station("extra","Game 04","NBA League Pass")
        val both=listOf(national,extra)
        val all=choices+both
        val schedule=listings+both.associate{it.key to listOf(basketball)}
        val sorted=EventCoverage.games(hoops,all,schedule,now,true).map{it.station}
        assertEquals(listOf(extra,pay,lp,national,espn,rsn),sorted)
        val picks=DirectorRules.rank(listOf(hoops),emptySet(),now)
        for(i in sorted.indices){
            val options=sorted.drop(i).reversed()
            // Award PPV the best history. Within equal tiers, give the first
            // league feed and the first national network a slight reliability edge.
            val ranked=DirectorRules.broadcasts(picks,options,schedule,now){key->
                when(key){pay.key->12;lp.key,espn.key->1;else->0}
            }
            assertEquals(sorted[i],ranked.single().station)
            assertEquals(sorted[i],DirectorRules.plan(ranked,6,now).visible.single().station)
        }
        assertEquals(sorted-pay,MultiBroadcasts.find(pay,all,schedule,listOf(hoops),emptyList(),now))
        assertEquals(listOf(pay,lp,espn,rsn),EventPriority.stations(choices,hoops.league))
    }
    @Test fun nbaExactMatchAndQualityWithinTier(){
        val alt=station("alt","NBA 08","Other")
        val wrong=station("wrong","NBA League Pass 4 | Boston Celtics vs New York Knicks")
        val missing=station("empty","NBA 06")
        val stale=station("end","NBA League Pass 5")
        val mislabeled=station("badGuide","League Pass | Boston Celtics vs Los Angeles Lakers")
        val schedule=listings+mapOf(alt.key to listOf(basketball),wrong.key to listOf(basketball),
            stale.key to listOf(basketball.copy(end=now)),mislabeled.key to listOf(basketball.copy(title="Boston Celtics vs Chicago Bulls")))
        val all=choices+listOf(alt,wrong,missing,stale,mislabeled)
        try{
            EventPriority.observe(lp.key,720,30f,false)
            EventPriority.observe(alt.key,1080,60f,false)
            val ordered=EventCoverage.games(hoops,all,schedule,now,true).map{it.station}
            assertEquals(listOf(pay,lp,alt,espn,rsn),ordered)
            assertEquals(lp,EventCoverage.games(hoops,all-pay,schedule,now,true){if(it==alt.key)-6 else 0}.first().station)
            assertTrue(EventCoverage.games(hoops.copy(verifiedAt=now-60000),all,schedule,now,true).isEmpty())
        }finally{EventPriority.clear()}
    }
    @Test fun baseballHockeyAndOtherPpvBeforeDedicatedFeeds(){
        for((league,name,group) in listOf(Triple("MLB","MLB.TV 4","Baseball"),Triple("MLB","Game 1","MLB"),
            Triple("NHL","NHL Center Ice 3","Other"),Triple("NHL","Game 3","NHL"),
            Triple("WNBA","WNBA 5","Other"),Triple("MLS","Match 3","Soccer"),
            Triple("Premier League","EPL 2","Other"),Triple("NCAA Football","Game 3","College Football"))){
            val dedicated=station("specific",name,group)
            val g=game.copy(league=league,id="$league/349")
            val all=listOf(ppv,espn,dedicated)
            val rows=EventCoverage.games(g,all,all.associate{it.key to listOf(show)},now,true)
            assertEquals(league,listOf(ppv,dedicated,espn),rows.map{it.station})
            assertEquals(all.toSet(),rows.map{it.station}.toSet())
            assertTrue(EventCoverage.games(g,listOf(dedicated),emptyMap(),now,true).isEmpty())
        }
    }
    @Test fun ppvRemainsFirstForBoxingAndMma(){
        for(promotion in listOf("Boxing","MMA","PFL")){
            val title="$promotion 501 Hart vs Cruz"
            val event=Fight("combat349",title,promotion,now-120000,"MAIN CARD LIVE",verifiedAt=now)
            val dedicated=station("promo","$promotion 501")
            val card=station("card","PPV 2")
            val options=listOf(dedicated,espn,card)+
                if(promotion=="PFL")listOf(station("otherCard","PFL 4")) else emptyList()
            val guide=options.associate{it.key to listOf(show.copy(title="$title Main Card",category=promotion))}
            assertEquals(listOf(card,dedicated,espn),FightData.broadcasts(event,options,guide,now).map{it.station})
        }
    }
    @Test fun nbaFailureMovesThroughVerifiedNetworksWithoutRedirectingManualTv(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val source=Source("https://example.invalid/leagues",limit=1)
        try{
            c.windowFocusChanged(true)
            a.sources=listOf(source);a.lineup=Lineup(choices,"",1)
            a.guide();a.tune(espn);a.expand(true);a.shows=listings
            val player=a.player!!
            assertEquals(espn.url,player.currentMediaItem!!.localConfiguration!!.uri.toString())
            val attempt=GuardianAttempt()
            fun next(s:Station,uri:String)=runBlocking{
                a.guardianAlternative(s,uri,attempt,MultiRouteRecovery())?.station
            }
            // A manual session has its own failure list, just like the player.
            assertNull(runBlocking{a.guardianAlternative(espn,espn.url,GuardianAttempt(),MultiRouteRecovery())})
            a.director.switcher.start(GameSwitch.Route(lp,hoops,null,EventCoverage.option(lp,basketball,"Live game")),save=true)
            a.director.switcher.frame()
            assertEquals(lp,a.playing)
            val tried=listOf(lp,pay,espn,rsn).map{next(lp,it.url)}
            println("TUNER Guardian NBA after LP failure -> "+tried.map{it?.name}+" leases="+Connections.count(source.reservationKey()))
            assertEquals(listOf(pay,espn,rsn,null),tried)
            assertEquals(1,Connections.count(source.reservationKey()))
            assertSame(player,a.player)
        }finally{c.pause().stop().destroy()}
        assertEquals(0,Connections.count(source.reservationKey()))
    }

    @Test fun providerFormatsAndReuse()=runBlocking{
        val g=hoops.copy(first=Side("Golden State Warriors","GS"),second=Side("Phoenix Suns","PHX"))
        val pass=station("pass1","GSW-PHX","USA | NBA League Pass")
        val alt=station("pass2","Dubs @ Suns","NBA LP")
        val paid=station("paid","Warriors vs. Suns","PPV Sports")
        val dedicated=station("ded","GS at PHX","NBA")
        val wrong=station("other","GSW vs LAL","NBA League Pass")
        val old=station("old","2001-01-02 GSW @ PHX","NBA League Pass")
        val different=station("bad","GSW @ PHX","NFL Sunday Ticket")
        val clash=station("clash","GSW-PHX","NBA League Pass")
        val guide=mapOf(clash.key to listOf(basketball.copy(title="Knicks vs Warriors")))
        val channels=listOf(dedicated,wrong,paid,pass,alt,old,different,clash)
        val tuner=EventTuner()
        val pool=tuner.gamePool(channels,guide)
        assertSame(pool,EventTuner().gamePool(channels,guide))
        val ordered=tuner.feeds(g,pool,guide,now,true).map{it.station}
        val labelOnly=station("alias","NBA League Pass 6 | GSW @ PHX","Basketball")
        assertEquals(listOf(pass,paid,labelOnly,dedicated),tuner.feeds(g,listOf(labelOnly,dedicated,paid,pass),guide,now,true).map{it.station})
        assertEquals(listOf(pass,alt,paid,dedicated),ordered)
        EventPriority.confirmed(g,alt.key,now)
        try{
            val picks=tuner.feeds(g,pool,guide,now,true).map{it.station}
            assertEquals(listOf(alt,pass,paid,dedicated),picks)
            val changed=guide+(alt.key to listOf(basketball.copy(title="Celtics vs Lakers")))
            assertEquals(listOf(pass,paid,dedicated),tuner.feeds(g,tuner.gamePool(channels,changed),changed,now,true).map{it.station})
            println("M0751 NBA "+ordered.map{it.group}+" | verified alternative reused within tier and rejected after conflicting guide")
        }finally{EventPriority.clear()}
    }
    @Test fun blackFramesAreNotVideoConfirmation(){
        val watch=WindowRecovery()
        watch.sample(0,false,1,0,GuardianPro.STALL_MS)
        watch.blackSample(500,true)
        watch.sample(750,false,20,750,GuardianPro.STALL_MS)
        assertFalse(watch.confirmedVideo())
        watch.blackSample(1000,false)
        assertTrue(watch.confirmedVideo())
        watch.blackSample(1300,true);assertFalse(watch.confirmedVideo())
        watch.blackSample(1450,false);assertTrue(watch.confirmedVideo())
        println("M0751 Guardian advancing black frames unverified, picture restored after brief fade")
    }
}
