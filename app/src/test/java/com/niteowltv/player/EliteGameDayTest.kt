package com.niteowltv.player

import android.content.Intent
import android.graphics.*
import android.os.Looper
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.util.concurrent.TimeUnit

/** Recorded play-by-play as of 2025-12-14 20:24:45 UTC. The clock belongs only to this test. */
internal object DayReplay{
    val input get()=JSONObject(File("src/test/resources/day/snapshots.json").readText())
    val at=GameCalendar.instant(input.getString("at"))!!
    fun games()=input.getJSONArray("matches").deskObjects().map{row->
        val body=JSONObject().put("events",JSONArray().put(row.getJSONObject("event")))
        Scoreboards.parse(row.getString("league"),body.toString()).single().copy(verifiedAt=at)
    }
    fun data(g:Match)=input.getJSONArray("matches").deskObjects().single{
        it.getJSONObject("event").getString("id")==g.id.substringAfter('/')
    }.getJSONObject("summary")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EliteGameDayTest{
    private val app get()=RuntimeEnvironment.getApplication()
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val at=DayReplay.at
    private val rows=DayReplay.games().map{it.asEvent(at)}
    private val folder=File("build/day-replay")
    private var clock=at
    private val looper get()=Shadows.shadowOf(Looper.getMainLooper())
    private fun step(ms:Long){looper.idleFor(ms,TimeUnit.MILLISECONDS)}
    private val urls by lazy{
        val map=File(folder,"urls.tsv")
        if(map.exists())map.readLines().associate{it.substringBefore('\t') to File(folder,it.substringAfter('\t'))}
        else emptyMap()
    }
    @Suppress("UNCHECKED_CAST")
    private fun load():()->Unit{
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}
            .get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        val originalArt=cache.snapshot()
        app.assets.open(EliteStadium.ART).use{cache.put(-1,BitmapFactory.decodeStream(it))}
        val owl=File("build/capture-resources/owl_brand_small.png")
        if(owl.isFile)cache.put(R.drawable.owl_brand_small,BitmapFactory.decodeFile(owl.path))
        val sky=File("build/capture-resources/vegas_panorama_small.png")
        if(sky.isFile)cache.put(R.drawable.vegas_panorama_small,BitmapFactory.decodeFile(sky.path))
        for(id in listOf(R.drawable.discovery_atlas,R.drawable.sc_vegas))
            cache.put(id,requireNotNull(BitmapFactory.decodeResource(app.resources,id)))
        val logos=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(null) as android.util.LruCache<String,Bitmap>
        val originalLogos=logos.snapshot()
        for((url,file) in urls)if(file.exists() && !url.contains("/motion/")){
            BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=if(file.length()>400000)32 else 4})?.let{logos.put(url,it)}
        }
        // Never allow the replay bitmaps to warm another dashboard's cold capture.
        return {
            cache.evictAll();originalArt.forEach{(id,bitmap)->cache.put(id,bitmap)}
            logos.evictAll();originalLogos.forEach{(key,bitmap)->logos.put(key,bitmap)}
        }
    }
    private inner class Replay(a:PlayerActivity):DayData(a){
        override suspend fun insights(g:Match)=DayInsights.read(g,if(g.state=="pre")RefineReplay.doc(g) else DayReplay.data(g),clock)
        override suspend fun art(url:String)=urls[url]?.let{BitmapFactory.decodeFile(it.path)}
    }
    private class Playback:DayPlayback{
        var opened=0
        var retired=0
        var current:String?=null
        var sound=0f
        var available=false
        var dual=false
        override suspend fun choices(g:Match):List<Broadcast>{
            val b=resolve(g)?:return emptyList()
            return if(!dual)listOf(b) else listOf(b,b.copy(station=b.station.copy(
                name="Alternate",id="alternate",url=b.station.url+"-second"),resolution="HD"))
        }
        override suspend fun resolve(g:Match)=if(!available)null else Broadcast(
            Station(g.id,"Sports",g.id,"https://test.invalid/"+g.id),"Live game")
        override fun open(b:Broadcast):Boolean{
            check(current==null);opened++;current=b.station.name;return true
        }
        override fun volume(level:Float){sound=level}
        override fun stop(){check(current!=null);retired++;current=null}
    }
    private fun measure(v:View,w:Int=v.width,h:Int=v.height){
        repeat(4){
            v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            v.layout(0,0,w,h);v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun chooser()=requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog()).also{
        assertTrue(it.isShowing);assertNotNull(it.window!!.decorView.child("day-broadcasts"))
    }
    private fun enterFull(){
        val d=chooser()
        d.window!!.decorView.child("day-toggle-full").performClick()
        step(25)
        assertFalse(d.isShowing)
    }
    private fun View.child(key:String)=requireNotNull(findViewWithTag<View>(key)){key}
    private fun View.nodes():Sequence<View> = sequence{
        yield(this@nodes)
        if(this@nodes is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).nodes())
    }
    private fun View.card(i:Int)=child("day-card-"+rows[i].id)
    private fun View.texts()=nodes().filterIsInstance<TextView>().map{it.text.toString()}.toList()
    private fun fixture(w:Int=if(phone)824 else 1920,h:Int=if(phone)1784 else 1080,
        body:(EliteGameDay,Playback,SportsFollows,PlayerActivity)->Unit){
        if(phone)RuntimeEnvironment.setQualifiers(if(w<h)"w412dp-h892dp-port-xhdpi" else "w892dp-h412dp-land-xhdpi")
        if(w==3840)RuntimeEnvironment.setQualifiers("w960dp-h540dp-land-xxxhdpi")
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        val restore=load()
        val weather=File(folder,"lasvegas.json")
        if(weather.isFile){
            val hour=JSONObject(weather.readText()).getJSONObject("hourly")
            val t=hour.getJSONArray("temperature_2m").getDouble(12)
            val code=hour.getJSONArray("weather_code").getInt(12)
            val text=HomeWeather.format(JSONObject().put("current",JSONObject().put("temperature_2m",t).put("weather_code",code)).toString())
            a.getSharedPreferences("home-dashboard",0).edit().putLong("weatherAt",at).putString("weatherText",text).apply()
        }
        val play=Playback()
        val v=EliteGameDay(a,SportsCenter(a,1){},Replay(a),play){clock}
        val follows=SportsFollows(a,"day-replay")
        a.setContentView(v)
        v.bind(rows,follows,false,at)
        measure(v,w,h)
        try{body(v,play,follows,a)}finally{v.pause();controller.destroy();restore()}
    }
    private fun capture(v:View,name:String){
        measure(v)
        val bitmap=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bitmap))
        val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(dir,name+".png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        bitmap.recycle()
    }
    private fun review(v:EliteGameDay,name:String){
        if(!phone)v.card(0).requestFocusFromTouch()
        v.card(0).performClick()
        step(750);measure(v)
        assertNull(v.findViewWithTag<View>("dock-sports"))
        val body=v.child("day-rail") as ScrollView
        fun rect(t:View)=Rect(0,0,t.width,t.height).also{v.offsetDescendantRectToMyCoords(t,it)}
        val screen=v.child("day-preview")
        assertFalse(v.child("day-fullscreen").isShown)
        val insights=v.child("day-insights")
        assertTrue(rect(screen).bottom<=rect(insights).top)
        assertTrue(rect(insights).bottom<=v.height)
        assertTrue(rect(body).bottom<=v.height)
        if(v.width>v.height){
            assertEquals(.82f,screen.width.toFloat()/v.width,.002f)
            assertTrue(screen.width>body.width)
            val sixth=rect(v.card(5))
            assertTrue(sixth.bottom<=rect(body).bottom)
            assertTrue(rect(v.card(6)).bottom>rect(body).bottom)
            assertTrue(rect(screen).right<=rect(body).left)
            assertTrue(insights.height<v.height*.14)
        }else{
            assertTrue(rect(insights).bottom<=rect(body).top)
            assertTrue(kotlin.math.abs(screen.width*9/16-screen.height)<=1)
        }
        println("M07.5-layout "+name+" "+v.width+"x"+v.height+" player="+rect(screen)+" board="+rect(body)+" insights="+rect(insights))
        assertEquals(v.card(1).id,v.card(0).nextFocusDownId)
        assertEquals(screen.id,v.card(0).nextFocusLeftId)
        assertEquals(rows[0].id,v.preview.game?.id)
        assertFalse(v.texts().contains("60%"))
        assertFalse(v.texts().contains(NO_DATA))
        assertTrue(v.nodes().any{it.contentDescription?.toString().orEmpty().contains("BUF -142")})
        assertTrue(v.nodes().any{it.contentDescription?.toString()?.contains("Pregame")==true})
        assertTrue(v.texts().contains("No exact match • Select video to browse channels"))
        assertTrue(v.nodes().count{it.isFocused}<=1)
        for(key in listOf("center-list","Open Game Day","sports-ticker","hub-spotlight","sports-games"))assertNull(v.findViewWithTag<View>(key))
        capture(v,name)
    }
    @Test fun samePacificDayNoPregamePlaybackAndLivePriority()=fixture{v,p,pins,a->
        val restore=RefineReplay.logos()
        try{
            v.pause();clock=RefineReplay.at
            val store=HomeEvents(a)
            val slate=Slate(RefineReplay.games,0,false,true)
            val scheduled=store.games(slate,clock)
            assertEquals(8,scheduled.size)
            assertTrue(store.games(slate,GameCalendar.shift(clock,1)).isEmpty())
            p.available=true
            v.bind(scheduled,pins,false,clock)
            val tor=scheduled.first()
            val nfl=scheduled.last()
            fun select(e:HomeEvent){
                val target=v.child("day-card-"+e.id)
                if(!phone)target.requestFocusFromTouch()
                target.performClick();step(800);measure(v)
                assertNull(v.preview.game);assertFalse(v.preview.fullscreen);assertEquals(0,p.opened)
            }
            select(tor)
            assertTrue(v.texts().contains("UPCOMING GAMES"))
            assertTrue(v.texts().any{"72%" in it})
            assertTrue(v.texts().any{"72%" in it && "28%" in it})
            assertTrue(v.nodes().any{it.contentDescription?.toString().orEmpty().contains("TOR -1.5")})
            val market=v.nodes().filterIsInstance<TextView>().single{
                it.contentDescription?.toString().orEmpty().contains("TOR -110") && it.contentDescription?.toString().orEmpty().contains("CHA -108")}
            assertTrue("-110" in market.text && "-108" in market.text)
            assertEquals(0,requireNotNull(market.layout).getEllipsisCount(0))
            if(phone)assertEquals("Moneyline: -110  /  -108",market.text.toString())
            assertTrue(v.texts().any{it.contains("Pregame")})
            assertFalse(v.child("day-fullscreen").isShown)
            val footer=v.child("day-insights")
            for(label in footer.nodes().filterIsInstance<TextView>()){
                val line=requireNotNull(label.layout)
                assertEquals(label.text.toString(),1,line.lineCount)
                assertEquals(label.text.toString(),0,line.getEllipsisCount(0))
                assertEquals(label.text.toString(),label.text.length,line.getLineEnd(0))
                val available=label.width-label.paddingLeft-label.paddingRight
                assertTrue("Does not fit: "+label.text,line.getLineWidth(0)<=available+1f)
                println("Caption "+label.text+" width "+line.getLineWidth(0)+" of "+available)
            }
            val widths=footer.nodes().filterIsInstance<TextView>().map{it.width}.toList()
            val savedMarkets=footer.texts()
            assertTrue(savedMarkets.any{it.contains("211.5")})
            capture(v,"Refined-Game-Day")
            select(nfl)
            assertFalse(v.texts().any{"72%" in it})
            assertTrue(v.texts().any{it.contains("JAX")})
            assertTrue(v.nodes().any{it.contentDescription?.toString().orEmpty().contains("PIT ")})
            val g=tor.game!!
            assertNull(DayInsights.read(g,RefineReplay.doc(nfl.game!!),clock))
            assertNull(DayInsights.read(g,RefineReplay.doc(g),g.start+1))
            // Synthetic status transition, never used for a release screenshot.
            clock=g.start+1
            val started=g.copy(state="in",verifiedAt=clock)
            v.bind(scheduled.drop(1)+started.asEvent(clock),pins,false,clock)
            assertEquals(1,v.nodes().count{it.tag?.toString()?.startsWith("day-card-")==true})
            assertTrue(v.texts().contains("LIVE SCORES"))
            assertEquals(g.id,v.preview.game?.id)
            assertTrue("Verified pregame forecast survives kickoff",v.texts().any{"72%" in it})
            measure(v)
            assertEquals(savedMarkets,footer.texts())
            assertEquals(widths,footer.nodes().filterIsInstance<TextView>().map{it.width}.toList())
            val again=DayData(a).forecast(started,null,clock+3600000L)
            assertEquals("O/U  211.5",again?.pregameLines?.total)
            assertNull(DayData(a).forecast(started.copy(id="NBA/other"),again,clock+3600000L)?.pregameLines)
            v.bind(scheduled.drop(1),pins,false,clock)
            assertNull(v.preview.game)
        }finally{restore()}
    }
    @Test fun cachedRenderTiming()=fixture{v,p,pins,a->
        // Same local replay, forced selection change. Measure binding and traversal only.
        repeat(13){i->
            v.bind(emptyList(),pins,false,at)
            measure(v)
            val t=System.nanoTime()
            v.bind(rows,pins,false,at)
            measure(v)
            val ns=System.nanoTime()-t
            if(i>=3)println("PROBE day $ns")
            assertNotNull(v.card(0))
        }
    }
    @Test fun render()=fixture{v,_,_,_->review(v,if(phone)"GameDay-Phone" else "GameDay-TV")}
    @Test fun wide(){
        if(phone)fixture(1784,824){v,_,_,_->review(v,"GameDay-Landscape")}
        else fixture(3840,2160){v,_,_,_->review(v,"GameDay-4K")}
    }
    @Test fun emptyAndStale()=fixture{v,p,pins,_->
        val current=rows.first().game!!
        val invalid=listOf("pre","post","replay","cancelled","delayed").map{current.copy(state=it,id=it).asEvent(at).copy(live=true)}+
            current.copy(verifiedAt=at-GuardianPro.FRESH_MS-1,id="stale").asEvent(at).copy(live=true)
        v.bind(invalid,pins,false,at)
        step(700);measure(v)
        assertNull(v.preview.game);assertEquals(0,p.opened)
        assertTrue(v.child("day-insights").isShown)
        assertEquals(5,v.child("day-insights").texts().count{it.endsWith(": N/A")})
        assertEquals(0,v.nodes().count{it.tag?.toString()?.startsWith("day-card-")==true})
        capture(v,"GameDay-Empty")
    }
    @Test fun sharedPlaybackMenuAndReturn()=fixture{v,p,pins,a->
        p.available=true
        val center=SportsCenter(a,SportsCenter.DAY){}
        SportsCenter::class.java.getDeclaredField("gameDay").apply{isAccessible=true}.set(center,v)
        PlayerActivity::class.java.getDeclaredField("sportsCenter").apply{isAccessible=true}.set(a,center)
        a.mode=SportsCenter.MODE
        a.screen=sportsVideo(a)
        if(!phone)v.card(1).requestFocusFromTouch()
        v.card(1).performClick()
        step(700);v.preview.frame();v.child("day-preview").performClick();enterFull();measure(v)
        a.playing=v.preview.stations().single()
        fun press(code:Int){for(kind in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
            a.dispatchKeyEvent(KeyEvent(kind,code))}
        press(KeyEvent.KEYCODE_DPAD_CENTER);step(50)
        val toolbar=a.window.decorView.child("playback-actions") as ViewGroup
        assertEquals(9,toolbar.childCount)
        val actions=(1..8).map{(toolbar.getChildAt(it) as TextView).text.toString().lowercase()}
        for(label in listOf("recent channels","channels","broadcasts","add to favorites","aspect","info","director","player"))
            assertTrue(actions.toString(),label in actions)
        assertTrue(toolbar.isShown)
        press(KeyEvent.KEYCODE_BACK)
        assertFalse(toolbar.isShown)
        assertTrue(v.preview.fullscreen)
        press(KeyEvent.KEYCODE_DPAD_RIGHT);step(50);v.preview.frame()
        assertEquals(rows[2].id,p.current)
        press(KeyEvent.KEYCODE_BACK);step(50)
        assertFalse(v.preview.fullscreen)
        assertEquals(rows[2].id,p.current)
        assertEquals(2,p.opened)
        v.bind(rows,pins,false,at);step(700);assertEquals(2,p.opened)
    }
    @Test fun previewAndChannelOverlay()=fixture{v,p,_,_->
        assertNull(v.findViewWithTag<View>("day-filter-1"))
        assertEquals(4,v.nodes().count{it.tag?.toString()?.startsWith("day-filter-")==true})
        assertNull(v.findViewWithTag<View>("day-audio"))
        p.available=true;p.dual=true
        if(!phone)v.card(1).requestFocusFromTouch()
        v.card(1).performClick()
        step(700);v.preview.frame();v.child("day-preview").performClick();enterFull();measure(v)
        assertTrue(v.preview.fullscreen)
        fun key(k:Int){for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))assertTrue(v.dispatchKeyEvent(KeyEvent(action,k)))}
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        if(phone)v.child("day-next").performClick() else key(KeyEvent.KEYCODE_DPAD_RIGHT)
        v.preview.frame()
        val badge=v.child("day-channel") as TextView
        assertEquals(rows[2].id,p.current);assertTrue("1 of 2" in badge.text)
        assertEquals(rows[2].id,v.preview.game?.id)
        assertTrue(v.preview.fullscreen);assertEquals(1f,p.sound)
        step(2999);assertEquals(View.VISIBLE,badge.visibility)
        step(2);assertEquals(View.GONE,badge.visibility)
        if(phone)v.child("day-previous").performClick() else key(KeyEvent.KEYCODE_DPAD_LEFT)
        v.preview.frame();assertEquals(rows[1].id,p.current);assertEquals(1f,p.sound)
        assertTrue(v.back());assertEquals(rows[1].id,p.current)
    }
    @Test fun maintenanceFavoriteLiveAndUpcoming()=fixture{v,_,pins,_->
        val next=rows[1].game!!.copy(id="NBA/next",start=at+3600000L,state="pre",detail="")
        pins.saveLeagues(setOf("league:basketball/nba"))
        v.bind(rows+next.asEvent(at),pins,false,at)
        v.child("day-filter-2").performClick()
        val list=ShadowAlertDialog.getLatestAlertDialog().listView
        val i=(0 until list.count).first{list.adapter.getItem(it)=="Following Leagues"}
        list.performItemClick(list.getChildAt(i),i,i.toLong());step(40);measure(v)
        val ids=v.nodes().mapNotNull{it.tag?.toString()}.filter{it.startsWith("day-card-")}.toList()
        println("FAVORITES Game Day cards (live replay + controlled upcoming) "+ids)
        assertTrue("day-card-"+rows[1].id in ids)
        assertTrue("day-card-"+next.id in ids)
        assertFalse("day-card-"+rows[0].id in ids)
    }
    @Test fun filterAndProfileRestore()=fixture{v,p,pins,a->
        fun pick(key:Int,item:String,first:Boolean=false){
            v.child("day-filter-$key").performClick()
            val list=ShadowAlertDialog.getLatestAlertDialog().listView
            val i=(0 until list.count).first{list.adapter.getItem(it)==item}
            if(first)assertEquals(3,i)
            list.performItemClick(list.getChildAt(i),i,i.toLong());step(40);measure(v)
        }
        pins.saveLeagues(setOf("NBA"))
        v.bind(rows,pins,false,at)
        pick(2,"Following Leagues")
        assertEquals(rows[1].id,v.preview.game?.id)
        pick(2,"Favorite Teams")
        assertNull(v.preview.game)
        pins.team(rows[0].league,rows[0].game!!.first,true)
        v.bind(rows,pins,false,at)
        assertEquals(rows[0].id,v.preview.game?.id)
        pick(2,"NBA",true)
        assertEquals(rows[1].id,v.preview.game?.id)
        assertNull(v.findViewWithTag<View>("day-card-"+rows[0].id))
        assertEquals(1,v.nodes().count{it.tag?.toString()?.startsWith("day-card-")==true})
        pick(3,"On TV")
        v.bind(rows,SportsFollows(a,"other-account"),false,at)
        assertNotNull(v.card(0));assertEquals("All Games",v.child("day-filter-3").contentDescription)
        v.bind(rows,pins,false,at)
        assertEquals("NBA",v.child("day-filter-2").contentDescription)
        assertEquals("On TV",v.child("day-filter-3").contentDescription)
        pick(3,"All Games")
        pick(2,"All Leagues")
        assertEquals("All Leagues",v.child("day-filter-2").contentDescription)
        v.child("day-filter-4").performClick()
        val search=ShadowAlertDialog.getLatestAlertDialog()
        search.window!!.decorView.nodes().filterIsInstance<EditText>().first().setText("Bills")
        search.getButton(-1).performClick();step(100)
        assertEquals(1,v.nodes().count{it.tag?.toString()?.startsWith("day-card-")==true})
        assertEquals(rows[0].id,v.preview.game?.id)
        assertEquals(0,p.opened)
        v.child("day-filter-0").performClick()
        val date=org.robolectric.shadows.ShadowDialog.getLatestDialog() as android.app.DatePickerDialog
        date.updateDate(2025,11,13);date.getButton(-1).performClick();step(80)
        assertNull(v.preview.game)
        assertTrue(v.child("day-filter-0").contentDescription.toString().contains("Dec 13"))
    }
    @Test fun directionalCenterOrTouchSelectsWithoutRestart()=fixture{v,p,_,_->
        p.available=true
        fun tap(view:View){
            val t=android.os.SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val e=MotionEvent.obtain(t,t+20,action,view.width/2f,view.height/2f,0)
                try{view.dispatchTouchEvent(e)}finally{e.recycle()}
            }
            step(100)
        }
        val card=v.card(1)
        fun key(code:Int){
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))v.dispatchKeyEvent(KeyEvent(action,code))
            step(60)
        }
        if(phone)tap(card) else{
            assertTrue(v.card(0).requestFocusFromTouch());key(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(card.isFocused);assertEquals(rows[0].id,v.preview.game?.id)
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        step(100);assertEquals(rows[1].id,p.current)
        v.preview.frame();assertFalse(v.preview.fullscreen)
        if(phone)tap(v.child("day-preview")) else{
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue(v.child("day-preview").hasFocus())
            key(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        assertFalse(v.preview.fullscreen)
        enterFull()
        assertTrue(v.preview.fullscreen);assertTrue(v.back())
        assertEquals(1,p.opened);assertEquals(rows[1].id,v.preview.game?.id)
    }
    @Test fun selectionAndFullscreen()=fixture{v,p,pins,a->
        p.available=true
        fun choose(n:Int){val card=v.card(n);if(!phone)card.requestFocusFromTouch();card.performClick()}
        if(phone){step(710);assertEquals(0,p.opened)}
        if(!phone)v.card(1).requestFocusFromTouch()
        step(90);assertEquals(rows[0].id,v.preview.game?.id)
        choose(2);step(90);assertEquals(rows[2].id,v.preview.game?.id);assertEquals(1,p.opened)
        step(145);assertEquals(1,p.opened);assertEquals(1f,p.sound);assertEquals(rows[2].id,p.current)
        v.preview.frame()
        assertNull(v.findViewWithTag<View>("day-audio"));assertEquals(1f,p.sound)
        choose(7);step(700);v.preview.frame()
        assertEquals(1f,p.sound);assertEquals(1,p.retired);assertEquals(rows[7].id,p.current)
        assertTrue(v.child("day-insights").texts().any{it.contains("LV")})
        val strip=v.child("day-rail")
        strip.scrollTo(0,99999);val x=strip.scrollY
        assertTrue(x>0)
        assertFalse(v.preview.fullscreen);v.child("day-preview").performClick();enterFull()
        measure(v);assertTrue(v.preview.fullscreen)
        assertEquals(1f,p.sound);assertEquals(2,p.opened)
        assertEquals(v.width,v.child("day-preview").width)
        assertTrue(v.back());measure(v)
        assertFalse(v.preview.fullscreen);assertEquals(1f,p.sound);assertEquals(x,strip.scrollY)
        if(!phone)assertTrue(v.card(7).hasFocus())
        v.bind(rows,pins,false,at);step(800);assertEquals(2,p.opened)
        v.pause();assertNull(p.current);assertEquals(2,p.retired);assertNull(a.player)
    }

    @Test fun endOfGameDashboardAndFullscreenKeepOwnership()=fixture{v,p,pins,_->
        p.available=true;p.dual=true
        val g=rows[1].game!!
        v.card(1).performClick();step(100);v.preview.frame()
        assertEquals(g.id,p.current)
        clock+=2000
        val last=g.copy(state="post",detail="Final/OT",verifiedAt=clock,end=clock)
        val other=rows[0].game!!.copy(state="post",detail="Final",verifiedAt=clock,end=clock)
        v.bind(rows.drop(2)+last.asEvent(clock)+other.asEvent(clock),pins,false,at)
        measure(v);step(100)
        assertTrue(v.card(1).contentDescription.toString().contains("Final/OT"))
        assertFalse(v.card(1).contentDescription.toString().contains("Live"))
        assertEquals("post",v.preview.game?.state)
        v.child("day-preview").performClick();enterFull();measure(v)
        assertTrue(v.preview.fullscreen)
        clock+=299_999L
        v.bind(emptyList(),pins,false,at);measure(v);step(100)
        assertTrue(v.card(0).contentDescription.toString().contains("Final"))
        clock++
        step(2);measure(v)
        assertNull(v.findViewWithTag<View>("day-card-"+other.id))
        assertNull(v.findViewWithTag<View>("day-card-"+g.id))
        assertEquals(g.id,p.current);assertTrue(v.preview.fullscreen)
        clock+=3600000
        repeat(3){
            v.preview.guideChanged()
            v.bind(listOf(rows[2].game!!.copy(verifiedAt=clock).asEvent(clock)),pins,false,at)
            step(120);measure(v)
        }
        assertNull(v.findViewWithTag<View>("day-card-"+other.id))
        assertNull(v.findViewWithTag<View>("day-card-"+g.id))
        assertEquals(g.id,p.current);assertTrue(v.preview.fullscreen)
        assertEquals(1,p.opened);assertEquals(0,p.retired);assertEquals(1f,p.sound)
        v.preview.failed();step(150);v.preview.frame()
        assertEquals("Alternate",p.current);assertEquals(g.id,v.preview.game?.id)
        assertEquals(2,p.opened);assertEquals(1,p.retired)
        assertTrue(v.preview.fullscreen)
        assertTrue(v.back());measure(v);assertFalse(v.preview.fullscreen)
        assertEquals("Alternate",p.current);assertEquals(1f,p.sound)
        println("M07.5-GameDay phone=$phone event="+g.id+" Final/OT, 5m list expiry, 65m active, 3 guide refreshes, zero automatic stops, injected player failure -> "+p.current)
    }

    @Test fun scoreRefreshKeepsFocusPlayerAndRecoveryTarget()=fixture{v,p,pins,_->
        p.available=true;p.dual=true
        val card=v.card(1)
        card.performClick();step(100);v.preview.frame()
        if(!phone){
            card.requestFocusFromTouch()
            repeat(6){v.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN))}
            assertTrue(v.card(7).hasFocus())
            assertTrue(v.child("day-rail").scrollY>0)
        }
        val before=v.findFocus()
        val g=rows[1].game!!
        val updated=g.copy(first=g.first.copy(score="47"),detail="Q4 · 02:17")
        val feed=rows.toMutableList().apply{this[1]=updated.asEvent(at)}
        v.bind(feed,pins,false,at);measure(v);step(80)
        assertSame(card,v.card(1));assertSame(before,v.findFocus())
        assertTrue(card.contentDescription.toString().contains("47"))
        assertTrue(card.contentDescription.toString().contains("02:17"))
        assertEquals(1,p.opened);assertEquals(0,p.retired)
        assertFalse(v.child("day-fullscreen").isShown)
        v.preview.failed();step(120);v.preview.frame()
        assertEquals("Alternate",p.current);assertEquals(g.id,v.preview.game?.id)
        assertEquals(2,p.opened);assertEquals(1f,p.sound)
    }
    @Test fun explicitFeedOnlyAndRollback()=fixture{v,p,_,_->
        p.available=true;p.dual=true
        v.card(1).performClick();step(120);v.preview.frame()
        val original=p.current
        assertEquals(rows[1].id,original)
        assertEquals(1,p.opened)
        assertFalse(org.robolectric.shadows.ShadowDialog.getLatestDialog()?.isShowing==true)
        val video=v.child("day-preview")
        val alternative=v.preview.stations().last()
        video.performClick();step(40)
        val d=chooser()
        val root=d.window!!.decorView
        assertTrue(root.texts().any{it.contains("Sports") && it.contains("Playing")})
        assertTrue(root.texts().none{it.contains("1080") || it.contains("HD")})
        root.child("feed-"+alternative.key).requestFocusFromTouch()
        step(40)
        assertEquals(1,p.opened);assertEquals(0,p.retired)
        d.onBackPressed();step(40)
        assertFalse(d.isShowing);assertEquals(1,p.opened);assertEquals(original,p.current)
        video.performClick();step(40)
        chooser().window!!.decorView.child("feed-"+alternative.key).performClick()
        step(30);assertEquals("Alternate",p.current)
        v.preview.failed();step(100);v.preview.frame()
        assertEquals(original,p.current);assertEquals(3,p.opened);assertEquals(2,p.retired)
        assertEquals(1f,p.sound);assertFalse(v.preview.fullscreen)
    }
    @Test fun dashboardCycleAndBorderlessBack()=fixture{v,p,_,_->
        p.available=true
        v.card(1).performClick();step(100);v.preview.frame()
        val screen=v.child("day-preview")
        val parent=screen.parent
        screen.requestFocusFromTouch()
        fun press(code:Int){for(k in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))v.dispatchKeyEvent(KeyEvent(k,code));step(100)}
        press(KeyEvent.KEYCODE_DPAD_RIGHT);assertTrue(v.child("day-rail").hasFocus())
        assertEquals(rows[1].id,p.current)
        press(KeyEvent.KEYCODE_DPAD_LEFT);v.preview.frame();assertEquals(rows[1].id,p.current)
        val opens=p.opened
        val focus=screen.foreground
        assertNotNull(focus)
        repeat(3){
            press(KeyEvent.KEYCODE_DPAD_CENTER);enterFull();measure(v)
            assertTrue(v.preview.fullscreen)
            assertNull(screen.foreground);assertSame(parent,screen.parent)
            assertEquals(0,screen.paddingTop+screen.paddingBottom+screen.paddingLeft+screen.paddingRight)
            assertEquals(v.width,screen.width);assertEquals(v.height,screen.height)
            assertFalse(v.child("day-rail").isShown)
            assertTrue(v.back());measure(v)
            assertSame(parent,screen.parent);assertSame(focus,screen.foreground)
            assertEquals(opens,p.opened);assertEquals(1f,p.sound)
        }
    }
    @Test fun dashboardMatchesMedia3AspectAndKeepsOneSurface(){
        for((w,h) in if(phone)listOf(824 to 1784,1784 to 824) else listOf(1920 to 1080,3840 to 2160)){
            fixture(w,h){v,p,_,_->
                p.available=true;v.card(1).performClick();step(100);v.preview.frame()
                val hero=EliteGameDay::class.java.getDeclaredField("hero").apply{isAccessible=true}.get(v) as DayHero
                val player=hero.screen
                val surface=player.videoSurfaceView
                val panel=v.child("day-preview")
                val rail=v.child("day-rail")
                val insights=v.child("day-insights")
                val content=player.findViewById<androidx.media3.ui.AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
                val opened=p.opened
                for(ratio in listOf(16f/9f,4f/3f,2.39f,16f/9f)){
                    content.setAspectRatio(ratio)
                    repeat(3){measure(v,w,h);step(20)}
                    assertEquals(panel.width,player.width);assertEquals(panel.height,player.height)
                    assertTrue(content.width<=panel.width+1 && content.height<=panel.height+1)
                    assertTrue(kotlin.math.abs(content.height-panel.height)<=1 || kotlin.math.abs(content.width-panel.width)<=1)
                    assertEquals(ratio,content.width.toFloat()/content.height,.006f)
                    assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,player.resizeMode)
                    assertNotNull(panel.foreground)
                    if(w>h)assertEquals(.82f,panel.width.toFloat()/w,.002f)
                    if(w>h){
                        val bounds=Rect(0,0,rail.width,rail.height);v.offsetDescendantRectToMyCoords(rail,bounds)
                        assertTrue(bounds.left>panel.right && bounds.right<=w)
                    }
                    val bottom=Rect(0,0,insights.width,insights.height);v.offsetDescendantRectToMyCoords(insights,bottom)
                    assertTrue(panel.bottom<=bottom.top && bottom.bottom<=h)
                    println("M07-GameDay "+w+"x"+h+" aspect="+ratio+" frame="+panel.width+"x"+panel.height+
                        " content="+content.width+"x"+content.height+" board="+rail.width+"x"+rail.height+" mode="+player.resizeMode)
                    panel.performClick();enterFull();measure(v,w,h);step(20)
                    assertEquals(w,panel.width);assertEquals(h,panel.height)
                    assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,player.resizeMode)
                    assertTrue(v.back());measure(v,w,h);step(20)
                    assertSame(surface,hero.screen.videoSurfaceView)
                    assertSame(player,hero.screen);assertEquals(opened,p.opened);assertEquals(1f,p.sound)
                }
            }
        }
    }
    @Test fun sharedLiveSurfaceAndFit()=fixture{_,_,_,a->
        val live=a.liveSurface()
        val hero=DayHero(SportsSkin(a),{},{})
        val view=hero.screen
        val surface=view.videoSurfaceView
        assertEquals(live.videoSurfaceView?.javaClass,surface?.javaClass)
        assertTrue(surface is SurfaceView)
        val container=SurfaceView::class.java
        for(wide in listOf(false,true,false,true)){
            hero.controls(wide)
            assertSame(view,hero.screen);assertSame(surface,view.videoSurfaceView)
            assertEquals(live.resizeMode,view.resizeMode)
            assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,view.resizeMode)
            assertFalse(view.useController)
            if(wide)assertNull(hero.frame.foreground) else assertNotNull(hero.frame.foreground)
        }
        val content=view.findViewById<androidx.media3.ui.AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
        for(ratio in listOf(4f/3f,16f/9f,2.39f)){
            content.setAspectRatio(ratio)
            content.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
            content.layout(0,0,content.measuredWidth,content.measuredHeight)
            assertTrue(content.width<=1920 && content.height<=1080)
            assertEquals(ratio,content.width.toFloat()/content.height,.01f)
            println("M06-fit "+ratio+" -> "+content.width+"x"+content.height+" "+container.simpleName)
        }
    }
    @Test fun media3SessionRetainsSurfaceSelectionAndItem()=fixture{v,p,_,a->
        // Instantiate the actual Live TV player without preparing a network stream.
        val engine=a.engine(live=true,buffered=true)
        val hero=v.javaClass.getDeclaredField("hero").apply{isAccessible=true}.get(v) as DayHero
        val surface=hero.screen.videoSurfaceView
        val holder=surface?.parent
        val item=androidx.media3.common.MediaItem.fromUri("file:///android_asset/unused.m3u8")
        try{
            p.available=true;v.card(1).performClick();step(120)
            engine.setMediaItem(item)
            hero.screen.player=engine;engine.volume=1f
            val settings=engine.trackSelectionParameters
            val scale=engine.videoScalingMode
            val speed=engine.playbackParameters
            v.preview.frame()
            repeat(3){
                hero.frame.performClick();enterFull();measure(v)
                assertTrue(v.preview.fullscreen);assertNull(hero.frame.foreground)
                assertSame(surface,hero.screen.videoSurfaceView);assertSame(holder,surface?.parent)
                assertTrue(hero.screen.isAttachedToWindow)
                assertEquals(v.width,hero.screen.width);assertEquals(v.height,hero.screen.height)
                assertSame(engine,hero.screen.player)
                assertEquals(settings,engine.trackSelectionParameters)
                assertEquals(item,engine.currentMediaItem);assertEquals(scale,engine.videoScalingMode)
                assertEquals(1f,engine.volume);assertEquals(speed,engine.playbackParameters)
                assertTrue(v.back());measure(v)
                assertSame(engine,hero.screen.player);assertSame(surface,hero.screen.videoSurfaceView)
                assertEquals(settings,engine.trackSelectionParameters)
            }
            assertEquals(1,p.opened);assertEquals(0,p.retired)
            println("M06-media3 item retained across 3 fullscreen round trips, same SurfaceView and track parameters, player not prepared")
        }finally{hero.screen.player=null;engine.release()}
    }
}
