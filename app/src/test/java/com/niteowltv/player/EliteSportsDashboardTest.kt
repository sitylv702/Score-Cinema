package com.niteowltv.player

import android.content.Intent
import android.graphics.*
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EliteSportsDashboardTest{
    private val app get()=RuntimeEnvironment.getApplication()
    private val mobile get()=BuildConfig.FLAVOR=="mobile"
    private val replay=java.time.Instant.parse("2026-12-14T20:00:00Z").toEpochMilli()
    private fun snapshot(name:String)=File("src/test/resources/discovery",name).readText()
    private val saved by lazy{org.json.JSONObject(snapshot("snapshot.json"))}
    // Reduced December 14 provider snapshots exercise the same season, player, event and
    // publisher parsers as production. No scores or photographs are encoded in any view.
    private inner class Replay(a:PlayerActivity):DiscoveryData(a){
        override suspend fun board(l:String)=saved.optJSONObject(Scoreboards.feeds[l]!!.substringAfter('/')+"board")
        override suspend fun teams(l:String)=saved.optJSONArray("marks").deskObjects().mapNotNull(SportsDesk::side).filter{l=="NFL"}
        override suspend fun core(url:String)=saved.optJSONObject(url)
        override suspend fun month(l:String,first:Long,last:Long)=emptyList<Match>()
        override suspend fun videos(preferred:List<String>,now:Long,show:(List<Highlight>)->Unit){
            val clips=listOf("NFL","NBA","NHL").flatMap{l->
                val source=HighlightCatalog.sources.first{it.league==l}
                val matches=if(l=="NFL")Scoreboards.parse(l,requireNotNull(board(l)).toString(),true) else emptyList()
                HighlightCatalog.parse(snapshot(source.channel+".xml"),source,now,matches)
            }
            show((clips.distinctBy{it.league}+clips).distinctBy{it.id})
        }
    }
    @Suppress("UNCHECKED_CAST")
    private fun pictures(){
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}
            .get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        val owl=File("build/capture-resources/owl_brand_small.png")
        if(owl.exists())cache.put(R.drawable.owl_brand_small,owl.inputStream().use{BitmapFactory.decodeStream(it)})
        for(id in listOf(R.drawable.sc_tunnel,R.drawable.discovery_atlas,R.drawable.sc_vegas)){
            cache.put(id,requireNotNull(BitmapFactory.decodeResource(app.resources,id)))
        }
        val logos=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(null) as android.util.LruCache<String,Bitmap>
        val faces=HashMap<String,File>()
        val base=File("build/discovery-replay")
        val map=File(base,"urls.tsv")
        if(map.isFile)for(row in map.readLines()){
            val (key,name)=row.split('\t')
            val file=File(base,name)
            if(!file.isFile)continue
            if(key.contains("/headshots/")){
                faces[key]=file
                continue
            }
            val bitmap=BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=4})?:continue
            logos.put(key,bitmap)
        }
        if(faces.isNotEmpty()){
            // Route requests to the recorded source bytes. Exercise the production decoder and
            // memory budget instead of injecting already-scaled portraits into the cache.
            val client=OkHttpClient.Builder().addInterceptor{chain->
                val file=faces[chain.request().url.toString()]
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(if(file==null)404 else 200).message("local replay")
                    .body((file?.readBytes()?:ByteArray(0)).toResponseBody()).build()
            }.build()
            LogoLoader::class.java.getDeclaredField("defaultImages").apply{isAccessible=true}.set(null,client)
        }
    }
    private fun layout(v:View,w:Int,h:Int){
        repeat(3){
            v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            v.layout(0,0,w,h)
            v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun capture(v:View,name:String){
        val bmp=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bmp)
        v.draw(canvas)
        val main=Shadows.shadowOf(android.os.Looper.getMainLooper())
        val until=System.nanoTime()+3_000_000_000L
        while(System.nanoTime()<until && v.descendants().any{(it.getTag(R.id.logo_job) as? Job)?.isActive==true}){
            main.idle()
            Thread.sleep(4)
        }
        main.idle()
        layout(v,v.width,v.height)
        bmp.eraseColor(Color.TRANSPARENT)
        v.draw(canvas)
        val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(dir,name+".png").outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
        bmp.recycle()
    }
    private fun View.child(key:String)=requireNotNull(findViewWithTag<View>(key)){key}
    private fun fixture(w:Int,h:Int,body:(PlayerActivity,SportsCenter,EliteSportsDashboard,SportsFollows,List<HomeEvent>)->Unit){
        if(mobile)RuntimeEnvironment.setQualifiers(if(w<h)"w412dp-h892dp-port-xhdpi" else "w892dp-h412dp-land-xhdpi")
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        val center=SportsCenter(a,0){}
        val weather=File("build/discovery-replay/weather.json")
        if(weather.isFile)a.getSharedPreferences("home-dashboard",0).edit().putLong("weatherAt",replay).putString("weatherText",HomeWeather.format(weather.readText())).apply()
        val dashboard=EliteSportsDashboard(a,center,Replay(a)){replay}
        val follows=SportsFollows(a,"replay")
        val events=Scoreboards.parse("NFL",saved.getJSONObject("nflboard").toString()).map{it.asEvent(replay)}
        follows.saveLeagues(setOf("NFL"))
        pictures()
        a.setContentView(dashboard)
        dashboard.bind(events,follows,false)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        layout(dashboard,w,h)
        try{body(a,center,dashboard,follows,events)}finally{controller.destroy()}
    }
    @Test fun featuredCarouselUsesEachEligibleFollowedLeagueOnce(){
        val w=if(mobile)824 else 1920
        val h=if(mobile)1784 else 1080
        fixture(w,h){_,_,v,pins,nfl->
            val logos=RefineReplay.logos()
            try{
                val rows=(nfl+RefineReplay.games.map{it.asEvent(replay)}).distinctBy{it.id}
                pins.saveLeagues(setOf("NFL","NBA","MLB"))
                val cards=weeklyGames(rows,pins.summary(),replay)
                assertEquals(2,cards.size)
                assertEquals(setOf("NFL","NBA"),cards.map{it.league}.toSet())
                v.bind(rows,pins,false);layout(v,w,h)
                val hero=v.child("week")
                val before=hero.contentDescription
                if(mobile)v.child("week-next").performClick() else{
                    assertTrue(hero.requestFocusFromTouch())
                    hero.performClick()
                    for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                        hero.dispatchKeyEvent(KeyEvent(action,KeyEvent.KEYCODE_DPAD_RIGHT))
                }
                layout(v,w,h)
                assertNotEquals(before,hero.contentDescription)
                val after=hero.contentDescription
                capture(v,"FeaturedMatchups")
                if(!mobile){
                    Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(8100,java.util.concurrent.TimeUnit.MILLISECONDS)
                    assertEquals(after,hero.contentDescription)
                    assertTrue(v.back());assertTrue(hero.hasFocus())
                    v.child("Game Day").requestFocusFromTouch()
                }
                v.child("week-prev").performClick()
                assertEquals(before,hero.contentDescription)
            }finally{logos()}
        }
    }
    @Test fun actualDashboard(){
        val w=if(mobile)824 else 1920
        val h=if(mobile)1784 else 1080
        fixture(w,h){a,_,v,pins,events->
            capture(v,"SportsNetwork")
            if(mobile)lower(v) else verifyCanvas(v)
            assertTrue(v.child("week").contentDescription.contains("Steelers"))
            assertEquals(4,v.descendants().count{it.tag?.toString()?.startsWith("leader-")==true})
            val titles=v.descendants().filterIsInstance<TextView>().map{it.text.toString()}.toList()
            assertTrue("Leader labels $titles", "3,759" in titles && "J. BURROW" in titles)
            assertTrue("Photo captions $titles",titles.contains("13.5"))
            val feature=v.child("week")
            feature.performClick()
            if(!mobile && ShadowAlertDialog.getLatestAlertDialog()?.isShowing!=true)feature.performClick()
            assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing)
            ShadowAlertDialog.getLatestAlertDialog().dismiss()
            assertNull(a.player)
            assertNull(v.findViewWithTag<View>("highlights"))
            assertFalse(v.descendants().any{it.tag?.toString()?.startsWith("clip-")==true})
            v.bind(emptyList(),pins,false)
            assertTrue(v.child("week").contentDescription.contains("All Sports"))
            v.bind(events,pins,false)
        }
    }
    @Test @Config(qualifiers="w960dp-h540dp-land-xxxhdpi")
    fun uhd(){
        if(!mobile)fixture(3840,2160){_,_,v,_,_->capture(v,"SportsNetworkUHD");verifyCanvas(v)}
    }
    @Test fun landscape(){
        if(mobile)fixture(1784,824){_,_,v,_,_->capture(v,"SportsWide");lower(v)}
    }
    private fun View.descendants():Sequence<View> = sequence{
        yield(this@descendants)
        if(this@descendants is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).descendants())
    }
    private fun bounds(v:View):Rect{
        val xy=IntArray(2);v.getLocationInWindow(xy)
        return Rect(xy[0],xy[1],xy[0]+v.width,xy[1]+v.height)
    }
    private fun lower(v:View){
        val scroll=v.descendants().filterIsInstance<ScrollView>().first()
        val dock=bounds(v.child("dock-home"))
        scroll.scrollTo(0,scroll.getChildAt(0).height)
        assertTrue(bounds(v.child("browse")).bottom<=v.height && dock.bottom<bounds(v.child("browse")).top)
        assertTrue(bounds(v.child("leaders")).bottom<=bounds(v.child("browse")).top)
        capture(v,if(v.height>v.width)"SportsPanels" else "SportsWidePanels")
        scroll.scrollTo(0,0)
    }
    private fun verifyCanvas(v:View){
        for(key in listOf("sports-card-0","spotlight","sports-games","sports-ticker"))assertNull(v.findViewWithTag<View>(key))
        val tabs=SportsCenter.tabs.map{bounds(v.child(it))}
        val left=bounds(v.child("week"));val right=bounds(v.child("leaders"))
        val low=bounds(v.child("browse"));assertNull(v.findViewWithTag<View>("highlights"))
        val dock=bounds(v.child("dock-sports"))
        assertTrue(tabs.zipWithNext().all{it.first.right<=it.second.left && kotlin.math.abs(it.first.width()-it.second.width())<2})
        assertTrue(tabs.all{it.height().toDouble() in (v.height*.24)..(v.height*.27) && it.bottom<=left.top})
        assertTrue(left.width().toDouble()/(left.width()+right.width()) in .52.. .54)
        assertTrue(low.width()>=v.width*.96)
        assertTrue(left.height().toDouble() in (v.height*.35)..(v.height*.39) && left.top==right.top && left.right<right.left)
        assertTrue(left.bottom==right.bottom && left.bottom<low.top && low.bottom<=v.height && dock.bottom<=tabs.first().top)
        assertTrue(low.left==left.left && low.right==right.right)
        assertTrue(v.descendants().count{it.isFocused}<=1)
        assertTrue(v.descendants().none{it is ScrollView})
        val clipped=v.descendants().filterIsInstance<TextView>().filter{t->t.isShown &&
            (0 until t.lineCount).any{t.layout.getEllipsisCount(it)>0}}.map{it.text}.toList()
        assertTrue("Shortened captions: "+clipped,clipped.isEmpty())
    }
    @Test fun seasonResultsAndSelection(){
        fixture(1920,1080){a,_,v,pins,events->
            val replayData=Replay(a)
            for(l in SeasonLeaders.leagues){
                val result=runBlocking{replayData.leaders(l,replay)}
                assertEquals(l,4,result?.cards?.size)
                if(l=="MLB"){
                    assertEquals("2026",result!!.season)
                    assertEquals(listOf("45",".316","116","252"),result.cards.map{it.top.number})
                }
                if(l=="NHL")assertEquals(".932",result!!.cards.last().top.number)
            }
            assertTrue(SeasonLeaders.parse("MLB",2026,saved.getJSONObject(SeasonLeaders.root("NFL",2026)+"/types/2/leaders")).isEmpty())
            fun advance(id:String,stat:String){
                v.child(id).performClick()
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(250,java.util.concurrent.TimeUnit.MILLISECONDS)
                layout(v,1920,1080)
                assertNotNull(v.child("leader-"+stat))
            }
            advance("leaders-next","POINTS / G")
            advance("leaders-next","HOME RUNS")
            advance("leaders-next","SAVE PCT")
            advance("leaders-previous","BATTING AVG")
            val s=events.first{it.game!!.state=="pre"}
            val later=s.game!!.copy(league="NBA",start=replay+90000000L,id="other").asEvent(replay)
            assertEquals(s.id,gameOfWeek(listOf(later,s),pins.summary(),replay)?.id)
            pins.saveLeagues(setOf("NBA"))
            assertEquals("other",gameOfWeek(listOf(later,s),pins.summary(),replay)?.id)
            assertNull(gameOfWeek(listOf(s.copy(game=s.game!!.copy(state="postponed"))),pins.summary(),replay))
            assertEquals(s.id,gameOfWeek(listOf(s),pins.summary(),s.start)?.id)
            assertNull(a.player)
        }
    }
    @Test fun fourCardsAndReturn(){
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        a.scope.cancel()
        val center=SportsCenter(a,0){}
        center.mount()
        val frame=a.window.decorView.child(SportsCenter.MODE)
        layout(frame,1920,1080)
        SportsCenter::class.java.getDeclaredField("ready").apply{isAccessible=true}.setBoolean(center,true)
        try{
            if(!mobile){
                val tab=frame.child("All Sports")
                assertTrue(tab.requestFocusFromTouch())
                assertSame(frame.child("Game Day"),tab.focusSearch(View.FOCUS_RIGHT))
                assertNotNull(tab.focusSearch(View.FOCUS_DOWN))
            }
            assertNull(frame.findViewWithTag<View>("sports-card-0"))
            frame.child("Command Center").requestFocusFromTouch()
            frame.child("Command Center").performClick()
            layout(frame,1920,1080)
            assertNull(frame.findViewWithTag<View>("sports-ticker"))
            assertNull(frame.findViewWithTag<View>("sports-games"))
            if(!mobile){
                for((i,j) in listOf(0 to 1,1 to 3,3 to 5)){
                    assertSame(frame.child("sports-card-$j"),frame.child("sports-card-$i").focusSearch(View.FOCUS_RIGHT))
                    assertSame(frame.child("sports-card-$i"),frame.child("sports-card-$j").focusSearch(View.FOCUS_LEFT))
                }
            }
            assertNull(frame.findViewWithTag<View>("sports-card-2"))
            for(i in listOf(0,1,3)){
                frame.child("sports-card-$i").requestFocusFromTouch()
                frame.child("sports-card-$i").performClick()
                layout(frame,1920,1080)
                assertEquals(2,center.currentTab)
                assertNotNull(frame.child("destination-$i"))
                if(i==1){
                    assertNotNull(frame.child("destination-2"))
                    assertNotNull(frame.child("sports-scope"))
                    assertNotNull(frame.child("panel-1"))
                    assertNotNull(frame.child("panel-2"))
                }
                assertTrue(center.backToLanding())
                layout(frame,1920,1080)
                if(!mobile)assertTrue(frame.child("sports-card-$i").hasFocus())
            }
            assertTrue(center.backToLanding())
            layout(frame,1920,1080)
            if(!mobile)assertTrue(frame.child("Command Center").hasFocus())
            frame.child("All Sports").performClick()
            assertNotNull(frame.child("Sports Channels"))
            assertTrue(center.backToLanding())
            assertFalse(center.backToLanding())
            assertNotNull(frame.child("elite-sports"))
            assertNull(a.player)
        }finally{center.detach();controller.destroy()}
    }

    @Test fun activePlayerBackAndDock(){
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        a.scope.cancel();a.mode=SportsCenter.MODE;a.root()
        a.openSportsCenter(0)
        val content=a.findViewById<View>(android.R.id.content)
        fun size()=layout(content,1920,1080)
        fun back(){
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK))
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK))
            size()
        }
        try{
            size()
            for(tag in SportsCenter.tabs){
                content.child(tag).performClick()
                size()
                if(tag==FIGHT){
                    assertEquals("fight",Shadows.shadowOf(a).nextStartedActivity.getStringExtra("mode"))
                    assertNotNull(content.child("elite-sports"))
                    assertNull(content.findViewWithTag<View>("center-list"))
                    continue
                }
                assertNotNull(content.child(if(tag=="Command Center")"hub-spotlight" else if(tag=="All Sports")"Sports Channels" else if(tag=="Game Day")"elite-game-day" else "center-list"))
                back()
                assertTrue(a.centerVisible)
                assertNotNull(content.child("elite-sports"))
            }
            for((_,dest) in EliteDock.destinations){
                val button=content.child("dock-$dest")
                assertTrue(button.isClickable && button.isFocusable)
            }
            content.child("dock-live").performClick()
            assertEquals("live",Shadows.shadowOf(a).nextStartedActivity.getStringExtra("mode"))
            assertNull(a.player)
            back()
            assertTrue(a.isFinishing)
        }finally{controller.destroy()}
    }

    @Test fun leagueRailScrollTouchAndRemote(){
        val w=if(mobile)824 else 1920
        val h=if(mobile)1784 else 1080
        fixture(w,h){a,_,v,pins,events->
            pins.saveLeagues(setOf("NBA"))
            v.bind(events,pins,false)
            layout(v,w,h)
            val rail=v.child("browse-row") as HorizontalScrollView
            val row=rail.getChildAt(0) as LinearLayout
            assertEquals("league-NFL",row.getChildAt(0).tag)
            assertEquals("league-NBA",row.getChildAt(1).tag)
            assertEquals(11,row.childCount)
            if(mobile)assertTrue(rail.canScrollHorizontally(1)) else assertFalse(rail.canScrollHorizontally(1))
            assertNull(v.findViewWithTag<View>("highlights-row"))
            if(mobile){
                val t=android.os.SystemClock.uptimeMillis()
                val item=v.child("All Sports")
                for(kind in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                    val e=MotionEvent.obtain(t,t+kind*60,kind,item.width/2f,item.height/2f,0)
                    try{item.dispatchTouchEvent(e)}finally{e.recycle()}
                }
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                assertTrue(v.child("Sports Channels").isClickable)
                assertTrue(v.back())
                layout(v,h,w)
                assertEquals(bounds(v.child("All Sports")).top,bounds(v.child("Fight Night & PPV")).top)
                layout(v,w,h)
                assertTrue(bounds(v.child("All Sports")).bottom<bounds(v.child("Fight Night & PPV")).top)
            }else{
                val nba=v.child("league-NBA")
                assertTrue(nba.requestFocusFromTouch())
                assertSame(v.child("league-NFL"),nba.focusSearch(View.FOCUS_LEFT))
                assertSame(v.child("league-MLB"),nba.focusSearch(View.FOCUS_RIGHT))
                for(key in SportsCenter.tabs){
                    val cur=v.child(key)
                    assertTrue(cur.requestFocusFromTouch())
                    assertTrue(cur.focusSearch(View.FOCUS_UP).tag.toString().startsWith("dock-"))
                    assertTrue(cur.focusSearch(View.FOCUS_DOWN).tag in listOf("week","leaders"))
                }
                assertEquals(1,v.descendants().count{it.isFocused})
            }
            rail.scrollBy(1000,0)
            if(mobile)assertTrue(rail.scrollX>0) else assertEquals(0,rail.scrollX)
            v.child("league-More").performClick()
            layout(v,w,h)
            for(l in Scoreboards.feeds.keys)assertNotNull(v.child("directory-"+l))
            assertTrue(v.back())
            assertNull(a.player)
        }
    }
    @Test fun shortcutsAndChannelsRestoreTheirCaller(){
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java)
            .putExtra("mode","settings")).create().visible()
        val a=controller.get();a.scope.cancel()
        val center=SportsCenter(a,0){}
        center.mount()
        try{
            val root=a.window.decorView.child(SportsCenter.MODE)
            fun size()=layout(root,1920,1080)
            size()
            for(key in listOf("NFL","NBA","MLB","NHL","NCAA","UFC","Boxing","Soccer","NASCAR Cup","PGA Tour")){
                val tile=root.child("league-"+key)
                if(!mobile)assertTrue(tile.requestFocusFromTouch())
                assertTrue(tile.performClick())
                size()
                if(key in listOf("UFC","Boxing")){
                    val intent=Shadows.shadowOf(a).nextStartedActivity
                    assertEquals("fight",intent.getStringExtra("mode"))
                    assertEquals(key,intent.getStringExtra("explore-fighters"))
                }else{
                    val directory=root.child("league-explorer") as LeagueExplorer
                    assertTrue(directory.isShown)
                    assertEquals(key,directory.selectedLeague)
                    assertTrue(center.backToLanding())
                    size()
                    if(!mobile)assertSame(tile,root.findFocus())
                }
            }
            root.child("league-More").performClick()
            size()
            root.child("directory-WNBA").performClick();size()
            assertEquals("WNBA",(root.child("league-explorer") as LeagueExplorer).selectedLeague)
            assertTrue(center.backToLanding());size()
            root.child("Sports Channels").performClick()
            assertEquals("sports",Shadows.shadowOf(a).nextStartedActivity.getStringExtra("mode"))
            assertTrue(center.backToLanding());size()
            assertTrue(root.child("week").isShown)
            assertNull(a.player)
        }finally{center.detach();controller.destroy()}
    }
    @Test fun guestTeamAndLeagueSchedule(){
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java)
            .putExtra("mode","settings")).create().visible()
        val a=controller.get()
        a.scope.cancel()
        val center=SportsCenter(a,0){}
        center.mount()
        try{
            val root=a.window.decorView.child(SportsCenter.MODE)
            fun size()=layout(root,1920,1080)
            size()
            val nfl=root.child("league-NFL")
            nfl.requestFocusFromTouch()
            assertTrue(nfl.performClick())
            size()
            val page=root.child("league-explorer") as LeagueExplorer
            val id=Side("New England Patriots","NE",teamId="17")
            val pins=a.director.follows.summary()
            assertFalse(pins.has("NFL",id))
            val rows=ExplorerDirectory.teams(listOf(id),null)
            page.javaClass.getDeclaredField("source").apply{isAccessible=true}.set(page,rows)
            page.javaClass.getDeclaredMethod("filter",Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType)
                .apply{isAccessible=true}.invoke(page,true,true)
            size()
            val grid=page.child("explorer-list") as RecyclerView
            val team=grid.getChildAt(0)
            team.requestFocusFromTouch()
            assertTrue(team.performClick())
            size()
            fun destination():Any{
                val hub=root.child("sports-network")
                return (NetworkScreen::class.java.getDeclaredField("pages").apply{isAccessible=true}.get(hub) as List<*>).last()!!
            }
            val guest=destination() as NetworkTeams
            assertEquals(Club("NFL",id),NetworkTeams::class.java.getDeclaredField("guest").apply{isAccessible=true}.get(guest))
            assertEquals(pins,a.director.follows.summary())
            assertTrue(center.backToLanding())
            size()
            assertSame(page,root.child("league-explorer"))
            val schedule=page.child("explorer-schedule")
            schedule.requestFocusFromTouch()
            assertTrue(schedule.performClick())
            size()
            val screen=destination() as UnifiedSports
            assertEquals(2,screen.shortcut)
            assertEquals("NFL",UnifiedSports::class.java.getDeclaredField("scope").apply{isAccessible=true}.get(screen))
            assertTrue(center.backToLanding())
            size()
            assertSame(page,root.child("league-explorer"))
            assertEquals(pins,a.director.follows.summary())
            assertNull(a.player)
        }finally{center.detach();controller.destroy()}
    }
    @Test fun staleAndMissingRows(){
        fixture(1920,1080){a,_,_,pins,rows->
            val g=rows.mapNotNull{it.game}.first{it.state=="pre"}
            val data=object:DiscoveryData(a){
                override suspend fun month(l:String,first:Long,last:Long)=listOf(g)
                override suspend fun board(l:String):org.json.JSONObject?=null
                override suspend fun videos(preferred:List<String>,now:Long,show:(List<Highlight>)->Unit)=show(emptyList())
            }
            val screen=EliteSportsDashboard(a,SportsCenter(a,0){},data){replay}
            a.setContentView(screen)
            screen.bind(emptyList(),pins,false)
            layout(screen,1920,1080)
            assertTrue(screen.child("week").contentDescription.contains("Steelers"))
            screen.bind(listOf(g.copy(state="cancelled").asEvent(replay)),pins,false)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            layout(screen,1920,1080)
            assertTrue(screen.child("week").contentDescription.contains("All Sports"))
            assertNull(screen.findViewWithTag<View>("highlights"))
            assertTrue(screen.descendants().filterIsInstance<TextView>().any{it.text.contains("No published NFL")})
            assertNull(a.player)
        }
    }
}
