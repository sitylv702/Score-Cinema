package com.niteowltv.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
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

/** Tests use recorded provider bytes and local media. No account or external calls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class Maintenance01Test {
    private val app get()=RuntimeEnvironment.getApplication()
    private val date=GameCalendar.instant("2026-12-14T20:00Z")!!
    private fun body(l:String)=File("src/test/resources/refine/"+l.lowercase()+".json").readText()
    private fun snapshot()=JSONObject(File("src/test/resources/discovery/snapshot.json").readText()).getJSONObject("nflboard")

    @Test fun verifiedSelectionAndFallbacks()=runBlocking{
        val now=System.currentTimeMillis()
        val media=File("src/androidTest/assets/fixture.ts")
        assertTrue(media.isFile && media.length()>0)
        fun station(id:String,label:String,group:String)=Station(label,group,id,media.toURI().toString()+"#"+id,streamId=id)
        for(league in listOf("NFL","NHL","MLB","NCAA Football","NCAA Men","NCAA Women","WNBA","MLS","NBA")){
            val (away,home)=when(league){
                "NFL"->Side("New England Patriots","NE") to Side("Buffalo Bills","BUF")
                "NHL"->Side("Vegas Golden Knights","VGK") to Side("Calgary Flames","CGY")
                "MLB"->Side("New York Yankees","NYY") to Side("Boston Red Sox","BOS")
                "WNBA"->Side("Las Vegas Aces","LVA") to Side("Indiana Fever","IND")
                "MLS"->Side("Seattle Sounders","SEA") to Side("Portland Timbers","POR")
                "NBA"->Side("Boston Celtics","BOS") to Side("Los Angeles Lakers","LAL")
                else->Side("Ohio State Buckeyes","OSU") to Side("Michigan Wolverines","MICH")
            }
            val g=Match(league+"/01",league,now-60000,away,home,
                "in","Live",listOf("ESPN"),verifiedAt=now)
            val title=g.first.name+" vs "+g.second.name
            val show=Show(g.start,now+600000,title,Scoreboards.sport(league))
            val ppv=station("ppv","Feed 7",when(league){
                "NHL"->"US | NHL PPV"
                "MLB"->"SPORTS - Pay Per View"
                "NCAA Football"->"USA • P.P.V. Sports"
                "MLS"->"PPVSports"
                else->"PPV Sports"
            })
            val direct=station("league",league+" 8",league)
            val local=station("local","CBS KLAS Las Vegas","Local Channels")
            val national=station("national","ESPN HD","Sports")
            val pass=station("LP","Game 2","US • NBA League Pass")
            val expected=listOfNotNull(pass.takeIf{league=="NBA"},ppv,direct,national,local)
            val rejected=listOf(station("wrong","Feed 21","PPV Sports"),station("offline","Feed 9 Offline","PPV Sports"),
                station("stale","Channel 01","PPV Sports"),station("blank","Feed 8","PPV Sports").copy(url=""),
                station("nolisting","Feed 88","PPV Sports"),station("mismatch",away.name+" vs Chicago Bears","PPV Sports"))
            val input=rejected+expected.reversed()
            val guide=input.associate{it.key to when(it.id){
                "wrong"->listOf(show.copy(title=away.name+" vs Miami Dolphins"))
                "stale"->listOf(show.copy(end=now))
                "nolisting"->emptyList()
                else->listOf(show)
            }}
            for(elite in listOf(false,true)){
                val driver=EventTuner()
                val pool=driver.gamePool(input,guide)
                val order=driver.feeds(g,pool,guide,now,true){if(it==national.key)20 else 0}.map{it.station}
                println("TUNER "+league+" elite="+elite+" category="+ppv.group+" selected="+order.firstOrNull()?.id+
                    " ordered="+order.map{it.id}+" invalidAccepted="+order.intersect(rejected.toSet()).size)
                assertEquals(league,expected,order)
                for(i in expected.indices){
                    val remaining=pool-expected.take(i).toSet()
                    assertEquals(expected[i],driver.feeds(g,remaining,guide,now,true).first().station)
                }
            }
            val lookups=EventPriority.dayLookups(g,expected.reversed(),direct)
            assertEquals(expected.takeWhile{it!=direct},lookups)
            println("TUNER "+league+" EPG before league fallback="+lookups.map{it.group})
        }
        for(l in listOf("Boxing","MMA","UFC")){
            val title="$l 501 Hart vs Cruz"
            val fight=Fight("card",title,l,now-120000,"MAIN CARD LIVE",verifiedAt=now)
            val channels=listOf(station("national","ESPN","Sports"),station("league","$l 501",l),station("paid","Feed 9","PPV Sports"))
            val listings=channels.associate{it.key to listOf(Show(now-120000,now+900000,"$title Main Card",l))}
            val result=FightData.broadcasts(fight,channels,listings,now).map{it.station.id}
            println("TUNER "+l+" main card ordered="+result)
            assertEquals(listOf("paid","league","national"),result)
        }
    }

    @Test fun savedViewerAndProviderGames()=runBlocking{
        val prefs=app.getSharedPreferences("elite-follows",0)
        val raw=setOf("league:basketball/nba"," NCAA  Basketball ","unresolved")
        prefs.edit().putStringSet("leagues-maint",raw).commit()
        val alerts=app.getSharedPreferences("player",0)
        alerts.edit().putStringSet("director-network-subscriptions-v2",setOf("league:NFL")).putString("director-league","NFL").commit()
        val owner=SportsFollows(app,"maint")
        val pins=owner.summary()
        assertTrue(pins.favoriteLeague("NBA") && pins.favoriteLeague("NCAA Men") && pins.favoriteLeague("NCAA Women"))
        assertFalse(pins.favoriteLeague("WNBA") || pins.favoriteLeague("NFL"))
        assertTrue(SportsFollows(app,"second").leagues.isEmpty())
        assertEquals("NHL",SportsFollows.leagueId("https://site.api.espn.com/apis/site/v2/sports/hockey/nhl/scoreboard?dates=20261214"))
        val source=BoardSchedules{url->
            println("FAVORITES ESPN replay GET "+url)
            body(if("/nba/" in url)"NBA" else "NFL")
        }
        val all=listOf("NFL","NBA").flatMap{source.month(it,date,GameCalendar.shift(date,7))!!}
        val selected=all.filter{pins.favoriteLeague(it.league)}
        println("FAVORITES saved="+raw+" resolved="+pins.leagues+" All="+all.map{it.id}+" Favorite="+selected.map{it.id})
        assertEquals(8,all.size);assertEquals(7,selected.size)
        assertEquals(all.filter{it.league=="NBA"},selected)
        val now=System.currentTimeMillis()
        val replay=all.map{it.copy(state="pre",start=now+3600000L+(it.start-date)).asEvent(now)}
        val home=EliteLeagueMenu.filter(replay,pins,SportsFollows.ALL)
        val filtered=EliteLeagueMenu.filter(replay,pins,EliteLeagueMenu.LEAGUES)
        assertEquals(home.filter{it.league=="NBA"},filtered)
        assertEquals(7,filtered.size)
        assertEquals(filtered,pins.filter(replay,EliteLeagueMenu.LEAGUES))
        println("FAVORITES Live & Upcoming (replay clock shifted) all="+home.size+" NBA="+filtered.size+" missing=0")
        alerts.edit().remove("director-network-subscriptions-v2").commit()
        assertEquals(pins,owner.summary());assertEquals(raw,prefs.getStringSet("leagues-maint",emptySet()))
        println("FAVORITES saved set unchanged, other viewer empty, alert toggle independent")
    }

    @Test fun cacheFailureAndCrossRange()=runBlocking{
        val saved=snapshot().toString()
        val from=GameCalendar.shift(date,-1)
        var fail=false
        val windows=BoardSchedules{if(fail)"""{"error":"unavailable","events":[]}""" else saved}
        val prior=windows.month("NFL",from,date)!!
        assertEquals(2,prior.size)
        fail=true
        assertNull(windows.month("NFL",from,GameCalendar.shift(date,7)))
        val kept=windows.overlapping(from,GameCalendar.shift(date,7),setOf("NFL"))
        assertEquals(prior,kept)
        val final=kept.single{it.state=="post"}
        val scored=final.copy(first=final.first.copy(score="17"),second=final.second.copy(score="10"))
        assertEquals(scored,ScoreVerification.reconcile(scored,final.copy(verifiedAt=scored.verifiedAt+1)))
        println("FAVORITES final missing score fields retained both prior scores (controlled values)")
        println("FAVORITES failed larger window retained="+kept.map{it.id+" "+it.state}+" timestamps unchanged")
        val tmp=Files.createTempDirectory("schedule-replay").toFile()
        try{
            val dir=File(tmp,"game-days").apply{mkdirs()}
            val file=File(dir,"football_nfl-20261213.json")
            file.writeText(saved);file.setLastModified(System.currentTimeMillis()-2*86400000L)
            val stamp=file.lastModified()
            val cache=ScheduleStore(tmp){"""{"events":[]}"""}
            val result=cache.load(from,setOf("NFL"),"NFL"){}
            assertEquals(saved,file.readText());assertEquals(stamp,file.lastModified())
            assertEquals("post",result.events.single().state)
            println("FAVORITES empty refresh preserved disk final "+result.events.single().id+" age=48h bytes="+file.length())
        }finally{tmp.deleteRecursively()}
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun playerPhotos() {
        val folder=File("build/discovery-replay")
        val files=File(folder,"urls.tsv").readLines().filter{"/headshots/" in it}
            .associate{it.substringBefore('\t') to File(folder,it.substringAfter('\t'))}
        val calls=java.util.Collections.synchronizedList(mutableListOf<String>())
        val client=OkHttpClient.Builder().addInterceptor{chain->
            val url=chain.request().url.toString()
            calls.add(url)
            val file=files.getValue(url.substringBefore('?'))
            Response.Builder().code(200).protocol(Protocol.HTTP_1_1).message("ESPN replay")
                .request(chain.request()).body(file.readBytes().toResponseBody()).build()
        }.build()
        val ctl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctl.get()
        val folderOut=File("build/maintenance/"+BuildConfig.FLAVOR).apply{mkdirs()}
        val loader=LogoLoader(a.scope,client)
        fun decode(url:String,team:Boolean,edge:Int):Bitmap{
            val view=loader.athlete(a,url,0,team)
            view.layout(0,0,edge,edge)
            val screen=Bitmap.createBitmap(edge,edge,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(screen))
            val looper=Shadows.shadowOf(Looper.getMainLooper())
            for(i in 0..240){
                looper.idleFor(5,TimeUnit.MILLISECONDS)
                val d=view.drawable as? BitmapDrawable
                if(d!=null){
                    if(team)assertTrue(d.paint.isFilterBitmap)
                    assertEquals(edge,view.width);assertEquals(edge,view.height)
                    view.draw(Canvas(screen))
                    if(url.contains("4360310"))File(folderOut,(if(team)"MyTeams" else "Original")+"-"+edge+".png").outputStream().use{
                        assertTrue(screen.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                    return d.bitmap
                }
                Thread.sleep(5)
            }
            error("No image for "+url+" calls="+calls)
        }
        try{
            LogoLoader.clearMemoryCache()
            assertEquals(6,files.size)
            for((url,file) in files){
                val id=url.substringAfterLast('/').substringBefore('.')
                val thumb=url.replace("/full/","/80x80/")
                assertEquals(url,AthleteArt.original(thumb,id))
                val old=decode(url,false,158)
                val photo=decode(thumb,true,158)
                assertEquals(300,old.width)
                assertEquals(600,photo.width);assertEquals(436,photo.height)
                assertEquals(url+"?v=413m1",calls.last())
                val count=calls.size
                assertSame(photo,decode(thumb,true,42))
                assertEquals(count,calls.size)
                println("PORTRAIT "+id+" source="+file.name+" bytes="+file.length()+" baseline="+old.width+"x"+old.height+
                    " team="+photo.width+"x"+photo.height+" filtered=true 158px and 42px unchanged, second bind cache hit, GET "+calls.last())
            }
        }finally{LogoLoader.clearMemoryCache();ctl.destroy()}
    }
}
