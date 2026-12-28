package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.*
import android.text.*
import androidx.recyclerview.widget.LinearLayoutManager
import android.view.*
import android.widget.*
import kotlinx.coroutines.*

internal class NetworkTeams(host:NetworkScreen,private var guest:Club?=null,initialTab:Int=0):
    NetworkPage(host,0,"MY TEAMS","YOUR FAVORITE TEAMS"){
    private val tabs=listOf("Overview","Schedule & Results","Standings","Roster","Statistics","Injuries","Team News","Clubhouse","Highlights")
    private var sport=saved("sport")
    private var league=saved("league")
    private var selected=guest?.key?:saved("team")
    private var tab=initialTab
    private var firstVisible=0
    private var loadingCards:Job?=null
    private var picking=false
    private var directoryLeague=""
    private var directory=emptyList<Side>()
    private var finished=false
    private var search=""
    private var only=false
    private var article:SportsDesk.Headline?=null
    private var story=""
    private var loading=false
    private class Info{
        var doc:TeamPage?=null
        var games:List<Match>?=null
        var gamesAt=0L
        var stats:List<String>?=null
        var news:List<SportsDesk.Headline>?=null
        var people:List<SportsDesk.Person>?=null
        var since=0L
        var loadedAt=0L
    }
    private val cache=linkedMapOf<String,Info>()
    private fun info(c:Club)=cache.getOrPut(c.key){Info()}
    private fun all()=teamClubs(host.follows,host.rows)
    private fun filtered():List<Club>{
        val favorites=host.follows.leagues
        return all().filter{(sport.isEmpty()||sport==Scoreboards.sport(it.league)) && when(league){
            "" ,EliteLeagueMenu.TEAMS->true
            EliteLeagueMenu.LEAGUES->it.league in favorites
            else->league==it.league
        }}
    }
    private fun active():Club?=guest?:filtered().let{clubs->clubs.firstOrNull{it.key==selected}?:clubs.firstOrNull()}
    override fun enter(){super.enter();if(picking)loadDirectory() else load()}
    override fun back():Boolean{
        val prior=tab
        when{
            match!=null->match=null
            article!=null->article=null
            picking->picking=false
            tab!=0->tab=0
            else->return false
        }
        redraw(if(tab==0 && prior!=0)"team-panel-"+prior else null);load();return true
    }
    private var lastGames=emptyList<Match>()
    override fun update(){
        if(picking || article!=null || tab !in 0..1)return
        val c=active()?:return
        val fresh=host.rows.mapNotNull{it.game}.filter{it.hasTeam(c)}.map{it.copy(verifiedAt=0)}
        if(fresh!=lastGames){lastGames=fresh;redraw()}
    }
    override fun favoritesChanged(){
        if(!picking){redraw();load()}
    }
    private fun pick(c:Club){
        guest=null;tab=0;article=null;match=null;selected=c.key;remember("team",selected)
        redraw("team-"+selected);load()
    }
    private fun load(){
        stopWork()
        val c=active()?:return
        val key=c.key
        val data=host.data
        val x=info(c)
        val view=tab
        if(host.now()-x.since>300000L){x.since=host.now();x.news=null;x.stats=null;x.people=null}
        launch{
            fun repaint(){if(isActive && active()?.key==key && tab==view && article==null && !picking)redraw()}
            loading=true
            if(x.doc==null || x.loadedAt==0L || host.now()-x.loadedAt>=300000L){
                x.doc=data.safe(null as TeamPage?){data.team(c)}?:x.doc
                x.loadedAt=host.now()
                repaint()
            }
            if(view==0 || view==1){
                if(x.games==null || host.now()-x.gamesAt !in 0 until 300000L){
                    val rows=data.safe(emptyList()){data.results(c)}
                    if(rows.isNotEmpty()){
                        val prior=x.games.orEmpty().associateByTo(linkedMapOf()){it.id}
                        for(g in rows)prior[g.id]=ScoreVerification.reconcile(prior[g.id],g)
                        x.games=prior.values.toList();x.gamesAt=host.now()
                    }
                    repaint()
                }
            }
            if(view==0 || view==4){
                if(x.stats==null){x.stats=data.safe(emptyList()){data.stats(c)};repaint()}
            }
            if(view==0 || view==6){
                if(x.news==null){x.news=data.safe(emptyList()){data.press(c)};repaint()}
            }
            if(view==0 || view==3 || view==5){
                if(x.people==null)x.people=data.safe(emptyList()){data.roster(c)}
            }
            if(host.follows.summary().has(c.league,c.side))NetworkPolicy.team(a.pref,c,x.news,x.people,host.now())
            loading=false;repaint()
            fillVisible()
        }
    }
    private fun fillVisible(){
        if(asleep || picking || article!=null || loadingCards?.isActive==true)return
        loadingCards=launch{
            var changed=false
            val visible=filtered().drop(firstVisible).take(if(thin)3 else 6)
            for(other in visible){
                if(!isActive || asleep || picking)break
                if(other.key==active()?.key)continue
                val detail=info(other)
                if(detail.doc==null && host.now()-detail.since>300000L){
                    detail.since=host.now()
                    detail.doc=host.data.safe(null as TeamPage?){host.data.team(other)}
                    detail.loadedAt=host.now()
                    if(detail.doc!=null)changed=true
                }
            }
            if(changed && isActive && !asleep && !picking && article==null)redraw()
        }
    }
    private fun showPicker(find:Boolean=false){
        picking=true;search="";only=false
        directoryLeague=league.ifBlank{active()?.league?:LeagueDirectory.leagues.firstOrNull{Scoreboards.sport(it)==sport}?:"NFL"}
        loadDirectory()
        if(find)body.findViewWithTag<View>("find-team")?.requestFocusFromTouch()
    }
    private fun loadDirectory(){
        stopWork();finished=false;directory=emptyList();redraw()
        val l=directoryLeague
        launch{
            host.data.safe(Unit){host.data.directory(l){list->
                if(picking && isActive && directoryLeague==l){directory=LeagueDirectory.sorted(list);refreshDirectory()}
            }}
            finished=true;refreshDirectory()
        }
    }
    private fun refreshDirectory(){
        val holder=body.findViewWithTag<FrameLayout>("directory-results")?:return
        val pins=host.follows.summary()
        val matches=pins.matches(directoryLeague,directory,search,only)
        body.findViewWithTag<TextView>("selected-count")?.text="${pins.count} selected"
        val old=holder.getChildAt(0) as? androidx.recyclerview.widget.RecyclerView
        val manager=old?.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager
        val first=manager?.findFirstVisibleItemPosition()?:0
        val top=manager?.findViewByPosition(first)?.top?:0
        val previous=holder.findFocus()?.tag as? String
        holder.removeAllViews()
        if(matches.isEmpty()){
            holder.addView(label(when{!finished->"Loading team directory…";directory.isEmpty()->"Team directory unavailable";else->"No matching teams"},15f),-1,-1)
            return
        }
        val list=scrollList("team-directory",matches.size,if(phone)57 else 41){i->
            val t=matches[i]
            val followed=pins.has(directoryLeague,t)
            row().apply{
                background=glass(8,true)
                fixed(mark(t),51,7);part(label(t.name,15f,true,start),1f,8)
                fixed(label(if(followed)"★  Favorite" else "☆  Favorite",13f,true),99)
                tap("pick-"+t.name,t.name){host.favorite(Club(directoryLeague,t));refreshDirectory()}
            }
        }
        holder.addView(list,-1,-1)
        if(previous!=null){
            (list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(first.coerceIn(0,matches.lastIndex),top)
            list.post{list.findViewWithTag<View>(previous)?.requestFocus()?:list.requestFocus()}
        }
    }
    private fun pickerPage():View=col().apply{
        val l=directoryLeague
        val s=Scoreboards.sport(l)
        val sports=LeagueDirectory.bySport
        val actions=listOf(
            control("‹   Done","teams-done"){back()},
            picker(s,"directory-sport",sports.keys.toList(),s){directoryLeague=sports.getValue(it).first();loadDirectory()},
            picker(l,"directory-league",sports[s].orEmpty(),l){directoryLeague=it;loadDirectory()},
            control(if(only)"✓  My Favorites" else "My Favorites","only"){only=!only;redraw("only")})
        fixed(bar("directory-options",actions,144),if(phone)48 else 36)
        fixed(row().apply{
            part(EditText(a).apply{
                tag="find-team";setSingleLine();hint="Search teams";setText(search);setTextColor(white);setHintTextColor(silver)
                background=glass();setPadding(px(13),0,px(12),0);setTextSize(0,ui.scale*15)
                addTextChangedListener(object:TextWatcher{
                    override fun afterTextChanged(s:Editable?){search=s.toString();refreshDirectory()}
                    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
                    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                })
            })
            fixed(label("",14f,true).apply{tag="selected-count"},105)
        },if(phone)50 else 36,6)
        part(FrameLayout(a).apply{tag="directory-results";post{refreshDirectory()}},1f,6)
    }
    private fun filters():View{
        val clubs=all()
        val leagues=LeagueDirectory.leagues.filter{sport.isEmpty() || Scoreboards.sport(it)==sport}
        fun select(s:String,l:String){
            sport=s;league=l;guest=null;tab=0;firstVisible=0
            remember("league",league);remember("sport",sport)
            redraw();load()
        }
        return bar("team-options",listOf(
            control("Favorite Teams (${clubs.size})","all-teams",drop=true){
                val anchor=body.findViewWithTag<View>("all-teams")
                choose(anchor,listOf("Favorite Teams")+clubs.map{it.side.name+"  ·  "+it.league},"Favorite Teams"){i->
                    select("","");if(i>0)pick(clubs[i-1])
                }
            },
            picker("Sport   "+sport.ifBlank{"All Sports"},"team-sport",listOf("All Sports")+LeagueDirectory.bySport.keys,sport.ifBlank{"All Sports"}){
                select(if(it=="All Sports")"" else it,"")
            },
            picker("League   "+league.ifBlank{"All Leagues"},"team-league",listOf(SportsFollows.ALL,EliteLeagueMenu.LEAGUES,EliteLeagueMenu.TEAMS)+leagues,league.ifBlank{"All Leagues"}){
                when(it){
                    SportsFollows.ALL->select("","")
                    EliteLeagueMenu.LEAGUES,EliteLeagueMenu.TEAMS->select("",it)
                    else->select(Scoreboards.sport(it),it)
                }
            },
            control("Choose Teams   ＋","choose-teams"){showPicker()},
            control("Search Teams","search-teams",Signature.icon(a,"Search")){showPicker(true)}
        ),164,10)
    }
    private fun side(c:Club):Side{
        val photo=info(c).doc?.team?:return c.side
        return photo.copy(logo=photo.logo.ifEmpty{c.side.logo},record=photo.record.ifEmpty{c.side.record})
    }
    private fun name(c:Club)=info(c).doc?.nickname.orEmpty().ifBlank{c.side.aliases.firstOrNull().orEmpty()}.ifBlank{
        if(c.league in listOf("NFL","NBA","NHL","MLB"))c.side.name.substringAfterLast(' ') else c.side.name
    }
    private fun artwork(c:Club,banner:Boolean):View{
        val document=info(c).doc
        fun tone(hex:String?,fallback:Int)=if(hex!=null && hex.matches(Regex("[a-fA-F0-9]{6}")))Color.parseColor("#"+hex) else fallback
        val main=tone(document?.color,0xff473f32.toInt())
        val accent=tone(document?.alternate,0xff77664e.toInt())
        return FrameLayout(a).apply{
            background=glass(11);clipToOutline=true
            addView(BroadcastArt(a,R.drawable.sc_vegas,px(11).toFloat()),-1,-1)
            addView(View(a).apply{background=GradientDrawable(GradientDrawable.Orientation.BL_TR,intArrayOf(
                0xee030303.toInt(),main and 0xffffff or 0x98000000.toInt(),0xb0080808.toInt(),
                accent and 0xffffff or 0x93000000.toInt(),0x26191715,0xb8050505.toInt()))},-1,-1)
            if(banner){
                val photo=info(c).people?.firstOrNull{it.image.isNotBlank()}?.image.orEmpty()
                val right=FrameLayout.LayoutParams(px(if(thin)96 else 158),-1,Gravity.END)
                val art=if(photo.isNotBlank())a.logoLoader.athlete(a,photo,SportsMarks.forLeague(c.league),myTeam=true)
                    else if(Scoreboards.sport(c.league)=="Football")media(R.drawable.sc_helmet,true)
                    else mark(side(c)).apply{alpha=.33f}
                addView(art,right)
                addView(View(a).apply{background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(0x62040404,0x97050505.toInt(),0xb2030303.toInt(),0))},-1,-1)
            }
        }
    }
    private fun cards(clubs:List<Club>):View{
        val items=row()
        val scroller=rail("followed-teams",items)
        val settled=Runnable{if(scroller.isAttachedToWindow)fillVisible()}
        scroller.setOnScrollChangeListener{_,x,_,_,_->
            val first=(x/px(if(phone)153 else 149).coerceAtLeast(1)).coerceAtLeast(0)
            if(first!=firstVisible){
                firstVisible=first
                scroller.removeCallbacks(settled);scroller.postDelayed(settled,220)
            }
        }
        for(c in clubs){
            val t=side(c)
            val card=FrameLayout(a).apply{
                background=glass(11);clipToOutline=true
                addView(artwork(c,false),-1,-1)
                addView(col().apply{
                    setPadding(px(4),px(3),px(4),px(4))
                    part(mark(t),55f)
                    part(label(name(c).uppercase(),13.8f,true,Gravity.CENTER,white,true),24f)
                    part(label(t.record.ifBlank{c.league},11.3f),19f)
                },-1,-1)
                tap("team-"+c.key,t.name){pick(c)}
            }
            items.fixed(card,if(phone)146 else 142,if(items.childCount==0)0 else 7)
        }
        return row().apply{
            val w=if(phone)42 else 21
            fixed(label("‹",24f).tap("previous","Previous teams"){scroller.smoothScrollBy(-px(149),0)},w)
            part(scroller)
            fixed(label("›",24f).tap("forward","More teams"){scroller.smoothScrollBy(px(149),0)},w)
        }
    }
    private fun hero(c:Club)=FrameLayout(a).apply{
        val t=side(c);val d=info(c).doc
        val follow=host.follows.summary().has(c.league,t)
        background=glass(11);clipToOutline=true
        addView(artwork(c,true),-1,-1)
        addView(row().apply{
            fixed(mark(t),if(thin)74 else 145,9)
            part(col().apply{
                val title=name(c)
                val location=d?.location.orEmpty().ifBlank{t.name.removeSuffix(title).trim()}
                if(location.isNotEmpty())part(label(location.uppercase(),15f,true,start,white,true).apply{letterSpacing=.08f},21f)
                part(metal(title.uppercase(),36f),47f)
                part(label(listOf(c.league,t.record.takeIf{it.isNotEmpty()}?.let{"Record   "+it}.orEmpty(),d?.standing.orEmpty()).filter{it.isNotEmpty()}.joinToString("   |   "),13f,true,start),22f)
                setPadding(0,px(6),0,px(5))
            },1f,8)
            fixed(Space(a),if(thin)76 else 237)
        },-1,-1)
        val action=if(follow)"Remove favorite" else "Add favorite"
        addView(label(if(follow)"★  Favorite" else "☆  Favorite",11f,true).apply{
            background=glass(10,true);tap("team-follow",action+" "+t.name){host.favorite(c)}
        },FrameLayout.LayoutParams(px(if(thin)78 else 93),px(if(phone)44 else 24),Gravity.BOTTOM or Gravity.END))
    }
    private fun games(c:Club):List<Match>{
        val x=info(c)
        val rows=linkedMapOf<String,Match>()
        for(g in x.doc?.next.orEmpty()+x.games.orEmpty()+host.rows.mapNotNull{it.game}){
            if(!g.hasTeam(c))continue
            val old=rows[g.id]
            if(old==null || old.state!="post" && g.state=="post")rows[g.id]=g
            else rows[g.id]=ScoreVerification.reconcile(old,g)
        }
        return rows.values.sortedBy{it.start}
    }
    private fun opponent(c:Club,g:Match)=if(if(c.side.teamId.isNotBlank() && g.first.teamId.isNotBlank())
        c.side.teamId==g.first.teamId else g.first.name.equals(c.side.name,true))g.second else g.first
    private fun matchup(g:Match){
        val e=g.asEvent(host.now())
        if(EventLabels.watchable(e))host.center.dashboardEvent(e,listOf(e))
        else{
            match=g;redraw()
            if(g.canBrowseEarly())a.earlyBroadcasts(g)
        }
    }
    private var match:Match?=null
    private fun result(c:Club,g:Match):View=row().apply{
        val t=opponent(c,g)
        val us=if(t==g.second)g.first else g.second
        val x=us.score.toIntOrNull();val y=t.score.toIntOrNull()
        val valid=g.state=="post" && x!=null && y!=null
        val code=when{!valid->"";x==y->"T";x!!>y!!->"W";else->"L"}
        if(code.isNotBlank())fixed(label(code,12f,true).apply{background=Signature.shape(when(code){"W"->0xff0c6e45.toInt();"L"->0xff942c33.toInt();else->ui.edge},radius=px(4).toFloat())},20)
        fixed(mark(t),27,6)
        part(label(t.name,12.5f,true,start),1f,5)
        fixed(label(if(valid)"$x – $y" else GameCalendar.format(g.start,"MMM d"),12.3f,true),56)
        tap("result-"+g.id,g.detail){matchup(g)}
    }
    private fun stats(c:Club):List<String>{
        val x=info(c)
        return TeamNumbers.format(c.league,x.stats.orEmpty().flatMap{it.lines()}.filter{it.contains("  •  ")}+x.doc?.totals.orEmpty())
    }
    private fun stat(value:String)=row().apply{
        background=glass(6)
        part(label(value.substringBefore("  •  "),12.2f,false,start),1f,6)
        fixed(label(value.substringAfter("  •  ",""),13.2f,true),64)
    }
    private fun news(c:Club,storyItem:SportsDesk.Headline)=row().apply{
        val url=storyItem.picture
        val image=if(url.isNotBlank())ImageView(a).apply{scaleType=ImageView.ScaleType.CENTER_CROP;a.logoLoader.bind(this,url)}
            else mark(side(c))
        fixed(image,if(phone)76 else 60)
        part(col().apply{
            part(ui.line(storyItem.title,if(phone)14f else 11.8f,true,false,start).apply{maxLines=2},2.5f)
            part(label(listOf(storyItem.credit,GameCalendar.format(storyItem.at,"MMM d")).filter(String::isNotBlank).joinToString("  ·  "),10.2f,false,start,silver))
        },1f,6)
        tap("story-"+storyItem.at,storyItem.title){
            stopWork();article=storyItem;story=storyItem.text.ifBlank{storyItem.summary};redraw()
            if(storyItem.source!=null)launch{
                val full=host.data.safe(""){SportsDesk.story(storyItem)}
                if(isActive && article==storyItem && full.isNotEmpty()){story=full;redraw()}
            }
        }
    }
    private fun overview(c:Club):View{
        val root=if(phone)col()else row()
        fun box(heading:String,index:Int,items:List<View>,open:()->Unit={chooseTab(index,c)}){
            val panel=col().apply{
                background=glass(11,true);setPadding(px(7),px(3),px(7),px(6))
                fixed(label(heading,13f,true,start,white,true).tap("section-$index",heading){chooseTab(index,c)},if(phone)43 else 23)
                if(items.isEmpty())part(label(if(loading)"Updating…" else "No published data",12.2f,false,Gravity.CENTER,silver))
                else items.forEachIndexed{i,item->part(item,1f,if(i>0)3 else 0)}
            }
            panel.tag="team-panel-"+index
            host.panelFocus.attach(panel,heading,open)
            if(phone)root.fixed(panel,197,8)else root.part(panel,1f,if(root.childCount>0)7 else 0)
        }
        val games=games(c)
        val next=games.firstOrNull{it.state=="pre" && it.start>host.now()}
        val nextCard=next?.let{g->FrameLayout(a).apply{
            addView(BroadcastArt(a,R.drawable.sc_vegas,px(7).toFloat()),-1,-1)
            addView(col().apply{
                part(row().apply{part(mark(g.first));fixed(label("VS",12f,true),30);part(mark(g.second))},45f)
                part(label(g.first.short+"   vs   "+g.second.short,14f,true),20f)
                part(label(GameCalendar.format(g.start,if(g.dateOnly)"EEE, MMM d" else "EEE, MMM d  ·  h:mm a"),12.3f),18f)
                if(g.networks.isNotEmpty())part(label(g.networks.joinToString(" · "),11.7f,true),17f)
            },-1,-1)
            tap("next-game","Next matchup"){matchup(g)}
        }}
        // On TV the focusable panel owns OK, while touch activates the card itself.
        box("NEXT MATCHUP",1,listOfNotNull(nextCard)){
            if(next!=null)matchup(next) else chooseTab(1,c)
        }
        box("TEAM STATS   (SEASON)",4,stats(c).take(4).map(::stat))
        box("RECENT RESULTS",7,games.filter{it.state=="post"}.takeLast(4).reversed().map{result(c,it)})
        box("TEAM NEWS",6,info(c).news.orEmpty().take(2).map{news(c,it)})
        return root
    }
    private fun chooseTab(i:Int,c:Club){
        if(tab==i && article==null && match==null)return
        article=null;match=null
        when(i){
            2->host.open(1,c)
            8->a.directorHighlights(TeamHighlights(c.league,c.side.name,c.side.short))
            else->{tab=i;redraw("team-tab-$i");load()}
        }
    }
    private fun sections(c:Club):View{
        val x=info(c)
        val data=when(tab){
            1->games(c).map{g-> {row().apply{
                fixed(label(GameCalendar.format(g.start,if(g.dateOnly)"MMM d" else "MMM d  h:mm a"),12.5f),if(thin)93 else 154)
                part(result(c,g));if(!thin)fixed(label(g.networks.joinToString(" · ").ifEmpty{g.detail},12f),175)
            } as View} }
            3,5->x.people.orEmpty().filter{tab==3||it.injuries.isNotEmpty()}.map{person->{row().apply{
                if(person.image.isNotEmpty())fixed(a.logoLoader.athlete(a,person.image,SportsMarks.forLeague(c.league),myTeam=true),42)
                part(label(listOf(person.number,person.name,person.position).filter{it.isNotBlank()}.joinToString("  "),14f,true,start))
                if(person.injuries.isNotEmpty())part(ui.line(person.injuries.joinToString(" · "),12f,false,false,start).apply{maxLines=3})
            } as View}}
            4->stats(c).map{v->{stat(v) as View}}
            6->x.news.orEmpty().map{v->{news(c,v) as View}}
            else->(listOf(x.doc?.standing.orEmpty())+x.doc?.records.orEmpty()+x.doc?.totals.orEmpty()).filter{it.isNotBlank()}.map{v->{label(v,15f,true,start) as View}}
        }
        if(data.isEmpty())return label(if(loading)"Updating "+tabs[tab]+"…" else "No published "+tabs[tab].lowercase()+" for "+c.side.name,14f)
        return scrollList("teams-${c.key}-$tab",data.size,if(phone || tab==6 || tab==5)59 else 38){i->
            data[i]().apply{if(!isFocusable && tab!=1){readable("info-"+tab+"-"+i);background=glass(6)}}
        }
    }
    override fun content():View{
        if(picking)return pickerPage()
        val c=active()
        val root=col()
        root.fixed(filters(),if(phone)49 else 31)
        val shown=filtered()
        if(shown.isNotEmpty())root.fixed(cards(shown),if(phone)95 else 77,7)
        if(c==null){
            root.part(col().apply{
                background=glass()
                part(label("Choose your teams to see schedules, results and news",17f,true))
                fixed(control("Choose Teams","add-first"){showPicker()},51)
            },1f,12)
            return root
        }
        root.fixed(hero(c),if(phone)115 else 87,7)
        val icons=listOf(ui.icon(0),ui.icon(1),Signature.icon(a,"Sports"),Signature.icon(a,"Favorite star"),ui.icon(2),ui.icon(2),Signature.icon(a,"Menu"),Signature.icon(a,"Home"),Signature.icon(a,"On Demand"))
        val buttons=tabs.mapIndexed{i,t->control(t,"team-tab-$i",icons[i]){chooseTab(i,c)}}
        val line=row()
        buttons.forEachIndexed{i,b->
            if(phone)line.fixed(b,if(i==1)169 else 137,5)
            else line.part(b,when(i){1->1.56f;7->1.29f;6,8,2->1.17f;3->.88f;else->1.04f},if(i==0)0 else 5)
        }
        root.fixed(if(phone)rail("team-tabs",line)else line,if(phone)49 else 31,5)
        val event=match
        val storyItem=article
        val main=when{
            event!=null->col().apply{
                fixed(control("‹   Return to team","close-event"){match=null;redraw()},if(phone)48 else 32)
                part(label(event.asEvent(host.now()).title,17f,true))
                part(label(GameCalendar.format(event.start,"MMM d, yyyy")+"   ·   "+EventLabels.detail(event.asEvent(host.now())),14f))
                if(event.state=="post")fixed(control("Highlights","event-highlights"){chooseTab(8,c)},if(phone)48 else 33)
            }
            storyItem!=null->col().apply{
                fixed(control("‹   "+storyItem.title,"close-story"){article=null;redraw();load()},if(phone)49 else 36)
                part(ScrollView(a).apply{addView(TextView(a).apply{text=story.ifBlank{storyItem.title};setTextColor(white);textSize=16f;isFocusable=true})})
            }
            tab==0->overview(c)
            else->sections(c)
        }
        if(phone)root.fixed(main,if(tab==0 && event==null && storyItem==null)820 else 396,7)else root.part(main,1f,7)
        return stacked(root,"my-teams-page")
    }
}
