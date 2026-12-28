package com.niteowltv.player

import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView

internal class GuideGridRow(private val guide:OfficialGuide):FrameLayout(guide.host){
    private val logo=ImageView(context).apply{scaleType=ImageView.ScaleType.FIT_CENTER}
    private val p=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)}
    private data class Label(val text:String,val width:Float,val size:Float)
    private val clipped=android.util.LruCache<Label,String>(24)
    lateinit var station:Station
    private val split get()=guide.split*width
    init{setWillNotDraw(false);addView(logo);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES}
    fun bind(s:Station){if(::station.isInitialized && station===s && logo.drawable!=null){invalidate();return};station=s;guide.host.logoLoader.bind(logo,s.logo,SportsMarks.forOptionalStation(s));contentDescription=s.name;invalidate()}
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=guide.rowHeight;setMeasuredDimension(w,h)
        logo.measure(MeasureSpec.makeMeasureSpec((w*guide.split*.21f).toInt(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((h*.82f).toInt(),MeasureSpec.EXACTLY))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){val x=(split*.18f).toInt();val y=(height-logo.measuredHeight)/2;logo.layout(x,y,x+logo.measuredWidth,y+logo.measuredHeight)}
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat();val x=split;val col=w-x
        val selected=station.key==guide.selected?.key && guide.grid.hasFocus() && guide.grid.hasWindowFocus() && !guide.grid.isInTouchMode
        val t=guide.instant;val start=guide.start;val span=guide.span
        val now=guide.wall;val shows=guide.listings(station.key)
        val stamp=guide.host.portrait
        fun box(l:Float,r:Float,fill:Int,edge:Int){
            if(r<=l)return
            p.style=Paint.Style.FILL;p.color=fill;c.drawRoundRect(l,1f,r-1,h-1,h*.12f,h*.12f,p)
            p.style=Paint.Style.STROKE;p.strokeWidth=if(edge==guide.gold)2.5f else 1f;p.color=edge
            c.drawRoundRect(l+1,1.5f,r-1,h-1.5f,h*.12f,h*.12f,p);p.style=Paint.Style.FILL
        }
        fun text(value:String,l:Float,r:Float,color:Int=Color.WHITE,number:Boolean=false){
            if(r-l<4)return
            val relative=when(guide.guideSize){"Large"->.31f;"Compact"->.28f;else->.265f}
            p.textSize=if(stamp)minOf(h*.44f,w*when(guide.guideSize){"Compact"->.024f;"Large"->.034f;else->.028f}) else h*relative
            if(number && p.measureText(value)>r-l)p.textSize*=((r-l)/p.measureText(value))
            val key=Label(value,r-l,p.textSize)
            val label=clipped.get(key)?:TextUtils.ellipsize(value,p,r-l,TextUtils.TruncateAt.END).toString().also{clipped.put(key,it)}
            p.color=color;c.drawText(label,l,(h-p.ascent()-p.descent())/2,p)
        }
        val neutral=EliteMetal.edge;val chosen=if(guide.grid.hasFocus() && guide.grid.hasWindowFocus() && !guide.grid.isInTouchMode)guide.gold else EliteMetal.edge
        box(0f,x-4,if(selected)EliteMetal.raised else EliteMetal.surface,if(selected && guide.channelFocus)chosen else if(selected)EliteMetal.edge else neutral)
        text(station.number,x*.017f,x*.178f,number=true)
        text(station.name,if(station.logo.isBlank() && station.sportsMark<=0)x*.19f else x*.405f,x*.91f)
        text(if(station.key in guide.stars)"★" else "☆",x*.913f,x-.5f,if(station.key in guide.stars)guide.gold else Color.LTGRAY)
        fun px(ms:Long)=x+((ms-start).toDouble()/span*col).toFloat()
        var cursor=start
        fun gap(end:Long){if(end<=cursor)return;box(px(cursor),px(end),EliteMetal.surface,if(selected && !guide.channelFocus && t in cursor until end)chosen else neutral);text("No listing",px(cursor)+4,px(end)-3,Color.LTGRAY);cursor=end}
        var i=GuideWindow.first(shows,start)
        while(i<shows.size){
            val e=shows[i++];if(e.start>=start+span)break
            val a=maxOf(cursor,e.start);val b=minOf(start+span,e.end);if(b<=a)continue
            gap(a)
            val active=now in e.start until e.end;val focused=selected && (!guide.channelFocus) && t in e.start until e.end
            box(px(a),px(b),when{focused->0xff3a3022.toInt();active->EliteMetal.raised;else->EliteMetal.surface},if(focused && !guide.channelFocus)chosen else neutral)
            if(active){
                p.color=EliteMetal.gold;p.strokeWidth=maxOf(1f,h*.025f)
                c.drawLine(px(a),h-3,px(now),h-3,p)
            }
            text(e.title,px(a)+5,px(b)-4);cursor=b
        }
        gap(start+span)
        guide.firstRowDrawn()
        if(now in start until start+span){p.color=EliteMetal.gold;p.strokeWidth=2.5f;c.drawLine(px(now),0f,px(now),h,p)}
    }
}
