package com.niteowltv.ondemand

import android.app.Activity
import android.graphics.*
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import com.niteowltv.player.Signature
import java.io.File
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Native rendering of the production controls against a synthetic blue gradient.
 * Uses no playback, account, decoder or network. Clicks end at the action callback.
 * Use the corresponding flavor, -Ddevice=mobile or -Ddevice=tv, and -Duhd=true for 4K.
 * The resource APK must contain the On Demand art/compact-owl.webp asset.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CinemaProTest {
    private val phone=System.getProperty("device")=="mobile"
    private val uhd=!phone && java.lang.Boolean.getBoolean("uhd")
    private val w=when{phone->2340;uhd->3840;else->1920}
    private val h=if(uhd)2160 else 1080
    private val dir=File(System.getenv("D")?:"build","render/cinema")
    private val keys=listOf("rewind","play","forward","audio","subtitles","episodes","next","sources","more")

    @Test fun episode()=exercise(true)
    @Test fun movie()=exercise(false)

    private fun exercise(series:Boolean){
        if(phone)RuntimeEnvironment.setQualifiers("w780dp-h360dp-land-xxhdpi")
        if(uhd)RuntimeEnvironment.setQualifiers("w960dp-h540dp-land-television-xxxhdpi")
        val host=Robolectric.buildActivity(Activity::class.java).create().start().resume()
        val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        try{
            val a=host.get()
            Signature.init(a)
            a.setTheme(Signature.theme)
            val root=FrameLayout(a).apply{isFocusableInTouchMode=true}
            val actions=mutableListOf<String>()
            val content=JSONObject().put("name","The Last Horizon")
            if(series)content.put("episodeSeason",1).put("episodeNumber",3)
                .put("episodeTitle","Before the Dawn").put("episodeLabel","S1 E3")
            val bar=CinemaPro(a,!phone,series){code->actions.add(code)}
            val menu=View(a).apply{visibility=View.GONE}
            root.addView(bar,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
            root.addView(menu)
            a.setContentView(root)
            bar.bind(content)
            bar.playing(true)
            bar.elapsed.text="24:55"
            bar.remaining.text="−28:48"
            bar.timeline.progress=4640
            host.visible()
            fun layout(){
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
                root.measure(exact(w),exact(h))
                root.layout(0,0,w,h)
                root.viewTreeObserver.dispatchOnPreDraw()
                root.jumpDrawablesToCurrentState()
            }
            fun bounds(child:View):Rect{
                val r=Rect(0,0,child.width,child.height)
                root.offsetDescendantRectToMyCoords(child,r)
                check(child.isShown && !r.isEmpty && Rect(0,0,w,h).contains(r)){"Control ${child.tag} outside display: $r"}
                return r
            }
            fun button(code:String)=requireNotNull(bar.findViewWithTag<View>("cinema-"+code)){code}
            val visible=if(series)keys else keys.filter{it!="next" && it!="episodes"}
            layout()
            if(!phone)check(bar.play.requestFocusFromTouch())
            layout()
            check(bar.width==w && bar.bottom==h && bar.top>0)
            check(bar.title.text.toString().uppercase()=="THE LAST HORIZON")
            if(series){
                val details=bar.subtitle.text.toString()
                check(details.contains("S1 E3") && details.contains("Before the Dawn")){details}
                check(bounds(bar.subtitle).top>=bounds(bar.title).bottom)
            }else for(code in listOf("episodes","next")){
                check(bar.findViewWithTag<View>("cinema-"+code)?.isShown!=true)
            }
            val logo=requireNotNull(bar.findViewWithTag<ImageView>("cinema-brand"))
            check(logo.drawable!=null && bounds(logo).right<=bounds(bar.title).left)
            check(bar.timeline.max==10000 && bar.timeline.progress==4640)
            val seek=bounds(bar.timeline)
            check(seek.top>=bounds(bar.title).bottom)
            val buttons=visible.map{bounds(button(it))}
            check(buttons.zipWithNext().all{(l,r)->l.right<=r.left})
            check(buttons.all{it.top>=seek.bottom && it.width()>0 && it.height()>0})
            check(actions.isEmpty())
            root.draw(Canvas(bitmap))
            val alphas=(bar.top until h).map{Color.alpha(bitmap.getPixel(1,it))}
            check(alphas.first()<35 && alphas.last()>150 && alphas.distinct().size>=32){"Missing edge-to-edge fade"}
            fun pixels(r:Rect,gold:Boolean):Int{
                val line=IntArray(r.width())
                var hits=0
                for(y in r.top until r.bottom){
                    bitmap.getPixels(line,0,line.size,r.left,y,line.size,1)
                    for(p in line){
                        val red=Color.red(p);val green=Color.green(p);val blue=Color.blue(p)
                        if(Color.alpha(p)>120 && if(gold)red>170 && green>115 && red-blue>40 && green-blue>14
                            else minOf(red,green,blue)>145 && maxOf(red,green,blue)-minOf(red,green,blue)<32)hits++
                    }
                }
                return hits
            }
            val mark=pixels(bounds(logo),false)
            val progress=pixels(seek,true)
            val ring=pixels(bounds(bar.play),true)
            check(mark>12 && progress>seek.width()/4){"Logo $mark, timeline $progress"}
            for((i,r) in buttons.withIndex()){
                check(pixels(r,false)>6){"No silver pixels in ${visible[i]}"}
            }
            if(!phone)check(bar.play.isFocused && ring>bounds(bar.play).height()){"No focused gold ring ($ring)"}
            // Composite behind the measured pixels solely to visualize overlay transparency.
            val background=Paint().apply{
                shader=LinearGradient(0f,0f,w.toFloat(),h.toFloat(),0xff0a1623.toInt(),0xff6991a6.toInt(),Shader.TileMode.CLAMP)
                xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
            }
            Canvas(bitmap).drawPaint(background)
            dir.mkdirs()
            val label=if(series)"episode" else "movie"
            val name=(if(phone)"mobile" else "tv")+"-${w}x${h}-$label"
            File(dir,"$name.png").outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
            if(!phone)navigate(root,bar,menu,visible)
            check(actions.isEmpty())
            for(code in visible){
                check(button(code).performClick() && actions.lastOrNull()==code){code}
            }
            check(actions==visible)
            bar.playing(false)
            bar.skip.text="Skip intro"
            bar.skip.visibility=View.VISIBLE
            layout()
            check(bar.skip.performClick() && actions.last()=="skip")
            // Use a constant neutral background to measure only the UI composition.
            // An open control gradient should darken it. Buffering must not reopen it.
            fun readBackground():Int{
                bitmap.eraseColor(Color.rgb(128,128,128))
                root.draw(Canvas(bitmap))
                return bitmap.getPixel(1,h-2)
            }
            val open=readBackground()
            check(Color.red(open)<65)
            bar.visibility=View.GONE
            bar.buffering(true,true)
            layout()
            val hidden=readBackground()
            check(hidden==Color.rgb(128,128,128)){"Hidden controls changed a pixel"}
            bar.buffering(false,false)
            check(bar.status.visibility==View.GONE && bar.visibility==View.GONE)
            check(readBackground()==hidden)
            val output=androidx.media3.ui.PlayerView(a)
            val surface=output.videoSurfaceView
            check(surface is android.view.SurfaceView)
            com.niteowltv.player.PictureOutput.guard(output)
            check(output.videoSurfaceView===surface && !output.defaultFocusHighlightEnabled && !surface.defaultFocusHighlightEnabled)
            check(output.alpha==1f && surface.alpha==1f)
            println("OUTPUT $name neutral=128 openRed="+Color.red(open)+" hiddenRed="+Color.red(hidden)+" native surface retained")
            println("CINEMA $name buttons=${visible.size} logoSilver=$mark timelineGold=$progress playGold=$ring gradientLevels=${alphas.distinct().size} actions=$actions")
        }finally{
            bitmap.recycle()
            host.pause().stop().destroy()
        }
    }

    // TvCinemaRemote exists only in the TV flavor. Invoke its production key handler on that build.
    private fun navigate(root:FrameLayout,bar:CinemaPro,menu:View,visible:List<String>){
        val type=Class.forName("com.niteowltv.ondemand.TvCinemaRemote")
        val remote=type.getDeclaredConstructor().apply{isAccessible=true}.newInstance()
        val handle=type.getDeclaredMethod("handle",KeyEvent::class.java,View::class.java,
            View::class.java,View::class.java,SeekBar::class.java).apply{isAccessible=true}
        fun press(key:Int,expected:View){
            for(action in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP)){
                handle.invoke(remote,KeyEvent(action,key),bar,menu,bar.play,bar.timeline)
            }
            check(expected.isFocused){"DPAD $key expected ${expected.tag}, got ${bar.findFocus()?.tag}"}
        }
        fun button(code:String)=requireNotNull(bar.findViewWithTag<View>("cinema-"+code))
        press(KeyEvent.KEYCODE_DPAD_LEFT,button("rewind"))
        for(code in visible.drop(1))press(KeyEvent.KEYCODE_DPAD_RIGHT,button(code))
        press(KeyEvent.KEYCODE_DPAD_UP,bar.timeline)
        press(KeyEvent.KEYCODE_DPAD_DOWN,button("more"))
        for(code in visible.reversed().drop(1))press(KeyEvent.KEYCODE_DPAD_LEFT,button(code))
        press(KeyEvent.KEYCODE_DPAD_RIGHT,bar.play)
        bar.visibility=View.GONE
        check(root.requestFocus())
        press(KeyEvent.KEYCODE_DPAD_CENTER,bar.play)
        check(bar.isShown)
    }
}
