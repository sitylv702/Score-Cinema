package com.niteowltv.player

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.FrameLayout
import kotlin.math.roundToInt

internal class GameBoard(context:Context):FrameLayout(context){
    private var displayed:Bitmap?=null
    private val art get()=displayed?:DashboardArt.frame(this,R.drawable.game_frame)?.also{displayed=it}
    private val skyline=SkylineHeader(this)
    private val brush=Paint(Paint.FILTER_BITMAP_FLAG)
    private val blocks=listOf(Rect(0,0,1536,193),Rect(0,194,347,842),Rect(347,194,1536,278),Rect(347,278,957,842),Rect(957,278,1536,842))
    private val slots=mutableMapOf<View,Rect>()
    var expanded:View?=null
        set(value){field=value;requestLayout();invalidate()}
    init{setWillNotDraw(false);setBackgroundColor(Color.BLACK)}
    fun at(v:View,x:Int,y:Int,r:Int,b:Int){slots[v]=Rect(x,y,r,b);addView(v)}
    private fun target(i:Int,w:Int,h:Int):RectF{
        val src=blocks[i]
        if(w>=h){val k=minOf(w/1536f,h/864f);val x=(w-1536*k)/2;val y=(h-864*k)/2
            val left=if(i==2 || i==3)386 else src.left
            return RectF(x+left*k,y+src.top*k,x+src.right*k,y+src.bottom*k)}
        val a=w.toFloat();val b=h.toFloat()
        return when(i){0->RectF(0f,0f,a,b*.11f);1->RectF(0f,b*.19f,a*.32f,b*.56f);2->RectF(a*.43f,b*.14f,a,b*.21f)
            3->RectF(a*.43f,b*.21f,a,b*.53f);else->RectF(0f,b*.53f,a,b)}
    }
    private fun location(v:View,w:Int,h:Int):Rect{
        if(v is SportsPanel)return SportsPanel.region(w,h)
        if(expanded===v)return Rect(0,0,w,h)
        val src=slots.getValue(v);val i=blocks.indexOfFirst{it.contains(src.centerX(),src.centerY())};val block=blocks[i];val dst=target(i,w,h)
        fun x(n:Int)=(dst.left+(n-block.left)*dst.width()/block.width()).roundToInt()
        fun y(n:Int)=(dst.top+(n-block.top)*dst.height()/block.height()).roundToInt()
        return Rect(x(src.left),y(src.top),x(src.right),y(src.bottom))
    }
    override fun onMeasure(w:Int,h:Int){val a=MeasureSpec.getSize(w);val b=MeasureSpec.getSize(h);setMeasuredDimension(a,b)
        for(v in slots.keys){val r=location(v,a,b);v.measure(MeasureSpec.makeMeasureSpec(r.width().coerceAtLeast(1),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(r.height().coerceAtLeast(1),MeasureSpec.EXACTLY))}}
    override fun onLayout(change:Boolean,l:Int,t:Int,r:Int,b:Int){for(v in slots.keys){val q=location(v,width,height);v.layout(q.left,q.top,q.right,q.bottom)}}
    override fun onDraw(c:Canvas){if(expanded==null)blocks.forEachIndexed{i,r->if(i==1)return@forEachIndexed;val dst=target(i,width,height);if(i==0)skyline.compact(c,dst,115f,78f) else run { studioPanel(c,dst,brush)
        if(i==2){brush.color=Signature.white;brush.textSize=dst.height()*.31f;brush.isAntiAlias=true
            c.drawText("Game Day",dst.left+dst.width()*.025f,dst.centerY()+brush.textSize*.33f,brush)} }}}
}
