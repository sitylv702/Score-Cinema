package com.niteowltv.player

import android.graphics.Color
import android.net.ConnectivityManager
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

/** Entirely inside the Elite host. SportsCenter remains the single live schedule observer. */
internal class EliteGameDay(private val a:PlayerActivity,private val center:SportsCenter,
    private val data:DayData=DayData(a),playback:DayPlayback?=null,
    private val now:()->Long=System::currentTimeMillis):FrameLayout(a){
    private val ui=SportsSkin(a)
    private var aspect=16f/9f
    private val hero=DayHero(ui,::fullscreen,::switchGame,::videoRatio,::broadcasts)
    private fun videoRatio(ratio:Float){
        if(kotlin.math.abs(aspect-ratio)>.0001f){
            aspect=ratio
            if(!expanded)slot.requestLayout()
        }
    }
    val preview=DayPreview(a.scope,playback?:DayPlayer(a){hero.screen},now,::displayVideo,::expand).also{
        it.channel=hero::channel
        it.routeChanged=::bindSwitch
    }
    private val analysis=DayAnalysis(ui)
    private val rail=DayStrip(ui,::choose)
    private fun displayVideo(show:Boolean,message:String){
        hero.playback(show,message)
        rail.playing(if(show)activeGame?.id.orEmpty() else "")
    }
    private val slot=FrameLayout(a)
    private val body=a.box()
    private val shell=a.box()
    private var expanded=false
    private val noGames=ui.line("",14f,true)
    private val clock=ui.line("",13.5f,true)
    private val weather=ui.line("",12.3f)
    private val online=ui.line("",11.7f)
    private val filters=mutableListOf<View>()
    private val captions=mutableListOf<TextView>()
    private val settings=a.getSharedPreferences("elite-game-day",0)
    private var viewer:String?=null
    private var league=""
    private var filter="All Games"
    private var query=""
    private var date=ScheduleDates.dayAt(now(),0)
    private var pins=SportsFollows.Selections(emptySet(),emptySet(),emptySet())
    private var source=emptyList<HomeEvent>()
    private var visible=emptyList<HomeEvent>()
    private var pending=true
    private var running=false
    private var activeGame:Match?=null
    private var heading:TextView?=null
    private var selected=""
    private var details:DayInsights?=null
    private var detailTask:Job?=null
    private var photoTask:Job?=null
    private var photo=""
    private var expiry:Job?=null
    private var lastCheck=0L
    private var savedFocus:View?=null
    private var priorY=0
    private var activated=false
    private var entering=true
    private var restoring=false
    private var highlighted:Match?=null
    private var dwell:Job?=null
    private val refresh=object:Runnable{
        override fun run(){
            if(!running)return
            val t=now()
            clock.text=GameCalendar.format(t,"EEE, MMM d   h:mm a")
            weather.text=HomeWeather.display(a.getSharedPreferences("home-dashboard",0),t)
            val net=runCatching{a.getSystemService(ConnectivityManager::class.java).activeNetwork!=null}.getOrDefault(false)
            online.text=if(net)"●  Online" else "Offline"
            online.setTextColor(if(net)0xff7fdfa6.toInt() else ui.silver)
            postDelayed(this,60000-t%60000)
        }
    }
    init{
        tag="elite-game-day";setBackgroundColor(Color.BLACK)
        with(ui){clock.fit(8f);weather.fit(8f);online.fit(8f);noGames.fit(10f)}
        addView(shell,-1,-1);addView(hero.frame,-1,-1)
        assemble()
    }
    override fun onMeasure(w:Int,h:Int){
        val width=MeasureSpec.getSize(w)
        if(ui.phone && width>0 && ui.format!=ui.formatFor(width)){
            ui.format=ui.formatFor(width);assemble();labels();nav()
        }
        if(ui.narrow){
            val open=(MeasureSpec.getSize(h)-ui.px(385)).coerceAtLeast(1)
            slot.layoutParams.height=((width-shell.paddingLeft-shell.paddingRight)/aspect).roundToInt().coerceIn(1,open)
        }
        super.onMeasure(w,h)
        if(!expanded){
            hero.frame.measure(MeasureSpec.makeMeasureSpec(slot.measuredWidth,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(slot.measuredHeight,MeasureSpec.EXACTLY))
        }
    }
    // Leave the PlayerView and its Surface attached across both layout transitions.
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        shell.layout(0,0,r-l,b-t)
        if(expanded)hero.frame.layout(0,0,r-l,b-t) else {
            val bounds=android.graphics.Rect(0,0,slot.width,slot.height)
            offsetDescendantRectToMyCoords(slot,bounds)
            hero.frame.layout(bounds.left,bounds.top,bounds.right,bounds.bottom)
        }
    }
    private fun header():View=with(ui){
        val header=FrameLayout(a)
        header.addView(DaySkyline(this),-1,-1)
        val row=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL}
        val compact=phone
        row.addView(Signature.platinum(a).apply{setPadding(px(5),0,px(3),0)},
            px(if(narrow)54 else if(compact)53 else 63),-1)
        val logo=Signature.platinum(a,R.drawable.premium_wordmark).apply{
            contentDescription="Score Cinema";importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        row.addView(logo,px(if(narrow)94 else if(phone)122 else 151),px(if(narrow)29 else 34))
        row.addView(View(a).apply{setBackgroundColor(HomeGold.champagne)},LinearLayout.LayoutParams(px(1),px(25)).apply{marginStart=px(9)})
        row.addView(chrome("GAME DAY",if(narrow)20f else 28f,left).apply{textScaleX=1.09f},
            LinearLayout.LayoutParams(px(if(narrow)122 else if(phone)145 else 179),-1).apply{marginStart=px(12)})
        row.slot(Space(a))
        val info=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            slot(weather,1.05f)
            slot(clock,1.42f)
            addView(View(a).apply{setBackgroundColor(0xff7c756d.toInt())},px(1),px(15))
            slot(online,.57f)
        }
        if(!narrow)row.addView(info,px(if(phone)311 else 394),-1)
        row.addView(FrameLayout(a).apply{
            addView(Signature.icon(a,"Notifications"),LayoutParams(px(17),px(17),Gravity.CENTER))
            EliteGlass.button(this,"Sports Alerts"){center.dayAlerts()};tag="day-alerts"
            dayFocus(this)
        },px(if(phone)41 else 32),-1)
        if(narrow)header.addView(a.box().apply{slot(row,1.8f);slot(info)},-1,-1)
        else header.addView(row,-1,-1)
        header.addView(dayRule(),LayoutParams(-1,px(1),Gravity.BOTTOM))
        header
    }
    private fun controls():View=with(ui){
        filters.clear();captions.clear()
        val col=a.box().apply{setPadding(px(10),px(if(phone)3 else 6),px(10),px(if(phone)3 else 6))}
        for(group in if(narrow)listOf(listOf(0,2),listOf(3,4)) else listOf(listOf(0,2,3,4))){
            val row=a.box(false)
            for(i in group){
                val text=line("",if(narrow)13f else 15f,false,false,left).fit(9f);captions.add(text)
                val b=a.box(false).apply{
                    gravity=Gravity.CENTER_VERTICAL;background=dayPanel();tag="day-filter-$i"
                    setPadding(px(if(narrow)6 else 12),0,px(if(narrow)6 else 12),0)
                    if(i==4)addView(Signature.icon(a,"Search"),px(18),px(18))
                    slot(text,1f,2)
                    if(i!=4)addView(symbol("M5 9L12 16L19 9",16),px(16),-1)
                    EliteGlass.button(this,listOf("Date","","League","Game filter","Search Game Day")[i]){menu(i)};dayFocus(this)
                }
                filters+=b
                row.slot(b,1f,if(i==group.first())0 else if(narrow)4 else 13)
            }
            col.slot(row,1f,if(group.first()==0)0 else 5)
        }
        col
    }
    private fun assemble()=with(ui){
        for(v in listOf(slot,analysis.view,rail,rail.rule,rail.position,noGames,weather,clock,online,body))
            (v.parent as? ViewGroup)?.removeView(v)
        shell.removeAllViews();body.removeAllViews()
        shell.setPadding(0,0,0,0)
        shell.slot(body)
        body.addView(header(),-1,px(if(narrow)62 else if(phone)36 else 40))
        body.addView(controls(),-1,px(if(narrow)90 else 40))
        val board=a.box().apply{setPadding(px(4),0,px(3),px(4))}
        val title=chrome("LIVE SCORES",if(phone)14f else 17f).apply{heading=this;letterSpacing=.025f}
        board.addView(title,-1,px(if(phone)22 else 29))
        board.addView(dayRule(),-1,px(1))
        board.slot(FrameLayout(a).apply{addView(rail,-1,-1);addView(noGames,-1,-1)},1f,5)
        analysis.arrange()
        fun strip()=body.addView(analysis.view,-1,px(if(narrow)65 else if(phone)34 else 40))
        if(narrow){
            body.addView(slot,-1,px(214))
            strip()
            body.slot(board,1f,3)
        }else{
            val split=a.box(false)
            split.slot(slot,82f)
            split.slot(board,18f)
            body.slot(split)
            strip()
        }
        activeGame?.let(::renderInsights)?:analysis.bind(null,null,now())
        labels()
    }
    private fun labels(){
        val today=ScheduleDates.key(now())==ScheduleDates.key(date)
        val dateText=if(today)"Today" else GameCalendar.format(date,if(ui.narrow)"MMM d" else "EEE MMM d")
        val text=listOf(dateText,if(league==EliteLeagueMenu.LEAGUES)"Following Leagues" else league.ifEmpty{"All Leagues"},filter,query.ifEmpty{"Search Game Day"})
        captions.forEachIndexed{i,t->if(t.text!=text[i]){t.text=text[i];filters[i].contentDescription=text[i]}}
    }
    private fun menu(i:Int){
        cancelDwell()
        entering=false
        fun pick(label:String,items:List<String>,set:(String)->Unit)=a.choices(label,items){n->set(items[n]);applyFilters()}
        val supported=Scoreboards.feeds.keys+source.filterNot{it.fight}.map{it.league}+pins.leagues
        val leagues=supported.sortedWith(compareByDescending<String>{it in pins.leagues}.thenBy{it})
        when(i){
            0->ScheduleDates.pick(a,date){value->if(ScheduleDates.key(value)!=ScheduleDates.key(date)){
                activated=false;selected="";source=emptyList();pending=true;date=value;redraw();center.dayDate(value)
            }}
            2->pick("League",listOf(SportsFollows.ALL,"Following Leagues",EliteLeagueMenu.TEAMS)+leagues){
                league=if(it==SportsFollows.ALL)"" else EliteLeagueMenu.restore(it)
            }
            3->pick("Game filter",listOf("All Games","On TV")){filter=it}
            4->a.ask("Search Game Day",query){query=it.trim().take(80);applyFilters()}
        }
    }
    private fun applyFilters(){
        viewer?.let{settings.edit().putString("league-$it",league)
            .putString("filter-$it",filter).putString("query-$it",query).apply()}
        activated=false;redraw();rail.scrollTo(0,0)
    }
    fun bind(events:List<HomeEvent>,follows:SportsFollows?,waiting:Boolean,day:Long){
        if(!isAttachedToWindow)return
        if(!running){running=true;refresh.run()}
        val newPins=follows?.summary()
        if(activeGame!=null && day==date && !entering && viewer==follows?.viewer && pins==newPins &&
            source==events && pending==waiting && running && preview.game!=null && GuardianPro.live(preview.game!!,now()))return
        date=day;pending=waiting || follows==null
        if(follows!=null && viewer!=follows.viewer){
            cancelDwell()
            source=emptyList()
            viewer=follows.viewer;query="";league="";filter="All Games"
            viewer?.let{
                league=EliteLeagueMenu.restore(settings.getString("league-$it","").orEmpty())
                val prior=settings.getString("filter-$it",filter)
                if(league.isEmpty() && prior in listOf("Following","My Teams"))league=EliteLeagueMenu.TEAMS
                filter=if(prior=="On TV")"On TV" else "All Games"
                query=settings.getString("query-$it","").orEmpty()
            }
            selected="";activated=false;preview.clear()
        }
        val incoming=if(follows==null)emptyList() else events
        source=GameFinish.retain(incoming,source,preview.activeGame,now())
        if(newPins!=null)pins=newPins
        redraw()
    }
    private fun valid(e:HomeEvent,at:Long):Boolean{
        val g=e.game?:return false
        if(!GameFinish.listed(g,at))return false
        if(preview.activeGame?.let{GameFinish.same(it,g)}==true)return true
        if(e.fight || !GameFinish.onDate(g,date,at) || g.second.name.isBlank() && g.eventTitle.isBlank())return false
        if(!GameFinish.selectable(g,at) && !g.canBrowseEarly(at))return false
        when(league){
            EliteLeagueMenu.LEAGUES->if(!pins.favoriteLeague(e.league))return false
            EliteLeagueMenu.TEAMS->if(!pins.team(e))return false
            else->if(!ScheduleSports.matchesGame(e.league,ScheduleSports.ALL,league.ifEmpty{null}))return false
        }
        if(query.isNotEmpty() && listOf(e.title,e.league,e.network,g.first.short,g.second.short,g.first.name,g.second.name)
            .none{it.contains(query,true)})return false
        return when(filter){
            "On TV"->e.network.isNotBlank()
            else->true
        }
    }
    private fun redraw(){
        if(!running)return
        labels()
        val at=now()
        // Live and scheduled games coexist. A clock boundary cannot remove a row or
        // proclaim it live. Only a fresh score update can promote it to automatic tuning.
        val eligible=source.filter{valid(it,at)}.map{e->
            val g=requireNotNull(e.game)
            val checked=if(g.state=="in" || g.state=="pre")ScoreVerification.snapshot(g,g.verifiedAt,at) else g
            if(checked!==g || e.live!=GuardianPro.live(g,at))checked.asEvent(at).copy(network=e.network) else e
        }
        val live=eligible.any{it.live}
        val rows=eligible.distinctBy{it.id}.sortedWith(
            compareByDescending<HomeEvent>{it.live}.thenByDescending{pins.team(it)}
                .thenByDescending{pins.favoriteLeague(it.league)}.thenBy{if(it.live)0L else it.start})
        heading?.text=when{
            live || rows.isEmpty()->"LIVE SCORES"
            rows.all{it.phase==2}->"FINAL SCORES"
            rows.any{it.phase==2}->"GAMES & RESULTS"
            else->"UPCOMING GAMES"
        }
        // The media session can outlive both the five-minute list entry and the schedule.
        val owned=preview.activeGame
        val current=if(owned!=null)rows.firstOrNull{it.game?.let{g->GameFinish.same(owned,g)}==true}
            ?:source.firstOrNull{it.game?.let{g->GameFinish.same(owned,g)}==true}
            ?:owned.asEvent(at) else rows.firstOrNull{it.id==selected}?:rows.firstOrNull()
        val focus=!ui.phone && (entering || findFocus()==null)
        val changed=current?.id!=selected
        visible=rows
        if(highlighted!=null && highlightedGame()==null)cancelDwell()
        if(changed && preview.fullscreen)preview.leaveFull()
        rail.selected(current?.id.orEmpty())
        restoring=true
        rail.bind(rows,hero.frame,filters.last())
        restoring=false
        if(!ui.phone && owned!=null && !preview.fullscreen && findFocus()==null)hero.frame.requestFocus()
        noGames.visibility=if(rows.isEmpty())View.VISIBLE else View.GONE
        noGames.text=pins.missing(league)?:when{
            pending->"Checking for games…"
            center.scheduleIncomplete->"Provider data temporarily unavailable"
            source.isEmpty()->"No games scheduled for this date"
            ScheduleDates.key(date)!=ScheduleDates.key(at)->"No live or upcoming games for this date."
            else->"No live or upcoming games match your filters"
        }
        expiry?.cancel()
        if(current==null){
            stopSelection();selected="";hero.bind(null,true);analysis.bind(null,null,at)
            if(!ui.phone && (focus || findFocus()==null))filters.first().requestFocus()
        }else{
            val g=requireNotNull(current.game)
            if(changed)activated=false
            val card=rail.card(current.id)
            if(focus && !ui.phone && !preview.fullscreen){
                restoring=true
                card?.requestFocus()
                restoring=false
                entering=false
            }
            show(g,activated || focus && !ui.phone)
            val deadline=rows.mapNotNull{e->
                when{
                    e.live->e.game!!.verifiedAt+GuardianPro.FRESH_MS+1
                    e.phase==2->e.game!!.end+GameFinish.WINDOW
                    else->e.start
                }.takeIf{it>at}
            }.minOrNull()
            if(deadline!=null)expiry=a.scope.launch{
                delay((deadline-now()).coerceAtLeast(1))
                if(isActive && running)redraw()
            }
        }
        nav()
    }
    private fun nav(){
        val target=rail.returnRow()
        val bell=findViewWithTag<View>("day-alerts")
        for((i,b) in filters.withIndex()){
            b.nextFocusLeftId=filters[maxOf(0,i-1)].id
            b.nextFocusRightId=filters[minOf(filters.lastIndex,i+1)].id
            b.nextFocusUpId=bell.id
            b.nextFocusDownId=if(i<3 && hero.frame.isFocusable)hero.frame.id else target?.id?:b.id
        }
        bell.nextFocusDownId=filters.last().id
        hero.frame.nextFocusRightId=target?.id?:filters.last().id
        hero.frame.nextFocusDownId=target?.id?:filters.first().id
        hero.frame.nextFocusUpId=filters[1].id
    }
    private fun cancelDwell(){
        preview.cancelMove()
        dwell?.cancel();dwell=null;highlighted=null
    }
    // Re-resolve by event identity, not position. Scores can change or reorder during a key repeat.
    private fun highlightedGame():Match?{
        val target=highlighted?:return null
        return visible.firstOrNull{it.id==target.id}?.game?.takeIf{
            GameFinish.same(target,it)
        }
    }
    private fun commitHighlight(){
        val g=highlightedGame()
        if(g?.canBrowseEarly(now())==true)return
        if(g==null || !running || preview.fullscreen || chooser?.isShowing==true){cancelDwell();return}
        if(g.state=="in" && preview.activeGame?.let{!GameFinish.same(g,it)}==true &&
            preview.highlight(g,::highlightedGame){a.director.switcher.unavailable()})return
        cancelDwell()
        val at=now()
        if(!GameFinish.selectable(g,at) && preview.activeGame?.let{GameFinish.same(it,g)}!=true)return
        // The dwell time has already elapsed, or OK requested an immediate handoff.
        show(g,true,true);nav()
    }
    private fun choose(g:Match,explicit:Boolean){
        if(!running || restoring || preview.fullscreen || chooser?.isShowing==true)return
        cancelDwell()
        highlighted=g
        if(g.canBrowseEarly(now())){
            preview.unfocused()
            rail.align(g.id);nav()
            if(explicit)showBroadcasts()
            return
        }
        if(explicit){
            commitHighlight()
            rail.align(g.id)
            return
        }
        // Cancel an unfinished lookup immediately, but keep a playing stream until
        // the user settles on a different row. Never open intermediate games while scrolling.
        if(preview.game?.let{GameFinish.same(it,g)}!=true)preview.unfocused()
        nav()
        dwell=a.scope.launch{delay(240);dwell=null;commitHighlight()}
    }
    private fun resetDetails(){
        detailTask?.cancel();photoTask?.cancel();photo="";lastCheck=0;details=null
    }
    private fun stopSelection(keepPicker:Boolean=false){
        if(!keepPicker)chooser?.dismiss()
        resetDetails();preview.clear();activeGame=null;activated=false
    }
    private fun renderInsights(g:Match){
        val at=now()
        analysis.bind(g,data.forecast(g,details,at),at)
    }
    private fun show(g:Match,start:Boolean,explicit:Boolean=false,keepPicker:Boolean=false){
        val pinned=preview.activeGame?.let{GameFinish.same(it,g)}==true
        val changed=!pinned && (g.id!=selected || activeGame?.let{!ScoreVerification.same(it,g)}!=false)
        if(changed){stopSelection(keepPicker);selected=g.id;rail.selected(selected)}
        activated=start || activated
        val updated=changed || g!=activeGame
        activeGame=g
        if(updated)hero.bind(g,changed)
        if(pinned || highlighted==null && chooser?.isShowing!=true && GameFinish.selectable(g,now()))
            preview.select(g,activated && (g.state=="in" || explicit),explicit)
        hero.controls(preview.fullscreen)
        if(updated){renderInsights(g);if(preview.fullscreen)a.playbackScoresChanged()}
        if(g.state=="post" || detailTask?.isActive==true || now()-lastCheck<15000L)return
        detailTask=a.scope.launch{
            delay(if(changed)350 else 0)
            if(!isActive || !running || selected!=g.id)return@launch
            lastCheck=now()
            val result=try{withTimeoutOrNull(8000L){data.insights(g)}}catch(e:CancellationException){throw e}catch(_:Exception){null}
            val latest=activeGame?:return@launch
            if(!isActive || !running || !GameFinish.same(g,latest) || g.start!=latest.start || !(GuardianPro.live(latest,now()) || latest.upcoming(now())))return@launch
            if(result!=null)details=result
            renderInsights(latest)
            val url=result?.art.orEmpty()
            if(url.isNotEmpty() && url!=photo){
                photoTask?.cancel();photo=url
                photoTask=a.scope.launch{
                    val image=try{withTimeoutOrNull(6000L){data.art(url)}}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(isActive && running && selected==g.id && url==photo)hero.picture(image)
                }
            }
        }
    }
    private fun bindSwitch(g:Match){
        // A switch or rollback updates the video and playing marker, never the
        // remote's focused row. The selector continues to follow that row.
        resetDetails()
        selected=g.id;rail.selected(selected);activeGame=g;activated=true
        hero.bind(g,true)
        if(preview.fullscreen){
            if(savedFocus!==hero.frame)savedFocus=rail.card(selected)
            rail.align(selected);priorY=rail.scrollY
        }
        show(g,true);renderInsights(g);nav()
    }
    private fun switchGame(direction:Int){
        preview.cycle(direction,{
            val current=preview.activeGame
            if(current!=null && visible.none{it.id==current.id})visible+current.asEvent(now()) else visible
        },{g->
            resetDetails()
            selected=g.id;rail.selected(selected);activeGame=g
            hero.bind(g,true)
            if(preview.fullscreen && savedFocus!==hero.frame)savedFocus=rail.card(selected)
            rail.align(selected);priorY=rail.scrollY
            show(g,true);renderInsights(g);nav()
        },{a.message("No other confirmed live broadcast available")},dashboard=true)
    }
    private var chooser:android.app.Dialog?=null
    internal fun broadcasts(){
        if(!running || chooser?.isShowing==true)return
        if(preview.fullscreen){hero.showControls();return}
        showBroadcasts()
    }
    internal fun showBroadcasts(){
        if(!running || chooser?.isShowing==true || a.isFinishing)return
        fun closed(){
            // Dismissal can be posted after the next picker has already opened.
            if(chooser?.isShowing==true)return
            chooser=null
            if(running && !ui.phone && hero.frame.isShown)hero.frame.requestFocus()
        }
        val early=highlightedGame()?:activeGame
        if(early!=null && (early.canBrowseEarly(now()) ||
            highlighted!=null && preview.activeGame?.let{!GameFinish.same(early,it)}==true)){
            preview.cancelMove()
            dwell?.cancel();dwell=null
            // Open the picker immediately, independently of any pending live lookup.
            // Keep the current broadcast until the user explicitly selects another.
            fun latest()=visible.firstOrNull{it.id==early.id}?.game?.takeIf{GameFinish.same(early,it)}
                ?:activeGame?.takeIf{GameFinish.same(early,it)}?:early
            chooser=DayBroadcasts.pending(ui,preview,early,{partial->preview.discover(latest(),partial)},{candidate->
                val target=latest()
                cancelDwell()
                show(target,false,keepPicker=true)
                preview.pick(target,candidate)
            },::fullscreen,::closed)
            return
        }
        // Left then OK may outrun the debounce. Bind this game before opening its selector.
        if(highlighted!=null)commitHighlight()
        val match=activeGame?:preview.game?:run{
            a.message("Select a game to browse channels")
            return
        }
        chooser=DayBroadcasts.open(ui,preview,match,::fullscreen,::closed)
    }
    private fun fullscreen(){
        if(preview.activeGame==null && activeGame?.let{GameFinish.selectable(it,now())}!=true)return
        if(!preview.fullscreen)activated=true
        preview.full()
    }
    private fun expand(wide:Boolean){
        expanded=wide
        a.resetBlackWatch()
        restoring=true
        if(wide){
            savedFocus=findFocus();priorY=rail.scrollY
            shell.visibility=View.INVISIBLE
            if(!ui.phone)hero.frame.requestFocus()
            a.noteFullscreenPlayback()
        }else{
            shell.visibility=View.VISIBLE
            if(!ui.phone && savedFocus?.requestFocus()!=true)hero.frame.requestFocus()
            rail.scrollTo(0,priorY)
        }
        restoring=false
        hero.controls(wide)
        requestLayout()
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean{
        val down=event.action==KeyEvent.ACTION_DOWN
        if(down)entering=false
        val key=event.keyCode
        val ok=key==KeyEvent.KEYCODE_DPAD_CENTER || key==KeyEvent.KEYCODE_ENTER || key==KeyEvent.KEYCODE_NUMPAD_ENTER
        if(preview.fullscreen){
            if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(down && event.repeatCount==0)switchGame(if(key==KeyEvent.KEYCODE_DPAD_RIGHT)1 else -1)
                return true
            }
            if(key==KeyEvent.KEYCODE_DPAD_UP || key==KeyEvent.KEYCODE_DPAD_DOWN){
                if(down && event.repeatCount==0)preview.cycleBroadcast(if(key==KeyEvent.KEYCODE_DPAD_DOWN)1 else -1){
                    a.message("No other broadcast available for this game")
                }
                return true
            }
            if(ok){
                if(down && event.repeatCount==0)showBroadcasts()
                return true
            }
        }else if(rail.hasFocus()){
            when(key){
                KeyEvent.KEYCODE_DPAD_DOWN->if(down)rail.browse(1)
                KeyEvent.KEYCODE_DPAD_UP->if(down && !rail.browse(-1)){
                    cancelDwell();filters.last().requestFocus()
                }
                KeyEvent.KEYCODE_DPAD_LEFT->if(down && event.repeatCount==0){
                    // A filter or focus restore can land on a different row without
                    // triggering a preview. Left still targets the visible highlight.
                    val row=rail.focusedGame()
                    if(row!=null && highlighted==null && activeGame?.let{GameFinish.same(it,row)}!=true)choose(row,false)
                    hero.frame.requestFocus()
                }
                KeyEvent.KEYCODE_DPAD_RIGHT->Unit
                else->return super.dispatchKeyEvent(event)
            }
            return true
        }else if(hero.frame.isFocused){
            when{
                ok->if(down && event.repeatCount==0)broadcasts()
                key==KeyEvent.KEYCODE_DPAD_DOWN || key==KeyEvent.KEYCODE_DPAD_RIGHT->
                    if(down && event.repeatCount==0 && !rail.restoreRow())filters.last().requestFocus()
                key==KeyEvent.KEYCODE_DPAD_UP->if(down){cancelDwell();filters[1].requestFocus()}
                key==KeyEvent.KEYCODE_DPAD_LEFT->Unit
                else->return super.dispatchKeyEvent(event)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    fun back():Boolean{
        chooser?.takeIf{it.isShowing}?.let{it.dismiss();return true}
        if(!preview.fullscreen)return false
        preview.leaveFull();return true
    }
    fun pause(){
        if(!running)return
        running=false;cancelDwell();removeCallbacks(refresh);expiry?.cancel();stopSelection()
        hero.picture(null);hero.detachPlayer()
        // Drop the reference to the previous PlayerView along with its callbacks.
        savedFocus=null
    }
    override fun onDetachedFromWindow(){pause();super.onDetachedFromWindow()}
}
