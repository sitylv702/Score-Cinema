package com.niteowltv.player

import android.content.Intent
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

/** Captured HTTPS response bodies are external to the APK. No event data is generated here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Maintenance03Test{
    private val app get()=RuntimeEnvironment.getApplication()
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val width get()=if(phone)824 else 1920
    private val height get()=if(phone)1784 else 1080
    private val before=java.lang.Boolean.getBoolean("m03.before")
    private val inputs=File(System.getProperty("m03.inputs")?:"build/provider03")
    private val outputs=File(System.getProperty("m03.outputs","build/m03-evidence"),BuildConfig.FLAVOR).apply{mkdirs()}
    private val files by lazy{File(inputs,"Urls.tsv").readLines().map{it.split('\t')}.associateBy{it[2]}}
    private val clock=GameCalendar.instant("2026-12-17T15:29:38Z")!!
    private val club=Club("NFL",Side("New England Patriots","NE",teamId="17"))
    private fun raw(k:String)=File(inputs,k+".json").readText()
    private fun doc(k:String)=JSONObject(raw(k))
    private fun read(url:String):String{
        val file=files[url]?:throw IOException("No capture for "+url)
        println("PROVIDER "+file[1]+" "+file[0]+" "+url)
        if(file[1]!="200")throw IOException("Recorded HTTP "+file[1])
        return File(inputs,file[0]).readText()
    }
    private fun View.all():Sequence<View> = sequence{
        yield(this@all)
        if(this@all is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).all())
    }
    private fun View.item(key:String)=requireNotNull(findViewWithTag<View>(key)){key}
    private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
    private fun draw(v:View){
        idle()
        repeat(3){
            v.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            v.layout(0,0,width,height)
            v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun waitFor(name:String,test:()->Boolean){
        repeat(700){idle();if(test())return;Thread.sleep(15)}
        fail("Timeout "+name)
    }
    private fun capture(v:View,name:String,crop:View?=null){
        draw(v)
        val frame=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(frame))
        fun save(pic:Bitmap,n:String)=File(outputs,n+".png").outputStream().use{
            assertTrue(pic.compress(Bitmap.CompressFormat.PNG,100,it))
        }
        save(frame,name)
        if(crop!=null){
            val box=Rect(0,0,crop.width,crop.height)
            (v as ViewGroup).offsetDescendantRectToMyCoords(crop,box)
            val part=Bitmap.createBitmap(frame,box.left,box.top,box.width(),box.height())
            save(part,name+"-Crop")
            part.recycle()
        }
        frame.recycle()
    }
    @Suppress("UNCHECKED_CAST")
    private fun art(){
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}
            .get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        val owl=File("build/capture-resources/owl_brand_small.png")
        if(owl.exists())cache.put(R.drawable.owl_brand_small,BitmapFactory.decodeFile(owl.path))
        val locker=app.resources.getIdentifier("sc_lockers","drawable",app.packageName)
        for(id in listOf(locker,R.drawable.sc_helmet,R.drawable.sc_board,R.drawable.sc_bell,R.drawable.discovery_atlas,R.drawable.sc_vegas).filter{it!=0}){
            cache.put(id,requireNotNull(BitmapFactory.decodeResource(app.resources,id)))
        }
    }
    private inner class Recorded(a:PlayerActivity):NetworkData(a){
        val windows03=BoardSchedules(::read)
        override suspend fun accepted(first:Long,last:Long,leagues:Set<String>)=windows03.overlapping(first,last,leagues)
        override suspend fun month(l:String,first:Long,last:Long)=windows03.month(l,first,last)
        override suspend fun results(week:NflWeek)=windows03.week(week)
        override suspend fun weeks(year:Int?)=windows03.calendar(year)
        override suspend fun rankings(l:String,year:String)=if(l in listOf("NFL","NBA","NHL"))RankingFeed.parse(l,doc(l+"-tables"),year) else null
        override suspend fun team(c:Club)=if(c.league=="NFL")SportsDesk.teamPage(c.league,c.side,doc("NE-detail")) else null
        override suspend fun roster(c:Club)=SportsDesk.roster(doc("NE-roster"),c.side)
        override suspend fun results(c:Club)=SportsDesk.schedule(c.league,c.side,doc("NE-team"))
        override suspend fun stats(c:Club)=emptyList<String>()
        override suspend fun headlines(l:String,now:Long)=emptyList<SportsDesk.Headline>()
        override suspend fun press(c:Club)=emptyList<SportsDesk.Headline>()
    }
    private fun screen(block:(NetworkScreen,SportsFollows,Recorded)->Unit){
        if(phone)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        val ctl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctl.get()
        val repo=Recorded(a)
        val p=SportsFollows(a,"captured")
        p.team(club.league,club.side,true)
        p.saveLeagues(setOf("league:hockey/nhl","football/nfl"))
        val v=NetworkScreen(a,SportsCenter(a,0){},repo){clock}
        val field=LogoLoader::class.java.getDeclaredField("defaultImages").apply{isAccessible=true}
        val old=field.get(null)
        val images=OkHttpClient.Builder().addInterceptor{chain->
            val url=chain.request().url.toString()
            val file=files[url]?:throw IOException("No image capture")
            println("IMAGE "+file[0]+" "+url)
            Response.Builder().protocol(Protocol.HTTP_1_1).code(200).message("OK").request(chain.request())
                .body(File(inputs,file[0]).readBytes().toResponseBody()).build()
        }.build()
        LogoLoader.clearMemoryCache()
        field.set(null,images)
        try{
            art()
            a.setContentView(v);v.bind(emptyList(),p,false)
            block(v,p,repo)
        }finally{
            v.clear();ctl.destroy();field.set(null,old);LogoLoader.clearMemoryCache()
            images.dispatcher.executorService.shutdownNow()
        }
    }
    @Test fun spotlight()=screen{v,_,repo->
        val roster=runBlocking{repo.roster(club)}
        val player=roster.first{it.image.isNotEmpty()}
        assertEquals("Tommy DeVito",player.name)
        v.open(NetworkScreen.HUB)
        draw(v)
        fun face()=v.item("command-team").all().filterIsInstance<ImageView>().firstOrNull{
            val bmp=(it.drawable as? BitmapDrawable)?.bitmap
            bmp!=null && bmp.width*1.0/bmp.height in 1.36..1.39
        }
        waitFor("Spotlight portrait"){face()!=null}
        draw(v)
        val f=face()!!
        val d=f.drawable as BitmapDrawable
        val b=d.bitmap
        val matrix=FloatArray(9);f.imageMatrix.getValues(matrix)
        val scale=matrix[0]*d.intrinsicWidth/b.width
        println("PORTRAIT "+player.name+" original=600x436 decoded="+b.width+"x"+b.height+" view="+f.width+"x"+f.height+" scale="+scale+" filtered="+d.paint.isFilterBitmap)
        assertEquals(if(before)150 else 600,b.width)
        if(!before){assertTrue(scale<=1.0001f);assertTrue(d.paint.isFilterBitmap)}
        capture(v,if(before)"Spotlight-Before" else "Spotlight-After",f)
    }
    @Test fun publishedSchedules()=runBlocking{
        val book=BoardSchedules(::read)
        val yesterday=GameCalendar.shift(clock,-1)
        for((l,n) in listOf("NBA" to 13,"NHL" to 4)){
            val date=book.month(l,yesterday,yesterday)!!
            assertEquals(n,date.size)
            assertTrue(date.all{it.state=="post" && it.first.score.isNotEmpty() && it.second.score.isNotEmpty()})
            val future=GameCalendar.shift(clock,1)
            val next=book.month(l,future,future)!!
            assertTrue(next.isNotEmpty() && next.all{it.start>clock && it.state=="pre"})
            println("SCHEDULE "+l+" 2026-12-16 finals="+date.size+" 2026-12-18 scheduled="+next.size)
        }
        for((l,time) in listOf("NCAA Football" to "2026-12-12","Premier League" to "2026-12-12","MLB" to "2026-09-15")){
            val at=GameCalendar.instant(time+"T20:00Z")!!
            val one=book.month(l,at,at)!!
            val part=book.month(l,GameCalendar.shift(at,-2),GameCalendar.shift(at,2))!!
            val keys=one.filter{it.state=="post"}.map{it.id}.toSet()
            assertTrue(keys.isNotEmpty())
            assertTrue(l+" incomplete "+keys,part.map{it.id}.containsAll(keys))
            println("SCHEDULE "+l+" "+time+" daily and monthly finals="+keys.size)
        }
        for((l,t,file) in listOf(Triple("NFL",club.side,"NE-team"),Triple("NBA",Side("Los Angeles Lakers","LAL",teamId="13"),"NBA-team"),Triple("NHL",Side("Vegas Golden Knights","VGK",teamId="37"),"NHL-team"))){
            val rows=SportsDesk.schedule(l,t,doc(file))
            val final=rows.filter{it.state=="post" && it.first.score.isNotEmpty() && it.second.score.isNotEmpty()}
            val future=rows.filter{it.state=="pre" && it.start>clock}
            assertTrue(final.isNotEmpty() && future.isNotEmpty())
            assertTrue(rows.all{it.hasTeam(Club(l,t))})
            println("SCHEDULE "+t.name+" team finals="+final.size+" scheduled="+future.size)
        }
        Unit
    }
    @Test fun retainConfirmedScoresWhenProviderFails()=runBlocking{
        val date=GameCalendar.shift(clock,-1)
        val id=club.side.teamId
        val saved=club.side.copy(name="Patriots")
        val oldName=SportsDesk.schedule("NFL",saved,doc("NE-team"))
        assertEquals(17,oldName.size)
        assertTrue(SportsDesk.schedule("NFL",saved.copy(teamId=id+"0"),doc("NE-team")).isEmpty())
        for(reason in listOf("HTTP 400","invalid body","empty events")){
            var refresh=false
            var calls=0
            val windows=BoardSchedules{url->
                calls++
                if(!refresh)read(url) else when(reason){
                    "HTTP 400"->read(files.values.first{it[0]=="NHL-history.json"}[2])
                    "invalid body"->"{"
                    else->"""{"events":[]}"""
                }
            }
            val first=windows.month("NHL",date,date)!!
            assertEquals(4,first.size)
            val cache=BoardSchedules::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(windows) as Map<*,*>
            val entry=cache.values.single()!!
            entry.javaClass.getDeclaredField("at").apply{isAccessible=true}.setLong(entry,System.currentTimeMillis()-700000)
            refresh=true
            assertNull(windows.month("NHL",date,date))
            assertEquals(2,calls)
            assertEquals(first,windows.peek("NHL",date,date))
            assertEquals(first.map{it.id}.toSet(),windows.overlapping(date,date,setOf("NHL")).map{it.id}.toSet())
            println("CACHE "+reason+" retained="+first.size+" NHL finals with original timestamps")
        }
        Unit
    }
    @Test fun scheduleScreens()=screen{v,p,repo->
        val key="screen-captured-5-scope"
        app.getSharedPreferences("elite-network",0).edit().putString(key,"NBA").commit()
        v.open(2);draw(v)
        val ui=NetworkScreen::class.java.getDeclaredMethod("getCurrent").apply{isAccessible=true}.invoke(v) as UnifiedSports
        val board=UnifiedSports::class.java.getDeclaredField("board").apply{isAccessible=true}.get(ui) as NetworkBoard
        fun field(key:String)=NetworkBoard::class.java.getDeclaredField(key).apply{isAccessible=true}.get(board)
        fun rows():List<HomeEvent>{
            waitFor("board data"){field("pending")==false}
            draw(v)
            return (field("current") as Map<*,*>).values.filterIsInstance<HomeEvent>()
        }
        fun click(key:String){assertTrue(v.item(key).performClick());draw(v)}
        fun show(tab:String,scope:String,name:String=""):List<HomeEvent>{
            v.chooseLeague(scope);draw(v)
            click("score-"+tab)
            val games=rows()
            if(phone){
                val s=v.item("unified-scroll") as ScrollView
                s.scrollTo(0,v.item("panel-2").top);draw(v)
            }
            val visible=v.all().mapNotNull{it.tag as? String}.filter{it.startsWith("event-")}.toList()
            println("SCREEN "+tab+" / "+scope+" rows="+games.size+" attached="+visible.size+" first="+games.firstOrNull()?.let{it.id+" "+it.title+" "+it.score+" "+GameCalendar.format(it.start,"MMM d HH:mm")})
            assertTrue(tab+"/"+scope+" has no rendered score rows",visible.isNotEmpty())
            assertTrue(games.isNotEmpty())
            if(tab=="Results")assertTrue(games.all{it.phase==2})
            if(tab=="Upcoming")assertTrue(games.all{it.phase==1 && it.start>clock})
            if(name!="")capture(v,name)
            return games
        }
        assertEquals(3,show("Today","NBA","Today-NBA").size)
        assertEquals(8,show("Today","NHL").size)
        assertEquals(1,show("Today","NFL").size)
        val prior=show("Results","NFL","NFL-Results")
        assertEquals(15,prior.size)
        assertEquals(16,show("Upcoming","NFL","NFL-Upcoming").size)
        for(tab in listOf("Results","Upcoming","Calendar")){
            val nba=show(tab,"NBA",if(tab=="Results")"NBA-Results" else "")
            val nhl=show(tab,"NHL",if(tab=="Upcoming")"NHL-Upcoming" else "")
            if(tab=="Calendar"){
                click("day-16")
                val shown=v.all().mapNotNull{it.tag as? String}.filter{it.startsWith("event-")}.toList()
                assertTrue(shown.isNotEmpty())
                assertTrue(shown.all{key->nhl.any{"event-"+it.id==key && ScheduleDates.key(it.start)=="20261216" && it.phase==2}})
                capture(v,"Calendar-Dec16")
                click("day-18")
                val next=v.all().mapNotNull{it.tag as? String}.filter{it.startsWith("event-")}.toList()
                assertTrue(next.isNotEmpty())
                assertTrue(next.all{key->nhl.any{"event-"+it.id==key && ScheduleDates.key(it.start)=="20261218" && it.phase==1}})
                capture(v,"Calendar-Dec18")
                click("whole-month")
            }
            val all=show(tab,"All Leagues")
            assertTrue(all.map{it.id}.containsAll((nba+nhl).map{it.id}))
            for(filter in listOf("Favorite Leagues","Favorite Teams")){
                val expected=all.filter{if(filter=="Favorite Teams")p.summary().team(it) else it.league in setOf("NHL","NFL")}.map{it.id}.toSet()
                val actual=show(tab,filter,if(tab=="Results")filter.replace(" ","-") else "").map{it.id}.toSet()
                assertEquals(expected,actual)
                println("FILTER "+tab+" / "+filter+" expected="+expected.size+" matched="+actual.size+" excluded=0")
            }
        }
        v.chooseLeague("NBA")
        click("score-Results");rows()
        click("result-prev")
        assertEquals(13,rows().size)
        capture(v,"Results-Dec16")
        // The provider's broader soccer feed had two matches in play at this instant.
        // Send those unchanged through the existing host binding, without adding a league.
        val soccer=Scoreboards.parse("Soccer",raw("Soccer-d500")).map{it.copy(verifiedAt=clock).asEvent(clock)}
        v.bind(soccer,p,false)
        assertEquals(2,show("Live Now","All Leagues","Live-Soccer").size)
        v.open(0,club,1);draw(v)
        waitFor("Patriots schedule"){v.all().any{it is RecyclerView && (it.tag as? String).orEmpty().startsWith("teams-")}}
        draw(v)
        val list=v.all().filterIsInstance<RecyclerView>().first{(it.tag as? String).orEmpty().startsWith("teams-")}
        assertEquals(17,list.adapter!!.itemCount)
        list.scrollToPosition(14);draw(v)
        assertTrue(v.all().any{(it.tag as? String).orEmpty().startsWith("result-NFL/")})
        capture(v,"Patriots-Schedule")
        println("SCREEN Patriots schedule attached rows="+list.childCount+" total="+list.adapter!!.itemCount)
        Unit
    }
}
