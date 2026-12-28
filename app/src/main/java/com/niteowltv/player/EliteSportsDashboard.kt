package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.*
import android.net.ConnectivityManager
import android.text.TextUtils
import android.view.*
import android.widget.*
import androidx.core.graphics.PathParser
import kotlinx.coroutines.*
import kotlin.math.roundToInt

/** Screen-local styling. No changes to the global theme or other sports pages. */
internal class SportsSkin(val a:PlayerActivity){
    private val m=a.resources.displayMetrics
    val phone=a.isHandheld()
    fun formatFor(width:Int)=when{
        !phone || width/m.density>=840->4
        width/m.density>=700->3
        else->2
    }
    var format=formatFor(m.widthPixels)
    val narrow get()=format==2
    val scale=if(phone)m.density else minOf(m.widthPixels/960f,m.heightPixels/540f)
    fun px(n:Int)=(scale*n).roundToInt()
    var platinum=false
    val gold get()=HomeGold.champagne
    val white=0xfff3f7fa.toInt()
    val silver=0xffc2ced9.toInt()
    val edge=0x607e97ac
    val left=Gravity.START or Gravity.CENTER_VERTICAL
    fun panel(r:Int=13)=EliteGlass.panel(px(r).toFloat(),0xee06101b.toInt(),edge)
    fun line(label:String,size:Float,bold:Boolean=false,slant:Boolean=false,align:Int=Gravity.CENTER,color:Int=white)=TextView(a).apply{
        text=label;gravity=align;maxLines=1;includeFontPadding=false
        setTextSize(0,scale*size);setTextColor(color);ellipsize=TextUtils.TruncateAt.END
        typeface=Typeface.create(if(slant)"sans-serif-black" else "sans-serif-condensed",
            (if(bold && !slant)Typeface.BOLD else 0) or (if(slant)Typeface.ITALIC else 0))
        if(slant)setPadding(px(2),0,px(2),0)
    }
    // Fit long provider names and status lines inside their own cell, never into a neighbour.
    fun TextView.fit(floor:Float=9f):TextView=apply{
        val normal=textSize
        fun adjust(w:Int){
            if(w<=0)return
            val ink=paint.measureText(text.toString())/textSize
            val room=(w-paddingStart-paddingEnd-2).coerceAtLeast(1)
            val need=(room/ink.coerceAtLeast(1f)).coerceIn(minOf(normal,floor*scale),normal)
            if(kotlin.math.abs(need-textSize)>.2f)setTextSize(0,need)
        }
        addOnLayoutChangeListener{_,l,_,r,_,_,_,_,_->adjust(r-l)}
        addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){adjust(width)}
            override fun afterTextChanged(s:android.text.Editable?){}
        })
    }
    fun LinearLayout.slot(v:View,w:Float=1f,gap:Int=0){
        val down=orientation==LinearLayout.VERTICAL
        addView(v,LinearLayout.LayoutParams(if(down)-1 else 0,if(down)0 else -1,w).apply{
            if(down)topMargin=px(gap) else marginStart=px(gap)
        })
    }
    fun action(v:View,label:String,r:Int,tap:()->Unit){
        EliteGlass.button(v,label,tap)
        val radius=px(if(platinum)minOf(6,r) else r).toFloat()
        v.foreground=StateListDrawable().apply{
            addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),
                Signature.shape(if(platinum)0x14ffc567 else 0x063caedf,if(platinum)gold else 0xff82d5fa.toInt(),(scale*1.55f).roundToInt().coerceAtLeast(1),radius))
            addState(intArrayOf(android.R.attr.state_pressed),Signature.shape(0x1cffffff,radius=radius))
            addState(intArrayOf(),ColorDrawable(0))
        }
    }
    fun icon(index:Int)=object:View(a){
        private val path=PathParser.createPathFromPathData(arrayOf(
            "M3 3H10V10H3Z M14 3H21V10H14Z M3 14H10V21H3Z M14 14H21V21H14Z",
            "M3 5H21V21H3Z M7 2V7 M17 2V7 M3 10H21 M8 13V15 M12 13V15 M16 13V15 M8 17V19 M12 17V19 M16 17V19",
            "M1 12H6L9 4L13 20L16 9L18 12H23",
            "M5 17L3 10Q2 6 5 5L9 4Q12 4 12 7L11 11Q12 13 10 16L5 17ZM5 17L6 21L11 20L10 16M14 7Q14 4 17 5L20 6Q23 7 21 12L19 17L14 16L13 13L14 7ZM14 16L13 20L18 21L19 17"
        )[index])
        private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=white;style=Paint.Style.STROKE;strokeJoin=Paint.Join.ROUND;strokeWidth=1.45f}
        override fun onDraw(c:Canvas){c.scale(width/24f,height/24f);c.drawPath(path,p)}
    }
}

/** Local photos use the app's shared async decoder. Text and controls are native views. */
internal class BroadcastArt(a:PlayerActivity,private val id:Int,private val radius:Float=0f,private val command:Boolean=false):View(a){
    private val photo=Paint(Paint.FILTER_BITMAP_FLAG)
    private val fade=Paint()
    private val frame=RectF()
    private val clip=Path()
    private val arena=id==R.drawable.sc_vegas
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int){
        frame.set(0f,0f,w.toFloat(),h.toFloat())
        clip.reset();clip.addRoundRect(frame,radius,radius,Path.Direction.CW)
        fade.shader=if(command)LinearGradient(0f,0f,0f,h.toFloat(),
            intArrayOf(0,0,0x99000000.toInt(),0xe9000000.toInt()),floatArrayOf(0f,.49f,.72f,1f),Shader.TileMode.CLAMP)
        else if(arena)LinearGradient(0f,0f,0f,h.toFloat(),intArrayOf(0x99000000.toInt(),0x05030a11,0x7704080d,0xff000000.toInt()),floatArrayOf(0f,.41f,.61f,1f),Shader.TileMode.CLAMP)
        else LinearGradient(0f,0f,0f,h.toFloat(),intArrayOf(0,0,0xbb020811.toInt(),0xff030a11.toInt()),
            floatArrayOf(0f,.43f,.68f,.85f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(c:Canvas){
        c.save();c.clipPath(clip)
        DashboardArt.frame(this,id)?.let{b->
            val h=if(command)maxOf(height.toFloat(),width.toFloat()*b.height/b.width) else if(id==R.drawable.sc_tunnel)maxOf(height*.93f,width.toFloat()*b.height/b.width) else if(arena)height*1.76f else height*when(id){
                R.drawable.sc_bell->.72f
                R.drawable.sc_board->.75f
                else->.93f
            }
            val w=maxOf(width.toFloat(),h*b.width/b.height)
            val y=if(command)(height-h)*.36f else if(arena)height-h else if(id==R.drawable.sc_tunnel)minOf(0f,(height*.94f-h)*.26f) else 0f
            frame.set((width-w)/2,y,(width+w)/2,y+h)
            c.drawBitmap(b,null,frame,photo)
        }
        c.drawPaint(fade);c.restore()
    }
}

internal class EliteSportsDashboard(private val a:PlayerActivity,private val center:SportsCenter,
    private val data:DiscoveryData=DiscoveryData(a),private val now:()->Long=System::currentTimeMillis):FrameLayout(a){
    private val skin=SportsSkin(a).apply{platinum=true}
    private val headerClock=skin.line("",13f,true)
    private val weather=skin.line("",11.8f)
    private val connection=skin.line("",11f)
    private var events=emptyList<HomeEvent>()
    private var loading=true
    private var pins=SportsFollows.Selections(emptySet(),emptySet(),emptySet())
    private val panels=DiscoveryPanels(skin,center,::browse,::move)
    private val sections=ElitePanelFocus(skin)
    private val weekSettings=a.getSharedPreferences("sports-center-week",0)
    private var weekOwner:String?=null
    private var weekChoice=WeekFilter.FOLLOWING
    override fun requestChildFocus(child:View?,focused:View?){
        super.requestChildFocus(child,focused)
        sections.changed()
    }
    private var prior:View?=null
    private var hasViewer=false
    private val refresh=object:Runnable{
        override fun run(){
            if(!isAttachedToWindow || !isShown)return
            val time=now()
            headerClock.text=GameCalendar.format(time,"h:mm a")
            val local=HomeWeather.display(a.getSharedPreferences("home-dashboard",0),time)
            weather.text=if(local.contains("unavailable"))"—" else
                local.replace("Las Vegas, NV","").substringBefore("°F").trim().replace(Regex(" +")," ")+"°F"
            val online=runCatching{a.getSystemService(ConnectivityManager::class.java)?.activeNetwork!=null}.getOrDefault(false)
            connection.text=if(online)"●  Online" else "Offline"
            connection.setTextColor(if(online)0xff82d8ab.toInt() else skin.silver)
            if(hasViewer && directory==null && explorer==null){
                chooseWeek();loadLeaders();weekAhead()
            }
            postDelayed(this,60000-time%60000)
        }
    }
    init{
        tag="elite-sports";setBackgroundColor(Color.BLACK)
        panels.filter(weekChoice,WeekFilter.options(pins),::selectWeek)
        panels.feature(null,true)
        sections.attach(panels.leaders,"League Leaders")
        with(skin){weather.fit(8f);headerClock.fit(8f);connection.fit(8f)}
        assemble()
    }
    override fun onMeasure(w:Int,h:Int){
        val space=MeasureSpec.getSize(w)
        if(skin.phone && space>0 && skin.formatFor(space)!=skin.format){
            skin.format=skin.formatFor(space)
            explorer?.stop()
            val pending=explorer?.selectedLeague
            explorer=null
            parentExplorer=null;parentButton=null
            val open=directory!=null
            directory=null
            removeAllViews()
            for(child in listOf(panels.hero,panels.leaders,panels.leagues,headerClock,weather,connection))
                (child.parent as? ViewGroup)?.removeView(child)
            assemble()
            if(open)browse("")
            if(pending!=null)browse(pending)
        }
        super.onMeasure(w,h)
    }
    private fun assemble(){with(skin){
        val shell=a.box()
        addView(shell,-1,-1)
        val margin=px(if(phone)8 else 7)
        fun pair()=a.box(false).apply{slot(panels.hero,53f);slot(panels.leaders,47f,8)}
        fun inset(v:View)=FrameLayout(a).apply{setPadding(margin,0,margin,0);addView(v,-1,-1)}
        if(phone){
            val body=a.box()
            body.setPadding(margin,0,margin,margin)
            shell.addView(header(),-1,px(if(narrow)74 else 49))
            shell.addView(navigation(),-1,px(43))
            shell.slot(ScrollView(a).apply{
                isFocusable=false;overScrollMode=OVER_SCROLL_NEVER;addView(body,-1,-2)
            })
            fun block(v:View,h:Int)=body.addView(v,LinearLayout.LayoutParams(-1,px(h)).apply{topMargin=px(8)})
            block(tabs(),if(narrow)218 else 116)
            if(format==4)block(pair(),202)
            else{block(panels.hero,202);block(panels.leaders,216)}
            block(panels.leagues,108)
        }else{
            shell.setPadding(0,0,0,px(5))
            shell.slot(header(),44f)
            shell.slot(navigation(),32f)
            shell.slot(inset(tabs()),136f,8)
            shell.slot(inset(pair()),197f,12)
            shell.slot(inset(panels.leagues),96f,10)
            val cards=SportsCenter.tabs.map{findViewWithTag<View>(it)}
            val nav=EliteDock.destinations.map{findViewWithTag<View>("dock-"+it.second)}
            panels.filterButton.nextFocusUpId=cards[1].id
            panels.filterButton.nextFocusRightId=panels.leaders.id
            for(i in nav.indices)nav[i].nextFocusDownId=cards[i/2].id
            for(i in cards.indices){
                val card=cards[i]
                card.nextFocusLeftId=cards[(i-1).coerceAtLeast(0)].id
                card.nextFocusRightId=cards[(i+1).coerceAtMost(3)].id
                card.nextFocusUpId=nav[i*2].id
                card.nextFocusDownId=if(i<2)panels.hero.id else panels.leaders.id
            }
        }
    }}
    private fun navigation():View=with(skin){
        val nav=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
                0xff605643.toInt(),0xff171718.toInt(),0xff070708.toInt(),0xff121213.toInt(),0xff4e473b.toInt())).apply{
                colors=intArrayOf(0xff171718.toInt(),0xff060607.toInt(),0xff131314.toInt())
                setStroke(1,0x88847867.toInt())
            }
        }
        EliteDock.destinations.forEachIndexed{i,(name,key)->
            if(i>0)nav.addView(View(a).apply{setBackgroundColor(0x807e776b.toInt())},1,px(17))
            val item=FrameLayout(a).apply{
                tag="dock-"+key
                val here=key=="sports"
                addView(line(name,if(phone)14f else 15f,here,color=if(here)gold else white).fit(10f),-1,-1)
                if(here)addView(View(a).apply{setBackgroundColor(gold)},LayoutParams(px(83),px(2),Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
                action(this,name,3){center.dashboardRoute(key)}
            }
            if(phone)nav.addView(item,px(if(name.length>9)123 else 89),-1)else nav.slot(item,if(name.length>9)1.28f else 1f)
        }
        if(phone)HorizontalScrollView(a).apply{isFocusable=false;isHorizontalScrollBarEnabled=false;addView(nav,-2,-1)} else nav
    }
    private fun header():View=with(skin){
        val title=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            slot(EliteStadium(a).apply{
                if(!narrow)foreground=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0,0,0,0,Color.BLACK))
            },if(narrow)39f else 32f)
            addView(View(a).apply{setBackgroundColor(gold)},px(1),px(28))
            slot(chrome("SPORTS CENTER",if(phone)26f else 32f).apply{textScaleX=1.1f},55f,4)
        }
        val info=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            slot(headerClock,1.22f)
            addView(View(a).apply{setBackgroundColor(0x907d705b.toInt())},1,px(18))
            slot(weather)
            addView(View(a).apply{setBackgroundColor(0x907d705b.toInt())},1,px(18))
            slot(connection)
            val bell=FrameLayout(a).apply{
                addView(Signature.icon(a,"Notifications"),LayoutParams(px(16),px(16),Gravity.CENTER))
                tag="sports-notifications";action(this,"Sports Alerts",4){center.dashboardCard(3)}
            }
            addView(bell,px(if(phone)38 else 25),-1)
        }
        if(narrow)a.box().apply{slot(title,1.45f);slot(info)}
        else FrameLayout(a).apply{
            addView(EliteStadium(a),-1,-1)
            addView(a.box(false).apply{
                title.background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(Color.BLACK,Color.BLACK,Color.BLACK,Color.BLACK,0xe6000000.toInt(),0x10000000))
                slot(title,64f)
                slot(View(a),10f)
                info.background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0x38000000,0xb8000000.toInt(),0xda000000.toInt()))
                slot(info,26f)
            },-1,-1)
        }
    }
    private fun tabs():View=with(skin){
        val rows=a.box()
        val count=if(narrow)2 else 4
        repeat(4/count){j->
            val row=a.box(false)
            rows.slot(row,1f,if(j>0)6 else 0)
            repeat(count){k->
                val i=j*count+k
                val name=SportsCenter.tabs[i]
                val tile=DiscoveryFrame(skin,6).apply{
                    tag=name
                    addView(CenterPhoto(skin,i),-1,-1)
                    addView(chrome(name.uppercase(),if(phone)18f else 22f).apply{setPadding(px(5),0,px(5),0)},
                        LayoutParams(-1,px(if(phone)30 else 36),Gravity.BOTTOM).apply{bottomMargin=px(5)})
                    action(this,name,6){if(i==0)browse("") else center.select(i)}
                }
                row.slot(tile,1f,if(k>0)5 else 0)
            }
        }
        rows
    }

    private var explorer:LeagueExplorer?=null
    private var parentButton:View?=null
    private var parentExplorer:LeagueExplorer?=null
    private var leagueButton:View?=null
    private var directory:View?=null
    private var returnTo:View?=null
    private fun browse(key:String){
        if(key.isNotEmpty()){
            if(explorer!=null)return
            if(Scoreboards.sport(key)=="Combat sports" || key in NightRules.promotions){
                val intent=android.content.Intent(a,PlayerActivity::class.java).putExtra("mode","fight")
                    .putExtra("night-from-center",true).putExtra("explore-fighters",key)
                a.startActivity(intent);return
            }
            leagueButton=findFocus()?:findViewWithTag<View>("league-"+key)
            val list=LeagueExplorer(skin,key,data,center,{back()})
            list.openLeague={league->
                parentExplorer=list
                parentButton=leagueButton
                explorer=null
                browse(league)
            }
            explorer=list
            pause()
            getChildAt(childCount-1).visibility=GONE
            addView(list,-1,-1)
            list.start()
            return
        }
        if(directory!=null)return
        sections.leave(true);returnTo=findFocus()
        with(skin){
            val body=a.box()
            body.setPadding(px(14),px(9),px(14),px(10))
            val bar=a.box(false)
            fun control(label:String,fn:()->Unit)=line(label,if(narrow)12f else 14f,true).fit().apply{
                tag=label;background=glass(11);action(this,label,11,fn)
            }
            bar.slot(control("Back"){back()},.63f)
            bar.slot(control("Sports Channels"){center.channels()},1.45f,6)
            bar.slot(control("All Listings"){center.coverage("")},1f,6)
            body.addView(chrome("ALL SPORTS",27f),-1,px(49))
            body.addView(bar,-1,px(48))
            val list=a.box()
            val keys=(listOf("NCAA","Soccer","Boxing")+Scoreboards.feeds.keys+NightRules.promotions)
                .filter(String::isNotBlank).distinct().sortedWith(compareByDescending<String>{it in pins.leagues}.thenBy{it})
            val columns=if(narrow)2 else 5
            for(group in keys.chunked(columns)){
                val row=a.box(false)
                repeat(columns){i->
                    val l=group.getOrNull(i)
                    row.slot(if(l==null)View(a) else a.box(false).apply{
                        tag="directory-"+l;gravity=Gravity.CENTER_VERTICAL;background=glass(9)
                        setPadding(px(6),0,px(5),0)
                        addView(mark(l),px(34),px(30))
                        slot(line(l,13.4f,true).fit(),1f,3)
                        action(this,l,6){browse(l)}
                    },1f,if(i==0)0 else 6)
                }
                list.addView(row,LinearLayout.LayoutParams(-1,px(50)).apply{topMargin=px(6)})
            }
            body.slot(ScrollView(a).apply{isFocusable=false;addView(list,-1,-2)},1f,6)
            body.addView(EliteDock.build(a){dest->back();center.dashboardRoute(dest)},-1,px(62))
            getChildAt(childCount-1).visibility=GONE
            directory=body
            addView(body,-1,-1)
            if(!phone)bar.getChildAt(1).requestFocus()
        }
    }
    fun back():Boolean{
        explorer?.let{page->
            page.stop()
            removeView(page);explorer=null;getChildAt(childCount-1).visibility=VISIBLE
            parentExplorer?.let{parent->
                explorer=parent;parentExplorer=null;leagueButton=parentButton;parentButton=null;parent.restorePlace();return true
            }
            if(!skin.phone && leagueButton?.requestFocus()!=true)focusTab()
            leagueButton=null
            if(directory==null){removeCallbacks(refresh);refresh.run()}
            return true
        }
        val page=directory?:return panels.leave() || sections.leave(true)
        removeView(page);directory=null;getChildAt(childCount-1).visibility=VISIBLE
        removeCallbacks(refresh);refresh.run()
        if(!skin.phone && returnTo?.requestFocus()!=true)focusTab()
        returnTo=null
        return true
    }
    fun focusTab(){findViewWithTag<View>(SportsCenter.tabs.first())?.requestFocus()}
    fun remember(){sections.leave(true);prior=findFocus();explorer?.savePlace()}
    fun restore(fromDay:Boolean=false){
        explorer?.let{it.restorePlace();return}
        val target=if(fromDay)findViewWithTag<View>(SportsCenter.tabs[SportsCenter.DAY]) else prior
        fun claim(){
            if(target?.requestFocus()!=true && (target==null || !target.requestFocusFromTouch()))focusTab()
        }
        claim()
        // A reattached hierarchy may have zero bounds or a stale focus chain until layout.
        if(fromDay)androidx.core.view.OneShotPreDrawListener.add(this){
            if(isAttachedToWindow && isShown && !hasFocus())claim()
        }
    }

    private val leagues=SeasonLeaders.leagues
    private var chosen=0
    private var picked=false
    private var leaderTask:Job?=null
    private var lastLeague=""
    private var lastCheck=0L
    private fun move(delta:Int){
        picked=true;chosen=(chosen+delta+leagues.size)%leagues.size
        loadLeaders(true)
    }
    private fun loadLeaders(switched:Boolean=false){
        val league=leagues[chosen]
        val time=now()
        if(lastLeague==league && (leaderTask?.isActive==true || time-lastCheck in 0..299999L))return
        lastLeague=league;leaderTask?.cancel()
        val cached=data.cached(league,time)
        panels.stats(league,cached,cached==null)
        if(cached!=null){lastCheck=time;return}
        leaderTask=a.scope.launch{
            if(switched)delay(165)
            val result=data.safe(null as SeasonLeaders.Table?){data.leaders(league,time)}
            ensureActive()
            if(league==leagues[chosen]){
                lastCheck=time
                panels.stats(league,result,false)
            }
        }
    }
    private var weekTask:Job?=null
    private var weekKey=""
    private var week=emptyList<HomeEvent>()
    // Newer listing changes (including postponements and finals) beat look-ahead cache data.
    private var cards=emptyList<HomeEvent>()
    private var featured:Pair<String,String>?=null
    private var moved=false
    private fun resetWeek(){
        removeCallbacks(rotate);changing=false;moved=false;featured=null
        weekTask?.cancel();weekTask=null;weekKey=""
    }
    internal fun selectWeek(choice:String){
        val owner=weekOwner?:return
        if(choice==weekChoice || choice !in WeekFilter.options(pins))return
        weekSettings.edit().putString(owner,choice).apply()
        weekChoice=choice
        panels.filter(choice,WeekFilter.options(pins),::selectWeek)
        resetWeek()
        if(isAttachedToWindow)weekAhead()
        chooseWeek()
    }
    private var changing=false
    private val rotate=object:Runnable{
        override fun run(){
            if(!isAttachedToWindow || !isShown || directory!=null || explorer!=null){changing=false;return}
            if(hasWindowFocus() && !panels.hero.hasFocus() && !panels.hero.isPressed && !panels.interacting)slide(1)
            else postDelayed(this,8000L)
        }
    }
    private fun slide(by:Int){
        if(cards.size<2)return
        val current=cards.indexOfFirst{(it.league to it.id)==featured}.coerceAtLeast(0)
        val next=cards[(current+cards.size+by)%cards.size]
        moved=true
        featured=next.league to next.id
        removeCallbacks(rotate);changing=false;chooseWeek()
    }
    private val expireWeek=Runnable{chooseWeek()}
    private val settled=linkedMapOf<Pair<String,String>,Match>()
    private fun chooseWeek(){
        val at=now()
        val known=events.mapTo(hashSetOf()){it.league to it.id}
        for(e in events){
            val g=e.game?:continue
            if(g.state=="post" || g.state=="cancelled" || g.state=="postponed"){
                if(settled.size>=512)settled.remove(settled.keys.first())
                settled[e.league to e.id]=g
            }
        }
        val source=events+week.filterNot{(it.league to it.id) in known}.map{e->
            val result=settled[e.league to e.id]
            if(result!=null && e.game?.let{GameFinish.same(result,it)}==true)result.asEvent(at) else e
        }
        cards=if(!hasViewer)emptyList() else weeklyGames(source,pins,at,weekChoice){data.recent(it,"")}
        // Preserve the viewer's card when its changing status would reorder its league.
        if(moved || panels.hero.hasFocus()){
            val selected=source.firstOrNull{(it.league to it.id)==featured}
            if(selected!=null && cards.none{(it.league to it.id)==featured} &&
                weeklyGames(listOf(selected),pins,at,weekChoice).isNotEmpty())
                cards=cards.map{if(it.league==selected.league)selected else it}
        }
        removeCallbacks(expireWeek)
        if(isAttachedToWindow)cards.mapNotNull{it.finalDeadline(at)}.minOrNull()?.let{
            postDelayed(expireWeek,(it-at).coerceAtLeast(1))
        }
        // A late-arriving favorite can lead the initial slate. Keep a viewer's current page
        // anchored to the game, even when other games in its league move up the rankings.
        val held=if(moved || panels.hero.hasFocus())cards.indexOfFirst{(it.league to it.id)==featured} else -1
        if(held<0)moved=false
        val index=held.coerceAtLeast(0)
        val best=cards.getOrNull(index)
        featured=best?.let{it.league to it.id}
        panels.pagination(index,cards.size,::slide)
        if(isAttachedToWindow && cards.size>1 && !changing){changing=true;postDelayed(rotate,8000L)}
        if(cards.size<2){removeCallbacks(rotate);changing=false}
        val none=weekChoice==WeekFilter.FOLLOWING && pins.leagues.isEmpty()
        panels.feature(best,!hasViewer || !none && (loading || weekTask?.isActive==true))
    }
    private fun weekAhead(){
        val time=now()
        val keys=Scoreboards.feeds.keys.filter{
            WeekFilter.accepts(weekChoice,pins,it) && Scoreboards.sport(it)!="Combat sports"
        }.sortedWith(compareByDescending<String>{pins.favoriteLeague(it)}.thenByDescending{pins.mayHaveTeam(it)})
        val key=keys.joinToString()+time/900000L
        if(weekKey==key)return
        weekKey=key;weekTask?.cancel()
        if(keys.isEmpty()){week=emptyList();weekTask=null;return}
        // Leave the prior slate visible during a timed refresh, unless preferences changed.
        val next=mutableListOf<HomeEvent>()
        weekTask=a.scope.launch{
            for(l in keys){
                val slate=data.safe(emptyList<Match>()){data.month(l,time,GameCalendar.shift(time,7)).orEmpty()}
                ensureActive()
                val prior=week.filter{it.league==l}
                val snapshot=slate.map{it.asEvent(time)}
                next+=if(snapshot.isEmpty())prior else GameFinish.retain(snapshot,prior,null,time)
                week=next+week.filter{it.league in keys.dropWhile{key->key!=l}.drop(1)}
                chooseWeek()
                if(slate.size>1 && l in pins.leagues && data.recent(l,"")==null){
                    data.safe(null as RankBook?){data.rankings(l,"")}
                    ensureActive()
                    chooseWeek()
                }
            }
        }
        weekTask?.invokeOnCompletion{failure->
            if(failure==null)post{if(isAttachedToWindow && weekKey==key)chooseWeek()}
        }
    }
    fun bind(events:List<HomeEvent>,follows:SportsFollows?,loading:Boolean){
        this.events=events;this.loading=loading
        hasViewer=follows!=null
        val owner=follows?.let{when(it.viewer){"local"->"primary";null->"guest";else->it.viewer}}
        val prior=pins
        pins=follows?.summary()?:SportsFollows.Selections(emptySet(),emptySet(),emptySet())
        if(owner!=weekOwner || prior!=pins){
            resetWeek()
            weekOwner=owner
            val saved=owner?.let{weekSettings.getString(it,null)}
            weekChoice=WeekFilter.restore(saved,pins)
            // Once unfollowed, a league must not silently resume on a later re-follow.
            if(owner!=null && saved!=null && saved!=weekChoice)weekSettings.edit().remove(owner).apply()
            panels.filter(weekChoice,WeekFilter.options(pins),::selectWeek)
        }
        if(hasViewer && !picked)chosen=leagues.indexOfFirst{it in pins.leagues}.coerceAtLeast(0)
        explorer?.start()
        panels.shortcuts(pins.leagues)
        if(!hasViewer || !isAttachedToWindow || !isShown || directory!=null || explorer!=null)chooseWeek()
        removeCallbacks(refresh);refresh.run()
    }
    fun pause(){
        panels.closeFilter()
        removeCallbacks(expireWeek)
        removeCallbacks(refresh);removeCallbacks(rotate);changing=false
        if(leaderTask?.isActive==true)lastLeague=""
        if(weekTask?.isActive==true)weekKey=""
        explorer?.stop()
        leaderTask?.cancel();weekTask?.cancel()
    }
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        removeCallbacks(refresh);refresh.run()
    }
    override fun onDetachedFromWindow(){pause();super.onDetachedFromWindow()}
}
