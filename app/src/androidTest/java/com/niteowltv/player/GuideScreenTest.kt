package com.niteowltv.player

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.ListView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GuideScreenTest {
    @Test fun returnToGuideKeepsSurfacePlayerAndCategoryPosition(){
        val inst=InstrumentationRegistry.getInstrumentation();val ctx=inst.targetContext
        val server=MockWebServer();val clip=inst.context.assets.open("fixture.ts").use{it.readBytes()}
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(r:RecordedRequest)=if(r.path?.endsWith(".ts")==true)MockResponse().setBody(Buffer().write(clip)) else
                MockResponse().setBody("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n"+(1..40).joinToString("\n"){"#EXT-X-DISCONTINUITY\n#EXTINF:3,\nclip.ts"}+"\n#EXT-X-ENDLIST\n")
        }
        server.start()
        try{
            ActivityScenario.launch<PlayerActivity>(Intent(ctx,PlayerActivity::class.java).putExtra("mode","settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)).use{scenario->
                val stations=(1..50).map{Station("Test channel $it",if(it%2==1)"Sports" else "News","c$it",server.url("/$it.m3u8").toString(),number=it.toString())}
                scenario.onActivity{a->
                    val start=GuideWindow.floor(System.currentTimeMillis())
                    a.sources=listOf(Source(server.url("/playlist").toString(),limit=2));a.active=0
                    a.lineup=Lineup(stations,"",2)
                    a.shows=stations.associate{it.key to (0..5).map{n->Show(start+n*GuideWindow.STEP,start+(n+1)*GuideWindow.STEP,
                        listOf("Guide playback test","Studio preview","Next listing","Guide review","Test broadcast","Evening review")[n],"","Local test fixture for the TV Guide preview.")}}
                    a.timeline()
                }
                inst.waitForIdleSync();SystemClock.sleep(1000)
                scenario.onActivity{a->val board=a.page.getChildAt(0) as GuideFrame
                    val list=(0 until board.childCount).map(board::getChildAt).filterIsInstance<ListView>().single()
                    list.requestFocus();list.setSelection(13)}
                inst.waitForIdleSync();SystemClock.sleep(800)
                scenario.onActivity{a->
                    val board=a.page.getChildAt(0) as GuideFrame
                    val list=(0 until board.childCount).map(board::getChildAt).filterIsInstance<ListView>().single()
                    val index=list.selectedItemPosition;val first=list.firstVisiblePosition
                    val p=a.player;assertNotNull(p);list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER))
                    assertSame(a.screen,board.expanded);assertSame(p,a.player)
                    a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_CHANNEL_UP));assertSame(p,a.player)
                    a.onBackPressed();assertNull(board.expanded);assertEquals(index,list.selectedItemPosition)
                    assertEquals(first,list.firstVisiblePosition)
                }
                inst.waitForIdleSync()
                val image=inst.uiAutomation.takeScreenshot()
                assertNotNull(image)
                ctx.openFileOutput("phase6-guide.png",0).use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
                image.recycle()
            }
        }finally{server.shutdown()}
    }
}
