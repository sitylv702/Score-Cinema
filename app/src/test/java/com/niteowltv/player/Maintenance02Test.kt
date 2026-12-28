package com.niteowltv.player

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

/** Exercise the real card, tab, pickers, preference keys and Android Back dispatch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Maintenance02Test{
    private val app get()=RuntimeEnvironment.getApplication()
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val width get()=if(phone)412 else 960
    private val height get()=if(phone)892 else 540
    private val team=Side("New England Patriots","NE",teamId="17")
    private val other=Side("Buffalo Bills","BUF",teamId="2")
    private val director="sports-card-5"

    private fun render(v:View){
        repeat(2){
            v.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            v.layout(0,0,width,height)
            v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
    private fun await(name:String,test:()->Boolean){
        repeat(200){idle();if(test())return;Thread.sleep(10)}
        fail(name)
    }
    private fun View.child(tag:String)=requireNotNull(findViewWithTag<View>(tag)){tag}
    private fun View.all():Sequence<View> = sequence{
        yield(this@all)
        if(this@all is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).all())
    }
    private fun click(v:View,key:String){
        val item=v.child(key)
        assertTrue(key,item.isShown)
        if(!phone)item.requestFocusFromTouch()
        assertTrue(key,item.performClick())
        render(v)
    }
    private fun back(a:PlayerActivity,v:View){
        for(kind in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
            assertTrue(a.dispatchKeyEvent(KeyEvent(kind,KeyEvent.KEYCODE_BACK)))
        idle();render(v)
    }
    private fun setup(){
        if(phone)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-mdpi")
        Signature.init(app)
        app.getSharedPreferences("player",0).edit().putString("director-league","NFL").commit()
        File(app.cacheDir,"league-v1-clubs-football_nfl.json").writeText(LeagueDirectory.encode(listOf(other,team)))
        File(app.cacheDir,"league-v1-table-football_nfl.json").writeText(LeagueDirectory.encode(listOf(team,other)))
    }
    private fun player()=Robolectric.buildActivity(PlayerActivity::class.java,
        Intent(app,PlayerActivity::class.java).putExtra("mode",SportsCenter.MODE)).create().visible()
    private fun enter(a:PlayerActivity):View{
        val v=a.window.decorView.child(SportsCenter.MODE)
        await("active profile"){a.director.follows.viewer=="local"}
        render(v);click(v,"Command Center")
        val hub=v.child("sports-network") as NetworkScreen
        if(!phone){
            val alerts=v.child("sports-card-3")
            assertTrue(alerts.requestFocusFromTouch())
            assertSame(v.child(director),alerts.focusSearch(View.FOCUS_RIGHT))
            assertSame(alerts,v.child(director).focusSearch(View.FOCUS_LEFT))
        }
        click(v,director)
        assertNotNull(v.child("center-list"))
        assertNull(v.findViewWithTag<View>("sports-network"))
        assertSame(hub.follows,a.director.follows)
        if(!phone)assertTrue(v.child("Favorite Teams").hasFocus())
        return v
    }
    private fun snapshot(v:View){
        val bmp=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val path=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(path,"Director.png").outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
        bmp.recycle()
    }
    private fun latest()=requireNotNull(ShadowAlertDialog.getLatestAlertDialog()).also{assertTrue(it.isShowing)}
    @Test fun navigationRefreshAndBack(){
        setup()
        val c=player()
        val a=c.get()
        try{
            val v=enter(a)
            val host=a.director
            val center=SportsCenter::class.java
            val owner=PlayerActivity::class.java.getDeclaredField("sportsCenter").apply{isAccessible=true}.get(a)
            fun job()=center.getDeclaredField("scores").apply{isAccessible=true}.get(owner) as kotlinx.coroutines.Job
            val old=job()
            click(v,"Refresh Sports Data")
            assertTrue(old.isCancelled || old.isCompleted)
            assertNotSame(old,job())
            await("refreshed table"){(center.getDeclaredField("standings").apply{isAccessible=true}.get(owner) as List<*>).size==2}
            render(v)
            snapshot(v)
            click(v,"Sports Preferences")
            assertTrue(host.desk.visible)
            val prefs=latest()
            assertEquals(4,prefs.listView.count)
            prefs.cancel();idle()
            assertFalse(host.desk.visible)
            click(v,"Diagnostics")
            await("activity center"){ShadowAlertDialog.getLatestAlertDialog()?.isShowing==true}
            val diagnostics=latest()
            assertTrue(diagnostics.window!!.decorView.all().filterIsInstance<TextView>().any{it.text=="Guardian Pro Activity Center"})
            diagnostics.cancel();idle()
            click(v,"Standings")
            assertNotNull(v.child("sports-scope"))
            back(a,v)
            assertNotNull(v.child("center-list"))
            back(a,v)
            assertNotNull(v.child("hub-spotlight"))
            if(!phone)assertSame(v.child(director),v.findFocus())
            click(v,director)
            click(v,"Back")
            assertNotNull(v.child(director))
            back(a,v)
            assertNotNull(v.child("elite-sports"))
            if(!phone)assertTrue(v.child("Command Center").hasFocus())
            assertSame(host,a.director);assertNull(a.player)
            println("DIRECTOR shared controller, refresh restarted schedule and read 2 cached standings, existing preferences and Guardian activity opened, nested Back and header Back returned to card, next Back returned to Sports Center")
        }finally{c.destroy()}
    }
    private fun tap(list:ListView,i:Int){
        assertTrue(list.performItemClick(list.adapter.getView(i,null,list),i,i.toLong()))
    }
    private fun pickLeague(v:View,save:Boolean){
        click(v,"Favorite Leagues")
        val d=latest()
        val list=d.listView
        val i=(0 until list.count).first{list.adapter.getItem(it)=="NHL"}
        tap(list,i)
        if(save)d.getButton(AlertDialog.BUTTON_POSITIVE).performClick() else d.cancel()
        idle()
    }
    private fun events():List<HomeEvent>{
        val now=System.currentTimeMillis()
        val whenPlayed=now+7200000L
        return listOf("NFL","NHL","NBA").map{l->
            val pair=when(l){
                "NFL"->team to other
                "NHL"->Side("Vegas Golden Knights","VGK") to Side("Calgary Flames","CGY")
                else->Side("Boston Celtics","BOS") to Side("Los Angeles Lakers","LAL")
            }
            Match(l,l,whenPlayed,pair.first,pair.second,"pre","Scheduled",emptyList(),verifiedAt=now).asEvent(now)
        }
    }
    @Test fun viewerSelectionsPersistAndReachAllSurfaces(){
        setup()
        val account=SportsFollows(app,"primary")
        val player=app.getSharedPreferences("player",0)
        val notices=setOf("league:NBA")
        player.edit().putStringSet(NetworkPolicy.subscriptions,notices).commit()
        val c=player()
        val a=c.get()
        val games=events()
        try{
            val v=enter(a)
            click(v,"Favorite Teams")
            val teams=latest()
            val list=teams.window!!.decorView.all().filterIsInstance<ListView>().first()
            await("cached NFL teams"){list.count==2}
            tap(list,(0 until list.count).first{list.adapter.getView(it,null,list).contentDescription.startsWith(team.name)})
            teams.cancel();idle()
            assertTrue(account.summary().has("NFL",team))
            pickLeague(v,false)
            assertTrue(account.leagues.isEmpty())
            pickLeague(v,true)
            assertEquals(setOf("NHL"),account.leagues)
            assertEquals(account.leagues,a.director.preferences.favoriteLeagues)
            assertEquals(notices,NetworkPolicy.selected(player))
            assertEquals(0,SportsFollows(app,"second-viewer").summary().count)
            assertTrue(SportsFollows(app,"second-viewer").leagues.isEmpty())
            back(a,v)
            val hub=v.child("sports-network") as NetworkScreen
            assertEquals(account.summary(),hub.follows.summary())
            assertEquals(team.name,v.child("command-team").contentDescription)
            back(a,v)
            assertNotNull(v.child("league-NHL"))
            click(v,"Game Day")
            val day=v.child("elite-game-day") as EliteGameDay
            for((choice,id) in listOf(EliteLeagueMenu.LEAGUES to "NHL",EliteLeagueMenu.TEAMS to "NFL")){
                day.bind(games,a.director.follows,false,games.first().start)
                click(day,"day-filter-2")
                val menu=latest().listView
                tap(menu,(0 until menu.count).first{EliteLeagueMenu.restore(menu.adapter.getItem(it).toString())==choice})
                render(day)
                assertEquals(listOf("day-card-"+id),day.all().mapNotNull{it.tag as? String}.filter{it.startsWith("day-card-")}.toList())
            }
            println("DIRECTOR saved Patriots and NHL through pickers, Cancel discarded draft, notifications remained NBA only, second viewer empty, Sports Center spotlight and NHL shortcut visible, Game Day filtered NHL and NFL separately")
        }finally{c.destroy()}
        val re=player()
        try{
            val v=enter(re.get())
            assertEquals(account.summary(),re.get().director.follows.summary())
            assertEquals(setOf("NHL"),re.get().director.preferences.favoriteLeagues)
            click(v,"Favorite Leagues")
            val d=latest()
            val nhl=(0 until d.listView.count).first{d.listView.adapter.getItem(it)=="NHL"}
            // AlertController applies the checked state when a row scrolls into view.
            render(d.window!!.decorView)
            d.listView.setSelectionFromTop(nhl,0)
            render(d.window!!.decorView)
            assertTrue(d.listView.isItemChecked(nhl))
            d.cancel()
        }finally{re.destroy()}
        val main=Robolectric.buildActivity(MainActivity::class.java).create().visible()
        try{
            val home=main.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
            home.viewer="primary";home.hub.load()
            assertEquals(account.summary(),home.hub.pins)
            home.showEvents(games,main.get().logos,""){}
            for((filter,id) in listOf(EliteLeagueMenu.LEAGUES to "NHL",EliteLeagueMenu.TEAMS to "NFL")){
                render(home)
                click(home,"elite-league")
                fun menu()=WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull{
                    it.findViewWithTag<ListView>("elite-league-options")
                }
                await("Home league picker"){menu()!=null}
                val list=menu()!!
                tap(list,(0 until list.count).first{list.adapter.getItem(it)==filter})
                await("Home league filter"){home.chosen==filter && menu()==null}
                render(home)
                assertEquals(listOf(id),EliteLeagueMenu.filter(games,home.hub.pins,filter).map{it.league})
                assertEquals(1,home.findViewWithTag<RecyclerView>("sports-rail").adapter!!.itemCount)
            }
            println("DIRECTOR activity recreation retained checks and team, Elite Home loaded the same profile and displayed only the matching league / team row")
        }finally{main.destroy()}
    }
}
