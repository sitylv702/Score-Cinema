package com.niteowltv.player

import android.view.*
import android.widget.*
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*

internal class NetworkRanks(host:NetworkScreen,club:Club?,private val combined:UnifiedSports):NetworkPage(host,1,"STANDINGS","LEAGUE RANKINGS & STATISTICS"){
    private val leagues=LeagueDirectory.leagues
    private var league=club?.league?:saved("league","NFL").takeIf{it in leagues}?:"NFL"
    private var year=saved("year-"+league).takeIf{it.length==4 && it.all(Char::isDigit)}.orEmpty()
    private val modes=listOf("Overall","Conference","Playoff Picture")
    private var mode=saved("view-"+league).takeIf{it in modes}?:"Overall"
    private var conference=if(club==null && mode=="Conference")saved("conf-"+league) else ""
    private var division=if(conference.isNotEmpty())saved("div-"+league) else ""
    private var book:RankBook?=null
    private var field:List<RankTable>?=null
    private var fieldWork:Job?=null
    private var request:Pair<String,String>?=null
    private var serial=0
    private lateinit var caption:TextView
    private lateinit var list:RecyclerView
    private lateinit var rows:Rows
    private lateinit var message:TextView
    private lateinit var top:TextView
    private lateinit var filtersSlot:FrameLayout
    private var filterKey=""
    private var shown=""
    private val positions=mutableMapOf<String,Pair<Int,Int>>()
    private var pins=host.follows.summary()
    private val all="All Conferences"
    private val any="All Divisions"
    val contextLeague get()=request?.first?:league
    private var available=true
    fun mount(toolbar:FrameLayout){
        filtersSlot=toolbar
        pins=host.follows.summary()
        super.enter()
    }
    fun context(l:String,enabled:Boolean){
        if(!enabled){
            ++serial;stopWork();request=null
            league=l;book=null;field=null;available=false
            redraw();return
        }
        available=true
        val y=if(league==l)year else saved("year-"+l)
        val old=request
        if(old==(l to y) && !asleep && loading?.isActive==true)return
        request=null
        if(l==league && book!=null && host.data.recent(l,y)===book){loadField();updateTitle()}
        else change(l,y)
    }
    private var loading:Job?=null
    override fun favoritesChanged(){
        pins=host.follows.summary()
        updateTitle()
        for(i in 0 until list.childCount)(list.getChildViewHolder(list.getChildAt(i)) as? TeamCell)?.refreshStar()
    }
    private fun change(l:String,y:String=saved("year-"+l)){
        val next=l to y
        if(request==next)return
        val id=++serial
        stopWork()
        if(book!=null && next==(league to year) && host.data.recent(l,y)===book){
            request=null;updateTitle();loadField();return
        }
        request=next
        updateTitle()
        loading=launch{
            val result=host.data.safe(null as RankBook?){host.data.rankings(l,y)}
            if(!isActive || serial!=id || asleep)return@launch
            request=null
            val same=league==l && year==y
            if(same && book!=null && (result==null || result==book)){
                updateTitle();loadField();return@launch
            }
            // Commit the league, year, data and controls as one change. A pending
            // request never retitles or empties an already displayed table.
            val incremental=same && result!=null && book?.columns==result.columns
            league=l;year=y;book=result;field=null
            if(!same){mode="Overall";conference="";division=""}
            if(result?.conferences?.contains(conference)!=true)conference=""
            if(result?.divisions?.contains(conference to division)!=true)division=""
            remember("league",l);remember("year-"+l,y);save()
            if(incremental){filterKey="";display()}else redraw()
            loadField()
        }
    }
    private fun save(){
        remember("conf-"+league,conference);remember("div-"+league,division);remember("view-"+league,mode)
    }
    private fun loadField(){
        val b=book?:return
        if(mode!="Playoff Picture" || !b.needsField || field!=null || fieldWork?.isActive==true || request!=null)return
        fieldWork=launch{
            val result=host.data.safe(emptyList()){host.data.tournament(b)}
            if(!isActive || asleep || b!==book)return@launch
            field=result
            if(mode=="Playoff Picture")display()
        }
    }
    private fun select(next:String,group:String="",div:String=""){
        if(next==mode && conference==group && division==div)return
        mode=next;lastTab="rank-"+next;conference=group;division=div
        save()
        display()
        loadField()
    }
    private fun filters():View{
        val groups=book?.conferences.orEmpty()
        val divisions=book?.divisions.orEmpty().filter{conference=="" || it.first==conference}
        val names=divisions.map{(g,d)->if(conference=="")book!!.title(g,d) else d}
        val seasons=book?.seasons.orEmpty()
        val season=book?.season?.ifBlank{year}?:year
        return bar("rank-filters",listOfNotNull(
            if(seasons.size>1)picker("Season   "+season,"rank-year",seasons,book!!.year){change(league,it)}
            else label("Season   "+season.ifEmpty{"Current"},14f,true).apply{background=glass(13,true)},
            if(groups.isEmpty())label(all,13f,true).apply{background=glass(13,true)} else picker(conference.ifBlank{all},"rank-conf",listOf(all)+groups,conference.ifBlank{all}){
                select("Conference",it.takeUnless{it==all}.orEmpty())},
            if(divisions.isEmpty())label(any,13f,true).apply{background=glass(13,true)} else picker(division.ifBlank{any},"rank-div",listOf(any)+names,
                names.getOrNull(divisions.indexOf(conference to division))?:any){
                val key=divisions.getOrNull(names.indexOf(it))
                select("Conference",key?.first?:conference,key?.second.orEmpty())}
        ),155,if(phone)6 else 14)
    }
    private fun updateTitle(){
        val dest=request
        caption.isFocusable=combined.contexts().size>1
        caption.isClickable=caption.isFocusable
        caption.text=when{
            dest!=null && book!=null->"$league  ·  Loading "+dest.first+" "+dest.second
            mode=="Playoff Picture"->"$league  /  PLAYOFF PICTURE"
            else->"$league STANDINGS"
        }
        if(book==null)message.text=when{
            !available->pins.missing(league)?:"No league table for this selection"
            dest!=null->"Loading "+dest.first+" standings…"
            else->"Standings provider temporarily unavailable"
        }
    }
    private fun display(){
        updateTitle()
        val filter="$league|$year|$conference|$division"
        if(filterKey!=filter){
            val old=filtersSlot.getChildAt(0)
            val focus=old?.findFocus()?.tag
            val offset=(old as? HorizontalScrollView)?.scrollX?:0
            val view=filters()
            if(offset!=0 && view is HorizontalScrollView)view.atFirstLayout{view.scrollTo(offset,0)}
            filtersSlot.addView(view,-1,-1)
            if(old!=null)filtersSlot.removeView(old)
            if(focus!=null)view.findViewWithTag<View>(focus)?.requestFocus()
            filterKey=filter
        }
        val b=book
        val sections=when{
            b==null->emptyList()
            mode=="Overall"->listOf(RankTable("TEAM",b.overall))
            mode=="Playoff Picture"->field?:b.playoffs
            else->b.sections.filterKeys{(g,d)->(conference=="" || g==conference)&&(division=="" || d==division)}
                .map{(k,v)->RankTable(b.title(k.first,k.second),v)}
        }
        if(b!=null)message.text=when{
            mode!="Playoff Picture"->"Rankings unavailable for this selection"
            b.needsField && field==null->"Checking official postseason standings…"
            b.league.startsWith("NCAA")->"No verified tournament field for this season"
            else->"No verified playoff picture for this season"
        }
        val empty=sections.isEmpty()
        message.visibility=if(empty)View.VISIBLE else View.GONE
        top.text=if(sections.size==1)sections.first().title.uppercase() else if(mode=="Playoff Picture")"QUALIFICATION" else "TEAM"
        val key="$league-$mode-$conference-$division-$year"
        val lm=list.layoutManager as LinearLayoutManager
        if(shown!="" && shown!=key){
            val first=lm.findFirstVisibleItemPosition()
            if(first>=0)positions[shown]=first to (lm.findViewByPosition(first)?.top?:0)
        }
        list.stopScroll()
        list.tag="rank-rows-$key"
        rows.replace(sections)
        if(shown!=key){
            val (index,y)=positions[key]?: (0 to 0)
            lm.scrollToPositionWithOffset(index.coerceAtMost((rows.itemCount-1).coerceAtLeast(0)),y)
        }
        shown=key
    }
    private val teamWidth get()=if(phone)202 else 166
    private val columns get()=book?.columns.orEmpty()
    private fun LinearLayout.cells(header:Boolean)=columns.map{k->
        label(if(header)RankingFeed.caption(league,k) else "",if(phone)13f else 12f,header).also{
            part(it,if(k in setOf("DIV","CONF","REC","HOME","AWAY","L10"))1.27f else 1f)
        }
    }
    private inner class TeamCell(val line:LinearLayout):RecyclerView.ViewHolder(line){
        private val positionLabel=label("",13.2f,true)
        private val clubBox=row()
        private val emblem=FrameLayout(a)
        private val name=label("",if(phone)14f else 12f,true,start)
        private val pin=label("",16f,false,Gravity.CENTER,silver)
        private val values:List<TextView>
        private lateinit var team:Side
        init{
            line.fixed(positionLabel,if(phone)29 else 21)
            clubBox.fixed(emblem,if(phone)38 else 25);clubBox.part(name,1f,5)
            line.fixed(clubBox.tap("rank-team",""){host.open(0,Club(league,team))},if(phone)158 else 143)
            line.fixed(pin.tap("rank-pin",""){host.favorite(Club(league,team))},if(phone)44 else 23)
            values=line.cells(false)
        }
        fun column(star:Boolean):View=if(star)pin else clubBox
        fun refreshStar(){
            val follows=pins.has(league,team)
            pin.text=if(follows)"★" else "☆"
            pin.contentDescription=(if(follows)"Unfollow " else "Follow ")+team.name
        }
        fun bind(r:RankRow,i:Int){
            val t=r.entry.team
            if(!::team.isInitialized || team!=t){
                team=t
                name.text=t.name;clubBox.contentDescription=t.name
                clubBox.tag="rank-team-"+t.short;pin.tag="rank-pin-"+t.short
                emblem.removeAllViews();emblem.addView(mark(t),-1,-1)
            }
            line.setBackgroundColor(if(i%2==0)0xff050505.toInt() else 0xff101010.toInt())
            positionLabel.text=r.place
            refreshStar()
            columns.forEachIndexed{j,k->values[j].text=r.entry.numbers[k]?:"–"}
        }
    }
    private class Section(val line:LinearLayout,val title:TextView):RecyclerView.ViewHolder(line)
    private inner class Rows:RecyclerView.Adapter<RecyclerView.ViewHolder>(){
        private val items=mutableListOf<Pair<String,RankRow?>>()
        fun firstTeam()=items.indexOfFirst{it.second!=null}
        fun replace(groups:List<RankTable>){
            val previous=items.toList()
            items.clear()
            for(section in groups){
                if(groups.size>1)items+=section.title to null
                for(r in section.rows)items+="" to r
            }
            val next=items.toList()
            if(previous==next)return
            fun key(entry:Pair<String,RankRow?>)=entry.second?.entry?.team?.let{it.teamId.ifBlank{it.name}}?:entry.first
            if(previous.size==next.size && previous.indices.all{key(previous[it])==key(next[it])}){
                for(i in next.indices)if(previous[i]!=next[i])notifyItemChanged(i)
            }else notifyDataSetChanged()
        }
        override fun getItemCount()=items.size
        override fun getItemViewType(i:Int)=if(items[i].second==null)0 else 1
        override fun onCreateViewHolder(parent:ViewGroup,type:Int):RecyclerView.ViewHolder{
            val line=row()
            line.layoutParams=RecyclerView.LayoutParams(-1,px(if(phone)46 else if(type==0)29 else 24))
            if(type!=0)return TeamCell(line)
            val title=label("",14f,true,start)
            title.setPadding(px(9),0,px(4),0)
            // The column key is already pinned. Keep the section title readable for longer names.
            line.setBackgroundColor(0xff302a21.toInt());line.part(title,1f)
            return Section(line,title)
        }
        override fun onBindViewHolder(h:RecyclerView.ViewHolder,i:Int){
            val (title,data)=items[i]
            if(h is Section){
                h.title.text=title.uppercase()
                h.line.tag="rank-section-"+title;h.line.contentDescription=title
            }else (h as TeamCell).bind(requireNotNull(data),i)
        }
    }
    private var lastTab=""
    fun route(focused:View,direction:Int):View?{
        if(!::list.isInitialized)return null
        val tag=focused.tag as? String?:return null
        val fromTab=modes.any{tag=="rank-$it"} && direction==View.FOCUS_DOWN
        if(!fromTab)return null
        lastTab=tag
        val first=rows.firstTeam()
        if(first<0)return body.findViewWithTag<View>("rank-"+mode)
        fun target()=(list.findViewHolderForAdapterPosition(first) as? TeamCell)?.column(false)
        target()?.let{return it}
        val table=list
        (table.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(0,0)
        table.atFirstLayout{if(list===table && focused.hasFocus())target()?.requestFocus()}
        return focused
    }
    private fun table():View{
        val out=col()
        out.background=glass(16,true)
        out.setPadding(px(9),px(5),px(9),px(6))
        val heading=row()
        heading.fixed(leagueLogo(league),if(phone)38 else 29)
        caption=label("",if(phone)19f else 16f,true,start,white,true)
        caption.tap("rank-context","Standings league"){
            val leagues=combined.contexts()
            choose(caption,leagues,league){change(leagues[it])}
        }
        heading.part(caption,1f,5)
        val buttons=row()
        for(m in modes)buttons.part(control(m,"rank-"+m){select(m)},if(m=="Playoff Picture")1.2f else 1f,if(m=="Overall")0 else 6)
        if(!phone)heading.part(buttons,1.54f)
        out.fixed(heading,if(phone)35 else 28)
        if(phone)out.fixed(buttons,46,3)
        // HorizontalScrollView probes with an unbounded width. A RecyclerView
        // can retain that first wrap-content measurement on recycled team rows.
        // Always measure the key and rows against the same definite width.
        val content=if(!phone)col() else object:LinearLayout(a){
            init{orientation=VERTICAL}
            override fun onMeasure(w:Int,h:Int){
                val width=maxOf(minimumWidth,MeasureSpec.getSize(w))
                super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),h)
            }
        }
        val key=row()
        key.setBackgroundColor(0xff27241f.toInt())
        key.fixed(label("#",13f,true),if(phone)29 else 21)
        top=label("TEAM",13f,true,start)
        key.fixed(top,teamWidth);key.cells(true)
        content.fixed(key,if(phone)25 else 22,5)
        rows=Rows()
        list=object:RecyclerView(a){
            override fun focusSearch(focused:View,direction:Int):View?{
                val cell=findContainingViewHolder(focused) as? TeamCell
                if(cell!=null){
                    val star=focused===cell.column(true)
                    if(direction==View.FOCUS_RIGHT && !star)return cell.column(true)
                    if(direction==View.FOCUS_LEFT){
                        if(star)return cell.column(false)
                        if(!phone){
                            return body.findViewWithTag<View>("rank-"+mode)
                        }
                    }
                    if(direction==View.FOCUS_UP && cell.bindingAdapterPosition==rows.firstTeam())
                        return body.findViewWithTag<View>(lastTab.ifEmpty{"rank-"+mode})
                }
                val next=super.focusSearch(focused,direction)?:return null
                if(direction!=View.FOCUS_UP && direction!=View.FOCUS_DOWN)return next
                // When a newly exposed row is returned, focus from below
                // defaults to its last child (the star). Stay in the source column.
                val target=findContainingViewHolder(next) as? TeamCell?:return next
                val source=findContainingViewHolder(focused) as? TeamCell?:return next
                return target.column(focused===source.column(true))
            }
        }.apply{
            layoutManager=LinearLayoutManager(a)
            adapter=rows;itemAnimator=null;isFocusable=false
            isVerticalScrollBarEnabled=true;setHasFixedSize(true)
        }
        content.part(list)
        val panel=FrameLayout(a)
        if(phone)content.minimumWidth=px(241+columns.size*48)
        panel.addView(if(phone)rail("rank-columns",content)else content,-1,-1)
        message=label("",14f)
        panel.addView(message,-1,-1)
        out.part(panel)
        return out
    }
    override fun content():View{
        val view=table()
        filterKey="";shown=""
        display()
        return view
    }
}
