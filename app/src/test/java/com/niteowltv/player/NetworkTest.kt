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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NetworkTest{
    private val app get()=RuntimeEnvironment.getApplication()
    private val mobile get()=BuildConfig.FLAVOR=="mobile"
    private fun time(s:String)=java.time.Instant.parse("2024-10-29T"+s+":00Z").toEpochMilli()
    private val replay=time("00:05")
    @Suppress("UNCHECKED_CAST")
    private fun pictures(){
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}
            .get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        val owl=File("build/capture-resources/owl_brand_small.png")
        if(owl.exists())cache.put(R.drawable.owl_brand_small,owl.inputStream().use{BitmapFactory.decodeStream(it)})
        for(id in listOf(R.drawable.sc_lockers,R.drawable.sc_helmet,R.drawable.sc_cup,R.drawable.sc_board,R.drawable.sc_bell,R.drawable.discovery_atlas,R.drawable.sc_vegas)){
            cache.put(id,requireNotNull(BitmapFactory.decodeResource(app.resources,id)))
        }
    }
    // Isolated replay of published 28 October 2024 fixtures. The partial scores are separate
    // period snapshots, not an assertion that both games reached a break at the same instant.
    // Sources: NBA MIL/BOS game book (Q1), NHL 2024020142 (P1), MLB World Series Game 3,
    // NBA Lakers "Three Things to Know 10-28-24", NHL CGY at VGK. No test data in main.
    private fun schedule(a:PlayerActivity):List<HomeEvent>{
        @Suppress("UNCHECKED_CAST")
        val logos=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(null) as android.util.LruCache<String,Bitmap>
        fun side(name:String,key:String,points:String="",record:String=""):Side{
            val path=key.lowercase()+".png"
            val image=javaClass.getResourceAsStream("/premium/"+path)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=2})}
            val url=if(image==null)"" else "https://test.invalid/"+path
            if(image!=null)logos.put(url,image)
            return Side(name,key,url,points,record=record)
        }
        val fixtures=listOf(
            Match("bos","NBA",time("00:30")-3600000,side("Milwaukee Bucks","MIL","29"),side("Boston Celtics","BOS","28"),"in","End Q1",listOf("NBA TV"),verifiedAt=replay),
            Match("edm","NHL",time("00:00")-3600000,side("Edmonton Oilers","EDM","0"),side("Columbus Blue Jackets","CBJ","3"),"in","End P1",emptyList(),verifiedAt=replay),
            Match("uta","NBA",time("00:30"),side("Utah Jazz","UTA"),side("Dallas Mavericks","DAL"),"pre","",emptyList()),
            Match("por","NBA",time("02:00"),side("Portland Trail Blazers","POR"),side("Sacramento Kings","SAC"),"pre","",emptyList()),
            Match("chi","NHL",time("01:00"),side("Chicago Blackhawks","CHI"),side("Colorado Avalanche","COL"),"pre","",emptyList()),
            Match("car","NHL",time("02:00"),side("Carolina Hurricanes","CAR"),side("Vancouver Canucks","VAN"),"pre","",emptyList()),
            Match("lad","MLB",time("00:08"),side("Los Angeles Dodgers","LAD"),side("New York Yankees","NYY"),"pre","",listOf("FOX")),
            Match("lal","NBA",time("02:00"),side("Los Angeles Lakers","LAL",record="3-0"),side("Phoenix Suns","PHX"),"pre","",listOf("NBA TV")),
            Match("vgk","NHL",time("02:00"),side("Calgary Flames","CGY"),side("Vegas Golden Knights","VGK"),"pre","",emptyList()))
        return HomeEvents(a).games(Slate(fixtures,0,false),replay).map{e->
            val g=e.game!!
            if(g.state=="in")e.copy(phase=0,live=true,score=g.first.score+" – "+g.second.score,timeLabel=g.detail,status=g.detail)
            else e
        }
    }
    private fun layout(v:View,w:Int,h:Int){
        repeat(3){
            v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            v.layout(0,0,w,h)
            v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun bounds(v:View){
        val body=v.desc().first{it.tag?.toString().orEmpty().startsWith("destination-")}
        fun rect(t:View)=Rect(0,0,t.width,t.height).also{(v as ViewGroup).offsetDescendantRectToMyCoords(t,it)}
        val dock=rect(v.child("dock-sports"))
        assertTrue("dock "+dock+" above "+v.height,rect(body).bottom<=dock.top && dock.bottom<=v.height && body.height>0)
        assertTrue(v.desc().count{it.isFocused}<=1)
    }
    private fun capture(v:View,name:String){
        bounds(v)
        val clipped=v.desc().filterIsInstance<TextView>().filter{t->t.isShown &&
            (0 until t.lineCount).any{t.layout.getEllipsisCount(it)>0}}.map{it.text}.toList()
        println("Review "+name+" text fitting "+clipped)
        for(t in v.desc().filterIsInstance<TextView>()){
            if(t.text in listOf("SCOREBOARD & SCHEDULE","Los Angeles Chargers","Favorite Leagues","Clubhouse","Following") && t.width>0){
                assertTrue(t.text.toString()+" exceeds cell",t.paint.measureText(t.text.toString())<=t.width+1)
            }
        }
        val bmp=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        val dir=File("build/verification/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(dir,name+".png").outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
        bmp.recycle()
    }
    private fun View.child(key:String)=requireNotNull(findViewWithTag<View>(key)){key}

    // Buffalo's published schedule through Week 10, 2024. These fixtures only run in tests.
    private val date=java.time.Instant.parse("2024-11-17T21:10:00Z").toEpochMilli()
    private fun side(name:String,abbr:String,record:String="",points:String=""):Side{
        @Suppress("UNCHECKED_CAST")
        val logos=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(null) as android.util.LruCache<String,Bitmap>
        val file=abbr.lowercase()+".png"
        val url="https://test.invalid/"+file
        val image=logos.get(url)?:javaClass.getResourceAsStream("/premium/"+file)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=2})}
        if(image!=null)logos.put(url,image)
        return Side(name,abbr,if(image==null)"" else url,points,teamId=abbr,record=record)
    }
    private fun bills()=side("Buffalo Bills","BUF","8-2")
    private fun chiefs()=side("Kansas City Chiefs","KC","9-0")
    private fun slate():List<Match>{
        fun result(name:String,abbr:String,day:String,us:Int,them:Int)=Match(abbr,"NFL",
            java.time.Instant.parse("2024-"+day+"T"+(if(day=="10-27")"20:05" else if(day.startsWith("11"))"18:00" else "17:00")+":00Z").toEpochMilli(),
            bills().copy(score=us.toString(),record=""),side(name,abbr,points=them.toString()),"post","Final",emptyList())
        return listOf(result("Tennessee Titans","TEN","10-20",34,10),result("Seattle Seahawks","SEA","10-27",31,10),
            result("Miami Dolphins","MIA","11-03",30,27),result("Indianapolis Colts","IND","11-10",30,20),
            Match("BUF-KC","NFL",date+15*60000,chiefs(),bills(),"pre","",listOf("CBS")))
    }
    private var fetchCount=0
    private inner class Replay(a:PlayerActivity):NetworkData(a){
        override suspend fun accepted(first:Long,last:Long,leagues:Set<String>)=emptyList<Match>()
        val teams=listOf("NFL" to bills(),"NFL" to chiefs(),"NBA" to side("Los Angeles Lakers","LAL"),
            "MLB" to side("Los Angeles Dodgers","LAD"),"NBA" to side("Boston Celtics","BOS"),"NHL" to side("Vegas Golden Knights","VGK"))
        override suspend fun weeks(year:Int?)=listOf(7,8).map{n->
            val start=GameCalendar.instant("2024-10-"+(16+7*(n-7))+"T07:00Z")!!
            NflWeek(2024,2,n,"Week $n",start,GameCalendar.shift(start,7)-1)
        }
        override suspend fun results(week:NflWeek)=slate().filter{it.state=="post" && it.start in week.start..week.end}
        override suspend fun month(l:String,first:Long,last:Long)=slate().also{fetchCount++}.filter{it.league==l && ScheduleDates.key(it.start) in ScheduleDates.key(first)..ScheduleDates.key(last)}
        override suspend fun rankings(l:String,year:String):RankBook?{
            if(l!="NFL")return null
            // nfl.com/standings/conference/2024/reg (AFC, final regular season).
            val entries=org.json.JSONArray()
            val names=listOf("wins","losses","ties","winPercent","pointsFor","pointsAgainst","pointDifferential","streak","vsDivision","vsConference")
            val table="""KC|Kansas City Chiefs|15|2|0|0.882|385|326|59|1L|5-1|10-2
BUF|Buffalo Bills|13|4|0|0.765|525|368|157|1L|5-1|9-3
BAL|Baltimore Ravens|12|5|0|0.706|518|361|157|4W|4-2|8-4
LAC|Los Angeles Chargers|11|6|0|0.647|402|301|101|3W|4-2|8-4
HOU|Houston Texans|10|7|0|0.588|372|372|0|1W|5-1|8-4
PIT|Pittsburgh Steelers|10|7|0|0.588|380|347|33|4L|3-3|7-5
IND|Indianapolis Colts|8|9|0|0.471|377|427|-50|1W|3-3|7-5
DEN|Denver Broncos|10|7|0|0.588|425|311|114|1W|3-3|6-6
CIN|Cincinnati Bengals|9|8|0|0.529|472|434|38|5W|3-3|6-6
MIA|Miami Dolphins|8|9|0|0.471|345|364|-19|1L|3-3|6-6
NYJ|New York Jets|5|12|0|0.294|338|404|-66|1W|2-4|5-7
JAX|Jacksonville Jaguars|4|13|0|0.235|320|435|-115|1L|3-3|4-8
NE|New England Patriots|4|13|0|0.235|289|417|-128|1W|2-4|3-9
LV|Las Vegas Raiders|4|13|0|0.235|309|434|-125|1L|0-6|3-9
TEN|Tennessee Titans|3|14|0|0.176|311|460|-149|6L|1-5|3-9
CLE|Cleveland Browns|3|14|0|0.176|258|435|-177|6L|2-4|3-9"""
            for((i,s) in table.lines().withIndex()){
                val r=s.split('|');val t=side(r[1],r[0])
                val team=org.json.JSONObject().put("id",i+1).put("displayName",t.name).put("abbreviation",t.short).put("logo",t.logo)
                val stats=org.json.JSONArray()
                for((j,k) in names.withIndex())stats.put(org.json.JSONObject().put("name",k).put("displayValue",r[j+2]))
                entries.put(org.json.JSONObject().put("team",team).put("stats",stats))
            }
            return RankingFeed.parse(l,org.json.JSONObject().put("season",org.json.JSONObject().put("year",2024)).put("children",org.json.JSONArray().put(
                org.json.JSONObject().put("name","AFC").put("standings",org.json.JSONObject().put("entries",entries)))))
        }
        override suspend fun headlines(l:String,now:Long):List<SportsDesk.Headline>{
            // Date-only replays of team recaps and previews, 27-28 October 2024.
            val item=when(l){
                "NFL"->Triple("Bills beat Seattle 31–10 on the road","Buffalo Bills","Buffalo won at Lumen Field in Week 8.")
                "MLB"->Triple("Ohtani in the lineup for Game 3","MLB","The Dodgers visit Yankee Stadium with a two-game lead.")
                "NHL"->Triple("Knights host Calgary to close homestand","Vegas Golden Knights","Vegas entered the game with a 6–2–1 record.")
                else->return emptyList()
            }
            val day=if(l=="NFL")"27" else "28"
            return listOf(SportsDesk.Headline(item.first,java.time.Instant.parse("2024-10-"+day+"T07:00:00Z").toEpochMilli(),
                item.second,item.third,"",null))
        }
        override suspend fun team(c:Club):TeamPage?{
            val side=teams.firstOrNull{it.second.name==c.side.name}?.second?:return null
            if(c.side.name=="Buffalo Bills" && c.side.record=="6-2")return TeamPage(c.side,"1st in AFC East",emptyList(),emptyList(),emptyList(),"00338D","C60C30","Buffalo","Bills")
            val colors=mapOf("BUF" to "00338D","KC" to "A71930","LAL" to "552583","LAD" to "005A9C","BOS" to "007A33","VGK" to "333F42")
            return TeamPage(side,if(side.short=="BUF")"1st in AFC East" else "",listOfNotNull(side.record.takeIf{it.isNotEmpty()}),emptyList(),emptyList(),
                colors.getValue(side.short),if(side.short=="BUF")"C60C30" else "465964",side.name.substringBeforeLast(' '),side.name.substringAfterLast(' '))
        }
        override suspend fun results(c:Club)=slate().filter{it.hasTeam(c)}
        override suspend fun stats(c:Club)=if(c.side.name=="Buffalo Bills")listOf("Points per game  •  29.0","Allowed per game  •  19.3","Points scored  •  290","Points allowed  •  193")else emptyList()
        override suspend fun press(c:Club)=if(c.side.name=="Buffalo Bills")listOf(
            SportsDesk.Headline("Buffalo hosts unbeaten Kansas City",date-600000L,"Buffalo Bills","Week 11 at Highmark Stadium.","",null),
            SportsDesk.Headline("CBS brings its pregame show to Buffalo",date-5*86400000-139*60000L,"Buffalo Bills","The NFL Today will broadcast from Buffalo.","",null))else emptyList()
        override suspend fun roster(c:Club)=emptyList<SportsDesk.Person>()
        override suspend fun directory(l:String,accept:(List<Side>)->Unit)=accept(teams.filter{it.first==l}.map{it.second})
    }
    private val w get()=if(mobile)824 else 1920
    private val h get()=if(mobile)1784 else 1080
    private fun render(v:View){Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();layout(v,w,h)}
    private fun screen(index:Int,stamp:Long=date,action:(NetworkScreen,SportsFollows)->Unit){
        if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        val ctl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctl.get()
        val store=Replay(a)
        val pins=SportsFollows(a,"review")
        store.teams.forEach{(l,t)->pins.team(l,t,true)}
        pictures()
        val v=NetworkScreen(a,SportsCenter(a,0){},store){stamp}
        a.setContentView(v)
        if(index==NetworkScreen.HUB){
            pins.saveLeagues(setOf("NFL","NHL","MLB"))
            a.getSharedPreferences("elite-network",0).edit().putString("screen-review-4-spotlight",Club("NFL",bills()).key).apply()
        }
        val rows=if(index==NetworkScreen.HUB){
            val finished=Match("SEA-BUF","NFL",java.time.Instant.parse("2024-10-27T20:05:00Z").toEpochMilli(),side("Buffalo Bills","BUF","6-2","31"),
                side("Seattle Seahawks","SEA",points="10"),"post","Final",emptyList())
            // The team endpoint supplies the short display name in the aliases field.
            val labels=mapOf("LAD" to "Dodgers","NYY" to "Yankees","VGK" to "Golden Knights",
                "CGY" to "Flames","LAL" to "Lakers","PHX" to "Suns")
            fun named(t:Side)=t.copy(aliases=listOfNotNull(labels[t.short]))
            schedule(a).map{e->
                val g=e.game!!
                e.copy(game=g.copy(first=named(g.first),second=named(g.second)))
            }+finished.asEvent(stamp)
        }else if(index==0)slate().filter{it.state=="pre"}.map{it.asEvent(stamp)}else if(index>=2)schedule(a) else emptyList()
        v.bind(rows,pins,false)
        v.open(index)
        render(v)
        try{
            action(v,pins)
            assertNull(a.player)
            if(mobile){
                RuntimeEnvironment.setQualifiers("w892dp-h412dp-land-xhdpi")
                layout(v,1784,824)
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                layout(v,1784,824)
                bounds(v)
            }
        }finally{v.clear();ctl.destroy()}
    }
    @Test fun commandHub()=screen(NetworkScreen.HUB,replay){v,pins->
        val card=v.child("sports-card-0")
        fun box(t:View)=Rect(0,0,t.width,t.height).also{v.offsetDescendantRectToMyCoords(t,it)}
        val panels=listOf("hub-spotlight","hub-news","hub-upcoming").map{box(v.child(it))}
        assertNull(v.findViewWithTag<View>("sports-card-2"))
        val tiles=listOf(0,1,3,5).map{v.child("sports-card-$it")}
        val cards=tiles.map(::box)
        assertTrue(tiles.last().contentDescription.startsWith("SCORE CINEMA DIRECTOR"))
        assertTrue(cards[3].left>cards[2].right && cards[3].top==cards[2].top)
        assertTrue(cards.maxOf{it.height()}-cards.minOf{it.height()}<=2)
        for(tile in tiles)for(text in tile.desc().filterIsInstance<TextView>()){
            // A fitted TextView can be between layout passes after its size changes.
            val ink=text.paint.measureText(text.text.toString())
            val room=text.width-text.paddingLeft-text.paddingRight
            println("DIRECTOR label "+text.text+" width="+ink+" available="+room)
            assertTrue(text.text.toString()+" needs "+ink+" / "+room,ink<=room+1)
        }
        println("DIRECTOR card order "+tiles.map{it.contentDescription.toString().substringBefore(',')}+" bounds="+cards)
        assertTrue(cards.maxOf{it.width()}-cards.minOf{it.width()}<=2)
        assertNull(v.findViewWithTag<View>("sports-ticker"))
        assertNull(v.findViewWithTag<View>("sports-games"))
        assertNull(v.findViewWithTag<View>("command-event-bos"))
        assertNull(v.findViewWithTag<View>("command-event-SEA-BUF"))
        assertEquals(3,v.desc().count{it.tag?.toString()?.startsWith("command-event-")==true})
        assertEquals(3,v.desc().count{it.tag?.toString()?.startsWith("news-")==true})
        assertTrue(v.child("command-team").contentDescription=="Buffalo Bills")
        if(!mobile){
            assertTrue(cards.zipWithNext().all{it.first.right<it.second.left})
            assertTrue(cards.all{it.height() in 230..270 && it.bottom<panels.first().top})
            assertTrue(panels.zipWithNext().all{it.first.right<it.second.left && it.first.top==it.second.top})
            assertTrue(panels.all{it.bottom<box(v.child("dock-sports")).top && it.height() in 380..445})
            assertTrue(card.requestFocusFromTouch())
            assertSame(v.child("sports-card-1"),card.focusSearch(View.FOCUS_RIGHT))
            assertNotNull(card.focusSearch(View.FOCUS_DOWN))
        }
        capture(v,"CommandCenter")
        if(mobile){
            val scroll=v.child("command-scroll") as ScrollView
            scroll.scrollTo(0,scroll.getChildAt(0).height)
            assertTrue(box(v.child("hub-upcoming")).bottom<box(v.child("dock-home")).top)
            capture(v,"CommandPanels")
            scroll.scrollTo(0,0)
        }
        v.child("command-next").performClick();render(v)
        assertNotEquals("Buffalo Bills",v.child("command-team").contentDescription)
        v.child("command-prev").performClick();render(v)
        assertEquals("Buffalo Bills",v.child("command-team").contentDescription)
        for(tab in listOf(6,5,3,4)){
            v.child("command-tool-$tab").performClick();render(v)
            assertNotNull(v.child("destination-0"))
            assertTrue(v.back());render(v)
            assertNotNull(v.child("section-1"))
            assertTrue(v.back());render(v)
            assertNotNull(v.child("hub-news"))
        }
        val news=v.desc().first{it.tag?.toString()?.startsWith("news-")==true}
        news.performClick();render(v)
        assertTrue((v.child("article-text") as TextView).text.isNotBlank())
        assertTrue(v.back());render(v)
        v.child("command-event-lad").performClick()
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing)
        ShadowAlertDialog.getLatestAlertDialog().dismiss()
        v.bind(v.rows,SportsFollows(v.a,"empty"),false);render(v)
        assertNotNull(v.child("command-choose"))
        assertNull(v.findViewWithTag<View>("command-event-lad"))
        v.bind(v.rows,pins,false);render(v)
        if(mobile){
            RuntimeEnvironment.setQualifiers("w892dp-h412dp-land-xhdpi")
            layout(v,1784,824)
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            layout(v,1784,824)
            assertEquals(1784,v.width);assertEquals(824,v.height)
            assertEquals(box(v.child("sports-card-0")).top,box(v.child("sports-card-3")).top)
            val scroller=v.child("command-scroll") as ScrollView
            scroller.scrollTo(0,0)
            layout(v,1784,824)
            val wide=listOf(0,1,3,5).map{v.child("sports-card-$it")}
            val row=wide.map(::box)
            assertTrue(row.zipWithNext().all{(l,r)->l.top==r.top && l.right<r.left})
            assertTrue(row.last().right<=v.width)
            assertTrue(row.all{it.top>=box(scroller).top && it.bottom<=box(scroller).bottom})
            for(tile in wide)for(text in tile.desc().filterIsInstance<TextView>()){
                val ink=text.paint.measureText(text.text.toString())
                val room=text.width-text.paddingLeft-text.paddingRight
                println("DIRECTOR landscape "+text.text+" width="+ink+" available="+room)
                assertTrue(text.text.toString()+" needs "+ink+" / "+room,ink<=room+1)
            }
            capture(v,"CommandLandscapeCards")
            scroller.scrollTo(0,scroller.getChildAt(0).height)
            assertTrue(box(v.child("hub-upcoming")).bottom<box(v.child("dock-home")).top)
            for((id,name) in listOf("lad" to "FOX","lal" to "NBA TV")){
                val channel=v.child("hub-broadcast-"+id) as TextView
                assertEquals(name,channel.text)
                assertTrue(channel.paint.measureText(name)<=channel.width)
                assertTrue(channel.layout.height<=channel.height)
                assertTrue(box(channel).bottom<box(v.child("dock-home")).top)
            }
            capture(v,"CommandLandscape")
        }
    }
    @Test fun hubRespectsChangedStatusAndFollows()=screen(NetworkScreen.HUB,replay){v,pins->
        val game=v.rows.first{it.id=="lal"}
        val future=game.game!!
        val invalid=listOf("post","cancelled","postponed","unconfirmed","in").map{phase->
            game.copy(id=phase,game=future.copy(id=phase,state=phase))
        }
        v.bind(invalid,pins,false);render(v)
        assertTrue(v.desc().none{it.tag?.toString()?.startsWith("command-event-")==true})
        v.bind(listOf(game),pins,false);render(v)
        assertNotNull(v.child("command-event-lal"))
        pins.team("NBA",future.first,false)
        v.bind(listOf(game),pins,false);render(v)
        assertNull(v.findViewWithTag<View>("command-event-lal"))
        pins.saveLeagues(setOf("NBA"))
        v.bind(listOf(game),pins,false);render(v)
        assertNotNull(v.child("command-event-lal"))
    }
    @Test fun myTeams()=screen(0){v,p->
        v.child("team-NFL|buffalo bills").performClick();render(v)
        capture(v,"MyTeams")
        if(!mobile){
            val first=v.child("team-NFL|buffalo bills")
            assertTrue(first.requestFocusFromTouch())
            assertSame(v.child("team-NFL|kansas city chiefs"),first.focusSearch(View.FOCUS_RIGHT))
        }
        assertEquals(6,p.summary().count)
        v.child("team-NFL|kansas city chiefs").performClick();render(v)
        assertTrue(v.desc().filterIsInstance<TextView>().any{it.text=="CHIEFS"})
        v.child("team-follow").performClick();render(v)
        assertEquals(5,p.summary().count)
        v.child("choose-teams").performClick();render(v)
        val input=v.child("find-team") as EditText
        input.setText("chief");render(v)
        v.child("pick-Kansas City Chiefs").performClick();render(v)
        assertEquals(6,p.summary().count)
        assertTrue(v.back());render(v)
        for(i in listOf(1,3,4,5,6,7,0)){
            v.child("team-tab-$i").performClick();render(v)
            assertNotNull(v.child("destination-0"))
        }
    }
    @Test fun standings()=screen(1,java.time.Instant.parse("2025-01-06T18:00:00Z").toEpochMilli()){v,p->
        if(!mobile){
            val panel=v.child("panel-1")
            assertTrue(panel.requestFocusFromTouch())
            assertSame(v.child("panel-2"),panel.focusSearch(View.FOCUS_RIGHT))
            panel.performClick();render(v)
            val overall=v.child("rank-Overall")
            val first=overall.focusSearch(View.FOCUS_DOWN)
            assertTrue(first.tag.toString().startsWith("rank-team-"))
            assertSame(overall,first.focusSearch(View.FOCUS_UP))
            val star=first.focusSearch(View.FOCUS_RIGHT)
            assertTrue(star.tag.toString().startsWith("rank-pin-"))
            assertSame(first,star.focusSearch(View.FOCUS_LEFT))
            assertSame(overall,first.focusSearch(View.FOCUS_LEFT))
            assertTrue(v.back());assertSame(panel,v.findFocus())
            panel.performClick()
        }
        v.child("rank-Conference").performClick();render(v)
        capture(v,"Standings")
        assertEquals(16,(v.desc().filterIsInstance<RecyclerView>().first{it.tag?.toString().orEmpty().startsWith("rank-rows")}).adapter!!.itemCount)
        v.child("rank-pin-KC").performClick();render(v)
        assertFalse(p.summary().has("NFL",chiefs()))
        v.child("rank-team-BUF").performClick();render(v);assertNotNull(v.child("destination-0"))
        assertTrue(v.back());render(v);assertNotNull(v.child("rank-team-BUF"))
        v.chooseLeague("NBA");render(v)
        assertNull(v.findViewWithTag<View>("rank-team-BUF"))
    }
    @Test fun scoreTiming()=screen(2,replay){v,p->
        val original=v.rows
        val key="event-edm"
        val current=v.child(key)
        if(!mobile){assertTrue(v.child("panel-2").requestFocusFromTouch());v.child("panel-2").performClick();assertTrue(current.requestFocusFromTouch())}
        repeat(15){i->
            val changed=original.map{e->if(e.id!="edm")e else e.copy(score="probe-$i")}
            val t=System.nanoTime()
            v.bind(changed,p,false)
            render(v)
            val ns=System.nanoTime()-t
            val same=current===v.child(key)
            assertTrue("score changed without replacing matchup",same)
            if(!mobile)assertTrue(current.hasFocus())
            if(i>=3)println("PROBE score $ns $same")
            assertTrue(v.desc().filterIsInstance<TextView>().any{it.text.toString()=="probe-$i"})
        }
    }
    @Test fun maintenanceFavoriteParity()=screen(2,replay){v,p->
        p.saveLeagues(setOf("league:hockey/nhl","football/nfl"))
        val ui=NetworkScreen::class.java.getDeclaredMethod("getCurrent").apply{isAccessible=true}.invoke(v) as UnifiedSports
        val board=UnifiedSports::class.java.getDeclaredField("board").apply{isAccessible=true}.get(ui) as NetworkBoard
        fun read(scope:String):List<HomeEvent>{
            v.chooseLeague(scope);render(v)
            @Suppress("UNCHECKED_CAST")
            return (NetworkBoard::class.java.getDeclaredField("current").apply{isAccessible=true}.get(board) as Map<*,HomeEvent>).values.toList()
        }
        for(tab in listOf("Today","Live Now","Upcoming","Results","Calendar")){
            v.child("score-"+tab).performClick();render(v)
            val all=read("All Leagues")
            val favorites=read("Favorite Leagues")
            val wanted=all.filter{it.league=="NHL" || it.league=="NFL"}.map{it.id}.toSet()
            val got=favorites.map{it.id}.toSet()
            println("FAVORITES Board "+tab+" all="+all.size+" expected="+wanted+" shown="+got+" missing="+(wanted-got)+" extra="+(got-wanted))
            assertTrue(wanted.isNotEmpty());assertEquals(wanted,got)
            assertEquals(setOf("NFL","NHL"),ui.contexts().toSet())
            if(tab=="Results"){
                val result=favorites.single{it.id=="SEA"}
                println("FAVORITES Results "+result.title+" "+result.score)
                assertEquals("31",result.game!!.first.score);assertEquals("10",result.game!!.second.score)
            }
            if(tab=="Upcoming" || tab=="Results")capture(v,"Maintenance-"+tab)
        }
        println("FAVORITES Standings "+ui.contexts())
    }
    @Test fun scheduleFiltersAndWeeks()=screen(2,replay){v,p->
        fun click(tag:String){if(tag.startsWith("quick-"))v.chooseLeague(tag.removePrefix("quick-"))else v.child(tag).performClick();render(v)}
        fun shows(id:String)=v.findViewWithTag<View>("event-"+id)!=null
        p.saveLeagues(emptySet())
        click("quick-Favorite Leagues")
        assertTrue(v.child("sports-scope").contentDescription.contains("Favorite Leagues"))
        assertFalse(shows("lal") || shows("edm"))
        p.saveLeagues(setOf("NHL"))
        click("quick-All Leagues");click("quick-Favorite Leagues")
        assertTrue(shows("edm"));assertFalse(shows("lal"))
        click("quick-Favorite Teams")
        assertTrue(shows("lal"));assertFalse(shows("edm"))
        click("quick-All Leagues");click("score-Upcoming")
        assertTrue(shows("lal"));assertTrue(shows("vgk"));assertFalse(shows("bos"))
        click("score-Calendar")
        val reads=fetchCount
        click("day-27");assertTrue(shows("SEA"));assertFalse(shows("lal"))
        click("whole-month");assertTrue(shows("SEA"))
        click("today-calendar");assertTrue(v.child("day-28").isSelected)
        click("pinned-only");assertFalse(shows("edm"));assertTrue(shows("lal"))
        assertEquals(reads,fetchCount)
        click("score-Results");assertTrue(shows("SEA"))
        click("quick-NFL");assertTrue(shows("SEA"));assertFalse(shows("TEN"))
        click("nfl-previous");assertTrue(shows("TEN"));assertFalse(shows("SEA"))
        click("nfl-next");assertTrue(shows("SEA"))
        click("nfl-previous");click("nfl-current");assertTrue(shows("SEA"))
        capture(v,"NFLWeeks")
    }
    @Test fun scoreboard()=screen(2,replay){v,p->
        capture(v,"Scoreboard")
        val primary=v.child("score-Today")
        if(!mobile){
            assertTrue(v.child("panel-2").requestFocusFromTouch());v.child("panel-2").performClick()
            assertTrue(primary.requestFocusFromTouch())
            assertSame(v.child("score-Upcoming"),primary.focusSearch(View.FOCUS_RIGHT))
            val match=v.child("event-bos")
            assertTrue(match.requestFocusFromTouch())
            assertNotNull(match.focusSearch(View.FOCUS_DOWN))
        }
        val list=v.desc().filterIsInstance<RecyclerView>().first{it.tag.toString().startsWith("games-")}
        assertTrue(list.canScrollVertically(1))
        val table=v.desc().filterIsInstance<RecyclerView>().first{it.tag.toString().startsWith("rank-rows")}
        val offset=table.computeVerticalScrollOffset()
        list.scrollBy(0,120);render(v)
        assertTrue(list.computeVerticalScrollOffset()>0)
        assertEquals(offset,table.computeVerticalScrollOffset())
        list.scrollToPosition(0);render(v)
        v.chooseLeague("NBA");render(v)
        assertNull(v.findViewWithTag<View>("event-edm"))
        v.child("event-lal").performClick();render(v);assertTrue(v.back());render(v)
        v.chooseLeague("All Leagues");render(v)
        v.child("score-Calendar").performClick();render(v)
        v.child("next-month").performClick();render(v)
        v.child("day-17").performClick();render(v)
        assertNotNull(v.child("event-BUF-KC"))
        v.child("whole-month").performClick();render(v)
        v.child("prev-month").performClick();render(v)
        v.child("pinned-only").performClick();render(v)
        v.child("today-calendar").performClick();render(v)
        v.child("score-Live Now").performClick();render(v)
        assertNull(v.findViewWithTag<View>("event-lal"))
        assertNotNull(v.child("event-edm"))
    }
    @Test fun alerts()=screen(3,replay){v,p->
        val settings=v.a.pref
        val director=v.a.director.preferences
        val log=NetworkPolicy
        settings.edit().remove(log.history).putBoolean(log.enabled,true)
            .putStringSet(log.subscriptions,setOf("league:NBA","league:NHL","league:NFL","team:NBA|boston celtics")).apply()
        val games=v.rows.mapNotNull{it.game}.filter{it.state=="in"}
        for(g in games){
            assertTrue(log.game(settings,g,"Score update","snapshot",replay))
            assertFalse(log.game(settings,g,"Score update","snapshot",replay))
        }
        v.child("alert-tab-0").performClick();render(v);capture(v,"SportsAlerts")
        assertEquals("Reopening General must show the updated notification history",games.size,(v.child("alert-log-false") as RecyclerView).adapter!!.itemCount)
        v.child("master").performClick();render(v)
        assertTrue(settings.getBoolean(log.enabled,false))
        v.child("cancel-alerts").performClick();render(v)
        v.child("master").performClick();render(v)
        v.child("save-alerts").performClick();render(v)
        assertFalse(settings.getBoolean(log.enabled,true))
        assertFalse(log.game(settings,games.first(),"Score update","x",replay))
        v.child("master").performClick();render(v)
        v.child("save-alerts").performClick();render(v)
        for(i in 1..5){
            v.child("alert-tab-"+i).performClick();render(v)
            if(i==3)assertNull(v.findViewWithTag<View>("setting-NFL"))
        }
        v.child("alert-tab-1").performClick();render(v)
        assertNull(v.findViewWithTag<View>("setting-sport:Football"))
        capture(v,"LeagueAlerts")
        v.child("alert-group-Search Leagues").performClick()
        val query=ShadowAlertDialog.getLatestAlertDialog()
        query.window!!.decorView.desc().filterIsInstance<EditText>().first().setText("NFL")
        query.getButton(-1).performClick();render(v)
        val nfl=v.child("setting-league:NFL")
        if(!mobile){
            nfl.requestFocusFromTouch()
            nfl.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP))
            val header=v.child("alert-group-Search Leagues")
            assertTrue(header.hasFocus())
            assertSame(nfl,header.focusSearch(View.FOCUS_DOWN))
            nfl.requestFocus()
            nfl.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT))
            assertTrue(v.child("save-alerts").hasFocus())
            nfl.requestFocus()
        }
        capture(v,"LeagueSearch")
        nfl.performClick();render(v)
        assertSame(nfl,v.child("setting-league:NFL"))
        if(!mobile)assertTrue(nfl.hasFocus())
        v.child("save-alerts").performClick();render(v)
        assertFalse(director.sportOn("NFL"))
        v.child("alert-tab-2").performClick();render(v)
        v.child("setting-team:NBA|boston celtics").performClick();render(v)
        v.child("save-alerts").performClick();render(v)
        assertFalse(log.permits(settings,games.first{it.league=="NBA"}));assertEquals(6,p.summary().count)
        v.child("all-history").performClick();render(v);assertTrue(v.back())
        director.choose(ScoreMode.LEAGUES)
        director.favoriteLeagues=setOf("NHL")
        assertTrue(director.scores(games.first{it.league=="NHL"},emptySet()))
        assertFalse(director.scores(games.first{it.league=="NBA"},emptySet()))
        settings.edit().putInt(log.cooldown,60).apply()
        assertFalse(log.record(settings,"cool","A","B","NBA",now=replay+3000L))
        assertTrue(log.record(settings,"cool","A","B","NBA",now=replay+61000L))
        settings.edit().putBoolean(log.quiet,true).putInt(log.begin,22).putInt(log.end,7).apply()
        val clock=java.util.Calendar.getInstance()
        clock.set(java.util.Calendar.HOUR_OF_DAY,23);assertTrue(log.muted(settings,clock.timeInMillis))
        clock.set(java.util.Calendar.HOUR_OF_DAY,7);assertFalse(log.muted(settings,clock.timeInMillis))
    }
    @Test fun optInAndConfirmedReset()=screen(3,replay){v,p->
        val settings=v.a.pref
        val policy=NetworkPolicy
        settings.edit().putBoolean(policy.enabled,true).apply()
        val g=v.rows.first{it.id=="bos"}.game!!
        assertFalse(policy.permits(settings,g))
        p.saveLeagues(setOf("NBA"));p.team("NBA",g.first,true)
        assertFalse(policy.game(settings,g,"event","key",replay))
        val fighter=Side("Joshua Van","",teamId="5120301")
        NightFollows(v.a,p.viewer).toggle(NightPerson(fighter,"MMA","UFC"))
        val fight=Fight("sample","Fixture","UFC",date,"UPCOMING",
            card=listOf(Bout("sample",fighter,Side("Test B","B"),"Main event","","","")))
        assertFalse(policy.fight(settings,fight))
        v.child("alert-tab-3").performClick();render(v)
        capture(v,"FightAlerts")
        for(name in listOf("Boxing","MMA","Followed Fighters","Enabled Fighter Alerts","Search Fighters"))
            assertNull(v.findViewWithTag<View>("alert-group-"+name))
        val upcoming=fight.copy(start=replay+3600000L)
        v.bind(v.rows+HomeEvents(v.a).fightEvent(upcoming),p,false);render(v)
        v.child("alert-group-Events").performClick();render(v)
        v.child("setting-event:sample").performClick();render(v)
        assertFalse(policy.fight(settings,upcoming))
        v.child("save-alerts").performClick();render(v)
        assertTrue(policy.fight(settings,upcoming))
        assertFalse(policy.fight(settings,upcoming.copy(id="independent")))
        assertFalse(policy.active(settings,"promotion:UFC"))
        assertTrue(v.back());render(v)
        v.child("alert-group-Promotions").performClick();render(v)
        val button=v.child("setting-promotion:UFC")
        button.performClick();render(v)
        assertSame(button,v.child("setting-promotion:UFC"))
        capture(v,"PromotionAlerts")
        v.child("save-alerts").performClick();render(v)
        assertTrue(policy.fight(settings,upcoming.copy(id="independent")))
        assertFalse(policy.active(settings,"fighter:joshua van"))
        assertTrue(v.back());render(v)
        v.child("alerts-off").performClick()
        ShadowAlertDialog.getLatestAlertDialog().getButton(-2).performClick();render(v)
        assertTrue(policy.fight(settings,fight))
        v.child("alerts-off").performClick()
        ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick();render(v)
        v.child("save-alerts").performClick();render(v)
        assertTrue(policy.selected(settings).isEmpty())
        assertFalse(policy.fight(settings,fight))
        assertFalse(settings.getBoolean(policy.enabled,true))
        assertTrue(NightFollows(v.a,p.viewer).follows(fighter))
        assertTrue("NBA" in p.leagues)
    }
    @Test fun labelsAndPrecision(){
        val result=TeamNumbers.format("NHL",listOf("OTLosses  •  3.0","OTWins  •  6.0","avgPointsAgainst  •  21.279",
            "avgPointsFor  •  24.812","powerPlayPct  •  17.789%"))
        assertTrue("Overtime Losses  •  3" in result)
        assertTrue("Overtime Wins  •  6" in result)
        assertTrue("Points Allowed Per Game  •  21.3" in result)
        assertTrue("Points Per Game  •  24.8" in result)
        assertTrue("Power Play Percentage  •  17.8%" in result)
    }
    @Test fun scopeAndFreshness(){
        val settings=app.getSharedPreferences("policy-review",0)
        val policy=NetworkPolicy
        val side=Side("Test A","A")
        val f=Fight("unit","Unit filter check","UFC",date,"UPCOMING",
            card=listOf(Bout("b",side,Side("Test B","B"),"Main event","","","")))
        assertFalse(policy.fight(settings,f))
        assertFalse(policy.permits(settings,slate().last()))
        settings.edit().putStringSet(policy.subscriptions,setOf("promotion:UFC","league:NFL")).apply()
        assertTrue(policy.fight(settings,f))
        settings.edit().putStringSet(policy.disabled,setOf(policy.fighter(side))).apply()
        assertFalse(policy.fight(settings,f))
        assertTrue(policy.permits(settings,slate().last()))
        settings.edit().putStringSet(policy.disabled,setOf("promotion:UFC")).apply()
        assertFalse(policy.fight(settings,f))
        settings.edit().putStringSet(policy.disabled,setOf("league:NFL")).apply()
        assertTrue(policy.fight(settings,f))
        assertFalse(policy.permits(settings,slate().last()))
        val sample=Match("unit","",0,side,side,"post","",emptyList(),context=GameContext(headline="Major upset"))
        assertTrue(policy.upset(sample))
        assertFalse(policy.upset(sample.copy(state="pre")))
        assertFalse(policy.upset(sample.copy(context=null)))
        settings.edit().putBoolean(policy.enabled,true).putInt(policy.interval,30).apply()
        assertFalse(policy.record(settings,"blocked","test","test","NBA",now=date))
        settings.edit().putStringSet(policy.subscriptions,setOf("league:NBA","league:NHL")).apply()
        assertTrue(policy.record(settings,"one","test","test","NBA",now=date))
        assertFalse(policy.record(settings,"two","test","test","NHL",now=date+1000L))
        assertTrue(policy.record(settings,"two","test","test","NHL",now=date+30001L))
    }
    private fun View.desc():Sequence<View> = sequence{
        yield(this@desc)
        if(this@desc is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).desc())
    }
    @Test fun manualDecember15AndPartialWindow(){
        // Synthetic coverage case only. The feed already accepted a late local game.
        val now=GameCalendar.instant("2026-12-14T22:00Z")!!
        val start=GameCalendar.instant("2026-12-16T03:00Z")!!
        val next=GameCalendar.instant("2026-12-16T08:20Z")!!
        assertEquals("20261215",ScheduleDates.key(start))
        assertEquals("20261216",ScheduleDates.key(next))
        val g=Match("NFL/marker","NFL",start,Side("New England","NE",teamId="17"),Side("Guest","G"),"pre","",emptyList(),verifiedAt=now)
        val b=g.copy(id="NBA/case",league="NBA",start=next)
        if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        val ctl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctl.get()
        val pins=SportsFollows(a,"dates")
        pins.team("NFL",Side("New England Patriots","NE",teamId="17"),true)
        pins.saveLeagues(setOf("NFL","NBA"))
        var reads=0
        val repo=object:NetworkData(a){
            override suspend fun rankings(l:String,year:String):RankBook?=null
            override suspend fun accepted(first:Long,last:Long,leagues:Set<String>)=listOf(g).filter{it.league in leagues}
            override suspend fun month(l:String,first:Long,last:Long):List<Match>?{
                reads++
                return when(l){"NFL"->emptyList();"NBA"->listOf(b,b);else->null}
            }
        }
        val v=NetworkScreen(a,SportsCenter(a,0){},repo){now}
        a.setContentView(v);v.bind(emptyList(),pins,false);v.open(2);render(v)
        fun click(tag:String){v.child(tag).performClick();render(v)}
        fun visible(id:String)=v.desc().count{it.tag=="event-"+id}
        try{
            v.chooseLeague("Favorite Leagues");click("score-Calendar")
            val baseline=reads
            click("day-15");assertEquals(1,visible(g.id));assertEquals(0,visible(b.id))
            click("day-16");assertEquals(0,visible(g.id));assertEquals(1,visible(b.id))
            click("day-15");assertEquals(baseline,reads)
            v.chooseLeague("Favorite Teams");render(v);assertEquals(1,visible(g.id))
            click("whole-month");assertEquals(0,visible(b.id))
            pins.team("NFL",g.first,false);v.bind(emptyList(),pins,false);render(v)
            fun says(text:String)=v.desc().filterIsInstance<TextView>().any{it.text.toString()==text}
            assertTrue(says("No favorite teams selected"))
            v.chooseLeague("CFL");render(v);assertTrue(says("Provider data temporarily unavailable"))
            v.chooseLeague("NFL");render(v);click("day-16");assertTrue(says("No games scheduled"))
        }finally{v.clear();ctl.destroy()}
    }
    @Test fun combinedEntryReturnAndIndependentFocus()=screen(NetworkScreen.HUB,replay){v,_->
        val entry=v.child("sports-card-1")
        if(!mobile)assertTrue(entry.requestFocusFromTouch())
        entry.performClick();render(v)
        val left=v.child("panel-1");val right=v.child("panel-2")
        assertEquals(1,v.desc().count{it.tag=="sports-scope"})
        if(!mobile){
            assertEquals(.55,left.width.toDouble()/(left.width+right.width),.01)
            assertSame(left,v.findFocus())
            assertSame(right,left.focusSearch(View.FOCUS_RIGHT))
            assertTrue(right.requestFocus());assertSame(left,right.focusSearch(View.FOCUS_LEFT))
            right.performClick();render(v)
            assertTrue(right.hasFocus() && !right.isFocused)
            val calendar=v.child("score-Calendar")
            assertTrue(calendar.requestFocus());calendar.performClick();render(v)
            assertSame(v.child("score-Calendar"),v.findFocus())
            assertTrue(v.back());assertSame(right,v.findFocus())
            assertSame(v.child("dock-sports"),right.focusSearch(View.FOCUS_DOWN))
        }
        assertTrue(v.back());render(v)
        assertNotNull(v.child("sports-card-1"))
        if(!mobile)assertSame(v.child("sports-card-1"),v.findFocus())
    }
}
