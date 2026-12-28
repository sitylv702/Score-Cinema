package com.niteowltv.player

import android.view.*
import android.widget.*

/** One route, two existing data owners. A score tick never mounts the tables again. */
internal class UnifiedSports(host:NetworkScreen,val shortcut:Int,club:Club?,scheduleLeague:String?=null):
    NetworkPage(host,5,"STANDINGS & SCOREBOARD","LEAGUE STANDINGS  •  LIVE SCORES  •  SCHEDULES"){
    private val table=NetworkRanks(host,club,this)
    private val board=NetworkBoard(host)
    private var scope=scheduleLeague?.let(EliteLeagueMenu::restore) ?: club?.league ?: EliteLeagueMenu.restore(saved("scope",if(shortcut==2)board.league else table.contextLeague))
    private var pins=host.follows.summary()
    private var side=shortcut
    private var restoreInner:String?=null
    private lateinit var chooser:FrameLayout
    private lateinit var controls:FrameLayout
    private lateinit var left:FrameLayout
    private lateinit var right:FrameLayout
    private val wide get()=!phone || ui.format==4
    private val panel get()=if(side==2)right else left

    override fun header(clock:(TextView)->Unit):View{
        if(phone){
            val titles=col().apply{
                part(metal("STANDINGS & SCOREBOARD",if(thin)19f else 24f,Gravity.CENTER),2f)
                part(label("LEAGUE STANDINGS • LIVE SCORES • SCHEDULES",if(thin)10.5f else 11.5f,true,Gravity.CENTER,white,true))
            }
            val info=row().apply{
                fixed(DashboardPicture(a,DashboardImage.OWL),if(thin)77 else 98)
                part(label("",12f,true).also(clock))
                fixed(Signature.icon(a,"Notifications").tap("alert-bell","Sports Alerts"){host.open(3)},42)
            }
            return if(thin)col().apply{fixed(info,39);part(titles)}
                else row().apply{part(titles,1.6f);part(info,1f,8)}
        }
        val head=row()
        head.setPadding(px(6),0,px(6),px(15))
        head.fixed(col().apply{
            part(DashboardPicture(a,DashboardImage.OWL),4f)
            part(label("SPORTS CENTER",10f,true,Gravity.CENTER,white,true).apply{letterSpacing=.14f})
        },171)
        head.part(col().apply{
            part(metal("STANDINGS & SCOREBOARD",34f,Gravity.CENTER),2.2f)
            fixed(View(a).apply{setBackgroundColor(0x80ceac76.toInt())},1)
            part(label("LEAGUE STANDINGS  •  LIVE SCORES  •  SCHEDULES",12f,true,Gravity.CENTER,white,true).apply{letterSpacing=.20f})
        },1f,11)
        head.fixed(col().apply{
            part(label(HomeWeather.display(a.getSharedPreferences("home-dashboard",0),host.now()),13f,true))
            part(label("",13f,true).also(clock))
        },152,8)
        head.fixed(Signature.icon(a,"Notifications").tap("alert-bell","Sports Alerts"){host.open(3)},22)
        return head
    }

    private fun menu(){
        val focus=chooser.hasFocus()
        chooser.removeAllViews()
        val button=control(scope,"sports-scope",if(scope in Scoreboards.feeds)leagueLogo(scope) else null,true){
            val choices=EliteLeagueMenu.options(host.rows,host.follows.leagues,scope)
            choose(chooser.getChildAt(0),choices,scope){chooseLeague(choices[it])}
        }
        chooser.addView(button,-1,-1)
        if(focus)button.requestFocus()
    }
    // Aggregates filter games, never remove a non-favorite opponent from an official ranking.
    fun contexts():List<String>{
        val teams=pins.keys.map{it.substringBefore('|')}.toSet()
        return LeagueDirectory.leagues.filter{l->when(scope){
            SportsFollows.ALL->true
            EliteLeagueMenu.LEAGUES->pins.favoriteLeague(l)
            EliteLeagueMenu.TEAMS->l in teams || pins.names.isNotEmpty()
            else->ScheduleSports.includes(scope,l)
        }}
    }
    private fun syncTable(){
        val available=contexts()
        val target=table.contextLeague.takeIf{it in available}?:available.firstOrNull()
        table.context(target?:scope,available.isNotEmpty())
    }
    fun chooseLeague(value:String){
        val next=EliteLeagueMenu.restore(value)
        // The save callback can still be queued when the user opens the selector.
        // Read the same viewer snapshot as the schedule before choosing a table.
        val savedPins=host.follows.summary()
        if(next==scope){
            if(savedPins!=pins)update()
            return
        }
        if(savedPins!=pins){pins=savedPins;table.favoritesChanged()}
        scope=next;remember("scope",scope)
        menu();syncTable()
        board.chooseLeague(next)
    }
    override fun enter(){
        pins=host.follows.summary()
        super.enter()
        if(!phone)panel.requestFocusFromTouch()
        table.mount(controls)
        board.mount(scope)
        syncTable()
        if(!phone){
            panel.requestFocusFromTouch()
            val key=restoreInner
            if(key!=null){
                panel.performClick()
                panel.atFirstLayout{if(panel.hasFocus())panel.findViewWithTag<View>(key)?.requestFocus()}
            }
        }else if(!wide && side==2)body.findViewWithTag<ScrollView>("unified-scroll")?.let{scroll->
            scroll.atFirstLayout{scroll.scrollTo(0,right.top)}
        }
        restoreInner=null
    }
    override fun suspendPage(){
        if(!asleep && ::left.isInitialized){
            if(right.hasFocus())side=2 else if(left.hasFocus())side=1
            restoreInner=panel.findFocus()?.takeUnless{it===panel}?.tag as? String
            table.suspendPage();board.suspendPage()
            left.removeAllViews();right.removeAllViews()
        }
        super.suspendPage()
    }
    override fun update(){
        if(asleep)return
        val next=host.follows.summary()
        if(next!=pins){pins=next;table.favoritesChanged();syncTable()}
        board.update()
    }
    override fun favoritesChanged(){update()}
    fun closeDetail()=board.closeDetail()
    override fun back()=false
    fun route(focused:View,direction:Int):View?{
        if(!::left.isInitialized || phone)return null
        val dock=host.findViewWithTag<View>("dock-sports")
        if(focused===left || focused===right){
            side=if(focused===left)1 else 2
            return when(direction){
                View.FOCUS_LEFT->left
                View.FOCUS_RIGHT->right
                View.FOCUS_DOWN->dock
                View.FOCUS_UP->chooser.getChildAt(0)
                else->null
            }
        }
        if(focused.tag?.toString()?.startsWith("dock-")==true && direction==View.FOCUS_UP)return panel
        if((chooser.hasFocus()||controls.hasFocus()) && direction==View.FOCUS_DOWN)return panel
        if(left.hasFocus() || right.hasFocus()){
            val inside=if(left.hasFocus())left else right
            if(inside===left)table.route(focused,direction)?.let{return it}
            return FocusFinder.getInstance().findNextFocus(inside,focused,direction)?:focused
        }
        return null
    }
    override fun content():View{
        val root=col()
        chooser=FrameLayout(a)
        controls=FrameLayout(a)
        menu()
        fun wrap(child:NetworkPage,title:String)=FrameLayout(a).apply{
            tag="panel-"+child.id
            addView(child.body,-1,-1)
            host.panelFocus.attach(this,title)
        }
        left=wrap(table,"Standings")
        right=wrap(board,"Scoreboard and schedule")
        if(phone)board.monthLayout={expanded->
            val target=if(wide)right.parent as? View else right
            val height=px(if(expanded)815 else if(wide)493 else 535)
            target?.layoutParams?.let{if(it.height!=height){it.height=height;target.layoutParams=it}}
        }
        if(!wide){
            root.fixed(chooser,44)
            root.fixed(controls,44,4)
            root.fixed(left,412,6)
            root.fixed(right,535,8)
            return stacked(root,"unified-scroll")
        }
        val filters=row().apply{part(chooser,27f);part(controls,73f,if(phone)6 else 14)}
        root.fixed(filters,if(phone)45 else 30)
        val split=row().apply{part(this@UnifiedSports.left,55f);part(this@UnifiedSports.right,45f,7)}
        if(phone)root.fixed(split,493,7) else root.part(split,1f,8)
        return stacked(root,"unified-scroll")
    }
}
