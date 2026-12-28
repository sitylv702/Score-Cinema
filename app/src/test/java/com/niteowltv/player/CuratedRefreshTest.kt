package com.niteowltv.player

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.PowerManager
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import kotlinx.coroutines.*
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkInfo
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class CuratedRefreshTest{
    private val ctx get()=RuntimeEnvironment.getApplication() as Application
    private fun instant(s:String)=Instant.parse(s).toEpochMilli()

    @Test fun missedMidnightsCollapseAndSwitchesUsePacificCivilTime(){
        for((start,end) in listOf("2026-03-08T08:00:00Z" to "2026-03-09T07:00:00Z","2026-11-01T07:00:00Z" to "2026-11-02T08:00:00Z")){
            val first=instant(start)
            assertFalse(CuratedRefresh.due(first,first-1))
            assertTrue(CuratedRefresh.due(first,first))
            assertEquals(instant(end),HighlightFreshness.nextPacificMidnight(first))
            val wake=first+3L*86400000+60000
            assertTrue(CuratedRefresh.due(first,wake))
            assertFalse(CuratedRefresh.due(HighlightFreshness.nextPacificMidnight(wake),wake))
        }
    }
    @Test fun duplicateManualRequestsAreSectionLocalAndDeferredInMultiView(){
        val host=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val player=host.get()
        player.mode="multi"
        val beforeFights=CuratedRefresh.state(CuratedSection.FIGHTS).value.revision
        val beforeHighlights=CuratedRefresh.state(CuratedSection.HIGHLIGHTS).value
        repeat(3){CuratedRefresh.manual(CuratedSection.FIGHTS)}
        shadowOf(Looper.getMainLooper()).idle()
        val fights=CuratedRefresh.state(CuratedSection.FIGHTS).value
        assertTrue(fights.message in setOf("Deferred","Waiting for network"))
        assertEquals(beforeFights,fights.revision)
        assertEquals(beforeHighlights,CuratedRefresh.state(CuratedSection.HIGHLIGHTS).value)
        // Consume the deliberately queued request with a local result. Robolectric
        // reuses process singletons between activities and test methods.
        val original=CuratedRefresh.runSection
        CuratedRefresh.runSection={_,_->true}
        try{
            val cm=ctx.getSystemService(ConnectivityManager::class.java)
            shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,ConnectivityManager.TYPE_WIFI,0,true,true))
            shadowOf(ctx.getSystemService(PowerManager::class.java)).setIsInteractive(true)
            player.mode="settings"
            val main=shadowOf(Looper.getMainLooper())
            val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
            while(CuratedRefresh.state(CuratedSection.FIGHTS).value.revision==beforeFights && System.nanoTime()<end){
                main.idle();Thread.sleep(4)
            }
            assertEquals(beforeFights+1,CuratedRefresh.state(CuratedSection.FIGHTS).value.revision)
        }finally{
            host.pause().stop().destroy()
            CuratedRefresh.runSection=original
        }
    }
    @Test fun deferredMidnightCompletesOnceAndBothButtonsRespectTheirSection(){
        val now=instant("2026-11-03T19:00:00Z")
        val missed=instant("2026-11-01T07:00:00Z")
        val main=shadowOf(Looper.getMainLooper())
        val prefs=ctx.getSharedPreferences("curated-midnight-v1",0)
        val originalClock=CuratedRefresh.clock
        val originalRunner=CuratedRefresh.runSection
        val calls=java.util.concurrent.CopyOnWriteArrayList<Pair<CuratedSection,Boolean>>()
        val first=CompletableDeferred<Unit>()
        val started=CompletableDeferred<Unit>()
        CuratedRefresh.clock={now}
        CuratedRefresh.runSection={section,manual->
            calls.add(section to manual)
            if(calls.size==1){started.complete(Unit);first.await()}
            true
        }
        val cm=ctx.getSystemService(ConnectivityManager::class.java)
        shadowOf(cm).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,ConnectivityManager.TYPE_WIFI,0,true,true))
        shadowOf(ctx.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        val screen=Robolectric.buildActivity(PlayerActivity::class.java).create().start()
        val player=screen.get()
        val fights=CuratedSection.FIGHTS
        val highlights=CuratedSection.HIGHLIGHTS
        fun until(test:()->Boolean){
            val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
            while(System.nanoTime()<end){main.idle();if(test())return;Thread.sleep(4)}
            fail("Timed out waiting for curated refresh; calls="+calls)
        }
        try{
            player.mode="multi"
            prefs.edit().putLong(fights.name,missed).putLong(highlights.name,missed).commit()
            screen.resume().visible()
            until{CuratedRefresh.state(fights).value.message=="Deferred"}
            assertTrue(calls.isEmpty())
            player.mode="sports"
            until{started.isCompleted}
            repeat(5){CuratedRefresh.playbackChanged();CuratedRefresh.manual(fights);main.idle()}
            assertEquals(listOf(fights to false),calls.toList())
            first.complete(Unit)
            until{prefs.getLong(highlights.name,0)==HighlightFreshness.nextPacificMidnight(now)}
            assertEquals(listOf(fights to false,highlights to false),calls.toList())
            assertEquals(prefs.getLong(fights.name,0),prefs.getLong(highlights.name,0))
            val fightScreen=FightScreen(player){}
            fightScreen.open()
            val fightButton=player.window.decorView.findViewWithTag<View>("refresh-fights")
            assertNotNull(fightButton);fightButton.requestFocus();main.idle()
            assertEquals(2,calls.size)
            repeat(4){fightButton.performClick()}
            until{CuratedRefresh.state(fights).value.message=="Updated" && calls.size==3}
            assertEquals(fights to true,calls.last())
            fightScreen.pause()
            screen.pause().stop().destroy()
            val gallery=Robolectric.buildActivity(HighlightsActivity::class.java).setup()
            val decor=gallery.get().window.decorView
            decor.findViewWithTag<View>("filter:NFL").performClick()
            decor.findViewWithTag<View>("view-all:0").performClick()
            gallery.get().onBackPressed()
            val button=decor.findViewWithTag<View>("refresh-highlights")
            button.requestFocus();main.idle()
            assertEquals(3,calls.size)
            repeat(4){button.performClick()}
            until{CuratedRefresh.state(highlights).value.message=="Updated" && calls.size==4}
            assertEquals(highlights to true,calls.last())
            gallery.pause().stop().destroy()
            main.idle()
            assertEquals(4,calls.size)
            println("Deferred 3 Pacific dates: FIGHTS auto=1 HIGHLIGHTS auto=1; four button presses each: manual=1 per section; navigation=0")
        }finally{
            first.complete(Unit);CuratedRefresh.clock=originalClock;CuratedRefresh.runSection=originalRunner
        }
    }
    @Test fun verifiedFeedSurvivesProcessCacheLossAndStaleLiveStatusAges(){
        val now=System.currentTimeMillis()
        val dir=File(ctx.cacheDir,"fight-snapshot-test").apply{mkdirs()}
        val bout=Bout("b",Side("A","A","logo","3",listOf("a")) ,Side("B","B"),"Main event","Lightweight","LIVE","")
        val fight=Fight("id","A vs B","UFC",now,"LIVE","venue",listOf(bout),"art",false,"source",now-1000,"network",true)
        // A fresh file alone cannot verify its contents.
        FightFeedCache(dir).save(listOf(fight),now)
        assertEquals("UNCONFIRMED",FightFeedCache(dir).read(now)!!.single().state)
        val confirmed=fight.copy(verifiedAt=now,state="MAIN CARD LIVE")
        FightFeedCache(dir).save(listOf(confirmed),now)
        assertEquals(listOf(confirmed),FightFeedCache(dir).read(now))
        assertEquals(listOf(confirmed.copy(state="AWAITING UPDATE",card=listOf(bout.copy(state="UNCONFIRMED")))),
            FightFeedCache(dir).read(now+121000))
    }
    @Test fun thumbnailHitAndMissNeverContactPublisherDuringBinding(){
        val server=MockWebServer()
        server.start()
        try{
            val source=server.url("/existing.jpg")
            server.enqueue(MockResponse().addHeader("Cache-Control","public, max-age=1").setBody("cached-image"))
            val network=HighlightStore.thumbnailClient(ctx)
            val offline=HighlightStore.offlineThumbnails(ctx)
            val request=Request.Builder().url(source).build()
            network.newCall(request).execute().use{assertEquals("cached-image",it.body!!.string())}
            offline.newCall(request).execute().use{assertEquals("cached-image",it.body!!.string())}
            offline.newCall(request.newBuilder().url(server.url("/missing.jpg")).build()).execute().use{assertEquals(504,it.code)}
            assertEquals(1,server.requestCount)
        }finally{server.shutdown()}
    }
    @Test fun twoPostersBindOnAttachWithoutFocusOrClick(){
        val host=Robolectric.buildActivity(Activity::class.java).setup()
        val activity=host.get()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        try{
            val store=FightPosterStore(activity,scope)
            val folder=File(ctx.cacheDir,"verified-fight-posters").apply{mkdirs()}
            val layout=LinearLayout(activity)
            activity.setContentView(layout)
            val events=(1..2).map{Fight("fixture-$it","Fixture $it","BOXING",System.currentTimeMillis()+3600000,"UPCOMING")}
            val images=events.map{f->
                val url="https://example.invalid/"+f.id+".jpg"
                val key=listOf(f.id,f.title,f.promotion,f.start).joinToString("|").encodeUtf8().sha256().hex()
                File(folder,"$key.json").writeText(JSONObject().put("url",url).put("page","").put("checked",0)
                    .put("format",2).put("bouts",JSONArray()).toString())
                File(folder,url.encodeUtf8().sha256().hex()+".img").outputStream().use{
                    Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it)
                }
                store.view(activity,f).also{layout.addView(it,200,100)}
            }
            val start=System.nanoTime()
            while(images.any{it.drawable !is BitmapDrawable} && System.nanoTime()-start<TimeUnit.SECONDS.toNanos(5)){
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            assertTrue(images.all{it.drawable is BitmapDrawable && !it.hasFocus() && it.scaleType==android.widget.ImageView.ScaleType.FIT_CENTER})
            assertEquals(events.map{"Event poster · "+it.title},images.map{it.contentDescription.toString()})
            println("Cached two-poster attach-to-both-bound ms="+(System.nanoTime()-start)/1e6)
        }finally{scope.cancel();host.pause().stop().destroy()}
    }
}
