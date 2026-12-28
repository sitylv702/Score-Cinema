package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.*
import android.net.ConnectivityManager
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal data class Club(val league:String,val side:Side){
    val key=DirectorRules.teamKey(league,side)
}
internal fun teamClubs(prefs:SportsFollows,rows:List<HomeEvent>):List<Club>{
    val p=prefs.summary()
    val all=linkedMapOf<String,Club>()
    for(l in p.keys.map{it.substringBefore('|')}.distinct())
        prefs.saved(l).forEach{t->Club(l,t).let{all[it.key]=it}}
    for(e in rows){
        val g=e.game?:continue
        for(t in listOf(g.first,g.second)){
            if(!p.has(g.league,t))continue
            val id=DirectorRules.teamKey(g.league,t)
            val previous=all[id]?:all.values.firstOrNull{c->c.league==g.league && t.teamId.isNotBlank() && c.side.teamId==t.teamId}
            val old=previous?.side
            if(previous!=null && previous.key!=id)all.remove(previous.key)
            all[id]=Club(g.league,t.copy(teamId=t.teamId.ifBlank{old?.teamId.orEmpty()},
                logo=t.logo.ifBlank{old?.logo.orEmpty()},record=t.record.ifBlank{old?.record.orEmpty()}))
        }
    }
    return all.values.sortedBy { club ->rows.indexOfFirst{it.game?.hasTeam(club)==true}.let{if(it<0)Int.MAX_VALUE else it} }
}

/** The only foreground page receives the parent's existing schedule subscription. */
internal class NetworkScreen(val a:PlayerActivity,val center:SportsCenter,val data:NetworkData=NetworkData(a),
    val now:()->Long=System::currentTimeMillis):FrameLayout(a){
    companion object{const val HUB=4}
    val ui=SportsSkin(a).apply{platinum=true}
    var rows:List<HomeEvent> = emptyList()
        private set
    var follows=a.director.follows
        private set
    var waiting=true
        private set
    private var priorPins=follows.summary()
    private val pages=mutableListOf<NetworkPage>()
    private var clock:TextView?=null
    private val tick=object:Runnable{
        override fun run(){
            val t=now()
            // Age out past events even if the live feed is quiet. Reuse the header clock.
            val visible=current
            if(visible is CommandHub && visible.body.childCount>0)visible.update()
            clock?.text=GameCalendar.format(t,"EEE, MMM d    h:mm a")
            if(isAttachedToWindow)postDelayed(this,60000-t%60000)
        }
    }
    init{tag="sports-network";setBackgroundColor(Color.BLACK)}
    val panelFocus=ElitePanelFocus(ui)
    override fun requestChildFocus(child:View?,focused:View?){
        super.requestChildFocus(child,focused)
        panelFocus.changed()
    }
    private val current get()=pages.lastOrNull()
    // The hub is mounted above the player. Spatial search must not reach a control
    // belonging to the hidden activity behind its full-screen content.
    override fun focusSearch(focused:View,direction:Int):View?{
        (current as? UnifiedSports)?.route(focused,direction)?.let{return it}
        if(current?.id!=HUB && current !is UnifiedSports)return super.focusSearch(focused,direction)
        return FocusFinder.getInstance().findNextFocus(this,focused,direction)?:focused
    }
    fun open(id:Int,club:Club?=null,teamTab:Int=0,scheduleLeague:String?=null){
        val next:NetworkPage=when(id){
            0->NetworkTeams(this,club,teamTab)
            1,2->UnifiedSports(this,id,club,scheduleLeague)
            3->NetworkAlerts(this)
            HUB->CommandHub(this)
            else->return
        }
        current?.suspendPage()
        panelFocus.leave(false)
        pages.add(next)
        show(next)
    }
    internal fun chooseLeague(value:String){(current as? UnifiedSports)?.chooseLeague(value)}
    fun bind(events:List<HomeEvent>,p:SportsFollows,pending:Boolean){
        val switched=p.viewer!=follows.viewer
        rows=events;follows=p;waiting=pending
        val pins=p.summary()
        val changed=pins!=priorPins
        priorPins=pins
        if(switched && pages.isNotEmpty()){
            val first=pages.first()
            val id=(first as? UnifiedSports)?.shortcut?:first.id
            clear();open(id)
        }else if(changed && current is NetworkTeams)current?.favoritesChanged() else current?.update()
    }
    // These views have the same owner for the duration of this network visit.
    private val backdrop by lazy{CommandRibbon(a).apply{
        foreground=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(Color.BLACK,Color.BLACK,0x99000000.toInt(),0x9a000000.toInt(),0xee000000.toInt()))
    }}
    private val shell by lazy{a.box()}
    private val dock by lazy{
        EliteDock.build(a){dest->
            center.dashboardRoute(dest)
        }.also{bar->
            val strip=(if(bar is HorizontalScrollView)bar.getChildAt(0) else bar) as LinearLayout
            strip.background=CommandFinish.panel(ui.scale)
            for(i in 0 until strip.childCount)strip.getChildAt(i).background=CommandFinish.focus(a,true)
            if(!ui.phone && bar is LinearLayout)for(i in 0 until bar.childCount)
                bar.getChildAt(i).layoutParams=LinearLayout.LayoutParams(0,-1,1f)
        }
    }
    fun show(page:NetworkPage){
        if(shell.parent==null){
            addView(backdrop,-1,ui.px(64))
            addView(shell,-1,-1)
        }
        val head=page.header{clock=it}
        backdrop.layoutParams.height=ui.px(if(ui.narrow)94 else if(page is UnifiedSports || page.id==HUB || page.id==3)72 else 58)
        if(shell.childCount>1)shell.removeViews(0,2)
        with(ui){
            val margin=px(if(page is UnifiedSports)7 else if(phone)9 else 14)
            val hub=page.id==HUB && !phone
            shell.setPadding(margin,px(3),margin,px(if(hub)24 else 9))
            shell.addView(head,0,LinearLayout.LayoutParams(-1,px(if(narrow)94 else if(page is UnifiedSports)70 else if(hub)72 else if(page.id==1 || page.id==3)72 else 58)))
            shell.addView(page.body,1,LinearLayout.LayoutParams(-1,0,1f).apply{topMargin=px(4)})
            val bottom=LinearLayout.LayoutParams(-1,px(if(phone)59 else if(hub)64 else 53)).apply{topMargin=px(if(hub)20 else 8)}
            if(dock.parent==null)shell.addView(dock,bottom) else dock.layoutParams=bottom
        }
        removeCallbacks(tick);tick.run()
        page.enter()
    }
    fun back():Boolean{
        val active=current?:return false
        if(active is UnifiedSports && active.closeDetail())return true
        if(panelFocus.leave(true))return true
        if(active.back())return true
        if(pages.size==1)return false
        active.suspendPage();pages.removeAt(pages.lastIndex);show(pages.last())
        return true
    }
    fun pause(){current?.suspendPage();panelFocus.leave(false);removeCallbacks(tick)}
    fun resumePage(){current?.let{if(it.asleep)show(it)}}
    fun clear(){pause();pages.clear();shell.removeAllViews();removeAllViews();clock=null}
    fun favorite(club:Club){
        val p=follows
        p.team(club.league,club.side,!p.summary().has(club.league,club.side))
        priorPins=p.summary()
        a.centerFavoritesChanged()
        current?.favoritesChanged()
    }
    override fun onMeasure(w:Int,h:Int){
        val space=MeasureSpec.getSize(w)
        if(ui.phone && space>0 && ui.formatFor(space)!=ui.format){
            ui.format=ui.formatFor(space)
            current?.let{it.suspendPage();show(it)}
        }
        super.onMeasure(w,h)
    }
    override fun onDetachedFromWindow(){pause();super.onDetachedFromWindow()}
}

internal abstract class NetworkPage(val host:NetworkScreen,val id:Int,private val heading:String,private val subtitle:String){
    val a=host.a
    val ui=host.ui
    val phone=ui.phone
    val thin get()=ui.narrow
    val body=FrameLayout(a).apply{tag="destination-${this@NetworkPage.id}"}
    val start=ui.left
    val silver=0xffcdcac3.toInt()
    val white=HomeGold.ivory
    val prefs=a.getSharedPreferences("elite-network",0)
    val profile=host.follows.viewer?:"guest"
    private val prefix="screen-$profile-$id-"
    fun remember(key:String,value:String)=prefs.edit().putString(prefix+key,value).apply()
    fun saved(key:String,default:String="")=prefs.getString(prefix+key,default)?:default
    private val offsets=mutableMapOf<String,Pair<Int,Int>>()
    private var lastFocus:String?=null
    private var menu:ListPopupWindow?=null
    private var owner=SupervisorJob(a.scope.coroutineContext[Job])
    var asleep=false;private set
    fun px(i:Int)=ui.px(i)
    fun launch(work:suspend CoroutineScope.()->Unit)=a.scope.launch(owner,block=work)
    fun stopWork(){owner.cancelChildren()}
    protected fun awaken(){
        if(asleep){owner=SupervisorJob(a.scope.coroutineContext[Job]);asleep=false}
    }
    open fun enter(){
        awaken()
        // Removing the previous page may move focus to the retained dock.
        // Only the incoming page owns initial focus. A later refresh must
        // respect an explicit user move out of the body.
        redraw(entering=true)
    }
    open fun suspendPage(){
        rememberPosition()
        menu?.dismiss();owner.cancel();asleep=true
    }
    open fun update(){}
    open fun favoritesChanged()=redraw()
    open fun back()=false
    abstract fun content():View
    private fun walk(root:View,fn:(View,String)->Unit){
        val key=root.tag as? String
        if(key!=null)fn(root,key)
        if(root is ViewGroup && root !is RecyclerView)for(i in 0 until root.childCount)walk(root.getChildAt(i),fn)
    }
    private fun rememberPosition(){
        val focus=body.findFocus()?.tag as? String
        if(focus!=null)lastFocus=focus
        walk(body){v,k->
            when(v){
                is HorizontalScrollView,is ScrollView->offsets[k]=v.scrollX to v.scrollY
                is RecyclerView->{
                    val lm=v.layoutManager as? LinearLayoutManager
                    val pos=lm?.findFirstVisibleItemPosition()?:-1
                    if(pos>=0)offsets[k]=pos to (lm?.findViewByPosition(pos)?.top?:0)
                }
            }
        }
    }
    fun redraw(focus:String?=null,entering:Boolean=false){
        if(asleep)return
        val external=host.findFocus()?.let{!body.hasFocus()}==true
        rememberPosition()
        val view=content()
        val old=body.getChildAt(0)
        body.addView(view,-1,-1)
        // Keep the focus chain within an entered panel during an atomic view swap.
        if(!phone && old?.hasFocus()==true && (this is NetworkBoard || this is NetworkRanks)){
            val next=(focus?:lastFocus)?.let{view.findViewWithTag<View>(it)}
            if(next?.requestFocus()!=true)view.requestFocus()
        }
        if(old!=null)body.removeView(old)
        walk(view){v,k->offsets[k]?.let{(x,y)->
            if(v is RecyclerView)(v.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(x,y)
            else if(v is HorizontalScrollView || v is ScrollView)v.atFirstLayout{v.scrollTo(x,y)}
        }}
        val target=focus?:lastFocus
        if(!phone && (entering || !external)){
            val found=target?.let{body.findViewWithTag<View>(it)}
            if(found?.requestFocus()!=true)view.requestFocus()
            if(found==null && target!=null)view.atFirstLayout{
                if(view.parent==body && (entering || body.hasFocus()))view.findViewWithTag<View>(target)?.requestFocus()
            }
        }
    }
    // A posted scroll runs after the first traversal. A scrolled rail would show
    // position zero for one frame. Wait for dimensions, but not the next frame.
    fun View.atFirstLayout(action:()->Unit){
        addOnLayoutChangeListener(object:View.OnLayoutChangeListener{
            override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){
                v.removeOnLayoutChangeListener(this)
                action()
            }
        })
    }
    fun label(t:String,s:Float=13f,b:Boolean=false,align:Int=Gravity.CENTER,color:Int=white,italic:Boolean=false):TextView=
        with(ui){line(t,if(phone)s*1.08f else s,b,italic,align,color).fit(if(phone)10f else 9f)}
    fun metal(t:String,s:Float,align:Int=start)=label(t,s,true,align,white,true).apply{
        textScaleX=if(thin && t==heading).97f else 1.11f;letterSpacing=-.022f
        addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->
            val mid=height/2f
            paint.shader=LinearGradient(0f,mid-textSize*.47f,0f,mid+textSize*.53f,
                intArrayOf(white,0xffbdbdbd.toInt(),white,0xff979692.toInt(),0xfff4f2ec.toInt()),
                floatArrayOf(0f,.30f,.48f,.54f,1f),Shader.TileMode.CLAMP)
        }
    }
    fun row()=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false}
    fun col()=a.box()
    fun LinearLayout.part(child:View,weight:Float=1f,gap:Int=0){
        with(ui){this@part.slot(child,weight,gap)}
    }
    fun LinearLayout.fixed(child:View,size:Int,gap:Int=0){
        val vertical=orientation==LinearLayout.VERTICAL
        addView(child,LinearLayout.LayoutParams(if(vertical)-1 else px(size),if(vertical)px(size) else -1).apply{
            if(vertical)topMargin=px(gap) else marginStart=px(gap)
        })
    }
    fun LinearLayout.band(v:View,h:Int,gap:Int=6){if(phone)fixed(v,h,gap) else part(v,h.toFloat(),gap)}
    fun stacked(content:LinearLayout,name:String="page-$id"):View=if(!phone)content else ScrollView(a).apply{
        isFocusable=false;isFillViewport=true;tag=name;addView(content,-1,-2)
    }
    fun rail(name:String,child:View)=HorizontalScrollView(a).apply{
        tag=name;isFillViewport=true;isFocusable=false
        isHorizontalScrollBarEnabled=true;isScrollbarFadingEnabled=false;scrollBarSize=px(2)
        if(android.os.Build.VERSION.SDK_INT>=29)horizontalScrollbarThumbDrawable=Signature.shape(0x80dabc8a.toInt(),radius=ui.scale)
        addView(child,-2,-1)
    }
    fun glass(radius:Int=11,dark:Boolean=false)=CommandFinish.panel(ui.scale,dark).apply{
        cornerRadius=px(minOf(radius,4)).toFloat()
    }
    fun View.readable(key:String){
        tag=key;isFocusable=true
        if(android.os.Build.VERSION.SDK_INT>=26)defaultFocusHighlightEnabled=false
        foreground=StateListDrawable().apply{
            addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),
                Signature.shape(0x13e4be81,HomeGold.focused,px(1).coerceAtLeast(1),px(4).toFloat()))
            addState(intArrayOf(),ColorDrawable(0))
        }
    }
    fun <T:View> T.tap(key:String,title:String,fn:()->Unit):T=apply{
        tag=key;ui.action(this,title,10,fn)
    }
    fun control(t:String,key:String=t,icon:View?=null,drop:Boolean=false,fn:()->Unit):View=row().apply{
        background=glass(if(drop)15 else 10,true);setPadding(px(5),0,px(5),0)
        val centered=!phone && icon!=null && key.startsWith("score-")
        if(centered)part(Space(a))
        if(icon!=null){
            val size=px(if(phone)22 else 17)
            addView(icon,LinearLayout.LayoutParams(size,size).apply{gravity=Gravity.CENTER_VERTICAL})
        }
        if(centered){
            addView(label(t,14f,true),LinearLayout.LayoutParams(-2,-1).apply{marginStart=px(8)})
            part(Space(a))
        }else part(label(t,13.2f,true,if(icon==null)Gravity.CENTER else start),1f,if(icon==null)0 else 5)
        if(drop)fixed(label("⌄",15f,true),13,3)
        tap(key,t,fn)
    }
    fun choose(anchor:View,values:List<String>,selected:String,pick:(Int)->Unit){
        if(values.isEmpty())return
        menu?.dismiss()
        val popup=ListPopupWindow(a)
        menu=popup
        popup.anchorView=anchor;popup.isModal=true
        popup.width=minOf(px(268),a.resources.displayMetrics.widthPixels-px(16))
        popup.height=minOf(values.size*px(if(phone)48 else 35),a.resources.displayMetrics.heightPixels*2/5)
        popup.setBackgroundDrawable(glass())
        popup.setAdapter(object:BaseAdapter(){
            override fun getCount()=values.size
            override fun getItem(i:Int)=values[i]
            override fun getItemId(i:Int)=i.toLong()
            override fun getView(i:Int,old:View?,parent:ViewGroup):View=label(values[i],14f,true,start).apply{
                setPadding(px(13),0,px(13),0);layoutParams=AbsListView.LayoutParams(-1,px(if(phone)48 else 35))
            }
        })
        popup.setListSelector(android.graphics.drawable.StateListDrawable().apply{
            addState(intArrayOf(android.R.attr.state_window_focused),Signature.shape(0x28c69548,HomeGold.champagne,px(1),ui.scale*4))
        })
        popup.setOnItemClickListener{_,_,i,_->popup.dismiss();pick(i)}
        popup.show();popup.setSelection(values.indexOf(selected).coerceAtLeast(0))
    }
    fun picker(t:String,key:String,values:List<String>,current:String,icon:View?=null,select:(String)->Unit):View{
        lateinit var button:View
        button=control(t,key,icon,true){choose(button,values,current){select(values[it])}}
        return button
    }
    fun bar(name:String,items:List<View>,cell:Int=130,gap:Int=6):View{
        val line=row()
        items.forEachIndexed{i,b->if(phone)line.fixed(b,cell,if(i==0)0 else gap)else line.part(b,1f,if(i==0)0 else gap)}
        return if(phone)rail(name,line)else line
    }
    fun leagueLogo(l:String):View{
        val res=when(ScheduleSports.group(l)){
            "NFL"->R.drawable.sports_icon_2;"NBA"->R.drawable.sports_icon_3
            "MLB"->R.drawable.sports_icon_4;"NHL"->R.drawable.sports_icon_5
            "UFC / MMA"->if(l=="UFC")R.drawable.sports_icon_6 else R.drawable.sports_icon_7
            "Boxing"->R.drawable.sports_icon_7;"Soccer"->R.drawable.sports_icon_8
            else->if(l.startsWith("NCAA"))R.drawable.sports_icon_9 else 0
        }
        if(res==0)return ui.icon(0)
        return ImageView(a).apply{setImageResource(res);scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=l}
    }
    // Draw from the shared bitmap cache at the original aspect, feathered at the sides.
    fun media(resource:Int,alignEnd:Boolean=false)=object:View(a){
        private val box=RectF()
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val shade=Paint()
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            shade.shader=LinearGradient(0f,0f,w.toFloat(),0f,
                intArrayOf(if(alignEnd)0xff080808.toInt() else 0xb7080808.toInt(),0,0,if(alignEnd)0 else 0xf3080808.toInt()),
                floatArrayOf(0f,.25f,.75f,1f),Shader.TileMode.CLAMP)
        }
        override fun onDraw(canvas:Canvas){
            val b=DashboardArt.frame(this,resource)?:return
            val scale=maxOf(width.toFloat()/b.width,height.toFloat()/b.height)
            val x=(width-b.width*scale)/2
            val y=(height-b.height*scale)/2
            box.set(x,y,width-x,height-y)
            canvas.drawBitmap(b,null,box,paint)
            canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),shade)
        }
    }
    fun mark(t:Side):View=FrameLayout(a).apply{
        val fallback=label(t.short.ifBlank{t.name.split(' ').mapNotNull{it.firstOrNull()}.take(4).joinToString("").uppercase()},15f,true)
        addView(fallback,-1,-1)
        val image=object:ImageView(a){
            override fun onDraw(c:Canvas){
                if(drawable!=null){super.onDraw(c);if(fallback.visibility!=GONE)fallback.visibility=View.GONE}
            }
        }
        image.scaleType=ImageView.ScaleType.FIT_CENTER
        a.logoLoader.bind(image,t.logo)
        if(image.drawable!=null)fallback.visibility=View.GONE
        addView(image,-1,-1);contentDescription=t.name
    }
    fun scrollList(name:String,count:Int,h:Int,build:(Int)->View)=RecyclerView(a).apply{
        tag=name;layoutManager=LinearLayoutManager(a);itemAnimator=null;isFocusable=false
        isVerticalScrollBarEnabled=true
        adapter=object:RecyclerView.Adapter<RecyclerView.ViewHolder>(){
            override fun getItemCount()=count
            override fun onCreateViewHolder(p:ViewGroup,type:Int)=object:RecyclerView.ViewHolder(FrameLayout(a).apply{
                layoutParams=RecyclerView.LayoutParams(-1,px(h))
            }){}
            override fun onBindViewHolder(holder:RecyclerView.ViewHolder,i:Int){
                val box=holder.itemView as FrameLayout;box.removeAllViews();box.addView(build(i),-1,-1)
            }
        }
    }
    open fun header(clock:(TextView)->Unit):View{
        val top=row()
        val logo=col()
        logo.part(DashboardPicture(a,DashboardImage.OWL),4f)

        top.addView(logo,px(if(thin)89 else 133),px(if(thin)43 else 52))
        top.addView(View(a).apply{setBackgroundColor(0x9edbbc87.toInt())},LinearLayout.LayoutParams(px(1),px(46)).apply{marginStart=px(9)})
        val headline=col()
        headline.part(metal(heading,when{thin && id==2->15.5f;thin && id==NetworkScreen.HUB->24f;id==1->40f;id==NetworkScreen.HUB->36f;else->31f}),2.5f)
        headline.fixed(View(a).apply{background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0,0xa4d0ae73.toInt(),0))},1)
        if(subtitle.isNotEmpty())headline.part(label(subtitle,if(id==NetworkScreen.HUB)14f else 11.6f,true,
            if(id==NetworkScreen.HUB)Gravity.CENTER else start,white,true).apply{letterSpacing=if(id==NetworkScreen.HUB).32f else .22f})
        top.part(headline,if(id==2)1.4f else 1f,14)
        val info=row()
        val local=HomeWeather.display(a.getSharedPreferences("home-dashboard",0),host.now())
        info.part(label(if(phone && local.contains("unavailable"))"Las Vegas, NV" else local,12f))
        info.part(label("",12.5f,true).also(clock),if(phone)1.07f else .82f)
        val online=runCatching{a.getSystemService(ConnectivityManager::class.java)?.activeNetwork!=null}.getOrDefault(false)
        info.part(label(if(online)"●  Online" else "Offline",11.5f,false,Gravity.CENTER,if(online)0xff87d9a0.toInt() else silver),.34f)
        if(id==0 || id==1 || id==2 || id==NetworkScreen.HUB)info.fixed(Signature.icon(a,"Notifications").tap("alert-bell","Sports Alerts"){host.open(3)},if(phone)44 else 25)
        if(thin)return col().apply{part(top,1.2f);part(info)}
        top.addView(info,LinearLayout.LayoutParams(0,px(if(phone)46 else 32),1.25f).apply{gravity=Gravity.TOP;marginStart=px(11)})
        return top
    }
}
