package com.niteowltv.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ListView
import android.widget.ProgressBar
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w1536dp-h864dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardCaptureTest {
    private fun setup():PlayerActivity {
        val host=Robolectric.buildActivity(PlayerActivity::class.java).create().start().resume().visible().get()
        
        host.stopped=true
        val stations=(1..24).map{"Local News Network $it"}.mapIndexed{i,name->
            Station(name,listOf("Local","ABC Networks","Entertainment","Sports","News","Community","Kids 24/7")[i%7],"ch$i","https://example.invalid/$i",number=(12000+i).toString())}
        host.lineup=Lineup(stations,"",4);val now=System.currentTimeMillis()
        host.shows=stations.associate{it.key to listOf(Show(now-900000,now+900000,"Program in progress","Test","Controlled guide listing for rendering and navigation tests."),
            Show(now+900000,now+4500000,"Upcoming program","Test"))}
        return host
    }
    private fun render(v:View,w:Int=1536,h:Int=864){
        repeat(2){v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h)}
    }
    private fun save(v:View,name:String,w:Int=1536,h:Int=864){
        render(v,w,h)
        val image=Bitmap.createBitmap(v.width,v.height,Bitmap.Config.ARGB_8888);v.draw(Canvas(image))
        val folder=File("build/release-shots/"+BuildConfig.FLAVOR).apply{mkdirs()}
        File(folder,name+".png").outputStream().use{assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))};image.recycle()
    }

    @Test fun guideCapture(){
        if(BuildConfig.FLAVOR=="mobile")org.robolectric.RuntimeEnvironment.setQualifiers("w480dp-h940dp-port-mdpi")
        val a=setup()
        a.mode="timeline"; a.root()
        val guide=OfficialGuide(a,{},{},a.lineup.channels);guide.open()
        val mobile=BuildConfig.FLAVOR=="mobile"
        val w=if(mobile)480 else 1536; val h=if(mobile)940 else 864
        save(a.page,"Guide",w,h)
        println("Guide height="+guide.grid.height+" row="+guide.rowHeight+" visible="+guide.grid.childCount)
        guide.close()
    }

    private fun captureDashboards(w:Int,h:Int){
        val main=Robolectric.buildActivity(MainActivity::class.java).create().get()
        val home=main.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
        render(home,w,h)
        val fromPublisher=Scoreboards.parse("Liga MX",javaClass.getResource("/premium/soccer_mex.1.json")!!.readText())
        val rows=HomeEvents(main).games(Slate(fromPublisher,0,false),java.time.Instant.parse("2026-12-06T19:00:00Z").toEpochMilli())
        assertTrue(rows.isNotEmpty())
        val field=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}
        @Suppress("UNCHECKED_CAST") val cache=field.get(null) as android.util.LruCache<String,Bitmap>
        rows.flatMap{it.images}.forEach{url->val file=url.substringAfterLast('/');javaClass.getResourceAsStream("/premium/"+file)?.use{cache.put(url,android.graphics.BitmapFactory.decodeStream(it))}}
        home.showEvents(rows,LogoLoader(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)),""){}
        home.weather.text=HomeWeather.display(main.getSharedPreferences("home-dashboard",0),System.currentTimeMillis())
        home.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS;home.isFocusableInTouchMode=true;home.requestFocus();save(home,"Home",w,h)
        val player=setup();player.settings();player.page.isFocusableInTouchMode=true;player.page.requestFocus();save(player.page,"Settings",w,h)
        val found=ArrayList<View>()
        for(t in PremiumSettings.titles){found.clear();player.page.findViewsWithText(found,t,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);assertTrue(t,found.isNotEmpty())}
    }
    @Test fun televisionDashboards(){if(BuildConfig.FLAVOR=="tv")captureDashboards(1536,864)}
    @Test @Config(qualifiers="w480dp-h940dp-port-mdpi") fun phoneDashboards(){if(BuildConfig.FLAVOR=="mobile")captureDashboards(480,940)}
    @Test fun restrictedChannelCannotStartPlayer(){
        val a=setup();val f=FamilyRestrictions(a);val s=a.lineup.channels.first()
        f.enroll("031714".toCharArray());assertFalse(f.verify("000000".toCharArray()));assertTrue(f.verify("031714".toCharArray()))
        f.restrictGroup(s.group,true);assertTrue(FamilyRestrictions(a).blocked(s))
        a.tune(s);assertNull(a.playing)
        f.restrictGroup(s.group,false);f.restrict(s,true);assertTrue(f.blocked(s));f.restrict(s,false);assertFalse(f.blocked(s))
    }

    @Test fun guidePreferenceChangesDensityAcrossActivityInstances(){
        val previous=mutableListOf<Int>()
        for(name in listOf("Compact","Standard","Large")){
            val a=setup();a.pref.edit().putString("guide-type",name).commit()
            a.mode="timeline";a.root();val guide=OfficialGuide(a,{},{},a.lineup.channels)
            guide.open();render(a.page);assertEquals(name,guide.guideSize);previous+=guide.rowHeight;guide.close()
        }
        assertTrue(previous[0]<previous[1] && previous[1]<previous[2])
    }
}
