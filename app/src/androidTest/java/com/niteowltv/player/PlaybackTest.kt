package com.niteowltv.player

import android.content.Intent
import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackTest {
    @Test fun livePreviewRemoteFullscreenAndReturn() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val c=inst.targetContext
        val old=Vault(c).get()
        val server=MockWebServer()
        val ts=inst.context.assets.open("fixture.ts").use{it.readBytes()}
        val clock=java.text.SimpleDateFormat("yyyyMMddHHmmss Z",java.util.Locale.US)
        val start=clock.format(java.util.Date(System.currentTimeMillis()-60000));val end=clock.format(java.util.Date(System.currentTimeMillis()+3600000))
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(r:RecordedRequest):MockResponse=when(r.path?.substringBefore('?')){
                "/list"->MockResponse().setBody("#EXTM3U x-tvg-url=\"guide.xml\"\n#EXTINF:-1 tvg-id=\"n\" group-title=\"NFL\",NiteOwl Test\nfeed.m3u8\n#EXTINF:-1 tvg-id=\"two\" group-title=\"NFL\",Second fixture\nfeed.m3u8?station=2")
                "/guide.xml"->MockResponse().setBody("<tv><programme channel=\"n\" start=\""+start+"\" stop=\""+end+"\"><title>Fixture football</title></programme></tv>")
                "/feed.m3u8"->MockResponse().setHeader("Content-Type","application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:3,\npart.ts\n#EXTINF:3,\npart.ts\n#EXTINF:3,\npart.ts\n#EXT-X-ENDLIST\n")
                "/part.ts"->MockResponse().setHeader("Content-Type","video/mp2t").setBody(Buffer().write(ts))
                else->MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try{
            Vault(c).put(listOf(Source(server.url("/list").toString())))
            val intent=Intent(c,PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<PlayerActivity>(intent).use{scenario->
                var decoded=false
                val deadline=android.os.SystemClock.elapsedRealtime()+90000
                while(!decoded && android.os.SystemClock.elapsedRealtime()<deadline){
                    scenario.onActivity{a->decoded=(a.player?.videoFormat?.height==180 && (a.player?.currentPosition?:0)>0 && a.playing?.let{a.now(it)?.title}=="Fixture football")}
                    if(!decoded)Thread.sleep(250)
                }
                assertTrue("Media3 must select the fixture video and advance while XMLTV is present",decoded)
                inst.uiAutomation.takeScreenshot()?.let{bitmap->
                    c.openFileOutput("phase2-fixture-screen.png",android.content.Context.MODE_PRIVATE).use{
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                    };bitmap.recycle()
                }
                var originalPlayer:Player?=null
                scenario.onActivity{originalPlayer=it.player;it.channels.requestFocus();it.channels.setSelection(0)}
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);inst.waitForIdleSync()
                scenario.onActivity{assertTrue("OK opens fullscreen",it.full)}
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_CHANNEL_UP);inst.waitForIdleSync()
                scenario.onActivity{assertTrue(it.full);assertEquals("Second fixture",it.playing?.name);assertSame(originalPlayer,it.player)}
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_CHANNEL_DOWN);inst.waitForIdleSync()
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);inst.waitForIdleSync()
                scenario.onActivity{assertFalse(it.full);assertEquals("NiteOwl Test",it.playing?.name);assertTrue(it.channels.hasFocus());val ch=it.playing!!;it.toggle(ch);assertTrue(ch.key in it.favorites());it.toggle(ch)}
            }
        }finally{Vault(c).put(old);server.shutdown()}
    }
}
