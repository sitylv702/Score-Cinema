package com.niteowltv.player

import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.*
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.widget.*
import kotlinx.coroutines.*

/** Elite dashboard. HomeActivity still owns the single guide, schedule and weather subscriptions. */
internal class EliteHome(val host:MainActivity,private val activate:(HomeItem)->Unit,
        private val remember:(HomeItem)->Unit):FrameLayout(host),HomePanel {
    private val m=resources.displayMetrics
    val mobile=host.isHandheld()
    val portrait=mobile && m.widthPixels<m.heightPixels
    // Start the actual five views before EliteHub reads preferences or any rows exist.
    private val headerArt=HomeMasthead(host,portrait)
    private val cardArt=List(4){EliteHomeArt(host,it)}
    private val firstArtFrame=CompletableDeferred<Unit>()
    private val publish=Runnable {
        if(isAttachedToWindow)firstArtFrame.complete(Unit)
    }
    private val firstDraw=object:ViewTreeObserver.OnPreDrawListener{
        override fun onPreDraw():Boolean{
            // Only bundled resources can affect this decision. A failed local attempt
            // releases the window while LocalHomeImage handles recovery independently.
            if(!headerArt.initialized || cardArt.any{!it.initialized})return false
            viewTreeObserver.removeOnPreDrawListener(this)
            // Let the current draw finish before a cached poster can publish a row.
            post(publish)
            return true
        }
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        if(!firstArtFrame.isCompleted)viewTreeObserver.addOnPreDrawListener(firstDraw)
    }
    override fun onDetachedFromWindow(){
        removeCallbacks(publish)
        val observer=viewTreeObserver
        if(observer.isAlive)observer.removeOnPreDrawListener(firstDraw)
        super.onDetachedFromWindow()
    }
    internal suspend fun awaitBranding(){firstArtFrame.await()}

    private val scale=if(mobile)m.density else minOf(m.widthPixels/960f,m.heightPixels/540f)
    fun px(n:Int)=(n*scale+.5f).toInt().coerceAtLeast(1)
    private val inset=px(if(mobile)14 else 15)
    fun stack()=LinearLayout(host).apply{orientation=LinearLayout.VERTICAL}
    fun row()=LinearLayout(host).apply{gravity=Gravity.CENTER_VERTICAL}
    fun weight(gap:Int=0)=LinearLayout.LayoutParams(0,-1,1f).apply{marginStart=gap}
    fun line(label:String,n:Int,bold:Boolean=false,tint:Int=Signature.white,lines:Int=1)=TextView(host).apply{
        text=label;setTextColor(tint);setTextSize(0,n*scale);gravity=Gravity.CENTER_VERTICAL
        maxLines=lines;includeFontPadding=false;ellipsize=TextUtils.TruncateAt.END
        if(bold)typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    }
    fun chip(text:String,fn:()->Unit)=line(text,if(mobile)14 else 13,true).apply{
        gravity=Gravity.CENTER;setPadding(px(11),0,px(11),0)
        background=EliteGlass.control(host,0xd3121f2b.toInt(),0x77537186,Signature.raised,px(28).toFloat())
        EliteGlass.button(this,text,fn)
    }
    fun control(label:String,fn:()->Unit)=chip(label,fn).apply{
        background=HomeGold.focus(this@EliteHome,HomeGold.edge,false)
        setTextColor(HomeGold.ivory)
    }
    private fun box(w:Int=-1,h:Int=-1,g:Int=Gravity.START or Gravity.TOP)=LayoutParams(w,h,g)
    private fun gradient(direction:GradientDrawable.Orientation,vararg colors:Int)=View(host).apply{
        background=GradientDrawable(direction,colors)
    }
    override val buttons=linkedMapOf<HomeItem,View>()
    override val weather=line("Las Vegas, NV",12,false,Signature.gray)
    override var onDate:(Long,Boolean)->Unit={_,_->}
    override var onSport:()->Unit={}
    val hub=EliteHub(this)
    private val root=stack()
    private val feed=stack()
    private val sections=mutableListOf<LinearLayout>()
    internal fun trackSection(group:LinearLayout){sections.add(group)}
    private val scroll=object:ScrollView(host){
        init{isVerticalScrollBarEnabled=false;isFocusable=false;addView(feed)}
        // The header sits outside the viewport. Reveal each heading together with its focused row.
        override fun computeScrollDeltaToGetChildRectOnScreen(rect:Rect):Int{
            val delta=super.computeScrollDeltaToGetChildRectOnScreen(rect)
            val section=sections.firstOrNull{it.hasFocus()}?:return delta
            val top=(section.parent as View).top+section.top
            if(section.height>height || rect.top !in top until top+section.height)return delta
            return (scrollY+delta).coerceIn(top+section.height-height,top)-scrollY
        }
        // A touch fling can settle halfway through a title. Align only that title on release.
        private var dragging=false
        private val align=Runnable{
            if(!dragging)for(section in sections){
                if(!section.isShown)continue
                val top=(section.parent as View).top+section.top
                if(scrollY>top && scrollY<top+section.getChildAt(0).bottom){
                    smoothScrollTo(0,top)
                    break
                }
            }
        }
        override fun onTouchEvent(event:MotionEvent):Boolean{
            dragging=event.actionMasked!=MotionEvent.ACTION_UP && event.actionMasked!=MotionEvent.ACTION_CANCEL
            if(!dragging){removeCallbacks(align);postDelayed(align,120)}
            return super.onTouchEvent(event)
        }
        override fun onScrollChanged(x:Int,y:Int,oldX:Int,oldY:Int){
            super.onScrollChanged(x,y,oldX,oldY)
            removeCallbacks(align)
            if(!dragging && isInTouchMode)postDelayed(align,120)
        }
        override fun onDetachedFromWindow(){removeCallbacks(align);super.onDetachedFromWindow()}
    }
    private lateinit var searchButton:View
    private lateinit var settingsButton:View
    private val connection=line("",12,false,Signature.gray)
    private val sportsRow=EliteRail(this,true)
    private val leagueMenu=EliteLeagueMenu(this,::chooseLeague)
    private val compactFilters=mobile && m.widthPixels<px(720)
    private val leagueStrip=row()
    private val shortcuts=HorizontalScrollView(host).apply{
        isHorizontalScrollBarEnabled=false;isFocusable=false;addView(leagueStrip)
    }
    internal var chosen=SportsFollows.ALL
        private set
    private var shownShortcuts=emptyList<String>()
    private var shownSelection=""
    private var restoreItem:String?=null
    private var savedViewer:String?=null
    private var pendingLeague:String?=null
    fun railFocus(key:String){last=key;restoreItem=null}
    private var historyArt=emptyMap<String,List<String>>()
    fun artwork(v:ImageView,urls:List<String>):Job?{
        val loader=images?:return null
        return loader.loadLandscape(host,v,urls)
    }
    private lateinit var releases:EliteReleases
    private val watching=EliteRail(this,false)
    private val datePick=control("Today"){dates()}
    var day=ScheduleDates.today()
    var events=emptyList<HomeEvent>()
    var message="Loading schedule…"
    internal var cinema=emptyList<Spotlight>()
        private set
    var viewer:String?=null
    private var openEvent:(HomeEvent)->Unit={}
    private var images:HomeImages?=null
    private var load:Job?=null
    private var active=false
    private var last="card-sports"
    private var pending:String?=null
    private var savedY=0
    init{
        tag="elite-home";setBackgroundColor(Color.BLACK)
        // Only the feed scrolls. Header utilities stay in normal layout.
        addView(root,box())
        addHeader(root)
        scroll.tag="elite-feed"
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        navigation();panels()
        refresh();updateWatching()
    }
    private fun mark(v:View,name:String,item:HomeItem?=null){
        v.tag=name
        if(item!=null)buttons[item]=v
        v.setOnFocusChangeListener{_,on->if(on){last=name;if(item!=null)remember(item)}}
    }
    private fun clock(format:String)=TextClock(host).apply{
        timeZone="America/Los_Angeles";format12Hour=format;format24Hour=format.replace("h:mm a","HH:mm")
        setTextColor(Signature.white);setTextSize(0,scale*14);gravity=Gravity.CENTER_VERTICAL
    }
    private fun addHeader(head:LinearLayout){
        head.addView(headerArt,-1,-2)
        fun rule(){head.addView(View(host).apply{setBackgroundColor(HomeGold.edge)},-1,px(1))}
        rule()
        val tight=mobile && m.widthPixels<px(590)
        val bar=px(if(mobile)48 else 25)
        val strip=row().apply{
            tag="elite-branding"
            setPadding(px(3),0,px(5),0)
            gravity=Gravity.CENTER_VERTICAL or Gravity.END
            setBackgroundColor(Color.BLACK)
        }
        fun divider(){strip.addView(View(host).apply{setBackgroundColor(HomeGold.edge)},px(1),bar*3/5)}
        fun fit(t:TextView,max:Int,lines:Int=1){
            t.gravity=Gravity.CENTER
            t.maxLines=lines
            t.includeFontPadding=false
            t.setPadding(px(2),0,px(2),0)
            t.setTextColor(HomeGold.ivory)
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(t,px(9),px(max),1,0)
        }
        val time=clock(if(tight)"MMM d\nh:mm a" else "EEE, MMM d    h:mm a")
        fit(time,if(mobile)13 else 12,if(tight)2 else 1)
        fit(weather,if(mobile)13 else 12,if(tight)2 else 1)
        if(mobile){
            strip.addView(time,LinearLayout.LayoutParams(0,-1,if(tight)1f else 1.2f))
            strip.addView(weather,LinearLayout.LayoutParams(0,-1,1.65f))
        }else{
            strip.addView(time,px(151),-1)
            strip.addView(weather,px(201),-1)
        }
        divider()
        fit(connection,if(mobile)12 else 11)
        strip.addView(connection,px(if(tight)42 else 61),-1)
        divider()
        fun icon(name:String,key:String,fn:()->Unit):View{
            val v=FrameLayout(host).apply{
                background=HomeGold.focus(this@EliteHome);EliteGlass.button(this,name,fn)
                val side=px(if(mobile)20 else 15)
                addView(Signature.icon(host,name),box(side,side,Gravity.CENTER))
            }
            mark(v,key,when(key){"search"->HomeItem.SEARCH;"settings"->HomeItem.SETTINGS;else->null})
            strip.addView(v,px(if(!mobile)37 else if(m.widthPixels<px(365))39 else 46),-1)
            return v
        }
        searchButton=icon("Search","search"){route("search")}
        divider()
        settingsButton=icon("Settings","settings"){route("settings")}
        divider()
        icon("Notifications","notifications"){hub.notifications()}
        head.addView(strip,-1,bar)
        rule()
    }
    private fun navigation(){
        val labels=listOf("Live TV","Sports Center","MultiView Pro","On Demand")
        val items=listOf(HomeItem.LIVE,HomeItem.SPORTS,HomeItem.MULTI,HomeItem.ON_DEMAND)
        val keys=listOf("live","sports","multi","demand")
        val all=mutableListOf<View>()
        val rail=row().apply{setPadding(inset,px(5),inset,px(3))}
        val gap=px(if(portrait)4 else 8)
        val available=(m.widthPixels-2*inset-(keys.size-1)*gap)/keys.size
        for(i in keys.indices){
            val name=labels[i]
            val tile=FrameLayout(host).apply{
                HomeGold.decorate(this@EliteHome,this,HomeGold.edge)
                addView(cardArt[i],box())
                addView(gradient(GradientDrawable.Orientation.TOP_BOTTOM,0,0,0x11000000,0xc0000000.toInt()),box())
                EliteGlass.button(this,name){route(keys[i])}
                addView(line(name,if(portrait)13 else if(mobile)15 else 17,true,HomeGold.ivory,2).apply{
                    typeface=Typeface.DEFAULT_BOLD
                    gravity=if(portrait)Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.BOTTOM
                    if(portrait){
                        val word=paint.measureText("MultiView")
                        setTextSize(0,minOf(textSize,textSize*(available-px(5))/word))
                    }
                    setShadowLayer(px(3).toFloat(),0f,1f,Color.BLACK)
                },box(-1,px(42),Gravity.BOTTOM).apply{marginStart=px(if(portrait)2 else 10);marginEnd=px(if(portrait)2 else 4);bottomMargin=px(7)})
            }
            mark(tile,"card-"+keys[i],items[i]);all.add(tile)
            rail.addView(tile,weight(if(i==0)0 else gap))
        }
        val cardHeight=if(portrait)available*3/4 else available*9/16
        feed.addView(rail,-1,cardHeight+rail.paddingTop+rail.paddingBottom)
        searchButton.nextFocusDownId=all[all.lastIndex-1].id
        settingsButton.nextFocusDownId=all.last().id
        findViewWithTag<View>("notifications").nextFocusDownId=all.last().id
        all.forEachIndexed{i,v->
            v.nextFocusUpId=if(i<all.lastIndex)searchButton.id else settingsButton.id
            v.nextFocusLeftId=all[(i-1).coerceAtLeast(0)].id;v.nextFocusRightId=all[(i+1).coerceAtMost(all.lastIndex)].id
        }
    }
    val cardGap get()=px(6)
    fun cellWidth():Int=if(mobile)px(206) else (m.widthPixels-2*inset-2*px(34)+cardGap)/5-cardGap
    val gridWidth:Int get(){
        val window=m.widthPixels-2*inset
        val fit=if(mobile)maxOf(px(224),minOf(px(272),window-px(68))) else (window-3*cardGap)/4
        return (fit/16).coerceAtLeast(1)*16
    }
    // Keep the View All grid independent. Round Home tiles to whole 16:9 pixel units.
    val cinemaWidth:Int get()=((gridWidth/16*3+2)/4).coerceAtLeast(1)*16
    val cinemaHeight:Int get()=cinemaWidth/16*9
    private fun panels(){
        val wrap=stack().apply{setPadding(inset,px(7),inset,px(2))}
        mark(datePick,"dates");mark(leagueMenu.button,"elite-league")
        val controls=row().apply{
            gravity=Gravity.CENTER
            fun addFilter(v:TextView,w:Int){
                if(mobile){
                    v.setPadding(px(5),0,px(5),0)
                    v.setTextSize(0,px(13).toFloat())
                }
                val gap=if(childCount==0)0 else px(6)
                val params=if(compactFilters)LinearLayout.LayoutParams(0,-1,w.toFloat())
                           else LinearLayout.LayoutParams(px(w),-1)
                params.marginStart=gap
                addView(v,params)
            }
            addFilter(leagueMenu.button,158)
            addFilter(datePick,82)
            if(!compactFilters)addView(shortcuts.apply{visibility=GONE},weight(px(6)))
        }
        fun panel(label:String,body:EliteRail,right:Boolean){
            val more=control("View All  ›"){if(right)hub.page("Continue Watching") else hub.sports()}
            more.background=HomeGold.focus(this@EliteHome);mark(more,if(right)"continue" else "sports-all")
            val group=stack().apply{
                if(right)tag="watch-group"
                setPadding(0,px(3),0,px(2))
                addView(row().apply{
                    val heading=HomeGold.header(this@EliteHome,label)
                    if(!right){
                        EliteGlass.button(heading,"Open Sports Center"){hub.sports()}
                        heading.background=HomeGold.focus(this@EliteHome)
                        mark(heading,"sports-heading")
                    }
                    addView(heading,if(right || compactFilters)weight() else LinearLayout.LayoutParams(px(if(mobile)222 else 242),-1))
                    if(!right && !compactFilters)addView(controls,LinearLayout.LayoutParams(0,px(if(mobile)38 else 24),1f))
                    if(right && (!portrait || m.widthPixels>=px(380))){
                        for(step in listOf(-1,1)){
                            val arrow=control(if(step<0)"‹" else "›"){body.step(step)}.apply{
                                contentDescription=(if(step<0)"Previous " else "Next ")+label
                                setPadding(0,0,0,0);setTextSize(0,scale*21)
                                background=HomeGold.focus(this@EliteHome)
                            }
                            addView(arrow,px(if(mobile)36 else 30),-1)
                        }
                    }
                    addView(more,-2,-1)
                },-1,px(if(mobile)42 else 28))
                if(!right && compactFilters)addView(controls,-1,px(44))
                addView(row().apply{
                    fun arrow(n:Int)=control(if(n<0)"‹" else "›"){body.step(n)}.apply{
                        contentDescription=(if(n<0)"Previous " else "Next ")+label
                        setPadding(0,0,0,0);setTextSize(0,scale*21)
                    }
                    if(right){
                        addView(body,weight())
                    }else{
                        val w=px(if(mobile)34 else 25)
                        addView(arrow(-1),w,w);addView(body,weight(px(34)-w).apply{marginEnd=px(34)-w})
                        addView(arrow(1),w,w)
                    }
                },LinearLayout.LayoutParams(-1,0,1f).apply{topMargin=px(4)})
            }
            val h=if(right)cinemaHeight+px(if(mobile)42 else 28)+px(3)+px(2)+px(4)+px(3)+px(2)
                else px(if(mobile)if(compactFilters)196 else 152 else 120)
            trackSection(group)
            wrap.addView(group,LinearLayout.LayoutParams(-1,h).apply{if(right)topMargin=px(6)})
        }
        panel("Live & Upcoming Sports",sportsRow,false)
        panel("Continue Watching",watching,true)
        feed.addView(wrap,-1,-2)
        releases=EliteReleases(this,scroll,wrap).apply{setPadding(inset,0,inset,px(10))}
        feed.addView(releases,-1,-2)
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean{
        if(event.action==KeyEvent.ACTION_DOWN && event.keyCode==KeyEvent.KEYCODE_DPAD_DOWN &&
            ::releases.isInitialized){
            val origin=findFocus()
            if(origin!=null && releases.down(origin))return true
        }
        return super.dispatchKeyEvent(event)
    }
    fun route(key:String){
        when(key){
            "home"->{
                scroll.scrollTo(0,0)
                if(!isInTouchMode){
                    // On a short landscape screen a card below the photo would scroll
                    // the banner out of view again. Keep focus in the header.
                    val card=buttons[HomeItem.SPORTS]
                    val rowBottom=(card?.parent as? View)?.bottom ?: 0
                    if(mobile && !portrait && rowBottom>scroll.height)searchButton.requestFocus()
                    else card?.requestFocus()
                }
            }
            "sports"->hub.sports()
            "live"->activate(HomeItem.LIVE)
            "multi"->activate(HomeItem.MULTI)
            "demand"->activate(HomeItem.ON_DEMAND)
            "search"->activate(HomeItem.SEARCH)
            "settings"->activate(HomeItem.SETTINGS)
        }
    }
    fun dockFocus(){searchButton.requestFocusFromTouch()}
    fun dates()=ScheduleDates.pick(host,day){onDate(it,true)}
    fun gameDay(date:Long=day){host.startActivity(Intent(host,PlayerActivity::class.java).putExtra("mode","sports")
        .putExtra("initial-sport",SportsCatalog.DAY).putExtra(ScheduleDates.EXTRA,date))}
    fun play(e:HomeEvent)=openEvent(e)
    fun details(e:HomeEvent)=EventLabels.detail(e)
    fun key(e:HomeEvent)=(if(e.fight)"fight:" else "game:")+e.id
    fun ranked()=hub.pins.rank(events)
    private fun chooseLeague(id:String){
        if(viewer==null && load?.isActive==true)pendingLeague=id
        if(chosen==id){renderSports();return}
        chosen=id
        viewer?.let{host.getSharedPreferences("elite-follows",0).edit().putString("home-league-$it",id).apply()}
        renderSports()
    }
    private fun leagueBar(){
        val keys=if(compactFilters)emptyList() else hub.pins.leagues.filterNot{it==SportsFollows.ALL}.sorted()
        if(shownShortcuts!=keys){
            val focused=shortcuts.findFocus()?.tag
            leagueStrip.removeAllViews()
            shortcuts.visibility=if(keys.isEmpty())GONE else VISIBLE
            for(id in keys){
                val option=control(id){chooseLeague(id)}.apply{setTextSize(0,scale*if(mobile)13 else 12)}
                mark(option,"league-"+id)
                leagueStrip.addView(option,LinearLayout.LayoutParams(-2,-1).apply{marginEnd=px(4)})
            }
            if(focused!=null)(leagueStrip.findViewWithTag<View>(focused)?:leagueMenu.button).requestFocus()
            shownShortcuts=keys;shownSelection=""
        }
        if(shownSelection!=chosen){
            leagueMenu.display(chosen)
            shownSelection=chosen
            for((i,id) in keys.withIndex()){
                val v=leagueStrip.getChildAt(i) as TextView
                v.text=if(id==chosen)"✓  $id" else id
                v.contentDescription=if(id==chosen)"$id, selected" else id
                if(id==chosen)shortcuts.post{
                    if(!shortcuts.hasFocus() || v.hasFocus())shortcuts.scrollTo((v.left+v.width/2-shortcuts.width/2).coerceAtLeast(0),0)
                }
            }
        }
    }
    private fun renderSports(){
        leagueBar()
        val rows=EliteLeagueMenu.filter(events,hub.pins,chosen)
        val items=rows.map{e->
            val g=e.game
            val compact=if(g!=null && g.second.name.isNotBlank())
                listOf(g.first.dayShort(),e.score.ifBlank{"vs"},g.second.dayShort()).joinToString("  ")
                else e.shortTitle.ifBlank{e.title}
            val info=EventLabels.compact(e.copy(score=""))
            RailItem(key(e),compact,info,e.live,e.images.take(2),league=e.league,event=e){
                if(EventLabels.watchable(e))play(e) else hub.matchup(EventLabels.safe(e))
            }
        }.ifEmpty{
            listOf(RailItem("empty-sports","Sports Center",hub.pins.missing(chosen) ?: if(events.isEmpty())message else "No games matching this filter"){hub.sports()})
        }
        sportsRow.render("sports:${viewer.orEmpty()}:$chosen:${ScheduleSports.ALL}",items)
        restoreRailFocus()
    }
    fun refresh(){renderSports()}
    private fun updateWatching(){
        val items=cinema.filter{it.label=="Continue Watching"}.map{s->
            RailItem(s.id,s.title,s.meta.ifEmpty{s.action},art=historyArt[s.id].orEmpty(),progress=s.progress){s.invoke()}
        }.ifEmpty{listOf(RailItem("empty-watch","Open On Demand","Nothing to resume yet"){route("demand")})}
        watching.render("history:${viewer.orEmpty()}",items)
        restoreRailFocus()
    }
    private fun restoreRailFocus(){
        val key=restoreItem?:return
        if(isInTouchMode)return
        if(sportsRow.focus(key) || watching.focus(key))restoreItem=null
    }
    override fun setSport(value:String){}
    override fun loadingMessage()="Loading schedule…"
    override fun setEventDate(day:Long,anchor:Long){
        this.day=day
        val today=ScheduleDates.today()
        val label=if(day==today || ScheduleDates.key(day)==ScheduleDates.key(today))"Today  ›" else GameCalendar.format(day,"MMM d  ›")
        if(datePick.text!=label || datePick.contentDescription==null){
            datePick.text=label
            datePick.contentDescription="Select date, "+label
        }
    }
    override fun showEvents(rows:List<HomeEvent>,logos:LogoLoader?,message:String,open:(HomeEvent)->Unit){
        openEvent=open
        if(events==rows && this.message==message)return
        events=rows;this.message=message;refresh()
    }
    override fun returnToEvent(key:String){pending=key}
    override fun rememberRail(out:Bundle){out.putString("elite-focus",last);out.putInt("elite-scroll",scroll.scrollY);sportsRow.save(out);watching.save(out)}
    override fun restoreRail(saved:Bundle){pending=saved.getString("elite-focus");savedY=saved.getInt("elite-scroll");sportsRow.restore(saved);watching.restore(saved)}
    override fun restoreReturningCard():Boolean{
        val target=pending?:last;pending=null
        if(!isInTouchMode){
            if(target.startsWith("poster:") || target.startsWith("all-"))releases.restore(target)
            else if(target.startsWith("game:") || target.startsWith("fight:") || target.startsWith("cinema:")){
                restoreItem=target;restoreRailFocus()
            }else (findViewWithTag<View>(target)?:buttons[HomeItem.SPORTS])?.requestFocus()
        }
        if(savedY>0)post{scroll.scrollTo(0,savedY);savedY=0}
        return true
    }
    private val preferenceChange=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(active && (key==null || key.startsWith("clubs-") || key.startsWith("teams-") || key.startsWith("leagues-") || key=="director-teams"))
            post{if(active){val old=hub.pins;hub.load();if(hub.pins!=old){refresh()}}}
    }
    private fun watchPins(listen:Boolean){
        for(store in listOf("elite-follows","player"))with(host.getSharedPreferences(store,0)){
            if(listen)registerOnSharedPreferenceChangeListener(preferenceChange)
            else unregisterOnSharedPreferenceChangeListener(preferenceChange)
        }
    }
    private suspend fun updateConnection(c:Context){
        val online=withContext(Dispatchers.IO){
            runCatching{
                val cm=c.getSystemService(ConnectivityManager::class.java)
                cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
            }.getOrDefault(false)
        }
        if(!active)return
        connection.text=if(online)"Online" else "Offline"
        if(!portrait){
            val dot=GradientDrawable().apply{
                shape=GradientDrawable.OVAL
                setColor(if(online)0xff45d585.toInt() else 0xffa69e94.toInt())
                setBounds(0,0,px(6),px(6))
            }
            connection.compoundDrawablePadding=px(4)
            connection.setCompoundDrawables(dot,null,null,null)
        }
    }
    fun networkRestored(){if(active && ::releases.isInitialized)releases.networkRestored()}
    fun start(scope:CoroutineScope){
        if(active)return
        active=true;watchPins(true);images=HomeImages(scope)
        load=scope.launch{
            val c=host.applicationContext
            // Connectivity is for the status dot only. Never gate local profile data on Binder.
            launch { updateConnection(c) }
            val id=withContext(Dispatchers.IO){SportsFollows.viewer(c)}
            if(!active)return@launch
            if(savedViewer!=id){
                savedViewer=id
                chosen=if(id==null)SportsFollows.ALL else host.getSharedPreferences("elite-follows",0).getString("home-league-$id",null)?:SportsFollows.ALL
            }
            viewer=id
            chosen=EliteLeagueMenu.restore(chosen)
            pendingLeague?.let{choice->
                chosen=choice;pendingLeague=null
                if(id!=null)host.getSharedPreferences("elite-follows",0).edit().putString("home-league-$id",choice).apply()
            }
            // Start both shelves without waiting for the history projection or artwork.
            if(id!=null)launch {
                val (titles,art)=withContext(Dispatchers.IO){
                    val data=runCatching{HomeContent.cinema(c).filter{it.profile==id}}.getOrDefault(emptyList())
                    data to data.filter{it.row=="Continue Watching"}.associate{it.identity to HomeGold.backgrounds(it)}
                }
                if(isActive && active && viewer==id){
                    historyArt=art;cinema=titles.map{it.asSpotlight(host)}
                    updateWatching()
                }
            }
            if(id!=null && c is EliteReleaseSource){
                val loader=images
                releases.start(scope,id,c){url->loader?.image(c,url,true,true)}
            }
            hub.load();refresh()
        }
    }
    fun stop(){
        watchPins(false)
        sportsRow.remember();watching.remember();active=false;load?.cancel();images?.stop();images=null
        val prior=last
        releases.stop()
        leagueMenu.dismiss();pendingLeague=null
        historyArt=emptyMap();cinema=emptyList();viewer=null;hub.load();updateWatching();refresh()
        last=prior
    }
    // A TV window can detach and reattach while this activity remains started.
    // MainActivity.onStop owns cancellation, including all image reads.
}

/** All six tiles and the header share a single asynchronous, density-independent decode. */
internal class RefinedArt(ctx:Context,private val slot:Int):View(ctx){
    private val src=Rect()
    private val dst=Rect()
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG)
    override fun onDraw(c:Canvas){
        val b=DashboardArt.frame(this,R.drawable.refined_home)?:return
        val w=if(slot<0)b.width else b.width/2
        val h=b.height/4
        val x=if(slot<0)0 else slot%2*w
        val y=if(slot<0)0 else (1+slot/2)*h
        src.set(x+2,y+2,x+w-2,y+h-2)
        if(width==0 || height==0)return
        // Keep the skyline and stadium undistorted on narrow phones.
        val visible=height*w/h
        if(slot<0 && visible>width){
            val dx=((visible-width)*.67f).toInt()
            dst.set(-dx,0,visible-dx,height)
        }else dst.set(0,0,width,height)
        c.drawBitmap(b,src,dst,ink)
    }
}

/** The Home wordmark never shares the status strip or the backdrop's aspect ratio. */
internal class HomeMasthead(c:Context,private val portrait:Boolean):View(c){
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds=RectF()
    private val dst=RectF()
    private val brand=LocalHomeImage.layer(this,true,portrait)
    private val ribbon=LocalHomeImage.layer(this,false,portrait)
    val initialized get()=brand.firstAttemptFinished && ribbon.firstAttemptFinished
    init{tag="home-masthead";contentDescription="Score Cinema";setBackgroundColor(Color.BLACK)}
    override fun onMeasure(w:Int,h:Int){
        val width=MeasureSpec.getSize(w)
        val height=if(portrait)(width*3+10)/20 else (width+5)/10
        setMeasuredDimension(width,resolveSize(height,h))
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        brand.resize(w)
        ribbon.resize(w)
    }
    override fun onDraw(c:Canvas){
        val w=width.toFloat()
        val h=height.toFloat()
        bounds.set(0f,0f,w,h)
        ribbon.bitmap?.let{aspectFit(c,it,bounds,ink,dst)}
        bounds.inset(0f,h*.034f)
        brand.bitmap?.let{aspectFit(c,it,bounds,ink,dst)}
    }
}
