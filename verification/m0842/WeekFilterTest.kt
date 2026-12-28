package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowListPopupWindow

/** Fixed pregame slate. No live scores, video or provider responses are required. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeekFilterTest {
    private val now=java.time.Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
    private fun game(league:String,n:Int,away:String,home:String,postseason:Boolean=false)=
        Match("$league/$n",league,now+n*3600000L,Side(away,"A$n"),Side(home,"H$n"),
            "pre","Scheduled",emptyList(),context=GameContext(postseason=postseason))
    private val regular=game("NFL",1,"Seattle Seahawks","Chicago Bears")
    private val playoffs=game("NFL",7,"Denver Broncos","Buffalo Bills",true)
    private val favorite=game("NFL",20,"New England Patriots","Miami Dolphins")
    private val nba=game("NBA",5,"Boston Celtics","Phoenix Suns")
    private val other=game("NHL",2,"Vegas Golden Knights","Seattle Kraken",true)
    private val slate=listOf(regular,playoffs,favorite,nba,other).map{it.asEvent(now)}

    @Test fun strictLeagueSelectionAndSignificance(){
        val favoriteKeys=setOf(DirectorRules.teamKey("NFL",favorite.first),DirectorRules.teamKey("NHL",other.first))
        val pins=SportsFollows.Selections(favoriteKeys,emptySet(),setOf("NBA","NFL"))
        assertEquals(listOf("Following Leagues","All Leagues","NBA","NFL"),WeekFilter.options(pins))
        assertEquals(WeekFilter.FOLLOWING,WeekFilter.restore(null,pins))
        assertEquals(WeekFilter.FOLLOWING,WeekFilter.restore("NHL",pins))
        assertEquals(setOf("NFL","NBA"),weeklyGames(slate,pins,now).map{it.league}.toSet())
        assertEquals(setOf("NFL","NBA","NHL"),weeklyGames(slate,pins,now,WeekFilter.ALL).map{it.league}.toSet())
        assertTrue(weeklyGames(slate,pins,now,"NHL").isEmpty())
        assertTrue(weeklyGames(slate,pins.copy(leagues=emptySet()),now).isEmpty())
        assertTrue(weeklyGames(slate,pins.copy(leagues=setOf("MLB")),now).isEmpty())
        val invalid=listOf(regular.copy(state="post"),regular.copy(dateOnly=true),
            game("NFL",169,"Late","Game"),regular.copy(state="postponed")).map{it.asEvent(now)}
        assertTrue(weeklyGames(invalid,pins,now).isEmpty())
        val ranked=weeklyGames(slate+slate,pins,now,"NFL")
        assertEquals(listOf(favorite.id,playoffs.id,regular.id),ranked.map{it.id})
        val college=game("NCAA Men",15,"College A","College B").asEvent(now)
        assertEquals(listOf(college),weeklyGames(slate+college,pins.copy(leagues=setOf("NCAA")),now))
    }

    private class Offline(a:PlayerActivity):DiscoveryData(a){
        override suspend fun board(l:String):JSONObject?=null
        override suspend fun month(l:String,first:Long,last:Long)=emptyList<Match>()
        override suspend fun rankings(l:String,year:String):RankBook?=null
    }

    @Test fun selectCycleRestoreAndUnfollow(){
        val app=RuntimeEnvironment.getApplication()
        val phone=BuildConfig.FLAVOR=="mobile"
        if(phone)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        val ctl=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctl.get()
        val main=Shadows.shadowOf(Looper.getMainLooper())
        val viewer=SportsFollows(a,"week-profile")
        viewer.saveLeagues(setOf("NFL","NBA"))
        viewer.team("NFL",favorite.first,true)
        fun layout(v:View){
            main.idle()
            fun exact(p:Int)=View.MeasureSpec.makeMeasureSpec(p,View.MeasureSpec.EXACTLY)
            repeat(2){
                val w=if(phone)824 else 1920
                val h=if(phone)1784 else 1080
                v.measure(exact(w),exact(h))
                v.layout(0,0,w,h)
            }
        }
        fun show(profile:SportsFollows):EliteSportsDashboard{
            val panel=EliteSportsDashboard(a,SportsCenter(a,0){},Offline(a)){now}
            a.setContentView(panel)
            panel.bind(slate,profile,false)
            layout(panel)
            return panel
        }
        fun View.hero()=requireNotNull(findViewWithTag<View>("week"))
        fun View.filter()=requireNotNull(findViewWithTag<TextView>("week-filter"))
        fun View.checkFilter(label:String){
            assertTrue(filter().text.toString(),filter().text.contains(label))
            assertTrue(filter().isFocusable && filter().isClickable)
        }
        try{
            val board=show(viewer)
            board.checkFilter(WeekFilter.FOLLOWING)
            val hero=board.hero()
            val dimensions=hero.width to hero.height
            assertTrue(hero.contentDescription.contains("Patriots"))
            if(!phone){
                val leaders=board.findViewWithTag<View>("leaders")
                assertTrue(hero.width.toDouble()/(hero.width+leaders.width) in .52.. .54)
                assertTrue(hero.height.toDouble()/board.height in .35.. .39)
                assertEquals(hero.height,leaders.height)
                assertEquals(board.filter().id,hero.nextFocusUpId)
                assertEquals(hero.id,board.filter().nextFocusDownId)
                assertTrue(board.filter().requestFocusFromTouch())
            }
            assertTrue(board.filter().performClick())
            main.idle()
            val menu=requireNotNull(ShadowListPopupWindow.getLatestListPopupWindow())
            assertTrue(menu.isShowing)
            val list=requireNotNull(menu.listView)
            val labels=(0 until list.count).map{list.getItemAtPosition(it).toString()}
            assertEquals(WeekFilter.options(viewer.summary()),labels)
            val target=labels.indexOf("NFL")
            if(phone)assertTrue(menu.performItemClick(target))
            else{
                fun press(code:Int){
                    for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                        assertTrue(list.dispatchKeyEvent(KeyEvent(action,code)))
                }
                repeat(target){press(KeyEvent.KEYCODE_DPAD_DOWN)}
                press(KeyEvent.KEYCODE_DPAD_CENTER)
            }
            layout(board)
            assertFalse(menu.isShowing)
            board.checkFilter("NFL")
            assertEquals(dimensions,hero.width to hero.height)
            if(!phone)assertTrue(hero.requestFocusFromTouch())
            fun step(right:Boolean){
                if(phone)assertTrue(board.findViewWithTag<View>(if(right)"week-next" else "week-prev").performClick())
                else{
                    val code=if(right)KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                    for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                        assertTrue(hero.dispatchKeyEvent(KeyEvent(action,code)))
                    assertTrue(hero.hasFocus())
                }
                layout(board)
            }
            val first=hero.contentDescription.toString()
            assertTrue(first,first.contains("Patriots"))
            step(true)
            assertTrue(hero.contentDescription.toString(),hero.contentDescription.contains("Broncos"))
            step(false)
            assertEquals(first,hero.contentDescription.toString())
            val restored=show(SportsFollows(a,"week-profile"))
            restored.checkFilter("NFL")
            val second=SportsFollows(a,"different-profile")
            second.saveLeagues(setOf("NBA"))
            restored.bind(slate,second,false)
            layout(restored)
            restored.checkFilter(WeekFilter.FOLLOWING)
            assertTrue(restored.hero().contentDescription.contains("Celtics"))
            viewer.saveLeagues(setOf("MLB"))
            restored.bind(slate,viewer,false)
            layout(restored)
            restored.checkFilter(WeekFilter.FOLLOWING)
            val empty=restored.hero().contentDescription.toString()
            assertTrue(empty,empty.contains("No",true) || empty.contains("Follow",true))
            assertTrue(slate.none{empty.contains(it.title)})
            assertEquals(dimensions,restored.hero().width to restored.hero().height)
            restored.selectWeek(WeekFilter.ALL)
            layout(restored)
            restored.checkFilter(WeekFilter.ALL)
            assertTrue(restored.hero().contentDescription.contains("Patriots"))
            val all=show(viewer)
            all.checkFilter(WeekFilter.ALL)
            all.selectWeek(WeekFilter.FOLLOWING)
            viewer.saveLeagues(emptySet())
            all.bind(slate,viewer,false)
            layout(all)
            assertTrue(all.hero().contentDescription.contains("Follow",true))
            assertTrue(slate.none{all.hero().contentDescription.contains(it.title)})
        }finally{ctl.destroy()}
    }
}
