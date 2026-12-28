package com.niteowltv.ondemand

import com.niteowltv.player.CinemaTitle
import com.niteowltv.player.LiveVisibility
import org.json.JSONObject
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

/** Offline bench. All databases and keys here are disposable test fixtures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi",application=SignatureApplication::class)
class CatalogBench {
 @Test fun catalog(){
    val app=RuntimeEnvironment.getApplication() as SignatureApplication
    val db=app.store
    val secret=javax.crypto.KeyGenerator.getInstance("AES").apply{init(128)}.generateKey()
    Store::class.java.getDeclaredField("secret\$delegate").apply{isAccessible=true}.set(db,lazyOf(secret))
    val controller=Robolectric.buildActivity(com.niteowltv.player.MainActivity::class.java)
    LiveVisibility.onActivityResumed(controller.get())
    val e=Engine.get(app)
    val feed=File(requireNotNull(System.getenv("D")),"feeds")
    val replay=mapOf("movie" to File(feed,"films").readText(),"series" to File(feed,"shows").readText())
    var requests=0
    var offline=false
    Engine::class.java.getDeclaredField("http").apply{isAccessible=true}.set(e,e.http.newBuilder().addInterceptor{
        requests++
        if(offline)throw java.io.IOException("deliberately offline")
        val req=it.request()
        val type=req.url.pathSegments[1]
        check(req.url.toString()=="https://v3-cinemeta.strem.io/catalog/$type/top.json")
        okhttp3.Response.Builder().code(200).message("offline replay").request(req)
            .protocol(okhttp3.Protocol.HTTP_1_1).body(replay.getValue(type).toResponseBody()).build()
    }.build())
    val id=app.homeViewer()!!
    val both=replay
    db.write("settings","on:service","false")
    check(!NexusMasterGate.isOnDemandVisible())
    val collect=app.javaClass.methods.firstOrNull{it.name=="collectReleases"}
    println("TEST day="+Store.day()+" progressive="+(collect!=null))
    val expected=mutableMapOf<String,List<String>>()
    fun load(type:String,step:String):List<CinemaTitle>{
        var first=-1L
        var result=emptyList<CinemaTitle>()
        val start=System.nanoTime()
        val callback:(List<CinemaTitle>)->Unit={page->
            if(page.isNotEmpty() && first<0)first=(System.nanoTime()-start)/1000
            result=page
        }
        if(collect==null)callback(app.releases(id,type)) else collect.invoke(app,id,type,callback)
        val total=(System.nanoTime()-start)/1000
        println("CAT $step $type $first $total rows="+result.size+" requests="+requests)
        check(result.isNotEmpty())
        val keys=result.map{JSONObject(it.entry).getString("id")}
        check(keys.distinct()==keys)
        if(step=="seed"){
            expected[type]=keys
            println("VALID "+type+" "+keys.joinToString(",")+" "+result.joinToString(","){it.meta})
        }
        if(step in listOf("cache","failure","cold"))check(expected[type]==keys)
        return result
    }
    for((type,body) in both)db.write("cache:cinema","https://v3-cinemeta.strem.io/catalog/$type/top.json".digest(),body)
    for(type in both.keys)load(type,"seed")
    repeat(6){for(type in both.keys)load(type,"cache")}
    check(requests==0)
    repeat(5){
        db.clearCache()
        val before=requests
        for(type in (if(it%2==0)both.keys.toList() else both.keys.reversed()))load(type,"cold")
        check(requests==before+2)
    }
    offline=true
    db.expire()
    for(type in both.keys)load(type,"failure")
    if(collect!=null){
        db.write("settings","on:cinema","false")
        db.write("settings","addons","""[{"key":"localtest","url":"https://example.invalid/manifest.json","label":"AIOMetadata","enabled":true}]""")
        db.write("addon-kind","localtest","aiometa")
        db.write("cache:localtest","manifest".digest(),"""{"catalogs":[{"name":"Popular","id":"top","type":"movie"}]}""")
        db.write("cache:localtest","https://example.invalid/catalog/movie/top.json".digest(),both.getValue("movie"))
        val before=requests
        check(load("movie","aiocache").all{JSONObject(it.entry).getString("owner")=="localtest"})
        check(requests==before)
        db.write("settings","pin","test")
        check(app.homeViewer()==null)
    }
    val data=JSONObject(both.getValue("movie")).getJSONArray("metas")
    repeat(8){val start=System.nanoTime(); db.indexTitles(data);println("INDEX $it "+(System.nanoTime()-start)/1000)}
    val name=data.getJSONObject(0).getString("name")
    check(arrayObjects(db.findTitles(name,1).optJSONArray("items")).count{it.getString("name")==name}==1)
    check(!NexusMasterGate.isOnDemandVisible())
    LiveVisibility.onActivityPaused(controller.get())
 }
}
