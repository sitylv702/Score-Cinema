package com.niteowltv.player

import android.graphics.Canvas
import android.graphics.Paint
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Job

internal data class RailItem(val id:String,val title:String,val detail:String,
    val live:Boolean=false,val logos:List<String> = emptyList(),val art:List<String> = emptyList(),val progress:Float=0f,
    val league:String="",val event:HomeEvent?=null,val click:()->Unit){
    fun same(o:RailItem)=league==o.league && event?.score==o.event?.score && title==o.title && detail==o.detail && live==o.live && logos==o.logos && art==o.art && progress==o.progress
}

/** Virtualized, fixed-width cells. Each viewer and league remembers an independent leading item. */
internal class EliteRail(private val home:EliteHome,private val sport:Boolean):LinearLayout(home.host){
    data class Anchor(val key:String,val index:Int,val offset:Int)
    private val positions=linkedMapOf<String,Anchor>()
    private val layout=LinearLayoutManager(context,RecyclerView.HORIZONTAL,false)
    private var data=emptyList<RailItem>()
    private var channel=""
    private fun px(n:Int)=home.px(n)
    private val track=object:View(context){
        val brush=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c:Canvas){
            val range=list.computeHorizontalScrollRange()
            val extent=list.computeHorizontalScrollExtent()
            if(extent<=0 || range<=extent)return
            val x=list.computeHorizontalScrollOffset().coerceIn(0,range-extent)
            val h=height.toFloat()
            brush.color=0x55413b34;c.drawRoundRect(0f,0f,width.toFloat(),h,h,h,brush)
            val span=(width.toFloat()*extent/range).coerceAtLeast(1f)
            val start=(width-span)*x/(range-extent)
            brush.color=0xff99866c.toInt();c.drawRoundRect(start,0f,start+span,h,h,h,brush)
        }
    }
    val list:RecyclerView=RecyclerView(context)
    private val labels=hashMapOf<String,Long>()
    private var next=0L
    private val binder=object:RecyclerView.Adapter<Cell>(){
        init{setHasStableIds(true)}
        override fun getItemId(position:Int)=labels.getOrPut(data[position].id){++next}
        override fun getItemCount()=data.size
        override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Cell(FrameLayout(context))
        override fun onBindViewHolder(holder:Cell,position:Int)=holder.bind(data[position])
        override fun onViewRecycled(holder:Cell){holder.clear()}
    }
    init{
        orientation=VERTICAL
        list.apply{
            tag=if(sport)"sports-rail" else "watch-rail"
            layoutManager=layout;adapter=binder;itemAnimator=null;isFocusable=false
            isHorizontalScrollBarEnabled=false;overScrollMode=View.OVER_SCROLL_NEVER
            addOnScrollListener(object:RecyclerView.OnScrollListener(){
                override fun onScrolled(v:RecyclerView,dx:Int,dy:Int){track.invalidate()}
            })
        }
        addView(list,LayoutParams(-1,0,1f))
        addView(track,LayoutParams(-1,px(2)).apply{topMargin=px(3)})
    }
    private val itemWidth get()=if(sport)home.cellWidth() else home.cinemaWidth
    private inner class Cell(val box:FrameLayout):RecyclerView.ViewHolder(box){
        private val picture=ImageView(context).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
        private val emblem=ImageView(context)
        private val league=home.line("",11,true,HomeGold.ivory)
        private val status=home.line("",if(home.mobile)12 else 11,true,HomeGold.champagne)
        private val title=home.line("",if(sport)14 else 16,true,HomeGold.ivory,2)
        private val detail=home.line("",if(home.mobile)12 else 11,false,HomeGold.ivory)
        private val teams=home.row()
        private val first=ImageView(context)
        private val second=ImageView(context)
        private val labels=List(2){home.line("",12,true,HomeGold.ivory)}
        private val scores=List(2){home.line("",19,true,HomeGold.ivory)}
        private val middle=home.line("",12,true,HomeGold.champagne)
        private val progress=ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply{
            max=1000
            if(android.os.Build.VERSION.SDK_INT>=29)minHeight=0
            val bg=android.graphics.drawable.ColorDrawable(0x91a9a9a9.toInt())
            val fill=android.graphics.drawable.ClipDrawable(android.graphics.drawable.ColorDrawable(HomeGold.champagne),
                Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL)
            progressDrawable=android.graphics.drawable.LayerDrawable(arrayOf(bg,fill)).apply{
                setId(0,android.R.id.background);setId(1,android.R.id.progress)
            }
            progressTintList=android.content.res.ColorStateList.valueOf(HomeGold.champagne)
        }
        private var request:Job?=null
        init{
            box.layoutParams=RecyclerView.LayoutParams(itemWidth,if(sport)-1 else home.cinemaHeight).apply{marginEnd=home.cardGap}
            HomeGold.decorate(home,box,if(sport)HomeGold.edge else 0xff685f52.toInt())
            if(sport){
                val column=home.stack().apply{setPadding(px(6),px(3),px(6),px(3))}
                val header=home.row().apply{
                    addView(emblem,px(16),px(16))
                    addView(league,LinearLayout.LayoutParams(-2,-1).apply{marginStart=px(3)})
                    league.maxWidth=px(if(home.mobile)70 else 49)
                    status.gravity=Gravity.END or Gravity.CENTER_VERTICAL
                    addView(status,home.weight(px(3)))
                }
                column.addView(header,-1,px(19))
                column.addView(View(context).apply{setBackgroundColor(0x625e5549)},-1,px(1))
                listOf(first,second).forEachIndexed{i,logo->
                    val club=home.row().apply{
                        logo.scaleType=ImageView.ScaleType.FIT_CENTER
                        val size=px(if(home.mobile)42 else 36)
                        addView(logo,size,size)
                        addView(home.stack().apply{
                            gravity=Gravity.CENTER
                            labels[i].gravity=Gravity.CENTER
                            scores[i].apply{gravity=Gravity.CENTER;typeface=android.graphics.Typeface.DEFAULT_BOLD}
                            addView(labels[i],-1,-2);addView(scores[i],-1,-2)
                        },home.weight(px(2)))
                    }
                    teams.addView(club,home.weight())
                    if(i==0)teams.addView(middle.apply{gravity=Gravity.CENTER},px(16),-1)
                }
                column.addView(teams,LinearLayout.LayoutParams(-1,0,1f))
                title.gravity=Gravity.CENTER
                column.addView(title,LinearLayout.LayoutParams(-1,0,1f))
                detail.gravity=Gravity.CENTER
                column.addView(detail,-1,px(15))
                box.addView(column,-1,-1)
            }else{
                box.addView(picture,-1,-1)
                box.addView(View(context).apply{background=HomeGold.shading()},-1,-1)
                box.addView(home.stack().apply{
                    gravity=Gravity.BOTTOM
                    setPadding(px(10),0,px(10),px(9))
                    title.typeface=android.graphics.Typeface.DEFAULT_BOLD
                    addView(title,-1,-2);addView(detail,-1,-2)
                    addView(progress,LinearLayout.LayoutParams(-1,px(4)).apply{topMargin=px(6)})
                },-1,-1)
            }
            EliteGlass.button(box,""){
                data.getOrNull(bindingAdapterPosition)?.let{item->
                    // Preserve the exact Home origin even if the rail shows its empty
                    // placeholder while On Demand has the window.
                    if(!sport && !box.isInTouchMode && item.id.startsWith("cinema:"))home.returnToEvent(item.id)
                    item.click()
                }
            }
            box.setOnFocusChangeListener{_,on->if(on)home.railFocus(box.tag.toString())}
        }
        fun bind(item:RailItem){
            box.tag=item.id;box.contentDescription=item.title+" "+item.detail
            title.text=item.title
            if(!sport){
                detail.text=item.detail
                progress.visibility=if(item.progress>0f)VISIBLE else GONE
                progress.progress=(1000*item.progress).toInt()
                request?.cancel();picture.setImageDrawable(null)
                if(item.art.isNotEmpty())request=home.artwork(picture,item.art)
                return
            }
            val e=item.event
            val g=e?.game
            val paired=g!=null && g.first.name.isNotBlank() && g.second.name.isNotBlank() && !e.fight
            val scored=paired && !e?.score.isNullOrBlank()
            league.text=item.league
            emblem.visibility=if(item.league.isBlank())GONE else VISIBLE
            if(item.league.isNotBlank())emblem.setImageResource(SportsMarks.forLeague(item.league))
            val time=e?.let{EventLabels.compact(it.copy(network="",score=""))}.orEmpty()
            status.text=time.replace("LIVE · LIVE","LIVE")
            detail.text=if(e==null)item.detail else e.network
            detail.visibility=if(detail.text.isBlank())GONE else VISIBLE
            teams.visibility=if(paired)VISIBLE else GONE
            title.visibility=if(paired)GONE else VISIBLE
            middle.text=if(scored)"" else "vs"
            middle.layoutParams=LinearLayout.LayoutParams(px(if(scored)1 else 16),px(32))
            middle.setBackgroundColor(if(scored)0x8875654c.toInt() else 0)
            for((i,logo) in listOf(first,second).withIndex()){
                val side=if(i==0)g?.first else g?.second
                val url=if(paired)side?.logo.orEmpty().ifBlank{item.logos.getOrNull(i).orEmpty()} else ""
                logo.visibility=if(url.isBlank())GONE else VISIBLE
                home.host.logos.bind(logo,url)
                labels[i].text=side?.dayShort().orEmpty()
                scores[i].text=if(scored)side?.score.orEmpty() else ""
                scores[i].visibility=if(scored)VISIBLE else GONE
            }
        }
        fun clear(){
            request?.cancel();picture.setImageDrawable(null)
            if(sport){home.host.logos.bind(first,"");home.host.logos.bind(second,"")}
        }
    }
    fun step(n:Int){list.smoothScrollBy(n*(itemWidth+home.cardGap),0)}
    fun remember(){
        val pos=layout.findFirstVisibleItemPosition()
        val v=layout.findViewByPosition(pos)?:return
        val item=data.getOrNull(pos)?:return
        if(!item.id.startsWith("empty-"))positions[channel]=Anchor(item.id,pos,layout.getDecoratedLeft(v))
    }
    fun save(out:android.os.Bundle){
        remember()
        val a=positions[channel]?:return
        out.putString("slot-$sport",channel);out.putString("anchor-$sport",a.key)
        out.putInt("pos-$sport",a.index);out.putInt("left-$sport",a.offset)
    }
    fun restore(state:android.os.Bundle){
        val id=state.getString("slot-$sport")?:return
        positions[id]=Anchor(state.getString("anchor-$sport").orEmpty(),state.getInt("pos-$sport"),state.getInt("left-$sport"))
    }
    fun render(slot:String,items:List<RailItem>){
        val old=data
        val switching=channel!=slot
        if(!switching && old.size==items.size && old.indices.all{old[it].id==items[it].id && old[it].same(items[it])}){
            data=items
            return
        }
        val oldFocus=list.findFocus()?.tag
        val updates=DiffUtil.calculateDiff(object:DiffUtil.Callback(){
            override fun getOldListSize()=old.size
            override fun getNewListSize()=items.size
            override fun areItemsTheSame(i:Int,j:Int)=old[i].id==items[j].id
            override fun areContentsTheSame(i:Int,j:Int)=old[i].same(items[j])
        },false)
        if(!list.isComputingLayout && !list.hasPendingAdapterUpdates())remember()
        data=items;channel=slot
        updates.dispatchUpdatesTo(binder)
        // Departed schedule rows do not need IDs for the rest of this Activity.
        if(labels.size>items.size+64)labels.keys.retainAll(items.mapTo(HashSet()){it.id})
        if(switching || old.isEmpty() || old.first().id.startsWith("empty-") || old.first().id!=items.firstOrNull()?.id){
            val pin=positions[slot]
            val index=items.indexOfFirst{it.id==pin?.key}.takeIf{it>=0}?:minOf(pin?.index?:0,items.lastIndex)
            if(index>=0 && !items[index].id.startsWith("empty-"))layout.scrollToPositionWithOffset(index,pin?.offset?:0)
        }
        if(oldFocus!=null && !switching && items.any{it.id==oldFocus})list.post{
            if(list.hasFocus() && list.findFocus()?.tag!=oldFocus)list.findViewWithTag<View>(oldFocus)?.requestFocus()
        }
        track.invalidate()
    }
    fun focus(key:String):Boolean{
        val i=data.indexOfFirst{it.id==key}
        if(i<0)return false
        if(!sport && key.startsWith("cinema:")){
            // The active profile's history arrives asynchronously. Position zero
            // can still describe the placeholder until RecyclerView has rebound.
            val slot=channel
            if(!list.hasPendingAdapterUpdates() &&
                layout.findViewByPosition(i)?.takeIf{it.tag==key}?.requestFocus()==true)return true
            layout.scrollToPosition(i)
            androidx.core.view.OneShotPreDrawListener.add(list){
                if(channel==slot && list.isShown && !list.isInTouchMode)
                    list.findViewWithTag<View>(key)?.requestFocus()
            }
            return true
        }
        layout.findViewByPosition(i)?.let{return it.requestFocus()}
        layout.scrollToPosition(i)
        list.post{if(!list.isInTouchMode)layout.findViewByPosition(i)?.takeIf{it.tag==key}?.requestFocus()}
        return true
    }
}
