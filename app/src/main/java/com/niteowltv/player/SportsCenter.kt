package com.niteowltv.player

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal object EventLabels {
    private fun clock(e:HomeEvent)=if(e.live) e.game?.detail.orEmpty().ifBlank{e.timeLabel}
        else if(e.game?.state=="pre" && !e.game.dateOnly && e.start>0L)GameCalendar.format(e.start,"h:mm a z")
        else e.timeLabel.ifBlank{e.status}
    fun compact(e:HomeEvent)=listOf(if(e.live)"LIVE" else "",e.score,clock(e),e.network)
        .filter(String::isNotBlank).distinct().joinToString(" · ")
    fun detail(e:HomeEvent)=listOf(e.status.ifBlank{compact(e)},e.network).filter(String::isNotBlank).distinct().joinToString("  ·  ")
    fun fresh(e:HomeEvent):Boolean{
        val now=System.currentTimeMillis()
        return e.live && (e.game?.let{GuardianPro.live(it,now)}==true ||
            e.combat?.let{GuardianPro.verified(it,now).state.endsWith("LIVE")}==true)
    }
    fun watchable(e:HomeEvent)=fresh(e) || GameFinish.recent(e.game,System.currentTimeMillis())
    fun safe(e:HomeEvent):HomeEvent{
        if(!e.live || fresh(e))return e
        val detail=e.game?.let{GuardianPro.last(it)}?:"Status unconfirmed"
        return e.copy(live=false,phase=1,score="",timeLabel=detail,status=detail)
    }
}

/** Embedded in PlayerActivity so all four tabs can use the same Director and stream budget.
 * Only a settled live Game Day selection may start an automatic preview. */
internal class SportsCenter(private val a:PlayerActivity,initial:Int,private val exit:()->Unit){
    companion object{
        const val MODE="sports-center"
        const val COMMAND=2
        const val DAY=1
        val tabs=listOf("All Sports","Game Day","Command Center","Fight Night & PPV")
        private var last:java.lang.ref.WeakReference<List<HomeEvent>>?=null
        fun launch(host:MainActivity,day:Long,events:List<HomeEvent>){
            last=java.lang.ref.WeakReference(events)
            host.startActivity(Intent(host,PlayerActivity::class.java).putExtra("mode",MODE).putExtra(ScheduleDates.EXTRA,day))
        }
        fun leagues(a:NightScreen,prefs:SportsFollows,events:List<HomeEvent>,change:()->Unit){
            val chosen=prefs.leagues.toMutableSet()
            val keys=(Scoreboards.feeds.keys+events.map{it.league}+chosen).filter{it.isNotBlank()}.distinct().sorted()
            AlertDialog.Builder(a).setTitle("Favorite Leagues")
                .setMultiChoiceItems(keys.map(LeagueDirectory::label).toTypedArray(),BooleanArray(keys.size){keys[it] in chosen}){_,i,on->
                    if(on)chosen+=keys[i] else chosen-=keys[i]
                }.setPositiveButton("Save"){_,_->prefs.saveLeagues(chosen);change()}
                .setNegativeButton("Cancel",null).show().also(CommandFinish::dialog)
        }
    }
    private val d=a.director
    private val desk=d.desk
    private val phone=a.isHandheld()
    private fun dp(n:Int)=a.dp(n)
    private val prev=a.currentFocus
    private val frame=FrameLayout(a)
    private val root=a.box()
    private val tabsView=a.box(false)
    private val controls=a.box(false)
    private val tools=HorizontalScrollView(a)
    private val title=a.label("Sports Center",if(phone)19f else 22f)
    private val layout=LinearLayoutManager(a)
    private val list=RecyclerView(a)
    private val adapter=Entries()
    private val ids=hashMapOf<String,Long>()
    private var id=0L
    // The Director opened over live playback retains its existing tools and player lease.
    private val playerTools=initial==COMMAND && a.mode!=MODE
    private var directorParent:Pair<NetworkScreen,Int>?=null
    private val showHub get()=!playerTools && tab==COMMAND && directorParent==null
    private val directorTab get()=tab==COMMAND && !showHub
    private var tab=initial
    val currentTab get()=tab
    fun readFavorites(){if(active && !directorTab)render()}
    fun favoritesChanged(){d.preferences.favoriteLeagues=d.follows.leagues;render();if(directorTab)reload()}
    fun reopen(i:Int){
        if(i==COMMAND && showDay && preview?.fullscreen==true && network==null){
            val screen=NetworkScreen(a,this)
            network=screen;frame.addView(screen,-1,-1)
            screen.bind(source,d.follows,loading);screen.open(NetworkScreen.HUB)
            return
        }
        if(tab!=i){select(i);return}
        if(directorTab && focus!=d.league)selectors.choose(d.league) else redraw()
    }
    private var day=a.intent.getLongExtra(ScheduleDates.EXTRA,ScheduleDates.today())
    private var source=if(a.mode==MODE)last?.get().orEmpty().map(EventLabels::safe) else emptyList()
    internal fun observes(at:Long)=!active || (!directorTab && ScheduleDates.key(day)==ScheduleDates.key(at))
    private var league=""
    private var following=false
    var scheduleIncomplete=false;private set
    private var feed:Job?=null
    private var scores:Job?=null
    private var table:Job?=null
    private var active=false
    private var loading=true
    private var standings=emptyList<Side>()
    private var tableState=""
    private val positions=mutableMapOf<Int,Pair<Int,Int>>()
    private var observing:Job?=null
    private val selectors=LeagueChoices(a,d.league){chosen->
        a.pref.edit().putString("director-league",chosen).apply()
        d.chooseLeague(chosen);d.invalidate()
        if(active && directorTab)command()
    }
    private val focus get()=selectors.current
    private val height get()=dp(if(phone)48 else 40)
    private val selected get()=Signature.white
    private val muted get()=a.muted
    private val eventStore by lazy{HomeEvents(a)}
    private val guide=MutableStateFlow<HomeGuide?>(null)
    private val fights=MutableStateFlow<List<Fight>?>(null)
    internal fun networkFights()=fights.value.orEmpty().map(eventStore::fightEvent)
    private var directorRows=emptyList<HomeEvent>()
    private var scheduleState=""
    private var ready=false
    private var landing:EliteSportsDashboard?=null
    private var gameDay:EliteGameDay?=null
    private val showDay get()=!playerTools && tab==DAY
    internal val preview get()=gameDay?.preview
    internal fun dayBroadcasts(){gameDay?.showBroadcasts()}
    internal fun fullscreenGameKey(event:KeyEvent):Boolean{
        val view=gameDay?:return false
        if(!view.preview.fullscreen || networkVisible)return false
        return view.dispatchKeyEvent(event)
    }
    internal val selectedDate get()=day
    private var beforeDay:Long?=null
    private var returnFromDay=false
    internal fun dayDate(value:Long){
        if(!showDay)return
        day=value;source=emptyList();loading=true
        if(active)observe()
    }
    internal fun dayAlerts(){
        if(!showDay)return
        gameDay?.let{it.pause();frame.removeView(it)}
        val screen=NetworkScreen(a,this)
        network=screen;frame.addView(screen,-1,-1)
        screen.bind(source,d.follows,loading);screen.open(3)
    }
    private var listings=false
    private var network:NetworkScreen?=null
    val networkVisible get()=network!=null || directorParent!=null
    private val showLanding get()=tab==0 && !listings
    private var built=false
    private var owner:Job?=null
    private val onScreen get()=active && !a.stopped && !a.isFinishing
    private val eliteDirector get()=directorTab
    private var directorStyle=false
    private var previousBackground:android.graphics.drawable.Drawable?=null
    private fun directorFinish(){
        if(directorStyle==eliteDirector)return
        directorStyle=eliteDirector
        if(directorStyle){
            previousBackground=root.background
            root.setBackgroundColor(Color.BLACK)
        }else root.background=previousBackground
        fun buttons(group:ViewGroup){
            for(i in 0 until group.childCount){
                val b=group.getChildAt(i) as? Button?:continue
                if(directorStyle){
                    b.setTag(R.id.logo_job,b.background)
                    b.background=CommandFinish.focus(a)
                }else{
                    b.background=b.getTag(R.id.logo_job) as? android.graphics.drawable.Drawable
                    b.setTag(R.id.logo_job,null)
                }
            }
        }
        buttons(root.getChildAt(0) as ViewGroup);buttons(tabsView)
        title.setTextColor(if(directorStyle)HomeGold.champagne else selected)
    }
    private fun button(label:String,tap:()->Unit)=a.action(label,tap).apply{
        textSize=if(phone)14f else 15f;maxLines=2
        setPadding(dp(10),0,dp(10),0);tag=label
    }
    private fun control(text:String,tap:()->Unit){
        controls.addView(button(text,tap).apply{if(eliteDirector)background=CommandFinish.focus(a)},LinearLayout.LayoutParams(-2,-1).apply{marginEnd=dp(5)})
    }
    private fun scrollRow(v:LinearLayout,container:HorizontalScrollView)=container.apply{
        isHorizontalScrollBarEnabled=false;isFocusable=false;addView(v,ViewGroup.LayoutParams(-2,-1))
    }
    fun mount(){
        if(built)return
        built=true
        frame.tag=MODE;frame.isClickable=true
        // A clickable FrameLayout is auto-focusable on TV. During a hierarchy swap
        // it can capture the remote without providing any actions or focus feedback.
        if(!playerTools){
            frame.isFocusable=false;frame.descendantFocusability=ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        frame.setBackgroundColor(a.ink)
        if(!Signature.reduced){
            frame.addView(Lounge(a).apply{alpha=.40f},-1,dp(270))
            root.background=android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x38080d13,0xf7080d13.toInt(),Color.BLACK))
        }
        frame.addView(root,-1,-1)
        val margin=dp(if(phone)10 else 22)
        root.setPadding(margin,dp(4),margin,dp(6))
        title.setTextColor(selected)
        root.addView(a.box(false).apply{
            addView(title,LinearLayout.LayoutParams(0,-1,1f))
            addView(button("Menu"){a.sectionMenu()},LinearLayout.LayoutParams(-2,-1).apply{marginEnd=dp(4)})
            addView(button("Back",exit),-2,-1)
        },-1,height)
        tabs.forEachIndexed{i,name->
            val b=button(name){select(i)}
            if(phone){b.textSize=13f;b.setPadding(dp(2),0,dp(2),0);b.minWidth=0;b.minimumWidth=0}
            tabsView.addView(b,LinearLayout.LayoutParams(0,-1,if(i>=2)1.27f else 1f).apply{if(i<3)marginEnd=dp(4)})
        }
        root.addView(tabsView,-1,height)
        root.addView(selectors,LinearLayout.LayoutParams(-1,height).apply{topMargin=dp(5)})
        root.addView(scrollRow(controls,tools),LinearLayout.LayoutParams(-1,height).apply{topMargin=dp(5)})
        list.apply{
            layoutManager=layout;adapter=this@SportsCenter.adapter
            itemAnimator=null;isFocusable=false;tag="center-list"
        }
        root.addView(list,LinearLayout.LayoutParams(-1,0,1f))
        a.addContentView(frame,ViewGroup.LayoutParams(-1,-1))
        configure()
        if(!phone && !showLanding && !showHub && !showDay)tabsView.getChildAt(tab).requestFocus()
        resume()
    }
    fun detach(){
        pause()
        (frame.parent as? ViewGroup)?.removeView(frame)
        if(!phone && prev?.isAttachedToWindow==true)prev.requestFocus()
    }
    fun resume(){
        if(active)return
        active=true
        source=source.map(EventLabels::safe)
        owner=a.scope.launch{
            d.resolveViewer()
            if(!isActive)return@launch
            ready=true;render();network?.resumePage()
        }
        if(showDay)a.commandLineup()
        if(directorTab)command() else observe()
    }
    fun pause(){
        active=false;gameDay?.pause();if(showDay)a.endDayRequests()
        network?.pause();landing?.pause();owner?.cancel();stopFeeds()
    }
    private fun stopFeeds(){
        observing?.cancel();observing=null
        feed?.cancel();scores?.cancel();table?.cancel()
        feed=null;scores=null;table=null
    }
    // The same Director tab used during playback owns the league selector, list and
    // refresh jobs. Park the hub so Back can restore its exact card and scroll position.
    internal fun openDirector(hub:NetworkScreen){
        if(network!==hub || directorParent!=null)return
        directorParent=hub to tab
        hub.pause()
        frame.removeView(hub)
        network=null
        tab=COMMAND
        configure()
        if(active)command()
        if(!phone)controls.getChildAt(0).requestFocus()
    }
    private fun returnToHub(){
        val (hub,originalTab)=directorParent?:return
        stopFeeds()
        frame.removeView(root)
        tab=originalTab
        directorParent=null
        network=hub
        frame.addView(hub,-1,-1)
        hub.bind(source,d.follows,loading)
        hub.resumePage()
        if(active)observe()
    }
    internal fun closeNetwork(){
        val screen=network?:return
        screen.clear();frame.removeView(screen);network=null
        if(showHub)select(0) else {
            configure()
            if(showDay && preview?.fullscreen==true)gameDay?.findViewWithTag<View>("day-preview")?.requestFocus()
        }
    }
    fun backToLanding():Boolean{
        network?.let{if(!it.back())closeNetwork();return true}
        if(directorParent!=null){returnToHub();return true}
        if(showDay && gameDay?.back()==true)return true
        if(showLanding && landing?.back()==true)return true
        if(showLanding || landing==null && !showDay)return false
        if(tab==0){listings=false;configure()}else select(0)
        return true
    }
    internal fun dashboardCard(i:Int,club:Club?=null,scheduleLeague:String?=null){
        if(!showLanding || network!=null)return
        val screen=NetworkScreen(a,this)
        network=screen
        landing?.let{it.remember();frame.removeView(it)}
        frame.addView(screen,-1,-1)
        screen.bind(source,d.follows,loading)
        screen.open(i,club,scheduleLeague=scheduleLeague)
    }
    // Landing-only shortcuts reuse the native, dated Elite listings and existing channel entry.
    internal fun channels()=open("sports")
    internal fun featuredInfo(e:HomeEvent){
        val detail=listOf(GameCalendar.format(e.start,"EEE, MMM d  ·  h:mm a z"),e.game?.context?.venue.orEmpty())
            .filter(String::isNotBlank).joinToString("  ·  ")
        matchup(EventLabels.safe(e).copy(status=detail),listOf(e))
    }
    private var discoveryLeague:String?=null
    internal fun coverage(key:String){
        if(!showLanding)return
        discoveryLeague=key
        select(0)
        layout.scrollToPosition(0)
    }
    private val coverageKey get()=if(tab==0)discoveryLeague?:league else league
    private fun listed(l:String)=coverageKey.isEmpty() || coverageKey==l ||
        (tab==0 && discoveryLeague!=null && ScheduleSports.includes(coverageKey,l))
    internal fun dashboardEvent(e:HomeEvent,rail:List<HomeEvent>){
        val safe=EventLabels.safe(e)
        if(EventLabels.watchable(safe))EventRequest(e.title,e.game,e.combat,true,info=e.status,rail=rail,day=day).open(a)
        else matchup(safe,rail)
    }
    internal fun dashboardTeam(league:String,side:Side)=dashboardCard(0,Club(league,side))
    // Global Sports always returns to the dashboard. Selecting tab 0 directly
    // while already there would toggle All Listings instead.
    internal fun goToLanding(){
        if(a.mode!=MODE){open(MODE);return}
        if(network!=null)closeNetwork()
        if(directorParent!=null){returnToHub();closeNetwork()}
        if(!showLanding)select(0)
        landing?.let{dashboard->
            // Each successful Back removes one nested directory or focus level.
            while(dashboard.back()) continue
            dashboard.focusTab()
        }
    }
    internal fun dashboardRoute(dest:String){
        when(dest){
            "home"->{
                val intent=Intent(a,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                a.startActivity(intent);a.finish()
            }
            "sports"->goToLanding()
            "demand"->a.startActivity(Intent().setClassName(a,"com.niteowltv.ondemand.MainActivity"))
            else->open(dest)
        }
    }
    fun select(i:Int){
        if(i==3){
            a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode","fight")
                .putExtra("night-from-center",true).putExtra(ScheduleDates.EXTRA,day))
            return
        }
        if(directorParent!=null){
            if(network!=null)closeNetwork()
            returnToHub()
            if(i==COMMAND)return
        }
        if(network!=null){closeNetwork();if(i==0)return}
        // The active All Sports tab still opens the full dated listings and sports channels.
        if(i==0 && tab==0){
            listings=!listings
            configure()
            return
        }
        if(i==tab || i !in tabs.indices)return
        if(i==DAY && playerTools){
            a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode",MODE).putExtra("elite-day",true))
            return
        }
        if(showDay){
            returnFromDay=i==0
            gameDay?.let{it.pause();frame.removeView(it)};gameDay=null
            a.endDayRequests()
            beforeDay?.let{previous->if(day!=previous){
                day=previous;source=emptyList();loading=true;stopFeeds()
            }}
            beforeDay=null
        }
        if(i==DAY)beforeDay=day
        val first=layout.findFirstVisibleItemPosition()
        if(first>=0)positions[tab]=first to (layout.findViewByPosition(first)?.top?:0)
        if(directorTab || i==COMMAND && (playerTools))stopFeeds()

        listings=false
        tab=i;configure()
        if(active){if(directorTab)command() else if(feed==null)observe()}
        val pos=positions[i]?: (0 to 0)
        layout.scrollToPositionWithOffset(pos.first.coerceAtMost((adapter.itemCount-1).coerceAtLeast(0)),pos.second)
    }
    fun redraw(){if(active){configureControls();render()}}
    private fun configure(){
        (frame.getChildAt(0) as? Lounge)?.visibility=if(showLanding || showHub || showDay)View.GONE else View.VISIBLE
        if(showLanding){
            discoveryLeague=null
            frame.removeView(root)
            val first=landing==null
            val dashboard=landing?:EliteSportsDashboard(a,this).also{landing=it}
            if(dashboard.parent==null)frame.addView(dashboard,-1,-1)
            render()
            if(!phone){
                dashboard.restore(returnFromDay)
                // A new TV window can start in touch mode. Request D-pad focus
                // at first layout only if no control has already claimed it.
                if(first && !returnFromDay)androidx.core.view.OneShotPreDrawListener.add(dashboard){
                    if(showLanding && network==null && dashboard.isShown && !dashboard.hasFocus())
                        dashboard.findViewWithTag<View>(tabs.first())?.requestFocusFromTouch()
                }
            }
            returnFromDay=false
            return
        }
        landing?.let{if(it.parent!=null){it.remember();frame.removeView(it)}}
        if(showDay){
            frame.removeView(root)
            val view=gameDay?:EliteGameDay(a,this).also{gameDay=it}
            if(view.parent==null)frame.addView(view,-1,-1)
            if(active){render();a.commandLineup()}
            return
        }
        if(showHub){
            frame.removeView(root)
            val screen=NetworkScreen(a,this)
            network=screen
            frame.addView(screen,-1,-1)
            screen.bind(source,d.follows,loading)
            screen.open(NetworkScreen.HUB)
            return
        }
        if(root.parent==null){
            frame.addView(root,-1,-1)
            if(!phone)tabsView.getChildAt(tab).requestFocus()
        }
        directorFinish()
        title.text=when{
            directorParent!=null->"Score Cinema Director"
            tab==COMMAND && !phone->"Sports Center   /   Score Cinema Director"
            else->"Sports Center"
        }
        for(i in tabs.indices){
            val b=tabsView.getChildAt(i) as Button
            b.text=tabs[i];b.setTextColor(if(tab==i)selected else muted)
            b.paintFlags=if(tab==i)b.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG else b.paintFlags and android.graphics.Paint.UNDERLINE_TEXT_FLAG.inv()
            b.contentDescription=tabs[i]+if(i==tab)", selected" else ""
        }
        selectors.visibility=if(tab==COMMAND)View.VISIBLE else View.GONE
        configureControls();render()
    }
    private fun date(){
        ScheduleDates.pick(a,day,::changeDay)
    }
    private fun changeDay(newDay:Long){
        if(day==newDay)return
        day=newDay;source=emptyList();loading=true;configureControls();observe()
    }
    private fun open(mode:String,initial:String?=null){
        val intent=Intent(a,PlayerActivity::class.java).putExtra("mode",mode).putExtra(ScheduleDates.EXTRA,day)
        if(initial!=null)intent.putExtra("initial-sport",initial)
        a.startActivity(intent)
    }
    private fun chooseFilter(){
        val options=EliteLeagueMenu.options(source,d.follows.leagues,coverageKey).map{if(it==SportsFollows.ALL)"" else it}
        AlertDialog.Builder(a).setTitle("Leagues")
            .setItems(options.map{it.ifEmpty{"All Leagues"}}.toTypedArray()){_,i->
                if(discoveryLeague!=null && tab==0)discoveryLeague=options[i] else league=options[i]
                configureControls();render();layout.scrollToPosition(0)
            }.setNegativeButton("Back",null).show()
    }
    private fun followsChanged(){a.centerFavoritesChanged()}
    private fun teams(){
        if(!ready){a.message("Loading viewer…");return}
        TeamPicker(a,d.follows,a.scope,a.logoLoader,::followsChanged).show(if(tab==COMMAND)focus else coverageKey.takeIf{it in LeagueDirectory.leagues})
    }
    private fun directorShortcut(side:Int){

        if(network!=null)return
        val screen=NetworkScreen(a,this)
        network=screen
        frame.addView(screen,-1,-1)
        screen.bind(directorRows,d.follows,false)
        screen.open(side)
        screen.chooseLeague(focus)
    }
    private fun configureControls(){
        val prior=controls.indexOfChild(controls.findFocus())
        controls.removeAllViews()
        when(tab){
            0->control("Sports Channels"){channels()}
            1->control("Open Game Day"){open("sports",SportsCatalog.DAY)}
            2->{
                val fromHub=directorParent!=null
                if(!fromHub)control("Ranked Games & MultiView"){desk.ranked()}
                control(if(fromHub)"Favorite Teams" else "My Teams"){teams()}
                control("Favorite Leagues"){if(ready)leagues(a,d.follows,source,::followsChanged)}
                if(fromHub){
                    control("Sports Preferences"){desk.preferences(::redraw)}
                    control("Refresh Sports Data"){command()}
                    control("Diagnostics"){a.providerPlayback.activity()}
                    control("Ranked Games & MultiView"){desk.ranked()}
                }
                control("Standings"){directorShortcut(1)}
                control("Scoreboard & Schedule"){directorShortcut(2)}
                if(!fromHub){
                    control("Alerts"){desk.preferences(::redraw)}
                    control("Guardian Pro"){a.providerPlayback.activity()}
                }
            }
            3->control("Open Fight Night & PPV"){open("fight")}
        }
        if(tab!=COMMAND){
            if(tab==1)control("Previous"){changeDay(ScheduleDates.dayAt(day,-1))}
            control(GameCalendar.format(day,"EEE, MMM d")){date()}
            if(tab==1){
                control("Next"){changeDay(ScheduleDates.dayAt(day,1))}
                control("Today"){changeDay(ScheduleDates.today())}
            }
            if(tab!=3)control(coverageKey.ifEmpty{"All Leagues"}){chooseFilter()}
            control("Favorite Teams"){teams()}
            control("Favorite Leagues"){
                if(ready)leagues(a,d.follows,source,::followsChanged)
            }

        }
        if(prior>=0 && !phone)controls.getChildAt(prior)?.requestFocus() else tools.scrollTo(0,0)
    }
    // The optional data feeds have separate lifetimes. A failed feed must never
    // cancel its siblings or propagate a provider exception to the activity.
    private suspend fun readFeed(block:suspend()->Unit){
        try{block()}catch(e:CancellationException){throw e}
        catch(e:Exception){android.util.Log.w("NiteOwlSports","Feed unavailable "+e.javaClass.simpleName)}
    }
    private fun observe(){
        observing?.cancel();render()
        val requested=day
        scheduleIncomplete=false
        if(feed==null)feed=a.scope.launch{
            val store=withContext(Dispatchers.IO){eventStore}
            launch{readFeed{store.watchFights{NetworkPolicy.fights(a.pref,fights.value,it,System.currentTimeMillis());fights.value=it}}}
            launch{readFeed{store.watchGuide{guide.value=it}}}
        }
        observing=a.scope.launch{
            val store=withContext(Dispatchers.IO){eventStore}
            readFeed{store.observe(requested,fights,guide){snapshot->
                if(isActive && day==requested && !directorTab){
                    if(!snapshot.loading || snapshot.rows.isNotEmpty() || source.isEmpty()){
                        source=if(snapshot.loading && source.isNotEmpty())(snapshot.rows+source).distinctBy{it.fight to it.id}
                            else snapshot.rows
                    }
                    scheduleIncomplete=snapshot.incomplete
                    loading=snapshot.loading
                    render()
                }
            }}
            if(isActive && day==requested && !directorTab && loading){scheduleIncomplete=true;loading=false;render()}
        }
    }
    private fun command(){
        stopFeeds()
        val l=focus
        standings=emptyList();directorRows=source.filter{it.league==l && ScheduleDates.key(it.start)==ScheduleDates.key(ScheduleDates.today())}.map(EventLabels::safe)
        tableState="Loading standings…";scheduleState="Loading today’s schedule…"
        a.commandLineup();d.chooseLeague(l);render()
        table=a.scope.launch{
            LeagueDirectory.read(a,l,true){rows,old->
                if(onScreen && isActive && l==focus && tab==COMMAND){
                    standings=rows;tableState=if(rows.isEmpty())"Standings unavailable" else if(old)"Cached standings" else ""
                    render()
                }
            }
        }
        reload()
    }
    fun lineupReady(){if(onScreen && directorTab)reload() else if(onScreen && showDay)preview?.guideChanged()}
    private fun reload(){
        scores?.cancel()
        val l=focus
        scores=a.scope.launch{
            while(isActive && onScreen && tab==COMMAND && focus==l){
                try{
                    d.load(true,l)
                    val games=d.snapshot().filter{it.league==l}
                    val mapped=withContext(Dispatchers.Default){eventStore.games(Slate(games,0,false),ScheduleDates.today())}
                    if(!isActive || tab!=COMMAND || focus!=l)break
                    directorRows=mapped
                    scheduleState=if(mapped.isEmpty())"No schedule available for today" else ""
                    render()
                }catch(e:CancellationException){throw e}
                catch(_:Exception){scheduleState="Schedule unavailable";directorRows=directorRows.map(EventLabels::safe);render()}
                delay(ScoreVerification.interval(d.snapshot(),System.currentTimeMillis()).coerceAtLeast(15000L))
                while(PlaybackBudget.busy() || desk.visible)delay(2500)
            }
        }
    }
    private fun matchup(e:HomeEvent,rail:List<HomeEvent>){
        val watchable=EventLabels.watchable(e)
        val b=AlertDialog.Builder(a).setTitle(e.title)
            .setMessage(listOf(e.league,EventLabels.detail(e)).filter(String::isNotBlank).joinToString("\n"))
            .setNegativeButton("Back",null)
        if(watchable)b.setPositiveButton(if(e.live)"Watch Live" else "Watch broadcast"){_,_->
            if(EventLabels.watchable(e))EventRequest(e.title,e.game,e.combat,true,info=e.status,rail=rail,day=if(tab==COMMAND)ScheduleDates.today() else day).open(a)
            else a.message("Live status changed. Refresh the schedule.")
        }else if(e.fight)b.setPositiveButton("Fight details"){_,_->
            a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode","fight").putExtra("fight-id",e.id).putExtra(ScheduleDates.EXTRA,day))
        }else if(e.game?.dateOnly==false && e.start>System.currentTimeMillis() && e.phase!=2)
            b.setPositiveButton("Reminder"){_,_->GameAlert.show(a,e)}
        if(e.game!=null && directorTab)b.setNeutralButton("Game details"){_,_->desk.game(e.game,::redraw)}
        else b.setNeutralButton("Game Day"){_,_->select(DAY)}
        b.show()
        if(!watchable && e.canBrowseEarly())a.earlyBroadcasts(e)
    }
    private data class Entry(val id:String,val title:String,val message:String="",val logos:List<String> = emptyList(),
        val live:Boolean=false,val tap:(()->Unit)?=null)
    private fun render(){
        network?.let{
            if(directorTab)it.bind(directorRows,d.follows,false) else it.bind(source,d.follows,loading)
            return
        }
        if(showDay){
            if(source.isEmpty() && loading)source=HomeEvents.warmGames(day)
            if(onScreen)gameDay?.bind(source,if(ready)d.follows else null,loading,day)
            return
        }
        if(showLanding){
            landing?.bind(source,if(ready)d.follows else null,loading)
            return
        }
        val rows=mutableListOf<Entry>()
        val pins=d.follows.summary()
        fun heading(id:String,text:String){rows+=Entry("header-$id",text)}
        fun action(id:String,label:String,sub:String="",fn:()->Unit){rows+=Entry(id,label,sub,tap=fn)}
        fun game(e:HomeEvent,rail:List<HomeEvent>){
            rows+=Entry("event-${e.league}-${e.fight}-${e.id}",e.title,EventLabels.detail(e),
                e.images.filter{it.startsWith("https://")}.take(2),e.live){matchup(e,rail)}
        }
        if(tab==COMMAND){
            val picks=d.available().filter{it.pick.game.league==focus}
            heading("director","Score Cinema Director   /   $focus")
            if(picks.size>=2)action("auto","Launch ranked MultiView",picks.take(4).joinToString("  ·  "){it.pick.game.first.short+" vs "+it.pick.game.second.short}){d.multi(ranked=true)}
            action("ranked","Recommended games",if(picks.isEmpty())"Check matched live broadcasts" else "${picks.size} matched live games"){desk.ranked()}
            for(row in picks.take(5)){
                val g=row.pick.game
                action("pick-"+g.id,g.first.name+" vs "+g.second.name,row.pick.reason+"  ·  "+row.station.name){desk.game(g,::redraw)}
            }
            heading("scores","Today   /   $focus")
            if(scheduleState.isNotBlank())action("retry",scheduleState,"Refresh scoreboard"){reload()}
            val ordered=pins.rank(directorRows)
            for((phase,title) in listOf("Live","Upcoming","Final").withIndex()){
                val matches=ordered.filter{it.phase==phase}
                if(matches.isNotEmpty()){heading("status-$phase",title);matches.forEach{game(it,ordered)}}
            }
            heading("saved","My Teams   /   ${pins.count} selected")
            action("clubs","Favorite Teams","Choose teams across sports and leagues"){teams()}
            if(pins.keys.isNotEmpty())action("myteams","All saved teams","Open a team page"){desk.followed()}
            for(name in pins.names.sorted())action("old-$name",name,"Saved before 4.1.1  ·  Remove favorite"){
                AlertDialog.Builder(a).setTitle("Remove $name?").setPositiveButton("Remove"){_,_->d.follows.removeName(name);followsChanged()}.setNegativeButton("Back",null).show()
            }
            heading("alerts","Director alerts & Guardian")
            action("alerts","Director Alerts",if(d.enabled)"On" else "Off"){desk.toggleAlerts();render();reload()}
            action("prefs","Sports Director Notification Preferences"){desk.preferences(::redraw)}
            action("guardian","Guardian Pro 3.0 · Activity Center",GuardianActivity.describe().lineSequence().first()){a.providerPlayback.activity()}
            heading("standings","Standings   /   $focus")
            action("teams","Teams and standings",tableState.ifEmpty{"Open team directory"}){desk.clubs()}
            for(team in standings){
                val l=focus
                rows+=Entry("standing-"+l+team.teamId,(if(pins.has(l,team))"★  " else "")+team.name,team.record,listOf(team.logo)){desk.team(l,team,::redraw)}
            }
        }else{
            val filtered=source.filter{(if(tab==3)it.fight || Scoreboards.sport(it.league)=="Combat sports" else (pins.accepts(coverageKey,it)) && (tab!=1 || !it.fight)) &&
                (!following || pins.follows(it))}.map(EventLabels::safe)
            val games=pins.rank(filtered).distinctBy{Triple(it.league,it.fight,it.id)}
            for((phase,label) in listOf("Live","Upcoming","Completed").withIndex()){
                val by=games.filter{it.phase==phase}.groupBy{it.league}
                for((key,group) in by){
                    heading("$phase-$key",key.ifBlank{"Events"}+"   /   "+label+"   ·   "+group.size)
                    for(e in group)game(e,games)
                }
            }
            if(games.isEmpty())heading("empty",when{
                loading->"Loading schedule…"
                following->"No followed events for this date"
                else->pins.missing(coverageKey)?:if(scheduleIncomplete)"Provider data temporarily unavailable" else if(source.isEmpty())"No games scheduled" else "No games matching this filter"

            })
        }
        adapter.submit(rows)
    }
    private inner class Holder(val row:LinearLayout):RecyclerView.ViewHolder(row){
        val icons=List(2){ImageView(a)}
        val label=a.label("",if(phone)15f else 16f)
        val detail=a.label("",if(phone)13f else 14f)
        init{
            row.gravity=Gravity.CENTER_VERTICAL
            row.layoutParams=RecyclerView.LayoutParams(-1,-2).apply{topMargin=dp(4)}
            row.setPadding(dp(10),dp(5),dp(10),dp(5))
            icons.forEach{row.addView(it,dp(if(phone)29 else 39),dp(34))}
            row.addView(a.box().apply{
                addView(label,-1,-2);addView(detail,-1,-2)
            },LinearLayout.LayoutParams(0,-2,1f))
            row.setOnClickListener{adapter.rows.getOrNull(bindingAdapterPosition)?.tap?.invoke()}
        }
        fun bind(e:Entry){
            val action=e.tap!=null
            row.tag=e.id;row.isClickable=action;row.isFocusable=action
            row.background=if(!action)null else if(eliteDirector)CommandFinish.focus(a) else Signature.focus(a)
            if(android.os.Build.VERSION.SDK_INT>=26)row.defaultFocusHighlightEnabled=false
            row.minimumHeight=dp(if(action)if(phone)56 else 54 else 31)
            label.text=e.title;label.setTextColor(if(eliteDirector){if(action)HomeGold.ivory else HomeGold.champagne}else if(action)selected else muted)
            label.textSize=if(!action)13f else if(phone)15f else 16f
            detail.visibility=if(e.message.isBlank())View.GONE else View.VISIBLE
            detail.text=e.message;detail.setTextColor(if(e.live)Signature.live else muted)
            icons.forEachIndexed{i,v->
                val url=e.logos.getOrNull(i).orEmpty()
                v.visibility=if(url.isNotEmpty())View.VISIBLE else View.GONE
                a.logoLoader.bind(v,url)
            }
        }
    }
    private inner class Entries:RecyclerView.Adapter<Holder>(){
        var rows=listOf<Entry>()
        init{setHasStableIds(true)}
        override fun getItemId(p:Int)=ids.getOrPut(rows[p].id){++id}
        override fun getItemCount()=rows.size
        override fun onCreateViewHolder(parent:ViewGroup,kind:Int)=Holder(a.box(false))
        override fun onBindViewHolder(holder:Holder,p:Int)=holder.bind(rows[p])
        override fun onViewRecycled(holder:Holder){holder.icons.forEach{a.logoLoader.bind(it,"")}}
        fun submit(next:List<Entry>){
            val prior=rows
            val diff=DiffUtil.calculateDiff(object:DiffUtil.Callback(){
                override fun getOldListSize()=prior.size
                override fun getNewListSize()=next.size
                override fun areItemsTheSame(i:Int,j:Int)=prior[i].id==next[j].id
                override fun areContentsTheSame(i:Int,j:Int)=prior[i].copy(tap=null)==next[j].copy(tap=null)
            },false)
            rows=next;diff.dispatchUpdatesTo(this)
        }
    }
}
