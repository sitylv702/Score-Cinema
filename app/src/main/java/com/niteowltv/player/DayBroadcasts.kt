package com.niteowltv.player

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.view.OneShotPreDrawListener
import kotlinx.coroutines.*
import java.util.Locale

private typealias DayResults = List<DayCandidate>
private typealias DaySearch = suspend ((DayResults)->Unit)->DayResults

/** The list belongs to the highlighted game. Browsing never changes the active player. */
internal object DayBroadcasts {
    private const val PAGE=8
    /* LEAGUE_FIRST_APPLIED */ private val sections=linkedMapOf(
        DayTier.LEAGUE to "League Channels",DayTier.BEST to "Best Matches",
        DayTier.POSSIBLE to "Possible Matches",DayTier.SPORTS to "Browse Sports Channels"
    )
    private class Matches(val groups:Map<DayTier,DayResults>,val pages:Map<String,Pair<DayTier,Int>>)
    private fun filter(all:DayResults,query:String,track:Set<String>,job:Job?):Matches{
        val raw=query.lowercase(Locale.ROOT)
        val terms=if(raw.isEmpty())emptyList() else GameBroadcasts.normal(raw).trim().split(' ').filter{it.isNotBlank()}
        val grouped=linkedMapOf<DayTier,MutableList<DayCandidate>>()
        val pages=mutableMapOf<String,Pair<DayTier,Int>>()
        for((i,c) in all.withIndex()){
            if(i%128==0)job?.ensureActive()
            if(raw.isEmpty() || raw in c.search || terms.isNotEmpty() && terms.all{it in c.search}){
                val group=grouped.getOrPut(c.tier){arrayListOf()}
                // Track all visible rows. The viewer can move while the ranking is prepared.
                if(c.station.url in track)pages[c.station.url]=c.tier to (group.size/PAGE)
                group.add(c)
            }
        }
        return Matches(grouped,pages)
    }
    fun open(ui:SportsSkin,day:DayPreview,game:Match,fullscreen:()->Unit,closed:()->Unit):Dialog=
        picker(ui,game,day,fullscreen,{partial->day.discover(game,partial)},{day.pick(game,it)},closed,null)
    fun openEarly(ui:SportsSkin,game:Match,find:suspend ()->List<DayCandidate>,choose:(DayCandidate)->Boolean,
                  closed:()->Unit,reminder:(()->Unit)?=null,onReady:(((()->Unit)?)->Unit)?=null):Dialog=
        picker(ui,game,null,null,{find()},choose,closed,reminder,onReady)
    fun pending(ui:SportsSkin,day:DayPreview,game:Match,find:DaySearch,
                choose:(DayCandidate)->Boolean,fullscreen:()->Unit,closed:()->Unit):Dialog=
        picker(ui,game,day,fullscreen.takeIf{day.activeGame?.let{GameFinish.same(it,game)}==true},find,choose,closed,null)
    private fun picker(ui:SportsSkin,game:Match,day:DayPreview?,fullscreen:(()->Unit)?,
                       find:DaySearch,choose:(DayCandidate)->Boolean,
                       closed:()->Unit,reminder:(()->Unit)?,onReady:(((()->Unit)?)->Unit)?=null):Dialog=with(ui){
        val dialog=Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar)
        val panel=a.box().apply{
            tag="day-broadcasts";background=CommandFinish.panel(ui.scale,true)
            setPadding(px(12),px(8),px(12),px(10))
        }
        panel.addView(line("BROADCASTS",18f,true,true,left,gold),-1,px(28))
        panel.addView(line(listOf(game.first.name,game.second.name).filter{it.isNotBlank()}.joinToString(" vs ")
            .ifBlank{game.eventTitle},15f,true,false,left).fit(11f),-1,px(26))
        panel.addView(dayRule(),-1,px(1))
        val search=EditText(a).apply{
            id=View.generateViewId();tag="day-broadcast-search"
            hint="Search channels, teams or networks";setSingleLine()
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions=EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setTextColor(white);setHintTextColor(silver);setTextSize(0,scale*15f)
            background=dayPanel();dayFocus(this);setPadding(px(9),0,px(9),0)
        }
        panel.addView(search,LinearLayout.LayoutParams(-1,px(if(phone)46 else 36)).apply{topMargin=px(5)})
        val rows=a.box()
        val scroller=ScrollView(a).apply{isFocusable=false;addView(rows,-1,-2)}
        panel.slot(scroller,1f,4)
        val actions=a.box(false)
        val full=line(if(reminder!=null)"Reminder" else if(day?.fullscreen==true)"Exit fullscreen" else "Fullscreen",15f,true)
        val close=line("Close",15f,true)
        fun button(v:View,name:String,fn:()->Unit){
            v.background=dayPanel()
            EliteGlass.button(v,name,fn);dayFocus(v)
        }
        close.tag="day-broadcast-close"
        if(fullscreen!=null || reminder!=null){
            full.tag=if(reminder!=null)"day-broadcast-reminder" else "day-toggle-full"
            button(full,full.text.toString()){
                if(reminder!=null)reminder() else{dialog.dismiss();fullscreen?.invoke()}
            }
            actions.slot(full)
        }
        button(close,"Close"){dialog.dismiss()}
        actions.slot(close,1f,if(full.parent==null)0 else 6)
        val action=if(full.parent==null)close else full
        panel.addView(actions,-1,px(if(phone)46 else 35))
        val status=line("Checking channels…",14f,true)
        status.tag="day-broadcast-status"
        val pages=mutableMapOf<DayTier,Int>()
        var catalog=emptyList<DayCandidate>()
        var groups=emptyMap<DayTier,List<DayCandidate>>()
        val visible=mutableMapOf<String,DayCandidate>()
        var selecting=false
        fun pick(tag:String){
            val candidate=visible[tag]?:return
            if(selecting || !dialog.isShowing)return
            selecting=true
            try{
                if(choose(candidate))dialog.dismiss()
                else a.message("Channel unavailable. Choose another channel.")
            }finally{selecting=false}
        }
        var appliedQuery=""
        var loading=true
        var failed=false
        var refresh:Job?=null
        var filtering:Job?=null
        var first:View?=null
        var focusResults=false
        fun render(jump:DayTier?=null){
            if(!dialog.isShowing)return
            val focus=dialog.currentFocus
            val restore=focus?.tag
            val hadRow=rows.hasFocus()
            val targets=mutableListOf<View>()
            var selected:View?=null
            var destination:View?=null
            var preferred:View?=null
            // Reuse visible rows by channel identity. A new tier, a frame callback
            // or an updated rank must not detach a focused/pressed channel.
            val old=HashMap<Any,View>()
            for(i in 0 until rows.childCount){
                val child=rows.getChildAt(i)
                child.tag?.let{old[it]=child}
            }
            visible.clear()
            val order=linkedMapOf<View,Int>()
            fun add(v:View,height:Int){
                targets+=v
                order[v]=height
            }
            if(groups.isEmpty()){
                status.text=when{
                    loading->"Checking channels…"
                    search.text.isNotBlank()->"No results • Clear search"
                    failed->"Unable to load channels • Retry"
                    day?.searching==true->"Waiting for channels • Retry"
                    else->"No sports channels available • Retry"
                }
                status.contentDescription=status.text
                add(status,if(phone)52 else 42)
            }
            // Page each section independently. Even thousands of channels need at most
            // four small pages of views, and the search always covers the entire lineup.
            for((tier,label) in sections){
                val list=groups[tier]?:continue
                val page=(pages[tier]?:0).coerceIn(0,list.lastIndex/PAGE)
                val start=page*PAGE
                val end=minOf(start+PAGE,list.size)
                val count=if(list.size>PAGE)"${start+1}–$end / ${list.size}" else list.size.toString()
                val titleTag="day-section-"+tier.name
                val title=old[titleTag] as? TextView?:line("",14f,true,false,left,gold).fit(11f).apply{tag=titleTag}
                val text="$label  ·  $count"
                if(title.text!=text)title.text=text
                order[title]=26
                for(i in start until end){
                    val candidate=list[i]
                    val s=candidate.station
                    val same=day?.owns(s.url)==true
                    val format=if(same && day?.hasFrame==true && a.playing?.url==s.url)a.player?.videoFormat else null
                    val pixels=if(format!=null && format.width>0 && format.height>0)"  ·  "+format.width+" × "+format.height else ""
                    val state=when{
                        same && day?.hasFrame==true->"Playing"+pixels
                        same->"Connecting"
                        else->""
                    }
                    val name=s.name.ifBlank{"Channel "+s.number}
                    // Guide access can page data from disk. Use evidence computed by discovery.
                    val listed=tier==DayTier.BEST && (candidate.listed || candidate.reason.startsWith("Scheduled "))
                    val evidence=if(listed)"Confirmed listing" else "Potential • Unverified"
                    val detail=listOf(state,evidence,candidate.reason,s.group).filter{it.isNotBlank()}.joinToString("  ·  ")
                    val key="feed-"+s.key
                    val row=old[key] as? LinearLayout?:a.box().apply{
                        tag=key
                        setPadding(px(10),px(4),px(10),px(4))
                        slot(line("",16f,true,false,ui.left,white).fit(12f))
                        slot(line("",13f,false,false,ui.left,silver).fit(10f))
                        button(this,name){pick(key)}
                    }
                    val labelView=row.getChildAt(0) as TextView
                    val subtitle=row.getChildAt(1) as TextView
                    if(labelView.text!=name)labelView.text=name
                    val tint=if(same)gold else white
                    if(labelView.currentTextColor!=tint)labelView.setTextColor(tint)
                    if(subtitle.text!=detail)subtitle.text=detail
                    val description="$name, $detail"
                    if(row.contentDescription!=description)row.contentDescription=description
                    visible[key]=candidate
                    if(same)selected=row
                    if(i==start && tier==jump)destination=row
                    if(restore==row.tag)preferred=row
                    add(row,if(phone)60 else 50)
                }
                fun pageButton(direction:String,title:String,newPage:Int){
                    val move=line(title,14f,true).apply{tag="day-$direction-"+tier.name}
                    button(move,title){pages[tier]=newPage;render(tier)}
                    if(restore==move.tag)preferred=move
                    add(move,if(phone)42 else 32)
                }
                if(page>0)pageButton("prev","Previous channels",page-1)
                if(end<list.size)pageButton("next","More channels",page+1)
            }
            // Only a bounded page from each group reaches the view hierarchy.
            for(i in rows.childCount-1 downTo 0)
                if(!order.containsKey(rows.getChildAt(i)))rows.removeViewAt(i)
            var position=0
            for((view,height) in order){
                if(rows.getChildAt(position)!==view){
                    if(view===focus && view.parent===rows){
                        // Move displaced siblings, keeping the selected view attached.
                        while(rows.getChildAt(position)!==view)rows.removeViewAt(position)
                    }else{
                        if(view.parent===rows)rows.removeView(view)
                        rows.addView(view,position,LinearLayout.LayoutParams(-1,px(height)).apply{
                            if(view.isFocusable)bottomMargin=px(4)
                        })
                    }
                }
                position++
            }
            first=targets.firstOrNull()
            search.nextFocusDownId=first?.id?:action.id
            for((i,v) in targets.withIndex()){
                v.nextFocusUpId=targets.getOrNull(i-1)?.id?:search.id
                v.nextFocusDownId=targets.getOrNull(i+1)?.id?:action.id
            }
            full.nextFocusUpId=targets.lastOrNull()?.id?:search.id
            close.nextFocusUpId=full.nextFocusUpId
            if(destination!=null || hadRow || !phone && focus==null){
                val next=destination?:preferred?:selected?:first?:action
                if(!next.hasFocus())next.requestFocus()
                if(hadRow && preferred===next)OneShotPreDrawListener.add(scroller){
                    if(next.parent===rows && next.hasFocus()){
                        if(next.top<scroller.scrollY)scroller.scrollTo(0,maxOf(0,next.top-px(26)))
                        else if(next.bottom>scroller.scrollY+scroller.height)
                            scroller.scrollTo(0,next.bottom-scroller.height)
                    }
                }
            }else if(focusResults && search.hasFocus())first?.requestFocusFromTouch()
            focusResults=false
            // In touch mode a row need not take focus, so also reveal the start of
            // a requested page explicitly once its new positions are measured.
            destination?.let{target->OneShotPreDrawListener.add(scroller){
                if(target.parent===rows)scroller.scrollTo(0,maxOf(0,target.top-px(26)))
            }}
        }
        fun applySearch(){
            filtering?.cancel()
            val text=search.text.toString().trim()
            val source=catalog
            val track=visible.values.mapTo(hashSetOf()){it.station.url}
            filtering=a.scope.launch{
                val matches=if(source.size>96)withContext(Dispatchers.Default){
                    filter(source,text,track,coroutineContext[Job])
                }else filter(source,text,track,null)
                if(!isActive || !dialog.isShowing || source!==catalog)return@launch
                if(text!=appliedQuery){
                    appliedQuery=text
                    pages.clear()
                    scroller.scrollTo(0,0)
                }else{
                    // A refreshed ranking can put the active row on a different page.
                    val held=(dialog.currentFocus?.tag as? String)?.let{visible[it]}
                    held?.let{matches.pages[it.station.url]}?.let{(tier,page)->pages[tier]=page}
                }
                groups=matches.groups
                render()
            }
        }
        var lineup=a.lineup.channels
        var guide=a.shows
        var generation=0
        fun load(){
            refresh?.cancel()
            val token=++generation
            loading=true;failed=false
            if(lineup!==a.lineup.channels){
                // A different account must never inherit the previous lineup.
                lineup=a.lineup.channels
                catalog=emptyList();groups=emptyMap();pages.clear()
                filtering?.cancel()
                render()
            }
            guide=a.shows
            if(groups.isEmpty() && status.parent!=null)status.text="Checking channels…"
            refresh=a.scope.launch{
                val fresh=try{
                    withTimeoutOrNull(12000L){find{partial->
                        if(isActive && dialog.isShowing && token==generation &&
                            partial.isNotEmpty() && partial!==catalog && partial.size>=catalog.size){
                            catalog=partial
                            applySearch()
                        }
                    }}
                }catch(e:CancellationException){throw e}catch(_:Exception){null}
                if(!isActive || !dialog.isShowing || token!=generation)return@launch
                if(fresh.isNullOrEmpty() && (day?.searching==true || a.dayLookingUp)){
                    loading=true;failed=false
                    if(groups.isEmpty() && status.parent!=null)status.text="Checking channels…"
                    render()
                    delay(6000L)
                    if(!isActive || !dialog.isShowing || token!=generation)return@launch
                    if(a.lineup.channels!==lineup || a.shows!==guide){load();return@launch}
                    loading=false;failed=fresh==null
                    applySearch()
                    return@launch
                }
                loading=false;failed=fresh==null
                if(fresh!=null)catalog=fresh
                applySearch()
            }
        }
        button(status,status.text.toString()){
            if(search.text.isNotBlank())search.text.clear() else if(!loading)load()
        }
        search.addTextChangedListener(object:TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
            override fun afterTextChanged(s:Editable?){applySearch()}
        })
        fun toResults(){
            a.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken,0)
            if(filtering?.isActive==true)focusResults=true else first?.requestFocusFromTouch()
        }
        search.setOnEditorActionListener{_,action,_->
            if(action==EditorInfo.IME_ACTION_SEARCH || action==EditorInfo.IME_ACTION_DONE){toResults();true}else false
        }
        search.setOnKeyListener{_,key,event->
            if(key!=KeyEvent.KEYCODE_DPAD_DOWN)false else{
                if(event.action==KeyEvent.ACTION_DOWN)toResults()
                true
            }
        }
        dialog.setContentView(panel)
        // A newly reopened picker can receive Back before a descendant wins
        // focus. Own the whole gesture at the dialog, including during ranking.
        var backKey=-1
        dialog.setOnKeyListener{_,key,event->
            if(key!=KeyEvent.KEYCODE_BACK && key!=KeyEvent.KEYCODE_ESCAPE)false
            else{
                if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0)backKey=key
                if(event.action==KeyEvent.ACTION_UP){
                    val closePicker=backKey==key && !event.isCanceled
                    backKey=-1
                    if(closePicker)dialog.dismiss()
                }
                true
            }
        }
        dialog.setCanceledOnTouchOutside(true)
        val changed:()->Unit={
            if(dialog.isShowing && !selecting){
                // Frame/connection updates only change the visible playback badge.
                if(lineup!==a.lineup.channels || guide!==a.shows || !loading && catalog.isEmpty())load()
                else render()
            }
        }
        dialog.setOnDismissListener{
            generation++
            refresh?.cancel();filtering?.cancel()
            if(day!=null && day.onBroadcastChange===changed)day.onBroadcastChange=null
            onReady?.invoke(null)
            closed()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        val dm=a.resources.displayMetrics
        dialog.window?.apply{
            setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setLayout(minOf(px(516),dm.widthPixels-px(22)),minOf(px(384),dm.heightPixels-px(24)))
        }
        day?.onBroadcastChange=changed
        onReady?.invoke(changed)
        catalog=day?.cachedCandidates(game).orEmpty()
        val warm=day?.hasWarmCache(game)==true && catalog.isNotEmpty()
        if(warm)loading=false
        if(catalog.isNotEmpty())groups=filter(catalog.take(PAGE*sections.size),"",emptySet(),null).groups
        render()
        if(!phone)first?.requestFocus()
        if(catalog.size>PAGE*sections.size)applySearch()
        if(!warm)load()
        dialog
    }
}
