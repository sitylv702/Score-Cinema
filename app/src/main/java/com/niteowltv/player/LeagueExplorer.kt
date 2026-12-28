package com.niteowltv.player

import android.graphics.Color
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import org.json.JSONObject

/** League membership comes from the directory and standings, never from today's games. */
internal data class ExplorerRow(val side:Side,val group:String="",val division:String="",val detail:String=""){
    val key get()=side.teamId.ifEmpty{side.name}
}
internal object ExplorerDirectory{
    fun teams(clubs:List<Side>,book:RankBook?):List<ExplorerRow>{
        val ranked=book?.teams.orEmpty().associateBy{it.team.teamId}
        val all=(clubs+ranked.values.map{it.team}).filter{it.name.isNotBlank() && it.teamId.isNotBlank()}
            .distinctBy{it.teamId}
        return all.map{side->
            val rank=ranked[side.teamId]
            val stat=rank?.numbers.orEmpty()
            val record=stat["REC"].orEmpty().ifBlank{
                if(stat["W"]!=null && stat["L"]!=null)
                    listOfNotNull(stat["W"],stat["L"],stat["T"]?:stat["OT"]?:stat["D"]).joinToString("-")
                else side.record.ifBlank{rank?.team?.record.orEmpty()}
            }
            ExplorerRow(side.copy(record=record,logo=side.logo.ifBlank{rank?.team?.logo.orEmpty()}),
                rank?.group.orEmpty(),rank?.division.orEmpty())
        }.sortedBy{it.side.name.lowercase()}
    }
    fun athletes(doc:JSONObject):List<ExplorerRow>{
        val results=linkedMapOf<String,ExplorerRow>()
        fun add(item:JSONObject,context:String){
            val person=item.optJSONObject("athlete")?:return
            val name=person.optString("displayName").ifBlank{person.optString("fullName")}.trim()
            if(name.isBlank() || name=="null")return
            val id=person.optString("id").ifBlank{item.optString("id")}.takeIf{it.toLongOrNull()?.let{n->n>0}==true}.orEmpty()
            val flag=person.optJSONObject("flag")
            val country=flag?.optString("alt").orEmpty()
            val badge=flag?.optString("href")?.takeIf{it.startsWith("https://a.espncdn.com/")}.orEmpty()
            val rows=(item.optJSONArray("stats")?:item.optJSONArray("statistics")).deskObjects()
            val facts=rows.mapNotNull{
                val label=it.optString("displayName")
                val value=it.optString("displayValue")
                if(label.isBlank() || value.isBlank() || value=="null")null else "$label   $value"
            }
            val rank=item.optInt("current",0).takeIf{it>0}?.let{"Rank   $it"}.orEmpty()
            val points=item.optString("points").takeIf{it.toDoubleOrNull()?.isFinite()==true}?.let{"Points   $it"}.orEmpty()
            val text=(listOf(context,country,rank,points)+facts).filter(String::isNotBlank).distinct().joinToString("\n")
            val row=ExplorerRow(Side(name,person.optString("shortName"),badge,teamId=id),country,detail=text)
            results.putIfAbsent(row.key,row)
        }
        for(table in doc.optJSONArray("rankings").deskObjects())
            for(entry in table.optJSONArray("ranks").deskObjects())add(entry,table.optString("name"))
        for(block in listOf(doc)+doc.optJSONArray("children").deskObjects())
            for(entry in block.optJSONObject("standings")?.optJSONArray("entries").deskObjects())add(entry,block.optString("name"))
        for(event in doc.optJSONArray("events").deskObjects())
            for(race in event.optJSONArray("competitions").deskObjects())
                for(entry in race.optJSONArray("competitors").deskObjects())add(entry,event.optString("name"))
        return results.values.sortedBy{it.side.name.lowercase()}
    }
    suspend fun individual(data:DiscoveryData,l:String):List<ExplorerRow>{
        val doc=when(Scoreboards.sport(l)){
            "Tennis"->SportsDesk.get(l,"rankings",900000)
            "Motorsports"->SportsDesk.get(l,"standings",900000,true)
            else->null
        }
        val list=doc?.let{withContext(Dispatchers.Default){athletes(it)}}.orEmpty()
        if(list.isNotEmpty())return list
        val board=data.board(l)?:return emptyList()
        return withContext(Dispatchers.Default){athletes(board)}
    }
}

/** This view stays on the Sports Center stack while a guest My Teams page is open. */
internal class LeagueExplorer(private val ui:SportsSkin,val selectedLeague:String,private val data:DiscoveryData,
    private val center:SportsCenter,private val close:()->Unit):LinearLayout(ui.a){
    private val a=ui.a
    private val grouping=selectedLeague=="NCAA" || selectedLeague=="Soccer"
    private val individual=Scoreboards.sport(selectedLeague) in setOf("Golf","Motorsports","Tennis")
    private val label=when{
        grouping->"Leagues"
        !individual->"Teams"
        Scoreboards.sport(selectedLeague)=="Golf"->"Golfers"
        Scoreboards.sport(selectedLeague)=="Motorsports"->"Drivers"
        else->"Players"
    }
    private var source=emptyList<ExplorerRow>()
    private var visible=emptyList<ExplorerRow>()
    private var group=""
    private var division=""
    private var query=""
    private var savedKey=""
    private var load:Job?=null
    private var done=false
    private var pins=a.director.follows.summary()
    private val count=ui.line("",13f,true,color=ui.gold)
    private val message=ui.line("",15f,true).apply{maxLines=2;tag="explorer-message"}
    private val grid=GridLayoutManager(a,if(ui.narrow)1 else if(ui.phone)2 else 3)
    private val list=RecyclerView(a).apply{
        layoutManager=grid;itemAnimator=null;tag="explorer-list";isFocusable=false
        overScrollMode=OVER_SCROLL_NEVER
    }
    private val rows=object:RecyclerView.Adapter<Cell>(){
        override fun getItemCount()=visible.size
        override fun onCreateViewHolder(parent:ViewGroup,viewType:Int)=Cell(a.box(false))
        override fun onBindViewHolder(view:Cell,position:Int)=view.bind(visible[position])
        override fun onViewRecycled(view:Cell){a.logoLoader.bind(view.logo,"")}
    }
    private fun control(key:String,name:String,run:()->Unit)=with(ui){
        line(name,if(phone)13f else 14f,true).fit(10f).apply{
            tag="explorer-"+key;background=glass(5);setPadding(px(5),0,px(5),0)
            action(this,name,5,run)
        }
    }
    private val search=control("search","Search "+label){
        a.ask("Search "+label,query){query=it.trim();filter()}
    }
    private val conference=control("conference","Conference"){
        val values=listOf("")+source.map{it.group}.filter(String::isNotBlank).distinct().sorted()
        val title=groupLabel()
        a.choices(title,values.map{it.ifBlank{"All "+title}}){group=values[it];division="";filter()}
    }
    private val divisions=control("division","Division"){
        val values=listOf("")+divisions()
        a.choices("Division",values.map{it.ifBlank{"All divisions"}}){division=values[it];filter()}
    }
    private fun groupLabel()=if(individual)"Countries" else "Conferences"
    private fun divisions()=source.filter{group.isBlank() || it.group==group}.map{it.division}.filter(String::isNotBlank).distinct().sorted()
    init{with(ui){
        tag="league-explorer";orientation=VERTICAL;setBackgroundColor(Color.BLACK)
        val pad=px(if(phone)8 else 13)
        setPadding(pad,pad,pad,pad)
        val top=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            addView(control("back","‹  Back",close),px(if(narrow)58 else 83),-1)
            addView(mark(selectedLeague),LinearLayout.LayoutParams(px(if(narrow)41 else 60),-1).apply{marginStart=px(7)})
            slot(chrome(LeagueDirectory.label(selectedLeague).uppercase(),if(narrow)20f else 27f,left),1f,8)
            addView(count.apply{fit(9f)},px(if(narrow)70 else 127),-1)
        }
        addView(top,-1,px(if(phone)46 else 43))
        val filters=a.box(false).apply{
            slot(search,1.4f)
            slot(control("reset","Reset"){group="";division="";query="";filter()},.73f,5)
            if(!grouping)slot(control("schedule","Schedule"){center.dashboardCard(2,scheduleLeague=selectedLeague)},1f,5)
        }
        val selectors=if(narrow)a.box(false) else filters
        selectors.slot(conference,1.18f,if(narrow)0 else 5)
        selectors.slot(divisions,1.15f,5)
        addView(filters,LinearLayout.LayoutParams(-1,px(if(phone)43 else 33)).apply{topMargin=px(9)})
        if(narrow)addView(selectors,LinearLayout.LayoutParams(-1,px(42)).apply{topMargin=px(4)})
        list.adapter=rows
        slot(FrameLayout(a).apply{addView(list,-1,-1);addView(message,-1,-1)},1f,6)
        filter()
    }}
    fun start(){
        val latest=a.director.follows.summary()
        if(latest!=pins){pins=latest;rows.notifyDataSetChanged()}
        if(done || load?.isActive==true)return
        if(grouping){
            source=LeagueDirectory.leagues.filter{ScheduleSports.includes(selectedLeague,it)}.map{
                ExplorerRow(Side(LeagueDirectory.label(it),it,teamId=it),detail=Scoreboards.sport(it))
            }
            done=true;filter();return
        }
        load=a.scope.launch{
            if(individual){
                val people=data.safe(emptyList<ExplorerRow>()){ExplorerDirectory.individual(data,selectedLeague)}
                ensureActive()
                if(people.isNotEmpty())source=people
            }else{
                var clubs=emptyList<Side>()
                data.safe(Unit){data.directory(selectedLeague){dir->
                    if(isActive && dir.isNotEmpty()){
                        clubs=dir
                        source=ExplorerDirectory.teams(dir,data.recent(selectedLeague,""));filter(false)
                    }
                }}
                val standings=data.safe(null as RankBook?){data.rankings(selectedLeague,"")}
                ensureActive()
                val merged=ExplorerDirectory.teams(clubs,standings)
                if(merged.isNotEmpty())source=merged
            }
            done=true
            filter(false,true)
        }
    }
    fun stop(){load?.cancel();load=null}
    private var returnSchedule=false
    fun savePlace(){
        returnSchedule=findFocus()?.tag=="explorer-schedule"
        val cell=list.findFocus()?.let{list.findContainingItemView(it)}
        if(cell!=null)savedKey=cell.tag.toString()
    }
    fun restorePlace(){
        if(ui.phone)return
        if(returnSchedule && findViewWithTag<View>("explorer-schedule")?.requestFocus()==true)return
        val at=visible.indexOfFirst{"explorer-item-"+it.key==savedKey}
        if(at<0){if(!hasFocus())search.requestFocus();return}
        focusAt(at)
    }
    private fun focusAt(index:Int){
        val view=grid.findViewByPosition(index)
        if(view!=null && view.requestFocus())return
        list.scrollToPosition(index)
        androidx.core.view.OneShotPreDrawListener.add(list){
            if(isAttachedToWindow && isShown)grid.findViewByPosition(index)?.requestFocus()
        }
    }
    private fun filter(reset:Boolean=true,complete:Boolean=done){
        val was=list.findFocus()?.let{list.findContainingItemView(it)?.tag}
        val previous=visible
        visible=source.filter{
            (group.isEmpty() || group==it.group) && (division.isEmpty() || division==it.division) &&
                (query.isEmpty() || it.side.name.contains(query,true) || it.side.short.contains(query,true) || it.side.aliases.any{n->n.contains(query,true)})
        }
        count.text=visible.size.toString()+" "+label
        conference.visibility=if(source.any{it.group.isNotBlank()})VISIBLE else GONE
        divisions.visibility=if(divisions().isNotEmpty())VISIBLE else GONE
        if(ui.narrow)(conference.parent as? View)?.visibility=if(conference.visibility==VISIBLE || divisions.visibility==VISIBLE)VISIBLE else GONE
        conference.text=group.ifBlank{groupLabel()+"  ▾"}
        divisions.text=division.ifBlank{"Division  ▾"}
        search.text=query.ifBlank{"Search "+label}
        for(v in listOf(search,conference,divisions))v.contentDescription=v.text
        message.visibility=if(visible.isEmpty())VISIBLE else GONE
        message.text=when{
            source.isNotEmpty()->"No matching "+label.lowercase()
            !complete->"Loading "+label.lowercase()+"…"
            else->"Directory unavailable. Select to retry."
        }
        if(source.isEmpty() && complete)ui.action(message,"Retry",5){done=false;filter(false,false);start()}
        else{message.isFocusable=false;message.isClickable=false}
        if(previous!=visible)rows.notifyDataSetChanged()
        if(reset)list.scrollToPosition(0)
        if(!ui.phone){
            val index=visible.indexOfFirst{"explorer-item-"+it.key==was}
            if(index>=0)focusAt(index)
            else if(visible.isEmpty() && !hasFocus())search.requestFocus()
            else if(visible.isNotEmpty() && (reset || !hasFocus() || previous.isEmpty() && search.hasFocus()))focusAt(0)
        }
    }
    private inner class Cell(val cell:LinearLayout):RecyclerView.ViewHolder(cell){
        val logo=ImageView(a).apply{scaleType=ImageView.ScaleType.FIT_CENTER}
        val name=ui.line("",15.6f,true,align=ui.left)
        val detail=ui.line("",11.8f,false,align=ui.left,color=ui.silver)
        val stat=ui.line("",13f,true,color=ui.gold)
        init{with(ui){
            val space=px(3)
            cell.layoutParams=RecyclerView.LayoutParams(-1,px(if(phone)70 else 62)).apply{setMargins(space,space,space,space)}
            cell.gravity=Gravity.CENTER_VERTICAL;cell.background=glass(5);cell.setPadding(px(7),px(6),px(6),px(6))
            cell.addView(logo,px(45),-1)
            cell.slot(a.box().apply{slot(name.fit(11f),1.3f);slot(detail.fit(9f))},1f,7)
            cell.addView(stat.apply{fit(9f)},px(58),-1)
            action(cell,"",6){
                val item=visible.getOrNull(bindingAdapterPosition)?:return@action
                savedKey=cell.tag.toString()
                when{
                    grouping->openLeague(item.key)
                    individual->android.app.AlertDialog.Builder(a).setTitle(item.side.name)
                        .setMessage(item.detail.ifBlank{selectedLeague}).setPositiveButton("Close",null).show()
                    else->center.dashboardTeam(selectedLeague,item.side)
                }
            }
        }}
        fun bind(item:ExplorerRow){
            val team=item.side
            cell.tag="explorer-item-"+item.key
            val key=if(grouping)item.key else selectedLeague
            a.logoLoader.bind(logo,team.logo,SportsMarks.forLeague(key))
            name.text=team.name
            detail.text=if(grouping || individual)item.detail.lineSequence().firstOrNull().orEmpty().ifBlank{key}
                else listOf(item.group,item.division).filter{it.isNotBlank()}.joinToString("  ·  ").ifBlank{key}
            stat.text=if(grouping || individual)"›" else (if(pins.has(key,team))"★  " else "")+team.record
            cell.contentDescription=listOf(name.text,detail.text,stat.text).joinToString(", ")
        }
    }
    var openLeague:(String)->Unit={}
}
