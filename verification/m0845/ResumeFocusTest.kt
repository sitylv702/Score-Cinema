package com.niteowltv.ondemand

import android.view.KeyEvent
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import com.niteowltv.player.Signature
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercise activity input routing independently of the JS renderer.
 * No account, profile database, player, provider or real media is started. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], qualifiers="w960dp-h540dp-land-television-xhdpi")
class ResumeFocusTest {
    @Test fun androidWindowAndRemote() {
        Signature.init(RuntimeEnvironment.getApplication())
        // Install just the activity's content and an isolated page session. Avoid
        // onCreate, which initializes the real Android Keystore and providers.
        val controller=Robolectric.buildActivity(MainActivity::class.java)
        val a=controller.get()
        fun field(name:String,value:Any){
            a.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(a,value)
        }
        val token="local-page"
        val session=Class.forName(a.javaClass.name+"\$PageSession")
            .getDeclaredConstructor(String::class.java,String::class.java)
            .apply{isAccessible=true}.newInstance(token,"viewer")
        field("pageSession",session)
        field("resumed",true)
        val commands=mutableListOf<String>()
        val web=object:WebView(a){
            // The Robolectric WebView has no rendering provider or document
            // dimensions. Supply the actual full-window viewport for layout.
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
                setMeasuredDimension(View.MeasureSpec.getSize(widthMeasureSpec),
                    View.MeasureSpec.getSize(heightMeasureSpec))
            }
            // A real provider forwards frame and focus requests to Android.
            // Robolectric's provider is a no-op. Use its framework callbacks so
            // Android still resolves focus in the attached view hierarchy.
            private val access by lazy {
                Class.forName("android.webkit.WebView\$PrivateAccess")
                    .getDeclaredConstructor(WebView::class.java).apply{isAccessible=true}.newInstance(this)
            }
            fun applyViewport(){
                access.javaClass.getMethod("super_setFrame",Integer.TYPE,Integer.TYPE,Integer.TYPE,Integer.TYPE)
                    .invoke(access,0,0,1920,1080)
            }
            override fun requestFocus(direction:Int, previous:android.graphics.Rect?):Boolean =
                access.javaClass.getMethod("super_requestFocus",Integer.TYPE,android.graphics.Rect::class.java)
                    .invoke(access,direction,previous) as Boolean
            override fun evaluateJavascript(script:String, resultCallback:ValueCallback<String>?){
                commands.add(script)
            }
        }
        web.isFocusableInTouchMode=true
        a.web=web
        field("webAlive",true)
        val other=Button(a).apply{text="Background";isFocusableInTouchMode=true}
        val frame=FrameLayout(a).apply{addView(other,256,72);addView(web,-1,-1)}
        a.setContentView(frame)
        controller.visible().windowFocusChanged(true)
        val queue=org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun settle(){
            queue.idle()
            frame.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
            frame.layout(0,0,1920,1080)
            web.applyViewport()
        }
        settle()
        assertTrue("WebView bounds $web",web.isShown && web.width==1920 && web.height==1080)
        assertTrue("Android activity window",a.hasWindowFocus())
        assertTrue("Android decor window",a.window.decorView.hasWindowFocus())
        val bridge=a.Bridge()
        fun emit(code:Int, action:Int, repeat:Int=0){
            val t=android.os.SystemClock.uptimeMillis()
            assertTrue(a.dispatchKeyEvent(KeyEvent(t,t,action,code,repeat)))
        }
        val down=KeyEvent.ACTION_DOWN
        val up=KeyEvent.ACTION_UP
        val ok=KeyEvent.KEYCODE_DPAD_CENTER
        fun key(code:Int){emit(code,down);emit(code,up)}
        fun expect(name:String){
            assertEquals(listOf("window.onResumeRemote && window.onResumeRemote(41,\"$name\")"),commands)
            commands.clear()
        }
        fun ownsRemote(){
            // WebView.findFocus() also consults its missing rendering provider.
            // Check Android's focused child and both framework focus flags.
            assertSame(web,frame.focusedChild)
            assertTrue(web.isFocused)
            assertFalse(other.hasFocus())
        }
        try{
            assertTrue(other.requestFocus())
            assertSame(other,a.window.decorView.findFocus())
            bridge.resumeDialog("stale-page",41,true)
            assertTrue(commands.isEmpty())
            assertSame(other,a.window.decorView.findFocus())
            bridge.resumeDialog(token,41,true)
            settle()
            expect("focus")
            ownsRemote()
            emit(ok,up) // original card release
            assertTrue(commands.isEmpty())
            emit(ok,down)
            assertTrue(commands.isEmpty())
            emit(ok,up)
            expect("Enter")
            emit(ok,down);emit(ok,down,1);emit(ok,up)
            assertTrue(commands.isEmpty())
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            expect("ArrowRight")
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            expect("ArrowLeft")
            ownsRemote()
            bridge.resumeDialog(token,40,false) // stale close must not release this dialog
            controller.windowFocusChanged(false)
            controller.windowFocusChanged(true)
            expect("focus")
            ownsRemote()
            key(KeyEvent.KEYCODE_BACK)
            expect("Escape")
            bridge.resumeDialog(token,41,false)
            assertTrue(other.requestFocus())
            controller.windowFocusChanged(false)
            controller.windowFocusChanged(true)
            assertSame(other,a.window.decorView.findFocus())
            assertTrue(commands.isEmpty())
            println("RESUME Android TV WebView owns focus, matched OK, arrows, Back, regain, stale release and held key passed")
        }finally{
            field("webAlive",false)
            a.windowManager.removeViewImmediate(a.window.decorView)
            web.destroy()
        }
    }
}
