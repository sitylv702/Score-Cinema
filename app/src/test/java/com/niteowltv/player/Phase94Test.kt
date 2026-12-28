package com.niteowltv.player

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class Phase94Test {
    private val app:Context get()=RuntimeEnvironment.getApplication()
    @Test fun marketLookupAndLargeSubscription(){
        val vegas=LocalMarket.lookup(app,"89108")!!
        assertEquals("Las Vegas, NV",vegas.market);assertEquals("America/Los_Angeles",vegas.zone)
        assertEquals("Washington, DC",LocalMarket.lookup(app,"20001")?.market)
        assertEquals("Anchorage, AK",LocalMarket.lookup(app,"99501")?.market)
        assertEquals("Tucson, AZ",LocalMarket.lookup(app,"85701")?.market)
        val ny=LocalMarket.lookup(app,"10001")!!
        assertEquals("America/New_York",ny.zone);assertNull(LocalMarket.lookup(app,"00000"))
        val stations=listOf("KLAS","WABC","KTNV","WXYZ","KLVX","KSNV","KVCW","KVVU","Provider 44").mapIndexed{i,n->Station(n,"General","id$i","http://example.invalid/$i")}
        val all=stations+(1..20000).map{Station("Channel $it","Other","","http://example.invalid/extra$it")}
        val metadata=mapOf(stations.last().key to "Las Vegas NBC")
        val coldStart = System.nanoTime()
        val ordered=LocalMarket.channels(app,all,vegas.market,metadata)
        val coldEnd = System.nanoTime()
        assertSame(ordered, LocalMarket.channels(app,all,vegas.market,metadata))
        val warmEnd = System.nanoTime()
        val index = java.io.File(app.filesDir, "local-index-v1")
        assertTrue(index.listFiles().orEmpty().any { it.length() > 0 })
        val reloaded = LocalMarket.channels(app, ArrayList(all), vegas.market, metadata)
        val reloadEnd = System.nanoTime()
        assertEquals(ordered, reloaded)
        println("Local category 20009 rows, ms: first=" + (coldEnd-coldStart)/1e6 +
            " warm=" + (warmEnd-coldEnd)/1e6 + " equivalent lineup=" + (reloadEnd-warmEnd)/1e6)
        assertEquals(setOf("KLAS","KTNV","KLVX","KSNV","KVCW","KVVU","Provider 44"),ordered.take(7).map{it.name}.toSet())
        assertEquals("WABC",LocalMarket.channels(app,all,ny.market,metadata).first().name)
        assertEquals(20009,all.size)
    }
    @Test fun xmltvNamedOffsetsAndIdentity(){
        val now=Instant.parse("2026-11-01T09:15:00Z").toEpochMilli()
        val station=Station("KTNV HD","General","","https://example.invalid/a")
        val xml="""<tv><channel id="p"><display-name>ABC KTNV Las Vegas</display-name></channel><programme channel="p" start="202611010130 PDT" stop="202611010130 PST"><title>First hour</title></programme><programme channel="p" start="202611010130 -08" stop="202611010230 -08:00"><title>Second hour</title></programme></tv>"""
        val ids=HashMap<String,String>()
        val shows=GuideReader.parse(xml.byteInputStream(),listOf(station),now,org.kxml2.io.KXmlParser(),ids).getValue(station.key)
        assertEquals(3600000,shows[0].end-shows[0].start)
        assertEquals("First hour",GuideWindow.program(shows,now)?.title)
        assertEquals(shows[0].end,shows[1].start);assertTrue(ids.getValue(station.key).contains("KTNV"))
    }
    @Test fun refreshCoalescesAndFailedReplacementKeepsCache(){
        MockWebServer().use{server->
            server.start()
            val url=server.url("/xmltv").toString();val source=Source(server.url("/playlist").toString())
            val station=Station("Fixture","General","fixture",server.url("/stream").toString())
            GuideSync.remember(source,Lineup(listOf(station),url,2))
            val format=DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
            val now=Instant.now()
            val xml="""<tv><programme channel="fixture" start="${format.format(now.minusSeconds(600))}Z" stop="${format.format(now.plusSeconds(900))}Z"><title>Provider fixture</title></programme></tv>"""
            server.enqueue(MockResponse().setBody(xml).setBodyDelay(100,TimeUnit.MILLISECONDS))
            val first=GuideSync.refresh(app,source);assertSame(first,GuideSync.refresh(app,source))
            val saved=runBlocking{first.await()}
            val cache=GuideCache(app.cacheDir,GuideSync.cacheIdentity(app,source,url))
            for(response in listOf(MockResponse().setResponseCode(503),MockResponse().setBody("<tv/>"))){
                server.enqueue(response)
                assertTrue(runCatching{runBlocking{GuideSync.refresh(app,source).await()}}.isFailure)
                assertEquals(saved,cache.read(System.currentTimeMillis()))
            }
            assertEquals(3,server.requestCount);repeat(3){assertEquals("/xmltv",server.takeRequest().path)}
        }
    }
    @Test fun guideDrawerJumpsToProviderGroupInLargePlaylist(){
        val activity=Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        activity.stopped=true;activity.sources=listOf(Source("https://example.invalid/test"))
        activity.lineup=Lineup((1..20000).map{i->Station("Channel $i",if(i>=19990)"Last group" else "First group","id$i","https://example.invalid/$i")},"",1)
        activity.root()
        val guide=OfficialGuide(activity,{},{})
        try{
            guide.open()
            guide.key(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MENU))
            fun latest()=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().listView
            val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20)
            while((0 until latest().count).none{latest().getItemAtPosition(it)=="› Last group"} && System.nanoTime()<deadline){
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(1,TimeUnit.MILLISECONDS);Thread.sleep(5)
            }
            val drawer=latest()
            val i=(0 until drawer.count).single{drawer.getItemAtPosition(it)=="› Last group"}
            drawer.performItemClick(null,i,drawer.getItemIdAtPosition(i))
            assertEquals(11,guide.grid.adapter.count);assertEquals("Channel 19990",guide.selected?.name)
        }finally{guide.close()}
    }
    @Test fun settingsSurvivesRecreationAndExposesUpdates(){
        fun tree(v:View):Sequence<View> = sequence{yield(v);if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(tree(v.getChildAt(i)))}
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val settings=controller.get()
        tree(settings.window.decorView).single{it.contentDescription=="Channel Options"}.performClick()
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null,0,0)
        val dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        val input=tree(dialog.window!!.decorView).filterIsInstance<android.widget.EditText>().single()
        input.setText("123");dialog.getButton(-1).performClick();assertNotNull(input.error)
        input.setText("89108");dialog.getButton(-1).performClick()
        val limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
        while(dialog.isShowing && System.nanoTime()<limit){
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();Thread.sleep(10)
        }
        assertFalse(dialog.isShowing)
        controller.recreate()
        val host=controller.get()
        assertEquals("89108",host.pref.getString("market-zip",null))
        val labels=tree(host.window.decorView).filterIsInstance<TextView>().toList()
        assertTrue(host.pref.getString("market-name","")!!.contains("Las Vegas, NV"))
        tree(host.window.decorView).single{it.contentDescription=="App Update"}.performClick()
        assertEquals(ApplicationUpdates::class.java.name,Shadows.shadowOf(host).nextStartedActivity.component?.className)
        val home=Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(tree(home.window.decorView).any{it.contentDescription=="Refresh EPG"})
    }
}
