package com.niteowltv.player

import android.content.Context
import android.graphics.drawable.*
import android.view.Gravity
import android.widget.FrameLayout

/** Opt-in finishes for the remaining Elite pages and the two playback surfaces. */
object EliteMetal {
    val gold get()=HomeGold.champagne
    val white get()=HomeGold.ivory
    val gray get()=0xffc0bdb7.toInt()
    val edge get()=0xff76654c.toInt()
    val raised get()=0xff292724.toInt()
    val surface get()=0xff111110.toInt()

    fun control(c:Context)=CommandFinish.focus(c)

    // The second layer is inset, leaving a thin brushed rim and a champagne glint.
    fun smoked(c:Context):LayerDrawable {
        val d=c.resources.displayMetrics.density
        val line=d.toInt().coerceAtLeast(1)
        val frame=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(
            0xff776852.toInt(),0xffcfc9bb.toInt(),0xff4b443d.toInt(),HomeGold.champagne,0xff504b45.toInt()
        )).apply {cornerRadius=5*d}
        val glass=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
            0xff353430.toInt(),0xff1b1b1a.toInt(),0xff090909.toInt(),0xff161513.toInt()
        )).apply {cornerRadius=4*d}
        return LayerDrawable(arrayOf(frame,glass)).apply {
            setLayerInset(1,line,line,line,line)
            alpha=239
        }
    }
    internal fun notice(w:Int,h:Int,mobile:Boolean):FrameLayout.LayoutParams {
        val portrait=h>w
        // Increase each dimension by 20%. Portrait already reaches both safe margins.
        val width=(w*when {portrait->.94f;mobile->.708f;else->.42f}).toInt()
        val height=(h*when {portrait->.1536f;mobile->.252f;else->.18f}).toInt()
        return FrameLayout.LayoutParams(width,height,Gravity.BOTTOM or Gravity.LEFT).apply{
            leftMargin=(w*if(portrait).03f else .018f).toInt()
            bottomMargin=(h*.038f).toInt()
        }
    }
}
