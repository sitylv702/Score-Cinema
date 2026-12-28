package com.niteowltv.player

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the real Home rail, the profile-scoped Android intent and rebind after exit.
 * The WebView's modal and playback request are checked separately with the same fields. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeResumeTest {
    @Test fun movieAndEpisodeOrigins(){
        val phone=BuildConfig.FLAVOR=="mobile"
        if(phone)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        Signature.init(RuntimeEnvironment.getApplication())
        val ctl=Robolectric.buildActivity(MainActivity::class.java).create().visible()
        try{
            val host=ctl.get()
            val home=host.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
            val rail=home.findViewWithTag<RecyclerView>("watch-rail")
            val data=EliteHome::class.java.getDeclaredField("cinema").apply{isAccessible=true}
            val update=EliteHome::class.java.getDeclaredMethod("updateWatching").apply{isAccessible=true}
            fun show(viewer:String?,rows:List<CinemaTitle>){
                home.viewer=viewer
                data.set(home,rows.map{it.asSpotlight(host)})
                update.invoke(home)
            }
            fun layout(){
                fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
                val w=if(phone)1296 else 1920
                val h=if(phone)2808 else 1080
                repeat(3){
                    home.measure(exact(w),exact(h))
                    home.layout(0,0,w,h)
                    home.viewTreeObserver.dispatchOnPreDraw()
                }
            }
            val rows=ContinueProjection.read("test-viewer",List(9){n->
                val type=if(n==8)"series" else "movie"
                JSONObject().put("type",type).put("id","id$n").put("name","Title $n")
                    .put("duration",7200000L).put("position",1234567L+n).put("at",500-n)
                    .put("entryKey",if(n==8)"series|id8|episode-3" else "movie|id$n")
                    .apply{if(n==8)put("episodeSeason",2).put("episodeNumber",3)}
            })
            for(n in listOf(0,8)){
                val key=rows[n].identity
                show("test-viewer",rows)
                rail.scrollToPosition(n)
                layout()
                val origin=requireNotNull(rail.findViewWithTag<View>(key))
                assertTrue(origin.requestFocusFromTouch())
                assertTrue(origin.performClick())
                val intent=shadowOf(host).nextStartedActivity
                assertEquals("com.niteowltv.ondemand.MainActivity",intent.component?.className)
                assertTrue(intent.getBooleanExtra("signature-resume",false))
                assertEquals("test-viewer",intent.getStringExtra("signature-profile"))
                val item=JSONObject(requireNotNull(intent.getStringExtra("signature-item")))
                assertEquals(1234567L+n,item.getLong("position"))
                assertEquals("id$n",item.getString("id"))
                if(n==8)assertEquals("episode-3",item.getString("episodeId"))
                // Force a displaced focus and a transient placeholder while the activity is away.
                show(null,emptyList());layout()
                assertTrue(home.buttons.getValue(HomeItem.SPORTS).requestFocusFromTouch())
                home.restoreReturningCard()
                // The selected title need not still occupy the original position.
                show("test-viewer",if(n==8)rows.reversed() else rows)
                layout()
                assertEquals(key,home.findFocus()?.tag)
                println("HOME origin restored $key at "+item.getLong("position")+" ms")
            }
        }finally{ctl.destroy()}
    }
}
