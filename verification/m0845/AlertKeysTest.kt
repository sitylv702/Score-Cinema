package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import android.view.*
import android.widget.Button
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

/** Exercise the regular Director producer and Activity dispatch without a remote provider. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlertKeysTest {
    @Test fun regularDirector() {
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val c=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=c.get()
        c.windowFocusChanged(true)
        val d=a.director
        val original=Station("Original","Sports","origin","file:///origin.ts")
        val other=Station("CBS HD","NFL","cbs","file:///guest.ts")
        val now=System.currentTimeMillis()
        val game=Match("NFL/100","NFL",now-600000,
            Side("New England Patriots","NE",score="24",teamId="17"),
            Side("Buffalo Bills","BUF",score="21",teamId="2"),
            "in","Overtime",listOf("CBS"),verifiedAt=now,period=5)
        val source=Source("https://fixture.invalid/alerts",limit=2)
        val lease=source.reservationKey()
        val row=AirPick(DirectorPick(game,30,"Overtime",true,extra=true),Broadcast(other,"Live"))
        val root=requireNotNull(a.findViewById<FrameLayout>(android.R.id.content))
        fun set(name:String,value:Any) {
            d.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(d,value)
        }
        val p=a.newTilePlayer()
        try {
            a.pref.edit().putBoolean("director-on",true)
                .putStringSet(NetworkPolicy.subscriptions,setOf("league:NFL")).commit()
            a.sources=listOf(source)
            a.lineup=Lineup(listOf(original,other),"",2)
            a.mode="live";a.full=true;a.playing=original;a.player=p
            a.screen=PlayerView(a).apply{useController=false;player=p;isFocusableInTouchMode=true}
            a.setContentView(a.screen)
            // Robolectric 4.14 shadows Activity.currentFocus independently from its window.
            // Mirror actual focus changes for production callers. Verify the view tree directly.
            a.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, next ->
                Shadows.shadowOf(a).setCurrentFocus(next)
            }
            assertTrue(Connections.take(a,lease,2))
            a.shows=mapOf(other.key to listOf(Show(game.start,now+600000,"New England Patriots vs Buffalo Bills","Sports")))
            set("indexed",a.lineup.channels);set("feeds",listOf(row));set("games",listOf(game))
            assertTrue(a.screen.requestFocus())
            val before=a.window.decorView.findFocus()
            assertSame(a.screen,before)
            val main=Shadows.shadowOf(android.os.Looper.getMainLooper())
            fun panel()=root.findViewWithTag<View>("director-top-bar")
            fun show() {
                assertTrue("fixture must be verified",d.current(row))
                d.alert(row)
                main.idleFor(200,TimeUnit.MILLISECONDS)
                assertNotNull("regular alert",panel())
                assertSame(before,a.window.decorView.findFocus())
            }
            val menu=KeyEvent.KEYCODE_MENU
            val ok=KeyEvent.KEYCODE_DPAD_CENTER
            val left=KeyEvent.KEYCODE_DPAD_LEFT
            val down=KeyEvent.ACTION_DOWN
            val up=KeyEvent.ACTION_UP
            fun send(k:Int,type:Int,device:Int=2,flags:Int=0,r:Int=0){
                val t=SystemClock.uptimeMillis()
                a.dispatchKeyEvent(KeyEvent(t,t,type,k,r,0,device,0,flags,InputDevice.SOURCE_DPAD))
            }
            fun tap(k:Int){send(k,down);send(k,up)}
            fun focus(label:String){assertEquals(label,(a.window.decorView.findFocus() as? Button)?.text?.toString())}
            fun same() {
                assertSame(p,a.player);assertSame(p,a.screen.player);assertSame(original,a.playing)
                assertNull(a.alertPair);assertEquals(1,Connections.count(lease))
                assertFalse(d.switcher.busy)
            }
            fun enter(){
                tap(menu);focus("Dismiss");tap(left);focus("Watch Now")
            }
            p.playWhenReady=true
            show()
            // Chord during Menu and duplicate initial down cannot enter the notice.
            send(menu,down);send(ok,down);send(menu,up);send(ok,up)
            send(menu,down);send(menu,down);send(menu,up)
            send(menu,down);send(menu,down,r=1);send(menu,up)
            send(menu,down);send(menu,up,device=9)
            assertSame(before,a.window.decorView.findFocus());same()
            enter()
            send(ok,down);send(ok,down);send(ok,up)
            send(ok,down);send(ok,up,device=9)
            send(ok,down);send(ok,up,flags=KeyEvent.FLAG_CANCELED)
            send(ok,down);send(ok,KeyEvent.ACTION_MULTIPLE);send(ok,up)
            send(ok,down);send(ok,up,r=1)
            send(ok,down);tap(KeyEvent.KEYCODE_INFO);send(ok,up)
            send(ok,down);tap(KeyEvent.KEYCODE_DPAD_RIGHT);send(ok,up)
            assertNotNull(panel());same()
            send(ok,down);c.windowFocusChanged(false);c.windowFocusChanged(true)
            assertSame(before,a.window.decorView.findFocus())
            send(ok,up)
            same()
            enter()
            send(ok,down);d.dismissNotice();show();send(ok,up)
            assertSame(before,a.window.decorView.findFocus());same()
            enter();tap(KeyEvent.KEYCODE_DPAD_DOWN);focus("Dismiss")
            tap(KeyEvent.KEYCODE_DPAD_UP);focus("Watch Now")
            tap(KeyEvent.KEYCODE_BACK);assertNull(panel());same()
            show();tap(menu);tap(ok);assertNull(panel());same()
            show();enter()
            p.playWhenReady=false
            tap(ok)
            same();assertFalse(p.playWhenReady);assertNull(panel())
            p.playWhenReady=true
            show();enter()
            send(ok,down);same();send(ok,up)
            assertNotNull(a.alertPair)
            tap(KeyEvent.KEYCODE_BACK);same();assertSame(before,a.window.decorView.findFocus())
            show()
            main.idleFor(10300,TimeUnit.MILLISECONDS)
            assertNull(panel());same()
            println("DIRECTOR "+BuildConfig.FLAVOR+" normal game, overlap, duplicate, device mismatch, cancel, window, replacement, Back, Dismiss, paused, pair, expiry passed")
        }finally{
            d.dismissNotice();a.alertPair?.close();a.release();c.destroy()
        }
    }
}
