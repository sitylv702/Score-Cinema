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
class PressChecks {
 @Test fun unavailableFile(){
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
        if(mobile){
            val rows=arrayListOf<View>()
            a.findViewById<View>(android.R.id.content).findViewsWithText(rows,"Watch Now",View.FIND_VIEWS_WITH_TEXT)
            assertTrue(rows.filterIsInstance<Button>().single().performClick())
        }else{
            for(k in listOf(KeyEvent.KEYCODE_MENU,KeyEvent.KEYCODE_DPAD_CENTER)){
                assertTrue(a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,k)))
                assertTrue(a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,k)))
            }
        }
        assertFalse(alerts.visible);assertNotNull("Watch Now did not invoke AlertPair",a.alertPair)
        var opened=false
        for(i in 1..130){
            Thread.sleep(30)
            main.idleFor(50,TimeUnit.MILLISECONDS)
            if(Connections.count(key)==2)opened=true
            if(a.alertPair==null)break
        }
        main.idleFor(11000,TimeUnit.MILLISECONDS)
        assertTrue("No second player lease",opened)
        assertNull(a.alertPair);assertSame(p,a.player);assertSame(p,a.screen.player)
        assertEquals(1f,p.volume,0f);assertEquals(1,Connections.count(key))
        println("PRESS ${BuildConfig.FLAVOR} Watch Now opened MultiView, unreadable local file released second player, original retained")
    }finally{alerts.stop();a.alertPair?.close();a.release();ctrl.destroy()}
 }
}
