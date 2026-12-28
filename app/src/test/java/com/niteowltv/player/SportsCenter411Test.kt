package com.niteowltv.player

import android.content.Intent
import android.graphics.Insets
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.LinearLayoutManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SportsCenter411Test {
    private val app get()=RuntimeEnvironment.getApplication()
    private val mobile get()=BuildConfig.FLAVOR=="mobile"
    private val now=System.currentTimeMillis()
    private val team=Side("New England Patriots","NE",teamId="17")
    private val other=Side("Buffalo Bills","BUF",teamId="2")
    private fun game(n:Int,l:String="NFL",live:Boolean=false):HomeEvent{
        val match=Match("test-$n",l,now+(if(live)-300000 else 300000)+n,team,other,
            if(live)"in" else "pre",if(live)"Q1" else "",listOf("CBS"),verifiedAt=now)
        return HomeEvent(match.id,match.first.name+" vs "+match.second.name,match.start,match.detail,live,false,emptyList(),
            league=l,phase=if(live)0 else 1,network="CBS",game=match)
    }
    private fun size(v:View,w:Int=960,h:Int=540){
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        v.layout(0,0,w,h);v.viewTreeObserver.dispatchOnPreDraw()
    }
    @Test fun leagueDirectoryIndependentOfDailySchedule(){
        assertTrue(LeagueDirectory.leagues.containsAll(listOf("NBA","NFL","MLB","NHL","WNBA","NCAA Football","NCAA Men","NCAA Women","MLS","Premier League")))
        assertTrue(LeagueDirectory.bySport.getValue("Basketball").contains("WNBA"))
        assertFalse("MLB" in LeagueDirectory.bySport.getValue("Football"))
        assertFalse("ATP" in LeagueDirectory.leagues)
        val sample=JSONObject("""{"sports":[{"leagues":[{"teams":[{"team":{"id":"17","displayName":"New England Patriots","logos":[{"href":"https://example.invalid/a.png"}]}},{"team":{"id":"2","displayName":"Buffalo Bills"}},{"team":{"id":"17","displayName":"New England Patriots"}}]}]}]}""")
        val rows=SportsDesk.teams(sample)
        assertEquals(listOf(other.name,team.name),rows.map{it.name})
        assertTrue(rows.last().logo.startsWith("https"))
        assertEquals(rows,LeagueDirectory.decode(LeagueDirectory.encode(rows)))
        assertEquals(600,LeagueDirectory.sorted((1..600).map{Side("Fixture $it","",teamId="$it")}).size)
        val table=SportsDesk.standings(JSONObject("""{"children":[{"name":"East","standings":{"entries":[{"team":{"id":"2","displayName":"Buffalo Bills"},"stats":[{"name":"wins","displayValue":"4"},{"name":"losses","displayValue":"3"}]}]}}]}"""))
        assertEquals("East · 4–3",table.single().record)
    }
    @Test fun oldFavoritesAndSearchStayScoped(){
        app.getSharedPreferences("elite-follows",0).edit().putStringSet("teams-A",setOf("Old team")).commit()
        app.getSharedPreferences("player",0).edit().putStringSet("director-teams",setOf("MLB|prior")).commit()
        val f=SportsFollows(app,"A")
        f.team("NFL",team,true);f.team("NFL",team,true);f.team("NBA",other,true);f.saveLeagues(setOf("NHL","MLB"))
        val pins=SportsFollows(app,"A").summary()
        assertEquals(4,pins.count);assertTrue(pins.has("NFL",Side("Old team","")))
        assertEquals(listOf(team),pins.matches("NFL",listOf(team,other),"PatrIo",true))
        assertTrue(pins.matches("NBA",listOf(team),"",true).isEmpty())
        assertFalse(SportsFollows(app,"B").summary().has("NFL",team))
        assertTrue("MLB|prior" in pins.keys)
        f.team("NFL",team,false);assertFalse(f.summary().has("NFL",team));assertTrue(f.summary().has("NBA",other))
        f.removeName("Old team");assertEquals(2,f.summary().count)
    }
    @Test fun favoriteFiltersLiveFirstWithoutAutoselection(){
        val f=SportsFollows(app,"A")
        val games=listOf(game(1),game(2,"NBA",true),game(3,"NHL"),game(4).copy(phase=2))
        assertTrue(f.summary().filter(games,"Following").isEmpty())
        f.team("NFL",team,true);f.saveLeagues(setOf("NHL"))
        assertEquals(listOf("test-1","test-3"),f.summary().filter(games,"Following").map{it.id})
        assertEquals("test-2",f.summary().filter(games,"All Leagues").first().id)
        assertEquals(listOf("test-1"),f.summary().filter(games,"NFL").map{it.id})
        assertTrue(EventLabels.compact(game(0)).contains("CBS"))
        val live=game(1,live=true);assertTrue(EventLabels.fresh(live))
        assertFalse(EventLabels.safe(live.copy(game=live.game!!.copy(verifiedAt=1L))).live)
    }
    @Test fun historyUsesTrackingRulesAndResumesExactEpisode(){
        fun row(i:Int)=JSONObject().put("id","m$i").put("type","movie").put("name","Movie $i")
            .put("position",60000L).put("duration",240000L).put("at",i)
        val series=row(81).put("type","series").put("episodeSeason",2).put("episodeNumber",7).put("entryKey","series|m81|special-7")
        val records=(1..70).map{row(it)}+listOf(row(7).put("at",90).put("hidden",true),row(72).put("finished",true),
            row(73).put("finished",true).put("nextItem",row(74).put("position",0)),series)
        val out=ContinueProjection.read("viewer",records)
        assertEquals(71,out.size);assertTrue(out.all{it.profile=="viewer"})
        assertEquals(.25f,out.first().percent,.001f);assertTrue(out.first().meta.contains("3 min left"))
        assertTrue(out.first().meta.contains("S2 E7"));assertFalse(out.any{it.name=="Movie 7"||it.name=="Movie 72"})
        assertFalse(out[1].resume)
        Signature.init(app)
        val c=Robolectric.buildActivity(MainActivity::class.java).create()
        out.first().asSpotlight(c.get()).invoke()
        val i=shadowOf(c.get()).nextStartedActivity
        assertEquals("viewer",i.getStringExtra("signature-profile"))
        assertTrue(i.getBooleanExtra("signature-resume",false))
        assertEquals("special-7",JSONObject(i.getStringExtra("signature-item")!!).getString("episodeId"))
        c.destroy()
    }
    @Test fun dropdownAndInsetSafety(){
        Signature.init(app)
        val c=Robolectric.buildActivity(MainActivity::class.java).create()
        val a=c.get()
        var chosen="NFL"
        val choices=LeagueChoices(a,"NFL"){chosen=it}
        choices.choose("NBA");assertEquals("NBA",chosen)
        choices.choose("ATP");assertEquals("NBA",chosen)
        choices.choose("NCAA Women");assertEquals("NCAA Women",chosen)
        val root=FrameLayout(a)
        MobileNavigation.safeArea(root)
        val win=WindowInsets.Builder().setInsetsIgnoringVisibility(WindowInsets.Type.navigationBars(),Insets.of(0,0,0,68))
            .setVisible(WindowInsets.Type.navigationBars(),false).build()
        root.dispatchApplyWindowInsets(win)
        assertTrue(root.paddingBottom>=68)
        c.destroy()
    }
    @Test fun horizontalRowsRecycleAndRestoreIndependently(){
        Signature.init(app)
        val c=Robolectric.buildActivity(MainActivity::class.java).create().visible()
        val a=c.get()
        val home=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
        var opened=""
        val games=List(40){game(it)}
        home.showEvents(games,a.logos,""){opened=it.id}
        size(home)
        val sport=home.findViewWithTag<RecyclerView>("sports-rail")
        val history=home.findViewWithTag<RecyclerView>("watch-rail")
        assertEquals(40,sport.adapter!!.itemCount)
        assertTrue(sport.childCount in 1..8)
        assertTrue(sport.computeHorizontalScrollRange()>sport.computeHorizontalScrollExtent())
        sport.scrollBy(810,0)
        val left=sport.computeHorizontalScrollOffset();assertTrue(left>0)
        assertEquals(0,history.computeHorizontalScrollOffset())
        home.showEvents(games.map{it.copy(network="Network")},a.logos,""){opened=it.id}
        size(home);assertEquals(left,sport.computeHorizontalScrollOffset())
        val state=Bundle();home.rememberRail(state)
        val rail=EliteRail(home,false)
        val items=(0..39).map{n->RailItem("title$n","Episode $n","",progress=.5f){opened="title$n"}}
        rail.render("owner",items);size(rail,410,95)
        rail.list.scrollBy(600,0);val offset=rail.list.computeHorizontalScrollOffset()
        assertTrue(offset>0)
        rail.save(state)
        val restored=EliteRail(home,false)
        restored.restore(state);restored.render("owner",items);size(restored,410,95)
        assertEquals(offset,restored.list.computeHorizontalScrollOffset())
        val visible=restored.list.getChildAt(0);visible.performClick();assertEquals(visible.tag,opened)
        sport.scrollToPosition(0);size(home)
        sport.getChildAt(0).performClick()
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing)
        ShadowAlertDialog.getLatestAlertDialog().dismiss()
        home.showEvents(listOf(game(55,live=true)),a.logos,""){opened=it.id}
        size(home);sport.getChildAt(0).performClick();assertEquals("test-55",opened)
        c.destroy()
    }
    private fun View.views():Sequence<View> = sequence{
        yield(this@views)
        if(this@views is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).views())
    }
    @Test fun pickerUsesFullCachedDirectoryAndRetainsCrossLeagueChoices(){
        Signature.init(app)
        val c=Robolectric.buildActivity(MainActivity::class.java).create().visible()
        val a=c.get();val owner=SportsFollows(a,"viewer")
        val football=java.io.File(a.cacheDir,"league-v1-clubs-football_nfl.json")
        val basketball=java.io.File(a.cacheDir,"league-v1-clubs-basketball_nba.json")
        football.writeText(LeagueDirectory.encode(listOf(team,other)))
        basketball.writeText(LeagueDirectory.encode(listOf(Side("Test club","TEST",teamId="9"))))
        var changed=0
        TeamPicker(a,owner,a.scope,a.logos){changed++}.show("NFL")
        val dialog=ShadowAlertDialog.getLatestAlertDialog()
        val decor=dialog.window!!.decorView
        val list=decor.views().filterIsInstance<ListView>().first()
        val search=decor.views().filterIsInstance<EditText>().first()
        val only=decor.views().filterIsInstance<CheckBox>().first()
        val selectors=decor.views().filterIsInstance<LeagueChoices>().first()
        fun waitFor(count:Int){
            for(i in 0..90){
                shadowOf(android.os.Looper.getMainLooper()).idle()
                if(list.adapter.count==count)break
                Thread.sleep(15)
            }
            size(decor,600,500)
            assertEquals(count,list.adapter.count);assertTrue(list.height>0)
        }
        fun tapFirst(){
            assertTrue(list.performItemClick(list.adapter.getView(0,null,list),0,0))
        }
        try{
            waitFor(2);search.setText("Patri");waitFor(1)
            tapFirst();assertTrue(owner.summary().has("NFL",team))
            search.setText("");only.isChecked=true;waitFor(1)
            only.isChecked=false
            selectors.choose("NBA");waitFor(1)
            tapFirst();assertEquals(2,SportsFollows(a,"viewer").summary().count)
            selectors.choose("NFL");waitFor(2)
            only.isChecked=true;waitFor(1);tapFirst()
            assertFalse(owner.summary().has("NFL",team));assertEquals(1,owner.summary().count)
            assertEquals(3,changed)
        }finally{
            dialog.dismiss();football.delete();basketball.delete();c.destroy()
        }
    }
    @Test fun focusNavigationLeagueSelectionAndIndependentOffsets(){
        Signature.init(app)
        val c=Robolectric.buildActivity(MainActivity::class.java).create().visible()
        val a=c.get()
        val home=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
        home.viewer="rail-user"
        val prefs=SportsFollows(a,"rail-user")
        prefs.saveLeagues(setOf("NFL","NBA"));home.hub.load()
        val events=List(24){game(it,if(it%3==0)"NBA" else "NFL")}
        home.showEvents(events,a.logos,""){}
        size(home)
        val sport=home.findViewWithTag<RecyclerView>("sports-rail")
        assertNull(home.findViewWithTag<View>("league-MLB"))
        home.findViewWithTag<View>("league-NFL").performClick()
        size(home);assertEquals(16,sport.adapter!!.itemCount)
        sport.scrollBy(690,0)
        val prior=sport.computeHorizontalScrollOffset()
        assertTrue(prior>0)
        home.findViewWithTag<View>("league-NBA").performClick()
        size(home);assertEquals(8,sport.adapter!!.itemCount)
        home.findViewWithTag<View>("league-NFL").performClick()
        size(home);assertEquals(prior,sport.computeHorizontalScrollOffset())
        assertEquals("NFL",a.getSharedPreferences("elite-follows",0).getString("home-league-rail-user",null))
        val left=home.findViewWithTag<View>("dock-home")
        val right=home.findViewWithTag<View>("dock-live")
        assertEquals(right.id,left.nextFocusRightId);assertEquals(left.id,right.nextFocusLeftId)
        assertTrue(left.requestFocusFromTouch());assertSame(right,left.focusSearch(View.FOCUS_RIGHT))
        right.requestFocus();assertTrue(right.hasFocus());assertFalse(left.hasFocus())
        assertEquals(1,home.views().count{it.isFocused})
        c.destroy()
    }
    @Test fun dockCaptionsFitPortraitAndLandscape(){
        Signature.init(app)
        for((w,h) in if(mobile)listOf(412 to 892,892 to 412) else listOf(960 to 540)){
            RuntimeEnvironment.setQualifiers("w"+w+"dp-h"+h+"dp-"+(if(w<h)"port" else "land")+"-mdpi")
            val c=Robolectric.buildActivity(MainActivity::class.java).create().visible()
            val a=c.get()
            val v=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            size(v,w,h)
            for((name,key) in EliteDock.destinations){
                val entry=v.findViewWithTag<ViewGroup>("dock-"+key)
                val label=entry.getChildAt(1) as TextView
                assertTrue(name,label.paint.measureText(name)<=label.width+1)
                if(mobile)assertTrue(entry.height>=48)
            }
            val screen=android.graphics.Rect()
            val dock=android.graphics.Rect()
            assertTrue(v.findViewWithTag<RecyclerView>("sports-rail").parent is EliteRail)
            v.getGlobalVisibleRect(screen)
            assertTrue(v.findViewWithTag<View>("dock-home").getGlobalVisibleRect(dock))
            assertTrue(dock.bottom<=screen.bottom)
            c.destroy()
        }
    }
    private fun snapshot(v:View,name:String){
        val w=if(mobile)412 else 960
        val h=if(mobile)892 else 540
        size(v,w,h)
        val frame=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(frame))
        val out=java.io.File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        java.io.File(out,"$name.png").outputStream().use{assertTrue(frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))}
        frame.recycle()
    }
    @Test fun integratedTabsAndCommandActions(){
        if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-mdpi")
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        a.scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        val view=SportsCenter(a,0){}
        view.mount();size(a.findViewById(android.R.id.content))
        assertEquals(0,view.currentTab)
        snapshot(a.window.decorView.findViewWithTag(SportsCenter.MODE),"SportsCenter")
        for(i in listOf(1,3,2)){
            a.window.decorView.findViewWithTag<View>(SportsCenter.tabs[i]).performClick()
            size(a.findViewById(android.R.id.content))
            if(i==3){
                assertEquals("fight",org.robolectric.Shadows.shadowOf(a).nextStartedActivity.getStringExtra("mode"))
                assertEquals(0,view.currentTab)
                continue
            }
            assertEquals(i,view.currentTab)
            if(i==1){
                assertNotNull(a.window.decorView.findViewWithTag<View>("elite-game-day"))
                assertNull(a.window.decorView.findViewWithTag<View>("Open Game Day"))
                assertTrue(view.backToLanding())
                size(a.findViewById(android.R.id.content))
            }
            if(i==2){
                assertNull(a.window.decorView.findViewWithTag<View>("sports-card-2"))
                for(n in listOf(0,1,3))assertTrue(a.window.decorView.findViewWithTag<View>("sports-card-$n").isShown)
                assertNull(a.window.decorView.findViewWithTag<View>("center-list"))
                assertNull(a.window.decorView.findViewWithTag<View>("sports-ticker"))
                snapshot(a.window.decorView.findViewWithTag(SportsCenter.MODE),"CommandCenterEmpty")
                a.window.decorView.findViewWithTag<View>("dock-sports").performClick()
                assertEquals(0,view.currentTab)
            }
            assertNull(a.player)
        }
        view.detach();controller.destroy()
    }
    @Test fun primaryMigrationAndDirectorIdentity(){
        val store=app.getSharedPreferences("elite-follows",0)
        val player=app.getSharedPreferences("player",0)
        val legacy="football/nfl|new england"
        store.edit().putStringSet("clubs-local",setOf(legacy))
            .putStringSet("leagues-local",setOf("basketball/nba"))
            .putStringSet("leagues-primary",setOf("NHL")).commit()
        player.edit().putString("director-id-"+legacy,"17")
            .putStringSet(NetworkPolicy.subscriptions,setOf("league:MLS"))
            .putString("director-league","WNBA").commit()
        val p=SportsFollows(app,"primary")
        val migrated=p.summary()
        assertEquals(setOf("NBA","NHL"),migrated.leagues)
        assertTrue(migrated.has("NFL",team));assertFalse(migrated.has("NBA",team))
        assertTrue(migrated.accepts("Favorite Teams",game(1)))
        assertFalse(migrated.accepts("Favorite Leagues",game(1)))
        assertTrue(migrated.accepts("Favorite Leagues",game(2,"NBA")))
        assertFalse(migrated.accepts("Favorite Teams",game(2,"NBA")))
        assertFalse(SportsFollows(app,"other").summary().has("NFL",team))
        assertEquals(migrated,SportsFollows(app,"local").summary())
        assertEquals(migrated,SportsFollows(app,"primary").summary())
        assertFalse(store.contains("clubs-local"))
        p.team("NFL",team,false)
        p.saveLeagues(emptySet())
        assertTrue(SportsFollows(app,"primary").summary().keys.isEmpty())
        assertTrue(SportsFollows(app,"local").leagues.isEmpty())
        assertEquals(setOf("league:MLS"),player.getStringSet(NetworkPolicy.subscriptions,emptySet()))
        val restricted=SportsFollows(app,null)
        restricted.saveLeagues(setOf("CFL"));assertEquals(setOf("CFL"),SportsFollows(app,null).leagues)
        assertTrue(SportsFollows(app,"primary").leagues.isEmpty())
    }
}
