package com.niteowltv.player

import android.graphics.Color
import android.graphics.drawable.StateListDrawable
import android.view.*
import android.widget.*

/** Overlaying the selector leaves video surface bounds unchanged. */
internal class MultiBoard(private val host:PlayerActivity):FrameLayout(host){
    val panes=mutableListOf<FrameLayout>()
    var expanded:Int?=null
        private set
    private var count=2
    var sideBySideInLandscape=false
    private val selector=LinearLayout(host).apply{
        orientation=LinearLayout.VERTICAL
        background=EliteMetal.smoked(host)
        val pad=host.dp(4);setPadding(pad,pad,pad,pad);visibility=View.GONE
    }
    private val buttons=mutableListOf<TextView>()
    val controlsVisible get()=selector.visibility==View.VISIBLE
    init{setBackgroundColor(Color.BLACK);addView(selector)}
    fun configure(layout:(Int)->Unit,save:()->Unit,load:()->Unit,limits:()->Unit,swap:()->Unit,close:()->Unit,scaling:()->Unit){
        val actions=MultiLayout.sizes.map{size->"$size screens" to {layout(size)}}+
            listOf("Save Layout" to save,"Load Layout" to load,"Swap Screens" to swap,"Video scaling" to scaling,"Limits" to limits,"Close" to close)
        val rows=if(host.portrait)listOf(4,3,3,3) else listOf(7,6)
        var offset=0
        for(length in rows){
            val row=LinearLayout(host);selector.addView(row,LinearLayout.LayoutParams(-1,0,1f))
            for((name,run) in actions.subList(offset,offset+length)){
                val label=if(name.endsWith(" screens"))name.substringBefore(" ") else name
                val b=TextView(host).apply{
                    id=View.generateViewId();contentDescription=name;text=label;gravity=Gravity.CENTER
                    setTextColor(Color.WHITE);textSize=if(host.portrait)12f else 14f
                    isFocusable=true;background=CommandFinish.focus(host)
                    setOnClickListener{run()}
                }
                row.addView(b,LinearLayout.LayoutParams(0,-1,1f).apply{setMargins(2,2,2,2)});buttons+=b
            }
            offset+=length
        }
        offset=0
        rows.forEachIndexed{r,len->
            for(c in 0 until len){
                val b=buttons[offset+c]
                b.nextFocusLeftId=buttons[offset+(c-1).coerceAtLeast(0)].id
                b.nextFocusRightId=buttons[offset+(c+1).coerceAtMost(len-1)].id
                b.nextFocusUpId=if(r==0)b.id else buttons[offset-rows[r-1]+c.coerceAtMost(rows[r-1]-1)].id
                b.nextFocusDownId=if(r==rows.lastIndex)b.id else buttons[offset+len+c.coerceAtMost(rows[r+1]-1)].id
            };offset+=len
        }
    }
    fun state(size:Int,full:Int?){
        count=size;expanded=full
        panes.forEachIndexed{i,v->
            val available=full==null || i==full
            v.isFocusable=available
            v.importantForAccessibility=if(available)View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        requestLayout()
    }
    fun showControls(show:Boolean){
        selector.visibility=if(show)View.VISIBLE else View.GONE
        if(show){selector.bringToFront();buttons.getOrNull(MultiLayout.sizes.indexOf(count))?.requestFocus()}
    }
    fun bottom(slot:Int)=slot in (count-MultiLayout.rows(count,width<height).last()) until count
    private var measuredWidthPx=-1
    private var measuredHeightPx=-1
    private var measuredCount=-1
    private var bounds=emptyList<MultiLayout.Cell>()
    private fun cells(w:Int,h:Int):List<MultiLayout.Cell>{
        if(w!=measuredWidthPx || h!=measuredHeightPx || measuredCount!=count){
            bounds=MultiLayout.cells(count,w,0,h,w<h,sideBySide=sideBySideInLandscape && w>=h)
            measuredWidthPx=w;measuredHeightPx=h;measuredCount=count
        }
        return bounds
    }
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs);setMeasuredDimension(w,h)
        fun exact(n:Int)=MeasureSpec.makeMeasureSpec(n,MeasureSpec.EXACTLY)
        cells(w,h).forEachIndexed{i,c->panes.getOrNull(i)?.measure(exact(if(i==expanded)w else c.right-c.left),exact(if(i==expanded)h else c.bottom-c.top))}
        selector.measure(exact(minOf((w*.96f).toInt(),host.dp(840))),exact(minOf(h/2,host.dp(if(host.portrait)172 else 94))))
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        cells(width,height).forEachIndexed{i,c->panes.getOrNull(i)?.let{pane->
            // Offscreen windows retain their SurfaceView across fullscreen cycling on older Shield firmware.
            when {
                i==expanded->pane.layout(0,0,width,height)
                expanded!=null->pane.layout(width+c.left,c.top,width+c.right,c.bottom)
                else->pane.layout(c.left,c.top,c.right,c.bottom)
            }
        }}
        val x=(width-selector.measuredWidth)/2;val y=height-host.dp(8)
        selector.layout(x,y-selector.measuredHeight,x+selector.measuredWidth,y)
    }
}
