package com.niteowltv.player

import android.graphics.*
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

/** Keep the same card views and scroll offset through score refreshes. */
internal class DayStrip(private val ui:SportsSkin,private val choose:(Match,Boolean)->Unit):
    ScrollView(ui.a){
    private val rail=ui.a.box()
    private val cells=linkedMapOf<String,Cell>()
    private val gap=ui.px(2)
    private var cellHeight=0
    private var count=6
    private var anchor=""
    private var lastRow=""
    private var playingId=""
    private var binding=false
    private var displayed=emptyList<HomeEvent>()
    val position=ui.line("",11.6f,true,false,Gravity.CENTER,ui.silver)
    val rule=object:View(context){
        val pen=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas:Canvas){
            val y=height/2f
            pen.color=0x809bb0bf.toInt();pen.strokeWidth=ui.scale
            canvas.drawLine(0f,y,width.toFloat(),y,pen)
            if(rail.height<=this@DayStrip.height)return
            val factor=width.toFloat()/rail.height
            pen.color=ui.silver;pen.strokeWidth=ui.scale*2.2f
            canvas.drawLine(this@DayStrip.scrollY*factor,y,(this@DayStrip.scrollY+this@DayStrip.height)*factor,y,pen)
        }
    }
    init{
        tag="day-rail";isFocusable=false;isVerticalScrollBarEnabled=false
        overScrollMode=OVER_SCROLL_NEVER
        addView(rail,-1,-2)
    }
    private inner class Cell(var game:Match){
        var index=0
        val view=FrameLayout(context)
        private val marker=View(context).apply{setBackgroundColor(HomeGold.champagne);visibility=View.INVISIBLE}
        private var description=""
        fun playback(on:Boolean){
            if(view.isActivated!=on){
                view.isActivated=on
                marker.visibility=if(on)View.VISIBLE else View.INVISIBLE
                score.setTextColor(if(on)HomeGold.champagne else ui.white)
            }
            val label=if(on)"Playing, $description" else description
            if(view.contentDescription!=label)view.contentDescription=label
        }
        private val first=ui.line("",12f,true)
        private val second=ui.line("",12f,true)
        private val score=ui.line("",18f,true)
        private val status=ui.line("",12.3f)
        private val l=ImageView(context)
        private val r=ImageView(context)
        init{with(ui){
            view.tag="day-card-"+game.id
            EliteGlass.button(view,game.id){choose(game,true)}
            view.background=dayPanel()
            val col=a.box()
            view.addView(col,-1,-1)
            col.setPadding(px(4),px(3),px(4),px(3))
            val line=a.box(false)
            l.scaleType=ImageView.ScaleType.FIT_CENTER;r.scaleType=ImageView.ScaleType.FIT_CENTER
            line.slot(l,1.2f);line.slot(first.fit(8f),1.03f);line.slot(score.fit(11f),2.25f)
            line.slot(second.fit(8f),1.03f);line.slot(r,1.2f)
            col.slot(line,1.65f)
            col.slot(status.fit(9f),1f)
            // A persistent inset stripe and gold score denote playback. Only focus has a ring.
            dayFocus(view)
            view.addView(marker,FrameLayout.LayoutParams(px(3),-1,Gravity.START).apply{
                marginStart=px(4);topMargin=px(7);bottomMargin=px(7)
            })
            view.setOnFocusChangeListener{v,on->
                if(on){
                    lastRow=game.id
                    if(!binding && !v.isInTouchMode)align(game.id)
                }
            }
        }}
        fun set(g:Match,station:String){
            if(l.drawable==null || game.first.logo!=g.first.logo)ui.a.logoLoader.bind(l,g.first.logo)
            if(r.drawable==null || game.second.logo!=g.second.logo)ui.a.logoLoader.bind(r,g.second.logo)
            game=g
            // Always keep the latest verified match for clicks, even when the text did not change.
            fun TextView.update(value:String){if(!value.contentEquals(text))text=value}
            first.update(g.first.dayShort());second.update(g.second.dayShort())
            val pre=g.state=="pre" || g.state=="delayed" && g.first.score.isEmpty()
            score.update(if(pre)"VS" else if(g.first.score.isEmpty() || g.second.score.isEmpty())"—" else g.first.score+" – "+g.second.score)
            val network=station.ifBlank{g.networks.joinToString(" · ")}
            val clock=if(g.state=="in")g.context?.displayClock.orEmpty() else ""
            val statusText=g.dayStatus()
            val situation=if(g.state=="in")g.context?.situation.orEmpty() else ""
            val summary=when{
                g.state=="delayed"->g.detail.ifBlank{"Delayed"}
                g.state=="unconfirmed"->g.detail.ifBlank{"Awaiting update"}
                pre && g.dateOnly->"Time TBA"
                pre->GameCalendar.format(g.start,"h:mm a z")
                g.state=="post"->GameFinish.label(g).uppercase(java.util.Locale.US)
                clock.isBlank() || clock in statusText->statusText
                else->"$statusText  ·  $clock"
            }
            status.update(if(situation.isBlank() || situation in summary)summary else "$summary  ·  $situation")
            description=listOf(g.league,if(g.state=="pre")"Upcoming" else if(g.state=="in")"Live" else "",g.first.name,if(pre)"vs" else g.first.score,g.second.name,if(pre)"" else g.second.score,if(g.state=="post")GameFinish.label(g) else status.text,network).joinToString(" ")
            playback(g.id==playingId)
        }
    }
    fun selected(id:String){anchor=id}
    fun playing(id:String){
        if(id==playingId)return
        cells[playingId]?.playback(false)
        playingId=id
        cells[id]?.playback(true)
    }
    fun returnRow()=card(lastRow)?:card(anchor)?:cells.values.firstOrNull()?.view
    fun focusedGame()=cells[lastRow]?.takeIf{it.view.isFocused}?.game
    fun restoreRow():Boolean{
        val row=returnRow()?:return false
        return row.requestFocus()
    }
    fun browse(direction:Int):Boolean{
        // Focus and provider responses can arrive in the same frame. Navigate
        // by the bound position rather than walking every view on each repeat.
        val current=cells[lastRow]?.takeIf{it.view.hasFocus()}?:return false
        if(current.index==0 && direction<0)return false
        val next=displayed.getOrNull(current.index+direction)?:return true
        val target=cells[next.id]?:return false
        // Only a successful directional move requests a preview. Rebinding scores,
        // returning from video and restoring a dialog all request focus too.
        if(target.view.requestFocus())choose(target.game,false)
        return true
    }
    fun card(id:String)=cells[id]?.view
    fun align(id:String){
        val v=card(id)?:return
        when{
            v.top<scrollY->scrollTo(0,v.top)
            v.bottom>scrollY+height->scrollTo(0,v.bottom-height)
        }
    }
    fun bind(rows:List<HomeEvent>,up:View,down:View){
        if(displayed==rows){
            cells.values.forEach{it.view.nextFocusLeftId=up.id}
            cells.values.firstOrNull()?.view?.nextFocusUpId=down.id
            return
        }
        displayed=rows
        binding=true
        val held=cells.values.firstOrNull{it.view.hasFocus()}?.game?.id
        val priorY=scrollY
        val keys=rows.map{it.id}
        if(lastRow !in keys)lastRow=""
        val diff=keys!=cells.keys.toList()
        if(diff){
            val old=cells.toMap()
            cells.clear();rail.removeAllViews()
            for((idx,e) in rows.withIndex()){
                val cell=old[e.id]?:Cell(requireNotNull(e.game))
                rail.addView(cell.view,LinearLayout.LayoutParams(-1,cellHeight).apply{topMargin=if(idx==0)0 else gap})
                cells[e.id]=cell
            }
        }
        val list=cells.values.toList()
        for((i,e) in rows.withIndex()){
            val cell=list[i];cell.index=i;cell.set(requireNotNull(e.game),e.network)
            cell.view.apply{
                nextFocusUpId=if(i==0)down.id else list[i-1].view.id
                nextFocusDownId=list[(i+1).coerceAtMost(list.lastIndex)].view.id
                nextFocusLeftId=up.id;nextFocusRightId=id
            }
        }
        if(diff && held!=null && rows.isNotEmpty()){
            val restore=card(held)?:card(anchor)?:list.first().view
            restore.requestFocus()
            post{if(restore.hasFocus()){scrollTo(0,priorY);align(restore.tag.toString().removePrefix("day-card-"))}}
        }
        binding=false;indicate()
    }
    override fun onMeasure(w:Int,h:Int){
        val area=MeasureSpec.getSize(h)
        count=(area/ui.px(if(ui.phone)44 else 54)).coerceIn(1,6)
        cellHeight=((area-(count-1)*gap)/count).coerceAtLeast(1)
        for(cell in cells.values)cell.view.layoutParams.height=cellHeight
        super.onMeasure(w,h)
    }
    private fun indicate(){
        val leading=1+(scrollY.toFloat()/(cellHeight+gap).coerceAtLeast(1)).roundToInt()
        val size=cells.size
        val text=if(size>count)"$leading–"+minOf(size,leading+count-1)+"  /  $size" else ""
        if(position.text!=text)position.text=text
        rule.invalidate()
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){super.onLayout(changed,l,t,r,b);indicate()}
    override fun onScrollChanged(l:Int,t:Int,oldl:Int,oldt:Int){super.onScrollChanged(l,t,oldl,oldt);indicate()}
}
