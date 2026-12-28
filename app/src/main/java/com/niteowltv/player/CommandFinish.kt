package com.niteowltv.player

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.*

/** Local chrome only. Does not change the screen theme, view bounds or focus policy. */
internal object CommandFinish {
    fun panel(scale:Float,dark:Boolean=false)=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        if(dark)intArrayOf(0xff191919.toInt(),0xff0b0b0b.toInt(),Color.BLACK,0xff0f0f0f.toInt())
        else intArrayOf(0xff292928.toInt(),0xff151515.toInt(),0xff0a0a0a.toInt(),0xff171716.toInt())).apply{
            cornerRadius=4*scale
            setStroke(scale.toInt().coerceAtLeast(1),if(dark)0xff60594e.toInt() else 0xff887355.toInt())
        }
    fun focus(c:Context,clear:Boolean=false):StateListDrawable{
        val s=c.resources.displayMetrics.density
        fun edge()=Signature.shape(0x22eec37f,HomeGold.champagne,(1.5f*s).toInt().coerceAtLeast(1),4*s)
        return StateListDrawable().apply{
            addState(intArrayOf(android.R.attr.state_focused),edge())
            addState(intArrayOf(android.R.attr.state_pressed),edge())
            addState(intArrayOf(android.R.attr.state_selected),edge())
            addState(intArrayOf(),if(clear)ColorDrawable(0) else panel(s))
        }
    }
    fun dialog(d:AlertDialog){

        d.window?.setBackgroundDrawable(panel(d.context.resources.displayMetrics.density,true))
        for(id in listOf(-1,-2,-3))d.getButton(id)?.apply{
            setTextColor(HomeGold.ivory);background=focus(context)
        }
    }
}

/** Banners with their own wordmark draw only the unlettered ribbon of the shared artwork. */
internal class CommandRibbon(c:Context):android.view.View(c){
    private val ink=android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val source=android.graphics.Rect()
    private val target=android.graphics.Rect()
    override fun onDraw(canvas:android.graphics.Canvas){
        val art=DashboardArt.stadium(this,1536)?:return
        val left=art.width*1056/1536
        val h=((art.width-left)*height/width.coerceAtLeast(1)).coerceIn(1,art.height*316/512)
        val top=(art.height-h)/2
        source.set(left,top,art.width,top+h)
        target.set(0,0,width,height)
        canvas.drawBitmap(art,source,target,ink)
    }
}
