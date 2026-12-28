package com.niteowltv.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.BitmapFactory
import okhttp3.ResponseBody.Companion.toResponseBody
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-mdpi",application=EliteHomeMinorTest.Viewer::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EliteHomeMinorTest {
    class Viewer:NiteOwlApplication(),CinemaSource,EliteFeatureSource{
        var user="home-test"
        override fun homeViewer()=user
        var samples:List<CinemaTitle>?=null
        override fun homeTitles()=samples?:listOf(title("in progress","Continue Watching",true))
        var featureRequests=0
        override fun featuredTitles(profile:String):List<CinemaTitle>{
            featureRequests++
            return listOf(title("library","Trending movies"))
        }
        fun title(name:String,row:String,resume:Boolean=false)=CinemaTitle(name,row,"Movie","",user,
            JSONObject().put("type","movie").put("id",name).put("name",name).toString(),resume,0f)
    }
    private val app get()=RuntimeEnvironment.getApplication() as Viewer
    private val mobile=BuildConfig.FLAVOR=="mobile"
    private val now=System.currentTimeMillis()
    private val team=Side("Fixture One","ONE",teamId="test")
    private val other=Side("Fixture Two","TWO")
    private fun game(n:Int,league:String="NFL",live:Boolean=false):HomeEvent{
        val g=Match("fixture-$n",league,now+(if(live)-60000 else 60000)+n,team,other,
            if(live)"in" else "pre",if(live)"Q1" else "",emptyList(),verifiedAt=now)
        return HomeEvent(g.id,"Fixture matchup $n",g.start,g.detail,live,false,emptyList(),
            league=league,phase=if(live)0 else 1,game=g,shortTitle="ONE vs TWO",timeLabel="Fixture")
    }
    private fun size(v:View,w:Int,h:Int){
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        v.layout(0,0,w,h);v.viewTreeObserver.dispatchOnPreDraw()
    }
    private fun idle()=shadowOf(android.os.Looper.getMainLooper()).idle()
    // Robolectric resets the Activity looper between tests. Do not inherit in-flight image
    // requests whose completion was queued on the preceding test's discarded looper.
    @org.junit.Before fun coldArt(){DashboardArt.trim()}
    @org.junit.After fun releaseArt(){DashboardArt.trim()}
    private fun await(attempts:Int=150,predicate:()->Boolean){
        for(i in 0..attempts){idle();if(predicate())return;Thread.sleep(10)}
        assertTrue(predicate())
    }
    private fun home(w:Int=960,h:Int=540,density:Int=1,block:(EliteHome,MainActivity)->Unit){
        RuntimeEnvironment.setQualifiers("w"+w+"dp-h"+h+"dp-"+(if(w<h)"port" else "land")+(if(density==3)"-xxhdpi" else "-mdpi"))
        Signature.init(app)
        app.getSharedPreferences("home-dashboard",0).edit().putLong("weatherAt",System.currentTimeMillis()).commit()
        val db=app.getDatabasePath("ondemand-niteowl.db")
        db.parentFile!!.mkdirs();db.createNewFile()
        val c=Robolectric.buildActivity(MainActivity::class.java).create().visible()
        val a=c.get()
        val v=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        try{
            v.start(scope)
            await{v.viewer==app.user && v.cinema.isNotEmpty()}
            size(v,w*density,h*density)
            block(v,a)
        }finally{v.stop();scope.cancel();c.destroy()}
    }

    @Test fun balancedIncludingWrapAndUnequalPools(){
        for(s in 1..9)for(t in 1..9){
            val cycle=EliteHighlights.alternate(List(s){"s$it"},List(t){"t$it"})
            assertEquals(cycle.size/2,cycle.count{it.startsWith("s")})
            assertTrue(cycle.indices.all{cycle[it].first()!=cycle[(it+1)%cycle.size].first()})
            assertEquals(minOf(6,s)+minOf(6,t),cycle.toSet().size)
        }
        assertEquals(listOf("only"),EliteHighlights.alternate(emptyList(),listOf("only")))
    }

    @Test fun followedTeamLiveMajorAndUpcomingCombatSurviveCrowding(){
        val prefs=SportsFollows(app,"home-test")
        prefs.team("MLB",team,true)
        val day=ScheduleDates.dayAt(now,3)
        val fights=HomeEvents(app).nextFights(listOf(
            Fight("box","Boxing fixture","Boxing",day,"UPCOMING"),
            Fight("mixed","MMA fixture","UFC",day+60000,"UPCOMING"),
            Fight("cancel","Removed fixture","PFL",day,"CANCELLED")))
        assertEquals(setOf("box","mixed"),fights.map{it.id}.toSet())
        val rows=List(18){game(it,"NBA",true)}+game(40,"MLB")+game(41)+fights+
            game(47,"NFL").copy(phase=2)+game(48,"NFL",true).copy(game=null)
        val picks=EliteHighlights.games(rows,prefs.summary(),now)
        assertTrue(picks.first().live)
        assertTrue(picks.map{it.league}.containsAll(listOf("NFL","NBA","Boxing","UFC","MLB")))
        assertFalse(picks.any{it.id in listOf("fixture-47","fixture-48")})
    }

    @Test fun filterIncludesFamiliesExactAndFollowingWithoutMutatingPins(){
        val prefs=SportsFollows(app,"filters")
        prefs.saveLeagues(setOf("MLB","WNBA"));prefs.team("NFL",team,true)
        val ids=listOf("NFL","MLB","NBA","NHL","NCAA Football","NCAA Men","NCAA Women","UFC","PFL","Boxing","MLS","Premier League")
        val events=ids.mapIndexed{i,s->game(i,s)}+game(35,"NBA").copy(phase=2)
        val pins=prefs.summary()
        val entries=EliteLeagueMenu.options(events,pins.leagues,"NBA")
        assertEquals(listOf("All Leagues","Favorite Leagues","Favorite Teams","MLB","WNBA"),entries.take(5))
        assertTrue(entries.containsAll(Scoreboards.feeds.keys))
        assertEquals(entries.distinct(),entries)
        fun matches(label:String)=EliteLeagueMenu.filter(events,pins,label).map{it.league}.toSet()
        assertEquals(ids.toSet(),matches("All Leagues"))
        assertEquals(setOf("MLB"),matches("Favorite Leagues"))
        assertEquals(setOf("NFL"),matches("Favorite Teams"))
        assertEquals(setOf("MLS","Premier League"),matches("Soccer"))
        assertEquals(setOf("NCAA Men","NCAA Women"),matches("NCAA Basketball"))
        assertEquals(setOf("PFL","UFC"),matches("UFC / MMA"))
        for(id in ids)assertEquals(setOf(id),matches(id))
        assertEquals(pins,prefs.summary())
    }

    @Test fun bannerIgnoresClockAndEventRefresh(){
        home{v,a->
            val banner=v.findViewWithTag<EliteStadium>("elite-stadium")
            assertFalse(banner.isClickable || banner.isFocusable)
            for(tag in listOf("feature","feature-info","previous","next"))assertNull(v.findViewWithTag<View>(tag))
            val rows=listOf(game(1,live=true),game(2,"NBA"),game(3,"MLB"))
            val launched=mutableListOf<String>()
            await(500){DashboardArt.stadium(banner,banner.decodeWidth)!=null}
            fun draw()=Bitmap.createBitmap(banner.width,banner.height,Bitmap.Config.ARGB_8888).also{banner.draw(Canvas(it))}
            val initial=draw()
            repeat(3){i->
                v.showEvents(rows,a.logos,"refresh $i"){launched+=it.id}
                shadowOf(android.os.Looper.getMainLooper()).idleFor(8100,java.util.concurrent.TimeUnit.MILLISECONDS)
                val next=draw()
                assertTrue(next.sameAs(initial))
                next.recycle()
            }
            initial.recycle()
            assertEquals(0,app.featureRequests)
            assertEquals(rows.size,v.findViewWithTag<RecyclerView>("sports-rail").adapter!!.itemCount)
            assertTrue(launched.isEmpty())
            assertNull(shadowOf(a).nextStartedActivity)
        }
    }

    private fun options()=WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull{
        it.findViewWithTag<ListView>("elite-league-options")
    }
    private fun press(v:View,code:Int){
        v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
        v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
        idle()
    }
    private fun tap(list:ListView,index:Int){
        val row=list.getChildAt(index-list.firstVisiblePosition)
        val time=android.os.SystemClock.uptimeMillis()
        for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
            val e=MotionEvent.obtain(time,time+20,action,list.width*.5f,row.y+row.height/2f,0)
            list.dispatchTouchEvent(e);e.recycle()
        }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(250,java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    @Test fun anchoredLeagueChoiceFocusTouchAndProfileRestoration(){
        val rows=listOf(game(1),game(2,"NBA"),game(3,"NBA"),game(4,"MLB"))
        SportsFollows(app,app.user).saveLeagues(setOf("WNBA"))
        val width=if(mobile)412 else 960
        val height=if(mobile)892 else 540
        home(width,height){v,a->
            v.showEvents(rows,a.logos,""){}
            size(v,width,height)
            val trigger=v.findViewWithTag<TextView>("elite-league")
            val rail=v.findViewWithTag<RecyclerView>("sports-rail")
            assertEquals(4,rail.adapter!!.itemCount)
            assertTrue(trigger.requestFocusFromTouch())
            if(mobile)trigger.performClick() else press(trigger,KeyEvent.KEYCODE_DPAD_CENTER)
            await{options()!=null}
            val list=options()!!
            assertEquals("WNBA",list.adapter.getItem(3))
            val idx=(0 until list.count).first{list.adapter.getItem(it)=="NBA"}
            await{list.childCount>idx}
            assertEquals(EliteLeagueMenu.LEAGUES,list.adapter.getItem(1))
            assertEquals(EliteLeagueMenu.TEAMS,list.adapter.getItem(2))
            capture(list.rootView,"Home-League-Menu")
            if(mobile)tap(list,idx) else {
                repeat(idx){press(list,KeyEvent.KEYCODE_DPAD_DOWN)}
                val pointed=list.getChildAt(idx-list.firstVisiblePosition) as TextView
                assertEquals("NBA",pointed.text.toString())
                assertEquals(0x4545c8ff,(pointed.background as android.graphics.drawable.ColorDrawable).color)
                press(list,KeyEvent.KEYCODE_DPAD_CENTER)
            }
            await{options()==null}
            size(v,width,height)
            assertTrue(trigger.text.contains("NBA"))
            if(!mobile)assertTrue(trigger.hasFocus())
            assertEquals(2,rail.adapter!!.itemCount)
            assertTrue(v.findViewWithTag<TextView>("dates").text.startsWith("Today"))
            assertNull(shadowOf(a).nextStartedActivity)
            trigger.performClick()
            await{options()!=null}
            assertEquals("NBA",options()!!.let{it.adapter.getItem(it.checkedItemPosition)})
            val decor=options()!!.rootView
            press(decor,KeyEvent.KEYCODE_BACK)
            await{options()==null}
            assertEquals("NBA",a.getSharedPreferences("elite-follows",0).getString("home-league-"+app.user,null))
            capture(v,"HomeMinor")
        }
        home(if(mobile)892 else width,if(mobile)412 else height){v,a->
            v.showEvents(rows,a.logos,""){}
            assertEquals(2,v.findViewWithTag<RecyclerView>("sports-rail").adapter!!.itemCount)
            val filter=v.findViewWithTag<TextView>("elite-league")
            assertTrue(filter.text.contains("NBA"))
            filter.requestFocusFromTouch();idle()
            filter.performClick();await{options()!=null}
            assertEquals("NBA",options()!!.let{it.adapter.getItem(it.checkedItemPosition)})
            press(options()!!.rootView,KeyEvent.KEYCODE_BACK);await{options()==null}
            assertNull(v.findViewWithTag<View>("league-All Leagues"))
            filter.performClick();await{options()!=null}
            val optionsList=options()!!
            assertEquals("All Leagues",optionsList.adapter.getItem(0))
            optionsList.performItemClick(optionsList.getChildAt(0),0,0)
            await{options()==null}
            if(!mobile)assertTrue(filter.hasFocus())
            assertEquals(4,v.findViewWithTag<RecyclerView>("sports-rail").adapter!!.itemCount)
            v.findViewWithTag<View>("league-WNBA").performClick()
        }
        app.user="isolated"
        home{v,_->assertTrue(v.findViewWithTag<TextView>("elite-league").contentDescription.contains("All Leagues"))}
    }

    @Test fun scrollBeyondFirstPageAndCancelOrSelect(){
        home{v,a->
            val entries=EliteLeagueMenu.options(emptyList(),emptySet(),SportsFollows.ALL)
            val index=entries.indexOf("Soccer")
            assertTrue(index>8)
            val rows=listOf(game(4,"NBA"),game(5,"MLS"),game(6,"Premier League"),game(9,"MLS").copy(start=now-1000))
            v.showEvents(rows,a.logos,""){}
            val trigger=v.findViewWithTag<TextView>("elite-league")
            val rail=v.findViewWithTag<RecyclerView>("sports-rail")
            assertEquals(3,rail.adapter!!.itemCount)
            trigger.requestFocusFromTouch()
            trigger.performClick();await{options()!=null}
            val list=options()!!
            repeat(index+1){press(list,KeyEvent.KEYCODE_DPAD_DOWN)}
            press(list,KeyEvent.KEYCODE_DPAD_UP)
            val target=(0 until list.adapter.count).first{list.adapter.getItem(it)=="Soccer"}
            await{list.firstVisiblePosition>0 && target in list.firstVisiblePosition..list.lastVisiblePosition}
            val pointed=list.getChildAt(target-list.firstVisiblePosition) as TextView
            assertTrue(pointed.text.contains("Soccer"))
            assertEquals(0x4545c8ff,(pointed.background as android.graphics.drawable.ColorDrawable).color)
            press(list,KeyEvent.KEYCODE_ENTER)
            await{options()==null}
            assertEquals(2,rail.adapter!!.itemCount)
            trigger.performClick();await{options()!=null}
            press(options()!!,KeyEvent.KEYCODE_DPAD_UP)
            press(options()!!.rootView,KeyEvent.KEYCODE_BACK);await{options()==null}
            assertEquals("Soccer",a.getSharedPreferences("elite-follows",0).getString("home-league-"+app.user,null))
            assertEquals(2,rail.adapter!!.itemCount)
        }
    }

    @Test fun noFeaturedFightShortcutOnHome(){
        home{v,a->
            val day=ScheduleDates.dayAt(now,5)
            val rows=HomeEvents(a).nextFights(listOf(Fight("box","Boxing fixture","Boxing",day,"UPCOMING")))
            assertTrue(rows.any{it.title.contains("Boxing fixture")})
            v.showEvents(listOf(game(1),game(2)),a.logos,""){}
            assertEquals(2,v.findViewWithTag<RecyclerView>("sports-rail").adapter!!.itemCount)
            assertNull(v.findViewWithTag<View>("feature-info"))
            assertNull(shadowOf(a).nextStartedActivity)
        }
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun completedHomeCardIsLabeledAndStillLaunches(){
        val w=if(mobile)412 else 960
        val h=if(mobile)892 else 540
        home(w,h){v,a->
            val clock=System.currentTimeMillis()
            val game=DayReplay.games().first().copy(start=clock-7200000,verifiedAt=clock)
            val strip=v.findViewWithTag<RecyclerView>("sports-rail")
            var launch:HomeEvent?=null
            fun publish(g:Match){
                v.showEvents(listOf(g.asEvent(clock)),a.logos,""){launch=it}
                repeat(3){idle();size(v,w,h)}
            }
            publish(game)
            assertTrue(strip.getChildAt(0).contentDescription.contains("LIVE"))
            publish(game.copy(state="post",end=clock,detail="Final"))
            assertNull(launch)
            val card=strip.getChildAt(0)
            assertTrue(card.contentDescription.contains("Final"))
            assertFalse(card.contentDescription.contains("LIVE"))
            card.performClick()
            assertEquals(game.id,launch?.id);assertFalse(requireNotNull(launch).live)
            println("M07.3-HomeCard "+game.id+" Live -> Final, zero automatic launches, click forwarded with live=false")
        }
    }

    @Test fun stackedHomeFromSharedScheduleAndSampleHistory(){
        val w=if(mobile)412 else 1920
        val h=if(mobile)892 else 1080
        android.os.SystemClock.setCurrentTimeMillis(RefineReplay.at)
        val samples=listOf("Breaking Bad" to "tt0903747","Interstellar" to "tt0816692","Game of Thrones" to "tt0944947",
            "The Dark Knight" to "tt0468569","Inception" to "tt1375666")
        // Isolated test viewer, deliberately synthetic playback positions. No device or account access.
        app.samples=ContinueProjection.read(app.user,samples.mapIndexed{i,(name,id)->
            val series=i==0 || i==2
            JSONObject().put("name",name).put("id",id).put("type",if(series)"series" else "movie")
                .put("at",12345-i).put("duration",if(series)3000000L else 9000000L).put("position",910000L+i*501000L)
                .put("background","https://images.metahub.space/background/medium/$id/img").apply{
                    if(series)put("episodeSeason",1).put("episodeNumber",2).put("episodeId","$id:1:2")
                }
        })
        val field=SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}
        val previous=field.get(SharedArt)
        field.set(SharedArt,okhttp3.OkHttpClient.Builder().addInterceptor{chain->
            val req=chain.request()
            val file=RefineReplay.files[req.url.toString()]
            okhttp3.Response.Builder().request(req).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(if(file==null)404 else 200).message("Recorded").body((file?.readBytes()?:byteArrayOf()).toResponseBody()).build()
        }.build())
        val restore=RefineReplay.logos()
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}.get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        val prior=cache.snapshot()
        try{
            home(w,h){v,a->
                for(id in listOf(R.drawable.refined_home,R.drawable.owl_brand_small))cache.put(id,BitmapFactory.decodeResource(a.resources,id))
                val store=HomeEvents(a)
                // Rebase only the test clock for the recorded pregame slate. The JVM wall
                // clock used by Home eligibility is independent of Android's shadow clock.
                val rendered=System.currentTimeMillis()
                val offset=rendered-RefineReplay.at
                val rows=store.games(Slate(RefineReplay.games,0,false,true),RefineReplay.at).map{e->
                    val game=requireNotNull(e.game)
                    e.copy(start=game.start+offset,game=game.copy(start=game.start+offset,verifiedAt=rendered))
                }
                v.showEvents(rows,a.logos,""){}
                val watch=v.findViewWithTag<RecyclerView>("watch-rail")
                val sports=v.findViewWithTag<RecyclerView>("sports-rail")
                fun layout(){repeat(3){idle();size(v,w,h)}}
                layout()
                assertEquals(5,watch.adapter!!.itemCount)
                assertTrue(watch.getChildAt(0).contentDescription.contains("S1 E2"))
                fun top(view:View)=IntArray(2).also{view.getLocationInWindow(it)}[1]
                assertTrue(top(watch)>top(sports)+sports.height)
                if(!mobile){
                    assertEquals(5,(watch.layoutManager as androidx.recyclerview.widget.LinearLayoutManager).findLastCompletelyVisibleItemPosition()+1)
                    assertTrue(top(v.findViewWithTag("dock-home"))<top(sports))
                }
                if(RefineReplay.files.isNotEmpty())await{
                    (0 until watch.childCount).all{((watch.getChildAt(it) as FrameLayout).getChildAt(0) as ImageView).drawable!=null}
                }
                val scroll=v.findViewWithTag<ScrollView>("elite-feed")
                val dock=v.findViewWithTag<View>("elite-home-dock")
                val banner=v.findViewWithTag<EliteStadium>("elite-stadium")
                await(500){DashboardArt.stadium(banner,banner.decodeWidth)!=null}
                scroll.scrollTo(0,0);layout()
                assertTrue(sports.adapter!!.itemCount>1)
                capture(v,"M07.3-Home")
                val fixed=top(dock)
                val panel=v.findViewWithTag<View>("watch-group")
                assertEquals(if(mobile)85 else 395,banner.height)
                assertTrue(top(sports)+sports.height<=h)
                assertTrue(top(panel)<h)
                assertEquals(if(mobile)146 else 220,panel.height)
                println("M07.3-rows "+w+"x"+h+" banner "+top(banner)+"-"+(top(banner)+banner.height)+
                    " sports heading "+top(v.findViewWithTag("sports-heading"))+" continue group "+top(panel)+
                    " history "+top(watch)+"-"+(top(watch)+watch.height))
                scroll.scrollTo(0,scroll.getChildAt(0).height);layout()
                // A portrait viewport can fit the entire fixture below the wide masthead.
                val range=(scroll.getChildAt(0).height-scroll.height).coerceAtLeast(0)
                if(!mobile || w>h)assertTrue(range>0)
                assertEquals(range,scroll.scrollY)
                println("M07.3-scroll "+w+"x"+h+" reached "+scroll.scrollY+" of "+range)
                assertEquals(fixed,top(dock))
                assertTrue(top(watch)+watch.height<=v.height)
                capture(v,"M07.3-Home-Scrolled")
                if(System.currentTimeMillis()<rows.minOf{it.start}){
                    assertEquals(8,sports.adapter!!.itemCount)
                    assertNull(v.findViewWithTag<View>("elite-sport"))
                    val controls=listOf("elite-league","dates","sports-all").map{
                        v.findViewWithTag<TextView>(it)
                    }
                    for(control in controls){
                        assertTrue(control.isFocusable && control.width>0)
                        assertEquals(control.text.toString(),0,control.layout.getEllipsisCount(0))
                        val xy=IntArray(2);control.getLocationInWindow(xy)
                        assertTrue(xy[0]>=0 && xy[0]+control.width<=v.width)
                    }
                    assertNull(v.findViewWithTag<View>("league-Following"))
                    assertEquals(8,sports.adapter!!.itemCount)
                }
                watch.getChildAt(0).performClick()
                assertTrue(shadowOf(a).nextStartedActivity.getBooleanExtra("signature-resume",false))
            }
        }finally{
            restore();field.set(SharedArt,previous);app.samples=null
            cache.evictAll();prior.forEach{(key,b)->cache.put(key,b)}
        }
    }
    private fun capture(v:View,name:String){
        val frame=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(frame))
        val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(dir,"$name.png").outputStream().use{assertTrue(frame.compress(Bitmap.CompressFormat.PNG,100,it))}
        frame.recycle()
    }

    @Test fun platinumSourceAndStatusControls(){
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        app.assets.open(EliteStadium.ART).use{BitmapFactory.decodeStream(it,null,opts)}
        assertEquals(1536,opts.outWidth);assertEquals(512,opts.outHeight)
        assertEquals(1,EliteStadium.sampleFor(3840,8*1024*1024))
        home(if(mobile)412 else 960,if(mobile)892 else 540){v,_->
            val head=v.findViewWithTag<ViewGroup>("elite-branding")
            val status=(0 until head.childCount).map{head.getChildAt(it)}
            assertFalse(status.any{it is DashboardPicture})
            assertFalse(status.any{it is TextView && it.text.toString()=="ELITE EDITION"})
            val clock=status.filterIsInstance<TextClock>().single()
            assertEquals("America/Los_Angeles",clock.timeZone)
            assertTrue(clock.isShown && clock.width>0 && clock.text.isNotBlank())
            assertTrue(v.weather.isShown && v.weather.width>0)
            v.weather.text="Las Vegas, NV"
            val bell=v.findViewWithTag<View>("notifications")
            assertTrue(bell.isShown && bell.isFocusable && bell.performClick())
            idle()
            val dialog=ShadowAlertDialog.getLatestAlertDialog()
            assertTrue(dialog.isShowing)
            assertEquals("Notifications",shadowOf(dialog).title.toString())
            dialog.dismiss()
            println("M07.3 status • weather view visible • Pacific clock • notification dialog opened")
        }
    }
    @Test fun denseScreenUsesUndistortedMasterAndReusesDecode(){
        val w=if(mobile)412 else 3840
        val h=if(mobile)892 else 2160
        val density=if(mobile)3 else 1
        home(w,h,density){v,_->
            val hero=v.findViewWithTag<EliteStadium>("elite-stadium")
            assertEquals(w*density,v.width)
            assertEquals(h*density,v.height)
            val width=hero.decodeWidth
            await(500){DashboardArt.stadium(hero,width)!=null}
            val art=DashboardArt.stadium(hero,width)!!
            assertEquals(1536,art.width);assertEquals(512,art.height)
            assertEquals(if(mobile)254 else 790,hero.height)
            comparePhoto(hero,art)
            assertSame(art,DashboardArt.stadium(hero,width))
            await(500){DashboardArt.frame(hero,R.drawable.refined_home)!=null}
            capture(v,"M07.3-Dense")
        }
    }

    // Compare the complete Android banner against the supplied 1536 x 316 art region.
    private fun comparePhoto(hero:EliteStadium,art:Bitmap){
        val w=hero.width;val h=hero.height
        assertEquals(hero.resources.displayMetrics.widthPixels,w)
        assertTrue(kotlin.math.abs(w*316/1536.0-h)<=.5)
        val frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val reference=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        hero.draw(Canvas(frame))
        Canvas(reference).drawBitmap(art,android.graphics.Rect(0,99,1536,415),
            android.graphics.Rect(0,0,w,h),android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        assertTrue("Logo, lettering and metal should match the approved crop",frame.sameAs(reference))
        for(y in listOf(0,h-1)){
            val edge=IntArray(w)
            frame.getPixels(edge,0,w,0,y,w,1)
            assertTrue(edge.all{android.graphics.Color.alpha(it)==255})
            assertTrue(edge.distinct().size>10)
        }
        println("M07.3 source rows 99 through 414, full-width Android banner "+w+"x"+h+" matched")
        frame.recycle();reference.recycle()
    }
    @Test fun fixedDockAndRemotePath(){
        for((w,h) in if(mobile)listOf(412 to 892,892 to 412,360 to 800,320 to 720,800 to 360,720 to 320) else listOf(960 to 540)){
            home(w,h){v,_->
                val root=v.getChildAt(0) as LinearLayout
                val brand=v.findViewWithTag<View>("elite-branding")
                val dock=v.findViewWithTag<View>("elite-home-dock")
                val scroll=v.findViewWithTag<ScrollView>("elite-feed")
                val hero=v.findViewWithTag<EliteStadium>("elite-stadium")
                val first=v.findViewWithTag<View>("dock-home")
                val live=v.findViewWithTag<View>("card-live")
                assertFalse(hero.isFocusable)
                assertSame(brand,root.getChildAt(0))
                assertSame(dock,root.getChildAt(root.childCount-2))
                assertSame(scroll,root.getChildAt(root.childCount-1))
                assertTrue(brand.bottom<=dock.top && dock.bottom<=scroll.top)
                assertEquals(root.height,scroll.bottom)
                assertNull(scroll.findViewWithTag<View>("dock-home"))
                assertEquals(8,(first.parent as ViewGroup).childCount)
                assertTrue(first.requestFocusFromTouch())
                assertSame(live,first.focusSearch(View.FOCUS_DOWN))
                assertTrue(live.requestFocus())
                assertSame(first,live.focusSearch(View.FOCUS_UP))
                val fixed=dock.top
                scroll.scrollTo(0,scroll.getChildAt(0).height)
                // A portrait viewport can fit the entire fixture below the wide masthead.
                val range=(scroll.getChildAt(0).height-scroll.height).coerceAtLeast(0)
                if(!mobile || w>h)assertTrue(range>0)
                assertEquals(range,scroll.scrollY)
                println("M07.3-scroll "+w+"x"+h+" reached "+scroll.scrollY+" of "+range)
                v.dockFocus()
                assertTrue(first.hasFocus());assertEquals(fixed,dock.top)
                first.performClick();size(v,w,h)
                assertEquals(0,scroll.scrollY)
                if(mobile && w>h){
                    val sports=v.findViewWithTag<View>("card-sports")
                    assertTrue(if((sports.parent as View).bottom>scroll.height)first.hasFocus() else sports.hasFocus())
                }
                assertTrue(hero.height>0)
                val wanted=hero.decodeWidth
                await(500){DashboardArt.stadium(hero,wanted)!=null}
                await(500){DashboardArt.frame(hero,R.drawable.refined_home)!=null}
                val bitmap=DashboardArt.stadium(hero,wanted)!!
                assertSame(bitmap,DashboardArt.stadium(hero,wanted))
                assertEquals(1536,bitmap.width)
                assertEquals(512,bitmap.height)
                assertEquals((w*316+768)/1536,hero.height)
                comparePhoto(hero,bitmap)
                fun bounds(x:View)=android.graphics.Rect().also{assertTrue(x.getGlobalVisibleRect(it))}
                val box=bounds(hero)
                assertEquals(v.width,box.width())
                assertEquals(hero.height,box.height())
                assertSame(hero,(scroll.getChildAt(0) as ViewGroup).getChildAt(0))
                if(!mobile)assertTrue(bounds(v.findViewWithTag("card-sports")).bottom<=v.height)
                println("M07.3-coverage "+w+"x"+h+" frame "+hero.width+"x"+hero.height+" static")
                capture(v,"M07.3-"+w+"x"+h)
            }
        }
    }

    @Test fun releaseRowsLazyPostersAndDetails(){
        val directory=System.getenv("NITEOWL_M06_CAPTURE")
        org.junit.Assume.assumeTrue(!directory.isNullOrEmpty())
        val w=if(mobile)412 else 960
        val h=if(mobile)892 else 540
        home(w,h){v,a->
            val releases=v.findViewWithTag<EliteReleases>("elite-releases")
            val feed=releases.parent as LinearLayout
            val scroll=feed.parent as ScrollView
            val calls=java.util.concurrent.CopyOnWriteArrayList<String>()
            val catalog=object:EliteReleaseSource{
                override fun releases(profile:String,type:String):List<CinemaTitle>{
                    calls.add(type)
                    val valid=listOf("","-amp","-dnp").flatMap{suffix->
                        val rows=JSONObject(File(directory,type+suffix+".json").readText()).getJSONArray("metas")
                        (0 until rows.length()).map{rows.getJSONObject(it)}
                    }.filter{it.optString("released").take(10) in "2025-12-20".."2026-12-20" &&
                        File(directory,it.getString("id")+".jpg").exists()}.sortedByDescending{it.optString("released")}
                        .distinctBy{it.getString("id")}.map{
                            val id=it.getString("id")
                            val name=it.getString("name")
                            CinemaTitle(name,type,it.optString("released"),"https://example.invalid/"+id,profile,
                                JSONObject().put("id",id).put("name",name).put("type",type).toString(),false,0f,"cinema:$type|$id")
                        }
                    return listOf(valid.first().copy(identity="bad",artwork="https://example.invalid/broken"))+valid
                }
            }
            val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            try{
                releases.start(scope,app.user,catalog){url->
                    if(url.endsWith("/broken"))null else BitmapFactory.decodeFile(File(directory,url.substringAfterLast('/')+".jpg").path)
                }
                assertTrue(calls.isEmpty())
                scroll.scrollTo(0,feed.height)
                scroll.viewTreeObserver.dispatchOnPreDraw()
                shadowOf(android.os.Looper.getMainLooper()).idleFor(2,java.util.concurrent.TimeUnit.SECONDS)
                fun strip(type:String)=(v.findViewWithTag<ViewGroup>("releases-$type").getChildAt(1) as HorizontalScrollView)
                fun posters(type:String)=strip(type).getChildAt(0) as LinearLayout
                await{posters("movie").childCount>=6 && posters("series").childCount>=6}
                size(v,w,h)
                assertTrue(v.findViewWithTag<View>("releases-movie").bottom<=v.findViewWithTag<View>("releases-series").top)
                assertEquals(listOf("movie","series"),calls.toList())
                for(type in listOf("movie","series")){
                    val row=posters(type)
                    assertTrue(row.width>strip(type).width)
                    repeat(row.childCount){
                        val tile=row.getChildAt(it) as LinearLayout
                        assertNotNull((tile.getChildAt(0) as ImageView).drawable)
                        assertEquals(tile.contentDescription,(tile.getChildAt(1) as TextView).text)
                        assertFalse(tile.tag.toString().endsWith("bad"))
                    }
                    strip(type).scrollTo(3000,0);assertTrue(strip(type).scrollX>0);strip(type).scrollTo(0,0)
                }
                val history=v.findViewWithTag<RecyclerView>("watch-rail").getChildAt(0)
                assertTrue(history.requestFocusFromTouch())
                fun down(){
                    assertTrue(v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN)))
                    v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_DOWN))
                    shadowOf(android.os.Looper.getMainLooper()).idleFor(450,java.util.concurrent.TimeUnit.MILLISECONDS)
                    size(v,w,h)
                }
                down();assertTrue(posters("movie").hasFocus())
                down();assertTrue(posters("series").hasFocus())
                v.findViewWithTag<View>("all-movie").performClick();idle()
                val dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog()
                assertTrue(dialog.isShowing);dialog.dismiss()
                size(v,w,h);scroll.scrollTo(0,feed.height);size(v,w,h)
                val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
                v.draw(Canvas(image))
                val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
                File(dir,"M07-Posters.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
                val dock=v.findViewWithTag<View>("dock-home")
                val box=android.graphics.Rect();assertTrue(dock.getGlobalVisibleRect(box))
                assertTrue(box.bottom<=scroll.top)
                val tile=posters("series").getChildAt(0)
                tile.performClick()
                val intent=shadowOf(a).nextStartedActivity
                assertEquals("com.niteowltv.ondemand.MainActivity",intent.component?.className)
                assertEquals(app.user,intent.getStringExtra("signature-profile"))
                assertEquals(tile.contentDescription,JSONObject(intent.getStringExtra("signature-item")!!).getString("name"))
                assertFalse(intent.getBooleanExtra("signature-resume",true))
                assertEquals(2,calls.size)
                releases.stop();assertEquals(0,posters("movie").childCount)
            }finally{scope.cancel()}
        }
    }
}
