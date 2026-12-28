package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Both strips consume the screen's current schedule. Neither starts its own feed. */
internal class EliteSportsRails(private val ui:SportsSkin,private val center:SportsCenter,private val now:()->Long){
    private val a=ui.a
    private val games=SportsStrip(ui,false,center::dashboardEvent)
    private val scores=SportsStrip(ui,true,center::dashboardEvent)
    private var chosen=SportsFollows.ALL
    private var pins=SportsFollows.Selections(emptySet(),emptySet(),emptySet())
    private var events=emptyList<HomeEvent>()
    private var scoreRows=emptyList<HomeEvent>()
    private var loading=false
    private val empty=ui.line("",14f,false,false,Gravity.CENTER,ui.silver)
    private val noScores=ui.line("",12f,false,false,Gravity.CENTER,ui.silver)
    private val heading=ui.line("LIVE & UPCOMING GAMES",16.5f,true,true,ui.left)
    private val filter=ui.line("",11f,true,false,Gravity.END or Gravity.CENTER_VERTICAL,ui.silver)
    private val choices=Leagues()
    private val leagues=RecyclerView(a).apply{
        tag="sports-leagues";isFocusable=false;itemAnimator=null
        layoutManager=LinearLayoutManager(a,RecyclerView.HORIZONTAL,false);adapter=choices
        overScrollMode=View.OVER_SCROLL_NEVER
    }
    private val track=object:View(a){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c:Canvas){
            val total=games.list.computeHorizontalScrollRange()
            val extent=games.list.computeHorizontalScrollExtent()
            if(total<=extent || extent==0)return
            val left=width.toFloat()*games.list.computeHorizontalScrollOffset().coerceIn(0,total-extent)/total
            val h=height.toFloat()
            paint.color=0x55445c71;c.drawRoundRect(0f,0f,width.toFloat(),h,h,h,paint)
            paint.color=0xbb8ac6e2.toInt();c.drawRoundRect(left,0f,left+width.toFloat()*extent/total,h,h,h,paint)
        }
    }
    val panel=with(ui){
        a.box().apply{
            tag="sports-games";background=panel()
            setPadding(px(11),px(4),px(11),px(5))
            addView(a.box(false).apply{
                slot(heading.fit(12f),70f);slot(filter.fit(),30f)
            },-1,px(if(phone)27 else 25))
            addView(leagues,-1,px(if(phone)48 else 26))
            slot(FrameLayout(a).apply{
                addView(empty,-1,-1);addView(games.list,-1,-1)
            },1f,if(phone)6 else 8)
            addView(track,LinearLayout.LayoutParams(-1,px(2)).apply{topMargin=px(5)})
            games.list.addOnScrollListener(object:RecyclerView.OnScrollListener(){
                override fun onScrolled(v:RecyclerView,dx:Int,dy:Int){track.invalidate()}
            })
            games.list.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->track.invalidate()}
        }
    }
    val ticker=with(ui){
        a.box(false).apply{
            background=panel(12);gravity=Gravity.CENTER_VERTICAL;tag="sports-ticker"
            setPadding(px(7),px(3),px(6),px(3))
            addView(line("LIVE SCORES",12f,true,true).apply{background=panel(12)},px(88),px(23))
            slot(FrameLayout(a).apply{addView(noScores,-1,-1);addView(scores.list,-1,-1)},1f,6)
        }
    }
    private val badges=mapOf("NBA" to R.drawable.hl_filter_nba,"NHL" to R.drawable.hl_filter_nhl,
        "NFL" to R.drawable.hl_filter_nfl,"MLB" to R.drawable.hl_filter_mlb,"NCAA" to R.drawable.hl_filter_ncaa,
        "UFC" to R.drawable.hl_filter_ufc,"Boxing" to R.drawable.hl_filter_boxing,"Soccer" to R.drawable.hl_filter_soccer)
    private inner class League(val item:FrameLayout):RecyclerView.ViewHolder(item){
        var league=""
        val caption=ui.line("",if(ui.phone)14f else 11.9f,true)
        val badge=ImageView(a)
        init{with(ui){
            item.layoutParams=RecyclerView.LayoutParams(-2,-1).apply{marginEnd=px(5)}
            item.background=panel(15);item.clipToOutline=true
            caption.setPadding(px(8),0,px(8),0)
            item.addView(caption,-2,-1);item.addView(badge,-1,-1)
            action(item,"",14){
                if(league!=chosen){
                    chosen=league
                    filterGames(true)
                }
            }
        }}
        fun bind(value:String){
            league=value;item.tag="league-$value";item.contentDescription=LeagueDirectory.label(value)
            val res=badges[value]
            val size=if(value=="Boxing" || value=="Soccer")67 else 51
            item.layoutParams.width=if(res==null)-2 else ui.px(if(ui.phone)size+21 else size)
            if(res!=null)badge.setImageResource(res) else badge.setImageDrawable(null)
            caption.text=LeagueDirectory.label(value)
            caption.visibility=if(res==null || badge.drawable==null)View.VISIBLE else View.GONE
        }
    }
    private inner class Leagues:RecyclerView.Adapter<League>(){
        var values=emptyList<String>()
        override fun getItemCount()=values.size
        override fun onCreateViewHolder(parent:ViewGroup,type:Int)=League(FrameLayout(a))
        override fun onBindViewHolder(holder:League,position:Int)=holder.bind(values[position])
        fun replace(options:List<String>){
            if(options==values)return
            val previous=values
            values=options
            changes(previous,options){it}.dispatchUpdatesTo(this)
        }
    }
    fun bind(source:List<HomeEvent>,summary:SportsFollows.Selections?,waiting:Boolean){
        loading=waiting
        pins=summary?:SportsFollows.Selections(emptySet(),emptySet(),emptySet())
        val base=listOf(SportsFollows.ALL,EliteLeagueMenu.LEAGUES,EliteLeagueMenu.TEAMS)+pins.leagues.sorted()+
            listOf("NFL","NBA","MLB","NHL","NCAA","UFC","Boxing","Soccer")
        choices.replace((base+EliteLeagueMenu.options(source,pins.leagues,chosen)).distinct())
        val stamp=now()
        events=pins.filter(source.filter{EliteHighlights.eligible(it,stamp)}.map{it.checkedAt(stamp)},
            SportsFollows.ALL,stamp).distinctBy(::eventKey)
        scoreRows=events
        filterGames(false)
    }
    private fun filterGames(reset:Boolean){
        val rows=when(chosen){
            SportsFollows.ALL->events
            EliteLeagueMenu.LEAGUES,EliteLeagueMenu.TEAMS->events.filter{pins.accepts(chosen,it)}
            else->events.filter{e->ScheduleSports.includes(chosen,e.league) ||
                (chosen=="Boxing" && EliteHighlights.fightGroup(e)=="BOXING") ||
                (chosen=="UFC" && EliteHighlights.fightGroup(e)=="UFC") ||
                (chosen=="UFC / MMA" && EliteHighlights.fightGroup(e) in listOf("UFC","MMA"))}
        }
        filter.text=if(chosen==SportsFollows.ALL)"" else LeagueDirectory.label(chosen)
        games.submit(rows)
        scores.submit(if(chosen==EliteLeagueMenu.LEAGUES)scoreRows.filter{pins.favoriteLeague(it.league)} else scoreRows)
        noScores.text=if(loading)"Updating scores…" else "No confirmed scores or upcoming games"
        noScores.visibility=if(scores.items.isEmpty())View.VISIBLE else View.GONE
        if(reset)games.list.scrollToPosition(0)
        empty.visibility=if(rows.isEmpty())View.VISIBLE else View.GONE
        empty.text=pins.missing(chosen)?:when{
            loading->"Updating schedule…"
            else->"No confirmed live or upcoming games"
        }
        track.invalidate()
    }
}

private fun eventKey(e:HomeEvent)=Triple(e.league,e.fight,e.id)
private fun <T> changes(old:List<T>,new:List<T>,key:(T)->Any)=DiffUtil.calculateDiff(object:DiffUtil.Callback(){
    override fun getOldListSize()=old.size
    override fun getNewListSize()=new.size
    override fun areItemsTheSame(i:Int,j:Int)=key(old[i])==key(new[j])
    override fun areContentsTheSame(i:Int,j:Int)=old[i]==new[j]
},true)

/** Show the provider abbreviation on a missing or failed badge, including while offline. */
private class Mark(private val ui:SportsSkin):ImageView(ui.a){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        color=ui.white;textAlign=Paint.Align.CENTER;typeface=Typeface.DEFAULT_BOLD
    }
    private var label=""
    private val plate=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=0x77b5c3cf}
    private var dark=false
    private var bound:String?=null
    override fun setImageBitmap(bm:Bitmap?){
        // Give dark, low-contrast badges a neutral backing on the black scoreboard.
        dark=false
        if(bm!=null && bm.config?.name!="HARDWARE"){
            var total=0;var sum=0
            for(x in 1..7)for(y in 1..7){
                val c=bm.getPixel(x*bm.width/8,y*bm.height/8)
                if(Color.alpha(c)>160){total++;sum+=Color.red(c)+Color.green(c)+Color.blue(c)}
            }
            dark=total>0 && sum/total<225
        }
        super.setImageBitmap(bm)
    }
    fun bind(url:String,abbr:String){
        label=abbr
        if(url!=bound || drawable==null){bound=url;ui.a.logoLoader.bind(this,url)}
        invalidate()
    }
    override fun onDraw(c:Canvas){
        if(drawable!=null || label.isEmpty()){
            if(drawable!=null && dark)c.drawCircle(width/2f,height/2f,minOf(width,height)*.5f,plate)
            super.onDraw(c);return
        }
        paint.textSize=minOf(height*.61f,ui.scale*16)
        paint.textSize*=minOf(1f,width*.96f/paint.measureText(label).coerceAtLeast(1f))
        c.drawText(label,width/2f,(height-paint.ascent()-paint.descent())/2f,paint)
    }
}
private class SportsStrip(private val ui:SportsSkin,private val ticker:Boolean,private val open:(HomeEvent,List<HomeEvent>)->Unit){
    private val a=ui.a
    var items=emptyList<HomeEvent>()
        private set
    private var cellWidth=0
    private val stableIds=mutableMapOf<Triple<String,Boolean,String>,Long>()
    private val adapter=object:RecyclerView.Adapter<Cell>(){
        init{setHasStableIds(true)}
        override fun getItemId(position:Int)=stableIds.getOrPut(eventKey(items[position])){stableIds.size.toLong()}
        override fun getItemCount()=items.size
        override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Cell(a.box(!ticker))
        override fun onBindViewHolder(holder:Cell,position:Int){holder.bind(items[position])}
        override fun onViewRecycled(holder:Cell){holder.clear()}
    }
    val list=object:RecyclerView(a){
        override fun onMeasure(w:Int,h:Int){
            val width=MeasureSpec.getSize(w)
            val visible=if(ui.phone)(width/ui.px(if(ticker)202 else 143)).coerceIn(1,4) else 4
            cellWidth=width/visible
            for(i in 0 until childCount)resize(getChildAt(i))
            super.onMeasure(w,h)
        }
    }.apply{
        isFocusable=false;tag=if(ticker)"sports-scores" else "sports-matches"
        layoutManager=LinearLayoutManager(a,RecyclerView.HORIZONTAL,false)
        itemAnimator=null;overScrollMode=View.OVER_SCROLL_NEVER
        adapter=this@SportsStrip.adapter
    }
    private fun resize(v:View){
        val width=(cellWidth-ui.px(if(ticker)0 else 6)).coerceAtLeast(1)
        if(v.layoutParams.width!=width)v.layoutParams=v.layoutParams.apply{this.width=width}
    }
    fun submit(next:List<HomeEvent>){
        if(items==next)return
        val prior=items
        val child=list.focusedChild
        val oldIndex=child?.let{list.getChildAdapterPosition(it)}?:-1
        val focused=prior.getOrNull(oldIndex)?.let(::eventKey)
        val index=if(focused!=null)next.indexOfFirst{eventKey(it)==focused} else -1
        items=next
        changes(prior,items,::eventKey).dispatchUpdatesTo(adapter)
        if(child!=null && index>=0 && index!=oldIndex){
            val manager=list.layoutManager as LinearLayoutManager
            manager.scrollToPositionWithOffset(index,manager.getDecoratedLeft(child)-list.paddingLeft-
                (child.layoutParams as RecyclerView.LayoutParams).leftMargin)
        }
    }
    private inner class Cell(val row:LinearLayout):RecyclerView.ViewHolder(row){
        private val first=Mark(ui)
        private val second=Mark(ui)
        private val vs=ui.line("vs",10f,false,false,Gravity.CENTER,ui.silver)
        private val name=ui.line("",12f,true)
        private val status=ui.line("",10.4f,true)
        private val score=ui.line("",if(ticker)12.5f else 16.7f,true)
        private val detail=ui.line("",if(ticker)11.4f else 11.6f,false,false,Gravity.CENTER,ui.silver)
        init{with(ui){
            row.layoutParams=RecyclerView.LayoutParams(-2,-1).apply{
                marginStart=if(ticker)0 else px(3);marginEnd=marginStart
            }
            row.gravity=Gravity.CENTER
            if(ticker){
                row.setPadding(0,0,px(3),0)
                row.addView(View(a).apply{setBackgroundColor(edge)},px(1),px(16))
                row.slot(first,13f,3);row.slot(score.fit(9f),45f,2);row.slot(second,13f,2)
                row.slot(detail.fit(8f),29f,3)
            }else{
                row.background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
                    0xff050c14.toInt(),0xff081420.toInt(),0xff203040.toInt())).apply{
                    cornerRadius=px(11).toFloat();setStroke(px(1),edge)
                }
                row.setPadding(px(4),px(3),px(4),px(4))
                row.slot(FrameLayout(a).apply{
                    addView(status,FrameLayout.LayoutParams(-2,-1,Gravity.CENTER))
                },18f)
                status.setPadding(px(7),0,px(7),0)
                row.slot(a.box(false).apply{
                    slot(first);addView(vs,px(14),-1);slot(second);slot(name.fit(10f),2.6f)
                },41f,1)
                row.slot(score.fit(10f),24f,1)
                row.slot(detail.fit(),19f)
            }
            action(row,"",10){
                items.getOrNull(bindingAdapterPosition)?.let{open(it,items)}
            }
        }}
        fun clear(){first.bind("","");second.bind("","")}
        fun bind(e:HomeEvent){
            resize(row)
            row.tag=(if(ticker)"ticker-" else "match-")+e.id
            row.contentDescription=e.title+", "+EventLabels.detail(e)
            val game=e.game
            val one=game?.first
            val two=game?.second
            val pair=one!=null && two!=null && two.name.isNotBlank()
            val delayed=game?.state=="delayed" || e.combat?.state=="DELAYED"
            val pending=game?.state=="in" && !e.live || game?.state=="unconfirmed" ||
                e.combat?.state in listOf("AWAITING UPDATE","UNCONFIRMED")
            val time=when{
                e.live->game?.detail.orEmpty().ifBlank{e.timeLabel}
                e.phase==2->game?.let{GameFinish.label(it)}?:"Final"
                delayed->game?.detail?.takeIf{it.contains("delay",true) || it.contains("suspend",true)}?:"Delayed"
                pending->"Awaiting update"
                game?.dateOnly==true || e.combat?.dateOnly==true->"Time TBA"
                else->GameCalendar.format(e.start,"h:mm a")
            }
            fun abbrev(t:Side?)=t?.short.orEmpty().ifBlank{t?.name.orEmpty()}
            val hasImages=e.images.any{it.isNotBlank()}
            first.bind(one?.logo.orEmpty().ifBlank{e.images.firstOrNull().orEmpty()},if(ticker)"" else abbrev(one))
            second.bind(two?.logo.orEmpty().ifBlank{e.images.getOrNull(1).orEmpty()},if(ticker)"" else abbrev(two))
            val firstLogo=if(ticker)!one?.logo.isNullOrBlank() || !e.images.firstOrNull().isNullOrBlank() else pair || hasImages
            first.visibility=if(firstLogo)View.VISIBLE else View.GONE
            second.visibility=if(!ticker && pair || ticker && !two?.logo.isNullOrBlank())View.VISIBLE else View.GONE
            if(ticker){
                val middle=e.score.ifBlank{"vs"}
                score.text=if(pair)"${abbrev(one)}  $middle  ${abbrev(two)}" else e.shortTitle.ifBlank{e.title}
                detail.text=time
                detail.setTextColor(if(e.live)0xff79e8a0.toInt() else ui.silver)
            }else{
                vs.visibility=if(pair)View.VISIBLE else View.GONE
                name.visibility=if(pair)View.GONE else View.VISIBLE
                name.text=e.shortTitle.ifBlank{e.title}
                status.text=when{e.live->"LIVE";e.phase==2->"FINAL";delayed->"DELAYED";pending->"UNCONFIRMED";else->"UPCOMING"}
                status.background=Signature.shape(if(e.live)0xff087937.toInt() else 0xff224362.toInt(),radius=ui.scale*6)
                score.text=if(e.live || e.phase==2)e.score.ifBlank{time} else time
                detail.text=listOf(if(e.live && e.score.isNotBlank())time else "",e.network)
                    .filter{it.isNotBlank()}.joinToString("  •  ").ifBlank{e.league}
            }
        }
    }
}
