package com.niteowltv.player

import android.app.*
import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*

internal object EliteGlass {
    fun panel(r:Float,fill:Int=0xe6101010.toInt(),edge:Int=0x629e8968):GradientDrawable {
        val base=if(Signature.reduced || fill==0)GradientDrawable().apply{setColor(fill)}
        else GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(
            Color.argb(Color.alpha(fill),37,36,34),fill,0xef080807.toInt()))
        base.cornerRadius=r
        if(edge!=0)base.setStroke(maxOf(1,(r/22).toInt()),edge)
        return base
    }
    fun control(c:Context,fill:Int,outline:Int,active:Int,r:Float=c.resources.displayMetrics.density*12):StateListDrawable{
        fun ring()=Signature.shape(active,Signature.gold,maxOf(2,(1.7f*c.resources.displayMetrics.density).toInt()),r)
        return StateListDrawable().apply{
            addState(intArrayOf(android.R.attr.state_window_focused,android.R.attr.state_focused),ring())
            addState(intArrayOf(android.R.attr.state_pressed),ring())
            addState(intArrayOf(),panel(r,fill,outline))
        }
    }
    fun button(v:View,name:String,click:()->Unit){
        v.id=View.generateViewId();v.isFocusable=true;v.contentDescription=name
        if(android.os.Build.VERSION.SDK_INT>=26)v.defaultFocusHighlightEnabled=false
        v.setOnClickListener{click()}
    }
}
internal object EliteDock {
    val destinations=listOf("Home" to "home","Live TV" to "live","Sports" to "sports",
        "MultiView Pro" to "multi","On Demand" to "demand",
        "Search" to "search","Settings" to "settings")
    fun build(a:Activity,metal:Boolean=false,choose:(String)->Unit):View {
        val m=a.resources.displayMetrics
        val mobile=a.isHandheld()
        val scale=if(mobile)m.density else minOf(m.widthPixels/960f,m.heightPixels/540f)
        fun px(x:Int)=(x*scale).toInt()
        val r=px(if(metal)4 else 32).toFloat()
        val row=LinearLayout(a).apply{
            gravity=Gravity.CENTER;setPadding(px(7),px(4),px(7),px(4))
            background=if(metal)CommandFinish.panel(scale,true) else EliteGlass.panel(r,0xea0d151e.toInt())
        }
        val buttons=destinations.map{(name,dest)->
            LinearLayout(a).apply{
                tag="dock-"+dest;orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER
                background=if(metal)CommandFinish.focus(a,true) else StateListDrawable().apply{
                    if(!mobile)addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),
                        Signature.shape(0x0cffffff,0xb9d8e8f3.toInt(),px(1).coerceAtLeast(1),r))
                    addState(intArrayOf(android.R.attr.state_pressed),Signature.shape(0x19ffffff,radius=r))
                    addState(intArrayOf(),ColorDrawable(Color.TRANSPARENT))
                }
                EliteGlass.button(this,name){choose(dest)}
                if(dest=="home")addView(Signature.platinum(a),px(if(mobile)40 else 36),px(if(mobile)21 else 18))
                else addView(Signature.icon(a,name),px(if(mobile)21 else 18),px(if(mobile)21 else 18))
                addView(TextView(a).apply{
                    text=name;setTextColor(Signature.white);setTextSize(0,scale*if(mobile)11 else 12)
                    gravity=Gravity.CENTER;maxLines=1;includeFontPadding=false
                },-1,px(18))
                val caption=getChildAt(1) as TextView
                val wide=caption.paint.measureText(name).toInt()+px(18)
                row.addView(this,maxOf(px(if(mobile && name.length<7)71 else 95),wide),px(if(mobile)50 else 42))
            }
        }
        buttons.forEachIndexed{i,b->b.nextFocusLeftId=buttons[(i-1).coerceAtLeast(0)].id
            b.nextFocusRightId=buttons[(i+1).coerceAtMost(buttons.lastIndex)].id}
        return if(mobile)object:HorizontalScrollView(a){
            init{isHorizontalScrollBarEnabled=false;isFocusable=false;addView(row)}
            private var step=0
            private var dragging=false
            private val settle=Runnable{
                if(!dragging && step>0 && !hasFocus())smoothScrollTo(((scrollX+step/2)/step)*step,0)
            }
            override fun onMeasure(w:Int,h:Int){
                val room=MeasureSpec.getSize(w)-row.paddingLeft-row.paddingRight
                if(room>0){
                    val count=(room/px(81)).coerceIn(1,buttons.size)
                    step=room/count
                    buttons.forEach{b->if(b.layoutParams.width!=step)b.layoutParams=b.layoutParams.apply{width=step}}
                }
                super.onMeasure(w,h)
            }
            override fun onTouchEvent(e:MotionEvent):Boolean{
                dragging=e.actionMasked!=MotionEvent.ACTION_UP && e.actionMasked!=MotionEvent.ACTION_CANCEL
                if(!dragging){removeCallbacks(settle);postDelayed(settle,150)}
                return super.onTouchEvent(e)
            }
            override fun onScrollChanged(l:Int,t:Int,oldl:Int,oldt:Int){
                super.onScrollChanged(l,t,oldl,oldt)
                if(!dragging && isInTouchMode){removeCallbacks(settle);postDelayed(settle,140)}
            }
            override fun onDetachedFromWindow(){removeCallbacks(settle);super.onDetachedFromWindow()}
        }else row
    }
    fun dialog(a:Activity,choose:(String)->Unit){
        val prior=a.currentFocus
        val d=Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar)
        val dock=build(a,metal=true){d.dismiss();choose(if(it=="sports")"elite-sports" else it)}
        d.setContentView(dock)
        if(a.isHandheld())MobileNavigation.safeArea(d.findViewById(android.R.id.content))
        d.setOnDismissListener{if(prior?.isAttachedToWindow==true && !prior.isInTouchMode)prior.requestFocus()}
        d.show()
        d.window?.apply{setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setLayout(if(a.isHandheld())-1 else -2,-2);setDimAmount(.25f)
            attributes=attributes.apply{y=(a.resources.displayMetrics.heightPixels*.035f).toInt()}}
        if(!a.isHandheld())dock.findViewWithTag<View>("dock-home").requestFocus()
    }
}

/** An opaque, cached panorama that never participates in playback. */
internal class Lounge(c:Context):View(c) {
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val source=Rect()
    private val area=Rect()
    override fun onDraw(canvas:Canvas) {
        if(Signature.reduced || width<1 || height<1)return
        val b=DashboardArt.frame(this,R.drawable.elite_lounge)?:return
        val k=maxOf(width.toFloat()/b.width,height.toFloat()/b.height)
        val cw=(width/k).toInt().coerceIn(1,b.width)
        val ch=(height/k).toInt().coerceIn(1,b.height)
        val left=((b.width-cw)*.73f).toInt()
        val top=((b.height-ch)*.53f).toInt()
        source.set(left,top,left+cw,top+ch);area.set(0,0,width,height)
        canvas.drawBitmap(b,source,area,brush)
    }
}
