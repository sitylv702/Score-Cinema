package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FightNightTest {
    @Test fun verifiedPreviewFullscreenAndReturn(){
        val inst=InstrumentationRegistry.getInstrumentation();val ctx=inst.targetContext
        val server=MockWebServer();val clip=inst.context.assets.open("fixture.ts").use{it.readBytes()}
        server.dispatcher=object:Dispatcher(){override fun dispatch(r:RecordedRequest)=if(r.path?.endsWith(".ts")==true)MockResponse().setBody(Buffer().write(clip)) else MockResponse().setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n"+(1..40).joinToString("\n"){"#EXT-X-DISCONTINUITY\n#EXTINF:3,\nclip.ts"}+"\n#EXT-X-ENDLIST\n")}
        server.start()
        var schedule:ScheduledFightFixture?=null
        try{ActivityScenario.launch<PlayerActivity>(Intent(ctx,PlayerActivity::class.java).putExtra("mode","settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use{sc->
            val now=System.currentTimeMillis();val text="Boxing: Fixture One vs Fixture Two";val station=Station("Arena HD","Boxing","fight",server.url("/live.m3u8").toString())
            val shows=mapOf(station.key to listOf(Show(now-60000,now+3600000,text,"Boxing")))
            schedule=ScheduledFightFixture(ctx,text,now-60000,true)
            sc.onActivity{a->a.sources=listOf(Source(server.url("/list").toString()));a.lineup=Lineup(listOf(station),"",1);a.shows=shows
                a.intent.putExtra("fight-id",schedule!!.id);a.mode="fight";a.openMode()}
            fun has(v:View):Boolean=(v is TextView && v.text.toString()==text) || (v is ViewGroup && (0 until v.childCount).any{has(v.getChildAt(it))})
            fun await(reason:String,test:(PlayerActivity)->Boolean){val end=SystemClock.elapsedRealtime()+65000
                while(SystemClock.elapsedRealtime()<end){var done=false;sc.onActivity{done=test(it)};if(done)return;Thread.sleep(200)};fail(reason)}
            await("Verified scheduled event has an available test broadcast"){has(it.window.decorView) && it.window.decorView.findViewWithTag<View>("Watch Live")!=null}
            sc.onActivity{assertNotNull(it.window.decorView.findViewWithTag<View>(FIGHT));assertTrue(it.window.decorView.findViewWithTag<View>("Watch Live").performClick())}
            await("Authorized test channel decodes and advances"){it.playing?.key==station.key && it.player?.videoFormat?.height==180 && (it.player?.currentPosition?:0)>0}
            sc.onActivity{val p=it.player;val video=it.screen;assertNotNull(it.window.decorView.findViewWithTag<View>("Related Channels"))
                video.performClick();assertSame(p,it.player);it.onBackPressed();assertSame(video,it.screen);assertSame(p,it.player)
                it.onBackPressed();assertNull(it.player);assertNotNull(it.window.decorView.findViewWithTag<View>("Watch Live"))}
        }}finally{schedule?.close();server.shutdown()}
    }
}
