package com.niteowltv.player

import android.content.Context
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import kotlin.math.roundToInt

internal class HomeDateBar(c:Context, private val choose:(Long,Boolean)->Unit):HorizontalScrollView(c) {
    private val strip=LinearLayout(c)
    private val upcoming=mutableListOf<View>()
    private val dates=LongArray(4)
    private val controls=mutableListOf<View>()
    private var day=ScheduleDates.today()
    private var anchor=day
    private var previousWidth=0
    private var previousHeight=0
    private var previousKey=""
    private var previousToday=Long.MIN_VALUE
    init {
        isHorizontalScrollBarEnabled=false
        isFocusable=false
        addView(strip)
        fun add(label:String,icon:String=label,description:String=label,fn:()->Unit):View {
            val button=View(context).apply {
                id=View.generateViewId();isFocusable=true;isClickable=true
                background=SkylineButton(label,icon,.46f);contentDescription=description
                setOnClickListener{fn()}
            }
            controls+=button
            strip.addView(button,LinearLayout.LayoutParams(1,-1))
            return button
        }
        add("","Previous","Previous date"){choose(ScheduleDates.dayAt(day,-1),true)}
        add("Today"){choose(ScheduleDates.today(),true)}
        repeat(dates.size){i->upcoming+=add("",""){choose(dates[i],false)}}
        add("","Next","Next date"){choose(ScheduleDates.dayAt(day,1),true)}
        add("","Calendar","Choose date on calendar"){ScheduleDates.pick(context,day){choose(it,true)}}
        controls.zipWithNext().forEach{(left,right)->left.nextFocusRightId=right.id;right.nextFocusLeftId=left.id}
        update(day,anchor)
    }
    fun update(selected:Long,start:Long,today:Long=ScheduleDates.today()) {
        if(selected==day && start==anchor && today==previousToday)return
        day=selected;anchor=start;previousToday=today
        val dayKey=ScheduleDates.key(day)
        val todayKey=ScheduleDates.key(today)
        val key="$dayKey/${ScheduleDates.key(anchor)}/$todayKey"
        if(key==previousKey)return
        previousKey=key
        var offset=0
        for((i,v) in upcoming.withIndex()) {
            var date=ScheduleDates.dayAt(anchor,++offset)
            if(ScheduleDates.key(date)==todayKey) date=ScheduleDates.dayAt(anchor,++offset)
            dates[i]=date
            v.background=SkylineButton(GameCalendar.format(date,"EEE d"),"",.46f)
            v.contentDescription=GameCalendar.format(date,"EEEE, MMMM d, yyyy")+
                if(ScheduleDates.key(date)==dayKey)", selected date" else ""
        }
        controls[1].contentDescription=if(dayKey==todayKey)"Today, selected date" else "Today"
    }
    fun lastControl():View=controls.last()
    fun focusIndex()=controls.indexOfFirst{it.hasFocus()}
    fun restore(index:Int){controls.getOrNull(index)?.requestFocus()}
    override fun onMeasure(w:Int,h:Int){
        val width=MeasureSpec.getSize(w);val height=MeasureSpec.getSize(h)
        if(width!=previousWidth || height!=previousHeight) {
            previousWidth=width;previousHeight=height
            val mobile=resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT
            val touch=if(mobile) (44*resources.displayMetrics.density).roundToInt() else 1
            val weights=floatArrayOf(.83f,1.48f,1.79f,1.79f,1.79f,1.79f,.83f,1.05f)
            val gap=(height*.12f).roundToInt()
            val unit=(width-gap*(weights.size-1)).toFloat()/weights.sum()
            controls.forEachIndexed{i,v->val p=v.layoutParams as LinearLayout.LayoutParams
                p.width=maxOf(touch,(unit*weights[i]).toInt());p.rightMargin=if(i==weights.lastIndex)0 else gap
            }
        }
        super.onMeasure(w,h)
    }
}
