package com.niteowltv.player

import android.content.Intent
import android.graphics.*
import android.view.*
import android.widget.*
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class M79Test {
    private val mobile=BuildConfig.FLAVOR=="mobile"
    private val w=if(mobile)824 else 1920
    private val h=if(mobile)1784 else 1080
    private val app get()=RuntimeEnvironment.getApplication()
    private val main get()=Shadows.shadowOf(android.os.Looper.getMainLooper())
    private fun capture(v:View,name:String) {
        val bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val c=Canvas(bmp)
        repeat(6) {
            v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            v.layout(0,0,w,h);v.viewTreeObserver.dispatchOnPreDraw();v.draw(c)
            Thread.sleep(32);main.idleFor(45,TimeUnit.MILLISECONDS)
        }
        val output=File(System.getenv("D")+"/render/"+name+"-"+(if(mobile)"Phone" else "Shield")+".png")
        output.outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))};bmp.recycle()
    }
    private fun fixture(body:(PlayerActivity,FrameLayout)->Unit) {
        if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get();ctrl.windowFocusChanged(true)
        try {body(a,a.findViewById(android.R.id.content))} finally {ctrl.destroy()}
    }
    @Test fun guideChrome()=fixture{a,root->
        a.root()
        val guide=OfficialGuide(a,{},{},emptyList())
        guide.open();capture(root,"Guide")
        assertTrue(a.page.getChildAt(0) is GuideFrame)
        assertEquals(HomeGold.champagne,guide.gold);guide.close()
        println("M79 ${BuildConfig.FLAVOR} TV Guide with empty local directory")
    }
    @Test fun settingsFightAndMulti()=fixture{a,root->
        capture(root,"Settings")
        assertTrue(root.getChildAt(0) is LinearLayout)
        val night=EliteFightNight(a)
        a.setContentView(night)
        night.render(false);capture(root,"Fight")
        assertTrue(night.ui.platinum)
        assertTrue(night.findViewWithTag<View>("night-nav-2").performClick())
        assertEquals(NightPage.PPV,night.page.page)
        assertTrue(night.back());assertEquals(NightPage.HOME,night.page.page)
        val board=MultiBoard(a)
        var hit=0
        board.configure({hit=it},{},{},{},{},{},{})
        a.setContentView(board);board.showControls(true)
        capture(root,"Multi")
        val labels=arrayListOf<View>()
        root.findViewsWithText(labels,"2 screens",View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        assertTrue(labels.isNotEmpty());labels.first().performClick();assertEquals(2,hit)
        board.showControls(false);assertFalse(board.controlsVisible)
        println("M79 ${BuildConfig.FLAVOR} Settings, Fight Night to PPV and Back, MultiView selector")
    }
    @Test fun playerAndAlert()=fixture{a,root->
        val canvas=FrameLayout(a).apply{setBackgroundColor(Color.DKGRAY);isFocusable=true;isFocusableInTouchMode=true}
        a.setContentView(canvas);canvas.requestFocus()
        PlayerActivity::class.java.getDeclaredMethod("installBrowserTools").apply{isAccessible=true}.invoke(a)
        val panel=root.findViewWithTag<View>("playback-controls")
        panel.visibility=View.VISIBLE
        val actions=root.findViewWithTag<LinearLayout>("playback-actions")
        actions.getChildAt(0).visibility=View.GONE
        assertEquals(8,actions.childCount)
        assertEquals("Director",(actions.getChildAt(6) as Button).text.toString())
        actions.getChildAt(1).requestFocus()
        capture(root,"Player")
        panel.visibility=View.GONE;canvas.requestFocus()
        val popup=DirectorPopup(a)
        var watch=0
        // These are test inputs. Both 500 px logos come from the existing NFL fixture's URLs.
        @Suppress("UNCHECKED_CAST")
        val cache=LogoLoader::class.java.getDeclaredField("cache").run{isAccessible=true;get(null)} as android.util.LruCache<String,Bitmap>
        fun side(team:String,name:String):Side{
            val url="https://a.espncdn.com/i/teamlogos/nfl/500/scoreboard/$team.png"
            val image=BitmapFactory.decodeFile(System.getenv("D")+"/logotest/$team.png")
            assertEquals(500,image.width);cache.put(url,image)
            return Side(name,team.uppercase(),url)
        }
        val now=System.currentTimeMillis()
        val match=Match("layout-check","NFL",now,side("pit","Pittsburgh Steelers"),side("jax","Jacksonville Jaguars"),
            "in","Navigation check",emptyList(),verifiedAt=now)
        popup.show("Sports Alert","Navigation check",match,listOf("WATCH NOW" to {watch++;Unit},"DISMISS" to {popup.dismiss()}),alsoBrowsing=true)
        capture(root,"Alert")
        val card=root.findViewWithTag<View>("director-top-bar")
        assertTrue(canvas.hasFocus());assertFalse(card.hasFocus());assertEquals(0,watch)
        assertTrue(card.left<w*.05f && card.bottom>h*.90f)
        if(!mobile){assertEquals(w*.42,card.width.toDouble(),2.0);assertEquals(h*.18,card.height.toDouble(),2.0)}
        else {assertEquals(w*.94,card.width.toDouble(),2.0);assertEquals(h*.1536,card.height.toDouble(),2.0)}
        for(team in listOf(match.first,match.second)){
            val found=arrayListOf<View>()
            card.findViewsWithText(found,team.name,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
            val image=found.filterIsInstance<ImageView>().single()
            assertNotNull(image.drawable)
            assertTrue(image.width>0 && image.width==image.height)
        }
        val buttons=arrayListOf<View>()
        card.findViewsWithText(buttons,"Watch Now",View.FIND_VIEWS_WITH_TEXT)
        assertTrue(buttons.any{it is Button})
        assertFalse(popup.key(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(popup.key(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(0,watch);assertTrue(canvas.hasFocus())
        fun press(key:Int){popup.key(KeyEvent(KeyEvent.ACTION_DOWN,key));popup.key(KeyEvent(KeyEvent.ACTION_UP,key))}
        press(KeyEvent.KEYCODE_MENU);assertTrue(card.hasFocus())
        press(KeyEvent.KEYCODE_DPAD_CENTER);assertEquals(1,watch)
        press(KeyEvent.KEYCODE_DPAD_RIGHT);press(KeyEvent.KEYCODE_DPAD_CENTER);assertFalse(popup.visible)
        println("M79 ${BuildConfig.FLAVOR} player actions, alert ${card.width}x${card.height}, focus retained until Menu, Watch Now and Dismiss, both 500 px logos bound")
    }
}
