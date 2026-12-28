package com.niteowltv.player

import android.content.*
import android.graphics.Color
import android.net.*
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import java.util.Calendar

internal enum class NightPage(val label:String){
    HOME("Fight Night & PPV"), BOX("Boxing"), MMA("MMA"), PPV("Pay-Per-View"), CALENDAR("Fight Schedule"),
    FIGHTERS("Favorite Fighters"), PROMOS("Fight Promotions"), EVENT("Event Coverage"), PROFILE("Fighter Profile"), STORY("Fight News")
}
internal class NightVisit(val page:NightPage,val fight:Fight?=null,val person:NightPerson?=null,val story:NightStory?=null){
    var sport=""
    var promotion=""
    var query=""
    var mine=false
    var limit=24
    var focus=""
    var y=0
    val positions=mutableMapOf<String,Int>()
}
internal class EliteFightNight(val a:PlayerActivity,val data:NightData=NightData(a)):FrameLayout(a){
    val ui=SportsSkin(a).apply{platinum=true}
    val panels=NightPanels(this)
    private val routes=mutableListOf(a.intent.getStringExtra("explore-fighters")?.takeIf{a.intent.getBooleanExtra("night-from-center",false)}?.let{league->
        NightVisit(NightPage.FIGHTERS).apply{
            if(league=="Boxing")sport="Boxing" else promotion=league
        }
    }?:NightVisit(NightPage.HOME))
    val page get()=routes.last()
    private var owner:Job?=null
    var work:CoroutineScope?=null
        private set
    var follows=NightFollows(a,null)
        private set
    var feed=NightFeed(emptyList(),emptyList(),emptyList(),emptyList())
        private set
    var loading=true
        private set
    private var ready=false
    private var current:List<Fight>?=null
    private var extra=emptyList<Fight>()
    private var direct=a.intent.getStringExtra("fight-id")
    private var body=a.box()
    private var scroll:ScrollView?=null
    private var clock:TextView?=null
    private var count:TextView?=null
    private var displayed:Fight?=null
    private var guideJob:Job?=null
    private var detailJob:Job?=null
    private var profileJob:Job?=null
    private val detailed=mutableMapOf<String,Fight>()
    private val profiles=mutableMapOf<String,NightProfile>()
    private val methods=mutableMapOf<String,String>()
    private var sources=emptyList<Broadcast>()
    val month:Calendar=Calendar.getInstance(GameCalendar.zone).apply{timeInMillis=data.now();set(Calendar.DAY_OF_MONTH,1);set(Calendar.HOUR_OF_DAY,12)}
    var day=0
    var myFighters=false
    var myPromotions=false
    private var lastMinute=-1L
    private var merging:Job?=null
    private val tick=object:Runnable{
        override fun run(){
            if(work==null)return
            val t=data.now()
            if(sources.any{(it.until?:Long.MAX_VALUE)<=t})guideChanged()
            val minute=t/60000
            if(minute!=lastMinute){lastMinute=minute;clock?.text=GameCalendar.format(t,"EEE, MMM d    h:mm a")}
            val f=displayed
            if(f!=null)count?.text=NightRules.countdown(f,t)?:if(NightRules.eligible(f,t))f.state else "Awaiting update"
            if(merging?.isActive!=true && feed.schedule.any{it.state.endsWith("LIVE") && !NightRules.eligible(it,t) || !it.dateOnly && it.state=="UPCOMING" && it.start<=t}){
                rebind()
            }
            postDelayed(this,if(count!=null || sources.isNotEmpty())1000 else 15000)
        }
    }
    init{tag="elite-fight-night";setBackgroundColor(Color.BLACK)}
    override fun onMeasure(w:Int,h:Int){
        val width=MeasureSpec.getSize(w)
        if(ui.phone && width>0 && ui.format!=ui.formatFor(width)){ui.format=ui.formatFor(width);render()}
        super.onMeasure(w,h)
    }
    fun resume(){
        if(owner?.isActive==true)return
        val job=SupervisorJob(a.scope.coroutineContext[Job])
        val jobs=CoroutineScope(a.scope.coroutineContext+job)
        owner=job;work=jobs
        render()
        jobs.launch{
            follows=NightFollows(a,data.viewer())
            if(!ready){myFighters="fighter" in follows.dayFilter();myPromotions="promo" in follows.dayFilter()}
            ready=true
            requestRender()
            jobs.launch{
                data.observe{rows->
                    if(current==rows)return@observe
                    NetworkPolicy.fights(a.pref,current,rows,data.now())
                    current=rows;rebind()
                }
            }
            jobs.launch{
                do{
                    coroutineScope{
                        launch{data.publishers{key,rows->
                            if(published[key]!=rows){published[key]=rows;rebind()}
                        }}
                        val next=attempt{data.schedule()}
                        if(next!=null && next!=extra){extra=next;rebind()}
                    }
                    if(loading){loading=false;requestRender()}
                    delay(900000L)
                }while(isActive)
            }
            jobs.launch{
                do{
                    val news=attempt{data.stories()}.orEmpty()
                    val videos=attempt{data.videos()}.orEmpty()
                    if(news!=feed.stories || videos!=feed.videos){feed=feed.copy(stories=news,videos=videos);requestRender()}
                    delay(900000L)
                }while(isActive)
            }
            loadPage()
        }
    }
    private suspend fun <T> attempt(fn:suspend ()->T):T?=try{fn()}catch(e:CancellationException){throw e}catch(_:Exception){null}
    // Build the initial shell immediately. Synchronous cache hits then share a single
    // main-loop redraw. Direct navigation and changes to the viewport stay synchronous.
    private var queued=false
    private var updateHome:(()->Unit)?=null
    private val redraw=Runnable{
        queued=false
        if(owner?.isActive==true){
            val refresh=updateHome
            if(page.page==NightPage.HOME && refresh!=null)refresh() else render()
        }
    }
    private fun requestRender(){
        if(!queued && owner?.isActive==true)queued=post(redraw)
    }
    private fun cancelRender(){if(queued){removeCallbacks(redraw);queued=false}}
    fun pause(){cancelRender();remember();owner?.cancel();owner=null;work=null;removeCallbacks(tick);sources=emptyList()}
    override fun onDetachedFromWindow(){pause();super.onDetachedFromWindow()}
    private val published=linkedMapOf<String,List<Fight>>()
    private fun rebind(){
        merging?.cancel()
        val primary=current.orEmpty()
        val added=extra+published.values.flatten()
        merging=work?.launch{
            val (up,recent)=data.merge(primary,added)
            if(isActive && (up!=feed.schedule || recent!=feed.results))applyFeed(up,recent)
        }
    }
    private fun applyFeed(up:List<Fight>,recent:List<Fight>){
        feed=feed.copy(schedule=up,results=recent)
        val target=direct?.let{id->(up+recent).firstOrNull{it.id==id}}
        if(target!=null){direct=null;event(target);return}
        if(page.page==NightPage.EVENT)guideChanged()
        requestRender()
    }
    private fun selected():Fight?{
        val orig=page.fight?:return null
        val fresh=(feed.schedule+feed.results).find{it.id==orig.id}
        val terminal=(current.orEmpty()+extra).filter{it.id==orig.id && it.state in listOf("FINAL","CANCELLED","POSTPONED")}.maxByOrNull{it.verifiedAt}
        val f=fresh?:terminal?:orig
        val d=detailed[f.id]?.takeIf{it.start==f.start}?:return GuardianPro.verified(f,data.now())
        if(f.state in listOf("CANCELLED","POSTPONED"))return f
        if(d.state in listOf("CANCELLED","POSTPONED","FINAL") && d.verifiedAt>=f.verifiedAt)return NightRules.join(d,f)
        val clean=if(d.sourceUrl.isNotBlank())d.copy(state=f.state,verifiedAt=f.verifiedAt) else f
        return NightRules.join(clean,d).let{joined->
            if(f.card.isNotEmpty() && f.card.all{it.a.teamId.isBlank()} && d.card.size>f.card.size)joined.copy(card=FightData.mergeCard(f,d))
            else joined
        }.let(NightRules::order)
    }
    private fun loadPage(){
        val target=page
        detailJob?.cancel();profileJob?.cancel();guideJob?.cancel();sources=emptyList()
        target.fight?.let{f->
            guideChanged()
            detailJob=work?.launch{
                val loaded=attempt{data.detail(f)}?:return@launch
                if(isActive && page===target && f.id==loaded.id){
                    detailed[f.id]=loaded;render();guideChanged()
                }
            }
        }
        target.person?.let{p->
            profileJob=work?.launch{
                val profile=attempt{data.profile(p)}?:return@launch
                if(isActive && page===target){profiles[NightRules.key(p.side)]=profile;render()}
            }
        }
    }
    fun guideChanged(){
        val f=selected()?:return
        guideJob?.cancel()
        guideJob=work?.launch{
            val list=attempt{data.options(f)}.orEmpty()
            if(isActive && selected()?.id==f.id && list!=sources){sources=list;render()}
        }
    }
    private fun remember(){
        if(childCount==0)return
        findFocus()?.tag?.toString()?.let{page.focus=it}
        page.y=scroll?.scrollY?:0
        for(k in listOf("night-news","night-results","night-filters","night-actions")){
            findViewWithTag<View>(k)?.let{page.positions[k]=it.scrollX}
        }
    }
    private fun go(next:NightVisit){
        direct=null;remember();routes.add(next);sources=emptyList();render(false)
        // Only a new event visit opens the picker. Guide and card refreshes, Back and
        // resume can render the same details again without reopening it.
        if(next.page==NightPage.EVENT)displayed?.let{f->
            if(GuardianPro.verified(f,data.now()).state=="UPCOMING")a.earlyBroadcasts(f)
        }
        loadPage()
    }
    fun destination(i:Int)=go(NightVisit(listOf(NightPage.BOX,NightPage.MMA,NightPage.PPV,NightPage.CALENDAR)[i]))
    fun event(f:Fight)=go(NightVisit(NightPage.EVENT,fight=f))
    fun profile(p:NightPerson)=go(NightVisit(NightPage.PROFILE,person=p))
    fun article(story:NightStory)=go(NightVisit(NightPage.STORY,story=story))
    fun picker(promo:Boolean,sport:String)=go(NightVisit(if(promo)NightPage.PROMOS else NightPage.FIGHTERS).apply{this.sport=sport})
    fun back():Boolean{
        if(routes.size==1)return false
        routes.removeAt(routes.lastIndex);sources=emptyList();render(false);loadPage();return true
    }
    private fun route(dest:String){
        when(dest){
            "home"->{
                val intent=Intent(a,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                a.startActivity(intent);a.finish()
            }
            "demand"->a.startActivity(Intent().setClassName(a,"com.niteowltv.ondemand.MainActivity"))
            "sports"->{if(!a.intent.getBooleanExtra("night-from-center",false))a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode",SportsCenter.MODE));a.finish()}
            else->a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode",dest))
        }
    }
    private fun header():View=with(ui){
        val frame=FrameLayout(a)
        if(!Signature.reduced)frame.addView(CommandRibbon(a).apply{alpha=.74f},-1,-1)
        val row=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL}
        val logo=a.box().apply{
            slot(DashboardPicture(a,DashboardImage.OWL),4.4f)

        }
        row.addView(logo,px(if(narrow)101 else 143),px(if(narrow)45 else 56))
        row.addView(View(a).apply{setBackgroundColor(HomeGold.edge)},LinearLayout.LayoutParams(px(1),px(46)).apply{marginStart=px(10)})
        row.slot(a.box().apply{
            slot(chrome(page.page.label.uppercase(),if(narrow)26f else 36f),2.5f)
            slot(line("BOXING   |   MMA   |   MAJOR EVENTS",12f,false,true).apply{letterSpacing=.16f}.fit(8f),1.12f)
        },55f,9)
        val info=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            val t=data.now()
            slot(line(HomeWeather.display(a.getSharedPreferences("home-dashboard",0),t),12.5f).fit(),1.45f)
            addView(View(a).apply{setBackgroundColor(HomeGold.edge)},px(1),px(15))
            slot(line(GameCalendar.format(t,"EEE, MMM d    h:mm a"),13f,true).fit().also{clock=it},1.2f)
            val online=runCatching{a.getSystemService(ConnectivityManager::class.java).activeNetwork!=null}.getOrDefault(false)
            slot(line(if(online)"● Online" else "Offline",12f,color=if(online)0xff82d59f.toInt() else silver).fit(),.5f)
            addView(FrameLayout(a).apply{
                addView(Signature.icon(a,"Notifications"),LayoutParams(px(18),px(18),Gravity.CENTER))
                action(this,"Sports Alerts",9){a.openSportsCenter(0);a.nightAlerts()};tag="night-alerts"
            },px(if(phone)44 else 30),-1)
        }
        if(narrow)frame.addView(a.box().apply{slot(row,56f);slot(info,44f)},-1,-1)
        else{
            row.slot(info,if(phone)72f else 85f,9)
            (info.layoutParams as LinearLayout.LayoutParams).apply{height=px(if(phone)35 else 29);gravity=Gravity.TOP}
            frame.addView(row,-1,-1)
        }
        frame
    }
    fun render(keep:Boolean=true):Unit=with(ui){
        cancelRender()
        if(keep && isLaidOut && getChildAt(0)?.isLaidOut==true)remember()
        updateHome=null;removeAllViews();scroll=null;count=null;displayed=null
        val shell=a.box().apply{setPadding(px(if(phone)7 else 12),px(2),px(if(phone)7 else 12),px(7))}
        val home=page.page==NightPage.HOME
        body=a.box()
        addView(shell,-1,-1)
        if(!home && !phone)shell.addView(header(),-1,px(65))
        if(phone||!home){
            scroll=ScrollView(a).apply{
                tag="night-scroll";isFocusable=false;isVerticalScrollBarEnabled=true;isSmoothScrollingEnabled=false
                addView(body,-1,-2)
            }
            shell.slot(scroll!!)
        }else shell.slot(body,453f)
        if(phone||home)block(header(),if(narrow)98 else 66,0)
        if(!home)body.addView(a.box(false).apply{
            addView(panels.button("night-back","‹   Back"){if(!back())a.finish()},px(83),-1)
            slot(line("FIGHT NIGHT & PPV    /    "+if(page.page==NightPage.FIGHTERS && routes.first().page==NightPage.FIGHTERS)"FIGHTERS" else page.page.label.uppercase(),13f,true,true,left,silver).fit(),1f,10)
        },-1,px(if(phone)41 else 29))
        when(page.page){
            NightPage.HOME->dashboard()
            NightPage.BOX,NightPage.MMA,NightPage.PPV->category()
            NightPage.CALENDAR->calendar()
            NightPage.FIGHTERS,NightPage.PROMOS->directory()
            NightPage.EVENT->selected()?.let{f->displayed=f;coverage(f,sources)}
            NightPage.PROFILE->page.person?.let{fighter(it,profiles[NightRules.key(it.side)])}
            NightPage.STORY->page.story?.let{story(it)}
        }
        val dock=EliteDock.build(a,true,::route)
        for((_,key) in EliteDock.destinations){
            val item=dock.findViewWithTag<View>("dock-$key")?:continue
            if(dock is LinearLayout)item.layoutParams=LinearLayout.LayoutParams(0,-1,1f)
            item.background=android.graphics.drawable.StateListDrawable().apply{
                addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),Signature.shape(0x16debb81,HomeGold.champagne,px(1),px(4).toFloat()))
            }
        }
        if(phone||!home)shell.addView(dock,LinearLayout.LayoutParams(-1,px(if(phone)58 else 56)).apply{topMargin=px(6)})
        else shell.slot(dock,64f,10)
        if(!phone){
            val target=findViewWithTag<View>(page.focus)?:findViewWithTag(if(home)"night-nav-0" else "night-back")
            target?.requestFocus()
        }
        val visit=page
        shell.addOnLayoutChangeListener(object:OnLayoutChangeListener{
            override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,orr:Int,ob:Int){
                shell.removeOnLayoutChangeListener(this)
                if(page===visit){
                    scroll?.scrollTo(0,visit.y)
                    for((k,x) in visit.positions)findViewWithTag<View>(k)?.scrollTo(x,0)
                }
            }
        })
        removeCallbacks(tick);if(work!=null)postDelayed(tick,1000)
    }
    fun blockWrap(v:View){body.addView(v,-1,-2)}
    fun block(v:View,h:Int,gap:Int=7)=with(ui){
        if(page.page==NightPage.HOME && !phone)body.slot(v,h.toFloat(),gap)
        else body.addView(v,LinearLayout.LayoutParams(-1,px(h)).apply{topMargin=px(gap)})
    }
    private fun dashboard()=with(ui){
        for(group in (0..3).chunked(if(narrow)2 else 4)){
            block(a.box(false).apply{group.forEachIndexed{n,i->slot(panels.tile(i),1f,if(n==0)0 else 9)}},99,8)
        }
        // Retain navigation, focus, scroll containers and unchanged panels between publications.
        val hero=FrameLayout(a)
        val next=FrameLayout(a)
        val results=FrameLayout(a)
        val news=FrameLayout(a)
        val sections=mutableMapOf<View,Any>()
        fun replace(slot:FrameLayout,key:Any,factory:()->View){
            if(sections[slot]==key)return
            sections[slot]=key
            val focus=slot.findFocus()?.tag
            val previous=slot.getChildAt(0)
            val rail=previous?.findViewWithTag<View>("night-news")?:previous?.findViewWithTag<View>("night-results")
            val x=rail?.scrollX?:0
            slot.removeAllViews()
            val replacement=factory()
            slot.addView(replacement,-1,-1)
            if(focus!=null)(replacement.findViewWithTag<View>(focus)?:replacement).requestFocus()
            if(x>0)replacement.addOnLayoutChangeListener(object:View.OnLayoutChangeListener{
                override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,l0:Int,t0:Int,r0:Int,b0:Int){
                    v.removeOnLayoutChangeListener(this)
                    v.findViewWithTag<View>(rail?.tag)?.scrollTo(x,0)
                }
            })
        }
        val refresh:()->Unit={
            val ranked=follows.rank(feed.schedule)
            val pick=ranked.firstOrNull{it.headliner!=null}?:ranked.firstOrNull()
            val list=ranked.filter{it.id!=pick?.id && it.state=="UPCOMING"}.sortedWith(compareByDescending<Fight>{follows.follows(it)}
                .thenByDescending{it.promotion in follows.promotions}.thenBy{it.start}).take(3)
            replace(hero,pick?.copy(verifiedAt=0)?:loading){panels.hero(pick)}
            replace(next,list.map{it.copy(verifiedAt=0) to follows.follows(it)}.ifEmpty{listOf(loading)}){panels.upcoming(list)}
            replace(results,Triple(feed.results,feed.videos,feed.results.isEmpty() && loading)){panels.results(feed.results)}
            replace(news,feed.stories.take(12) to (feed.stories.isEmpty() && loading)){panels.news(feed.stories)}
        }
        updateHome=refresh
        refresh()
        if(narrow){
            block(hero,174);block(next,203);block(results,128);block(news,128)
        }else{
            block(a.box(false).apply{slot(hero,57f);slot(next,43f,10)},if(phone)181 else 164,9)
            block(a.box(false).apply{slot(results);slot(news,1f,10)},if(phone)115 else 102,9)
        }
    }
    fun countdown(text:TextView){count=text}
    fun resultMethod(f:Fight,b:Bout,round:String,v:TextView){
        fun set(value:String){if(value.isNotBlank())v.text=listOf(value,round).filter(String::isNotBlank).joinToString(" · ")}
        methods[b.id]?.let{set(it);return}
        work?.launch{
            val method=attempt{data.method(f,b)}?:return@launch
            methods[b.id]=method
            if(v.isAttachedToWindow)set(method)
        }
    }
    fun play(clip:Highlight){
        if(!NightRules.video(clip,data.now()))return
        try{a.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(clip.watchUrl)))}
        catch(_:ActivityNotFoundException){a.startActivity(Intent(a,HighlightPlayerActivity::class.java).putExtra("id",clip.id).putExtra("title",clip.title))}
    }
    fun watch(f:Fight,list:List<Broadcast>){
        a.choices("Watch Live",list.map{it.label}){i->
            work?.launch{
                val live=selected()?.takeIf{it.id==f.id && NightRules.eligible(it,data.now())}
                val choice=live?.let{attempt{data.options(it)}}?.firstOrNull{it.station.key==list[i].station.key && it.current}
                if(live!=null && choice!=null && selected()?.id==f.id)EventRequest(live.title,fight=live,live=true,choice=choice).open(a)
                else a.message("Live coverage is no longer available")
            }
        }
    }
}
