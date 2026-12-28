package com.niteowltv.player

import android.view.*
import android.widget.*
import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.recyclerview.widget.RecyclerView

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Director341Test {
    private val now=System.currentTimeMillis()
    private val game=Match("NFL/100","NFL",now-600000,
        Side("New England Patriots","NE",score="24",teamId="17"),
        Side("Buffalo Bills","BUF",score="21",teamId="2"),
        "in","Q4",listOf("CBS"),verifiedAt=now,period=4,context=GameContext(redZone=true,clock=75))
    private val other=game.copy(id="NFL/101",first=Side("Kansas City Chiefs","KC",score="20"),
        second=Side("New York Jets","NYJ",score="10"),detail="OT",period=5,context=null)
    private val hd=Station("CBS English HD","NFL","a","https://example.invalid/a")
    private val alt=Station("FOX English HD","NFL","b","https://example.invalid/b")
    private val show=Show(game.start,now+600000,"New England Patriots vs Buffalo Bills","Sports")
    private fun picks(vararg games:Match)=DirectorRules.rank(games.toList(),emptySet(),now)

    @Test fun followedTeamOutranksOvertime(){
        val early=game.copy(period=2,detail="Q2",context=null)
        val rows=picks(early,other)
        assertEquals(other,rows.first().game)
        assertEquals("Overtime",rows.first().reason)
        val pinned=DirectorRules.rank(listOf(other,early),setOf(DirectorRules.teamKey("NFL",game.first)),now)
        assertEquals(early,pinned.first().game)
        assertTrue(pinned.first().reason.contains("Following"))
        val finish=picks(game,other).first()
        assertEquals(game,finish.game)
        assertTrue(finish.reason.contains("Red zone"))
        assertTrue(finish.reason.contains("Final two minutes"))
    }
    @Test fun noImaginaryCloseGamesOrClocks(){
        val g=game.copy(first=game.first.copy(score=""),second=game.second.copy(score=""),context=null)
        assertFalse(picks(g).single().alert)
        assertFalse(picks(game.copy(context=null)).single().reason.contains("minutes"))
    }
    @Test fun staleCancelledReplaysAndAmbiguousDoubleHeadersExcluded(){
        for(state in listOf("pre","post","cancelled","delayed","replay","unconfirmed","postponed"))
            assertTrue(picks(game.copy(state=state)).isEmpty())
        assertTrue(picks(game.copy(verifiedAt=now-120000L)).isEmpty())
        assertTrue(picks(game,game.copy(id="NFL/200")).isEmpty())
        assertEquals(1,picks(game,game).size)
    }
    @Test fun alertsAreOptInRateLimitedAndDeduplicated(){
        val n=DirectorNotices()
        assertTrue(n.accept(picks(game).single(),now))
        assertFalse(n.accept(picks(other).single(),now+1000))
        val refreshed=game.copy(verifiedAt=now+100000)
        assertFalse(n.accept(DirectorRules.rank(listOf(refreshed),emptySet(),now+100000).single(),now+100000))
    }
    @Test fun correctMatchupRequiredEvenOnPreferredNetwork(){
        val channels=listOf(alt,hd)
        val rows=picks(game)
        assertTrue(DirectorRules.broadcasts(rows,channels,emptyMap(),now).isEmpty())
        val guide=mapOf(hd.key to listOf(show.copy(title="New England Patriots vs New York Jets")),alt.key to listOf(show))
        assertEquals(alt,DirectorRules.broadcasts(rows,channels,guide,now).single().station)
        assertTrue(DirectorRules.broadcasts(rows,channels,mapOf(hd.key to listOf(show.copy(title=show.title+" Replay"))),now).isEmpty())
    }
    @Test fun autoGridHonorsCapExpirationAndDuplicates(){
        val a=AirPick(picks(game).single(),EventCoverage.option(hd,show,"Live game"))
        val b=AirPick(picks(other).single(),EventCoverage.option(alt,show.copy(title="Kansas City Chiefs vs New York Jets"),"Live game"))
        assertTrue(DirectorRules.grid(listOf(a,b),1,now).isEmpty())
        assertTrue(DirectorRules.grid(listOf(a,a),4,now).isEmpty())
        assertEquals(listOf(hd,alt),DirectorRules.grid(listOf(a,a,b),4,now))
        assertTrue(DirectorRules.grid(listOf(a,b),4,now+700000L).isEmpty())
    }
    @Test fun fiveVerifiedAssignmentsOpenSixPanesAndNoFiller(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val account=Source("https://example.invalid/list",limit=5)
        try{
            val lineup=(1..5).map{i->Station("Fixture $i","NFL","s$i","https://example.invalid/test$i")}
            a.sources=listOf(account);a.lineup=Lineup(lineup,"",5)
            val time=System.currentTimeMillis()
            a.intent.putStringArrayListExtra("director-grid",ArrayList(lineup.map{it.key}))
                .putStringArrayListExtra("director-events",ArrayList((1..5).map{"NFL/$it"}))
                .putExtra("director-expiry",time+45000L).putExtra("director-category","NFL")
                .putExtra("director-selected",time)
            a.mode="multi";a.openMode()
            assertEquals(6,a.layoutCount)
            assertEquals(6,a.tileViews.size)
            assertEquals(lineup,a.assigned.toSortedMap().values.toList())
            assertEquals(5,a.rankedActiveIds().size)
            assertFalse(5 in a.assigned)
            assertTrue(Connections.count(account.reservationKey())<=5)
        }finally{c.pause().stop().destroy()}
        assertEquals(0,Connections.count(account.reservationKey()))
    }
    @Test fun sustainedBufferLossAndRecovery(){
        val b=BufferTrend()
        assertEquals(listOf(0,0,0,-1),listOf(9000L,7000L,4800L,2000L).map{b.sample(it)})
        repeat(7){assertEquals(0,b.sample(9000L))}
        assertEquals(1,b.sample(9000L))
        assertFalse(b.reduced)
        for(ms in listOf(2500L,1900L,1400L,700L,300L))assertEquals(0,b.sample(ms))
    }
    @Test fun historyBoundToHashedKeyAndLimitedAge(){
        val key="a".repeat(64)
        ChannelHistory.open(RuntimeEnvironment.getApplication())
        ChannelHistory.clear()
        try{
            ChannelHistory.record(hd.url,ms=800L)
            assertNull(ChannelHistory.get(hd.url))
            ChannelHistory.record(key,ms=1800L)
            assertEquals(15,ChannelHistory.bufferSeconds(key,15))
            repeat(2){ChannelHistory.record(key,buffer=true)}
            ChannelHistory.record(key,recovered=true)
            assertEquals(20,ChannelHistory.bufferSeconds(key,15))
            assertEquals(25,ChannelHistory.bufferSeconds(key,24))
            assertEquals(1,ChannelHistory.get(key)!!.recovered)
            assertNull(ChannelHistory.get(key,now+8*86400000L))
        }finally{ChannelHistory.clear()}
        assertNull(ChannelHistory.get(key))
    }
    @Test fun teamDirectoryValidatesIdentityAndKeepsNativeRecords(){
        val root=JSONObject("""{"team":{"id":"17","displayName":"New England Patriots","standingSummary":"1st AFC East",
            "links":[{"text":"Roster","href":"https://www.espn.com/roster"}],
            "record":{"items":[{"description":"Overall","type":"total","summary":"7-3","stats":[
            {"displayName":"Wins","value":7},{"displayName":"Missing"}]}]}}}""")
        val p=SportsDesk.teamPage("NFL",game.first,root)!!
        assertEquals("1st AFC East",p.standing)
        assertEquals("Overall  •  7-3",p.records.single())
        assertEquals("Wins  •  7",p.totals.single())
        assertNull(SportsDesk.teamPage("NFL",game.second,root))
    }
    @Test fun teamNewsAndRosterDoNotLeakOtherTeams(){
        val doc=JSONObject("""{"team":{"id":"17","displayName":"New England Patriots"},
          "athletes":[{"items":[{"displayName":"Test Player","injuries":[{"status":"Questionable"}]}]}],
          "articles":[{"headline":"Test report","published":"${Instant.ofEpochMilli(now-10000)}",
          "categories":[{"team":{"id":"17"}}],"links":{"web":{"href":"https://www.espn.com/team"}}}]}""")
        assertEquals("Questionable",SportsDesk.roster(doc,game.first).single().injuries.single())
        assertTrue(SportsDesk.roster(doc,game.second).isEmpty())
        assertEquals("Test report",SportsDesk.news(doc,game.first,now).single().title)
        assertTrue(SportsDesk.news(doc,game.second,now).isEmpty())
        assertTrue(SportsDesk.news(doc,game.first,now+8*86400000L).isEmpty())
    }
    private fun View.nodes():Sequence<View> = sequence{
        yield(this@nodes)
        if(this@nodes is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).nodes())
    }
    @Test fun fullscreenControlsDefaultToManualAndKeepOneLease(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val src=Source("https://example.invalid/list",limit=1)
        fun tap(name:String){
            a.screen.performClick()
            a.window.decorView.nodes().filterIsInstance<Button>().single{it.text==name && it.isShown}.performClick()
        }
        try{
            c.windowFocusChanged(true)
            a.sources=listOf(src);a.lineup=Lineup(listOf(hd,alt),"",1)
            a.guide();a.tune(hd);a.expand(true)
            val original=a.player!!
            tap("Director")
            val center=a.window.decorView.findViewWithTag<View>(SportsCenter.MODE)
            assertTrue(center.isShown)
            assertTrue(center.findViewWithTag<View>("Command Center").isShown)
            val list=center.findViewWithTag<RecyclerView>("center-list")
            @Suppress("UNCHECKED_CAST")
            val adapter=list.adapter as RecyclerView.Adapter<RecyclerView.ViewHolder>
            val labels=(0 until adapter.itemCount).map{n->
                val row=adapter.createViewHolder(list,adapter.getItemViewType(n))
                adapter.bindViewHolder(row,n)
                row.itemView.nodes().filterIsInstance<TextView>().joinToString(" "){it.text}.trim()
            }
            assertTrue(labels.any{it.startsWith("Director Alerts") && it.endsWith("Off")})
            assertTrue(labels.any{it=="Sports Director Notification Preferences"})
            assertTrue(labels.any{it.startsWith("Guardian Pro 3.0")})
            assertFalse(labels.any{it.contains("Replay IQ")})
            assertFalse(a.window.decorView.nodes().filterIsInstance<Button>().any{it.text.contains("Replay IQ")})
            a.onBackPressed()
            assertFalse(a.centerVisible)
            assertSame(original,a.player)
            assertEquals(1,Connections.count(src.reservationKey()))
        }finally{c.pause().stop().destroy()}
        assertEquals(0,Connections.count(src.reservationKey()))
    }

    private fun manualScenario(limit:Int){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val src=Source("https://example.invalid/break",limit=limit)
        val dir=java.io.File(a.cacheDir,"game-days").apply{mkdirs()}
        val day=GameCalendar.format(now,"yyyyMMdd")
        val tomorrow=GameCalendar.format(GameCalendar.shift(now,1),"yyyyMMdd")
        val start=Instant.ofEpochMilli(now).toString()
        val body="""{"events":[{"competitions":[{"id":"100","date":"$start","status":{"clock":75,"period":4,"type":{"state":"in"}},
          "situation":{"isRedZone":true},"competitors":[
          {"homeAway":"away","score":24,"team":{"id":"17","displayName":"New England Patriots","abbreviation":"NE"}},
          {"homeAway":"home","score":{"displayValue":"21"},"team":{"id":"2","displayName":"Buffalo Bills","abbreviation":"BUF"}}]},
          {"id":"101","date":"$start","status":{"period":5,"type":{"state":"in"}},"competitors":[
          {"homeAway":"away","team":{"displayName":"Kansas City Chiefs","abbreviation":"KC"}},
          {"homeAway":"home","team":{"displayName":"New York Jets","abbreviation":"NYJ"}}]}]}]}"""
        try{
            c.windowFocusChanged(true)
            org.robolectric.Shadows.shadowOf(a.getSystemService(android.app.ActivityManager::class.java)).setMemoryClass(256)
            a.pref.edit().putBoolean("director-on",true).apply()
            a.sources=listOf(src);a.lineup=Lineup(listOf(hd,alt),"",limit)
            a.guide();a.tune(hd);a.expand(true)
            a.shows=mapOf(hd.key to listOf(show),alt.key to listOf(show.copy(title="Kansas City Chiefs vs New York Jets")))
            java.io.File(dir,"football_nfl-$day.json").writeText(body)
            java.io.File(dir,"football_nfl-$tomorrow.json").writeText("""{"events":[]}""")
            kotlinx.coroutines.runBlocking{a.director.load(true)}
            val current=a.director.game()!!
            assertEquals(75,current.context?.clock)
            assertEquals(true,current.context?.redZone)
            assertEquals("21",current.second.score)
            assertEquals("17",current.first.teamId)
            val item=a.director.other()!!
            assertEquals(alt,item.station)
            assertEquals(2,a.director.available().size)
            val ex=a.player!!
            val popup=a.director
            val focus=a.currentFocus
            val root=a.window.decorView
            fun tap(key:Int){
                for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                    assertTrue(a.dispatchKeyEvent(KeyEvent(action,key)))
            }
            fun button(name:String)=root.nodes().filterIsInstance<Button>().first{it.text==name && it.visibility==View.VISIBLE}
            // A master switch alone must not enroll the viewer in every NFL game.
            popup.alert(item)
            assertFalse(root.nodes().filterIsInstance<Button>().any{it.text=="WATCH NOW" && it.isShown})
            assertSame(focus,a.currentFocus)
            assertEquals(hd,a.playing)
            a.pref.edit().putStringSet(NetworkPolicy.subscriptions,setOf("league:NFL")).apply()
            kotlinx.coroutines.runBlocking{popup.load(true)}
            popup.alert(item)
            assertSame(focus,a.currentFocus)
            tap(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(button("WATCH NOW").hasFocus())
            assertEquals(hd,a.playing)
            val nowKey=android.os.SystemClock.uptimeMillis()
            val ok=KeyEvent.KEYCODE_DPAD_CENTER
            // Ignore orphan releases, repeats, a held select and an action canceled by navigation.
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,ok))
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_DOWN,ok,1))
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_UP,ok,0))
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_DOWN,ok,0))
            assertEquals(hd,a.playing)
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_DOWN,ok,1))
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_UP,ok,0))
            assertEquals(hd,a.playing)
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_DOWN,ok,0))
            tap(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(button("DISMISS").hasFocus())
            a.dispatchKeyEvent(KeyEvent(nowKey,nowKey,KeyEvent.ACTION_UP,ok,0))
            assertEquals(hd,a.playing)
            assertTrue(button("DISMISS").hasFocus())
            tap(KeyEvent.KEYCODE_DPAD_LEFT)
            tap(KeyEvent.KEYCODE_BACK)
            assertSame(focus,a.currentFocus)
            assertSame(ex,a.player)
            popup.alert(item)
            tap(KeyEvent.KEYCODE_DPAD_UP);tap(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(button("DISMISS").hasFocus())
            val confirm=if(limit==1)KeyEvent.KEYCODE_ENTER else KeyEvent.KEYCODE_DPAD_CENTER
            fun remotePress(){
                val t=android.os.SystemClock.uptimeMillis()
                a.dispatchKeyEvent(KeyEvent(t,t,KeyEvent.ACTION_DOWN,confirm,0))
                a.dispatchKeyEvent(KeyEvent(t+41,t+45,KeyEvent.ACTION_UP,confirm,0))
            }
            remotePress()
            assertFalse(root.nodes().filterIsInstance<Button>().any{it.text=="WATCH NOW"})
            assertEquals(hd,a.playing)
            popup.alert(item)
            tap(KeyEvent.KEYCODE_DPAD_UP)
            a.pref.edit().putStringSet(DirectorPreferences.SPORTS,setOf("NFL")).apply()
            assertFalse(root.nodes().filterIsInstance<Button>().any{it.text=="WATCH NOW"})
            assertEquals(hd,a.playing)
            a.pref.edit().remove(DirectorPreferences.SPORTS).apply()
            kotlinx.coroutines.runBlocking{a.director.load(true)}
            popup.alert(item)
            // The remote can deliver OK before the release for Up.
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP))
            assertEquals(hd,a.playing)
            remotePress()
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_UP))
            assertEquals(alt,a.playing)
            assertSame(ex,a.player)
            assertEquals(1,Connections.count(src.reservationKey()))
            // Explicit synthetic first-frame signal. Decoder behavior is measured separately on the emulator.
            popup.switcher.frame()
            assertTrue(popup.hasReturn)
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(500))
            a.screen.performClick()
            assertTrue(button("RETURN TO GAME").performClick())
            assertEquals(hd,a.playing)
            popup.switcher.frame()
            assertFalse(popup.hasReturn)
            assertSame(ex,a.player)
            assertEquals(1,Connections.count(src.reservationKey()))
        }finally{
            java.io.File(dir,"football_nfl-$day.json").delete()
            java.io.File(dir,"football_nfl-$tomorrow.json").delete()
            c.pause().stop().destroy()
        }
        assertEquals(0,Connections.count(src.reservationKey()))
    }
    @Test fun popupFocusAndExplicitSwitchReturn()=manualScenario(2)
    @Test fun oneStreamSwitchPreservesLease()=manualScenario(1)
    @Test fun unknownLimitStillUsesOneLease()=manualScenario(0)

    @Test fun guardianAdjustsAnAdaptiveTrackAndRestoresTheUserLimit(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val ex=a.engine(live=true)
        try{
            fun format(rate:Int)=androidx.media3.common.Format.Builder().setSampleMimeType("video/avc").setAverageBitrate(rate).build()
            val hi=format(6000000)
            val group=androidx.media3.common.TrackGroup(format(1500000),hi)
            val handled=androidx.media3.common.C.FORMAT_HANDLED
            val tracks=androidx.media3.common.Tracks(listOf(androidx.media3.common.Tracks.Group(
                group,true,intArrayOf(handled,handled),booleanArrayOf(false,true))))
            var available=0L
            var limits=ex.trackSelectionParameters.buildUpon().setMaxVideoBitrate(7500000).build()
            val api=androidx.media3.exoplayer.ExoPlayer::class.java
            val player=java.lang.reflect.Proxy.newProxyInstance(api.classLoader,arrayOf(api)){_,method,args->
                when(method.name){
                    "isPlaying","getPlayWhenReady"->true
                    "getPlaybackState"->androidx.media3.common.Player.STATE_READY
                    "getCurrentTracks"->tracks
                    "getVideoFormat"->hi
                    "getTotalBufferedDuration"->available
                    "getTrackSelectionParameters"->limits
                    "setTrackSelectionParameters"->{limits=args!![0] as androidx.media3.common.TrackSelectionParameters;null}
                    else->method.invoke(ex,*(args?:emptyArray()))
                }
            } as androidx.media3.exoplayer.ExoPlayer
            a.health.start(player,hd)
            var sampleTime=2000L
            for(value in listOf(9000L,7000L,4800L,2000L)){
                available=value
                a.health.tick(player,sampleTime);sampleTime+=2000L
            }
            assertEquals(1500000,limits.maxVideoBitrate)
            available=9000
            repeat(8){a.health.tick(player,sampleTime);sampleTime+=2000L}
            assertEquals(7500000,limits.maxVideoBitrate)
            a.health.stop(player)
        }finally{ex.release();c.pause().stop().destroy()}
    }
}
