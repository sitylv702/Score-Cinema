package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import com.niteowltv.ondemand.SignatureApplication
import java.security.*
import java.security.cert.Certificate
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.json.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// JVM-only fixture. Each run uses fresh local AES keys. No device state or real subscriptions.
class TestKeys:KeyStoreSpi(){
    companion object{private val keys=mutableMapOf<String,Key>()}
    override fun engineGetKey(alias:String,p:CharArray?)=synchronized(keys){keys.getOrPut(alias){KeyGenerator.getInstance("AES").generateKey()}}
    override fun engineGetCertificateChain(a:String):Array<Certificate>?=null
    override fun engineGetCertificate(a:String):Certificate?=null
    override fun engineGetCreationDate(a:String)=java.util.Date()
    override fun engineSetKeyEntry(a:String,k:Key,p:CharArray?,c:Array<Certificate>?){error("unused")}
    override fun engineSetKeyEntry(a:String,b:ByteArray,c:Array<Certificate>?){error("unused")}
    override fun engineSetCertificateEntry(a:String,c:Certificate){error("unused")}
    override fun engineDeleteEntry(a:String){error("unused")}
    override fun engineAliases()=java.util.Collections.enumeration(keys.keys)
    override fun engineContainsAlias(a:String)=keys.containsKey(a)
    override fun engineSize()=keys.size
    override fun engineIsKeyEntry(a:String)=true
    override fun engineIsCertificateEntry(a:String)=false
    override fun engineGetCertificateAlias(c:Certificate):String?=null
    override fun engineStore(o:java.io.OutputStream?,p:CharArray?){}
    override fun engineLoad(i:java.io.InputStream?,p:CharArray?){}
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",application=SignatureApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FeedTiming{
    private fun now()=System.nanoTime()/1000L
    private fun waitUntil(ms:Int=4000,ok:()->Boolean):Boolean{
        val end=now()+ms*1000
        while(!ok() && now()<end){Shadows.shadowOf(Looper.getMainLooper()).idleFor(8,TimeUnit.MILLISECONDS);Thread.sleep(4)}
        return ok()
    }
    private fun clear(obj:Any,name:String){obj.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(null,null)}
    @Test fun scenario(){
        if(BuildConfig.FLAVOR=="mobile")RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        val app=RuntimeEnvironment.getApplication() as SignatureApplication
        val provider=object:Provider("Fixture",1.0,"Fixture"){init{put("KeyStore.AndroidKeyStore",TestKeys::class.java.name)}}
        Security.insertProviderAt(provider,1)
        val expected=System.getProperty("after")=="true"
        try{
            MockWebServer().use{server->
                server.start()
                val body=buildString{
                    appendLine("#EXTM3U")
                    repeat(4096){appendLine("#EXTINF:-1 tvg-id=\"c$it\" group-title=\"Group ${it%8}\",Station $it");appendLine("http://127.0.0.1/${it}.ts")}
                }
                val calls=java.util.concurrent.ConcurrentHashMap<String,java.util.concurrent.atomic.AtomicInteger>()
                server.dispatcher=object:okhttp3.mockwebserver.Dispatcher(){
                    override fun dispatch(r:RecordedRequest):MockResponse{
                        val path=r.path!!
                        val n=calls.computeIfAbsent(path){java.util.concurrent.atomic.AtomicInteger()}.incrementAndGet()
                        if(path=="/down" || path=="/retry" && n==1)return MockResponse().setResponseCode(503)
                        val response=MockResponse().setBody(body)
                        if(path=="/slow")response.setBodyDelay(500,TimeUnit.MILLISECONDS)
                        if(path=="/join")response.throttleBody(65536,100,TimeUnit.MILLISECONDS)
                        return response
                    }
                }
                fun run(path:String,cached:Boolean=false,join:Boolean=false){
                    val src=Source(server.url("/$path").toString())
                    Vault(app).put(listOf(src))
                    if(cached){
                        val feed=Feeds.openLineup(src,true)
                        PlaylistCache.write(app,src,feed)
                        clear(Feeds,"cached");clear(PlaylistCache,"loaded")
                    }
                    val count=server.requestCount
                    val start=now()
                    var emitted=0
                    val home=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
                    home.launch{HomeEvents(app).watchGuide{emitted=it?.stations?.size?:0}}
                    if(join)waitUntil(130){server.requestCount>count}
                    else waitUntil(if(path=="down")1800 else 6500){emitted>0 || !home.isActive || (!expected && now()-start>2700000)}
                    val elapsed=now()-start
                    val auto=emitted
                    if(join)home.cancel()
                    val at=now()
                    val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","live")).create().start().resume().visible()
                    try{
                        val a=ctrl.get()
                        fun rows()=a.lineup.channels.size
                        val first=if(waitUntil(if(path=="down")3500 else 12000){rows()>0 || a.mode=="settings"} && rows()>0)now()-at else -1
                        val firstSize=rows()
                        if(firstSize>0)check(waitUntil{rows()==4096})
                        val done=now()-at
                        val requests=server.requestCount-count
                        println("SCENARIO path=$path auto=$auto home_us=$elapsed first_us=$first first_rows=$firstSize full_us=$done rows=${rows()} requests=$requests mode=${a.mode}")
                        if(expected && !join && path!="down")check(auto==4096)
                        if(path!="down" && (expected || path!="retry"))check(rows()==4096)
                        if(expected && join)check(requests==1)
                        if(expected && path=="retry")check(requests==2)
                        if(path=="join"){
                            val samples=List(40){i->
                                val station=a.lineup.channels[20+i]
                                val tick=now()
                                a.tune(station)
                                val elapsed=now()-tick
                                check(a.playing==station)
                                elapsed
                            }.sorted()
                            println("SWITCH submit_us p50=${samples[19]} p95=${samples[37]} max=${samples.last()}")
                            a.release()
                            check(a.player==null)
                            a.mode=SportsCenter.MODE
                            a.lineup=a.lineup.copy(channels=emptyList())
                            val then=now()
                            a.commandLineup()
                            check(waitUntil{rows()==4096})
                            println("DAY warm_us=${now()-then} rows=${rows()}")
                        }
                    }finally{ctrl.pause().stop().destroy();home.cancel()}
                }
                run("new")
                run("slow",true,true)
                run("join",false,true)
                run("retry")
                run("down")
                val src=Source(server.url("/bench").toString())
                Vault(app).put(listOf(src))
                val feeds=Feeds.openLineup(src,true)
                PlaylistCache.write(app,src,feeds)
                fun sample(key:String,n:Int=9,f:()->Any?){
                    val samples=List(n){val t=now();check(f()!=null);now()-t}
                    println("MEASURE $key us=$samples median="+samples.sorted()[n/2])
                }
                sample("parse"){Feeds.lineup(src)}
                sample("encrypted_disk"){PlaylistCache.read(app,src)}
                sample("memory"){Feeds.warm(src)}
                sample("index"){CatalogIndexes.trim();CatalogIndexes.get(feeds)}
                val db=app.store
                db.profiles.active()
                val arr=JSONArray()
                repeat(120){
                    val key="movie|tt${100000+it}"
                    arr.put(key)
                    db.write("ui","progress:"+key,JSONObject().put("id",key.substringAfter('|')).put("type","movie")
                        .put("name","Fixture $it").put("at",999-it).put("position",100).put("duration",100000).toString())
                }
                db.write("ui","progressIndex",arr.toString())
                sample("history"){app.homeTitles().also{check(it.size==120 && it.first().name=="Fixture 0")}}
                for(type in listOf("movie","series")){
                    val items=JSONArray()
                    repeat(24){i->items.put(JSONObject().put("id","tt${10000+i}").put("name","Fixture $i")
                        .put("owner","cinema").put("type",type).put("availability","Cinemeta top")
                        .put("imdbRating",7).put("releaseDate",com.niteowltv.ondemand.Store.day()))}
                    val key=java.security.MessageDigest.getInstance("SHA-256").digest("primary|$type".toByteArray()).joinToString(""){"%02x".format(it)}
                    db.write("cache:home-release-v1",key,JSONObject().put("revision",db.catalogRevision()).put("items",items).toString())
                    sample("local_"+type){
                        var size=0
                        app.collectReleases("primary",type){size=it.size}
                        check(size==24)
                    }
                }
                val rt=Runtime.getRuntime()
                fun used():Long{System.gc();return (rt.totalMemory()-rt.freeMemory())/1024}
                val before=used()
                val t=now()
                repeat(50){check(Feeds.openLineup(src,true).channels===feeds.channels)}
                val duration=now()-t
                println("SOAK refresh50_us=$duration before_KiB=$before after_KiB=${used()} running=${Feeds.http.dispatcher.runningCallsCount()}")
            }
        }finally{Security.removeProvider("Fixture")}
    }
}
