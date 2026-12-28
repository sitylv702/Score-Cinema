package com.niteowltv.player

import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.TextView
import androidx.core.graphics.PathParser

/** The entire skyline uses one photographic master; all crops retain square source pixels. */
internal class SkylineHeader(private val owner:View) {
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val brand=RectF();private val target=RectF()
    fun compact(c:Canvas,box:RectF,top:Float=117f,nav:Float=0f,brandWidth:Float=320f,guideArea:RectF?=null){
        ink.color=Signature.black;c.drawRect(box,ink)
        val h=box.height()*top/(top+nav)
        val size=box.width()*brandWidth/1536f
        brand.set(box.left+box.width()*.022f,box.top+h*.11f,box.left+size,box.top+h*.89f)
        DashboardArt.bitmap(owner,DashboardImage.OWL,size.toInt())?.let{
            ink.color=Color.WHITE
            aspectFit(c,it,brand,ink,target);ink.colorFilter=null
        }
    }
}
internal class SkylineView(c:Context,private val navHeight:Float=0f,private val brandWidth:Float=320f):View(c){
    private val skyline=SkylineHeader(this);private val box=RectF()
    init{importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    override fun onDraw(c:Canvas){box.set(0f,0f,width.toFloat(),height.toFloat());skyline.compact(c,box,nav=navHeight,brandWidth=brandWidth)}
}

internal val logoMatte=ColorMatrixColorFilter(floatArrayOf(
    1f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, .35f,4.5f,.08f,0f,-97f
))

internal fun TextView.skylineShadow() { setShadowLayer(2.5f*resources.displayMetrics.density,0f,resources.displayMetrics.density,0xff08040c.toInt()) }

/** Native paths and text stay sharp at the actual output resolution. Only remote focus brightens the outline. */
internal class SkylineButton(private val label:String, icon:String=label, private val fontScale:Float=.39f, private val navigationTab:Boolean=false):Drawable() {
    companion object {
        internal val paths=mapOf(
            "Search" to "M9.5,3 A6.5,6.5 0,1 0,9.5,16 A6.5,6.5 0,1 0,9.5,3 M14.5,14.5 L21,21",
            "Settings" to "M9,3 L10,1.8 L14,1.8 L15,4.5 L17,5.6 L19.5,5.4 L21.5,8.8 L20,11 L20,13 L21.5,15.2 L19.5,18.6 L17,18.4 L15,19.5 L14,22.2 L10,22.2 L9,19.5 L7,18.4 L4.5,18.6 L2.5,15.2 L4,13 L4,11 L2.5,8.8 L4.5,5.4 L7,5.6 L9,4.5 Z M15.6,12 A3.6,3.6 0,1 1,8.4,12 A3.6,3.6 0,1 1,15.6,12",
            "Exit" to "M12,2 L12,12 M6.2,5.8 A8.8,8.8 0,1 0,17.8,5.8",
            "Player" to "M3,4 H21 V20 H3 Z M10,8 L16,12 L10,16 Z",
            "Display" to "M2,4 H22 V18 H2 Z M9,21 H15 M12,18 V21",
            "Audio" to "M2,10 H6 L12,5 V19 L6,14 H2 Z M15,8 Q19,12 15,16 M18,5 Q25,12 18,19",
            "Parental Control" to "M5,10 H19 V21 H5 Z M8,10 V7 A4,4 0,0 1,16,7 V10 M12,14 V17",
            "Channel Options" to "M2,5 H9 M14,5 H22 M2,12 H14 M19,12 H22 M2,19 H5 M10,19 H22 M9,3 V7 H13 V3 Z M14,10 V14 H18 V10 Z M5,17 V21 H9 V17 Z",
            "App Update" to "M12,17 V3 M6,9 L12,3 L18,9 M3,16 V21 H21 V16",
            "Home" to "M2,11 L12,2 L22,11 M5,10 L5,21 L10,21 L10,15 L14,15 L14,21 L19,21 L19,10",
            "Live TV" to "M2,5 H22 V18 H2 Z M8,21 H16",
            "Sports" to "M21,12 A9,9 0,1 1,3,12 A9,9 0,1 1,21,12 M6,5 Q11,9 6,19 M18,5 Q13,9 18,19 M3,12 H21",
            "MultiView" to "M2,3 H10 V10 H2 Z M14,3 H22 V10 H14 Z M2,14 H10 V21 H2 Z M14,14 H22 V21 H14 Z",
            "Favorites" to "M12,2 L15.1,8.6 L22,9.5 L17,14.4 L18.3,21.5 L12,18 L5.7,21.5 L7,14.4 L2,9.5 L8.9,8.6 Z",
            "TV Guide" to "M2,4 H22 V20 H2 Z M8,4 V20 M2,9 H22 M2,15 H22 M15,9 V15",
            "Recent" to "M12,3 A9,9 0,1 1,3,12 A9,9 0,1 1,12,3 M12,6 V12 L17,15",
            "Playlists" to "M8,5 H22 M8,12 H22 M8,19 H22 M2,5 H3 M2,12 H3 M2,19 H3",
            "Refresh EPG" to "M20,8 A8.5,8.5 0,1 0,21,15 M20,3 V8 H15",
            "Clear Cache" to "M3,6 H21 M9,6 V3 H15 V6 M5,6 L6,21 H18 L19,6 M10,10 V17 M14,10 V17",
            "About" to "M12,2 A10,10 0,1 1,12,22 A10,10 0,1 1,12,2 M12,11 V17 M12,7 V7.4",
            "Calendar" to "M3,5 H21 V21 H3 Z M3,10 H21 M7,2 V7 M17,2 V7 M7,14 H10 M13,14 H16",
            "Back" to "M10,5 L3,12 L10,19 M3,12 H21",
            "Previous" to "M15,4 L7,12 L15,20",
            "Next" to "M9,4 L17,12 L9,20"
        ).mapValues{PathParser.createPathFromPathData(it.value)}
    }
    private val path=paths[icon]
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD);strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val rect=RectF()
    private var focused=false
    override fun isStateful()=true
    override fun onStateChange(state:IntArray):Boolean{
        val next=android.R.attr.state_focused in state && android.R.attr.state_window_focused in state
        if(next==focused)return false
        focused=next;invalidateSelf();return true
    }
    override fun draw(c:Canvas) {
        val w=bounds.width().toFloat();val h=bounds.height().toFloat()
        if(w<1 || h<1)return
        c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat())
        val line=if(focused)h*.067f else maxOf(1f,h*.022f)
        rect.set(line/2,line/2,w-line/2,h-line/2)
        ink.style=Paint.Style.FILL;ink.color=if(focused)Signature.raised else Signature.surface
        c.drawRoundRect(rect,h*.15f,h*.15f,ink)
        if(focused){
            ink.style=Paint.Style.STROKE;ink.strokeWidth=maxOf(2f,h*.038f);ink.color=Signature.gold
            c.drawRoundRect(rect,h*.15f,h*.15f,ink)
        }
        ink.style=Paint.Style.FILL;ink.color=Signature.white;ink.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        ink.textSize=h*minOf(.41f,fontScale)
        val glyph=if(path==null)0f else h*.48f
        val pad=if(glyph>0 && label.isNotBlank())h*.12f else 0f
        val total=(ink.measureText(label)+glyph+pad).coerceAtLeast(1f)
        val scale=minOf(1f,w*.90f/total)
        c.translate((w-total*scale)/2,h/2)
        c.scale(scale,scale)
        if(path!=null){
            c.save();c.translate(0f,-glyph/2);c.scale(glyph/24,glyph/24)
            ink.style=Paint.Style.STROKE;ink.strokeWidth=1.6f;ink.color=if(focused)Signature.gold else Signature.white
            c.drawPath(path,ink);c.restore()
        }
        ink.style=Paint.Style.FILL;ink.color=Signature.white
        c.drawText(label,glyph+pad,-(ink.ascent()+ink.descent())/2,ink)
        c.restore()
    }
    override fun setAlpha(alpha:Int) {}
    override fun setColorFilter(filter:ColorFilter?) {}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

internal class RecentSkyline(c:Context):android.widget.LinearLayout(c){
    private val skyline=SkylineHeader(this);private val frame=RectF()
    init{setWillNotDraw(false)}
    override fun onDraw(canvas:Canvas){
        frame.set(0f,0f,width.toFloat(),height.toFloat())
        skyline.compact(canvas,frame,brandWidth=340f)
    }
}
