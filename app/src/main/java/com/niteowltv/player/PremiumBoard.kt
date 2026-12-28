package com.niteowltv.player

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.roundToInt

internal open class PremiumBoard(c:Context,private val tallHeight:Int):ScrollView(c){
    protected val sheet=FrameLayout(c)
    private val slots=linkedMapOf<View,Pair<Rect,Rect>>()
    private val fonts=mutableListOf<Pair<TextView,Int>>()
    protected var factor=1f
    init{background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xff230c2e.toInt(),0xff08050c.toInt(),0xff10081a.toInt(),0xff25102a.toInt()));isFillViewport=true;isVerticalScrollBarEnabled=false;addView(sheet)}
    protected fun put(view:View,wide:Rect,tall:Rect){slots[view]=wide to tall;sheet.addView(view)}
    protected fun r(x:Int,y:Int,w:Int,h:Int)=Rect(x,y,x+w,y+h)
    protected fun words(s:String,size:Int,bold:Boolean=false)=TextView(context).apply{
        text=s;gravity=Gravity.CENTER;setTextColor(Color.WHITE);includeFontPadding=false
        typeface=Typeface.create(if(bold)"sans-serif-condensed" else "sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        fonts+=this to size
    }
    protected fun art(id:Int,crop:Boolean=false)=ImageView(context).apply{setImageResource(id);scaleType=if(crop)ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER}
    protected fun edge(active:Boolean=false)=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xff23122c.toInt(),0xff08070c.toInt(),0xff160c21.toInt())).apply{
        cornerRadius=13*resources.displayMetrics.density
        setStroke((resources.displayMetrics.density*(if(active)4 else 2)).roundToInt().coerceAtLeast(1),if(active)0xffffd35d.toInt() else 0xffae8d4d.toInt())
    }
    protected fun control(v:View,label:String,fn:()->Unit){
        v.contentDescription=label;v.isFocusable=true;v.isClickable=true
        v.background=StateListDrawable().apply{addState(intArrayOf(android.R.attr.state_focused),edge(true));addState(intArrayOf(),edge())}
        v.clipToOutline=true;v.setOnClickListener{fn()}
    }
    protected fun column()=LinearLayout(context).apply{orientation=1;gravity=Gravity.CENTER}
    protected fun part(col:LinearLayout,view:View,weight:Float){col.addView(view,LinearLayout.LayoutParams(-1,0,weight))}
    protected open fun onBoardScaleChanged(){}
    private var previousWidth=-1
    private var previousHeight=-1
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs)
        if(w==previousWidth && h==previousHeight){super.onMeasure(ws,hs);return}
        previousWidth=w;previousHeight=h
        val tall=h>w;val sx=w/(if(tall)720f else 1536f);val sy=if(tall)sx else h/864f
        factor=minOf(sx,sy)
        for((v,rects) in slots){val b=if(tall)rects.second else rects.first
            val lp=v.layoutParams as FrameLayout.LayoutParams
            lp.leftMargin=(b.left*sx).roundToInt();lp.topMargin=(b.top*sy).roundToInt()
            lp.width=(b.width()*sx).roundToInt();lp.height=(b.height()*sy).roundToInt()
        }
        sheet.minimumHeight=if(tall)(tallHeight*sy).roundToInt() else h
        for((v,size) in fonts)v.setTextSize(TypedValue.COMPLEX_UNIT_PX,size*factor)
        onBoardScaleChanged()
        super.onMeasure(ws,hs)
    }
}
