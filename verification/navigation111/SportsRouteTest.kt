package com.niteowltv.player

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.view.*
import android.widget.Button
import android.graphics.Bitmap
import android.graphics.Canvas
import com.niteowltv.ondemand.SignatureApplication
import java.io.File
import java.net.*
import java.security.*
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowDialog

/** A real first-party activity and focus tree with an isolated local playlist.
 * Android's task manager is represented by explicit controller lifecycle steps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi",application=SignatureApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SportsRouteTest {
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val app get()=RuntimeEnvironment.getApplication()
    private val main get()=Shadows.shadowOf(Looper.getMainLooper())
    private fun tick(){main.idleFor(16,TimeUnit.MILLISECONDS);Thread.sleep(5)}
    private fun waitFor(label:String,ok:()->Boolean){
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(25)
        while(!ok() && System.nanoTime()<deadline)tick()
        check(ok()){label}
    }
    private fun Activity.node(key:String):View=requireNotNull(window.decorView.findViewWithTag<View>(key)){key}
    private fun Activity.observeFocus(){
        // Robolectric keeps a separate shadow for Activity.currentFocus. Mirror actual changes only.
        val shadow=Shadows.shadowOf(this)
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener{_,v->shadow.setCurrentFocus(v)}
        shadow.setCurrentFocus(window.decorView.findFocus())
    }
    private fun Activity.press(code:Int){
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
        dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
        tick()
    }
    private fun Activity.owns(v:View){
        check(v.isShown && v.hasFocus() && window.decorView.findFocus()===v){
            "expected ${v.tag} got ${window.decorView.findFocus()} tag=${window.decorView.findFocus()?.tag} window=${v.hasWindowFocus()} shown=${v.isShown} touch=${v.isInTouchMode} focusable=${v.isFocusable} width=${v.width}"
        }
    }
    private fun Activity.capture(name:String){
        val dir=System.getProperty("proof")?:return
        val root=findViewById<View>(android.R.id.content)
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File(dir,BuildConfig.FLAVOR+"-"+name+".png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    private fun Activity.next():Intent {
        val i=requireNotNull(Shadows.shadowOf(this).nextStartedActivity){"no destination"}
        check(i.component?.className==PlayerActivity::class.java.name)
        check(i.flags and (Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)==0)
        check(Shadows.shadowOf(this).peekNextStartedActivity()==null){"duplicate navigation"}
        return i
    }
    private fun View.walk():Sequence<View> = sequence {
        yield(this@walk)
        if(this@walk is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).walk())
    }
    private fun PlayerActivity.menuSports(){
        press(KeyEvent.KEYCODE_MENU)
        val dialog=requireNotNull(ShadowDialog.getLatestDialog())
        check(dialog.isShowing)
        val tab=dialog.window!!.decorView.findViewWithTag<View>("dock-sports")
        check(tab.performClick());tick()
        check(!dialog.isShowing)
    }
    @Test fun roundTrip(){
        if(phone)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        val prior=ProxySelector.getDefault()
        val provider=object:Provider("Fixture",1.0,"Fixture"){init{put("KeyStore.AndroidKeyStore",TestKeys::class.java.name)}}
        Security.insertProviderAt(provider,1)
        try{
            ProxySelector.setDefault(object:ProxySelector(){
                override fun select(uri:URI):MutableList<Proxy>{
                    if(uri.host=="127.0.0.1" || uri.host=="localhost")return mutableListOf(Proxy.NO_PROXY)
                    throw UnknownHostException("Route fixture offline")
                }
                override fun connectFailed(uri:URI,sa:SocketAddress,ioe:java.io.IOException){}
            })
            MockWebServer().use{server->
                server.start()
                val list=buildString{
                    appendLine("#EXTM3U")
                    repeat(24){i->appendLine("#EXTINF:-1 tvg-id=\"arena$i\" group-title=\"NFL Sports\",NFL Arena $i")
                        appendLine(server.url("/live/$i.m3u8").toString())}
                }
                server.dispatcher=object:okhttp3.mockwebserver.Dispatcher(){
                    override fun dispatch(request:RecordedRequest)=MockResponse().setBody(if(request.path=="/list")list else
                        "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:30\n#EXT-X-MEDIA-SEQUENCE:10\n")
                }
                val src=Source(server.url("/list").toString(),limit=1)
                Vault(app).put(listOf(src))
                Feeds.openLineup(src,true)
                fun start(intent:Intent)=Robolectric.buildActivity(PlayerActivity::class.java,intent).create().start().resume().visible().also{
                    it.windowFocusChanged(true);it.get().observeFocus()
                }
                val live=start(Intent(app,PlayerActivity::class.java).putExtra("mode","live"))
                val a=live.get()
                waitFor("Live tabs"){a.window.decorView.findViewWithTag<View>("live-tab-sports")?.isShown==true && a.filtered.size==24}
                val tab=a.node("live-tab-sports")
                val key=a.playing?.key
                val group=a.selectedGroup
                val index=a.position
                val old=java.lang.Boolean.getBoolean("baseline")
                if(!phone){
                    check(a.node("live-tab-live").requestFocusFromTouch())
                    a.press(KeyEvent.KEYCODE_DPAD_RIGHT);a.owns(tab)
                    a.capture("live")
                    a.press(KeyEvent.KEYCODE_DPAD_CENTER)
                }else{
                    a.capture("live")
                    check(tab.performClick());tick()
                }
                val next=a.next()
                println("ROUTE ${BuildConfig.FLAVOR} live sports -> ${next.getStringExtra("mode")} flags=${next.flags}")
                if(old){
                    check(next.getStringExtra("mode")=="sports")
                    live.pause().stop().destroy()
                    return
                }
                check(next.getStringExtra("mode")==SportsCenter.MODE && !a.isFinishing)
                check(!next.hasExtra("initial-sport") && !next.hasExtra("elite-day"))
                live.windowFocusChanged(false).pause().stop()
                val center=start(next)
                val b=center.get()
                waitFor("Elite landing"){b.window.decorView.findViewWithTag<View>("elite-sports")?.isShown==true}
                check(b.mode==SportsCenter.MODE && b.centerVisible)
                val all=b.node("All Sports")
                for(name in SportsCenter.tabs)check(b.node(name).isShown)
                repeat(3){tick()}
                b.capture("center")
                if(!phone)b.owns(all)
                check(b.node("dock-sports").performClick());tick()
                check(all.isShown && Shadows.shadowOf(b).peekNextStartedActivity()==null)
                if(!phone)b.owns(all)
                check(all.performClick());tick()
                val shortcut=b.node("Sports Channels")
                if(!phone)b.owns(shortcut)
                check(shortcut.performClick())
                val dedicated=b.next()
                check(dedicated.getStringExtra("mode")=="sports" && !dedicated.hasExtra("initial-sport"))
                center.windowFocusChanged(false).pause().stop()
                val browser=start(dedicated)
                val c=browser.get()
                waitFor("Sports-only directory"){c.mode=="live" && c.sportsResult.isNotEmpty() && c.filtered.isNotEmpty()}
                check(c.window.decorView.findViewWithTag<View>("elite-live-board")==null)
                val global=c.window.decorView.walk().filterIsInstance<Button>().first{it.contentDescription=="Sports"}
                check(global.performClick())
                check(c.next().getStringExtra("mode")==SportsCenter.MODE)
                browser.pause().stop().restart().start().resume().visible().windowFocusChanged(true)
                c.press(KeyEvent.KEYCODE_BACK)
                check(c.isFinishing)
                browser.pause().stop().destroy()
                center.restart().start().resume().visible().windowFocusChanged(true)
                tick()
                if(!phone)b.owns(shortcut)
                b.press(KeyEvent.KEYCODE_BACK)
                check(all.isShown && !b.isFinishing)
                if(!phone)b.owns(all)
                println("ROUTE ${BuildConfig.FLAVOR} dashboard + dedicated browser + browser Sports + directory Back passed")
                check(all.performClick());tick()
                b.menuSports()
                check(all.isShown && !b.isFinishing && Shadows.shadowOf(b).peekNextStartedActivity()==null)
                b.press(KeyEvent.KEYCODE_BACK)
                check(b.isFinishing && !a.isFinishing)
                center.pause().stop().destroy()
                live.restart().start().resume().visible().windowFocusChanged(true)
                repeat(4){tick()}
                check(a.mode=="live" && a.playing?.key==key && key!=null && a.position==index && a.selectedGroup==group)
                if(!phone)a.owns(tab)
                a.capture("returned")
                check(a.node("live-tab-sports")===tab)
                println("ROUTE ${BuildConfig.FLAVOR} Back -> Live, channel and category retained, focus=${a.window.decorView.findFocus()?.tag}")
                a.menuSports()
                check(a.next().getStringExtra("mode")==SportsCenter.MODE && !a.isFinishing)
                live.pause().stop().destroy()
                val fav=start(Intent(app,PlayerActivity::class.java).putExtra("mode","favorites"))
                val f=fav.get()
                waitFor("Favorites header"){f.window.decorView.walk().any{it is Button && it.contentDescription=="Sports"}}
                f.window.decorView.walk().first{it is Button && it.contentDescription=="Sports"}.performClick()
                check(f.next().getStringExtra("mode")==SportsCenter.MODE)
                fav.pause().stop().destroy()
                val home=Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
                val h=home.get()
                check(h.node("card-sports").performClick())
                check(h.next().getStringExtra("mode")==SportsCenter.MODE)
                h.enter("sports")
                check(h.next().getStringExtra("mode")==SportsCenter.MODE)
                home.pause().stop().destroy()
                println("ROUTE ${BuildConfig.FLAVOR} Menu + nested Menu + Favorites + Home tile and fallback passed")
            }
        }finally{Security.removeProvider("Fixture");ProxySelector.setDefault(prior)}
    }
}
