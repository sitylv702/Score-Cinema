package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MultiPlaybackTest {
    @Test fun twoWindowsAdvanceAndReplacementKeepsOtherPlayer(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext;val vault=Vault(context);val saved=vault.get()
        val bytes=inst.context.assets.open("fixture.ts").use{it.readBytes()}
        val server=MockWebServer()
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(r:RecordedRequest):MockResponse{
                val path=r.requestUrl?.encodedPath.orEmpty()
                return when{
                    path=="/player_api.php"->MockResponse().setBody("""{"user_info":{"auth":1,"max_connections":"1","active_cons":"0"}}""")
                    path=="/get.php"->MockResponse().setBody("#EXTM3U\n"+(1..3).joinToString("\n"){"#EXTINF:-1,Fixture $it\n$it.m3u8"})
                    path.endsWith(".m3u8")->MockResponse().setHeader("Content-Type","application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n"+(1..40).joinToString("\n"){"#EXT-X-DISCONTINUITY\n#EXTINF:3,\nclip.ts"}+"\n#EXT-X-ENDLIST\n")
                    path=="/clip.ts"->MockResponse().setBody(Buffer().write(bytes))
                    else->MockResponse().setResponseCode(404)
                }
            }
        };server.start()
        try{
            vault.put(listOf(Source(server.url("/get.php?username=fixture&password=fixture").toString(),limit=16)))
            val intent=Intent(context,PlayerActivity::class.java).putExtra("mode","multi").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<PlayerActivity>(intent).use{scenario->
                fun await(reason:String,predicate:(PlayerActivity)->Boolean){
                    val until=SystemClock.elapsedRealtime()+90000
                    while(SystemClock.elapsedRealtime()<until){var ready=false;scenario.onActivity{ready=predicate(it)};if(ready)return;Thread.sleep(300)}
                    fail(reason)
                }
                await("Two visible windows"){it.tileViews.size==2 && it.lineup.channels.size==3 && it.lineup.reported==1 && it.lineup.providerActive==0}
                scenario.onActivity{a->assertTrue("Two decoder slots required",a.decoderBudget()>=2);a.attach(0,a.lineup.channels[0]);a.attach(1,a.lineup.channels[1])}
                await("Both Media3 video clocks advancing"){a->a.tiles.size==2 && a.tiles.values.all{it.videoFormat?.height==180 && it.isPlaying && it.currentPosition>500}}
                var previous=0L
                scenario.onActivity{a->val other=a.tiles.getValue(1);previous=other.currentPosition
                    assertEquals(1,a.tiles.values.count{it.volume>0})
                    a.attach(0,a.lineup.channels[2]);assertSame(other,a.tiles[1]);a.attach(0,a.lineup.channels[1])
                    assertEquals(a.lineup.channels[2],a.assigned[0])
                    a.layoutCount=4;a.multi();assertSame(other,a.tiles[1]);assertEquals(4,a.tileViews.size)
                }
                await("Unaffected stream continues during replacement"){a->a.tiles.getValue(1).currentPosition>previous+600 && a.tiles[0]?.isPlaying==true}
                inst.uiAutomation.takeScreenshot()?.let{bitmap->context.openFileOutput("multi-fixture.png",0).use{bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            }
        }finally{vault.put(saved);server.shutdown()}
    }
}
