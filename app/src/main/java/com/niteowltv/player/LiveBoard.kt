package com.niteowltv.player

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*

/** Native children and the four regions of the reference artwork use the same coordinate map. */
internal class LiveBoard(context:Context,private val sports:Boolean=false,private val favorites:Boolean=false):FrameLayout(context){
    private val skyline=SkylineHeader(this)
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val regions=if(favorites)listOf(Rect(0,0,1536,194),Rect(6,196,397,840),Rect(398,196,940,840),Rect(941,196,1536,840)) else if(sports)listOf(Rect(0,0,1536,194),Rect(8,198,385,843),Rect(386,198,916,843),Rect(919,198,1536,843)) else listOf(Rect(0,0,1536,194),Rect(8,198,400,843),Rect(402,198,916,843),Rect(920,198,1536,843))
    private val positions=mutableMapOf<View,Rect>()
    private val measured=mutableMapOf<View,Rect>()
    var video:View?=null
    var fullscreen=false
        set(value){field=value;requestLayout();invalidate()}
    init {setWillNotDraw(false);setBackgroundColor(Color.BLACK)}
    fun at(v:View,l:Int,t:Int,r:Int,b:Int){val rect=Rect(l,t,r,b)
        positions[v]=if(favorites)when(l to t){
            (312 to 216)->Rect(323,211,381,262)
            (648 to 216)->Rect(425,210,918,257)
            (23 to 290)->Rect(26,269,380,735)
            (417 to 290)->Rect(415,270,919,806)
            (944 to 222)->Rect(965,218,1035,253)
            (934 to 217)->Rect(953,208,1513,483)
            (948 to 582)->Rect(957,505,1072,551)
            (1042 to 578)->Rect(1074,505,1513,551)
            (1084 to 574)->Rect(1100,558,1507,611)
            (1084 to 639)->Rect(1100,624,1507,676)
            (1084 to 690)->Rect(1100,682,1507,735)
            (948 to 737)->Rect(1100,610,1507,619)
            (943 to 755)->Rect(958,746,1120,799)
            (1104 to 755)->Rect(1130,746,1268,799)
            (1268 to 755)->Rect(1277,746,1387,799)
            (1396 to 755)->Rect(1397,746,1510,799)
            else->rect
        } else if(sports)when(l to t){
            (312 to 216)->Rect(310, 216, 370, 265)
            (648 to 216)->Rect(712, 215, 888, 265)
            (23 to 290)->Rect(24, 272, 369, 795)
            (417 to 290)->Rect(401, 272, 899, 795)
            (934 to 217)->Rect(932, 211, 1514, 502)
            (948 to 582)->Rect(1436, 531, 1506, 568)
            (1042 to 578)->Rect(945, 528, 1433, 570)
            (948 to 661)->Rect(1084, 574, 1507, 737)
            (948 to 737)->Rect(1086, 623, 1500, 632)
            (943 to 755)->Rect(942, 748, 1102, 796)
            (1104 to 755)->Rect(1110, 748, 1255, 796)
            (1268 to 755)->Rect(1262, 748, 1374, 796)
            (1396 to 755)->Rect(1381, 748, 1508, 796)
            else->rect
        } else rect
        addView(v)}
    private fun dest(region:Rect,w:Int,h:Int):RectF{
        if(w>=h){
            val k=minOf(w/1536f,h/864f)
            val x=(w-1536*k)/2;val y=(h-864*k)/2
            return RectF(x+region.left*k,y+region.top*k,x+region.right*k,y+region.bottom*k)
        }
        return when(region){
            regions[0]->RectF(0f,0f,w.toFloat(),h*.14f)
            regions[1]->RectF(0f,h*.14f,w*.43f,h*.53f)
            regions[2]->RectF(w*.43f,h*.14f,w.toFloat(),h*.53f)
            else->RectF(0f,h*.53f,w.toFloat(),h.toFloat())
        }
    }
    private fun bounds(v:View,w:Int,h:Int):Rect {
        if(fullscreen && v===video)return Rect(0,0,w,h)
        val orig=positions.getValue(v);val region=regions.first{it.contains(orig.centerX(),orig.centerY())}
        val d=dest(region,w,h)
        fun x(value:Int)=(d.left+(value-region.left)*d.width()/region.width()).toInt()
        fun y(value:Int)=(d.top+(value-region.top)*d.height()/region.height()).toInt()
        return Rect(x(orig.left),y(orig.top),x(orig.right),y(orig.bottom))
    }
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h)
        for(i in 0 until childCount){val v=getChildAt(i);val rect=bounds(v,w,h);measured[v]=rect
            v.measure(MeasureSpec.makeMeasureSpec(rect.width().coerceAtLeast(1),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(rect.height().coerceAtLeast(1),MeasureSpec.EXACTLY))}
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        for(i in 0 until childCount){val v=getChildAt(i);val rect=measured.getValue(v);v.layout(rect.left,rect.top,rect.right,rect.bottom)}
    }
    override fun onDraw(c:Canvas){
        if(fullscreen)return
        c.drawColor(Signature.black)
        regions.forEachIndexed{i,region->
            val dst=dest(region,width,height)
            if(i==0)skyline.compact(c,dst,115f,79f)
            else if(!(i==1 && sports)){
                val name=when(i){
                    1->if(favorites)"My lists" else "Categories"
                    2->if(favorites)"" else if(sports)"Sports channels" else "Channels"
                    else->""
                }
                studioPanel(c,dst,paint,name)
                if(i==3 && (sports || favorites)){
                    paint.color=Signature.gray;paint.textSize=dst.width()*.031f
                    listOf("Now","Next","Later").forEachIndexed { j,title->
                        c.drawText(title,dst.left+dst.width()*.055f,dst.top+dst.height()*(.62f+j*.09f),paint)
                    }
                }
            }
        }
    }
}
internal fun studioPanel(c:Canvas,box:RectF,paint:Paint,label:String=""){
    val g=box.height()*.009f
    paint.isAntiAlias=true;paint.style=Paint.Style.FILL;paint.color=Signature.surface
    c.drawRoundRect(box.left+g,box.top+g,box.right-g,box.bottom-g,g*2,g*2,paint)
    if(label.isNotEmpty()){
        paint.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        paint.color=Signature.white;paint.textSize=minOf(box.width()*.064f,box.height()*.044f)
        c.drawText(label,box.left+box.width()*.06f,box.top+box.height()*.076f,paint)
    }
}
internal fun liveShape(color:Int,edge:Int,width:Int=2)=GradientDrawable().apply{
    setColor(color);cornerRadius=10f;setStroke(width,edge)
}
internal fun liveFocus()=StateListDrawable().apply{
    addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),liveShape((0x22d9b57f),EliteMetal.gold,3))
    addState(intArrayOf(android.R.attr.state_pressed),liveShape((0x44d9b57f),EliteMetal.gold))
    addState(intArrayOf(),liveShape(0,0,0))
}
internal fun PlayerActivity.liveText(text:String,size:Int)=TextView(this).apply{
    this.text=text;setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL
    val pixels=resources.displayMetrics
    val scale=if(portrait)pixels.widthPixels/820f else minOf(pixels.widthPixels/1536f,pixels.heightPixels/864f)
    setTextSize(TypedValue.COMPLEX_UNIT_PX,(size*scale).coerceAtLeast(10f))
    setPadding(dp(3),0,dp(3),0)
}
internal class LiveRows(private val size:()->Int,private val bind:(Int,View?)->View):BaseAdapter(){
    override fun getCount()=size()
    override fun getItem(position:Int)=position
    override fun getItemId(position:Int)=position.toLong()
    override fun getView(position:Int,old:View?,parent:android.view.ViewGroup)=bind(position,old)
}


// ListView propagates its own focus state to the selector for its current row.
internal fun ListView.useNavigationFocus(){
    setDrawSelectorOnTop(true)
    setSelector(StateListDrawable().apply{
        addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),
            liveShape((0x1445c8ff),Signature.gold,(resources.displayMetrics.density*2).toInt().coerceAtLeast(2)))
        addState(intArrayOf(),android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
    })
}
