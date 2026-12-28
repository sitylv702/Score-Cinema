package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoritesScreenTest {
    @Test fun migrateOpenReturnAndRemove(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val vault=Vault(ctx);val saved=vault.get()
        val pref=ctx.getSharedPreferences("player",0)
        val previous=pref.getStringSet("favorites",emptySet()).orEmpty().toSet()
        val server=MockWebServer();server.start()
        val source=Source(server.url("/list").toString());val url=server.url("/one.m3u8").toString()
        server.dispatcher=object:Dispatcher(){
            override fun dispatch(r:RecordedRequest)=if(r.path=="/list")MockResponse().setBody("#EXTM3U\n#EXTINF:-1 tvg-id=\"one\" group-title=\"News\",Channel One\n$url\n")
            else MockResponse().setResponseCode(503)
        }
        try{
            vault.put(listOf(source))
            pref.edit().putStringSet("favorites",setOf(Station("","","",url).key)).apply()
            ActivityScenario.launch<PlayerActivity>(Intent(ctx,PlayerActivity::class.java).putExtra("mode","favorites")).use{scenario->
                val deadline=SystemClock.elapsedRealtime()+20000;var ready=false
                while(!ready && SystemClock.elapsedRealtime()<deadline){scenario.onActivity{ready=it.playing?.url==url};if(!ready)SystemClock.sleep(100)}
                assertTrue(ready)
                scenario.onActivity{a->
                    assertEquals(listOf("Channel One"),a.filtered.map{it.name})
                    assertEquals("All Favorites",a.selectedGroup)
                    val s=a.filtered.single();val pos=a.position
                    a.expand(true);assertTrue(a.full);a.expand(false);assertEquals(pos,a.position)
                    a.toggle(s);assertTrue(a.filtered.isEmpty());assertNull(a.player);assertFalse(s.key in a.favorites())
                }
            }
        }finally{vault.put(saved);pref.edit().remove("fav-order-"+sourceKey(source)).putStringSet("favorites",previous).apply();server.shutdown()}
    }
}
