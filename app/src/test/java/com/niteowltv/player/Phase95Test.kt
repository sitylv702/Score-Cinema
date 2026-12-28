package com.niteowltv.player

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Phase95Test {
    @Test fun oldLayoutsRetainOccupiedTailInEmptySlots(){
        val old=MutableList(16){if(it%2==0)"station$it" else ""}
        val mapped=MultiLayout.restoreSlots(old,MultiLayout.restoreSize(16))
        assertEquals(12,mapped.size)
        assertEquals(old.filter(String::isNotBlank).toSet(),mapped.filter(String::isNotBlank).toSet())
        assertEquals("station0",mapped.first())
        assertEquals(12,MultiLayout.sizes.max())
    }
    @Test fun pickerFiltersNamesAndNumbersWithinCategory(){
        val group=List(21000){Station("Network $it","Regional","","http://example.invalid/$it",number=it.toString())}
        assertSame(group,MultiPicker.matching(group,""))
        assertEquals(listOf(group.last()),MultiPicker.matching(group,"20999"))
        assertTrue(MultiPicker.matching(group.subList(0,20),"network 1").all{it.group=="Regional" && it.name.startsWith("Network 1")})
    }
    @Test fun sourceEditsInvalidateWarmDataAndIndexes(){
        MockWebServer().use{server->
            server.start()
            fun response(name:String)=MockResponse().setBody("#EXTM3U\n#EXTINF:-1,$name\nhttp://example.invalid/live\n")
            server.enqueue(response("A"));server.enqueue(response("B"))
            val src=Source(server.url("/list").toString())
            val a=Feeds.openLineup(src);assertSame(a,Feeds.openLineup(src))
            assertSame(CatalogIndexes.get(a),CatalogIndexes.get(a))
            val b=Feeds.openLineup(src,true)
            assertEquals("B",b.channels.single().name);assertNotSame(CatalogIndexes.get(a),CatalogIndexes.get(b))
            assertEquals(2,server.requestCount)
        }
    }
    @Test fun fullscreenLeftRightInfoAndOverlayBack(){
        val host=Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        val group=List(3){Station("Channel $it","Fixture","","http://example.invalid/$it")}
        host.lineup=Lineup(group,"",1);host.stopped=true;host.playing=group.first()
        host.guide();host.channels.performItemClick(null,0,0)
        fun key(code:Int)=host.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
        assertTrue(key(KeyEvent.KEYCODE_DPAD_RIGHT));assertEquals(1,host.position)
        assertTrue(key(KeyEvent.KEYCODE_DPAD_LEFT));assertEquals(0,host.position)
        assertTrue(key(KeyEvent.KEYCODE_DPAD_UP));host.onBackPressed();assertTrue(host.full)
        assertTrue(key(KeyEvent.KEYCODE_DPAD_DOWN));host.onBackPressed();assertTrue(host.full)
        host.onBackPressed();assertFalse(host.full)
    }
    @Test fun repeatedDecoderCounterResetsCannotRearmRetries(){
        val watch=WindowRecovery()
        repeat(3){assertNotNull(watch.nextDelay())}
        repeat(19){i->watch.sample(i*2000L,false,100-i,i*2000L)}
        assertNull(watch.nextDelay())
        assertTrue(MultiStreamErrors.terminal(403));assertFalse(MultiStreamErrors.terminal(503))
    }
    private fun tree(v:android.view.View):Sequence<android.view.View> = sequence{
        yield(v);if(v is android.view.ViewGroup)for(i in 0 until v.childCount)yieldAll(tree(v.getChildAt(i)))
    }
    @Test fun pickerRemembersProviderGroupAndClosesAfterSuccessfulChoice(){
        val host=Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        host.sources=listOf(Source("http://example.invalid/picker"))
        val stations=List(8){Station("Service $it",if(it%2==0)"East" else "West","","http://example.invalid/$it",number="10$it")}
        host.lineup=Lineup(stations,"",1);host.stopped=true
        var chosen:Station?=null;var closed=false
        MultiPicker(host,1){s->chosen=s;true}.open{closed=true}
        val dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val views=tree(dialog.window!!.decorView).toList()
        views.filterIsInstance<android.widget.Button>().first{it.text.startsWith("All Channels")}.performClick()
        val groups=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().listView
        val west=(0 until groups.count).single{groups.getItemAtPosition(it)=="West"}
        groups.performItemClick(null,west,groups.getItemIdAtPosition(west))
        val field=views.filterIsInstance<android.widget.EditText>().single();field.setText("105")
        val list=views.filterIsInstance<android.widget.ListView>().single()
        val end=System.nanoTime()+5000000000L
        while(list.count!=1 && System.nanoTime()<end){
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();Thread.sleep(10)
        }
        assertEquals(1,list.count);list.performItemClick(null,0,0)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(closed);assertEquals(stations[5],chosen)
        MultiPicker(host,0){false}.open{}
        val next=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(tree(next.window!!.decorView).filterIsInstance<android.widget.Button>().any{it.text.startsWith("West")})
        next.dismiss()
    }
    @Test fun savedLayoutRestoresSwappedAssignments(){
        val host=Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        val a=Station("A","West","","http://example.invalid/a");val b=a.copy(name="B",url="http://example.invalid/b")
        host.sources=listOf(Source("http://example.invalid/layout"));host.lineup=Lineup(listOf(a,b),"",2)
        host.stopped=true;host.multi();host.assigned[0]=a;host.assigned[1]=b
        fun control(name:String)=tree(host.window.decorView).single{it.contentDescription==name}
        host.tileViews[0].performLongClick()
        control("Save Layout").performClick()
        assertEquals(listOf(a.key,b.key),host.pref.getString("layout","")?.split(','))
        control("Swap Screens").performClick()
        val choices=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().listView
        choices.performItemClick(null,0,0);assertEquals(b,host.assigned[0])
        control("Load Layout").performClick()
        assertEquals(listOf(a.key,b.key),host.currentSlots());assertEquals(2,host.tileViews.size)
    }
}
