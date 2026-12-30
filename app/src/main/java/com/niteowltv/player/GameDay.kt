package com.niteowltv.player

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.*
import android.widget.*
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest

internal class GameDay(private val host:PlayerActivity,private val categorySource:()->Map<String,List<Station>>,
    private val leave:(String?)->Unit,private val navigate:(String)->Unit,private val refreshGuide:()->Unit,private val requestListings:(List<Station>)->Unit) {
    private val categories get()=categorySource()
    private val board=GameBoard(host)
    private val list=ListView(host)
    private val preview=PlayerView(host).apply{useController=false}
    private val caption=host.liveText("",19)
    private val heading=host.liveText("",27)
    private val info=host.liveText("",22)
    private val state=host.liveText("",19)
    private val empty=host.liveText("Loading schedules…",22)
    private val dateButtons=mutableListOf<TextView>()
    private lateinit var fullscreenAction:View
    private var day=ScheduleDates.dayAt(host.intent.getLongExtra(ScheduleDates.EXTRA,System.currentTimeMillis()),0)
    private var anchor=day
    private var requested=host.intent.getStringExtra("home-event-id")
    private var selected:String?=null
    private var source:Station?=null
    private var sessionGame:Match?=null
    private var finalExpiry:Job?=null
    private var navigating=false
    private var airs=listOf<Airing>()
    private var slate=Slate(emptyList(),0,false)
    private var rows=listOf<Pair<String,Match?>>()
    private val store by lazy{ScheduleStore(host.cacheDir)}
    private var sport="All Sports"
    private var league:String?=null
    fun rankedCategory()=league?:sport
    private var combat=emptyList<Match>()
    private var fightsJob:Job?=null
    private val fights by lazy{FightStore(host)}
    private fun filterMenu(){
        val leagues=(Scoreboards.feeds.keys+combat.map{it.league}+epg.map{it.league}).distinct()
        val sports=listOf("All Sports")+leagues.map(ScheduleSports::family).distinct().sorted()
        host.choices("Sport",sports){index->
            val choice=sports[index]
            if(index==0){sport=choice;league=null;render()}
            else{
                val options=listOf("All "+choice)+leagues.filter{Scoreboards.sport(it)==choice}.sorted()
                host.choices(choice,options){n->sport=choice;league=options[n].takeIf{n>0};render()}
            }
        }
    }
    private var loading=true
    private var lookup:Job?=null
    private var loop:Job?=null
    private var guideWork:Job?=null
    private var indexing:Job?=null
    private var indexedLineup:List<Station>?=null
    private var namedIndex=emptyList<GameBroadcasts.NamedFeed>()
    private var matches=emptyMap<String,List<Airing>>()
    private var feeds=emptyMap<String,List<Station>>()
    private data class BroadcastMemo(val event:Match,val air:List<Airing>,val feeds:List<Station>)
    private var priorListings:List<Airing>?=null
    private var priorChannels:List<Station>?=null
    private var priorGuide:Map<String,List<Show>>?=null
    private var priorMinute=0L
    private var broadcastMemo=emptyMap<String,BroadcastMemo>()
    private var manual:Station?=null
    private var pending:Job?=null
    private var epg=listOf<Match>()
    private var fullscreen=false
        set(value){field=value;CuratedRefresh.playbackChanged()}
    val quickAvailable get()=fullscreen
    fun matchForDirector()=current()
    fun channelItems()=current()?.let(::verified).orEmpty()
    fun stepChannel(step:Int){
        val choices=current()?.let{verified(it)}.orEmpty()
        if(choices.isEmpty())return
        val index=choices.indexOf(source)
        quickTune(choices[(index+step).coerceIn(choices.indices)])
    }
    fun quickTune(s:Station){pending?.cancel();source=s;host.tune(s)}
    private var ended=false
    private class TeamMark(host:PlayerActivity):ImageView(host){var badge:String?=null}
    private val adapter=object:BaseAdapter(){
        override fun getCount()=rows.size
        override fun getItem(i:Int)=rows[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun areAllItemsEnabled()=false
        override fun isEnabled(i:Int)=rows[i].second!=null
        override fun getView(i:Int,old:View?,parent:ViewGroup):View{
            val row=old as? LinearLayout?:host.box(false).apply{
                gravity=Gravity.CENTER_VERTICAL
                for(n in 0..1){addView(TeamMark(host),LinearLayout.LayoutParams(host.dp(31),host.dp(26)));addView(host.liveText("",20).apply{isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END},host.weighted(false))}
                addView(host.liveText("",17),host.weighted(false,1.3f))
            }
            val (label,g)=rows[i];row.minimumHeight=(host.resources.displayMetrics.heightPixels*.047f).toInt().coerceAtLeast(host.dp(24))
            row.background=liveShape(if(g==null)Signature.raised else if(g.id==selected)Signature.raised else Signature.surface,if(g?.id==selected && g!=null)Signature.edge else Signature.edge,1)
            for(n in 0..1){val side=if(n==0)g?.first else g?.second;val logo=row.getChildAt(2*n) as TeamMark;val txt=row.getChildAt(2*n+1) as TextView
                logo.visibility=if(side?.name.isNullOrBlank())View.GONE else View.VISIBLE
                val badge=side?.logo.orEmpty()+"|"+g?.league
                if(logo.badge!=badge){
                    logo.badge=badge;host.logoLoader.bind(logo,side?.logo.orEmpty(),SportsMarks.forLeague(g?.league.orEmpty()))
                }
                val name=if(side!=null)side.short+if(g!=null && (g.state=="post" || live(g)) && side.score.isNotBlank())"  "+side.score else "" else if(n==0)label else ""
                if(txt.text!=name)txt.text=name
                txt.visibility=if(n==1 && side?.name.isNullOrBlank())View.GONE else View.VISIBLE
            }
            (row.getChildAt(4) as TextView).apply{setTextColor(when(g?.state){"in"->Signature.live;"post"->Signature.gray;else->Color.WHITE});text=g?.let{game->listOf(summary(game),game.networks.firstOrNull().orEmpty()).filter{it.isNotBlank()}.joinToString("  ")}.orEmpty();visibility=if(g==null)View.GONE else View.VISIBLE;maxLines=2}
            return row
        }
    }
    private fun summary(g:Match):String=when(g.state){
        "in"->if(live(g))"LIVE  "+g.detail else GuardianPro.last(g)
        "unconfirmed","delayed","cancelled","replay","postponed"->g.state.uppercase()+" • "+GuardianPro.last(g)
        "post"->if(g.detail.contains("final",true))g.detail.uppercase(java.util.Locale.US) else "FINAL  "+g.detail
        "epg"->when{System.currentTimeMillis()<g.start->GameCalendar.format(g.start,"h:mm a");System.currentTimeMillis()<g.end->"On guide now";else->"Listing ended"}
        else->if(g.dateOnly)"Time unconfirmed" else if(g.detail.contains(Regex("(?i)cancel|postpon|delay|TBD")))g.detail else GameCalendar.format(g.start,"h:mm a")
    }
    private fun hit(label:String,x:Int,y:Int,r:Int,b:Int,click:()->Unit):TextView{
        val v=host.liveText("",19).apply{isFocusable=true;isClickable=true;gravity=Gravity.CENTER;background=liveFocus();contentDescription=label;setOnClickListener{click()}}
        if(y>200 && label!="Date"){
            v.background=Signature.focus(host,Signature.raised,0)
            v.text=when(label){"Previous five days"->"‹";"Next five days"->"›";"Favorite channel"->"Favorite";"Match information"->"Info";else->label}
        }
        board.at(v,x,y,r,b);return v
    }
    private var categoriesPanel:SportsPanel?=null
    fun categoriesChanged(){(categoriesPanel?.list?.adapter as? BaseAdapter)?.notifyDataSetChanged()}
    fun anchor(key:String)=categoriesPanel?.anchor(key)
    fun open(fromSportsCategories:Boolean=false,scroll:Pair<Int,Int>?=null){
        host.setContentView(board);host.screen=preview
        val clock=TextClock(host).apply{timeZone=GameCalendar.zone.id;format12Hour="h:mm a '(PT)'";format24Hour="HH:mm '(PT)'";gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL;setTextColor(Color.WHITE);textSize=21f}
        clock.skylineShadow();board.at(clock,1190,3,1505,52)
        val weather=HomeWeather.display(host.getSharedPreferences("home-dashboard",0),System.currentTimeMillis())
        val date=TextClock(host).apply{timeZone=GameCalendar.zone.id;format12Hour="EEE, MMM d";format24Hour=format12Hour;gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL;setTextColor(Color.WHITE)}
        date.skylineShadow();board.at(date,1137,52,1287,90);board.at(host.liveText(if(weather.contains("unavailable",true))"Las Vegas, NV" else weather,16),1293,52,1526,90)
        lateinit var sportsTab:View
        lateinit var dayRow:View
        listOf("Home","Live TV","Sports","MultiView","Favorites","TV Guide","Search","Settings").forEachIndexed{i,name->
            val x=listOf(14,205,402,595,801,995,1188,1365)[i];val tab=hit(name,x,121,x+if(i==6)159 else 171,179){navigate(listOf("home","live",SportsCenter.MODE,"multi","favorites","timeline","search","settings")[i])}
            tab.background=SkylineButton(name,navigationTab=true)
            if(i==2)sportsTab=tab
        }
        val side=SportsPanel(host,host.logoLoader,{HighlightCatalog.sidebar(categories.keys)},{name->categories[name]?.size?.takeUnless{it==0 && (loading || !host.sportsReady())}},
            {SportsCatalog.DAY},{key->if(key==SportsCatalog.DAY)caption.requestFocus() else leave(key)})
        categoriesPanel=side
        board.at(side,8,198,385,843)
        dayRow=side.list
        dayRow.contentDescription=SportsCatalog.DAY
        if(scroll==null)side.restore(1,host.dp(40))
        if(scroll!=null)side.restore(scroll.first,scroll.second)
        side.list.setOnKeyListener{_,k,e->
            if(k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN){
                navigating=e.action==KeyEvent.ACTION_DOWN
                if(navigating)list.post{navigating=false}
            }
            e.action==KeyEvent.ACTION_DOWN && when(k){
            KeyEvent.KEYCODE_DPAD_LEFT->sportsTab.requestFocus()
            KeyEvent.KEYCODE_DPAD_RIGHT->caption.requestFocus()
            else->false
        }}
        caption.apply{isFocusable=true;gravity=Gravity.CENTER;background=liveFocus();setOnClickListener{filterMenu()}}
        caption.text="All Sports ▾";board.at(caption,632,212,944,264)
        val previousDates=hit("Previous five days",949,210,996,266){selectDate(ScheduleDates.dayAt(anchor,-5),true)}
        repeat(5){i->val x=997+i*93;dateButtons+=hit("Date",x,212,x+92,265){selectDate(ScheduleDates.dayAt(anchor,i),false)}}
        hit("Next five days",1464,211,1515,266){selectDate(ScheduleDates.dayAt(anchor,5),true)}
        board.at(list,362,284,941,804);board.at(empty,384,298,922,382)
        list.adapter=adapter;list.dividerHeight=0;list.useNavigationFocus()
        list.setOnKeyListener{_,k,e->
            if(k==KeyEvent.KEYCODE_DPAD_UP || k==KeyEvent.KEYCODE_DPAD_DOWN){
                navigating=e.action==KeyEvent.ACTION_DOWN
                if(navigating)list.post{navigating=false}
            }
            e.action==KeyEvent.ACTION_DOWN && when(k){KeyEvent.KEYCODE_DPAD_LEFT->dayRow.requestFocus();KeyEvent.KEYCODE_DPAD_RIGHT->fullscreenAction.requestFocus();KeyEvent.KEYCODE_MENU->sportsTab.requestFocus();else->false}}
        list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(p:AdapterView<*>?){}
            override fun onItemSelected(p:AdapterView<*>?,v:View?,i:Int,id:Long){if(list.hasFocus() && (source==null || navigating))rows.getOrNull(i)?.second?.let{select(it)}}
        }
        list.setOnItemClickListener{_,_,i,_->rows[i].second?.let{if(it.canBrowseEarly())host.earlyBroadcasts(it) else{select(it);choose()}}}
        board.at(preview,970,288,1517,578);board.at(heading,985,608,1508,648);board.at(info,985,648,1508,692);board.at(state,985,693,1508,735);state.background=liveFocus();state.isFocusable=true;state.setOnClickListener{choose()}
        fullscreenAction=hit("Fullscreen",978,747,1129,802){if(source==null)choose() else expand(true)}
        val favoriteAction=hit("Favorite channel",1138,747,1278,802){source?.let{host.toggle(it);host.message(if(it.key in host.favorites())"Channel added to favorites" else "Channel removed from favorites")}?:host.message("Choose an available channel first")}
        val infoAction=hit("Match information",1281,747,1390,802){current()?.let{g->AlertDialog.Builder(host).setTitle(g.league).setMessage("${g.eventTitle.ifBlank{g.first.name+" vs "+g.second.name}}\n${GameCalendar.format(g.start,"EEE, MMM d · h:mm a z")}\n${summary(g)}\n${g.networks.joinToString()}").setPositiveButton("Close",null).show()}}
        val moreAction=hit("More",1396,747,1510,802){host.choices("Game Day",listOf("Find Broadcast","Choose date","Refresh program guide","Sports Command Center")){when(it){0->current()?.let{findBroadcast(it)};1->pickDate();2->refreshGuide();3->host.director.desk.open()}}}
        val controls=listOf(fullscreenAction,favoriteAction,infoAction,moreAction)
        val path=listOf<View>(list)+controls+caption+previousDates+dateButtons
        path.forEach{if(it.id==View.NO_ID)it.id=View.generateViewId()}
        path.zipWithNext().forEach{(left,right)->left.nextFocusRightId=right.id;right.nextFocusLeftId=left.id}
        dayRow.id=View.generateViewId()
        caption.nextFocusLeftId=dayRow.id
        caption.nextFocusDownId=list.id
        caption.setOnKeyListener{_,key,event->
            if(key!=KeyEvent.KEYCODE_DPAD_DOWN || event.action!=KeyEvent.ACTION_DOWN) false
            else { if(rows.any{it.second!=null})list.requestFocus();true }
        }
        dates()
        if(fromSportsCategories || requested==null)caption.addOnLayoutChangeListener(object:View.OnLayoutChangeListener{
            override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){
                v.removeOnLayoutChangeListener(this)
                if(!v.isInTouchMode)v.requestFocus()
            }
        })
        else list.requestFocus()
        resume()
    }
    private fun dates(){
        val today=ScheduleDates.today()
        dateButtons.forEachIndexed { i,v ->
            val ms=ScheduleDates.dayAt(anchor,i)
            v.text=ScheduleDates.label(ms,today)
            v.setTextColor(if(ScheduleDates.key(ms)==ScheduleDates.key(day))Signature.gold else Signature.white)
            v.contentDescription=GameCalendar.format(ms,"EEEE, MMMM d")+if(ScheduleDates.key(ms)==ScheduleDates.key(day))", selected date" else ""
        }
    }
    private fun pickDate()=ScheduleDates.pick(host,day){selectDate(it,true)}
    private fun selectDate(value:Long,move:Boolean){day=value;guideInput=null;guideChannels=null;combat=emptyList();manual=null;feeds=emptyMap();if(move)anchor=value;selected=null;matches=emptyMap();stopVideo();epg=emptyList();airs=emptyList();slate=Slate(emptyList(),0,false);rows=emptyList();adapter.notifyDataSetChanged()
        heading.text=if(requested!=null && !loading)"Selected matchup is unavailable" else "";info.text="";state.text="";empty.visibility=View.VISIBLE;empty.text="Loading schedules…";dates();pause();resume()}
    fun guideChanged(){
        val guide=host.shows;val channels=host.lineup.channels;val date=day
        if(guideInput===guide && guideChannels===channels && guideDay==date)return
        guideWork?.cancel()
        guideWork=host.scope.launch{val (a,e)=withContext(Dispatchers.Default){val air=GameBroadcasts.candidates(channels,guide,date);air.sortedBy{it.show.start} to GameBroadcasts.guideEvents(air,date)}
            guideInput=guide;guideChannels=channels;guideDay=date
            airs=a;epg=e;render()}
    }
    private var guideInput:Map<String,List<Show>>?=null
    private var guideChannels:List<Station>?=null
    private var guideDay=0L
    fun foreground(){if(loop?.isActive!=true)resume()}
    fun resume(){if(ended)return;if(fullscreen && host.player==null)source?.let{host.tune(it)};loop?.cancel();loading=true
        fightsJob?.cancel()
        fightsJob=host.scope.launch{
            // Give the board and valid schedule cache first use of the frame.
            delay(110)
            guideChanged()
            val date=GameCalendar.format(day,"yyyyMMdd")
            CuratedRefresh.revisions(CuratedSection.FIGHTS).collectLatest{
                val incoming=withContext(Dispatchers.IO){val snapshot=fights.load(false)
                    (FightData.visible(snapshot,System.currentTimeMillis()) + snapshot.filter{it.state=="FINAL"}.distinctBy{it.id}).filter{GameCalendar.format(it.start,"yyyyMMdd")==date && it.promotion!="UFC" && it.state !in listOf("CANCELLED","POSTPONED")}.map{f->
                    val main=f.card.firstOrNull{it.section.equals("Main event",true)}
                    Match(f.id,f.promotion,f.start,main?.a?:Side(f.title,f.title,f.art),main?.b?:Side("",""),
                        when(f.state){"FINAL"->"post";"LIVE","PRELIMS LIVE","EARLY PRELIMS LIVE","MAIN CARD LIVE"->"in";"UPCOMING"->"pre";else->""},f.state,
                        listOf(f.broadcaster).filter(String::isNotBlank),eventTitle=f.title,dateOnly=f.dateOnly,verifiedAt=f.verifiedAt)
                }.distinctBy{it.id}}
                if(incoming!=combat){combat=incoming;render()}
                // A stalled fight provider must not leave an old LIVE label on screen.
                while(isActive){
                    val earliest=combat.filter{it.state=="in"}.minOfOrNull{it.verifiedAt}?:break
                    delay((earliest+GuardianPro.FRESH_MS+1-System.currentTimeMillis()).coerceAtLeast(1L))
                    val now=System.currentTimeMillis()
                    combat=combat.map{ScoreVerification.snapshot(it,it.verifiedAt,now)}
                    render()
                }
            }
        }
        loop=host.scope.launch{
            val target=day
            val priority=Scoreboards.feeds.keys.filter{it==league || league==null && Scoreboards.sport(it)==sport}.toSet()
            val cache=store.initial(target)
            if(cache!=null && cache.events.isNotEmpty()){slate=cache;render()}
            else if(rows.isNotEmpty())render()
            store.observe(target,priority){part,pending->
                if(ended || day!=target || !isActive)return@observe
                val old=slate
                val wasLoading=loading
                loading=pending
                if(wasLoading!=loading)categoriesChanged()
                slate=withContext(Dispatchers.Default){part.retaining(old,pending,System.currentTimeMillis())}
                if(slate!=old || wasLoading!=loading){
                    val updated=slate.events.associateBy{it.id}
                    val settled=old.events.size==updated.size && old.events.all{g->
                        updated[g.id]?.let{n->g.start==n.start && g.state==n.state && g.first.name==n.first.name &&
                            g.second.name==n.second.name && g.networks==n.networks}==true
                    }
                    if(settled && rows.isNotEmpty() && indexing?.isActive!=true){
                        val prior=rows
                        rows=prior.map{row->val next=updated[row.second?.id];if(next==null || next==row.second)row else row.first to next}
                        for(i in 0 until list.childCount){
                            val pos=i+list.firstVisiblePosition
                            if(pos in rows.indices && rows[pos]!==prior[pos])adapter.getView(pos,list.getChildAt(i),list)
                        }
                        updateCaption()
                        current()?.let{select(it)}
                    }else render()
                }
            }
        }
    }
    fun pause(){finalExpiry?.cancel();fightsJob?.cancel();lookup?.cancel();loop?.cancel();guideWork?.cancel();pending?.cancel();indexing?.cancel()}
    fun close(){ended=true;pause()}
    private fun render(){
        indexing?.cancel()
        if(loading && rows.isEmpty() && slate.waitingForSports() && sport=="All Sports")return
        val official=(slate.events+combat).distinctBy{it.id};val guideEvents=epg;val listings=airs
        // Publish the schedule before broadcast matching on first entry.
        if(official.isNotEmpty() && (rows.isEmpty() || rows.none{it.second?.league in Scoreboards.feeds} && slate.events.isNotEmpty()))showRows(official)
        indexing=host.scope.launch{
            val lineup=host.lineup.channels;val guide=host.shows
            val cachedNames=namedIndex.takeIf{indexedLineup===lineup}
            val names=withContext(Dispatchers.Default){cachedNames?:GameBroadcasts.namedFeeds(lineup)}
            indexedLineup=lineup;namedIndex=names
            val minute=System.currentTimeMillis()/60000
            val oldMemo=if(priorListings===listings && priorChannels===lineup && priorGuide===guide && minute==priorMinute)broadcastMemo else emptyMap()
            val nextMemo=HashMap<String,BroadcastMemo>()
            val (games,lookup,eventFeeds)=withContext(Dispatchers.Default){
                val ordered=listings
                fun after(time:Long):Int{
                    var lo=0;var hi=ordered.size
                    while(lo<hi){val mid=(lo+hi)/2;if(ordered[mid].show.start<time)lo=mid+1 else hi=mid}
                    return lo
                }
                val namedFeeds=names
                val dedicated=mutableMapOf<String,List<Station>>()
                val now=System.currentTimeMillis()
                val byId=mutableMapOf<String,List<Airing>>()
                val used=HashSet<Pair<String,Long>>()
                for(g in official+guideEvents){
                    ensureActive()
                    val signature=g.copy(first=g.first.copy(score=""),second=g.second.copy(score=""),detail="",verifiedAt=0,period=0,context=null)
                    val cached=oldMemo[g.id]
                    if(cached?.event==signature){
                        byId[g.id]=cached.air;dedicated[g.id]=cached.feeds;nextMemo[g.id]=cached
                        if(g.listing==null)cached.air.forEach{used.add(it.station.key to it.show.start)}
                        continue
                    }
                    val eligible=ordered.subList(after(g.start-5400000),after(g.start+5400001))
                    val opponents=g.teams()
                    val found=GameBroadcasts.matches(g,eligible,opponents)
                    if(g.state=="in" || GameFinish.recent(g,now) || (g.state=="pre" && GameCalendar.format(g.start,"yyyyMMdd")==GameCalendar.format(now,"yyyyMMdd")))dedicated[g.id]=namedFeeds.asSequence().filter{entry->
                        val s=entry.station
                        opponents.feed(entry) && guide[s.key].orEmpty().none{now in it.start until it.end && !FightSlots.generic(it) && found.none{a->a.station.key==s.key && a.show==it}}
                    }.map{it.station}.toList()
                    byId[g.id]=found
                    nextMemo[g.id]=BroadcastMemo(signature,found,dedicated[g.id].orEmpty())
                    if(g.listing==null)found.forEach{used.add(it.station.key to it.show.start)}
                }
                Triple(official+guideEvents.filter{it.id==requested || it.id==selected || (it.listing?.key to it.start) !in used},byId,dedicated)
            }
            priorListings=listings;priorChannels=lineup;priorGuide=guide;priorMinute=minute;broadcastMemo=nextMemo
            matches=lookup;feeds=eventFeeds
            if(GameCalendar.format(day,"yyyyMMdd")==GameCalendar.format(System.currentTimeMillis(),"yyyyMMdd") )
                host.gameDayFeeds(games.filter{live(it)}.flatMap{g->eventFeeds[g.id].orEmpty().map{it.key to g.league}}.toMap())
            showRows(games)
        }
    }
    private fun showRows(all:List<Match>){
        val watching=current()?.takeIf{source!=null}
        val now=System.currentTimeMillis()
        val games=all.filter{ScheduleSports.matchesGame(it.league,sport,league)}.toMutableList()
        val present=games.mapTo(hashSetOf()){it.id}
        for((_,old) in rows)if(old!=null && GameFinish.recent(old,now) &&
            ScheduleSports.matchesGame(old.league,sport,league) && present.add(old.id))games.add(old)
        if(watching!=null){
            val index=games.indexOfFirst{it.id==watching.id}
            if(index<0)games.add(ScoreVerification.snapshot(watching,watching.verifiedAt,now))
            else if(GameFinish.same(watching,games[index]))games[index]=ScoreVerification.reconcile(watching,games[index])
            else games[index]=watching
        }
        // Selection survives outside the adapter. A disappearing row cannot tune its neighbour.
        val owned=watching?.let{current->games.firstOrNull{it.id==current.id}?:current}
        games.removeAll{!GameFinish.listed(it,now)}
        finalExpiry?.cancel()
        val deadline=games.mapNotNull{GameFinish.deadline(it,now)}.minOrNull()
        if(deadline!=null)finalExpiry=host.scope.launch{
            delay((deadline-System.currentTimeMillis()).coerceAtLeast(1L))
            if(isActive && !ended)showRows(rows.mapNotNull{it.second})
        }
        games.sortBy{Scoreboards.sport(it.league)}
        val top=list.firstVisiblePosition;val y=list.getChildAt(0)?.top?:0
        val oldOffset=list.selectedView?.top
        val previous=rows
        rows=games.groupBy{it.league}.flatMap{(l,g)->listOf(Pair("${Scoreboards.sport(l)}  ·  $l  ·  ${g.size} ${if(g.size==1)"event" else "events"}",null))+g.sortedBy{it.start}.map{l to it}}
        val requestedGame=games.firstOrNull{it.id==requested}
        if(requestedGame!=null){requested=null;host.intent.removeExtra("home-event-id")}
        val next=owned?:if(requested!=null)null else requestedGame?:games.firstOrNull{it.id==selected}?:rows.firstNotNullOfOrNull{it.second}
        val structural=rows.size!=previous.size || rows.indices.any{i->rows[i].first!=previous[i].first || rows[i].second?.id!=previous[i].second?.id}
        if(structural)adapter.notifyDataSetChanged() else {
            for(i in 0 until list.childCount){val pos=top+i
                if(pos in rows.indices && rows[pos]!=previous[pos])adapter.getView(pos,list.getChildAt(i),list)
            }
        }
        if(requestedGame!=null)list.setSelection(rows.indexOfFirst{it.second?.id==requestedGame.id})
        else if(structural && list.hasFocus() && next!=null && next.id in games.map{it.id} && oldOffset!=null)list.setSelectionFromTop(rows.indexOfFirst{it.second?.id==next.id},oldOffset)
        else if(structural && !list.hasFocus())list.setSelectionFromTop(top,y)
        updateCaption()
        empty.visibility=if(rows.isEmpty())View.VISIBLE else View.GONE;empty.text=if(loading)"Loading schedules…" else if(slate.unavailable>0)"Schedule unavailable for some leagues" else "No events listed for this date"
        if(next!=null)select(next) else {selected=null;if(!fullscreen)stopVideo();heading.text=if(requested!=null && !loading)"Selected matchup is unavailable" else "";info.text="";state.text=""}
    }
    private fun updateCaption(){
        val label=(league?:sport)+" ▾"+if(slate.stale)" · Cached" else if(slate.unavailable>0)" · Partial" else ""
        if(caption.text!=label)caption.text=label
    }
    private fun current()=rows.firstOrNull{it.second?.id==selected}?.second
        ?:sessionGame?.takeIf{source!=null && it.id==selected}
    private fun available(g:Match)=matches[g.id].orEmpty()
    fun score():String=current()?.let{GuardianPro.score(it)}.orEmpty()
    private fun live(g:Match)=GuardianPro.live(g,System.currentTimeMillis())
    // Manual selection is available at any time. Automatic previews still need live evidence.
    private fun selectable(g:Match)=GameFinish.selectable(g,System.currentTimeMillis())
    private fun verified(g:Match):List<Station> {
        if(!selectable(g))return emptyList()
        val now=System.currentTimeMillis()
        if(g.state=="pre" && slate.stale && !GuardianPro.fresh(g.verifiedAt,now))return emptyList()
        // The guide index can lag a fresh live status. Revalidate the playing source
        // against the current listings below before discarding a working preview.
        val confirmed=live(g)
        val retained=if(confirmed && source==host.playing)listOfNotNull(source) else emptyList()
        val onGuide=available(g).filter{confirmed || it.show.end>now}.map{it.station}
        val candidates=(onGuide+retained+feeds[g.id].orEmpty().filter{confirmed || !slate.stale || it==host.playing})
            .distinctBy{it.key}.filter(host::eventAllowed)
        if(g.state=="pre")return EventPriority.stations(candidates,g.league)
        return EventCoverage.games(g,candidates,host.shows,now,true).map{it.station}
    }
    private fun stopVideo(){pending?.cancel();host.release();host.playing=null;source=null}
    private fun select(g:Match){
        val old=selected;val changed=g.id!=old;selected=g.id;sessionGame=g
        if(changed){
            pending?.cancel();manual=null
            for(i in 0 until list.childCount){
                val pos=list.firstVisiblePosition+i
                val id=rows.getOrNull(pos)?.second?.id?:continue
                if(id==old || id==selected)adapter.getView(pos,list.getChildAt(i),list)
            }
            lookup?.cancel()
            if(available(g).isEmpty() && host.sources.getOrNull(host.active)?.xtream==true && g.networks.isNotEmpty()){
                lookup=host.scope.launch{delay(350);val candidates=withContext(Dispatchers.Default){GameBroadcasts.networkCandidates(g.networks,host.lineup.channels)}
                    if(candidates.isNotEmpty() && current()?.id==g.id)requestListings(candidates.take(12))}
            }
        }
        heading.text=g.league+"  ·  "+summary(g);info.text=g.eventTitle.ifBlank{g.first.name+" vs "+g.second.name}
        val scores=if((g.state=="post" || live(g)) && g.first.score.isNotBlank() && g.second.score.isNotBlank())"  •  ${g.first.score} – ${g.second.score}" else ""
        state.text=(if(g.dateOnly)"Start time unconfirmed" else GameCalendar.format(g.start,"h:mm a z"))+scores
        // Data binding is not a channel choice. A healthy decoder owns the session
        // through lineup changes, missing rows, stale clocks and Final.
        if(fullscreen || !changed && source!=null && (g.state=="post" || host.player!=null || pending?.isActive==true || host.dayRetryPending))return
        val choices=verified(g);val station=if(selectable(g))manual?:choices.firstOrNull{it==source}?:choices.firstOrNull() else null
        if(station==null){if(source!=null)stopVideo();state.append(when{g.state=="post"->"  •  Completed";g.state=="pre"->"  •  Scheduled · Find Broadcast";live(g)->"  •  Find Broadcast";else->"  •  Broadcast unavailable"})}
        else if(source!=station || (pending?.isActive!=true && (host.playing!=station || host.player==null))){pending?.cancel();source=station;pending=host.scope.launch{delay(220);if(!host.stopped && current()?.id==g.id && source==station)host.tune(station)}}
    }
    private fun choose(){val g=current()?:return host.message("Select a matchup first")
        if(g.canBrowseEarly())return host.earlyBroadcasts(g)
        if(!selectable(g)){
            val entries=available(g).map{it.station.name+" · "+GameCalendar.format(it.show.start,"MMM d, h:mm a z")}
            AlertDialog.Builder(host).setTitle(summary(g)).setMessage(entries.joinToString("\n").ifBlank{"No live broadcast available"}).setPositiveButton("Close",null).show()
            return
        }
        val channels=verified(g)
        if(channels.isEmpty())return findBroadcast(g)
        host.choices(if(live(g))"Verified broadcasts" else "Scheduled channels · Live status unconfirmed",channels.map{it.name}+"Find Broadcast"){i->
            if(current()?.let{it.id==g.id && selectable(it)}==true)channels.getOrNull(i)?.let{playChoice(it)}?:findBroadcast(g)}
    }
    private fun playChoice(s:Station){pending?.cancel();manual=s;source=s;expand(true)}
    private fun findBroadcast(g:Match){
        if(g.canBrowseEarly())return host.earlyBroadcasts(g)
        if(!selectable(g))return host.message(summary(g)+" · No live broadcast")
        val panel=host.box(true)
        val query=EditText(host).apply{hint="Search provider channels";isSingleLine=true}
        val results=ListView(host)
        panel.addView(query);panel.addView(results,LinearLayout.LayoutParams(-1,host.dp(260)))
        val lineup=host.lineup.channels;val confirmed=verified(g)
        val dialog=AlertDialog.Builder(host).setTitle("Find Broadcast · choose a provider channel").setView(panel).setNegativeButton("Cancel",null).create()
        var items=emptyList<Station>();var search:Job?=null
        fun filter(term:String){
            search?.cancel()
            search=host.scope.launch{
                val found=withContext(Dispatchers.Default){
                    val suggested=confirmed+GameBroadcasts.networkCandidates(g.networks,lineup)
                    val pool=if(term.isBlank())suggested.distinctBy{it.key} else {
                        (confirmed+lineup).distinctBy{it.key}
                    }
                    pool.asSequence().filter{it.name.contains(term,true)||it.guideName.contains(term,true)}.filter{!SportsEvidence.blockedEventStation(it) && host.eventAllowed(it)}.distinctBy{it.key}.take(100).toList()
                }
                items=found;results.adapter=ArrayAdapter(host,android.R.layout.simple_list_item_1,found.map{it.name})
                query.hint=if(term.isEmpty() && found.isEmpty())"Enter a channel or network name" else "Search provider channels"
            }
        }
        query.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun afterTextChanged(s:android.text.Editable?){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter(s.toString().trim())}
        })
        results.setOnItemClickListener{_,_,i,_->items.getOrNull(i)?.let{s->dialog.dismiss();if(current()?.let{it.id==g.id && selectable(it)}==true)playChoice(s)}}
        dialog.setOnDismissListener{search?.cancel()};dialog.show();filter("")
    }
    private var lastFocus:View?=null
    private fun expand(on:Boolean){
        if(on && !fullscreen){
            val s=source?:return
            pending?.cancel()
            if(host.playing!=s || host.player==null)host.tune(s)
            if(host.player==null)return
            lastFocus=board.findFocus()
        }
        fullscreen=on
        host.resetBlackWatch()
        if(on)host.noteFullscreenPlayback()
        board.expanded=if(on)preview else null
        for(i in 0 until board.childCount){val v=board.getChildAt(i);if(v!==preview)v.visibility=if(on)View.GONE else View.VISIBLE}
        preview.setOnLongClickListener(if(on) View.OnLongClickListener{host.fullscreenFavorite();true} else null);preview.useController=false;preview.setOnClickListener{if(fullscreen)host.playbackMenu() else if(source!=null)expand(true)};if(on){preview.requestFocus();preview.hideController()}else{preview.hideController();empty.visibility=if(rows.isEmpty())View.VISIBLE else View.GONE;lastFocus?.let{v->if(!v.requestFocus())v.post{if(!fullscreen && v.isShown)v.requestFocus()}}}}
    fun back(){if(fullscreen){expand(false);current()?.let{select(it)}?:stopVideo()} else leave(null)}
}
