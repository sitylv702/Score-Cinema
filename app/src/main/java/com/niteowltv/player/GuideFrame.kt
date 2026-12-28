package com.niteowltv.player

import android.graphics.*
import android.view.View
import android.widget.FrameLayout

/** Approved guide geometry with sharp native chrome and the original photographic skyline. */
internal class GuideFrame(val host:PlayerActivity):FrameLayout(host){
    private val skyline=SkylineHeader(this)
    private val trim=LinearGradient(0f,0f,1200f,0f,intArrayOf(
        Color.BLACK,0xff0e0d0c.toInt(),0xff383737.toInt(),0xff141311.toInt(),Color.BLACK),null,Shader.TileMode.CLAMP)
    private val landscapeSky=RectF(292f,0f,939f,110f)
    private val portraitSky=RectF(206f,0f,604f,122f)
    private val titleInk=Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply{
        color=EliteMetal.white;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    private val chromeInk=Paint(Paint.ANTI_ALIAS_FLAG)
    private val titleBox=RectF()
    private val previewBox=RectF(15f,113f,1522f,268f)
    private val bannerBox=RectF()
    val portraitMode get()=height>width
    private data class Box(val landscape:Rect,val portrait:Rect,val pixels:Rect=Rect())
    private val boxes=linkedMapOf<View,Box>()
    var listingHeight=0;private set
    var expanded:View?=null
        set(v){field=v;boxes.keys.forEach{it.visibility=if(v==null||it===v)View.VISIBLE else View.GONE};requestLayout();invalidate()}
    init{setWillNotDraw(false);setBackgroundColor(Color.BLACK)}
    fun put(v:View,r:Rect,m:Rect=r){boxes[v]=Box(r,m);addView(v)}
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h)
        val portrait=h>w
        val dw=if(portrait)800 else 1536;val dh=if(portrait)1400 else 865
        for((view,box) in boxes){
            if(view.visibility==View.GONE)continue
            val r=if(portrait)box.portrait else box.landscape
            val q=box.pixels
            if(expanded===view)q.set(0,0,w,h) else q.set(r.left*w/dw,r.top*h/dh,r.right*w/dw,r.bottom*h/dh)
            if(view is android.widget.ListView)listingHeight=q.height()
            view.measure(MeasureSpec.makeMeasureSpec(q.width(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(q.height(),MeasureSpec.EXACTLY))
        }
    }
    override fun onLayout(c:Boolean,l:Int,t:Int,r:Int,b:Int){
        for((view,box) in boxes)if(view.visibility!=View.GONE)box.pixels.let{view.layout(it.left,it.top,it.right,it.bottom)}
    }
    override fun onDraw(c:Canvas){
        if(expanded!=null)return
        c.save()
        val portrait=height>width
        val scaleX=width/(if(portrait)800f else 1536f)
        val scaleY=height/(if(portrait)1400f else 865f)
        // Fit the logo in physical pixels before scaling the guide's independent axes.
        bannerBox.set(0f,0f,width.toFloat(),(if(portrait)122f else 110f)*scaleY)
        if(portrait)skyline.compact(c,bannerBox,77f,45f,397f,portraitSky)
        else skyline.compact(c,bannerBox,110f,guideArea=landscapeSky)
        c.scale(scaleX,scaleY)
        if(portrait){
            titleBox.set(613f,7f,795f,64f)
        } else{
            titleBox.set(946f,10f,1227f,91f)
            chromeInk.style=Paint.Style.STROKE;chromeInk.strokeWidth=1.1f;chromeInk.color=EliteMetal.edge
            c.drawRoundRect(previewBox,7f,7f,chromeInk)
        }
        if(trim!=null){
            val end=if(portrait)800f else 1536f
            val y=if(portrait)76f else 108f
            chromeInk.style=Paint.Style.FILL;chromeInk.shader=trim
            c.drawRect(if(portrait)215f else 292f,0f,end,y,chromeInk)
            chromeInk.shader=null;chromeInk.color=HomeGold.edge
            c.drawRect(0f,y,end,y+1,chromeInk)
        }
        // Footer content belongs to real focusable controls, never pixels from a sample guide.
        chromeInk.style=Paint.Style.FILL;chromeInk.color=Signature.black
        val footerTop=if(portrait)1300f else 782f
        val footerWidth=if(portrait)800f else 1536f
        c.drawRect(0f,footerTop,footerWidth,if(portrait)1400f else 865f,chromeInk)
        chromeInk.style=Paint.Style.STROKE;chromeInk.strokeWidth=1f;chromeInk.color=EliteMetal.edge
        c.drawLine(0f,footerTop,footerWidth,footerTop,chromeInk)
        c.restore()
        // Convert the approved title box to pixels, then draw text without stretching its glyphs.
        titleBox.set(titleBox.left*scaleX,titleBox.top*scaleY,titleBox.right*scaleX,titleBox.bottom*scaleY)
        titleInk.textSize=titleBox.height()*.48f
        val title="TV GUIDE"
        val fit=minOf(1f,titleBox.width()/titleInk.measureText(title).coerceAtLeast(1f))
        titleInk.textSize*=fit
        c.drawText(title,titleBox.centerX()-titleInk.measureText(title)/2,
            titleBox.centerY()-(titleInk.ascent()+titleInk.descent())/2,titleInk)
    }
}
