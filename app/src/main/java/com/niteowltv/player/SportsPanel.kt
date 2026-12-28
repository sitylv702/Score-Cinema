package com.niteowltv.player

import android.app.Activity
import android.app.AlertDialog
import android.graphics.*
import android.util.TypedValue
import android.view.*
import android.widget.*

/** Same sports_frame crop, row metrics and selector on every sports destination. */
internal class SportsPanel(private val host:Activity,private val logos:LogoLoader,
    private val names:()->List<String>,private val count:(String)->Int?,private val active:()->String,
    private val select:(String)->Unit,private val search:(()->Unit)?=null):FrameLayout(host){
    private val src=Rect(8,198,385,843)
    private val brush=Paint(Paint.FILTER_BITMAP_FLAG)
    private val portrait get()=resources.configuration.orientation==1
    private fun dp(i:Int)=(i*resources.displayMetrics.density).toInt()
    private val icons=intArrayOf(R.drawable.sports_icon_0,R.drawable.sports_icon_1,R.drawable.sports_icon_2,R.drawable.sports_icon_3,
        R.drawable.sports_icon_4,R.drawable.sports_icon_5,R.drawable.sports_icon_6,R.drawable.sports_icon_7,R.drawable.sports_icon_8,
        R.drawable.sports_icon_9,R.drawable.sports_icon_10,R.drawable.sports_icon_11,R.drawable.sports_icon_12)
    private fun text(size:Int)=TextView(host).apply{
        setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL
        val m=resources.displayMetrics
        val scale=if(portrait)m.widthPixels/820f else minOf(m.widthPixels/1536f,m.heightPixels/864f)
        setTextSize(TypedValue.COMPLEX_UNIT_PX,(size*scale).coerceAtLeast(10f))
        setPadding(dp(3),0,dp(3),0)
    }
    private fun row()=LinearLayout(host).apply{
        gravity=Gravity.CENTER_VERTICAL
        minimumHeight=if(host.isHandheld())dp(48) else if(portrait)dp(38) else (resources.displayMetrics.heightPixels*.045f).toInt()
        setPadding(dp(5),0,dp(4),0)
        addView(ImageView(host).apply{scaleType=ImageView.ScaleType.FIT_CENTER},
            LinearLayout.LayoutParams(dp(if(portrait)26 else 35),minimumHeight.coerceAtMost(dp(28))))
        addView(text(23).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END},LinearLayout.LayoutParams(0,-2,1f))
        addView(text(22))
    }
    val list=ListView(host)
    private val find=View(host).apply{
        isFocusable=true;contentDescription="Search categories";background=SkylineButton("","Search")
        setOnClickListener{
            if(search!=null)search.invoke() else {
                val items=names()
                AlertDialog.Builder(host).setTitle("Sports categories").setItems(items.toTypedArray()){_,i->select(items[i])}.show()
            }
        }
    }
    init{
        setWillNotDraw(false)
        list.apply{
            adapter=LiveRows({names().size}){i,old->
                val item=old as? LinearLayout?:row()
                val key=names()[i]
                val icon=when(key){HIGHLIGHTS->R.drawable.sports_highlights_icon;FIGHT->icons[7]
                    else->icons.getOrNull(SportsCatalog.labels.indexOf(key))?:SportsMarks.forLeague(key)}
                logos.bind(item.getChildAt(0) as ImageView,"",icon)
                (item.getChildAt(1) as TextView).text=key.removePrefix("› ")
                (item.getChildAt(2) as TextView).text=when(key){
                    FIGHT,HIGHLIGHTS,SportsCatalog.DAY->"›"
                    else->count(key)?.let{String.format("%,d",it)}.orEmpty()
                }
                item.contentDescription=key
                item.setBackgroundColor(if(key==active())Signature.raised else Color.TRANSPARENT)
                item
            }
            isFocusable=true;divider=android.graphics.drawable.ColorDrawable(Signature.edge);dividerHeight=1
            useNavigationFocus();isVerticalScrollBarEnabled=false
            setOnItemClickListener{_,_,i,_->names().getOrNull(i)?.let(select)}
        }
        addView(find);addView(list)
    }
    override fun onDraw(c:Canvas){
        studioPanel(c,RectF(0f,0f,width.toFloat(),height.toFloat()),brush,"Sports")
    }
    private fun bounds(v:View,w:Int,h:Int):Rect{
        val r=if(v===list)Rect(24,272,369,795) else Rect(310,216,370,265)
        fun x(n:Int)=(n-src.left)*w/src.width()
        fun y(n:Int)=(n-src.top)*h/src.height()
        return Rect(x(r.left),y(r.top),x(r.right),y(r.bottom))
    }
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h)
        for(i in 0 until childCount){val v=getChildAt(i);val r=bounds(v,w,h)
            v.measure(MeasureSpec.makeMeasureSpec(r.width(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(r.height(),MeasureSpec.EXACTLY))}
    }
    override fun onLayout(ch:Boolean,l:Int,t:Int,r:Int,b:Int){for(i in 0 until childCount){
        val v=getChildAt(i);val q=bounds(v,width,height);v.layout(q.left,q.top,q.right,q.bottom)
    }}
    fun restore(index:Int,offset:Int){list.setSelectionFromTop(index.coerceAtLeast(0),offset)}
    fun anchor(key:String):Pair<Int,Int>{
        val index=names().indexOf(key)
        val child=list.getChildAt(index-list.firstVisiblePosition)?:return save()
        return index to child.top
    }
    fun save():Pair<Int,Int> {
        val i=list.selectedItemPosition.takeIf{it>=0}?:list.firstVisiblePosition
        return i to (list.getChildAt(i-list.firstVisiblePosition)?.top?:0)
    }
    companion object{
        fun region(w:Int,h:Int):Rect{
            if(w<h)return Rect(0,(h*.14f).toInt(),(w*.43f).toInt(),(h*.53f).toInt())
            val k=minOf(w/1536f,h/864f);val x=(w-1536*k)/2;val y=(h-864*k)/2
            return Rect((x+8*k).toInt(),(y+198*k).toInt(),(x+385*k).toInt(),(y+843*k).toInt())
        }
    }
}
