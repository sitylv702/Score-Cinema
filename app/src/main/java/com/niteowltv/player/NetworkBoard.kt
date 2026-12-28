package com.niteowltv.player

import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import java.util.Calendar
import kotlinx.coroutines.*

internal class NetworkBoard(host:NetworkScreen):NetworkPage(host,2,"SCOREBOARD & SCHEDULE",""){
    private val tabs=listOf("Live Now","Today","Upcoming","Results","Calendar")
    private val all=SportsFollows.ALL
    private val following=EliteLeagueMenu.TEAMS
    private val favorites=EliteLeagueMenu.LEAGUES
    private var primary=saved("tab","Today")
    var league=EliteLeagueMenu.restore(saved("league",all));private set
    private var day=""
    private var teamsOnly=false
    private var detail:HomeEvent?=null
    private var yearMonth=Calendar.getInstance(GameCalendar.zone).apply{
        timeInMillis=saved("calendar-"+ScheduleDates.key(host.now())).toLongOrNull()?:GameCalendar.shift(host.now(),0)
        set(Calendar.DAY_OF_MONTH,1)
    }
    private val month get()=GameCalendar.format(yearMonth.timeInMillis,"yyyyMM")
    private var extra=emptyList<HomeEvent>()
    private var pending=false
    private var partial=false
    private val pins get()=host.follows.summary()
    private val upcoming get()=primary=="Upcoming"
    private val calendar get()=primary=="Calendar"
    private val results get()=primary=="Results"
    var monthLayout:(Boolean)->Unit={}
    fun mount(choice:String){
        league=choice
        awaken()
        fetch()
    }
    fun chooseLeague(value:String){
        if(league==value)return
        league=value;detail=null;teamsOnly=false;day=""
        remember("league",league)
        fetch()
    }
    fun closeDetail():Boolean{
        if(detail==null)return false
        detail=null;redraw(returnItem);return true
    }
    private var returnItem:String?=null
    private data class Id(val league:String,val fight:Boolean,val event:String)
    private fun HomeEvent.key():Id{
        val scope=SportsFollows.leagueId(league)
        val ref=game?.id?.removePrefix(game.league+"/")?:id
        return Id(scope,fight,ref)
    }
    private var current=emptyMap<Id,HomeEvent>()
    private val bindings=mutableMapOf<Id,(HomeEvent)->Unit>()
    private var priorPins=pins
    private var previousWait=false
    private fun sameTeams(a:Match?,b:Match?):Boolean{
        if(a==null || b==null)return a==b
        fun same(x:Side,y:Side)=x.name==y.name && x.short==y.short && x.logo==y.logo && x.teamId==y.teamId && x.record==y.record
        return same(a.first,b.first) && same(a.second,b.second)
    }
    override fun update(){
        if(asleep)return
        detail?.let{old->
            val fresh=host.rows.find{it.key()==old.key()}?:return
            if(old!=fresh){detail=fresh;redraw()}
            return
        }
        if(priorPins!=pins && league in setOf(following,favorites)){fetch();return}
        if(previousWait && !host.waiting && host.rows.isEmpty() && league==all &&
            primary in listOf("Today","Live Now") && !pending){fetch();return}
        val next=events().associateBy{it.key()}
        if(priorPins!=pins || next.keys!=current.keys || next.isEmpty() && previousWait!=host.waiting ||
            next.any{(id,e)->val old=current.getValue(id)
                e.start!=old.start || e.phase!=old.phase || e.live!=old.live || e.title!=old.title || !sameTeams(e.game,old.game)}){
            redraw();return
        }
        // A status change can change sorting priority. Keep an already displayed matchup
        // in its slot until the user switches views or list membership actually changes.
        val old=current
        current=next
        for((id,e) in next)if(e!=old[id])bindings[id]?.invoke(e)
    }
    private var historyDate:Long?=null
    private var nflSeason:Int?=null
    private var weeks=emptyList<NflWeek>()
    private var week:NflWeek?=null
    private val football get()=(results || upcoming) && league=="NFL"
    private val labels=object:LinkedHashMap<Long,String>(256,.75f,true){
        override fun removeEldestEntry(e:MutableMap.MutableEntry<Long,String>?)=size>4096
    }
    private fun local(t:Long)=labels.getOrPut(t){ScheduleDates.key(t)}
    private var task:Job?=null
    private var revision=0L
    private fun period(offset:Int){
        yearMonth.add(Calendar.MONTH,offset)
        remember("calendar-"+ScheduleDates.key(host.now()),yearMonth.timeInMillis.toString())
        day=""
        fetch()
    }
    private fun category(l:String,p:SportsFollows.Selections)=when(league){
        all->true
        favorites->p.favoriteLeague(l)
        following->p.mayHaveTeam(l)
        "Boxing"->boxing(l)
        else->ScheduleSports.includes(league,SportsFollows.leagueId(l))
    }
    private fun boxing(l:String)=DirectorPreferences.sport(l)=="Boxing" || ScheduleSports.group(l)=="Boxing"
    private fun resultRange(now:Long)=historyDate?.let{it to it}?: (GameCalendar.shift(now,-13) to now)
    // The calendar's day, month-wide and team controls operate on the same in-memory month.
    private fun fetch(){
        task?.cancel();dayTask?.cancel()
        val token=++revision
        partial=false;pending=false
        if(football){fetchWeek(token);return}
        extra=emptyList()
        val now=host.now()
        val observed=!calendar && !results && !upcoming && host.center.observes(now)
        if(observed && league==all && (host.waiting || host.rows.isNotEmpty())){redraw();return}
        val (first,last)=when{
            calendar->yearMonth.timeInMillis.let{it to GameCalendar.shift(it,yearMonth.getActualMaximum(Calendar.DAY_OF_MONTH)-1)}
            results->resultRange(now)
            upcoming->GameCalendar.shift(now,0) to GameCalendar.shift(now,7)
            else->now to now
        }
        val p=pins
        val leagues=(p.leagues+p.keys.map{it.substringBefore('|')}+Scoreboards.feeds.keys)
            .filter{it in Scoreboards.feeds && category(it,p)}
        // An active Today observer can still be missing entire leagues. Request
        // only those absent from the current local day via the shared window cache.
        val present=if(observed)host.rows.filter{local(it.start)==local(now)}.mapTo(hashSetOf()){it.league} else emptySet()
        val requested=leagues.filterNot{it in present}
        val byLeague=linkedMapOf<String,List<HomeEvent>>()
        val allowed=leagues.toSet()
        for(l in leagues)host.data.cached(l,first,last)?.let{games->
            byLeague[l]=games.map{ScoreVerification.snapshot(it,it.verifiedAt,now).asEvent(now)}
        }
        extra=byLeague.values.flatten()
        pending=leagues.isNotEmpty()
        redraw()
        if(!pending)return
        task=launch{
            var lastDraw=0L
            val known=host.data.accepted(first,last,allowed).groupBy{it.league}
            if(!isActive || token!=revision)return@launch
            for((l,rows) in known)byLeague[l]=(byLeague[l].orEmpty()+rows.map{it.asEvent(now)})
            if(known.isNotEmpty()){extra=byLeague.values.flatten();if(detail==null)redraw()}
            coroutineScope{
                for(l in requested)this.launch child@{
                    val matches=try{host.data.month(l,first,last)}
                        catch(e:CancellationException){ensureActive();null}catch(_:Exception){null}
                    if(!isActive || token!=revision)return@child
                    if(matches==null){partial=true;return@child}
                    if(calendar && host.data.capped(l,month))partial=true
                    val stamp=host.now()
                    val rows=if(matches.size<32)matches.map{ScoreVerification.snapshot(it,it.verifiedAt,stamp).asEvent(stamp)} else withContext(Dispatchers.Default){
                        matches.map{ScoreVerification.snapshot(it,it.verifiedAt,stamp).asEvent(stamp)}
                    }
                    val combined=if(known[l].isNullOrEmpty())rows else rows+known.getValue(l).map{it.asEvent(now)}
                    if(byLeague[l]==combined)return@child
                    byLeague[l]=combined
                    val t=android.os.SystemClock.elapsedRealtime()
                    if(rows.isNotEmpty() && (lastDraw==0L || t-lastDraw>900L)){
                        extra=byLeague.values.flatten()
                        lastDraw=t.coerceAtLeast(1)
                        if(detail==null)redraw()
                    }
                }
            }
            if(isActive && token==revision){
                extra=byLeague.values.flatten();pending=false
                if(detail==null)redraw()
            }
        }
    }
    private fun fetchWeek(token:Long){
        val now=host.now()
        pending=true
        val selected=week
        fun convert(rows:List<Match>)=rows.filter{it.league=="NFL"}.map{ScoreVerification.snapshot(it,it.verifiedAt,now).asEvent(now)}
        extra=convert(selected?.let{host.data.saved(it)}.orEmpty())
        redraw()
        task=launch{
            try{
                if(weeks.isEmpty()){
                    weeks=host.data.weeks(nflSeason).orEmpty()
                    if(!isActive || token!=revision)return@launch
                }
                val w=selected?:NflCalendar.applicable(weeks,now)
                if(w==null){partial=true;return@launch}
                week=w
                host.data.saved(w)?.let{extra=convert(it);redraw()}
                val games=host.data.results(w)
                if(!isActive || token!=revision)return@launch
                if(games==null)partial=true else extra=convert(games)
                // Before kickoff the current NFL week contains no finals. A
                // manual week selection must always stay on the chosen week.
                if(selected==null && results && extra.none{it.phase==2}){
                    val prior=weeks.lastOrNull{it.start<w.start && it.end<=now}
                    if(prior!=null){
                        val last=host.data.results(prior)?:host.data.saved(prior)
                        if(!isActive || token!=revision)return@launch
                        if(last!=null && last.any{it.state=="post"}){week=prior;extra=convert(last)}
                    }
                }
            }catch(e:CancellationException){ensureActive();partial=true}
            catch(_:Exception){partial=true}
            finally{if(isActive && token==revision){pending=false;redraw()}}
        }
    }
    private fun setWeek(value:NflWeek){
        week=value;fetch()
    }
    private fun season(year:Int?){
        nflSeason=year;weeks=emptyList();week=null;fetch()
    }
    private fun historyControls():View{
        if(!football){
            fun change(t:Long?){historyDate=t;fetch()}
            val date=historyDate?:host.now()
            return bar("result-days",listOf(
                control("‹  Previous day","result-prev"){change(GameCalendar.shift(date,-1))},
                control(historyDate?.let{GameCalendar.format(it,"MMM d, yyyy")}?:"Choose date","result-date",drop=true){
                    ScheduleDates.pick(a,date){if(it<=GameCalendar.shift(host.now(),0))change(it)else a.message("Select today or an earlier day")}
                },
                control("Next day  ›","result-next"){
                    val next=GameCalendar.shift(date,1)
                    if(next<=GameCalendar.shift(host.now(),0))change(next)else a.message("Already at today")
                },
                control("Last 14 days","result-recent"){change(null)}
            ),134)
        }
        val selected=week
        val currentYear=GameCalendar.format(host.now(),"yyyy").toInt()
        val years=(currentYear downTo 1999).map{it.toString()}
        val phases=weeks.distinctBy{it.type}
        val group=weeks.filter{it.type==selected?.type}
        fun move(delta:Int){
            val i=weeks.indexOf(selected)
            if(i>=0 && i+delta in weeks.indices)setWeek(weeks[i+delta])
            else a.message("Choose another season")
        }
        return bar("nfl-week-controls",listOf(
            picker((selected?.year?:nflSeason)?.toString()?:"Season","nfl-season",years,(selected?.year?:nflSeason?:currentYear).toString()){season(it.toInt())},
            picker(selected?.section?:"Season type","nfl-phase",phases.map{it.section},selected?.section.orEmpty()){name->
                phases.find{it.section==name}?.let(::setWeek)
            },
            control(if(phone)"‹  Previous Week" else "‹ Prev","nfl-previous"){move(-1)},
            picker(selected?.label?:"Week","nfl-week",group.map{it.label},selected?.label.orEmpty()){name->
                group.find{it.label==name}?.let(::setWeek)
            },
            control(if(phone)"Next Week  ›" else "Next ›","nfl-next"){move(1)},
            control(if(phone)"Current Week" else "Current","nfl-current"){season(null)}
        ),158)
    }
    private fun select(t:String,l:String=league){
        if(t==primary && league==l && day=="" && detail==null && !teamsOnly && !partial)return
        if(t!=primary)week=null
        primary=t;league=l;day="";detail=null;teamsOnly=false
        remember("tab",primary);remember("league",league);fetch()
    }
    override fun favoritesChanged(){if(league==favorites || league==following)fetch() else redraw()}
    private fun events():List<HomeEvent>{
        val now=host.now()
        val p=pins
        val today=local(now)
        val start=if(results)local(resultRange(now).first) else ""
        val end=if(results)local(resultRange(now).second) else ""
        // League + provider event ID avoids cross-sport collisions. Never let an
        // old pregame row mask a newer verified result from a range response.
        val merged=linkedMapOf<Id,HomeEvent>()
        val source=if(football){
            val ids=extra.mapTo(hashSetOf()){it.key()}
            extra+host.rows.filter{it.key() in ids}
        }else host.rows+host.center.networkFights()+extra
        for(e in source){
            if(!category(e.league,p) || ((league==following || teamsOnly) && !p.team(e)))continue
            val old=merged[e.key()]
            if(old==null || old.phase==2 && e.phase==2 && old.score.isBlank() && e.score.isNotBlank() ||
                old.phase!=2 && (e.phase==2 || !old.live && e.live ||
                old.phase==e.phase && (e.game?.verifiedAt?:0)>(old.game?.verifiedAt?:0)))merged[e.key()]=e
        }
        val filtered=merged.values.filter{e->
            val key=local(e.start)
            when(primary){
                "Live Now"->e.live
                "Today"->key==today || e.live
                "Upcoming"->e.phase==1 && (e.start>now || (e.game?.dateOnly==true || e.combat?.dateOnly==true) && key==today) &&
                    (e.canBrowseEarly() || e.game?.state=="pre" || e.combat?.state=="UPCOMING" || e.game==null && e.combat==null)
                "Results"->e.phase==2 && (e.game?.state=="post"||e.combat?.state=="FINAL") && (football || key in start..end)
                else->key.startsWith(month)
            }
        }
        return if(upcoming || results || calendar)filtered.sortedBy{it.start} else p.rank(filtered)
    }
    private var dayTask:Job?=null
    private fun showDay(key:String,focus:String){
        day=key;redraw(focus)
        dayTask?.cancel()
        val token=revision
        val date=GameCalendar.shift(yearMonth.timeInMillis,key.takeLast(2).toInt()-1)
        val missing=Scoreboards.feeds.keys.filter{category(it,pins) && host.data.capped(it,key)}
        if(missing.isEmpty())return
        dayTask=launch{
            for(l in missing){
                val games=host.data.month(l,date,date)?:continue
                if(!isActive || token!=revision || day!=key)return@launch
                val stamp=host.now()
                extra=extra+games.map{it.asEvent(stamp)}
                if(detail==null)redraw()
            }
        }
    }
    private fun monthPane(rows:List<HomeEvent>):View=col().apply{
        background=glass()
        setPadding(px(6),px(5),px(6),px(4))
        fixed(row().apply{
            fixed(control("‹","prev-month"){period(-1)},44)
            part(metal(GameCalendar.format(yearMonth.timeInMillis,"MMMM yyyy"),16f,Gravity.CENTER))
            fixed(control("›","next-month"){period(1)},44)
        },if(phone)46 else 31)
        fixed(row().apply{for(d in listOf("S","M","T","W","T","F","S"))part(label(d,12f,true))},21)
        val offset=yearMonth.get(Calendar.DAY_OF_WEEK)-1
        val grouped=rows.groupBy{local(it.start)}
        for(week in 0..5)part(row().apply{
            for(col in 0..6){
                val n=1+week*7+col-offset
                val key=month+n.toString().padStart(2,'0')
                val items=grouped[key].orEmpty()
                if(n !in 1..yearMonth.getActualMaximum(Calendar.DAY_OF_MONTH))part(Space(a))else part(col().apply{
                    part(label(if(key==day)"✓ $n" else n.toString(),14f,true))
                    if(items.isNotEmpty())part(label("● "+items.size,10.5f,true,Gravity.CENTER,if(items.any{it.live})0xff76e4ae.toInt() else silver))
                    else if(partial || pending)part(label(if(pending)"…" else "?",10.5f,true))
                    val count=if(items.isEmpty() && (pending || partial))"coverage unavailable" else items.size.toString()+" events"
                    tap("day-"+n,"Day "+n+", "+count){showDay(key,"day-"+n)}
                    isSelected=key==day
                })
            }
        })
        fixed(row().apply{
            part(control(if(day.isEmpty())"✓ Entire Month" else "Entire Month","whole-month"){day="";redraw("whole-month")})
            part(control("Today","today-calendar"){
                val prior=month
                yearMonth.timeInMillis=GameCalendar.shift(host.now(),0)
                yearMonth.set(Calendar.DAY_OF_MONTH,1);remember("calendar-"+ScheduleDates.key(host.now()),"")
                day=local(host.now())
                if(month!=prior)fetch() else showDay(day,"today-calendar")
            },1f,4)
        },if(phone)45 else 29,3)
        fixed(control(if(teamsOnly)"Show all teams" else "Favorite Teams only","pinned-only"){
            teamsOnly=!teamsOnly;redraw("pinned-only")
        },if(phone)45 else 28,3)
    }
    private fun inspect(e:HomeEvent,rail:List<HomeEvent>){
        if(EventLabels.watchable(e))host.center.dashboardEvent(e,rail.filter(EventLabels::watchable))
        else{
            detail=e;redraw("back-games")
            if(e.canBrowseEarly())a.earlyBroadcasts(e)
        }
    }
    private fun badge(e:HomeEvent)=when{
        e.live->"LIVE"
        e.game?.state=="post" || e.combat?.state=="FINAL"->"FINAL"
        e.game?.state in setOf("unconfirmed","postponed","delayed","cancelled","replay","in")->if(e.game?.state=="in")"LAST UPDATE" else e.game?.state.orEmpty().uppercase()
        e.start<=host.now()->"SCHEDULED"
        else->"UPCOMING"
    }
    private fun compact(seed:HomeEvent):View{
        val key=seed.key()
        val e=current[key]?:seed
        val g=e.game
        val tight=calendar && !phone
        val score=label("",if(tight)13f else 15f,true)
        val status=label("",12.5f,true)
        val channel=label("",11.8f,true,Gravity.CENTER,silver)
        val row=row().apply{
            if(g!=null && g.second.name.isNotBlank()){
                fun side(s:Side){
                    val badge=mark(s)
                    (badge as ViewGroup).getChildAt(0).visibility=View.GONE
                    fixed(badge,if(tight)21 else 28)
                    part(label(s.dayShort(),13.4f,true),1f,2)
                }
                side(g.first);part(score,1.62f);side(g.second)
            }else part(label(e.shortTitle.ifBlank{e.title},13f,true,start),4.6f)
        }
        val info=row().apply{part(status,2.1f);part(channel,1.4f,2)}
        val line=if(tight)col().apply{part(row,1.35f);part(info)} else row().apply{part(row,57f);part(info,43f,3)}
        line.background=glass(8,true)
        line.setPadding(px(5),px(1),px(4),px(1))
        val tag="event-"+e.id
        line.tap(tag,e.title){
            val fresh=current[key]?:return@tap
            returnItem=tag
            inspect(fresh,current.values.filter{day.isBlank()||local(it.start)==day})
        }
        fun bind(fresh:HomeEvent){
            val label=when{
                fresh.live->fresh.timeLabel.ifBlank{"LIVE"}
                fresh.phase==2->fresh.timeLabel.ifBlank{"Final"}
                fresh.game?.dateOnly==true || fresh.combat?.dateOnly==true->"Time TBA"
                badge(fresh)!="UPCOMING"->badge(fresh)
                else->GameCalendar.format(fresh.start,"h:mm a")
            }
            val points=fresh.score.ifBlank{"vs"}
            if(score.text.toString()!=points)score.text=points
            if(status.text.toString()!=label)status.text=label
            if(channel.text.toString()!=fresh.network)channel.text=fresh.network
            status.setTextColor(if(fresh.live)0xff8deba6.toInt() else white)
            line.contentDescription=listOf(fresh.league,fresh.title,points,label,fresh.network).filter{it.isNotEmpty()}.joinToString(", ")
        }
        bind(e)
        bindings[key]=::bind
        return FrameLayout(a).apply{setPadding(0,px(2),0,px(2));addView(line,-1,-1)}
    }
    private fun detailPanel(e:HomeEvent):View=col().apply{
        background=glass(17,true);gravity=Gravity.CENTER
        setPadding(px(16),px(9),px(16),px(10))
        fixed(label(e.league+"   /   "+GameCalendar.format(e.start,"EEE, MMM d, yyyy"),16f,true),34)
        fixed(metal(e.title,24f,Gravity.CENTER),48)
        val g=e.game
        if(g!=null){
            part(row().apply{part(mark(g.first));part(label(e.score.ifBlank{"vs"},29f,true));part(mark(g.second))})
            g.context?.venue?.takeIf{it.isNotBlank()}?.let{fixed(label(it,14f),27)}
        }
        else part(label(e.combat?.venue.orEmpty(),16f))
        fixed(label(listOf(e.status,e.network).filter(String::isNotBlank).joinToString("  •  "),16f,true),37)
        val buttons=mutableListOf(control("Back","back-games"){closeDetail()})
        if(e.live)buttons+=control("Watch Live"){host.center.dashboardEvent(e,events())}
        else if(g!=null && g.state=="pre" && !g.dateOnly && g.start>host.now())buttons+=control("Reminder"){GameAlert.show(a,e)}
        else if(g!=null && g.state=="post")buttons+=control("Highlights"){a.directorHighlights(TeamHighlights(g.league,g.first.name,g.first.short))}
        fixed(bar("event-actions",buttons),if(phone)48 else 37)
    }
    private fun listings(events:List<HomeEvent>):View{
        val visible=events.filter{day.isEmpty()||local(it.start)==day}
        val unavailable=partial || !calendar && !upcoming && !results && host.center.scheduleIncomplete
        if(visible.isEmpty()){
            val message=pins.missing(league)?:when{
                teamsOnly && pins.count==0->"No favorite teams selected"
                pending || host.waiting && (primary=="Today" || primary=="Live Now")->"Updating schedule…"
                unavailable->"Provider data temporarily unavailable"
                league==favorites || league==following || teamsOnly->"No games matching this filter"
                primary=="Live Now"->"No live games"
                results->"No completed games"
                else->"No games scheduled"
            }
            return label(message,14f,true).apply{maxLines=3}
        }
        // Group contiguous dates. An in-game score tick never rebinds an image or a row.
        val today=primary=="Today" || primary=="Live Now"
        val sorted=when{
            today->visible.sortedWith(compareBy<HomeEvent>{if(it.live)0 else it.phase}.thenBy{it.start})
            results && !football->visible.sortedByDescending{it.start}
            else->visible
        }
        val groups=sorted.groupBy{e->if(today)when{
            e.live->"LIVE NOW"
            e.phase==2->"FINAL SCORES"
            else->"SCHEDULE"
        }else GameCalendar.format(e.start,"EEE, MMM d").uppercase()}
        val items=mutableListOf<Pair<String,HomeEvent?>>()
        for((title,games) in groups){
            val heading=if(title=="SCHEDULE" && games.all{it.start>host.now()})"UPCOMING GAMES" else title
            items+=heading+"  ("+games.size+")" to null
            for(e in games)items+=e.league to e
        }
        val tight=calendar && !phone
        val multi=league !in Scoreboards.feeds
        val list=RecyclerView(a).apply{
            tag="games-$primary-$league-$month-$day-$teamsOnly"
            layoutManager=androidx.recyclerview.widget.LinearLayoutManager(a);itemAnimator=null;isFocusable=false
            isVerticalScrollBarEnabled=true
            adapter=object:RecyclerView.Adapter<RecyclerView.ViewHolder>(){
                override fun getItemCount()=items.size
                override fun getItemViewType(i:Int)=if(items[i].second==null)0 else 1
                override fun onCreateViewHolder(p:ViewGroup,type:Int)=object:RecyclerView.ViewHolder(FrameLayout(a).apply{
                    layoutParams=RecyclerView.LayoutParams(-1,px(if(type==0)if(phone)29 else 23 else if(tight || phone)48 else 33))
                }){}
                override fun onBindViewHolder(h:RecyclerView.ViewHolder,i:Int){
                    val (title,e)=items[i]
                    val box=h.itemView as FrameLayout
                    (box.tag as? Id)?.let{bindings.remove(it)}
                    box.removeAllViews();box.tag=e?.key()
                    val item=when{
                        e==null->label(if(title.startsWith("LIVE"))"●  "+title else title,13f,true,start,
                            if(title.startsWith("LIVE"))0xffffaaa8.toInt() else white,true)
                        multi && !tight->row().apply{fixed(label(title,10.5f,true,Gravity.CENTER,silver),38);part(compact(e),1f,3)}
                        else->compact(e)
                    }
                    box.addView(item,-1,-1)
                }
            }
        }
        return col().apply{
            if(unavailable || pending)fixed(label(if(pending)"Updating schedule…" else "Partial schedule • Provider unavailable",11f,false,start,silver),16)
            part(list)
        }
    }
    override fun content():View{
        monthLayout(calendar && detail==null)
        detail?.let{return detailPanel(it)}
        val events=events()
        bindings.clear();current=events.associateBy{it.key()};priorPins=pins;previousWait=host.waiting
        return col().apply{
            background=glass(16,true)
            setPadding(px(9),px(5),px(9),px(6))
            fixed(row().apply{
                fixed(ui.icon(1),23)
                val prefix=if(league in Scoreboards.feeds)league.uppercase()+" " else ""
                part(metal(prefix+"SCHEDULE & SCOREBOARD",17f),1f,7)
            },if(phone)35 else 24)
            fixed(bar("board-primary",tabs.map{t->control(if(primary==t)"✓ $t" else t,"score-"+t){select(t)}.apply{isSelected=primary==t}},112,4),if(phone)43 else 27,3)
            if(results || football)fixed(historyControls(),if(phone)44 else 30,5)
            if(calendar && phone){
                part(monthPane(events),62f,4)
                part(listings(events),38f,4)
            }else part(row().apply{
                if(calendar)part(monthPane(events),46f)
                part(listings(events),54f,if(calendar)6 else 0)
            },1f,4)
        }
    }
}
