package com.niteowltv.player

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.view.*
import android.widget.*
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** Reference coordinates describe native views, keeping dynamic content and focus separate from artwork. */
private class FightStage(val host:PlayerActivity):FrameLayout(host){
    private val slots=linkedMapOf<View,Pair<Rect,Rect>>()
    var large:View?=null
        set(value){field=value;slots.keys.forEach{it.visibility=if(value==null||it===value)View.VISIBLE else View.GONE};requestLayout()}
    fun put(v:View,wide:Rect,tall:Rect){slots[v]=wide to tall;addView(v)}
    private fun loc(v:View,w:Int,h:Int):Rect{
        if(v is SportsPanel)return SportsPanel.region(w,h)
        if(v===large)return Rect(0,0,w,h)
        val wide=w>=h;val (a,b)=slots.getValue(v);val r=if(wide)a else b
        val x=w/(if(wide)1536f else 820f);val y=h/(if(wide)864f else 1450f)
        return Rect((r.left*x).roundToInt(),(r.top*y).roundToInt(),(r.right*x).roundToInt(),(r.bottom*y).roundToInt())
    }
    override fun onMeasure(w:Int,h:Int){val x=MeasureSpec.getSize(w);val y=MeasureSpec.getSize(h);setMeasuredDimension(x,y)
        slots.keys.forEach{val r=loc(it,x,y);it.measure(MeasureSpec.makeMeasureSpec(r.width(),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(r.height(),MeasureSpec.EXACTLY))}}
    override fun onLayout(ch:Boolean,l:Int,t:Int,r:Int,b:Int){slots.keys.forEach{val p=loc(it,width,height);it.layout(p.left,p.top,p.right,p.bottom)}}
}
internal class FightScreen(private val a:PlayerActivity,private val nav:(String)->Unit){
    private val store=FightStore(a)
    private val cards=FightCards(a)
    private val posters=FightPosterStore(a,a.scope)
    private var extraKey=""
    private var extraBouts=emptyList<Bout>()
    private fun withPosterCard(f:Fight)=if(extraKey==f.id+"@"+f.start)f.copy(card=FightPosters.merge(f.card,extraBouts)) else f
    private fun supplement(f:Fight,rows:List<Bout>){
        if(current?.id!=f.id || current?.start!=f.start || a.stopped)return
        extraKey=f.id+"@"+f.start;extraBouts=rows
        val old=current?:return
        val merged=withPosterCard(old)
        if(merged.card!=old.card){events=events.map{if(it.id==f.id)merged else it};render();guideChanged()}
    }
    private var enrich:Job?=null
    private var enriched:Fight?=null
    private var sourceEvents=listOf<Fight>()
    private var statusJob:Job?=null;private var poll:Job?=null;private var timer:Job?=null
    private var events=listOf<Fight>();private var selected:String?=a.intent.getStringExtra("fight-id")
    private var homeTarget=selected
    private var manualSelection=selected!=null
    private var notificationWatch=a.intent.getBooleanExtra("fight-watch",false)
    private val current get()=events.firstOrNull{it.id==selected}
    private val filters=listOf("ALL EVENTS","LIVE","UPCOMING","REMINDER SET")
    private var filter=filters.first()
    private var lastTile:String?=null
    private lateinit var filterBar:LinearLayout
    private lateinit var poster:LinearLayout
    private var refreshButton:TextView?=null
    private lateinit var watch:TextView
    private var panel:SportsPanel?=null
    private var feeds=emptyList<Fight>()
    private var coverage=emptyMap<String,List<Broadcast>>()
    private var refreshCoverage:Job?=null
    private var lastMinute=-1L
    private var picker:AlertDialog?=null
    private var priorFrames=-1
    private var lastFrameAt=0L
    private fun filtered()=events.filter { when(filter){
        "LIVE"->it.state.endsWith("LIVE");"UPCOMING"->it.state=="UPCOMING"
        "REMINDER SET"->FightReminders.prefs(a).contains(it.id);else->true
    } }
    private fun featured(items:List<Fight>):Fight? = items.firstOrNull{it.state.endsWith("LIVE")}
        ?:items.firstOrNull{f->f.card.any{Regex("""(?i)\b(?:WBA|WBO|WBC|IBF|world)\b""").containsMatchIn(it.weight) && Regex("""(?i)title|champion|unification""").containsMatchIn(it.weight)}}
        ?:items.firstOrNull()
    private var viewing=false
    fun playingFight()=current?.takeIf{viewing}
    var expanded=false
        private set(value){field=value;CuratedRefresh.playbackChanged()}
    private lateinit var stage:FightStage
    private lateinit var left:LinearLayout;private lateinit var hero:LinearLayout;private lateinit var card:LinearLayout
    private lateinit var strip:LinearLayout;private lateinit var details:TextView;private lateinit var countdown:TextView
    private lateinit var cardScroll:ScrollView;private lateinit var leftScroll:ScrollView
    private lateinit var stripScroll:HorizontalScrollView
    private lateinit var preview:FrameLayout;private lateinit var overlay:TextView
    private lateinit var controls:LinearLayout
    private lateinit var badge:TextView
    private lateinit var player:PlayerView
    private var matched=listOf<Broadcast>()
    private var resumeStation:Station?=null
    
    private val changed=mutableSetOf<String>()
    private val purple=Signature.edge
    private fun label(s:String,size:Int=24,bold:Boolean=false)=a.liveText(s,size).apply{
        if(bold)setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));gravity=Gravity.CENTER_VERTICAL}
    private fun colorState(s:String)=when{ s.endsWith("LIVE")->Signature.live;s=="FINAL"->Color.LTGRAY;else->Color.WHITE}
    private fun styledRow(title:String,detail:String,icon:Int?,status:String="",click:()->Unit):LinearLayout{
        val row=a.box(false).apply{tag=title;contentDescription=listOf(title,detail,status).filter(String::isNotBlank).joinToString(", ")
            gravity=Gravity.CENTER_VERTICAL;isFocusable=true;isClickable=true;minimumHeight=(label("",26).textSize*1.65f).toInt().coerceAtLeast(a.dp(26))
            background=liveShape(Signature.surface,Signature.edge,1);foreground=liveFocus();setOnClickListener{click()}}
        if(icon!=null)row.addView(ImageView(a).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setImageResource(icon)},LinearLayout.LayoutParams(a.dp(28),a.dp(24)))
        row.addView(label(title,23,true),LinearLayout.LayoutParams(0,-2,1f))
        if(status.isNotEmpty())row.addView(label(status,16,true).apply{setTextColor(colorState(status))})
        if(detail.isNotEmpty())row.addView(label(detail,18))
        return row
    }
    private fun pane()=a.box().apply{background=liveShape(Signature.surface,purple,2);setPadding(a.dp(5),a.dp(3),a.dp(5),a.dp(3))}
    private fun button(s:String,fn:()->Unit)=label(s,23,true).apply{
        tag=s;contentDescription=s;gravity=Gravity.CENTER;isFocusable=true;isClickable=true;minHeight=a.dp(28)
        background=liveShape(Signature.raised,Signature.edge,1);foreground=liveFocus()
        setOnClickListener{fn()}}
    private fun at(v:View,x:Int,y:Int,r:Int,b:Int,px:Int,py:Int,pr:Int,pb:Int)=stage.put(v,Rect(x,y,r,b),Rect(px,py,pr,pb))
    private fun scroll(col:LinearLayout)=ScrollView(a).apply{isFillViewport=false;addView(col)}
    private fun panel(title:String):Pair<LinearLayout,LinearLayout>{val shell=pane();shell.addView(label(title,29,true))
        val list=a.box();cardScroll=scroll(list);shell.addView(cardScroll,a.weighted(true));return shell to list}
    private var elite:EliteFightNight?=null
    fun open(){
        run { val screen=EliteFightNight(a)
            elite=screen;a.setContentView(screen) }
        resume()
    }
    private fun build(){
        stage=FightStage(a).apply{setBackgroundColor(Color.BLACK)};a.setContentView(stage)
        val hdr=SkylineView(a,navHeight=73f,brandWidth=if(a.portrait)287f else 320f)
        at(hdr,0,0,1536,190,0,0,820,186)
        val clock=TextClock(a).apply{timeZone="America/Los_Angeles";format12Hour="h:mm a '(PT)'";format24Hour="HH:mm '(PT)'";gravity=Gravity.END or Gravity.CENTER_VERTICAL;setTextColor(Color.WHITE);setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,label("",32).textSize)}
        clock.skylineShadow();at(clock,1180,0,1512,57,565,0,811,50)
        val weather=HomeWeather.display(a.getSharedPreferences("home-dashboard",0),System.currentTimeMillis())
        val loc=weather.substringAfter("Las Vegas, NV","").trim().takeUnless{weather.contains("unavailable",true)}.orEmpty().replace("'","")
        val date=TextClock(a).apply{timeZone="America/Los_Angeles";format12Hour="EEE, MMM d ' | Las Vegas, NV $loc'";format24Hour=format12Hour;gravity=Gravity.END;setTextColor(Color.WHITE);setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,label("",17).textSize)}
        date.skylineShadow();at(date,1090,59,1512,102,510,55,812,112)
        val destinations=listOf("Home" to "home","Live TV" to "live","Sports" to "sports","MultiView" to "multi","Favorites" to "favorites","TV Guide" to "timeline","Search" to "search","Settings" to "settings")
        val edges=listOf(15 to 189,205 to 392,407 to 581,597 to 785,801 to 981,997 to 1175,1191 to 1352,1367 to 1525)
        destinations.forEachIndexed{i,(name,dest)->val (l,r)=edges[i];val hit=Button(a).apply{contentDescription=name;tag=name;background=SkylineButton(name,navigationTab=true);stateListAnimator=null;setOnClickListener{nav(dest)}}
            at(hit,l,119,r,179,l*820/1536,116,r*820/1536,185)}
        val side=pane();side.addView(label(if(viewing)"FIGHT NIGHT & PPV" else "★  SPORTS CATEGORIES",27,true))
        left=a.box();leftScroll=scroll(left);side.addView(leftScroll,a.weighted(true))
        if(viewing)at(side,13,207,345,830,6,198,264,1080)
        else{
            val names=HighlightCatalog.sidebar(a.fightCategories())
            val saved=panel?.save()
            panel=SportsPanel(a,a.logoLoader,{names},a::fightCount,{FIGHT},::chooseCategory).also{
                at(it,8,198,385,843,0,203,353,769)
                it.restore(saved?.first?:names.indexOf(FIGHT),saved?.second?:a.intent.getIntExtra("sports-offset",a.dp(80)))
            }
        }
        val (right,list)=panel("FIGHT CARD");card=list
        if(viewing){
            at(right,1208,210,1527,716,272,670,813,1190)
            preview=FrameLayout(a).apply{background=liveShape(Color.BLACK,purple);setPadding(3,3,3,3)}
            player=PlayerView(a).apply{useController=false;isFocusable=true;foreground=liveFocus();contentDescription="Event video, open fullscreen";setOnClickListener{if(expanded){a.playbackMenu()} else fullscreen(true)}}
            a.screen=player;preview.addView(player,-1,-1)
            poster=pane();preview.addView(poster,-1,-1)
            controls=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL;setBackgroundColor(0x88000000.toInt())}
            badge=label("",20,true);controls.addView(badge,LinearLayout.LayoutParams(0,-2,1f))
            controls.addView(button("Audio"){a.player?.let{it.volume=if(it.volume==0f)1f else 0f}})
            controls.addView(button("Recent Channels"){a.playbackList(false)})
            controls.addView(button("Fullscreen"){fullscreen(true)})
            preview.addView(controls,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
            overlay=button("Find Broadcast"){choose()};val lp=FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.END);preview.addView(overlay,lp)
            at(preview,359,210,1197,716,272,198,813,661)
            details=button("Event Info"){info()};at(details,359,734,1527,830,7,1203,813,1436)
        }else{
            hero=pane();at(hero,391,206,1081,535,353,198,813,903)
            at(right,1088,206,1527,535,6,913,813,1130)
            at(label("UPCOMING MAJOR EVENTS",30,true),393,541,1150,584,8,1138,534,1186)
            val refreshControl=button("↻  REFRESH"){CuratedRefresh.manual(CuratedSection.FIGHTS)}.apply{
                tag="refresh-fights";contentDescription="Refresh Fight Night";setTextColor(Signature.gold)
            }
            refreshButton=refreshControl
            at(refreshControl,1158,541,1524,584,537,1138,812,1186)
            strip=a.box(false);stripScroll=HorizontalScrollView(a).apply{isFillViewport=true;addView(strip);isHorizontalScrollBarEnabled=false}
            at(stripScroll,392,589,1526,759,7,1191,812,1349)
            filterBar=a.box(false)
            filters.forEachIndexed { index,name ->
                val v=button(name){
                    manualSelection=true;filter=name
                    val next=filtered()
                    if(next.none{it.id==selected}){selected=next.firstOrNull()?.id;enriched=null;matched=emptyList()}
                    render();match();loadCard()
                }
                v.setOnKeyListener { _,k,e ->
                    if(k !in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT))false
                    else {if(e.action==KeyEvent.ACTION_DOWN)when(k){
                        KeyEvent.KEYCODE_DPAD_UP->(strip.findViewWithTag<View>(lastTile?:selected)?:strip.getChildAt(0)?:watch).requestFocus()
                        else->filterBar.getChildAt((index+if(k==KeyEvent.KEYCODE_DPAD_LEFT)-1 else 1).coerceIn(filters.indices)).requestFocus()
                    };true}
                }
                filterBar.addView(v,a.weighted(false))
            }
            at(filterBar,404,779,1519,841,8,1357,810,1440)
        }
        render()
    }
    private fun chooseCategory(cat:String){
        if(cat==FIGHT){watch.requestFocus();return}
        if(cat==HIGHLIGHTS && a.callingActivity==null){
            a.startActivity(Intent(a,HighlightsActivity::class.java));return
        }
        if(a.callingActivity!=null){a.setResult(android.app.Activity.RESULT_OK,Intent().putExtra("category",cat).putExtra("sports-offset",panel?.anchor(cat)?.second?:0));a.finish()}
        else {a.startActivity(Intent(a,PlayerActivity::class.java).putExtra("mode","sports").putExtra("initial-sport",cat));a.finish()}
    }
    private fun select(f:Fight){homeTarget=null;manualSelection=true;if(selected==f.id)return
        if(viewing){a.release();a.playing=null;resumeStation=null}
        enriched=null;changed.clear();selected=f.id;matched=emptyList();render();match();loadCard()}
    private fun loadCard(){
        enrich?.cancel();val base=sourceEvents.firstOrNull{it.id==selected}?:current?:return
        enrich=a.scope.launch{
            val updated=withPosterCard(cards.detail(base,false))
            if(selected!=updated.id || a.stopped)return@launch
            if(updated.state in listOf("CANCELLED","POSTPONED","FINAL")){
                FightReminders.remove(a,updated.id)
                if(viewing){a.release();a.playing=null;resumeStation=null;viewing=false;expanded=false;build()}
                events=events.filter{it.id!=updated.id};selected=featured(filtered())?.id;enriched=null;render();match();return@launch
            }
            if(updated!=base && updated!=enriched){
                current?.card?.associateBy{it.id}?.let{byId->for(b in updated.card){val old=byId[b.id]?:continue
                    if(setOf(old.a.name,old.b.name)!=setOf(b.a.name,b.b.name))changed.add(b.id)}}
                enriched=updated
                guideChanged()
            }
        }
    }
    private fun render(){
        val focus=a.currentFocus?.tag;val oldLeft=leftScroll.scrollY;val oldCard=cardScroll.scrollY;val oldX=if(!viewing)stripScroll.scrollX else 0
        val f=current;left.removeAllViews();card.removeAllViews()
        if(viewing){
            for(item in events)left.addView(styledRow(item.title,"",null,item.state){select(item)})
            left.addView(label("EVENT OPTIONS",22,true))
            for((s,fn) in listOf<Pair<String,()->Unit>>("Fight Card" to {cardScroll.isFocusable=true;cardScroll.requestFocus();cardScroll.smoothScrollTo(0,0)},
                "Event Info" to {info()},"Related Channels" to {choose()},"Add Reminder" to {remind()},"More Events" to {back()}))left.addView(button(s,fn))
            badge.text=f?.state.orEmpty();badge.setTextColor(colorState(badge.text.toString()))
            details.text=f?.let{listOf(it.promotion,whenText(it),it.venue,it.state).filter(String::isNotBlank).joinToString("    |    ")}?:"Event information unavailable"
            poster.removeAllViews();if(f!=null)poster.addView(graphic(f),-1,-1)
            updateOverlay()
        }else{
            hero.removeAllViews()
            val title=label(f?.title?:"Event schedule unavailable",39,true);hero.addView(title)
            val media=a.box(false);hero.addView(media,a.weighted(true))
            if(f!=null){
                media.addView(graphic(f),-1,-1)
                media.contentDescription=f.title
                hero.addView(label(listOf(whenText(f),f.venue).filter(String::isNotBlank).joinToString("   ·   "),23,true))
            }
            countdown=label("",23,true);tick()
            val actions=a.box(false);hero.addView(actions)
            watch=button("Remind Me"){current?.let{if(available(it).isNotEmpty())chooseLive(it) else if(it.state=="UPCOMING")remind() else info()}}
            updateWatch();actions.addView(watch,LinearLayout.LayoutParams(0,-2,1f))
            actions.addView(countdown,LinearLayout.LayoutParams(0,-1,1.25f));countdown.gravity=Gravity.CENTER
            actions.addView(button("Event Details"){if(current!=null)enter() else a.message("No event selected")},LinearLayout.LayoutParams(0,-2,1f))
            strip.removeAllViews()
            val items=filtered()
            for(item in items){
                val col=pane();col.tag=item.id;col.isFocusable=true;col.foreground=liveFocus()
                col.contentDescription=item.title+", "+whenText(item)
                col.setOnFocusChangeListener { _,yes->if(yes)lastTile=item.id }
                col.setOnKeyListener { _,k,e->if(k!=KeyEvent.KEYCODE_DPAD_DOWN)false else {
                    if(e.action==KeyEvent.ACTION_DOWN)filterBar.getChildAt(filters.indexOf(filter)).requestFocus();true} }
                col.setOnClickListener{select(item);if(listings(item).isNotEmpty())chooseLive(item)}
                col.addView(posters.view(a,item),a.weighted(true))
                col.addView(label(item.title,20,true))
                if(available(item).isNotEmpty()){
                    col.contentDescription=item.title+", "+item.state+", "+watchLabel(item)
                    col.addView(label(watchLabel(item)+"  ·  "+(if(item.state.endsWith("LIVE"))item.state else "PPV feeds"),17,true).apply{setTextColor(if(watchLabel(item).startsWith("WATCH"))Signature.live else Color.LTGRAY)})
                }else col.addView(label(whenText(item),16))
                val width=(a.resources.displayMetrics.widthPixels*.2f).toInt().coerceAtLeast(a.dp(145))
                strip.addView(col,LinearLayout.LayoutParams(width,-1))
            }
            for(i in filters.indices)filterBar.getChildAt(i).alpha=if(filters[i]==filter)1f else .78f
            if(items.isEmpty())strip.addView(label(if(filter=="LIVE")"No confirmed live events at this time." else "No verified events for this filter",23))
        }
        if(f?.card.isNullOrEmpty())card.addView(label("Fight card information unavailable",22))
        f?.card?.forEach{b->
            val row=a.box(false);row.isFocusable=true;row.foreground=liveFocus();row.tag="bout/"+b.id;card.addView(row);row.background=liveShape(Signature.surface,Signature.edge,1)
            row.addView(posters.view(a,f),LinearLayout.LayoutParams(a.dp(if(a.portrait)58 else 78),a.dp(58)))
            val lines=listOf(b.section+" · "+b.weight,b.a.name+"  vs  "+b.b.name,
                if(b.id in changed)"Updated matchup" else "",b.result.ifBlank{if(b.state in listOf("LIVE","CANCELLED","POSTPONED","FINAL"))b.state else ""}).filter(String::isNotBlank)
            row.addView(label(lines.joinToString("\n"),21,true),LinearLayout.LayoutParams(0,-2,1f))
        }
        if(focus!=null && !stage.isInTouchMode)stage.findViewWithTag<View>(focus)?.requestFocus()
        leftScroll.post{leftScroll.scrollTo(0,oldLeft);cardScroll.scrollTo(0,oldCard);if(!viewing)stripScroll.scrollTo(oldX,0)}
    }
    private fun whenText(f:Fight)=if(f.dateOnly) GameCalendar.format(f.start,"EEE, MMM d")+" · Time TBA" else GameCalendar.format(f.start,"EEE, MMM d  ·  h:mm a z")
    private fun tick(){if(viewing){updateOverlay();return};if(!::countdown.isInitialized)return;val f=current?:return
        val sec=((f.start-System.currentTimeMillis())/1000).coerceAtLeast(0)
        countdown.text=if(f.state.endsWith("LIVE"))f.state else if(f.dateOnly)"Time TBA" else if(f.state=="UPCOMING" && sec>0)"%dd %02dh %02dm %02ds".format(sec/86400,sec/3600%24,sec/60%60,sec%60) else if(f.state=="UPCOMING")"Awaiting event update" else f.state
        countdown.setTextColor(if(f.state.endsWith("LIVE"))Signature.live else if(f.state=="FINAL")Color.LTGRAY else Color.WHITE)}
    private fun info(){current?.let{f->AlertDialog.Builder(a).setTitle(f.title).setMessage(listOf(f.promotion,whenText(f),f.prelimStart?.let{"Prelims: "+GameCalendar.format(it,"EEE h:mm a z")}.orEmpty(),f.venue,f.state,f.broadcaster.takeIf{it.isNotBlank()}?.let{"Announced broadcaster: $it"}.orEmpty()).filter(String::isNotBlank).joinToString("\n")).setPositiveButton("Close",null).show()}}
    private fun remind(){val f=current?:return
        val values=FightReminders.offsets.filter{FightReminders.target(f.start,it)>System.currentTimeMillis() && f.state=="UPCOMING"}
        if(f.dateOnly){a.message("Reminders available once the start time is confirmed");return}
        val saved=FightReminders.prefs(a).contains(f.id)
        if(values.isEmpty() && !saved){a.message("No future reminder time available");return}
        a.choices("Event reminder",values.map{when(it){1440->"24 hours before";60->"One hour before";15->"15 minutes before";else->"When event begins"}}+if(saved)listOf("Remove reminder") else emptyList()){i->
            if(i==values.size)FightReminders.remove(a,f.id) else{
                if(android.os.Build.VERSION.SDK_INT>=33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),967)
                FightReminders.put(a,f,values[i]);a.message("Reminder saved for "+whenText(f))}
            render()}}
    private fun enter(){viewing=true;build();match()}
    private fun listings(f:Fight)=coverage[f.id].orEmpty().filter{it.until==null || it.until>System.currentTimeMillis()}
    private fun available(f:Fight)=listings(f).filter{it.selectable}
    private fun watchLabel(f:Fight)=GuardianPro.fightAction(f,available(f),System.currentTimeMillis())
    private fun checkGuide(f:Fight){
        a.requestFightGuide(available(f).filter{it.availability==AirStatus.CHECK}.map{it.station})
    }
    private fun chooseLive(f:Fight){
        val rows=listings(f)
        if(rows.isEmpty()){a.message("No current matching broadcast");guideChanged();return}
        picker?.dismiss()
        val adapter=object:ArrayAdapter<String>(a,android.R.layout.simple_list_item_1,rows.map{it.label}){
            override fun areAllItemsEnabled()=false
            override fun isEnabled(position:Int)=rows[position].selectable
            override fun getView(position:Int,old:View?,parent:ViewGroup):View{
                val line=super.getView(position,old,parent) as TextView
                line.isSingleLine=false;line.maxLines=6;line.ellipsize=android.text.TextUtils.TruncateAt.END
                line.layoutParams=AbsListView.LayoutParams(-1,-2)
                line.minimumHeight=a.dp(54);line.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(10))
                line.alpha=if(isEnabled(position))1f else .65f;line.background=liveFocus()
                return line
            }
        }
        val dialog=AlertDialog.Builder(a).setTitle(f.title).setAdapter(adapter){_,i->
            if(!rows[i].selectable)return@setAdapter
            if(a.stopped || selected!=f.id)return@setAdapter
            a.release()
            // Carry the detailed card used by the picker. Do not treat an EPG-derived badge as a second live signal.
            val original=sourceEvents.firstOrNull{it.id==f.id}
            val snapshot=f.copy(state=original?.state?:f.state,prelimStart=enriched?.takeIf{it.id==f.id}?.prelimStart?:f.prelimStart)
            EventRequest(f.title,fight=snapshot,live=rows[i].current,choice=rows[i]).open(a)
        }.setNegativeButton("Back",null)
        if(!f.dateOnly && f.state=="UPCOMING")dialog.setNeutralButton("Reminder"){_,_->remind()}
        picker=dialog.show()
        checkGuide(f)
    }
    private fun match(){
        matched=current?.let(::available).orEmpty().filter{it.current}
        if(!viewing)updateWatch()
        updateOverlay()
    }
    fun channelItems()=matched.map{it.station}
    fun quickTune(s:Station){if(!viewing)return;resumeStation=s;a.tune(s);updateOverlay()}
    private fun updateWatch(){
        if(!::watch.isInitialized)return
        val f=current
        val ready=f!=null && available(f).isNotEmpty()
        watch.text=when{f==null->"BROADCAST UNAVAILABLE";!ready && f.state=="UPCOMING" && FightReminders.prefs(a).contains(f.id)->"Reminder Set";else->watchLabel(f)}
        watch.maxLines=2
        watch.isEnabled=ready || f?.state=="UPCOMING"
        watch.setTextColor(if(watch.text.startsWith("WATCH"))Signature.live else Color.WHITE)
        watch.tag="fight-action";watch.contentDescription=watch.text
    }
    private fun updateOverlay(){if(!viewing || !::overlay.isInitialized)return
        val ex=a.player
        val frames=ex?.videoDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}?:0
        val now=android.os.SystemClock.elapsedRealtime()
        if(frames!=priorFrames){priorFrames=frames;lastFrameAt=now}
        val picture=resumeStation!=null && ex?.isPlaying==true && frames>0 && now-lastFrameAt<4500
        poster.visibility=if(picture)View.GONE else View.VISIBLE
        overlay.visibility=if(resumeStation==null && !expanded)View.VISIBLE else View.GONE
        overlay.text=if(matched.isEmpty())"Find Broadcast" else "Related Channels"
        if(!picture && ::poster.isInitialized)poster.findViewWithTag<TextView>("graphic-status")?.text=current?.let(::statusText)
    }
    private fun statusText(f:Fight):String {
        if(f.state!="UPCOMING" || f.dateOnly)return f.state
        val seconds=(f.start-System.currentTimeMillis())/1000
        return if(seconds<=0)"Awaiting update" else "%dd %02dh %02dm %02ds".format(seconds/86400,seconds/3600%24,seconds/60%60,seconds%60)
    }
    private fun graphic(f:Fight):LinearLayout{
        val col=a.box()
        val bout=f.card.firstOrNull{it.section=="Main event"}?:f.card.singleOrNull()
        col.addView(posters.view(a,f){supplement(f,it)},a.weighted(true))
        if(bout!=null && (viewing || listOf(bout.a,bout.b).any{!f.title.contains(it.name.substringAfterLast(' '),true)}))col.addView(label(bout.a.name+"  vs  "+bout.b.name,21,true).apply{gravity=Gravity.CENTER})
        if(viewing)col.addView(label(f.title+"   ·   "+whenText(f),23,true))
        col.addView(label(listOf(f.promotion,bout?.weight.orEmpty(),if(viewing)f.venue else "").filter{it.isNotBlank()}.joinToString("  ·  "),18,true))
        if(viewing)col.addView(label(statusText(f),20,true).apply{tag="graphic-status";setTextColor(colorState(f.state))})
        return col
    }
    fun step(delta:Int){if(matched.isEmpty())return;val pos=matched.indexOfFirst{it.station==a.playing};quickTune(matched[(pos+delta).coerceIn(matched.indices)].station)}
    private fun choose(){current?.let(::chooseLive)}
    private fun fullscreen(on:Boolean){
        if(on){
            val s=resumeStation?:return choose()
            if(a.player==null)a.tune(s)
            if(a.player==null)return
        }
        expanded=on;if(on)a.noteFullscreenPlayback();controls.visibility=if(on)View.GONE else View.VISIBLE;stage.large=if(on)preview else null;player.useController=false;player.hideController();player.requestFocus();updateOverlay()}
    fun back():Boolean{elite?.let{return it.back()};if(expanded){fullscreen(false);return true};if(!viewing)return false
        a.release();a.playing=null;resumeStation=null;viewing=false;build();return true}
    fun guideChanged(){
        elite?.let{it.guideChanged();return}
        if(a.stopped || feeds.isEmpty())return
        refreshCoverage?.cancel()
        refreshCoverage=a.scope.launch{present(feeds,false)}
    }
    fun pause(){elite?.let{it.pause();return};refreshCoverage?.cancel();picker?.dismiss();statusJob?.cancel();posters.pause();enrich?.cancel();poll?.cancel();timer?.cancel()}
    private suspend fun present(feed:List<Fight>,artChanged:Boolean){
        val now=System.currentTimeMillis()
        val date=a.intent.getLongExtra(ScheduleDates.EXTRA,0L)
        feeds=feed
        val stations=a.lineup.channels;val guide=a.shows;val detail=enriched
        val raw=feed.map{f->
            if(detail==null || f.id!=detail.id || f.start!=detail.start)f
            else f.copy(card=FightData.mergeCard(f,detail),art=detail.art.ifBlank{f.art},
                prelimStart=detail.prelimStart?:f.prelimStart,venue=detail.venue.ifBlank{f.venue},
                broadcaster=detail.broadcaster.ifBlank{f.broadcaster})
        }
        val matches=withContext(Dispatchers.Default){EventCoverage.fights(raw.map(::withPosterCard),stations,guide,now,includeListings=true)}
            .mapValues{(_,rows)->rows.filter{a.eventAllowed(it.station)}}
        if(feeds!==feed || stations!==a.lineup.channels || guide!==a.shows || a.stopped)return
        val coverageChanged=matches!=coverage
        val reopen=picker?.isShowing==true && matches[selected]!=coverage[selected]
        if(reopen)picker?.dismiss()
        coverage=matches
        val rawEvents=withContext(Dispatchers.Default){
            val active=raw.map{GuardianPro.verified(it,now)}
            if(date==0L)FightData.visible(active,now) else FightData.onSchedule(active,now,date)
        }
        if(feeds!==feed || a.stopped)return
        sourceEvents=feed
        val merged=rawEvents.map{event->
            val selectedDetail=enriched?.takeIf{it.id==event.id && it.start==event.start && event.id==selected}
            if(selectedDetail!=null)event.copy(card=FightData.mergeCard(event,selectedDetail),art=selectedDetail.art.ifBlank{event.art},venue=selectedDetail.venue.ifBlank{event.venue},broadcaster=selectedDetail.broadcaster.ifBlank{event.broadcaster})
            else event
        }.map(::withPosterCard).toMutableList()
        if(viewing && selected!=null && merged.none{it.id==selected}){a.release();a.playing=null;resumeStation=null;expanded=false;viewing=false;selected=null;enriched=null;build()}
        if(merged!=events || artChanged || coverageChanged){
            val old=current;events=merged;if(homeTarget!=null && merged.any{it.id==homeTarget}){selected=homeTarget;homeTarget=null}
            if(homeTarget==null && (!viewing && (selected==null || filtered().none{it.id==selected}) || events.none{it.id==selected}))selected=featured(filtered())?.id
            if(old!=null && current?.id==old.id){val before=old.card.associateBy{it.id};current?.card?.filter{b->before[b.id]?.let{setOf(it.a.name,it.b.name)!=setOf(b.a.name,b.b.name)}==true}?.forEach{changed.add(it.id)}}
            render()
        }
        if(reopen)current?.takeIf{listings(it).isNotEmpty()}?.let(::chooseLive)
        if(notificationWatch && current?.id==a.intent.getStringExtra("fight-id")){notificationWatch=false;current?.let{if(available(it).isNotEmpty())chooseLive(it) else enter()}} else match()
        if(enrich?.isActive!=true && (artChanged || enriched?.id!=selected))loadCard()
    }
    fun resume(){elite?.let{it.resume();return};if(poll?.isActive==true)return
        if(viewing)resumeStation?.let{a.tune(it)}
        timer=a.scope.launch{while(isActive){
            tick()
            val minute=System.currentTimeMillis()/60000L
            if(lastMinute!=minute){if(lastMinute>=0)guideChanged();lastMinute=minute}
            delay(1000)
        }}
        statusJob=a.scope.launch{CuratedRefresh.state(CuratedSection.FIGHTS).collectLatest{state->
            refreshButton?.apply{
                text=when {
                    state.message.startsWith("Refreshing")->"↻  REFRESHING…"
                    state.message=="Deferred" || state.message=="Queued"->"↻  QUEUED"
                    state.message=="Waiting for network"->"↻  OFFLINE"
                    state.message=="Updated"->"↻  REFRESH · UPDATED"
                    state.message.contains("unavailable",true)->"↻  REFRESH · CACHED"
                    else->"↻  REFRESH"
                }
                contentDescription=listOf("Refresh Fight Night",state.message).filter{it.isNotBlank()}.joinToString(", ")
            }
        }}
        poll=a.scope.launch{
            var seen=-1L
            CuratedRefresh.revisions(CuratedSection.FIGHTS).collectLatest{rev->
                var currentFeed=store.load(false)
                present(currentFeed,seen>=0 && rev!=seen)
                seen=rev
                while(isActive){
                    delay(if(currentFeed.any{EventCoverage.near(it,System.currentTimeMillis())})15000L else 60000L)
                    val refreshed=store.refreshActive(currentFeed)
                    if(refreshed!=currentFeed){currentFeed=refreshed;present(refreshed,false)}
                }
            }
        }
    }
}
