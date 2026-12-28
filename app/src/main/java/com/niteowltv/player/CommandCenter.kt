package com.niteowltv.player

import android.app.AlertDialog
import android.view.*
import android.widget.*
import kotlinx.coroutines.*

/** The existing player hosts all pages, so dismissing one never changes the original channel. */
internal class CommandCenter(private val a:PlayerActivity,private val d:SportsDirector){
    private data class Row(val label:String,val details:(()->Unit)?=null,val tap:()->Unit)
    private var dialog:AlertDialog?=null
    private var job:Job?=null
    private val leagues get()=LeagueDirectory.leagues
    private val focus get()=d.league
    val visible get()=dialog?.isShowing==true
    fun close(){job?.cancel();job=null;dialog?.dismiss();dialog=null}
    private fun page(title:String,subtitle:String,rows:List<Row>,back:(()->Unit)?=null,
                     allowDetails:Boolean=rows.any{it.details!=null}){
        dialog?.dismiss()
        val head=a.box().apply{
            background=CommandFinish.panel(resources.displayMetrics.density)
            addView(PremiumMenu.heading(a,title))
            if(subtitle.isNotBlank())addView(a.label(subtitle,14f).apply{
                maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END
                setPadding(a.dp(16),0,a.dp(12),a.dp(10))
            })
        }
        val adapter=LiveRows({rows.size}){i,old->
            (old as? TextView?:a.label("",16f)).apply{
                text=rows[i].label;maxLines=4;ellipsize=android.text.TextUtils.TruncateAt.END
                minHeight=a.dp(48);setPadding(a.dp(14),a.dp(8),a.dp(14),a.dp(8))
                background=CommandFinish.panel(resources.displayMetrics.density,true)
            }
        }
        val view=AlertDialog.Builder(a).setCustomTitle(head).setAdapter(adapter){_,index->rows[index].tap()}
            .setNegativeButton(if(back!=null)"Back" else "Close"){_,_->back?.invoke()}
            .setOnCancelListener{back?.invoke()}.create()
        dialog=view
        view.setOnDismissListener{if(dialog===view){dialog=null;job?.cancel();job=null}}
        view.show();CommandFinish.dialog(view)
        view.listView.apply{selector=CommandFinish.focus(a,true);setDrawSelectorOnTop(true);setBackgroundColor(Signature.black)}
        if(allowDetails)view.listView.setOnItemLongClickListener{_,_,i,_->
            val open=rows.getOrNull(i)?.details?:return@setOnItemLongClickListener false
            open();true
        }
    }
    private fun loading(title:String,back:(()->Unit)?=null,work:suspend ()->Unit){
        job?.cancel()
        page(title,"Checking current information…",emptyList(),back)
        val token=dialog
        job=a.scope.launch{
            yield()
            try{if(!a.stopped && !a.isFinishing && token===dialog)work()}
            catch(e:CancellationException){throw e}
            catch(_:Exception){if(!a.stopped && token===dialog)page(title,"Information unavailable",emptyList(),back)}
        }
    }
    private fun switch(key:String,value:Boolean){a.pref.edit().putBoolean(key,value).apply();d.invalidate()}
    fun open(){
        d.dismissNotice()
        a.openSportsCenter(SportsCenter.COMMAND)
    }
    fun toggleAlerts(){switch("director-on",!d.enabled)}
    fun preferences(back:(()->Unit)?=null){
        val options=listOf(
            Row("Director alerts  •  "+if(d.enabled)"On" else "Off"){switch("director-on",!d.enabled);preferences(back)},
            Row("Sports"){selectNotices(false,back)},
            Row("Notification types"){selectNotices(true,back)},
            Row("Score Update Mode  •  "+d.preferences.scoreMode.label){scoreOptions{preferences(back)}})
        page("Sports Director Notification Preferences","Choose which alerts appear during playback. Schedules and scores are unchanged.",options,back)
    }
    private fun selectNotices(types:Boolean,back:(()->Unit)?){
        val key=if(types)DirectorPreferences.TYPES else DirectorPreferences.SPORTS
        val ids=if(types)DirectorPreferences.types else DirectorPreferences.choices
        val labels=if(types)DirectorType.values().map{it.title} else ids
        val blocked=a.pref.getStringSet(key,emptySet()).orEmpty().toMutableSet()
        val selected=BooleanArray(ids.size){ids[it] !in blocked}
        val view=AlertDialog.Builder(a).setTitle(if(types)"Notification types" else "Sports")
            .setMultiChoiceItems(labels.toTypedArray(),selected){_,i,on->
                if(on)blocked.remove(ids[i]) else blocked.add(ids[i])
                d.preferences.set(key,blocked)
            }.setPositiveButton("Done"){_,_->preferences(back)}
            .setNeutralButton("Enable All",null).setNegativeButton("Disable All",null)
            .setOnCancelListener{preferences(back)}.create()
        dialog=view;view.show();CommandFinish.dialog(view)
        view.listView.apply{selector=CommandFinish.focus(a,true);setDrawSelectorOnTop(true)}
        fun all(on:Boolean){
            blocked.clear();if(!on)blocked.addAll(ids)
            ids.indices.forEach{selected[it]=on;view.listView.setItemChecked(it,on)}
            d.preferences.set(key,blocked)
        }
        view.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{all(true)}
        view.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener{all(false)}
        val choices=view.listView
        val done=view.getButton(AlertDialog.BUTTON_POSITIVE)
        val actions=listOf(view.getButton(AlertDialog.BUTTON_NEUTRAL),view.getButton(AlertDialog.BUTTON_NEGATIVE),done)
        actions.forEach{button->
            button.background=CommandFinish.focus(a)
            button.isFocusable=true
        }
        var previous=0
        var captured=-1
        fun jump(row:Int){
            val target=row.coerceIn(ids.indices)
            if(!choices.requestFocus())choices.requestFocusFromTouch()
            choices.setSelectionFromTop(target,0)
            previous=target
        }
        view.setOnKeyListener{_,code,e->
            if(e.action==KeyEvent.ACTION_UP && code==captured){captured=-1;return@setOnKeyListener true}
            val action=actions.firstOrNull{it.hasFocus()}
            val right=code==KeyEvent.KEYCODE_DPAD_RIGHT
            val horizontal=right || code==KeyEvent.KEYCODE_DPAD_LEFT
            val restore=code==KeyEvent.KEYCODE_DPAD_UP && action!=null
            if(!restore && !horizontal)return@setOnKeyListener false
            if(e.action!=KeyEvent.ACTION_DOWN || e.repeatCount>0)return@setOnKeyListener true
            captured=code
            when{
                restore->jump(previous)
                action!=null->{
                    val order=actions.sortedBy{it.left}
                    val index=order.indexOf(action)
                    order[(index+(if(right)1 else -1)+order.size)%order.size].requestFocus()
                }
                right->{
                    previous=choices.selectedItemPosition.coerceIn(ids.indices)
                    if(!done.requestFocus())done.requestFocusFromTouch()
                }
                else->jump(0)
            }
            true
        }
    }
    private fun chooseLeague(){
        page("Select league","Choose a league for the ranked list and automatic layout.",
            leagues.map{l->Row((if(l==focus)"✓  " else "")+l){
                a.pref.edit().putString("director-league",l).apply();d.chooseLeague(l);d.invalidate();open()
            }},::open)
    }
    private fun scoreOptions(back:()->Unit){
        val rows=ScoreMode.values().map{mode->Row((if(mode==d.preferences.scoreMode)"✓  " else "")+mode.label){
            d.preferences.choose(mode);back()
        }}
        page("Score Update Mode","Brief score cards for other live games. Your sports and notification choices still apply.",rows,back)
    }
    private fun caption(g:Match):String{
        val now=System.currentTimeMillis()
        val title=g.first.name+" vs "+g.second.name
        val scores=listOf(g.first.score,g.second.score).takeIf{it.all{n->n.isNotBlank()}}?.joinToString(" – ").orEmpty()
        val info=when{
            GuardianPro.live(g,now)->"LIVE  •  "+GuardianPro.score(g)
            g.state=="post"->"Final  "+scores
            g.state=="pre" && g.start>now->GameCalendar.format(g.start,"EEE MMM d • h:mm a z")
            g.state in listOf("cancelled","postponed","delayed","replay")->g.state.uppercase()
            else->"Status unconfirmed  •  "+GuardianPro.last(g)
        }
        return title+"\n"+info
    }
    fun ranked(){
        val category=d.rankedCategory
        loading("Score Cinema Director • "+category,::open){
            d.load(true,category)
            val games=d.available().filter{ScheduleSports.includes(category,it.pick.game.league)}
            val rows=mutableListOf<Row>()
            if(games.isNotEmpty())rows+=Row("GAME DAY AUTO  •  Open ranked MultiView"){d.multi(ranked=true)}
            for(row in games)rows+=Row(caption(row.pick.game)+"\n"+row.pick.reason+"  •  "+row.station.name){game(row.pick.game,::ranked)}
            rows+=Row("Refresh games"){ranked()}
            rows+=Row("Change league  •  "+focus){chooseLeague()}
            val status=when{
                games.isNotEmpty()->"Followed teams first, then overtime, scoring threats and tight finishes. Only matched live games are shown."
                d.snapshot().none{GuardianPro.live(it,System.currentTimeMillis())}->"No confirmed live events at this time."
                else->"No matching broadcast available in your playlist."
            }
            page("Score Cinema Director • "+category,status,rows,::open)
        }
    }
    fun otherGames(slot:Int){
        val category=d.rankedCategory
        loading("Other live games • "+category){
            d.load(true,category)
            val open=a.rankedActiveIds()
            val rows=d.available().filter{it.pick.game.id !in open && ScheduleSports.includes(category,it.pick.game.league)}
                .map{item->Row(caption(item.pick.game)){a.rankedReplacement(slot,item)}}
            page("Other live games",if(rows.isEmpty())"No other verified broadcasts" else "Replace screen "+(slot+1),rows)
        }
    }
    private fun scheduleRow(g:Match,back:()->Unit,prefix:String=""):Row{
        val label=prefix+caption(g)
        val details={game(g,back)}
        if(!g.canBrowseEarly())return Row(label,tap=details)
        // The Director menu closes when playback starts. Keep team details reachable here.
        return Row(label+"  •  Hold for details",details){
            if(g.canBrowseEarly())a.earlyBroadcasts(g) else details()
        }
    }
    fun scoreboard(){
        loading(focus+" • Today",::open){
            d.load(true,focus)
            val rows=d.snapshot().filter{it.league==focus}.sortedBy{it.start}
            val title=if(rows.isEmpty())"No schedule available" else GameCalendar.format(System.currentTimeMillis(),"EEEE MMM d")+"  •  "+rows.size+" games"
            fun entries(games:List<Match>)=games.map{g->scheduleRow(g,::scoreboard)}+Row("Refresh"){scoreboard()}
            val menu=entries(rows).toMutableList()
            page(focus+" • Today",title,menu,::open,allowDetails=true)
            val visible=dialog?:return@loading
            var last=rows
            while(currentCoroutineContext().isActive && visible===dialog && visible.isShowing){
                delay(ScoreVerification.interval(last,System.currentTimeMillis()))
                if(PlaybackBudget.busy())continue
                d.load(true,focus)
                if(dialog!==visible)break
                val latest=d.snapshot().filter{it.league==focus}.sortedBy{it.start}
                if(latest!=last){
                    last=latest;menu.clear();menu.addAll(entries(latest))
                    (visible.listView.adapter as? BaseAdapter)?.notifyDataSetChanged()
                }
            }
        }
    }
    fun game(g:Match,back:()->Unit){
        val row=d.available().firstOrNull{it.pick.game.id==g.id}
        val data=listOf(g.context?.situation.orEmpty(),g.context?.venue.orEmpty(),g.networks.joinToString(", "),g.context?.headline.orEmpty()).filter{it.isNotBlank()}
        val items=mutableListOf<Row>()
        if(row!=null){
            items+=Row("Watch now  •  "+row.station.name){d.watch(row)}
            if(d.available().size>1)items+=Row("Add to MultiView"){d.multi(row)}
        }
        for(t in listOf(g.first,g.second))if(t.name.isNotBlank())items+=Row("Team page  •  "+t.name){team(g.league,t,back)}
        items+=Row("Sports Highlights"){a.directorHighlights()}
        val state=if(row==null && GuardianPro.live(g,System.currentTimeMillis()))"\nBroadcast unavailable" else ""
        page(g.league,caption(g)+state+if(data.isEmpty())"" else "\n"+data.joinToString("  •  "),items,back)
    }
    fun clubs(){
        val l=focus
        loading(l+" teams",::open){
            var network=listOf<Side>()
            LeagueDirectory.read(a,l){items,_->network=items}
            val active=d.snapshot().filter{it.league==l}.flatMap{listOf(it.first,it.second)}
            val all=(network+active).filter{it.name.isNotBlank()}.distinctBy{it.name}.sortedBy{it.name}
            val pins=d.teams
            page(l+" teams",if(all.isEmpty())"No team directory available" else "Choose a team to follow or view its details.",
                all.map{t->Row((if(DirectorRules.teamKey(l,t) in pins)"★  " else "")+t.name){team(l,t,::clubs)}},::open)
        }
    }
    fun followed(){
        val rows=d.teams.sorted().map{key->
            val l=key.substringBefore('|')
            val t=Side(a.pref.getString("director-name-"+key,null)?:key.substringAfter('|'),"",teamId=a.pref.getString("director-id-"+key,null).orEmpty())
            Row(l+"  •  "+t.name){team(l,t,::followed)}
        }
        page("My teams",if(rows.isEmpty())"Choose a team from the directory or any game." else "Your teams get priority in Director.",
            rows+Row("Find a team  •  "+focus){clubs()},::open)
    }
    fun team(l:String,t:Side,back:()->Unit){
        loading(t.name,back){showTeam(l,t,SportsDesk.detail(l,t),back)}
    }

    // Return to the same native team page without fetching the team or opening a browser.
    internal fun showTeam(l:String,t:Side,doc:TeamPage?,back:()->Unit){
        val s=doc?.team?:t
        val followed=d.follows.summary().has(l,s)
        val teamPage={showTeam(l,t,doc,back)}
        val items=mutableListOf(Row(if(followed)"Unfollow team" else "Follow team and pin in Director"){
            d.follows.team(l,s,!followed)
            a.centerFavoritesChanged()
            teamPage()
        })
        items+=Row("Schedule and results"){
            loading(s.name,teamPage){
                val all=SportsDesk.schedule(l,s).ifEmpty{doc?.next.orEmpty()}
                val found=all.map{g->d.snapshot().firstOrNull{it.id==g.id && ScoreVerification.same(it,g)}?:g}
                page(s.name,if(found.isEmpty())"Schedule unavailable" else "Schedule and results • Pacific time",
                    found.map{g->scheduleRow(g,teamPage,GameCalendar.format(g.start,"MMM d")+"  •  ")},teamPage)
            }
        }
        d.snapshot().filter{it.league==l && listOf(it.first.name,it.second.name).contains(s.name)}.forEach{g->
            items+=scheduleRow(g,teamPage)
        }
        val standing=doc?.standing.orEmpty()
        val record=s.record.ifBlank{t.record}
        val next=doc?.next?.firstOrNull()?.let{caption(it)}.orEmpty()
        if(s.teamId.isNotBlank()){
            items+=Row("Team news"){
                loading(s.name,teamPage){newsList(s.name,SportsDesk.news(l,s),teamPage)}
            }
            items+=Row("Roster and reported injuries"){
                loading(s.name,teamPage){roster(s.name,SportsDesk.roster(l,s),false,teamPage)}
            }
            items+=Row("Clubhouse"){
                val records=doc?.records.orEmpty().ifEmpty{listOf(record)}
                val text=(listOf(l,standing)+records+listOf(next)).filter{it.isNotBlank()}.joinToString("\n\n")
                reader(s.name,"Clubhouse",text,teamPage)
            }
            items+=Row("Statistics"){
                loading(s.name,teamPage){
                    val numbers=doc?.totals.orEmpty().joinToString("\n")
                    val stats=(listOf(numbers)+SportsDesk.statistics(l,s)).filter{it.isNotBlank()}.joinToString("\n\n")
                    reader(s.name,"Statistics • ESPN",stats.ifBlank{"Team statistics are unavailable."},teamPage)
                }
            }
            items+=Row("Injuries"){
                loading(s.name,teamPage){roster(s.name,SportsDesk.roster(l,s),true,teamPage)}
            }
        }
        items+=Row("Sports Highlights"){a.directorHighlights(TeamHighlights(l,s.name,s.short),teamPage)}
        val details=listOf(l,record,standing,next).filter{it.isNotBlank()}
        page(s.name,details.joinToString("  •  "),items,back)
    }
    internal fun roster(team:String,players:List<SportsDesk.Person>,injuriesOnly:Boolean,back:()->Unit){
        val shown=players.filter{!injuriesOnly || it.injuries.isNotEmpty()}
        val caption=when{
            players.isEmpty()->"Roster unavailable"
            shown.isEmpty()->"No injury notes were supplied for this roster."
            injuriesOnly->"Reported injuries • ESPN"
            else->"Roster • injury notes appear only where supplied"
        }
        page(team,caption,shown.map{p->
            val label=listOf(p.position,p.name,p.injuries.joinToString(" • ")).filter{it.isNotBlank()}.joinToString("  ")
            Row(label){
                reader(p.name,team,listOf(p.position,p.injuries.joinToString("\n\n")).filter{it.isNotBlank()}
                    .joinToString("\n\n").ifBlank{"No additional player details were supplied."}){
                    roster(team,players,injuriesOnly,back)
                }
            }
        },back)
    }
    internal fun newsList(team:String,stories:List<SportsDesk.Headline>,back:()->Unit){
        val news={newsList(team,stories,back)}
        page(team,if(stories.isEmpty())"No tagged team stories in the current league feed" else "Recent stories • ESPN",
            stories.map{story->Row(GameCalendar.format(story.at,"MMM d")+"  •  "+story.title){
                loading("Team news",news){
                    val body=SportsDesk.story(story)
                    val date=GameCalendar.format(story.at,"MMM d • h:mm a z")
                    val credit=listOf("ESPN",story.credit,date).filter{it.isNotBlank()}.joinToString("  •  ")
                    val text=when{
                        body.isNotBlank() && body!=story.summary->body
                        story.summary.isNotBlank()->"Summary\n\n"+story.summary
                        else->"Only the headline is available for this story."
                    }
                    reader("Team news",credit,story.title+"\n\n"+text,news)
                }
            }},back)
    }
    private fun reader(title:String,credit:String,body:String,back:()->Unit){
        dialog?.dismiss()
        val heading=a.box().apply{
            background=CommandFinish.panel(resources.displayMetrics.density)
            addView(PremiumMenu.heading(a,title))
            addView(a.label(credit,14f).apply{setPadding(a.dp(16),0,a.dp(12),a.dp(10))})
        }
        val scroll=ScrollView(a).apply{
            setBackgroundColor(Signature.black)
            isFocusable=true
            foreground=liveFocus()
            addView(a.label(body,16f).apply{
                setPadding(a.dp(16),a.dp(12),a.dp(16),a.dp(18))
                setLineSpacing(a.dp(3).toFloat(),1f)
                linksClickable=false
                autoLinkMask=0
            },-1,-2)
        }
        val view=AlertDialog.Builder(a).setCustomTitle(heading).setView(scroll)
            .setNegativeButton("Back"){_,_->back()}.setOnCancelListener{back()}.create()
        dialog=view
        view.setOnDismissListener{if(dialog===view){dialog=null;job?.cancel();job=null}}
        view.show();CommandFinish.dialog(view)
        scroll.requestFocus()
    }
}
