package com.niteowltv.player

import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import java.util.Calendar

private fun EliteFightNight.controls(items:List<View>,key:String="night-filters")=with(ui){
    if(narrow){
        val grid=a.box()
        for((i,group) in items.chunked(if(items.size==3)3 else 2).withIndex()){
            grid.slot(a.box(false).apply{
                for((j,item) in group.withIndex())slot(item,1f,if(j==0)0 else 5)
            },1f,if(i==0)0 else 5)
        }
        block(grid,grid.childCount*49)
        return@with
    }
    val content=a.box(false)
    for((i,v) in items.withIndex()){
        if(items.size>=6)content.addView(v,LinearLayout.LayoutParams(px(141),-1).apply{marginStart=if(i==0)0 else px(6)})
        else content.slot(v,1f,if(i==0)0 else 6)
    }
    block(if(items.size<6)content else HorizontalScrollView(a).apply{
        isFocusable=false;tag=key;isHorizontalScrollBarEnabled=false;addView(content,-2,-1)
    },if(phone)45 else 36)
}
private fun EliteFightNight.listEvents(rows:List<Fight>,fallback:String="No confirmed events match these filters"){
    if(rows.isEmpty())block(panels.note(if(loading)"Checking published fight cards…" else fallback),48)
    for(f in rows)block(panels.eventRow(f),if(ui.phone)62 else 51,4)
}
private fun EliteFightNight.button(key:String,t:String,fn:()->Unit)=panels.button(key,t,fn)
private fun EliteFightNight.heading(t:String)=block(panels.heading(t),28)
private fun EliteFightNight.browse(title:String,values:List<String>,select:(String)->Unit){
    a.choices(title,values){select(values[it]);render()}
}
private fun EliteFightNight.filterPromo()=button("choose-promotion",page.promotion.ifEmpty{"All Promotions"}+"   ⌄"){
    browse("Fight promotion",listOf("All Promotions")+NightRules.promotions){page.promotion=if(it=="All Promotions")"" else it}
}
private fun EliteFightNight.matches(f:Fight)= (page.promotion.isEmpty() || f.promotion==page.promotion) &&
    (!page.mine || follows.follows(f)) && (page.sport.isEmpty() || f.nightSport()==page.sport)
internal fun EliteFightNight.category(){
    val sport=when(page.page){NightPage.BOX->"Boxing";NightPage.MMA->"MMA";else->""}
    page.sport=sport
    controls(listOf(button("open-fighters","Favorite Fighters"){picker(false,sport)},
        button("open-promos","Fight Promotions"){picker(true,"")},filterPromo(),
        button("only-my",if(page.mine)"✓  My Fighters" else "My Fighters"){page.mine=!page.mine;render()},
        button("to-calendar","Fight Schedule"){destination(3)}))
    fun accept(f:Fight)=matches(f) && (sport.isNotBlank() || f.payPerView)
    val rows=follows.rank(feed.schedule.filter(::accept))
    val recent=feed.results.filter(::accept)
    heading(if(sport.isBlank())"CONFIRMED PAY-PER-VIEW" else "LIVE & UPCOMING   /   "+sport.uppercase())
    listEvents(rows)
    if(recent.isNotEmpty())block(panels.results(recent),120)
    val news=feed.stories.filter{if(sport.isBlank())FightData.confirmedPpv(it.item.title+" "+it.item.summary) else it.sport==sport}
    if(news.isNotEmpty())block(panels.news(news),120)
}
private fun EliteFightNight.alert(key:String)=button("alert-$key",if(NetworkPolicy.active(a.pref,key))"Alerts allowed" else "Alerts muted"){
    val current=NetworkPolicy.selected(a.pref)
    val next=if(key in current)current-key else current+key
    a.pref.edit().putStringSet(NetworkPolicy.subscriptions,next)
        .putStringSet(NetworkPolicy.disabled,NetworkPolicy.blocked(a.pref)-key).apply()
    render()
}
private fun EliteFightNight.favorite(p:NightPerson)=button("follow-"+NightRules.key(p.side),if(follows.follows(p.side))"★  Following" else "☆  Follow"){
    follows.toggle(p);render()
}
private fun EliteFightNight.directoryPeople():List<NightPerson>{
    val people=(feed.schedule+feed.results).flatMap{f->f.card.flatMap{it.people}.map{NightPerson(it,f.nightSport(),f.promotion)}}
    return (people+follows.people.values).filter{
        it.side.name.isNotBlank() && (page.sport.isEmpty()||it.sport==page.sport) &&
            (page.promotion.isEmpty()||it.promotion==page.promotion) && (!page.mine||follows.follows(it.side)) &&
            FightArtworkPolicy.name(it.side.name).contains(FightArtworkPolicy.name(page.query))
    }.distinctBy{NightRules.key(it.side)}.sortedBy{it.side.name}
}
internal fun EliteFightNight.directory()=with(ui){
    val promos=page.page==NightPage.PROMOS
    val choices=mutableListOf<View>()
    if(!promos){
        choices+=button("choose-sport",page.sport.ifEmpty{"Combat Sports"}+"   ⌄"){
            browse("Combat sport",listOf("All combat sports")+NightRules.sports){page.sport=if(it=="All combat sports")"" else it;page.promotion=""}
        }
        choices+=filterPromo()
    }
    val label=if(promos)"Search Promotions" else "Search Fighters"
    choices+=button("night-search",page.query.ifEmpty{label}){a.ask(label,page.query){page.query=it.trim();render()}}
    choices+=button("night-mine",(if(page.mine)"✓  " else "")+if(promos)"My Promotions" else "My Fighters"){page.mine=!page.mine;render()}
    choices+=button("clear-search","Reset Filters"){page.query="";page.sport="";page.promotion="";page.mine=false;render()}
    controls(choices)
    if(promos){
        val options=NightRules.promotions.filter{it.contains(page.query,true) && (!page.mine || it in follows.promotions)}
        heading("COMBAT SPORTS   /   "+options.size+" PROMOTIONS")
        for(p in options){
            block(a.box(false).apply{
                slot(button("promo-$p",(if(p in follows.promotions)"★   " else "☆   ")+p){follows.toggle(p);render()},2.4f)
                slot(alert("promotion:"+p),1f,7)
            },45,5)
        }
        if(options.isEmpty())block(panels.note("No matching promotions"),52)
    }else{
        val people=directoryPeople()
        heading("FIGHTERS   /   "+people.size+" MATCHES")
        for(p in people.take(page.limit)){
            block(a.box(false).apply{
                val s=p.side
                slot(DiscoveryFrame(ui,9).apply{
                    tag="person-"+NightRules.key(s)
                    addView(a.box(false).apply{
                        addView(panels.portrait(s,p.sport=="Boxing"),px(if(narrow)49 else 73),-1)
                        slot(a.box().apply{slot(line(s.name,15f,true,false,left).fit());slot(line(p.promotion,12f,false,false,left,silver).fit())})
                    },-1,-1)
                    action(this,s.name,9){profile(p)}
                },if(narrow)2f else 4f)
                slot(favorite(p),1f,6)
                if(!narrow)slot(alert(NetworkPolicy.fighter(s)),1f,6)
            },if(phone)55 else 45,5)
        }
        if(people.size>page.limit)block(button("night-more","More Fighters"){page.limit+=24;render()},48)
        if(people.isEmpty())block(panels.note("No matching fighters in published cards or saved favorites"),52)
    }
}

internal fun EliteFightNight.calendar()=with(ui){
    fun move(step:Int){
        if(step==0){month.timeInMillis=data.now();month.set(Calendar.DAY_OF_MONTH,1)}
        else month.add(Calendar.MONTH,step)
        day=0;render()
    }
    val stamp=month.timeInMillis
    val prefix=GameCalendar.format(stamp,"yyyyMM")
    val rows=feed.schedule.filter{GameCalendar.format(it.start,"yyyyMM")==prefix &&
        (!myFighters||follows.follows(it)) && (!myPromotions||it.promotion in follows.promotions)}.sortedBy{it.start}
    val counts=rows.groupingBy{GameCalendar.format(it.start,"d").toInt()}.eachCount()
    block(a.box(false).apply{
        slot(button("prev-month","‹   Previous"){move(-1)})
        slot(chrome(GameCalendar.format(stamp,"MMMM yyyy").uppercase(),21f),1.7f)
        slot(button("next-month","Next   ›"){move(1)})
    },if(phone)43 else 32)
    fun save(){follows.dayFilter(myFighters,myPromotions);day=0;render()}
    controls(listOf(button("current-month","Current Month"){move(0)},
        button("all-month","Entire Month  ·  "+rows.size){day=0;render()},
        button("calendar-fighters",(if(myFighters)"✓  " else "")+"My Fighters"){myFighters=!myFighters;save()},
        button("calendar-promos",(if(myPromotions)"✓  " else "")+"My Promotions"){myPromotions=!myPromotions;save()}))
    val grid=a.box()
    grid.addView(a.box(false).apply{
        for(name in listOf("SUN","MON","TUE","WED","THU","FRI","SAT"))slot(line(name,11.5f,true,false,color=silver))
    },-1,px(21))
    val first=month.get(Calendar.DAY_OF_WEEK)-1
    val last=month.getActualMaximum(Calendar.DAY_OF_MONTH)
    val weeks=(first+last+6)/7
    for(w in 0 until weeks){
        val row=a.box(false)
        for(j in 0..6){
            val n=w*7+j+1-first
            val num=counts[n]
            val v=if(n !in 1..last)View(a) else button("date-"+n,n.toString()){day=n;render()}.apply{
                this.text=if(num==null)n.toString() else n.toString()+"  •  "+num
                contentDescription=GameCalendar.format(stamp,"MMMM")+" "+n+", "+(num?:0)+" events"
                if(num==null){background=null;setTextColor(silver)}
            }
            with(ui){row.slot(v,1f,if(j>0)3 else 0)}
        }
        grid.slot(row,1f,2)
    }
    val matches=if(day==0)rows else rows.filter{GameCalendar.format(it.start,"d")==day.toString()}
    val list=a.box()
    list.addView(panels.heading((if(day==0)"ENTIRE MONTH" else GameCalendar.format(stamp,"MMM").uppercase()+" "+day)+"    /    "+matches.size+" EVENTS"),-1,px(27))
    if(matches.isEmpty())list.addView(panels.note("No confirmed events for this selection"),-1,px(46))
    for(f in matches)list.addView(panels.eventRow(f),LinearLayout.LayoutParams(-1,px(56)).apply{topMargin=px(5)})
    if(narrow){block(grid,26+weeks*45);block(list,28+maxOf(matches.size,1)*61)}
    else block(a.box(false).apply{
        addView(grid,LinearLayout.LayoutParams(0,px(260),.96f))
        slot(list,1.04f,12)
    },maxOf(265,31+matches.size*61),10)
}

private fun EliteFightNight.remind(f:Fight){
    val offsets=FightReminders.offsets.filter{FightReminders.target(f.start,it)>data.now() && f.state=="UPCOMING" && !f.dateOnly}
    val saved=FightReminders.prefs(a).contains(f.id)
    if(!saved && offsets.isEmpty()){a.message("A confirmed future start time is required");return}
    val labels=offsets.map{when(it){1440->"24 hours before";60->"One hour before";15->"15 minutes before";else->"When event begins"}}
    a.choices("Event reminder",labels+if(saved)listOf("Remove reminder") else emptyList()){i->
        if(i==offsets.size)FightReminders.remove(a,f.id) else {
            if(android.os.Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),967)
            FightReminders.put(a,f,offsets[i]);a.message("Reminder saved for "+NightRules.whenText(f))
        }
        render()
    }
}
private fun EliteFightNight.related(people:List<Side>,f:Fight?=null){
    val videos=feed.videos.filter{clip->if(f==null)people.any{NightRules.mentions(clip.title,it)} else f.card.any{NightRules.matches(clip,it,f,data.now())}}
    if(videos.isNotEmpty()){
        heading("OFFICIAL HIGHLIGHTS")
        for(clip in videos)block(button("clip-"+clip.id,"▶   "+clip.title){play(clip)},43)
    }
    val news=feed.stories.filter{story->
        val text=story.item.title+" "+story.item.summary
        people.any{NightRules.mentions(text,it)} || f!=null && (text.contains(f.title,true) ||
            f.title.startsWith("UFC ") && f.title.substringBefore(':').matches(Regex("UFC [0-9]+")) && text.contains(f.title.substringBefore(':'),true))
    }
    if(news.isNotEmpty())block(panels.news(news),123)
}
internal fun EliteFightNight.coverage(f:Fight,sources:List<Broadcast>)=with(ui){
    val details=DiscoveryFrame(ui,12).apply{
        addView(a.box().apply{
            setPadding(px(12),px(6),px(12),px(6))
            slot(chrome(f.title.uppercase(),18f))
            slot(line(NightRules.whenText(f),15f,true).fit())
            if(f.venue.isNotBlank())slot(line(f.venue,14f,color=silver).fit())
            val network=listOf(f.promotion,if(f.payPerView)"PPV" else "",f.broadcaster).filter{it.isNotBlank()}.joinToString("  ·  ")
            slot(line(network,14f,true).fit())
            val left=NightRules.countdown(f,data.now())
            slot(chrome(left?:if(f.dateOnly)"START TIME TBA" else f.state,20f).also{if(left!=null)countdown(it)},1.25f)
        },-1,-1)
    }
    if(narrow){block(panels.hero(f,false),160);block(details,135)}
    else block(a.box(false).apply{slot(panels.hero(f,false),56f);slot(details,44f,9)},if(phone)157 else 142)
    val actions=mutableListOf<View>()
    val saved=FightReminders.prefs(a).contains(f.id)
    if(saved || NightRules.countdown(f,data.now())!=null)actions+=button("remind",if(saved)"Reminder Set" else "Remind Me"){remind(f)}
    if(GuardianPro.verified(f,data.now()).state=="UPCOMING")actions+=button("early-broadcasts","Broadcasts"){a.earlyBroadcasts(f)}
    else if(sources.isNotEmpty() && NightRules.eligible(f,data.now()))actions+=button("watch-live","Watch Live"){watch(f,sources)}
    if(f.promotion in NightRules.promotions)actions+=button("follow-promotion",(if(f.promotion in follows.promotions)"★  Following " else "☆  Follow ")+f.promotion){follows.toggle(f.promotion);render()}
    actions+=button("event-alerts","Fight Alerts"){a.openSportsCenter(0);a.nightAlerts()}
    controls(actions,"night-actions")
    heading("FIGHT CARD    /    "+f.card.size+" PUBLISHED BOUTS")
    if(f.card.isEmpty())block(panels.note("No confirmed bout list available"),50)
    for(b in f.card){
        val label=listOf(b.section,b.weight).filter{it.isNotBlank()}.joinToString("  ·  ")
        val row=a.box(false)
        for((index,s) in b.people.withIndex()){
            val p=NightPerson(s,f.nightSport(),f.promotion)
            if(index==1)row.addView(chrome("VS",15f),px(30),-1)
            val name=(if(follows.follows(s))"★  " else "")+s.name
            row.slot(DiscoveryFrame(ui,9).apply{
                tag="bout-"+b.id+"-"+index
                addView(a.box(false).apply{
                    if(index==0)addView(panels.portrait(s,f.nightSport()=="Boxing",index==1),px(if(narrow)48 else 70),-1)
                    slot(a.box().apply{
                        slot(line(name,16f,true).fit(10f),1.25f)
                        slot(line(if(!narrow)listOf(s.record,label).filter{it.isNotEmpty()}.joinToString("   |   ") else s.record.ifBlank{b.section},12f,color=silver).fit())
                    })
                    if(index==1)addView(panels.portrait(s,f.nightSport()=="Boxing",index==1),px(if(narrow)48 else 70),-1)
                },-1,-1)
                action(this,s.name+"   •   Fighter Profile",9){profile(p)}
            })
        }
        if(narrow)block(panels.note(label),22,3)
        block(row,if(phone)55 else 47,4)
        if(b.state=="FINAL" && b.result.isNotEmpty())block(panels.note(b.result),24,1)
    }
    related(f.card.flatMap{it.people},f)
}

internal fun EliteFightNight.fighter(p:NightPerson,stats:NightProfile?)=with(ui){
    val side=p.side
    val summary=stats?.stats.orEmpty().ifEmpty{listOf("Sport" to p.sport,"Promotion" to p.promotion,"Record" to side.record).filter{it.second.isNotBlank()}}
    val head=DiscoveryFrame(ui,13).apply{
        addView(DiscoveryPhoto(ui,3),-1,-1)
        addView(a.box(false).apply{
            slot(panels.image(side=side,cover=true,boxing=p.sport=="Boxing"),if(narrow)42f else 29f)
            slot(a.box().apply{
                setBackgroundColor(0xb4050505.toInt());setPadding(px(10),px(8),px(10),px(8))
                slot(line(p.promotion+"   /   "+p.sport.uppercase(),14f,true,true,color=silver))
                slot(chrome(side.name.uppercase(),31f),2f)
                val record=summary.firstOrNull{it.first=="W-L-D"}?.second?:side.record
                if(record.isNotBlank())slot(line("RECORD     "+record,17f,true))
                slot(line(if(follows.follows(side))"★   My Fighters" else "Fighter Profile",13f,color=silver))
            },if(narrow)58f else 71f)
        },-1,-1)
    }
    val grid=a.box()
    for(group in summary.take(9).chunked(3)){
        val row=a.box(false)
        for((n,pair) in group.withIndex()){
            row.slot(DiscoveryFrame(ui,8).apply{
                addView(a.box().apply{
                    setPadding(px(3),px(4),px(3),px(4))
                    slot(line(pair.first.uppercase(),11f,true,true,color=silver).fit())
                    slot(line(pair.second,16f,true).fit(),1.35f)
                },-1,-1)
            },1f,if(n==0)0 else 5)
        }
        grid.slot(row,1f,if(grid.childCount==0)0 else 5)
    }
    if(narrow){block(head,154);block(grid,grid.childCount*57)}
    else block(a.box(false).apply{slot(head,54f);slot(grid,46f,9)},160)
    controls(listOf(favorite(p),alert(NetworkPolicy.fighter(side)),button("profile-fighters","My Fighters"){picker(false,"");page.mine=true;render()}))
    val upcoming=feed.schedule.filter{it.has(side)}
    heading("UPCOMING FIGHTS")
    listEvents(upcoming,"No upcoming fight confirmed")
    heading("RECENT FIGHTS")
    val recent=(stats?.history.orEmpty()+feed.results.filter{it.has(side)}).distinctBy{it.id}.sortedByDescending{it.start}.take(5)
    if(recent.isEmpty())block(panels.note("No verified results available"),40)
    for(f in recent){
        val b=f.card.firstOrNull{it.people.any{s->NightRules.same(s,side)}}?:continue
        val opponent=b.people.firstOrNull{!NightRules.same(it,side)}?.name.orEmpty()
        val title=GameCalendar.format(f.start,"MMM d, yyyy")+"   •   "+f.title
        block(DiscoveryFrame(ui,9).apply{
            tag="history-"+f.id
            addView(a.box().apply{
                slot(line("vs  "+opponent+"      "+b.result,14f,true).fit())
                slot(line(title,12f,color=silver).fit())
            },-1,-1)
            action(this,title,9){event(f)}
        },48,4)
    }
    related(listOf(side))
}
internal fun EliteFightNight.story(story:NightStory)=with(ui){
    val h=story.item
    val title=line(h.title,21f,true,false,left).apply{maxLines=3}
    block(title,if(narrow)90 else 58)
    block(panels.note(listOf("ESPN",h.credit,GameCalendar.format(h.at,"MMM d, yyyy   h:mm a z")).filter{it.isNotEmpty()}.distinct().joinToString("   •   ")),26)
    if(h.picture.isNotBlank())block(panels.image(h.picture),if(narrow)180 else 205)
    val text=line(h.text.ifBlank{h.summary},16f,false,false,left).apply{
        maxLines=Int.MAX_VALUE;setPadding(px(9),px(6),px(9),px(8));setLineSpacing(0f,1.18f)
    }
    blockWrap(text)
    if(h.text.isBlank() && h.source!=null)work?.launch{
        val extra=SportsDesk.story(h)
        if(extra.isNotBlank() && page.story==story)text.text=extra
    }
}
