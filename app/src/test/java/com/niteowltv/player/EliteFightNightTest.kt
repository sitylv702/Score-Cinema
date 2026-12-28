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

/** Reduced provider responses recorded on Dec 14, 2026. No stream or clock substitution in the app. */
internal class NightReplay(a:PlayerActivity):NightData(a){
    private val folder=File("build/fight-replay")
    private val images=File(folder,"urls.tsv").takeIf{it.isFile}?.readLines()?.associate{
        it.substringBefore('\t') to File(folder,it.substringAfter('\t'))
    }.orEmpty()
    fun doc(name:String)=JSONObject(File("src/test/resources/night/"+name+".json").readText())
    private val photos=doc("photos")
    val rows=listOf("u-sched","pfl-sched","dec").flatMap{NightRules.board(doc(it),if(it.startsWith("pfl"))"PFL" else "UFC",now(),now())}
    override fun now()=GameCalendar.instant("2026-12-14T21:20:00Z")!!
    override suspend fun viewer()="fight-capture"
    override suspend fun merge(rows:List<Fight>,more:List<Fight>)=NightRules.combine(rows,more,now())
    override suspend fun observe(send:(List<Fight>)->Unit){send(emptyList())}
    override suspend fun publishers(send:(String,List<Fight>)->Unit){}
    override suspend fun boxer(s:Side):FightPhoto?=null
    override suspend fun articleImage(url:String)=""
    var recorded:NightFeed?=null
    override suspend fun schedule()=recorded?.schedule?:rows
    override suspend fun stories()=recorded?.stories?:SportsDesk.headlines(doc("mn"),now()).map{NightStory("MMA",it)}
    override suspend fun videos()=emptyList<Highlight>()
    override suspend fun detail(f:Fight):Fight{
        if(f.nightSport()=="Boxing" && f.title=="Anthony Cacace vs Nick Ball"){
            val alt=NightRules.supplement(f,BoxingDiscovery.parse(RefineReplay.raw("chron.ics"),true).events)!!
            return NightRules.fullCard(f,PromotionSchedules.chronicleCard(alt,org.jsoup.Jsoup.parse(RefineReplay.raw("card.html"),alt.sourceUrl)))
        }
        if(f.id!="UFC/600062191")return f
        val segments=doc("card600062191")
        return f.copy(card=f.card.map{b->if(b.section!="Fight card")b else b.copy(section=segments.optJSONObject(b.id)?.optString("description")?:b.section)})
    }
    override suspend fun method(f:Fight,b:Bout)=""
    override suspend fun photo(s:Side):String{
        if(FightArtworkPolicy.usable(s.logo))return s.logo
        val j=photos.optJSONObject(s.teamId)?:return ""
        if(j.optString("displayName")!=s.name || j.optString("id")!=s.teamId)return ""
        return j.optJSONObject("headshot")?.optString("href").orEmpty()
    }
    override suspend fun image(url:String,edge:Int)=images[url]?.let{BitmapFactory.decodeFile(it.path)}
        ?:RefineReplay.files[url]?.let{BitmapFactory.decodeFile(it.path,BitmapFactory.Options().apply{inSampleSize=4})}
    override suspend fun profile(p:NightPerson)=NightRules.profile(doc("prof5120301"),p,now())
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EliteFightNightTest{
    private val app get()=RuntimeEnvironment.getApplication()
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val looper get()=Shadows.shadowOf(Looper.getMainLooper())
    private fun layout(v:View,w:Int=v.width,h:Int=v.height){
        repeat(3){
            looper.idleFor(5,TimeUnit.MILLISECONDS)
            v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            v.layout(0,0,w,h);v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun View.allNodes():Sequence<View> = sequence{
        yield(this@allNodes)
        if(this@allNodes is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).allNodes())
    }
    private fun View.search(query:String){
        tap("night-search")
        val dialog=ShadowAlertDialog.getLatestAlertDialog()
        dialog.window!!.decorView.allNodes().filterIsInstance<EditText>().single().setText(query)
        dialog.getButton(-1).performClick();layout(this)
    }
    private fun View.child(key:String)=requireNotNull(findViewWithTag<View>(key)){key}
    private fun View.tap(key:String){
        val v=child(key)
        if(!phone)v.requestFocusFromTouch()
        assertTrue(v.performClick());layout(this)
    }
    @Suppress("UNCHECKED_CAST")
    private fun visit(w:Int=if(phone)824 else 1920,h:Int=if(phone)1784 else 1080,body:(EliteFightNight,NightReplay)->Unit){
        if(phone)RuntimeEnvironment.setQualifiers(if(w<h)"w412dp-h892dp-port-xhdpi" else "w892dp-h412dp-land-xhdpi")
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}.get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        val restore=cache.snapshot()
        for((id,name) in listOf(R.drawable.owl_brand_small to "owl_brand_small",R.drawable.vegas_panorama_small to "vegas_panorama_small")){
            val f=File("build/capture-resources/"+name+".png");if(f.exists())cache.put(id,BitmapFactory.decodeFile(f.path))
        }
        for(id in listOf(R.drawable.discovery_atlas,R.drawable.sc_vegas,R.drawable.elite_fight_atlas,R.drawable.refined_home))cache.put(id,requireNotNull(BitmapFactory.decodeResource(app.resources,id)))
        val data=NightReplay(a)
        val v=EliteFightNight(a,data)
        a.setContentView(v)
        try{
            v.resume();layout(v,w,h)
            body(v,data)
            assertNull(a.player)
        }finally{
            v.pause();controller.destroy();cache.evictAll();restore.forEach{(id,b)->cache.put(id,b)}
        }
    }
    private fun snapshot(v:View,name:String){
        val bitmap=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        repeat(3){layout(v);v.draw(Canvas(bitmap))}
        val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(dir,"FightNight"+name+".png").outputStream().use{assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
        bitmap.recycle()
    }
    @Test fun dashboardCoverageProfileCalendarAndReturn()=visit{v,data->
        assertEquals(8,v.feed.schedule.size)
        assertEquals(2,v.feed.results.size)
        assertEquals("UFC/600062191",v.follows.rank(v.feed.schedule).first().id)
        val cards=(0..3).map{v.child("night-nav-"+it)}
        assertTrue(cards.maxOf{it.width}-cards.minOf{it.width}<=1)
        if(!phone){
            cards[0].requestFocusFromTouch()
            assertEquals(cards[1],cards[0].focusSearch(View.FOCUS_RIGHT))
            assertEquals(v.child("night-featured"),cards[0].focusSearch(View.FOCUS_DOWN))
        }
        fun rect(t:View)=Rect(0,0,t.width,t.height).also{v.offsetDescendantRectToMyCoords(t,it)}
        assertTrue(rect(v.child(if(phone)"night-scroll" else "night-results")).bottom<=rect(v.child("dock-home")).top)
        snapshot(v,"Dashboard")
        v.tap("night-featured")
        assertEquals(NightPage.EVENT,v.page.page)
        assertNull(v.findViewWithTag<View>("watch-live"))
        v.child("remind")
        snapshot(v,"Event")
        val bout=v.page.fight!!.headliner!!
        val idx=bout.people.indexOfFirst{it.teamId=="5120301"}
        val key="bout-"+bout.id+"-"+idx
        v.tap(key);assertEquals("Joshua Van",v.page.person!!.side.name)
        snapshot(v,"Profile")
        v.tap("follow-5120301")
        assertTrue(NightFollows(v.a,"fight-capture").follows(bout.people[idx]))
        assertTrue(v.back());layout(v)
        if(!phone)assertEquals(key,v.findFocus()?.tag)
        assertTrue(v.back());layout(v)
        v.tap("night-nav-3")
        v.tap("next-month")
        assertEquals("202701",GameCalendar.format(v.month.timeInMillis,"yyyyMM"))
        v.child("event-UFC/600062421");v.child("event-UFC/600062900");v.child("event-UFC/600062191")
        snapshot(v,"Calendar")
        v.tap("date-30")
        assertNull(v.findViewWithTag<View>("event-UFC/600062421"))
        v.tap("event-UFC/600062191");assertTrue(v.back());layout(v)
        assertEquals(30,v.day)
        v.tap("all-month");v.tap("calendar-fighters")
        assertNull(v.findViewWithTag<View>("event-UFC/600062421"))
        v.child("event-UFC/600062191")
        v.tap("current-month");assertEquals("202612",GameCalendar.format(v.month.timeInMillis,"yyyyMM"))
        assertTrue(v.back());assertFalse(v.back())
    }
    @Test fun picksStaySeparateAndRespectDirector()=visit{v,_->
        val original=NetworkPolicy.blocked(v.a.pref)
        v.tap("night-nav-0");assertEquals(NightPage.BOX,v.page.page)
        v.tap("open-promos")
        for(bad in listOf("MLB","NBA","NFL","NHL","Tennis","Soccer"))assertNull(v.findViewWithTag<View>("promo-"+bad))
        v.tap("promo-UFC");v.tap("promo-BKFC");v.tap("night-mine")
        assertEquals(setOf("BKFC","UFC"),NightFollows(v.a,"fight-capture").promotions)
        assertNull(v.findViewWithTag<View>("promo-PFL"))
        assertEquals(original,NetworkPolicy.blocked(v.a.pref))
        val f=v.feed.schedule.first{it.promotion=="UFC"}
        assertFalse(NetworkPolicy.fight(v.a.pref,f))
        v.tap("alert-promotion:UFC");assertTrue(NetworkPolicy.fight(v.a.pref,f))
        v.tap("alert-promotion:UFC");assertEquals(original,NetworkPolicy.blocked(v.a.pref))
        assertTrue(v.back());assertTrue(v.back());layout(v)
        v.tap("night-nav-1");v.tap("open-fighters")
        v.search("Joshua Van");v.tap("follow-5120301")
        v.search("Manel Kape");v.tap("follow-4236504");v.search("");v.tap("night-mine")
        assertEquals(2,NightFollows(v.a,"fight-capture").people.size)
        assertTrue(NightFollows(v.a,"another").people.isEmpty())
        v.tap("person-5120301");v.tap("alert-fighter:joshua van")
        assertTrue(NetworkPolicy.fight(v.a.pref,v.feed.schedule.single{it.id=="UFC/600062191"}))
        assertTrue(v.back());assertTrue(v.page.mine)
        assertTrue(v.back());assertTrue(v.back());layout(v)
        v.tap("night-nav-2");assertEquals(NightPage.PPV,v.page.page)
        assertNull(v.findViewWithTag<View>("event-UFC/600062191"))
    }
    @Test fun realBoxingColdFeedAndPayPerView()=visit{v,d->
        val publisher=object:NightData(v.a){
            override fun now()=RefineReplay.at
            override suspend fun publisher(url:String)=when(url){
                PromotionSchedules.feeds["World Boxing Association"]->RefineReplay.raw("wba.html")
                PromotionSchedules.feeds["AEW"]->RefineReplay.raw("aew.html")
                BoxingDiscovery.CHRONICLE->RefineReplay.raw("chron.ics")
                BoxingDiscovery.CURRENT->RefineReplay.raw("combat.ics")
                PromotionSchedules.feeds["Queensberry Boxing"]->RefineReplay.raw("queen.html")
                else->RefineReplay.raw("sources.tsv").lineSequence().firstOrNull{it.startsWith("q") && it.endsWith(url)}
                    ?.substringBefore('\t')?.let{RefineReplay.raw(it+".html")}
            }
            override suspend fun request(url:String):Pair<Long,String>?{
                if(url.endsWith("/boxing/news"))return now() to RefineReplay.raw("news.xml")
                val urls=RefineReplay.raw("sources.tsv").lineSequence().filter{it.startsWith("story")}.toList()
                val name=urls.singleOrNull{it.endsWith(url)}?.substringBefore('\t')?:return null
                return now() to RefineReplay.raw(name.removePrefix("story")+".html")
            }
            override suspend fun mmaNews():JSONObject?=null
        }
        val rows=mutableListOf<Fight>()
        val articles=runBlocking{
            publisher.publishers{_,items->rows+=items}
            publisher.stories().map{story->story.copy(item=story.item.copy(picture=publisher.articleImage(story.item.source!!)))}
        }
        assertEquals(3,articles.map{it.item.picture}.filter{it.isNotEmpty()}.distinct().size)
        val events=NightRules.combine(emptyList(),rows,d.now()).first
        val box=events.filter{it.nightSport()=="Boxing"}
        val ppv=events.filter{it.payPerView}
        assertTrue(box.size>=30)
        assertEquals(3,ppv.size);assertTrue(ppv.all{it.promotion=="AEW" && FightArtworkPolicy.usable(it.art)})
        val sanctioned=box.first{it.promotion=="World Boxing Association"}
        assertEquals("14-1-0",sanctioned.headliner!!.a.record)
        assertTrue(sanctioned.dateOnly)
        val main=box.single{it.title=="Anthony Cacace vs Nick Ball"}
        assertEquals("Queensberry Boxing",main.promotion)
        assertTrue(main.headliner!!.a.logo.contains("Anthony-Cacace"))
        assertTrue(main.headliner!!.b.logo.contains("Nick-Ball"))
        assertTrue(FightArtworkPolicy.usable(main.art))
        assertNull(NightRules.supplement(main,box.filterNot{it.id==main.id}))
        v.pause();d.recorded=NightFeed(events,emptyList(),articles,emptyList());v.resume();layout(v)
        v.destination(0);layout(v)
        assertNotNull(v.child("event-"+main.id))
        assertNull(v.findViewWithTag<View>("event-"+ppv.first().id))
        snapshot(v,"-Boxing")
        // Exercise the same list with a followed promoter and its published portraits.
        v.follows.toggle(main.promotion)
        v.render(false);layout(v)
        assertEquals(main.promotion,v.follows.rank(box).first().promotion)
        snapshot(v,"-Boxing-Following")
        if(RefineReplay.files.containsKey(main.headliner!!.b.logo)){
            val portraits=v.child("event-"+main.id).allNodes().filterIsInstance<android.widget.ImageView>()
                .filter{it.drawable!=null}.map{it.contentDescription?.toString()}.toList()
            assertTrue(portraits.containsAll(main.headliner!!.people.map{it.name}))
        }
        v.follows.toggle(main.promotion)
        v.tap("event-"+main.id)
        assertEquals(NightPage.EVENT,v.page.page)
        assertTrue(v.allNodes().filterIsInstance<TextView>().any{it.text.contains("9 PUBLISHED BOUTS")})
        assertNull(v.findViewWithTag<View>("watch-live"))
        snapshot(v,"-Boxing-Event")
        v.back();layout(v);v.back();layout(v)
        v.destination(2);layout(v)
        assertNotNull(v.child("event-"+ppv.first().id))
        assertNull(v.findViewWithTag<View>("event-"+main.id))
        snapshot(v,"-PPV")
        println("REFINE Boxing="+box.size+" PPV="+ppv.size+" publishedBouts=9 distinctArticleImages="+articles.size)
    }
    @Test fun rejectSubscriptionAndUnconfirmedPpv(){
        for(s in listOf("ESPN+","Subscription","DAZN","Free on TV","non-PPV","Not on PPV","PPV rumors","PPV?","Possible pay per view","PPV replay"))
            assertFalse(s,FightData.confirmedPpv(s))
        assertTrue(FightData.confirmedPpv("DAZN PPV"))
        assertTrue(FightData.confirmedPpv("Pay-Per-View"))
    }
    @Test fun publishedPpvAndDateOnlyBoxing()=visit{v,d->
        fun raw(file:String)=File("src/test/resources/night/"+file+".html").readText()
        val (boxing,ppv)=runBlocking{
            PromotionSchedules.parse("World Boxing Association",raw("wba")){null} to PromotionSchedules.parse("AEW",raw("aew")){null}
        }
        val fight=boxing.single()
        assertTrue(fight.dateOnly)
        assertNotNull(NightRules.boxingProfile(raw("wba"),fight.card.first().a))
        assertTrue(ppv.isNotEmpty() && ppv.all{it.payPerView})
        val events=NightRules.combine(ppv+boxing,emptyList(),d.now()).first
        assertTrue(events.contains(fight));assertTrue(events.any{it.payPerView})
        v.event(fight);layout(v)
        assertNull(v.findViewWithTag<View>("remind"))
        assertNull(v.findViewWithTag<View>("watch-live"))
        assertTrue(v.back());layout(v)
        v.event(ppv.first());layout(v)
        v.tap("remind")
        val list=ShadowAlertDialog.getLatestAlertDialog().listView
        assertEquals(4,list.count)
        assertEquals("When event begins",list.adapter.getItem(3))
        ShadowAlertDialog.getLatestAlertDialog().dismiss()
    }
    @Test fun onlyVerifiedData()=visit{v,d->
        val f=d.rows.first{it.id=="UFC/600062191"}
        assertFalse(f.payPerView)
        assertFalse(NightRules.eligible(f,d.now()))
        assertNull(NightRules.countdown(f.copy(dateOnly=true),d.now()))
        assertNull(NightRules.countdown(f,f.start))
        val b=f.headliner!!
        val valid=NightPerson(b.people.single{it.teamId=="5120301"},"MMA","UFC")
        val profile=NightRules.profile(d.doc("prof5120301"),valid,d.now())!!
        assertTrue(profile.history.isNotEmpty())
        assertNull(NightRules.profile(d.doc("prof5120301"),valid.copy(side=b.people.single{it.teamId=="4236504"}),d.now()))
        assertTrue(NightRules.combine(emptyList(),d.rows,d.now()+30*NightRules.day).second.isEmpty())
        assertTrue(v.feed.results.all{it.state=="FINAL"})
        v.pause();assertNull(v.work)
    }
    @Test fun nativeRemoteOrTouchOpensOnlyElite()=visit{v,_->
        val card=v.child("night-nav-3")
        if(phone){
            val t=android.os.SystemClock.uptimeMillis()
            for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
                val e=MotionEvent.obtain(t,t+20,action,card.width/2f,card.height/2f,0)
                try{assertTrue(card.dispatchTouchEvent(e))}finally{e.recycle()}
            }
        }else{
            assertTrue(card.requestFocusFromTouch())
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
                card.dispatchKeyEvent(KeyEvent(action,KeyEvent.KEYCODE_DPAD_CENTER))
        }
        looper.idleFor(120,TimeUnit.MILLISECONDS);layout(v)
        assertEquals(NightPage.CALENDAR,v.page.page)
        assertTrue(v.back());layout(v)
        if(!phone)assertEquals("night-nav-3",v.findFocus()?.tag)
        assertNull(Shadows.shadowOf(v.a).nextStartedActivity)
        assertNull(v.a.player)
    }
    @Test fun independentListingAndPromotionFilter()=visit{v,_->
        v.tap("night-nav-1")
        v.tap("choose-promotion")
        val list=ShadowAlertDialog.getLatestAlertDialog().listView
        val index=(0 until list.count).first{list.adapter.getItem(it)=="PFL"}
        list.performItemClick(list.getChildAt(index),index,index.toLong())
        layout(v)
        v.child("event-PFL/600061422")
        assertNull(v.findViewWithTag<View>("event-UFC/600062421"))
        v.tap("event-PFL/600061422")
        assertTrue(v.back());layout(v)
        assertEquals("PFL",v.page.promotion)
        assertNull(v.findViewWithTag<View>("event-UFC/600062421"))
        v.tap("open-promos");v.search("WWE")
        v.child("promo-WWE")
        assertNull(v.findViewWithTag<View>("promo-AEW"))
    }
    @Test fun landscapeAndRails(){
        if(phone)visit(1784,824){v,_->
            snapshot(v,"Landscape")
            val sc=v.child("night-scroll") as ScrollView
            sc.fullScroll(View.FOCUS_DOWN);sc.scrollTo(0,3000);layout(v)
            snapshot(v,"LandscapeResults")
            assertTrue(sc.scrollY>0)
        }else visit{v,_->
            val row=v.child("night-results") as DiscoveryRow
            assertTrue(row.strip.childCount>3)
            row.strip.getChildAt(4).requestFocusFromTouch();layout(v)
            row.scrollTo(580,0)
            val position=row.scrollX
            row.strip.getChildAt(4).performClick();layout(v)
            assertTrue(v.back());layout(v)
            assertEquals(position,(v.child("night-results") as DiscoveryRow).scrollX)
        }
    }
}
