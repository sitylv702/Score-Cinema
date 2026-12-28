package com.niteowltv.player

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.*
import android.os.Build
import android.view.*
import android.widget.*
import androidx.core.graphics.PathParser

/** Single application palette. Upgrade only display keys. The player and profile stores stay intact. */
object Signature {
    const val black=0xff000000.toInt()
    const val surface=0xff111110.toInt()
    const val raised=0xff292724.toInt()
    const val gold=0xffd9b57f.toInt()
    const val white=0xfff3f2ee.toInt()
    const val gray=0xffc0bdb7.toInt()
    const val edge=0xff76654c.toInt()
    const val live=0xff72d8a2.toInt()
    val theme get()=R.style.EliteApp
    @Volatile var reduced=false
        private set
    private var loaded=false
    private fun prefs(c:Context)=c.getSharedPreferences("interface-style",0)
    @Synchronized fun init(c:Context) {
        if(loaded)return
        val p=prefs(c)
        reduced=p.getBoolean("reduced-effects",p.getBoolean("elite-reduced",false))
        if(!p.contains("reduced-effects") || p.contains("elite") || p.contains("signature") || p.contains("pending")){
            p.edit().putBoolean("reduced-effects",reduced).remove("elite-reduced")
                .remove("signature").remove("elite").remove("pending").apply()
        }
        loaded=true
    }
    fun toggleEffects(c:Context){
        reduced=!reduced
        prefs(c).edit().putBoolean("reduced-effects",reduced).apply()
    }
    fun shape(fill:Int,line:Int=0,stroke:Int=1,radius:Float=12f)=GradientDrawable().apply{
        cornerRadius=radius;setColor(fill);if(line!=0)setStroke(stroke.coerceAtLeast(1),line)
    }
    fun focus(c:Context,fill:Int=surface,outline:Int=edge,active:Int=raised):StateListDrawable{
        return EliteGlass.control(c,fill,outline,active)
    }
    internal val icons by lazy { SkylineButton.paths+mapOf(
        "Favorite star" to "M12 2L15 8L22 9L17 14L18 21L12 18L6 21L7 14L2 9L9 8Z",
        "Notifications" to "M4 18H20L18 15V10Q18 4 12 4Q6 4 6 10V15Z M10 21H14 M12 2V4",
        "Home" to "M2 11L12 3L22 11 M5 9V21H10V14H14V21H19V9",
        "Menu" to "M3 6H21 M3 12H18 M3 18H21",
        "Live TV" to "M4 4H20Q22 4 22 6V16Q22 18 20 18H4Q2 18 2 16V6Q2 4 4 4Z M8 21H16 M8 8Q5 11 8 14 M16 8Q19 11 16 14 M12 10.8V11.2",
        "On Demand" to "M3 5H21V19H3Z M10 9L15 12L10 15Z",
        "Sports" to "M6 3H18V8Q18 15 12 16Q6 15 6 8Z M6 5H2Q2 12 7 12 M18 5H22Q22 12 17 12 M12 16V21 M7 21H17",
        "MultiView Pro" to "M2 4H13V14H2Z M16 4H22V10H16Z M16 13H22V20H16Z M2 17H13V20H2Z",
        "Reduce effects" to "M12 2A10 10 0 1 0 12 22A10 10 0 1 0 12 2 M12 2V22 M16 7V17 M19 10V14"
    ).mapValues{PathParser.createPathFromPathData(it.value)} }
    internal fun icon(c:Context,name:String,tint:Int=white)=object:View(c){
        val brush=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=tint;style=Paint.Style.STROKE;strokeWidth=1.65f;strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND}
        val path=icons[name]
        override fun onDraw(canvas:Canvas){
            val size=minOf(width,height)*.86f;val line=path?:return
            canvas.save();canvas.translate((width-size)/2,(height-size)/2);canvas.scale(size/24,size/24)
            canvas.drawPath(line,brush);canvas.restore()
        }
    }
    // Decorative only. No independent touch, focus or accessibility target.
    internal fun platinum(c:Context,resource:Int=R.drawable.quick_brand)=ImageView(c).apply{
        tag="platinum-mark"
        scaleType=ImageView.ScaleType.FIT_CENTER
        setImageResource(resource)
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable=false;isClickable=false
    }
    internal fun menu(a:Activity,choose:(String)->Unit){
        EliteDock.dialog(a,choose)
    }
}


internal class PaneOutline(private val focused:Boolean,private val audible:Boolean,private val density:Float):Drawable(){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(c:Canvas){
        val w=bounds.width().toFloat();val h=bounds.height().toFloat()
        val stroke=if(focused)maxOf(2f,1.7f*density) else 1f
        paint.style=Paint.Style.STROKE;paint.strokeWidth=stroke
        paint.color=if(focused)EliteMetal.gold else EliteMetal.edge
        c.drawRect(stroke/2,stroke/2,w-stroke/2,h-stroke/2,paint)
        if(audible){
            val r=minOf(12*density,w*.09f,h*.125f)
            paint.style=Paint.Style.FILL;paint.color=0xcc08090b.toInt();c.drawCircle(r*1.5f,r*1.5f,r,paint)
            paint.style=Paint.Style.STROKE;paint.color=Signature.white;paint.strokeWidth=2f
            c.save();c.translate(r*.86f,r*.86f);c.scale(r/19,r/19);Signature.icons["Audio"]?.let{c.drawPath(it,paint)};c.restore()
        }
    }
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){}
    override fun getOpacity()=PixelFormat.TRANSLUCENT
}
