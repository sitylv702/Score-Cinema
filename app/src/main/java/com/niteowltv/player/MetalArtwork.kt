package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.Drawable
import android.widget.TextView

/** Both border states use the same geometry, so moving focus never forces layout. */
internal class MetalBorder:Drawable(){
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val r=RectF()
    private var focused=false
    private var edge:Shader?=null
    private var highlight:Shader?=null
    override fun isStateful()=true
    override fun onStateChange(state:IntArray):Boolean{
        val on=android.R.attr.state_window_focused in state && android.R.attr.state_focused in state
        if(on==focused)return false
        focused=on;invalidateSelf();return true
    }
    override fun onBoundsChange(bounds:Rect){
        val a=bounds.top.toFloat();val b=bounds.bottom.toFloat().coerceAtLeast(a+1)
        edge=LinearGradient(0f,a,0f,b,intArrayOf(0xfff2d790.toInt(),0xffae813c.toInt(),0xff92703e.toInt(),0xffd4ac5b.toInt()),null,Shader.TileMode.CLAMP)
        highlight=LinearGradient(0f,a,0f,b,0xfffff1ae.toInt(),0xffffc249.toInt(),Shader.TileMode.CLAMP)
    }
    override fun draw(c:Canvas){
        if(bounds.isEmpty)return
        val base=(bounds.width()*.0058f).coerceAtLeast(1.4f)
        val stroke=if(focused)base*2.1f else base
        r.set(bounds);r.inset(stroke/2,stroke/2)
        val radius=minOf(bounds.height()*.12f,bounds.width()*.043f)
        ink.style=Paint.Style.FILL;ink.shader=null;ink.color=0xff0a0610.toInt();c.drawRoundRect(r,radius,radius,ink)
        ink.style=Paint.Style.STROKE;ink.strokeWidth=stroke;ink.color=Color.WHITE;ink.shader=if(focused)highlight else edge
        c.drawRoundRect(r,radius,radius,ink);ink.shader=null
    }
    override fun setAlpha(alpha:Int){}
    override fun setColorFilter(filter:ColorFilter?){}
    @Deprecated("Deprecated in Android") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
internal fun TextView.metallic(gold:Boolean,italic:Boolean=false){
    typeface=Typeface.create(if(italic)"sans-serif-black" else "sans-serif-condensed",if(italic)Typeface.BOLD_ITALIC else Typeface.BOLD)
    val colors=if(gold) intArrayOf(-1,0xffffe48c.toInt(),0xffffca4f.toInt(),0xffc18a2d.toInt()) else
        intArrayOf(-1,0xffeeeeff.toInt(),0xffc6c4d2.toInt(),0xfff4f1ff.toInt())
    var previousHeight=-1
    var previousSize=-1f
    addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->
        if(paint.shader==null || previousHeight!=height || previousSize!=textSize){
            previousHeight=height;previousSize=textSize
            val top=(height-textSize)/2;paint.shader=LinearGradient(0f,top,0f,top+textSize.coerceAtLeast(1f),colors,null,Shader.TileMode.CLAMP)
        }
    }
}
