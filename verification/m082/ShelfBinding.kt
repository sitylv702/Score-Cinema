package com.niteowltv.ondemand

import android.os.Looper
import android.view.*
import android.widget.*
import com.niteowltv.player.SharedArt
import com.niteowltv.player.MainActivity as HomeActivity
import com.nuvio.app.features.streams.StreamParser
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

/** Test catalog-to-card binding with recorded metadata. Landscape bytes stand in
 * for the CDN on every request, so this is not an artwork-accuracy test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi",application=SignatureApplication::class)
class ShelfBinding {
 @Test fun openHome(){
    val streams="""{"streams":[{"url":"https://example.invalid/a"},null,{"title":"no source"},{"url":"https://example.invalid/b"}]}"""
    val indexed=StreamParser.indexed(streams,"Source","test")
    check(indexed.map{it!=null}==listOf(true,false,false,true))
    val app=RuntimeEnvironment.getApplication() as SignatureApplication
    val key=KeyGenerator.getInstance("AES").apply{init(128)}.generateKey()
    Store::class.java.getDeclaredField("secret\$delegate").apply{isAccessible=true}.set(app.store,lazyOf(key))
    val e=Engine.get(app)
    val folder=File(System.getenv("D"),"feeds")
    val data=mapOf("movie" to File(folder,"films").readText(),"series" to File(folder,"shows").readText())
    val ids=data.mapValues{(_,value)->arrayObjects(JSONObject(value).getJSONArray("metas")).associateBy{it.getString("id")}}
    val reads=java.util.concurrent.CopyOnWriteArrayList<String>()
    val art=File(folder,"films-medium").readBytes()
    fun response(req:Request,bytes:ByteArray,status:Int=200)=Response.Builder().message("replay").code(status).request(req)
        .protocol(Protocol.HTTP_1_1).body(bytes.toResponseBody()).build()
    val offline=e.http.newBuilder().addInterceptor{chain->
        val req=chain.request()
        val kind=req.url.pathSegments[1]
        check(req.url.toString()=="https://v3-cinemeta.strem.io/catalog/$kind/top.json")
        reads.add(kind);response(req,data.getValue(kind).toByteArray())
    }.build()
    Engine::class.java.getDeclaredField("http").apply{isAccessible=true}.set(e,offline)
    val fixture=OkHttpClient.Builder().addInterceptor{chain->response(chain.request(),art)}.build()
    SharedArt::class.java.getDeclaredField("client").apply{isAccessible=true}.set(SharedArt,fixture)
    app.store.write("settings","on:service","false")
    repeat(2){visit->
        val ctl=Robolectric.buildActivity(HomeActivity::class.java).create().start().resume().visible()
        try{
            val home=ctl.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            check(home.tag=="elite-home")
            fun row(kind:String):ViewGroup{
                val group=home.findViewWithTag<ViewGroup>("releases-"+kind)
                return (group.getChildAt(1) as HorizontalScrollView).getChildAt(0) as ViewGroup
            }
            val main=Shadows.shadowOf(Looper.getMainLooper())
            val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(30)
            do {
                main.idleFor(25,TimeUnit.MILLISECONDS)
                home.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
                home.layout(0,0,1920,1080)
                if(row("movie").childCount>=5 && row("series").childCount>=2)break
                Thread.sleep(15)
            }while(System.nanoTime()<until)
            println("Home visit $visit movies="+row("movie").childCount+" shows="+row("series").childCount+" total catalog requests="+reads)
            for((kind,original) in ids){
                val group=row(kind)
                check(group.childCount>=if(kind=="movie")5 else 2)
                for(i in 0 until group.childCount){
                    val tile=group.getChildAt(i) as ViewGroup
                    val labels=tile.getChildAt(2) as ViewGroup
                    val name=(labels.getChildAt(0) as TextView).text.toString()
                    val meta=(labels.getChildAt(1) as TextView).text.toString()
                    val item=original.values.first{it.getString("name")==name}
                    check(meta.startsWith(item.getString("released").take(4)))
                    check(meta.endsWith(String.format(java.util.Locale.US,"%.1f",item.getDouble("imdbRating"))))
                    check((tile.getChildAt(0) as ImageView).drawable!=null)
                }
            }
            check(reads.sorted()==listOf("movie","series"))
            check(!NexusMasterGate.isOperational(app))
        }finally{ctl.pause().stop().destroy()}
    }
 }
}
