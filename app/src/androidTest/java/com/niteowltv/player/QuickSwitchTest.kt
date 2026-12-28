package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickSwitchTest {
    @Test fun browseDismissSwitchAndSeed(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        val vault=Vault(ctx);val original=vault.get()
        val prefs=ctx.getSharedPreferences("player",0)
        val recent=prefs.getString("recent",null)
        val favorites=prefs.getStringSet("favorites",null)?.toSet()
        val bytes=inst.context.assets.open("fixture.ts").use{it.readBytes()}
        val server=MockWebServer()
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(r:RecordedRequest):MockResponse=when{
                r.path=="/list"->MockResponse().setBody("#EXTM3U\n#EXTINF:-1,First\nfirst.m3u8\n#EXTINF:-1,Second\nsecond.m3u8\n")
                r.path?.endsWith(".m3u8")==true->MockResponse().setBody(buildString {
                    appendLine("#EXTM3U")
                    appendLine("#EXT-X-VERSION:3")
                    appendLine("#EXT-X-TARGETDURATION:3")
                    repeat(90) { i ->
                        if (i > 0) appendLine("#EXT-X-DISCONTINUITY")
                        appendLine("#EXTINF:3,")
                        appendLine("part.ts?segment=$i")
                    }
                    appendLine("#EXT-X-ENDLIST")
                })
                r.requestUrl?.encodedPath=="/part.ts"->MockResponse().setBody(Buffer().write(bytes))
                else->MockResponse().setResponseCode(404)
            }
        }
        lateinit var activity: PlayerActivity
        fun onMain(block: (PlayerActivity) -> Unit) = inst.runOnMainSync { block(activity) }
        fun key(code:Int){inst.sendKeyDownUpSync(code);inst.runOnMainSync {}}
        fun visible():Boolean {
            var shown=false
            onMain { shown=it.window.decorView.findViewWithTag<android.view.View>("quick-switch-panel")?.isShown==true }
            return shown
        }
        val down=KeyEvent.KEYCODE_DPAD_DOWN;val ok=KeyEvent.KEYCODE_DPAD_CENTER;val right=KeyEvent.KEYCODE_DPAD_RIGHT
        server.start()
        try{
            vault.put(listOf(Source(server.url("/list").toString())))
            ActivityScenario.launch<PlayerActivity>(Intent(ctx,PlayerActivity::class.java)).use{scenario->
                scenario.onActivity { activity = it }
                var ready=false;val deadline=SystemClock.elapsedRealtime()+90000
                while(!ready && SystemClock.elapsedRealtime()<deadline){
                    onMain{ready=it.hasWindowFocus() && it.playing!=null && it.lineup.channels.size==2 && (it.player?.currentPosition ?: 0)>0}
                    if(!ready)SystemClock.sleep(100)
                }
                assertTrue(ready)
                lateinit var first:Station;lateinit var second:Station
                lateinit var originalPlayer:androidx.media3.exoplayer.ExoPlayer
                onMain{a->first=a.playing!!;second=a.lineup.channels.first{it!=first}
                    if(second.key !in a.favorites())a.toggle(second);prefs.edit().putString("recent",listOf(first.key,second.key).joinToString(",")).apply();originalPlayer=a.player!!;a.expand(true)}
                key(down);assertTrue(visible());key(right);key(KeyEvent.KEYCODE_BACK);assertFalse(visible())
                onMain{assertTrue(it.full);assertSame(originalPlayer,it.player);assertEquals(first,it.playing)}
                key(down);key(down);key(right);key(KeyEvent.KEYCODE_BACK)
                onMain{assertEquals("Highlighting a second channel must preserve the playing station",first,it.playing);assertSame(originalPlayer,it.player)}
                key(down);key(down);key(ok)
                onMain{assertSame(originalPlayer,it.player);assertEquals(first,it.playing)}
                key(down);key(right);key(down);key(ok)
                onMain{assertSame(originalPlayer,it.player);assertEquals(second,it.playing)}
                key(down);SystemClock.sleep(5500);inst.waitForIdleSync();assertFalse(visible())
                key(down);key(right);key(right);key(ok)
                var entered=false
                val timeout=SystemClock.elapsedRealtime()+30000
                while(!entered && SystemClock.elapsedRealtime()<timeout){
                    onMain{parent->
                        val child=androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                            .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED)
                            .filterIsInstance<PlayerActivity>().singleOrNull{it!==parent && it.mode=="multi"}
                        entered=child?.assigned?.get(0)==second && child.tiles.size==1
                    }
                    if(!entered)SystemClock.sleep(100)
                }
                assertTrue("Quick Switch assigned the current channel in the child grid",entered)
                key(KeyEvent.KEYCODE_BACK)
                onMain{assertEquals("live",it.mode);assertFalse(it.full);assertFalse(it.isFinishing)}
            }
        }finally{vault.put(original);prefs.edit().putString("recent",recent).putStringSet("favorites",favorites).apply();server.shutdown()}
    }
}
