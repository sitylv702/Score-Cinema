package com.niteowltv.player

import android.app.AlertDialog
import android.content.Context
import android.view.KeyEvent
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class Director346Test {
    private fun saved()=RuntimeEnvironment.getApplication().getSharedPreferences("player",Context.MODE_PRIVATE)
    @org.junit.Before fun optIn(){
        saved().edit().putStringSet(NetworkPolicy.subscriptions,setOf("league:NFL","league:NBA")).apply()
    }
    private val now=System.currentTimeMillis()
    private val g=Match("NFL/test","NFL",now-12000,Side("New England","NE",score="14",teamId="11"),Side("Buffalo","BUF",score="10",teamId="22"),
        "in","2nd",emptyList(),verifiedAt=now,period=2,context=GameContext(clock=353))
    private val teams=setOf(DirectorRules.teamKey("NFL",g.first))
    @Test fun filterEverySportAndTypeAcrossReopen(){
        val n=DirectorPreferences(saved())
        val sports=DirectorPreferences.choices
        for(league in listOf("NFL","NBA","WNBA","MLB","NHL","NCAA Football","NCAA Men","NCAA Women","UFC","Boxing","MLS","WTA","F1","WWE","CFL","Unknown")){
            val category=DirectorPreferences.sport(league)
            assertTrue(category in sports)
            n.set(DirectorPreferences.SPORTS,setOf(category))
            val reopened=DirectorPreferences(saved())
            for(type in DirectorType.values())assertFalse(reopened.allows(league,type))
        }
        n.set(DirectorPreferences.SPORTS,setOf("Women’s College Basketball","NBA"))
        assertTrue(n.sportOn("NFL"));assertTrue(n.sportOn("NCAA Men"));assertTrue(n.sportOn("WNBA"))
        assertFalse(n.allows("NCAA Women",DirectorType.LIVE_SCORE));assertFalse(n.allows("NBA",DirectorType.EXTRA))
        assertEquals("UFC / MMA",DirectorPreferences.sport("PFL"))
        assertEquals("Boxing",DirectorPreferences.sport("Matchroom Boxing"))
        for(type in DirectorType.values()){
            n.set(DirectorPreferences.TYPES,setOf(type.name))
            for(t in DirectorType.values())assertEquals(t!=type,DirectorPreferences(saved()).allows("NFL",t))
        }
        n.set(DirectorPreferences.TYPES,DirectorPreferences.types.toSet())
        assertFalse(n.gameOn())
        n.set(DirectorPreferences.TYPES,emptySet())
        n.set(DirectorPreferences.SPORTS,sports.toSet())
        assertTrue(Scoreboards.feeds.keys.none(n::sportOn))
        n.set(DirectorPreferences.SPORTS,emptySet())
        assertTrue(Scoreboards.feeds.keys.all(n::sportOn))
    }
    @Test fun redZoneNeverInfersPossessionFromFieldPosition(){
        val payload=org.json.JSONObject().put("situation",org.json.JSONObject().put("isRedZone",true)
            .put("possessionText","BUF 9").put("downDistanceText","2nd and 5 at BUF 9"))
        val state=org.json.JSONObject().put("displayClock","5:18")
        val c=GameContext.read(org.json.JSONObject(),payload,state)!!
        val m=g.copy(first=g.first.copy(teamId="11"),second=g.second.copy(teamId="22"),context=c)
        assertNull(DirectorPopup.offense(m))
        assertEquals("Q2 5:18  ·  2nd and 5 at BUF 9",DirectorPopup.gameLine(m,true))
        payload.getJSONObject("situation").put("possession","11")
        val snap=m.copy(context=GameContext.read(org.json.JSONObject(),payload,state))
        assertEquals(m.first,DirectorPopup.offense(snap))
        assertNull(DirectorPopup.offense(snap.copy(second=m.second.copy(teamId="11"))))
        assertNull(DirectorPopup.offense(m.copy(context=c.copy(possessionId="99"))))
    }
    @Test fun onlyVerifiedReasons(){
        val n=DirectorPreferences(saved())
        fun reason(m:Match,old:Match?=null):DirectorType?{
            val p=DirectorRules.rank(listOf(m),teams,now).firstOrNull()?:return null
            return n.reason(p,old,now)
        }
        assertNull(reason(g.copy(context=GameContext(redZone=true))))
        val zone=g.copy(context=GameContext(redZone=true,possessionId="11"))
        assertEquals(DirectorType.ZONE,reason(zone))
        n.set(DirectorPreferences.TYPES,setOf("ZONE"))
        assertNull(reason(zone))
        n.set(DirectorPreferences.TYPES,emptySet())
        assertNull(reason(zone.copy(verifiedAt=now-46000)))
        assertNull(reason(zone.copy(state="pre")))
        assertNull(reason(g))
        val pre=g.copy(state="pre",verifiedAt=now-8000)
        assertEquals(DirectorType.START,reason(g,pre))
        assertNull(reason(g,pre.copy(verifiedAt=now-60000)))
        assertEquals(DirectorType.CLOSE,reason(g.copy(period=4)))
        assertEquals(DirectorType.EXTRA,reason(g.copy(period=5)))
        assertEquals(DirectorType.OPPORTUNITY,reason(g.copy(context=GameContext(opportunity="Bases loaded"))))
        val alerts=DirectorNotices()
        val pick=DirectorRules.rank(listOf(zone),teams,now).single().copy(reason="ZONE")
        assertTrue(alerts.accept(pick,now))
        val refresh=zone.copy(verifiedAt=now+700000)
        assertFalse(alerts.accept(pick.copy(game=refresh),now+700000))
        alerts.update(listOf(g.copy(verifiedAt=now+700000)),now+700000)
        assertTrue(alerts.accept(pick.copy(game=refresh),now+700000))
    }
    @Test fun scoreModesFreshnessAndScoringEvidence(){
        val n=DirectorPreferences(saved())
        val before=g.copy(verifiedAt=now-4000,first=g.first.copy(score="8"))
        val score=g.copy(context=GameContext(playId="22",scoringPlay=true,playType="Passing Touchdown",scoringTeamId="11"))
        val changes=ScoreChanges()
        fun offer(old:Match?=before,row:Match=score,current:String?=null,favorites:Set<String> =teams)=
            changes.accept(old,row,now,current,n,favorites)
        assertEquals(ScoreMode.FOLLOWED,n.scoreMode)
        assertNull(offer(favorites=emptySet()))
        assertNull(offer(current=g.id))
        assertNull(offer(null))
        assertNull(offer(before.copy(verifiedAt=now+1)))
        assertNull(offer(before.copy(verifiedAt=now-60000)))
        assertNull(offer(before.copy(state="pre")))
        assertNull(offer(before.copy(first=g.first.copy(score="18"))))
        assertNull(offer(before.copy(second=g.second.copy(score="3"))))
        assertNull(offer(row=score.copy(context=score.context!!.copy(scoringTeamId="22"))))
        n.choose(ScoreMode.OFF);assertNull(offer())
        n.choose(ScoreMode.ALL)
        assertEquals(ScoreMode.ALL,DirectorPreferences(saved()).scoreMode)
        n.set(DirectorPreferences.SPORTS,setOf("NFL"));assertNull(offer())
        n.set(DirectorPreferences.SPORTS,emptySet())
        n.set(DirectorPreferences.TYPES,setOf("LIVE_SCORE"));assertNull(offer())
        n.set(DirectorPreferences.TYPES,emptySet())
        assertEquals("TOUCHDOWN",offer(favorites=emptySet())?.event)
        assertNull(changes.accept(before.copy(verifiedAt=now+18000),score.copy(verifiedAt=now+20000),now+20000,null,n,teams))
        assertEquals("SCORE +6",ScoreChanges().accept(before,g,now,null,n,teams)?.event)
        val b=g.copy(league="NBA")
        val shots=ScoreChanges()
        fun shot(pts:Int,offset:Long)=shots.accept(b.copy(verifiedAt=now+offset-4000),
            b.copy(verifiedAt=now+offset,first=b.first.copy(score=(14+pts).toString())),now+offset,null,n,emptySet())
        assertNull(shot(2,0));assertNotNull(shot(3,0));assertNull(shot(4,30000))
    }
    @Test fun topBarTimesOutUnlessFocused(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        try{
            c.windowFocusChanged(true)
            val a=c.get()
            val bar=DirectorPopup(a)
            val time=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            fun waitMs(ms:Long)=time.idleFor(ms,java.util.concurrent.TimeUnit.MILLISECONDS)
            fun show()=bar.show("Game started","Verified",null,listOf("DISMISS" to {bar.dismiss()}),alsoBrowsing=true)
            show();waitMs(9600L);assertTrue(bar.visible)
            waitMs(450L);assertFalse(bar.visible)
            show()
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))bar.key(KeyEvent(action,KeyEvent.KEYCODE_MENU))
            waitMs(10100L);assertTrue(bar.visible)
            bar.key(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK));assertFalse(bar.visible)
        }finally{c.pause().stop().destroy()}
    }
    @Test fun settingsPersistAndDisableWomensCollegeScores(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        try{
            val a=c.get()
            c.windowFocusChanged(true)
            val d=a.director
            assertEquals(ScoreMode.FOLLOWED,d.preferences.scoreMode)
            d.desk.preferences()
            val menu=ShadowAlertDialog.getLatestAlertDialog().listView
            val index=(0 until menu.adapter.count).single{(menu.adapter.getView(it,null,menu) as TextView).text=="Sports"}
            menu.performItemClick(menu.adapter.getView(index,null,menu),index,menu.adapter.getItemId(index))
            val screen=ShadowAlertDialog.getLatestAlertDialog()
            fun press(code:Int){
                screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
                screen.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
            }
            val list=screen.listView
            val decor=screen.window!!.decorView
            fun layout(){
                val exact=android.view.View.MeasureSpec.EXACTLY
                decor.measure(android.view.View.MeasureSpec.makeMeasureSpec(950,exact),android.view.View.MeasureSpec.makeMeasureSpec(640,exact))
                decor.layout(0,0,950,640)
            }
            layout();list.requestFocusFromTouch();list.setSelectionFromTop(5,0);layout()
            val prior=list.selectedItemPosition
            assertTrue(prior>0)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(screen.getButton(AlertDialog.BUTTON_POSITIVE).hasFocus())
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertFalse(screen.getButton(AlertDialog.BUTTON_POSITIVE).hasFocus())
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(screen.getButton(AlertDialog.BUTTON_POSITIVE).hasFocus())
            press(KeyEvent.KEYCODE_DPAD_UP);layout()
            assertTrue(list.hasFocus());assertEquals(prior,list.selectedItemPosition)
            press(KeyEvent.KEYCODE_DPAD_LEFT);layout()
            assertEquals(0,list.selectedItemPosition)
            screen.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            assertFalse(d.preferences.sportOn("NFL"))
            screen.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
            assertTrue(d.preferences.sportOn("NFL"))
            d.preferences.set(DirectorPreferences.SPORTS,setOf("Women’s College Basketball"))
            val row=g.copy(league="NCAA Women",id="NCAA Women/002")
            d.preferences.choose(ScoreMode.ALL)
            assertFalse(d.preferences.scores(row,teams))
            assertTrue(DirectorPreferences(saved()).allows("NFL",DirectorType.LIVE_SCORE))
            assertFalse(DirectorPreferences(saved()).allows("NCAA Women",DirectorType.LIVE_SCORE))
            assertTrue("NCAA Women" in Scoreboards.feeds)
            screen.dismiss()
        }finally{c.pause().stop().destroy()}
    }
}
