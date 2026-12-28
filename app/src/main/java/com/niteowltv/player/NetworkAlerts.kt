package com.niteowltv.player

import android.view.*
import android.widget.*
import com.niteowltv.player.NetworkPolicy as P
import com.niteowltv.player.DirectorPreferences as D

/** Edit only changed values. A cancel or Back must not rewrite the shared Director preferences. */
internal class NetworkAlerts(host:NetworkScreen):NetworkPage(host,3,"SPORTS ALERTS","PERSONALIZED SPORTS NOTIFICATIONS"){
    private val tabs=listOf("General","League Alerts","My Teams","Fight Alerts","Notification Types","Advanced")
    private val settings=a.pref
    private val edits=mutableMapOf<String,Any>()
    private var current=0
    private var history=false
    private val currentTab get()=tabs[current]
    private fun flag(k:String)=edits[k] as? Boolean?:settings.getBoolean(k,false)
    private fun number(k:String,default:Int)=edits[k] as? Int?:settings.getInt(k,default)
    private fun text(k:String,default:String)=edits[k] as? String?:settings.getString(k,default).orEmpty()
    @Suppress("UNCHECKED_CAST")
    private fun values(k:String)=edits[k] as? Set<String>?:settings.getStringSet(k,emptySet()).orEmpty()
    private fun change(k:String,value:Any){edits[k]=value;redraw()}
    private fun flip(k:String,value:String){
        val old=values(k);change(k,if(value in old)old-value else old+value)
    }
    @Suppress("UNCHECKED_CAST")
    private fun save(){
        val writer=settings.edit()
        edits.forEach{(k,v)->when(v){
            is Boolean->writer.putBoolean(k,v)
            is String->writer.putString(k,v)
            is Int->writer.putInt(k,v)
            is Set<*>->writer.putStringSet(k,v as Set<String>)
            else->error("Unknown preference format")
        }}
        writer.apply();edits.clear();a.director.preferences.refresh()
        a.message("Sports alert preferences saved")
        redraw()
    }
    private var expanded=""
    private var query=""
    private var limit=12
    private var latest=emptyList<String>()
    private var list:androidx.recyclerview.widget.RecyclerView?=null
    private val groups=listOf("Promotions","Events")
    private fun clearGroup(){expanded="";query="";limit=12}
    override fun update(){
        if(current!=2 && current!=3)return
        val next=if(current==2)teamClubs(host.follows,host.rows).map{it.key}
            else fights().map{it.id+"|"+it.promotion+"|"+it.start+"|"+it.state}
        if(next!=latest){latest=next;redraw()}
    }
    private fun collapse(){
        val old=expanded
        clearGroup()
        redraw("alert-group-"+old)
    }
    override fun back():Boolean{
        if(expanded.isNotEmpty()){collapse();return true}
        if(history)history=false else if(current!=0)current=0 else return false
        redraw();return true
    }
    private fun navigation():View{
        val names=listOf("Notifications","MultiView Pro","Favorite star","Sports","Menu","Settings")
        val list=tabs.mapIndexed{i,t->
            row().apply{
                fixed(Signature.icon(a,names[i]),25,9);part(label(t,15f,true,start),1f,10)
                tap("alert-tab-"+i,t){clearGroup();current=i;history=false;redraw()}
            }
        }
        val out=if(phone)bar("alert-tabs",list,185) else col().apply{
            list.forEachIndexed{i,v->if(i>0)fixed(View(a).apply{setBackgroundColor(0x509e8562)},1);part(v)}
        }
        out.background=glass(14)
        return out
    }
    private fun toggle(on:Boolean):View=FrameLayout(a).apply{
        addView(FrameLayout(a).apply{
            background=Signature.shape(if(on)HomeGold.edge else 0xff494848.toInt(),radius=px(4).toFloat())
            addView(View(a).apply{background=Signature.shape(white,radius=px(4).toFloat())},
                FrameLayout.LayoutParams(px(15),px(15),Gravity.CENTER_VERTICAL or if(on)Gravity.END else Gravity.START).apply{marginStart=px(3);marginEnd=px(3)})
        },FrameLayout.LayoutParams(px(40),px(21),Gravity.CENTER))
    }
    private fun option(name:String,hint:String,widget:View,wide:Boolean=false,icon:View?=null)=row().apply{
        setPadding(px(9),px(1),px(9),px(1))
        if(icon!=null)fixed(icon,37)
        part(col().apply{
            part(label(name,14.4f,true,start),1.22f)
            if(hint!="")part(label(hint,11.7f,false,start,silver))
        },1f,if(icon!=null)6 else 0)
        fixed(widget,if(wide)if(thin)141 else 153 else 49,5)
    }
    private fun check(t:String,k:String,value:String,hint:String="",icon:View?=null,positive:Boolean=false):View{
        val on=(value in values(k))==positive
        return option(t,hint,toggle(on),icon=icon).tap("setting-"+value,t+if(on)" enabled" else " disabled"){flip(k,value)}
    }
    private fun pick(t:String,k:String,values:Map<String,String>,hint:String=""):View{
        val v=text(k,values.keys.first())
        val selected=values[v]?:values.values.first()
        val options=values.values.toList()
        return option(t,hint,picker(selected,k,options,selected){s->change(k,values.keys.elementAt(options.indexOf(s)))},true)
    }
    private fun numeric(t:String,k:String,options:List<Int>,default:Int,fmt:(Int)->String):View{
        val names=options.map(fmt);val selected=fmt(number(k,default))
        return option(t,"",picker(selected,k,names,selected){s->change(k,options[names.indexOf(s)])},true)
    }
    private fun general()=listOf(
        option("Sports Alerts","Enable or disable sports notifications",toggle(flag(P.enabled))).tap("master","Sports Alerts "+flag(P.enabled)){change(P.enabled,!flag(P.enabled))},
        pick("Score Update Mode",D.MODE,linkedMapOf("FOLLOWED" to "Followed Teams Only","LEAGUES" to "Favorite Leagues Only","ALL" to "All Games","OFF" to "Disabled"),"Live scores and game updates"),
        pick("Delivery Preference",P.delivery,mapOf("Both" to "Playback & history","History only" to "History only"),"Director notifications"),
        option("Notification History","Recent activity from your sports",label("›",24f)).tap("open-history","Notification History"){history=true;redraw()}
    )
    private fun leagues()=Scoreboards.feeds.keys.filter{D.sport(it) !in P.combat && Scoreboards.sport(it)!="Combat sports"}
    private fun advanced():List<View>{
        val seconds={n:Int->if(n==0)"Standard" else n.toString()+" seconds"}
        val hour={n:Int->n.toString().padStart(2,'0')+":00"}
        return listOf(
            numeric("Frequency · minimum gap",P.interval,listOf(0,15,30,60,120),0,seconds),
            numeric("League cooldown",P.cooldown,listOf(0,30,60,120,300),0,seconds),
            numeric("First game reminder choice",P.lead,listOf(-1)+FightReminders.offsets,-1){when(it){-1->"Standard";0->"At start";else->it.toString()+" minutes"}},
            numeric("Playback duration",P.delay,listOf(5,8,10,12,15,20),10,seconds),
            option("Quiet hours","Device local time",toggle(flag(P.quiet))).tap("quiet","Quiet hours"){change(P.quiet,!flag(P.quiet))},
            numeric("Quiet from",P.begin,(0..23).toList(),22,hour),
            numeric("Resume at",P.end,(0..23).toList(),7,hour),
            option("Silent game reminders","Subject to Android notification settings",toggle(flag(P.silent))).tap("silent","Silent game reminders"){change(P.silent,!flag(P.silent))},
            label("Duplicate suppression is always on",13f,false,start,silver)
        )
    }
    private fun fights()=(host.rows+host.center.networkFights()).mapNotNull{it.combat}.distinctBy{it.id}
    private fun setSubscription(key:String,on:Boolean){
        val active=values(P.subscriptions)
        edits[P.subscriptions]=if(on)active+key else active-key
        val off=values(P.disabled)
        // Retain explicit opt-outs. A positive choice can remove a superseded sport-wide block.
        if(on){
            val l=key.substringAfter(':').substringBefore('|')
            val reset=off-key-("sport:"+Scoreboards.sport(l))
            edits[P.disabled]=if(key.startsWith("team:"))reset-("league:"+l) else reset
            edits[D.SPORTS]=values(D.SPORTS)-D.sport(l)
        }else if(key.startsWith("league:") || key.startsWith("team:")){
            edits[P.disabled]=off+key
        }
    }
    private fun subscription(key:String,title:String,note:String,icon:View?):View{
        val target=FrameLayout(a)
        val v=option(title,note,target,icon=icon)
        fun paint(){
            val on=key in values(P.subscriptions)
            target.removeAllViews();target.addView(toggle(on),-1,-1)
            v.contentDescription=title+if(on)" enabled" else " disabled"
        }
        v.tap("setting-"+key,title){
            setSubscription(key,key !in values(P.subscriptions))
            paint()
            val league=key.substringAfter(':')
            body.findViewWithTag<TextView>("summary-state-"+league)?.let{it.text=summaryText(league,P.read(settings))}
        }
        paint()
        return v
    }
    private fun group(title:String,search:Boolean=false):View{
        val open=expanded==title
        return option(title,if(open)query else "",label(if(open)"⌃" else "⌄",19f)).tap("alert-group-"+title,title){
            if(open){collapse();return@tap}
            fun show(value:String){
                clearGroup();query=value.trim();expanded=title
                redraw("alert-group-"+title)
                list?.let{view->(view.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager)?.scrollToPositionWithOffset(0,0)}
            }
            if(search)a.ask(title,""){show(it)} else show("")
        }
    }
    private fun grouped():List<View>{
        val combatPage=current==3
        val names=if(combatPage)groups else listOf("Search Leagues")+leagues().map(Scoreboards::sport).distinct().sorted()
        if(expanded.isEmpty())return names.map{group(it,it.startsWith("Search"))}+
            if(combatPage)listOf(check("Fight reminders",P.disabled,"fight-reminders","For individually scheduled fights")) else emptyList()
        val items=mutableListOf<()->View>()
        if(!combatPage){
            val pins=host.follows.leagues
            leagues().filter{if(expanded=="Search Leagues")it.contains(query,true)||LeagueDirectory.label(it).contains(query,true)
                else Scoreboards.sport(it)==expanded}.sortedByDescending{it in pins}.forEach{l->
                items+={subscription("league:"+l,l,if(l in pins)"Favorite league" else Scoreboards.sport(l),leagueLogo(l))}
            }
        }else if(expanded=="Promotions"){
            (NightRules.promotions+fights().map{it.promotion}+values(P.subscriptions)
                .filter{it.startsWith("promotion:")}.map{it.substringAfter(':')})
                .filter{it.isNotBlank()}.distinct().sortedBy{if(it=="UFC")"" else it}.forEach{l->
                    items+={subscription("promotion:"+l,l,"Promotion",leagueLogo(l))}
                }
        }else if(expanded=="Events"){
            val now=host.now()
            fights().filter{it.id.isNotBlank() && it.title.isNotBlank() &&
                (it.state=="UPCOMING" && (it.start>now || it.dateOnly && ScheduleDates.key(it.start)==ScheduleDates.key(now)) ||
                    it.state.endsWith("LIVE") && GuardianPro.fresh(it.verifiedAt,now))}
                .sortedBy{it.start}.forEach{f->
                    val whenText=GameCalendar.format(f.start,if(f.dateOnly)"EEE, MMM d" else "EEE, MMM d   h:mm a z")
                    items+={subscription(P.event(f),f.title,f.promotion+"  ·  "+whenText,leagueLogo(f.promotion))}
                }
        }
        val out=mutableListOf(group(expanded))
        if(items.isEmpty())out+=label("No matching entries in the current schedule",12f)
        out+=items.take(limit).map{it()}
        if(items.size>limit)out+=control("Show more","alert-page"){limit+=12;redraw()}
        return out
    }
    private fun allOff(){
        android.app.AlertDialog.Builder(a).setTitle("Turn all alerts off?")
            .setMessage("Clears alert subscriptions and disables reminders. Your favorites stay unchanged. Choose Save Changes to apply.")
            .setNegativeButton("Cancel",null).setPositiveButton("Turn All Off"){_,_->
                edits[P.enabled]=false;edits[P.subscriptions]=emptySet<String>();edits[P.extras]=emptySet<String>()
                edits[P.disabled]=values(P.disabled)+setOf("fight-reminders","reminders")
                clearGroup();redraw("save-alerts")
            }.show()
    }
    private fun choices():List<View> = when(current){
        0->general()
        1,3->grouped()
        2->teamClubs(host.follows,host.rows).map{subscription("team:"+it.key,it.side.name,it.league,mark(it.side))}
        4->listOf(check("Game reminders",P.disabled,"reminders","Individually scheduled games"))+
            DirectorType.values().map{check(it.title,D.TYPES,it.name)}+
            P.extended.map{check(it,P.extras,it,when(it){
                "Major upsets"->"Only when identified in the final provider headline"
                "Team news","Injury updates"->"Inbox on followed-team refresh"
                "Upcoming fights","Fight results"->"Inbox on fight feed updates"
                else->"During live playback"
            },positive=true)}
        else->advanced()
    }
    private fun hero():View=row().apply{
        background=glass(12,true)
        clipToOutline=true
        fixed(media(R.drawable.sc_bell),if(thin)94 else 106)
        part(col().apply{
            part(metal(currentTab.uppercase(),25f),1.9f)
            part(label("MANAGE YOUR SPORTS ALERTS",11.2f,true,start,silver,true).apply{letterSpacing=.13f})
        },1f,9)
    }
    private fun form():View=col().apply{
        fixed(hero(),if(phone)73 else 62)
        val list=choices()
        val box=col().apply{background=glass(11);setPadding(px(5),px(3),px(5),px(3))}
        if(list.isEmpty())box.part(control("Choose teams in My Teams"){host.open(0)})
        else if(current==0)list.forEachIndexed{i,v->
            if(i>0)box.fixed(View(a).apply{setBackgroundColor(0x50998463)},1)
            box.part(v)
        }else{
            val view=scrollList("preferences-"+current+"-"+expanded,list.size,if(phone)57 else 43){i->
                list[i].also{(it.parent as? ViewGroup)?.removeView(it)}
            }
            this@NetworkAlerts.list=view
            for((i,v) in list.withIndex())if(v.isFocusable)v.setOnKeyListener{_,key,e->
                if(e.action!=KeyEvent.ACTION_DOWN)return@setOnKeyListener false
                when{
                    key==KeyEvent.KEYCODE_DPAD_LEFT && !phone->body.findViewWithTag<View>("alert-tab-"+current)?.requestFocus()==true
                    key==KeyEvent.KEYCODE_DPAD_RIGHT->body.findViewWithTag<View>("save-alerts")?.requestFocus()==true
                    key==KeyEvent.KEYCODE_DPAD_UP && i==1 && expanded.isNotEmpty()->{
                        view.scrollToPosition(0)
                        if(list.first().requestFocus()!=true)view.atFirstLayout{list.first().requestFocus()}
                        true
                    }
                    else->false
                }
            }
            box.part(view)
        }
        part(box,1f,7)
        fixed(row().apply{
            part(control("Save Changes","save-alerts"){save()})
            part(control("Cancel","cancel-alerts"){edits.clear();clearGroup();current=0;redraw()},1f,6)
            part(control("Turn All Off","alerts-off"){allOff()},1f,6)
        },if(phone)46 else 31,6)
    }
    private fun receipts(list:List<P.Receipt>):View=col().apply{
        background=glass(13,true);setPadding(px(9),px(4),px(9),px(5))
        fixed(row().apply{
            part(label(if(history)"NOTIFICATION HISTORY" else "RECENT ALERTS",16f,true,start,white,true))
            fixed(control(if(history)"Back" else "View All","all-history"){history=!history;redraw()},84)
        },if(phone)45 else 31)
        if(list.isEmpty())part(label("No alerts received yet",14f,false,Gravity.CENTER,silver))
        else part(scrollList("alert-log-"+history,list.size,if(phone)64 else 46){i->
            val r=list[i]
            row().apply{
                background=glass(6,true)
                val logo=if(r.logo.isBlank())leagueLogo(r.league) else mark(Side(r.league,r.league,r.logo))
                fixed(logo,41,4)
                part(col().apply{part(label(r.title,13.8f,true,start));part(label(r.text,11.6f,false,start,silver))},1f,6)
                val today=ScheduleDates.key(r.at)==ScheduleDates.key(host.now())
                fixed(label(GameCalendar.format(r.at,if(today)"h:mm a" else "MMM d"),11f,false,Gravity.CENTER,silver),52)
                readable("receipt-"+i)
            }
        },1f,4)
    }
    private fun summaryText(l:String,log:List<P.Receipt>):String{
        val key=if(l=="UFC")"promotion:UFC" else "league:"+l
        val on=flag(P.enabled) && key in values(P.subscriptions)
        return (if(on)"On" else "Off")+"  ·  "+log.count{it.league==l}+" recent"
    }
    private fun summary(log:List<P.Receipt>):View{
        val choices=listOf("NFL","NBA","MLB","NHL","UFC").map{l->
            col().apply{
                background=glass()
                setPadding(px(4),px(4),px(4),px(4))
                part(leagueLogo(l),1.7f)
                part(label(l+" Alerts",13.4f,true))
                part(label(summaryText(l,log),11.6f,false,Gravity.CENTER,silver).apply{tag="summary-state-"+l})
                tap("summary-"+l,l+" alerts"){
                    clearGroup();current=if(l=="UFC")3 else 1
                    val key=if(l=="UFC")"promotion:UFC" else "league:"+l
                    setSubscription(key,key !in values(P.subscriptions));redraw()
                }
            }
        }
        return bar("alert-summary",choices,133,8)
    }
    override fun content():View{
        val log=P.read(settings)
        if(history)return receipts(log)
        if(phone)return stacked(col().apply{
            fixed(navigation(),51);fixed(form(),418,7);fixed(summary(log),94,8);fixed(receipts(log),316,8)
        })
        return row().apply{
            fixed(navigation(),180)
            part(col().apply{
                part(row().apply{
                    part(form(),57f)
                    part(receipts(log),43f,9)
                })
                fixed(summary(log),78,9)
            },1f,12)
        }
    }
}
