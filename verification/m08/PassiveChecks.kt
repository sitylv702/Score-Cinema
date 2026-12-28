package com.niteowltv.player
import android.content.Intent
import android.view.*
import android.app.ActivityManager
import android.widget.*
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.util.concurrent.TimeUnit
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-xhdpi")
class PassiveChecks {
 @Test fun passiveNotification(){
    val app=RuntimeEnvironment.getApplication()
    val mobile=BuildConfig.FLAVOR=="mobile"
    if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
    Signature.init(app)
    val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
    ctrl.windowFocusChanged(true)
    val a=ctrl.get()
    Shadows.shadowOf(a.getSystemService(android.content.Context.ACTIVITY_SERVICE) as ActivityManager).setMemoryClass(256)
    val main=Shadows.shadowOf(android.os.Looper.getMainLooper())
    val account=Source("https://local.invalid",limit=2)
    val one=Station("Original","Sports","A","file:///original")
    val two=Station("Missing fixture","Sports","B","file:///no-second-stream-M79.ts")
    val key=account.reservationKey()
    val p=a.newTilePlayer()
    a.sources=listOf(account);a.lineup=Lineup(listOf(one,two),"",2)
    a.mode="live";a.full=true;a.playing=one;a.player=p
    a.screen=PlayerView(a).apply{useController=false;player=p}
    a.setContentView(a.screen)
    p.playWhenReady=true
    val alerts=PlayerActivity::class.java.getDeclaredMethod("getFightAlerts").apply{isAccessible=true}.invoke(a) as FightAlertView
    try{
        assertTrue(Connections.take(a,key,2))
        alerts.start()
        val now=System.currentTimeMillis()
        val route=GameSwitch.Route(two,null,null,Broadcast(two,"Main"))
        FightAlert.current.value=FightAlert.Notice("test","Local failure check",now,now,true,"MMA",route)
        main.idleFor(260,TimeUnit.MILLISECONDS)
        assertTrue("No alert displayed",alerts.visible);assertNull(a.alertPair)
        val root=a.findViewById<FrameLayout>(android.R.id.content)
        val card=root.findViewWithTag<View>("director-top-bar")
        val rows=arrayListOf<View>()
        root.findViewsWithText(rows,"Dismiss",View.FIND_VIEWS_WITH_TEXT)
        val dismiss=rows.filterIsInstance<Button>().single()
        fun stable(){
            assertNull(a.alertPair);assertSame(p,a.player);assertSame(p,a.screen.player);assertSame(one,a.playing)
            assertEquals(1,Connections.count(key));assertTrue(p.playWhenReady);assertEquals(1f,p.volume,0f)
        }
        fun keypress(k:Int){
            assertTrue(a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,k)))
            stable()
            assertTrue(a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,k)))
            stable()
        }
        assertFalse(card.hasFocus());stable()
        assertFalse(alerts.key(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(alerts.key(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(alerts.key(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_UP)))
        stable()
        if(mobile){
            card.performClick();stable();assertTrue(alerts.visible)
            assertTrue(dismiss.performClick());stable()
        }else{
            keypress(KeyEvent.KEYCODE_MENU);assertTrue(card.hasFocus())
            // An orphaned OK-up event or a repeat is not a confirmed press.
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER))
            a.dispatchKeyEvent(KeyEvent(0L,0L,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER,1))
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER))
            stable()
            keypress(KeyEvent.KEYCODE_DPAD_RIGHT);assertTrue(dismiss.hasFocus())
            keypress(KeyEvent.KEYCODE_DPAD_LEFT);assertFalse(dismiss.hasFocus())
            keypress(KeyEvent.KEYCODE_DPAD_RIGHT);assertTrue(dismiss.hasFocus())
            keypress(KeyEvent.KEYCODE_DPAD_CENTER)
        }
        assertFalse(alerts.visible);stable()
        println("PASSIVE ${BuildConfig.FLAVOR} no player change or second reservation on passive alert actions")
    }finally{alerts.stop();a.alertPair?.close();a.release();ctrl.destroy()}
 }
}
