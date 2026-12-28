package com.niteowltv.ondemand

import android.os.Looper
import android.view.*
import android.widget.*
import com.niteowltv.player.SharedArt
import com.niteowltv.player.Feeds as LiveFeeds
import com.niteowltv.player.MainActivity as Home
import com.niteowltv.player.LiveVisibility
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import javax.crypto.KeyGenerator

/** Runs the launch activity on the release class path. No remote events until after recording the four rows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",application=SignatureApplication::class)
class HandsOff {
 @Test fun untouched(){
    val phone=System.getProperty("device")=="mobile"
    if(phone) RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
    val app=RuntimeEnvironment.getApplication() as SignatureApplication
    val folder=File(System.getenv("D"),"feeds")
    val data=mapOf("movie" to File(folder,"films").readBytes(),"series" to File(folder,"shows").readBytes())
    val art=File(folder,"films-medium").readBytes()
    val reads=CopyOnWriteArrayList<String>()
    val net=CopyOnWriteArrayList<String>()
    val images=ConcurrentHashMap.newKeySet<String>()
    var epoch=System.nanoTime()
    fun elapsed()=(System.nanoTime()-epoch)/1000000
    val key=KeyGenerator.getInstance("AES").apply{init(128)}.generateKey()
    Store::class.java.getDeclaredField("secret\$delegate").apply{isAccessible=true}.set(app.store,lazyOf(key))
    val db=app.store
    db.write("settings","on:service","false")
    val now=System.currentTimeMillis()
    val viewing=obj("owner" to "cinema","id" to "tt7654331","type" to "movie","name" to "Resume fixture",
        "duration" to 500000,"position" to 180000,"at" to now,"releaseInfo" to "2025",
        "background" to "https://image.tmdb.org/t/p/original/resume.jpg")
    db.write("ui","progressIndex","[\"movie|tt7654331\"]")
    db.write("ui","progress:movie|tt7654331",viewing.toString())
    app.getSharedPreferences("home-dashboard",0).edit().putLong("attempt",now).commit()
    val phase=obj("type" to obj("state" to "in","name" to "STATUS_IN_PROGRESS","description" to "In Progress","shortDetail" to "Q2"))
    val start=Instant.ofEpochMilli(now-1800000).toString()
    val teams=JSONArray()
    listOf("Denver Broncos","Kansas City Chiefs").forEachIndexed{i,n->teams.put(obj("team" to obj("displayName" to n,"abbreviation" to if(i==0)"DEN" else "KC","id" to (i+1).toString()),"homeAway" to if(i==0)"away" else "home"))}
    val sport=obj("events" to JSONArray().put(obj("date" to start,"status" to phase,"id" to "8844","competitions" to JSONArray().put(obj("date" to start,"status" to phase,"competitors" to teams))))).toString().toByteArray()
    fun answer(req:Request,bytes:ByteArray,status:Int=200)=Response.Builder().message("fixture").code(status).request(req).protocol(Protocol.HTTP_1_1).body(bytes.toResponseBody()).build()
    val fake=Interceptor { chain->
        val req=chain.request()
        val ball=req.url.encodedPath.endsWith("/football/nfl/scoreboard")
        if(ball) net.add("sports@"+elapsed())
        answer(req,if(ball)sport else """{"events":[]}""".toByteArray())
    }
    OkHttpClient::class.java.getDeclaredField("interceptors").apply{isAccessible=true}.set(LiveFeeds.http,listOf(fake))
    val slow=System.getProperty("scenario")=="slow"
    val pressure=System.getProperty("scenario")=="pressure"
    val fail=AtomicBoolean(false)
    val engine=Engine.get(app)
    val http=engine.http.newBuilder().addInterceptor{chain->
        val r=chain.request()
        val type=r.url.pathSegments[1]
        check(r.url.toString()=="https://v3-cinemeta.strem.io/catalog/"+type+"/top.json")
        reads.add(type)
        net.add(type+"@"+elapsed())
        if(slow)Thread.sleep(if(type=="movie")1800 else 200)
        if(fail.get())answer(r,byteArrayOf(),503) else answer(r,data.getValue(type))
    }.build()
    Engine::class.java.getDeclaredField("http").apply{isAccessible=true}.set(engine,http)
    val firstImage=AtomicBoolean(true)
    val fixture=OkHttpClient.Builder().addInterceptor{chain->
        val r=chain.request()
        val u=r.url.toString()
        if(u in images)answer(r,art) else if(r.cacheControl.onlyIfCached)answer(r,byteArrayOf(),504) else {
            if(slow && !u.contains("resume") && firstImage.compareAndSet(true,false))Thread.sleep(2800)
            images.add(u)
            answer(r,art)
        }
    }.build()
    SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}.set(SharedArt,fixture)
    val main=Shadows.shadowOf(Looper.getMainLooper())
    val post=System.getProperty("stage")=="post"
    fun setPressure(ms:Long){
        val cls=Class.forName("com.niteowltv.player.PlaybackBudget")
        val singleton=cls.getDeclaredField("INSTANCE").get(null)
        cls.getDeclaredMethod("defer",java.lang.Long.TYPE).invoke(singleton,ms)
    }
    val reattach=System.getProperty("scenario")=="attach"
    val runs=if(slow || pressure || reattach)1 else 4
    var ctl=Robolectric.buildActivity(Home::class.java)
    repeat(runs){visit->
        val label=when(visit){0->if(reattach)"attach" else if(slow)"slow" else if(pressure)"pressure" else "cold";1->"warm";2->"cached";else->"outage"}
        if(visit>=2){
            ctl.destroy()
            ctl=Robolectric.buildActivity(Home::class.java)
        }
        if(visit==3){
            db.writableDatabase.execSQL("UPDATE records SET ts=ts-172800000 WHERE bucket LIKE 'cache:%'")
            fail.set(true)
        }
        if(pressure)setPressure(45000)
        net.clear()
        val n=reads.size
        epoch=System.nanoTime()
        if(visit==1)ctl.restart().start().resume().visible() else ctl.create().start().resume().visible()
        try{
            val h=ctl.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
            val cards=h.findViewWithTag<View>("card-live").parent as ViewGroup
            val time=linkedMapOf<String,Long>()
            fun row(k:String)=((h.findViewWithTag<ViewGroup>("releases-"+k).getChildAt(1) as HorizontalScrollView).getChildAt(0) as ViewGroup)
            val dm=h.resources.displayMetrics
            val attached=elapsed()
            val watch=h.findViewWithTag<ViewGroup>("watch-rail")
            val sports=h.findViewWithTag<ViewGroup>("sports-rail")
            if(reattach){val parent=h.parent as ViewGroup;parent.removeView(h);parent.addView(h)}
            val max=attached+if(pressure || reattach)5500 else 13000
            var complete=0L
            do{
                main.idleFor(20,TimeUnit.MILLISECONDS)
                if(h.isLayoutRequested || h.width==0){
                    h.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels,1073741824),View.MeasureSpec.makeMeasureSpec(dm.heightPixels,1073741824))
                    h.layout(0,0,dm.widthPixels,dm.heightPixels)
                }
                val t=elapsed()
                if(cards.width>0 && cards.getChildAt(0).isClickable && cards.isShown)time.putIfAbsent("ui",t)
                if((0 until sports.childCount).any{sports.getChildAt(it).tag.toString().contains("Denver Broncos-Kansas City Chiefs")})time.putIfAbsent("sports",t)
                val w=watch.getChildAt(0) as? ViewGroup
                if(w?.tag.toString().startsWith("cinema:") && (w?.getChildAt(0) as? ImageView)?.drawable!=null)time.putIfAbsent("watch",t)
                for(k in listOf("movie","series")){
                    val card=row(k).getChildAt(0) as? ViewGroup
                    if(card!=null && card.width>0 && card.isShown && (card.getChildAt(0) as ImageView).drawable!=null)time.putIfAbsent(k,t)
                }
                if(time.size==5){
                    if(complete==0L)complete=t
                    if(t-complete>(if(slow)3200 else 550))break
                }
                Thread.sleep(12)
            }while(elapsed()<max)
            val names=(0 until cards.childCount).map{cards.getChildAt(it).contentDescription}
            println("RESULT "+label+" attached="+attached+" "+time+" observed="+elapsed()+" cards="+names+" rows="+row("movie").childCount+"/"+row("series").childCount+" sport="+sports.getChildAt(0)?.tag+" watch="+watch.getChildAt(0)?.tag+" inputs="+net+" requests="+reads.drop(n)+" view="+dm.widthPixels+"x"+dm.heightPixels)
            if(post){
                check(time.size==5 && LiveVisibility.eliteHomeOnly && !NexusMasterGate.isOperational(app))
                check(names==listOf("Live TV","Sports Center","MultiView Pro","On Demand"))
                val tiles=(0 until 4).map{cards.getChildAt(it)}
                check(tiles.maxOf{it.width}-tiles.minOf{it.width}<=1)
                check(tiles.all{it.width>it.height && it.isClickable && it.isFocusable && it.left>=0 && it.right<=cards.width})
                if(!phone){
                    tiles.forEachIndexed{i,v->
                        check(v.nextFocusRightId==tiles[minOf(3,i+1)].id && v.nextFocusLeftId==tiles[maxOf(0,i-1)].id)
                        check(v.requestFocus())
                        if(i<3)check(v.focusSearch(View.FOCUS_RIGHT)===tiles[i+1])
                        if(i>0)check(v.focusSearch(View.FOCUS_LEFT)===tiles[i-1])
                    }
                    check(h.findViewWithTag<View>("settings").focusSearch(View.FOCUS_DOWN)===tiles.last())
                }
                check(reads.drop(n).groupingBy{it}.eachCount().values.all{it<=1})
                if(visit in 1..2)check(n==reads.size)
                if(visit==3)check(fail.get() && n<reads.size)
                check(db.read("ui","progress:movie|tt7654331")?.second==viewing.toString())
            }
        }finally{ctl.pause().stop()}
    }
    ctl.destroy()
 }
}
