package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import androidx.core.graphics.PathParser
import kotlinx.coroutines.*

/** Elite-only Command Center. Uses the parent slate, team identities and Director's data cache.
 * It never creates a player, subscribes to another live feed or starts a service. */
internal class CommandHub(host:NetworkScreen):
    NetworkPage(host,NetworkScreen.HUB,"COMMAND CENTER","YOUR SPORTS HUB"){
    private companion object { const val DIRECTOR=5 }
    private val data=host.data
    private var clubs=listOf<Club>()
    private var selected=saved("spotlight")
    private val team get()=clubs.firstOrNull{it.key==selected}?:clubs.firstOrNull()
    private var pins=host.follows.summary()
    private var teamJob:Job?=null
    private var info:TeamPage?=null
    private var photo=""
    private var activeKey=""
    private var teamFetched=0L
    private var newsJob:Job?=null
    private var newsKey=listOf<String>()
    private var pressFetched=0L
    private var news=listOf<Story>()
    private var article:Story?=null
    private var articleText=""
    private var rangeJob:Job?=null
    private var rangeFetched=0L
    private var extra=listOf<HomeEvent>()
    private var spotlight=FrameLayout(a)
    private var headlines=FrameLayout(a)
    private var upcoming=FrameLayout(a)
    private var lastTeam:Any?=null
    private var lastPress:Any?=null
    private var lastGames:Any?=null
    private data class Story(val league:String,val item:SportsDesk.Headline)

    override fun enter(){
        readPins()
        super.enter()
        if(article==null)refresh()
    }
    override fun back():Boolean{
        val e=article?:return false
        article=null;articleText=""
        redraw(if(phone)"news-"+e.league+"-"+e.item.at+"-"+e.item.title else "hub-news")
        refresh()
        return true
    }
    private fun readPins(){
        val next=host.follows.summary()
        if(next!=pins){
            rangeJob?.cancel();rangeFetched=0L;extra=emptyList()
            pins=next
        }
        clubs=teamClubs(host.follows,host.rows)
        if(clubs.isNotEmpty() && clubs.none{it.key==selected})selected=clubs.first().key
        if(activeKey!=team?.key.orEmpty()){
            activeKey=team?.key.orEmpty();teamJob?.cancel()
            info=null;photo="";teamFetched=0L
        }
    }
    override fun update(){
        if(asleep || article!=null)return
        readPins();refresh()
    }
    private fun refresh(){
        loadTeam()
        loadNews()
        loadGames()
        drawPanels()
    }
    private fun move(by:Int){
        if(clubs.size<2)return
        val index=clubs.indexOfFirst{it.key==selected}.coerceAtLeast(0)
        selected=clubs[(index+by+clubs.size)%clubs.size].key
        remember("spotlight",selected)
        readPins();refresh()
    }
    private fun fresh(time:Long)=time>0 && host.now()-time in 0L until 300000L
    private fun loadTeam(){
        val c=team?:return
        if(teamJob?.isActive==true || fresh(teamFetched) || c.side.teamId.isBlank())return
        teamJob=launch{
            val result=data.safe<TeamPage?>(null){data.team(c)}
            if(!isActive || activeKey!=c.key)return@launch
            if(result!=null)info=result
            drawPanels()
            val people=data.safe(emptyList()){data.roster(c)}
            if(!isActive || activeKey!=c.key)return@launch
            photo=people.firstOrNull{it.image.startsWith("https://")}?.image.orEmpty()
            teamFetched=host.now();drawPanels()
        }
    }
    // One news request per distinct league, even if several followed clubs share the league.
    private fun loadNews(){
        val leagues=(pins.leagues.sorted()+pins.keys.sorted().map{it.substringBefore('|')}+
            listOf(a.director.league,"NFL","NBA","MLB","NHL"))
            .filter{it in Scoreboards.feeds}.distinct().take(3)
        if(newsKey==leagues && (newsJob?.isActive==true || fresh(pressFetched)))return
        if(newsKey!=leagues){newsJob?.cancel();newsKey=leagues;pressFetched=0;news=emptyList()}
        newsJob=launch{
            val collected=mutableListOf<Story>()
            for(l in leagues){
                val items=data.safe(emptyList()){data.headlines(l,host.now())}
                if(!isActive)return@launch
                collected+=items.map{Story(l,it)}
                if(collected.isNotEmpty()){
                    news=collected.filter{host.now()-it.item.at in 0..604800000L}
                        .sortedByDescending{it.item.at}.distinctBy{it.item.title.lowercase()}.take(3)
                    drawPanels()
                }
            }
            pressFetched=host.now();drawPanels()
        }
    }
    private fun games():List<HomeEvent>{
        val now=host.now()
        val next=info?.next.orEmpty().map{it.asEvent(now)}
        // A current cancellation or live update must supersede a cached pre-game snapshot.
        return (host.rows+host.center.networkFights()+next+extra)
            .distinctBy{Triple(it.league,it.fight,it.id)}
            .filter{e->e.start>now && !e.live && e.phase==1 && pins.follows(e) &&
                (e.game?.state=="pre" || e.combat?.state=="UPCOMING")}
            .sortedWith(compareByDescending<HomeEvent>{pins.team(it)}.thenBy{it.start}).distinctBy{it.title to it.start}.take(3)
    }
    private fun loadGames(){
        if(rangeJob?.isActive==true || fresh(rangeFetched) || games().size>=3)return
        val leagues=(clubs.map{it.league}+pins.leagues.sorted()).distinct().filter{it in Scoreboards.feeds}.take(3)
        if(leagues.isEmpty())return
        rangeJob=launch{
            val start=host.now()
            val end=ScheduleDates.dayAt(start,7)
            val result=mutableListOf<HomeEvent>()
            for(l in leagues){
                val rows=data.safe<List<Match>?>(null){data.month(l,start,end)}
                if(!isActive)return@launch
                result+=rows.orEmpty().filter{it.state=="pre" && it.start>start}.map{it.asEvent(start)}.filter(pins::follows)
                extra=result.toList();drawPanels()
            }
            rangeFetched=host.now();drawPanels()
        }
    }
    private fun FrameLayout.replace(child:View){
        val key=findFocus()?.tag as? String
        val prior=getChildAt(0)
        addView(child,-1,-1)
        if(prior!=null)removeView(prior)
        if(!phone && key!=null){
            val target=child.findViewWithTag<View>(key)
            if(target?.requestFocus()!=true)child.requestFocus()
        }
    }
    private fun drawPanels(){
        if(asleep || article!=null || spotlight.parent==null)return
        val who=listOf(team,info,photo,clubs.size)
        if(who!=lastTeam){lastTeam=who;spotlight.replace(teamPanel())}
        val current=news.filter{host.now()-it.item.at in 0..604800000L}
        val press=listOf(current,pressFetched>0,current.map{age(it.item.at)})
        if(press!=lastPress){lastPress=press;headlines.replace(newsPanel(current))}
        val events=games()
        val token=listOf(events,host.waiting,rangeFetched>0,pins)
        if(token!=lastGames){lastGames=token;upcoming.replace(eventPanel(events))}
    }
    override fun content():View{
        article?.let{return reader(it)}
        val root=col()
        val cards=col()
        val destinations=listOf(0,1,3,DIRECTOR)
        val count=if(thin)2 else destinations.size
        repeat(destinations.size/count){r->
            val strip=row()
            cards.part(strip,1f,if(r==0)0 else 8)
            val tiles=List(count){j->card(destinations[r*count+j])}
            tiles.forEachIndexed{j,tile->
                strip.part(tile,1f,if(j==0)0 else 10)
                if(!phone){
                    tile.nextFocusLeftId=tiles[(j-1).coerceAtLeast(0)].id
                    tile.nextFocusRightId=tiles[(j+1).coerceAtMost(tiles.lastIndex)].id
                    tile.nextFocusUpId=host.findViewWithTag<View>("alert-bell").id
                }
            }
        }
        root.band(cards,if(thin)220 else if(phone)131 else 124,0)
        spotlight=FrameLayout(a).apply{tag="hub-spotlight"}
        headlines=FrameLayout(a).apply{tag="hub-news"}
        upcoming=FrameLayout(a).apply{tag="hub-upcoming"}
        val columns=listOf(spotlight,headlines,upcoming)
        columns.zip(listOf("My Team Spotlight","Latest Sports News","Upcoming Events You Follow"))
            .forEach{(panel,title)->host.panelFocus.attach(panel,title)}
        if(phone && ui.format!=4){
            for(v in columns)root.fixed(v,if(v==spotlight)238 else 246,10)
        }else{
            val panels=row()
            columns.forEachIndexed{i,v->panels.part(v,listOf(33f,29f,30f)[i],if(i==0)0 else 10)}
            root.band(panels,if(phone)234 else 202,if(phone)12 else 17)
        }
        lastTeam=null;lastPress=null;lastGames=null
        drawPanels()
        return stacked(root,"command-scroll")
    }
    // Italic advances vary by display density. Fit the title inside its existing bounds.
    private fun TextView.cardText()=apply{
        if(!phone && text.length>20 && textScaleX>1f)textScaleX=1f
        addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->
            val room=width-paddingLeft-paddingRight-px(2)
            if(room>0){
                // Allow for whole-pixel glyph advances when fitting the longer title.
                val probe=android.text.TextPaint(paint)
                repeat(3){
                    val ink=probe.measureText(text.toString())
                    if(ink>room)probe.textScaleX*=room/ink*.985f
                }
                if(probe.textScaleX<textScaleX)textScaleX=probe.textScaleX
            }
        }
    }
    private fun card(index:Int):View{
        val (title,caption,art)=when(index){
            0->Triple("MY TEAMS","Your Teams, News & Updates",R.drawable.command_teams)
            1->Triple("STANDINGS & SCOREBOARD","League Standings, Scores & Schedules",R.drawable.command_board)
            3->Triple("SPORTS ALERTS","Personalized Sports Notifications",R.drawable.command_alerts)
            else->Triple("SCORE CINEMA DIRECTOR","Favorites & Sports Preferences",R.drawable.command_director)
        }
        return FrameLayout(a).apply{
            background=glass(14,true);clipToOutline=true
            addView(BroadcastArt(a,art,px(4).toFloat(),command=true),-1,-1)
            if(index==1)addView(View(a).apply{
                background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0,0,0xae050505.toInt(),0x36000000,0))
            },-1,-1)
            addView(View(a).apply{background=Signature.shape(0,0x99c5a36f.toInt(),maxOf(1,px(1)),px(4).toFloat())},-1,-1)
            addView(col().apply{
                setPadding(px(6),0,px(6),px(8))
                part(Space(a),if(index==1)51f else 62f)
                if(index==1){
                    for(t in title.lines())part(metal(t,if(thin)17f else 18.5f,Gravity.CENTER).cardText(),15.5f)
                }else part(metal(title,if(thin)17f else 21f,Gravity.CENTER).cardText(),20f)
                part(label(caption,12.8f,false,Gravity.CENTER,white).apply{textScaleX=.98f}.cardText(),16f)
            },-1,-1)
            tap("sports-card-$index",title+", "+caption){
                if(index==DIRECTOR)host.center.openDirector(host) else host.open(index)
            }
        }
    }
    private fun panel(title:String,arrows:Boolean=false,content:LinearLayout.()->Unit)=col().apply{
        background=glass(13,true);clipToOutline=true
        setPadding(px(8),px(2),px(8),px(8))
        fixed(row().apply{
            part(label(title,if(phone)15.5f else 16.3f,true,start,white,true))
            if(arrows){
                fixed(label("‹",23f).tap("command-prev","Previous team"){move(-1)},if(phone)46 else 24)
                fixed(label("›",23f).tap("command-next","Next team"){move(1)},if(phone)46 else 24)
            }
        },if(phone && arrows)46 else if(phone)36 else 28)
        fixed(View(a).apply{setBackgroundColor(ui.edge)},1)
        content()
    }
    private fun teamPanel()=panel("MY TEAM SPOTLIGHT",clubs.size>1){
        val c=team
        if(c==null){
            part(FrameLayout(a).apply{
                addView(BroadcastArt(a,R.drawable.sc_vegas).apply{alpha=.60f},-1,-1)
                addView(col().apply{
                    part(DashboardPicture(a,DashboardImage.OWL))
                    fixed(label("Choose your teams",16f,true),34)
                },-1,-1)
                tap("command-choose","Choose your teams"){host.open(0)}
            })
        }else{
            val s=info?.team?.let{it.copy(logo=it.logo.ifBlank{c.side.logo},record=it.record.ifBlank{c.side.record})}?:c.side
            val brand=info?.color?.takeIf{it.matches(Regex("[0-9a-fA-F]{6}"))}?.toInt(16)?:0x204166
            val place=info?.location.orEmpty()
            val name=info?.nickname.orEmpty().ifBlank{s.name}
            part(FrameLayout(a).apply{
                addView(media(R.drawable.sc_vegas),-1,-1)
                addView(View(a).apply{background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xf0040404.toInt(),0xb0000000.toInt() or brand,0x62020202))},-1,-1)
                val right=FrameLayout.LayoutParams(px(if(phone)117 else 121),-1,Gravity.END)
                val hero=FrameLayout(a)
                hero.addView(mark(s).apply{alpha=.24f;scaleX=1.8f;scaleY=1.8f},-1,-1)
                if(photo.isNotBlank())hero.addView(a.logoLoader.spotlight(a,photo),-1,-1)
                addView(hero,right)
                addView(View(a).apply{background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0x50000208,0x99030913.toInt(),0))},-1,-1)
                addView(col().apply{
                    setPadding(px(4),px(8),px(if(phone)85 else 100),px(10))
                    part(row().apply{
                        part(mark(s),.85f)
                        part(col().apply{
                            gravity=Gravity.CENTER_VERTICAL
                            if(place.isNotBlank())fixed(label(place.uppercase(),13.5f,true,start,white,true),19)
                            fixed(label(name.uppercase(),20f,true,start,white,true),26)
                        },1.25f,7)
                    },2f)
                    part(label(listOf(s.record,info?.standing.orEmpty().ifBlank{c.league}).filter{it.isNotBlank()}
                        .joinToString("    |    "),14.5f,true),1f)
                },-1,-1)
                tap("command-team",s.name){host.open(0,c)}
            })
            fixed(row().apply{
                background=glass(9,true)
                listOf("Team News" to 6,"Injuries" to 5,"Roster" to 3,"Stats" to 4).forEachIndexed{i,(text,tab)->
                    if(i>0)fixed(View(a).apply{setBackgroundColor(ui.edge)},1)
                    part(col().apply{
                        setPadding(0,px(5),0,px(4))
                        part(toolIcon(i),1.15f);part(label(text,11.9f))
                        tap("command-tool-$tab",text+" · "+s.name){host.open(0,c,tab)}
                    },if(i==0)1.25f else 1f)
                }
            },if(phone)54 else 43,2)
        }
    }
    private fun toolIcon(i:Int)=object:View(a){
        val path=PathParser.createPathFromPathData(listOf(
            "M5 6H2V20Q2 22 5 22H20Q22 22 22 20V2H6V19M10 6H18V11H10ZM10 15H18M10 18H18",
            "M8 2H16V8H22V16H16V22H8V16H2V8H8Z",
            "M16 7A4 4 0 1 1 8 7A4 4 0 1 1 16 7M5 21V18Q5 13 12 13Q19 13 19 18V21ZM4 5Q0 9 5 12M4 14Q1 15 1 20M20 5Q24 9 19 12M20 14Q23 15 23 20",
            "M2 21V14H6V21ZM10 21V9H14V21ZM18 21V3H22V21Z")[i])
        val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=white;style=Paint.Style.STROKE;strokeWidth=1.6f;strokeJoin=Paint.Join.ROUND}
        override fun onDraw(c:Canvas){
            val size=minOf(width,height).toFloat()*.88f
            c.translate((width-size)/2,(height-size)/2);c.scale(size/24f,size/24f);c.drawPath(path,p)
        }
    }
    private fun age(at:Long):String{
        if(GameCalendar.format(at,"HHmmss")=="000000")return GameCalendar.format(at,"MMM d")
        val elapsed=(host.now()-at).coerceAtLeast(0)/60000
        return when{elapsed==0L->"Just now";elapsed<60->"${elapsed}m ago";elapsed<1440->"${elapsed/60}h ago";else->GameCalendar.format(at,"MMM d")}
    }
    private fun thumbnail(s:Story)=FrameLayout(a).apply{
        background=glass(7);clipToOutline=true
        addView(media(R.drawable.sc_vegas),-1,-1)
        addView(leagueLogo(s.league).apply{setPadding(px(6),px(9),px(6),px(9))},-1,-1)
        if(s.item.picture.isNotEmpty())addView(ImageView(a).apply{
            scaleType=ImageView.ScaleType.CENTER_CROP
            a.logoLoader.bind(this,s.item.picture)
        },-1,-1)
    }
    private fun newsPanel(items:List<Story>)=panel("LATEST SPORTS NEWS"){
        if(items.isEmpty()){
            part(label(if(pressFetched==0L)"Updating sports news…" else "No recent articles available",14f))
            if(pressFetched>0)fixed(control("Refresh news","refresh-press"){
                pressFetched=0;loadNews();drawPanels()
            },if(phone)49 else 35)
        }else{
            for(s in items){
                val item=s.item
                part(row().apply{
                    background=glass(9,true)
                    fixed(thumbnail(s),if(phone)86 else 78)
                    part(col().apply{
                        setPadding(0,px(2),px(6),px(2))
                        part(ui.line(item.title,if(phone)14f else 12.7f,true,false,start).apply{maxLines=2},2.3f)
                        part(label(s.league+"   •   "+age(item.at),11f,false,start,silver))
                    },1f,7)
                    tap("news-"+s.league+"-"+item.at+"-"+item.title,item.title){
                        article=s;articleText=item.text.ifBlank{item.summary}
                        redraw("close-article")
                        if(item.text.isEmpty() && item.source!=null)launch{
                            val full=data.safe(""){SportsDesk.story(item)}
                            if(isActive && article==s && full.isNotBlank()){
                                articleText=full;body.findViewWithTag<TextView>("article-text")?.text=full
                            }
                        }
                    }
                },1f,3)
            }
        }
    }
    private fun reader(s:Story)=col().apply{
        background=glass()
        setPadding(px(14),px(9),px(14),px(10))
        fixed(control("‹   Command Center","close-article"){back()},if(phone)50 else 33)
        fixed(ui.line(s.item.title,if(phone)19f else 23f,true,false,start).apply{maxLines=2},62)
        fixed(label(listOf(s.league,s.item.credit,GameCalendar.format(s.item.at,"EEE, MMM d"))
            .filter(String::isNotBlank).joinToString("   •   "),13f,false,start,silver),28)
        part(ScrollView(a).apply{
            tag="article-"+s.item.at
            addView(col().apply{
                if(s.item.picture.isNotBlank())fixed(thumbnail(s),if(phone)156 else 188)
                addView(ui.line(articleText.ifBlank{"Only the headline is available."},16f,false,false,start).apply{
                    maxLines=Int.MAX_VALUE;ellipsize=null;setPadding(px(6),px(6),px(6),px(6))
                    readable("article-text")
                },-1,-2)
            },-1,-2)
        })
    }
    private fun eventPanel(list:List<HomeEvent>)=panel("UPCOMING EVENTS YOU FOLLOW"){
        if(list.isEmpty()){
            val none=pins.count==0 && pins.leagues.isEmpty()
            part(label(when{
                none->"Follow a team or league to see its events"
                host.waiting || rangeFetched==0L && rangeJob?.isActive==true->"Checking schedules…"
                else->"No confirmed upcoming events in this schedule"
            },14f))
            fixed(control(if(none)"My Teams" else "Standings & Scoreboard","hub-see-more"){host.open(if(none)0 else 2)},if(phone)49 else 35)
        }else{
            for(e in list){
                val g=e.game
                fun caption(t:Side)=t.aliases.firstOrNull{it.isNotBlank() && it.length<=18}?:t.name
                val label=if(g!=null && g.eventTitle.isBlank() && g.second.name.isNotBlank())
                    caption(g.first)+" vs "+caption(g.second) else e.title
                val dateOnly=g?.dateOnly==true || e.combat?.dateOnly==true
                val time=GameCalendar.format(e.start,if(dateOnly)"EEE, MMM d" else "EEE, MMM d   •   h:mm a z")
                val subtitle=listOf(time,e.network).filter{it.isNotBlank()}.joinToString("   •   ")
                part(row().apply{
                    background=glass(10,true)
                    setPadding(px(5),px(3),px(5),px(3))
                    fun edge(i:Int):View{
                        val side=if(i==0)g?.first else g?.second
                        if(side!=null && side.name.isNotBlank())return mark(side).apply{
                            if(side.logo.isNotBlank())background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                                intArrayOf(0x649b8b71,0x1c857354)).apply{cornerRadius=px(4).toFloat()}
                            setPadding(px(2),px(1),px(2),px(1))
                        }
                        val image=e.images.getOrNull(i).orEmpty()
                        return if(image.startsWith("https://"))ImageView(a).apply{a.logoLoader.bind(this,image)}
                            else leagueLogo(e.league)
                    }
                    fixed(edge(0),if(phone)50 else 44)
                    part(col().apply{
                        setPadding(0,0,px(4),0)
                        if(phone && ui.format==4 && e.network.isNotBlank()){
                            // Three phone columns leave less room for the broadcaster than portrait.
                            part(label(label,13.2f,true,start),1.3f)
                            part(label(time,11.5f,false,start,silver))
                            part(label(e.network,11.5f,true,start,silver).apply{tag="hub-broadcast-"+e.id})
                        }else{
                            part(label(label,14f,true,start),1.55f)
                            part(label(subtitle,11.5f,false,start,silver))
                        }
                    },1f,5)
                    if(!g?.second?.name.isNullOrEmpty() || !e.images.getOrNull(1).isNullOrEmpty())fixed(edge(1),if(phone)50 else 44)
                    tap("command-event-"+e.id,label+"   "+subtitle){host.center.dashboardEvent(e,list)}
                },1f,3)
            }
        }
    }
}
