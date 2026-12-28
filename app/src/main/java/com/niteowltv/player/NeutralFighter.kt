package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.Drawable
import kotlin.math.cos
import kotlin.math.sin

/** Purple/gold combat placeholder; it never represents a particular fighter. */
internal class NeutralFighter(private val boxing:Boolean=false,private val event:Boolean=false,private val eventLabel:String?=null):Drawable(){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas:Canvas){
        val r=RectF(bounds);val size=minOf(r.width(),r.height());if(size<=0)return
        val x=r.centerX();val y=r.centerY()
        paint.style=Paint.Style.FILL;paint.shader=LinearGradient(r.left,r.top,r.right,r.bottom,0xff10091d.toInt(),0xff342045.toInt(),Shader.TileMode.CLAMP)
        canvas.drawRect(r,paint);paint.shader=null
        paint.style=Paint.Style.STROKE;paint.strokeWidth=(size*.016f).coerceAtLeast(1f);paint.color=0xffa98651.toInt()
        if(boxing){
            val ring=RectF(x-size*.36f,y-size*.32f,x+size*.36f,y+size*.32f)
            canvas.drawRoundRect(ring,size*.04f,size*.04f,paint)
            for(i in 1..3){val rope=ring.top+ring.height()*i/4f;canvas.drawLine(ring.left,rope,ring.right,rope,paint)}
        }else{
            val oct=Path();for(i in 0..7){val a=Math.PI*(i/4.0+0.125);val px=x+(cos(a)*size*.39).toFloat();val py=y+(sin(a)*size*.39).toFloat();if(i==0)oct.moveTo(px,py) else oct.lineTo(px,py)};oct.close();canvas.drawPath(oct,paint)
        }
        paint.style=Paint.Style.FILL;paint.color=0xffad90bc.toInt()
        if(!event){canvas.drawCircle(x,y-size*.14f,size*.13f,paint);canvas.drawRoundRect(x-size*.25f,y+size*.02f,x+size*.25f,y+size*.27f,size*.13f,size*.13f,paint)}
        else {paint.textAlign=Paint.Align.CENTER;paint.typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD);paint.textSize=size*.11f;canvas.drawText(eventLabel ?: if(boxing)"BOXING" else "FIGHT NIGHT",x,y+paint.textSize*.33f,paint)}
    }
    override fun setAlpha(alpha:Int){paint.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){paint.colorFilter=filter}
    @Deprecated("Android Drawable API") override fun getOpacity()=PixelFormat.OPAQUE
}
