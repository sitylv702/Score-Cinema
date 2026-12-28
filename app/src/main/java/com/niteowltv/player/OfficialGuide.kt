package com.niteowltv.player

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.graphics.*
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

internal class OfficialGuide(val host:PlayerActivity,private val refresh:(Boolean)->Unit,private val short:(List<Station>)->Unit,private val cachedLocals:List<Station>?=null,private val returning:Session?=null){
    data class Session(val profile:String,val category:String,val station:String?,val offset:Int,val start:Long=0L,val instant:Long=0L,val followNow:Boolean=true,val channelColumn:Boolean=false)
    fun session()=Session(identity,category,selected?.key?.takeIf{userPosition},grid.getChildAt(index-grid.firstVisiblePosition)?.top?:0,start,instant,trackNow,channelFocus)
    val displayOnly get()=cachedLocals!=null
    companion object{
        private data class Directory(val profile:String,val channels:List<Station>,val market:String,
            val names:Map<String,String>,val categories:Map<String,List<Station>>,val drawer:List<String>)
        private var directory:Directory?=null
        @Synchronized fun trim(){directory=null;indexed=null;result=emptyMap();GuideCache.trimOpening()}
        private var indexed:List<Station>?=null
        private var result:Map<String,List<Station>> = emptyMap()
        @Synchronized private fun guideCategories(all:List<Station>):Map<String,List<Station>>{
            if(indexed===all)return result
            val out=linkedMapOf<String,List<Station>>()
            out["Sports"]=SportsCatalog.legacyGroups(all)[SportsCatalog.ALL].orEmpty()
            
            for((name,pattern) in listOf("Movies" to "movie|cinema|film","News" to "news","Kids" to "kids|children|cartoon")){
                val re=Regex(pattern,RegexOption.IGNORE_CASE);out[name]=all.filter{re.containsMatchIn(it.group)}
            }

            data class SortKey(val station:Station,val nonstop:Boolean,val name:String)
            out["A - Z"]=all.map{SortKey(it,GuideOrder.nonstop(it),it.name.lowercase(Locale.ROOT))}
                .sortedWith(compareBy({it.nonstop},{it.name})).map{it.station}
            indexed=all;result=out;return result
        }
    }
    private val frame=GuideFrame(host)
    val grid=ListView(host)
    val gold=EliteMetal.gold
    val split get()=if(host.portrait).36f else .28f
    val guideSize=host.pref.getString("guide-type","Standard")
    val targetRows=when(guideSize){"Compact"->10;"Large"->7;else->8}
    val rowHeight get()=maxOf(if(host.isHandheld())host.dp(40) else 1,frame.listingHeight.coerceAtLeast(targetRows)/targetRows-grid.dividerHeight)
    var wall=System.currentTimeMillis();private set
    var start=GuideWindow.floor(wall);private set
    var instant=wall;private set
    val span get()=(if(host.portrait)2 else 7)*GuideWindow.STEP
    var stars=host.favorites();private set
    private var items=emptyList<Station>()
    private val quick=listOf("All Channels","Favorites","Recent","Sports","Movies","News","Kids","Local","A - Z")
    private var groups:Map<String,List<Station>> = emptyMap()
    private val categories=linkedMapOf<String,List<Station>>()
    private val source=host.sources.getOrNull(host.active)
    private val identity=sourceKey(source?:Source(""))
    private val openingUrl=host.lineup.guide
    private val openingIdentity=source?.let{runCatching{GuideSync.cacheIdentity(host,it,openingUrl)}.getOrNull()}
    private var opening=if(host.shows.isEmpty()) openingIdentity?.let{GuideCache(host.cacheDir,it).opening(wall)} else null
    private val prior=returning?.takeIf{it.profile==identity}
    private var category=prior?.category ?: if(host.pref.getString("guide-category-$identity","")=="Local") "Local" else quick.first()
    private var restore=prior
    private var drawerNames=listOf("All Channels")+GuideOrder.sections+listOf("Favorites","Recent","A - Z","Movies","Kids")
    private var userPosition=prior?.station!=null
    private data class Place(val row:Int,val top:Int,val y:Int)
    private val places=mutableMapOf<String,Place>()
    private fun savePlace(){
        if(displayOnly)return
        val place=Place(index,grid.firstVisiblePosition,grid.getChildAt(0)?.top?:0)
        places[category]=place

    }
    private var index=0
    val selected get()=items.getOrNull(index)
    private var modal:AlertDialog?=null
    private var tick:Job?=null
    private var pending:Job?=null
    private var trackNow=prior?.followNow?:true
    private var suspended=false
    private var fullscreen=false
        set(value){if(value!=field){field=value;CuratedRefresh.playbackChanged()}}
    val immersivePlayback get()=fullscreen
    val quickAvailable get()=fullscreen && playbackUrl==null
    private var quickStation:Station?=null
    private fun rowOf(s:Station):Int{
        if(items.getOrNull(index)?.key==s.key)return index
        if(items.getOrNull(playIndex)?.key==s.key)return playIndex
        return items.indexOfFirst{it.key==s.key}
    }
    fun quickTune(s:Station){quickStation=s;playbackUrl=null;playbackShow=null;rowOf(s).takeIf{it>=0}?.let{playIndex=it};tune(s);loadVisible()}
    private var playIndex=0
    private var playbackUrl:String?=null
    private var playbackShow:Show?=null
    private var playbackAnchor:Place?=null
    // A display-only local directory and a Guide closed before its first frame need no video surface.
    private val video by lazy(LazyThreadSafetyMode.NONE){
        PlayerView(host).also{
            it.useController=false;it.isFocusable=false
            put(it,rect(20,117,400,264),rect(5,126,340,334))
            host.screen=it
        }
    }
    private var rowsDrawn=false
    fun firstRowDrawn(){
        if(rowsDrawn)return
        rowsDrawn=true
        grid.post{if(!suspended && !fullscreen)preview()}
    }
    private fun tune(station:Station,url:String=station.url){
        host.screen=video
        host.tune(station,url,playbackShow.takeIf{url!=station.url})
    }
    private fun label(size:Int,bold:Boolean=false)=host.liveText("",size).apply{
        maxLines=1;ellipsize=TextUtils.TruncateAt.END
        if(bold)typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD)
    }
    private val clock=label(24,true);private val city=label(18);private val title=label(30,true)
    private val stationName=label(21,true);private val timing=label(19);private val desc=label(20)
    private val next=label(19);private val nextTitle=label(21,true)
    private val heroLogo=ImageView(host).apply{scaleType=ImageView.ScaleType.FIT_CENTER}
    private val date=label(18,true);private val header=Ticks()
    private val buttons=mutableMapOf<String,View>()
    private val footerButtons=mutableListOf<View>()
    var channelFocus=prior?.channelColumn?:false;private set
    private val zone=TimeZone.getTimeZone(host.pref.getString("market-zone","America/Los_Angeles"))
    private val programTime=SimpleDateFormat("h:mm a",Locale.US).apply{timeZone=zone}
    private fun time(t:Long)=programTime.format(Date(t))
    private val formatter=SimpleDateFormat("EEE, MMM d",Locale.US).apply{timeZone=zone}
    private val clockFormat=SimpleDateFormat("h:mm a (z)",Locale.US).apply{timeZone=zone}
    private val homePrefs by lazy { host.getSharedPreferences("home-dashboard",0) }
    private val adapter=LiveRows({items.size}){i,old->(old as? GuideGridRow?:GuideGridRow(this)).apply{bind(items[i])}}
    private fun rect(l:Int,t:Int,r:Int,b:Int)=Rect(l,t,r,b)
    private fun put(v:View,r:Rect,m:Rect=r){frame.put(v,r,m)}
    private fun action(description:String,run:()->Unit)=View(host).apply{
        isFocusable=true;contentDescription=description;background=liveFocus();setOnClickListener{run()}
    }
    fun open(){
        if(!trackNow && prior!=null){start=prior.start;instant=prior.instant}
        host.page.setPadding(0,0,0,0);host.page.addView(frame,-1,-1)
        clock.skylineShadow();city.skylineShadow()
        put(clock,rect(1238,1,1528,43),rect(0,78,480,121));clock.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
        put(city,rect(1240,45,1528,92),rect(480,78,798,121));city.gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL
        title.isSingleLine=false;title.maxLines=2
        if(android.os.Build.VERSION.SDK_INT>=26)title.setAutoSizeTextTypeUniformWithConfiguration(8,28,1,android.util.TypedValue.COMPLEX_UNIT_SP)
        title.setOnClickListener{info()};put(title,rect(420,117,1060,153),rect(350,125,799,181));put(stationName,rect(421,152,1060,180),rect(350,181,798,221))
        put(timing,rect(421,180,740,209),rect(350,222,797,264))
        desc.maxLines=2;put(desc,rect(423,209,1159,262),rect(8,336,792,414))
        put(heroLogo,rect(1060,121,1160,208),rect(350,282,480,333))
        nextTitle.text="Coming Up Next:";nextTitle.setTextColor(gold)
        put(nextTitle,rect(1194,122,1514,156),rect(486,280,795,332))
        next.maxLines=3;put(next,rect(1194,156,1515,252),rect(10,416,794,495))
        categoryStrip()
        date.gravity=Gravity.CENTER;date.background=liveFocus();date.isFocusable=true;date.setOnClickListener{options()}
        put(date,rect(250,346,441,400),rect(172,588,280,645))
        val categoryButton=label(21,true).apply{text="☰ Categories";isFocusable=true;foreground=liveFocus();setOnClickListener{drawer()}}
        put(categoryButton,rect(55,346,240,400),rect(6,588,172,645))
        put(header,rect(449,343,1524,400),rect(287,588,794,645))
        grid.divider=null;grid.cacheColorHint=Color.TRANSPARENT;grid.adapter=adapter;grid.setSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        put(grid,rect(22,400,1524,780),rect(10,647,794,1300))
        val handle=label(26,true).apply{text="‹";gravity=Gravity.CENTER;background=liveShape(EliteMetal.raised,EliteMetal.edge);foreground=liveFocus();isFocusable=true;contentDescription="Open channel categories";setOnClickListener{drawer()}}
        put(handle,rect(1,532,32,596),rect(0,0,0,0))
        listOf(handle,categoryButton).forEach{control->control.setOnKeyListener{_,key,e->if(e.action==KeyEvent.ACTION_DOWN && key==KeyEvent.KEYCODE_DPAD_RIGHT){channelFocus=true;grid.requestFocus();redraw();true}else false}}
        grid.setOnFocusChangeListener{_,_->redraw()}
        grid.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(p:AdapterView<*>?){}
            override fun onItemSelected(p:AdapterView<*>?,v:View?,i:Int,id:Long){if(grid.hasFocus() && !grid.isInTouchMode && i!=index)select(i)}
        }
        grid.setOnKeyListener{_,key,e->if(e.action!=KeyEvent.ACTION_DOWN)false else when(key){
            KeyEvent.KEYCODE_DPAD_LEFT->{if(channelFocus)(if(host.portrait)categoryButton else handle).requestFocus() else if((GuideWindow.program(listings(selected?.key),instant)?.start?:GuideWindow.floor(instant))<=start){channelFocus=true;redraw()} else moveTime(-1);true}
            KeyEvent.KEYCODE_DPAD_RIGHT->{if(channelFocus){channelFocus=false;redraw()}else moveTime(1);true}
            KeyEvent.KEYCODE_DPAD_UP->if(index==0 && e.repeatCount>0)true else if(index==0){(buttons[category]?:buttons[quick.first()])?.requestFocus();true}else false
            KeyEvent.KEYCODE_DPAD_DOWN->index>=items.lastIndex
            KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER->{if(e.repeatCount==0)activate();true}
            KeyEvent.KEYCODE_MENU->{drawer();true}
            KeyEvent.KEYCODE_INFO->{info();true}
            else->false}}
        touchGrid()
        footer()
        categories[quick[0]]=emptyList()
        if(cachedLocals!=null){
            categories["Local"]=cachedLocals
            selectCategory("Local",false)
            return
        }
        updateLocals()
        refreshCategoryRows();resume()
    }
    private var localWork:Job?=null
    private var classified:List<Station>?=null
    private var requestedChannels:List<Station>?=null
    private var requestedNames:Map<String,String>?=null
    private var requestedMarket:String?=null
    private var preparingChannels=false
    private var preparationFailed=false
    private var preparationId=0
    private var closed=false
    private val readyCategories=mutableSetOf<String>()
    private fun categoryPending(name:String=category)=preparingChannels && name !in readyCategories &&
        name!="Favorites" && name!="Recent" && !name.startsWith("★ ")
    private var classifiedNames:Map<String,String>?=null
    private var classifiedMarket:String?=null
    private fun refreshCategoryRows(){
        if(fullscreen || suspended || closed)return
        if(restore==null && userPosition && selected!=null)restore=session()
        selectCategory(category,false)
    }
    private fun publishDirectory(guide:GuideOrder.Index,locals:List<Station>,localsReady:Boolean){
        val previous=categories[category]
        categories["All Channels"]=guide.rows
        readyCategories.add("All Channels")
        if(localsReady || locals.isNotEmpty()){
            categories["Local"]=locals
            if(localsReady)readyCategories.add("Local")
        }
        GuideOrder.sections.forEachIndexed{i,label->if(i!=0){
            categories[label]=guide.buckets[i]
            // Sports uses the existing curated classification later in this job.
            if(label!="Sports")readyCategories.add(label)
        }}
        categories.keys.filter{it.startsWith("› ") && it.removePrefix("› ") !in guide.providerRows}.forEach{categories.remove(it)}
        guide.providerRows.forEach{(name,stations)->categories["› "+name]=stations;readyCategories.add("› "+name)}
        val options=mutableListOf("All Channels")
        GuideOrder.sections.forEachIndexed{i,label->
            options+=label
            if(i==2)options+=listOf("Movies","Kids")
            if(i==5){options+=listOf("Favorites","Recent","A - Z");options+=groups.keys.filter{it.startsWith("★ ")}}
            options+=guide.providerSections[i].orEmpty()
        }
        val newNames=options.distinct()
        if(drawerNames!=newNames){
            drawerNames=newNames
            if(modal?.isShowing==true){modal?.dismiss();drawer()}
        }
        if(category.startsWith("› ") && category !in categories)category="All Channels"
        if(category in categories && previous!==categories[category])refreshCategoryRows()
    }
    fun updateLocals(){
        if(closed)return
        val names=host.guideNames
        val all=host.lineup.channels
        val preferred=host.pref.getString("market-name","").orEmpty()
        if(classified===all && classifiedNames==names && classifiedMarket==preferred)return
        if(localWork?.isActive==true && requestedChannels===all && requestedNames==names && requestedMarket==preferred)return
        localWork?.cancel()
        val request=++preparationId
        requestedChannels=all;requestedNames=names;requestedMarket=preferred
        preparationFailed=false
        if(classified!==all)groups=host.groupsMap()
        directory?.takeIf{it.profile==identity && it.channels===all && it.market==preferred && it.names==names}?.let{
            preparingChannels=false
            categories.clear();categories.putAll(it.categories)
            val cachedDrawer=it.drawer.filterNot{name->name.startsWith("★ ")}.toMutableList()
            val groupSlot=cachedDrawer.indexOf("A - Z").let{slot->if(slot<0)cachedDrawer.size else slot+1}
            cachedDrawer.addAll(groupSlot,groups.keys.filter{name->name.startsWith("★ ")})
            drawerNames=cachedDrawer
            readyCategories.clear();readyCategories.addAll(categories.keys)
            classified=all;classifiedNames=names;classifiedMarket=preferred
            // A cache hit must also repopulate a category that was provisionally empty.
            refreshCategoryRows()
            return
        }
        // Until the new request completes, the old classification no longer
        // describes every published category. A cancelled/failed scan can retry.
        classified=null;classifiedNames=null;classifiedMarket=null
        preparingChannels=true;readyCategories.clear()
        if(!suspended && !fullscreen)changed()
        localWork=host.scope.launch{
            try{
                if(all.isEmpty()){
                    categories.clear();categories["All Channels"]=emptyList()
                    readyCategories.add("All Channels")
                    classified=all;classifiedNames=names;classifiedMarket=preferred
                    refreshCategoryRows()
                    return@launch
                }
                val known=host.stationIndex()
                // Reuse saved local membership so rows do not wait for a new full
                // market scan. All ordering still goes through GuideOrder (24/7 last).
                val saved=withContext(Dispatchers.IO){LocalDirectory.read(host.applicationContext,identity)}
                if(saved.isNotEmpty() || preferred.isBlank()){
                    val preliminary=withContext(Dispatchers.Default){
                        val near=saved.asSequence().filter{it.market==preferred}.map{it.key}.toSet()
                        GuideOrder.index(all,near,names) to LocalDirectory.ordered(saved,preferred).mapNotNull{known[it.key]}
                    }
                    ensureActive()
                    if(request!=preparationId || closed)return@launch
                    publishDirectory(preliminary.first,preliminary.second,false)
                }
                val prepared=withContext(Dispatchers.Default){
                    val rows=LocalMarket.directoryRows(host.applicationContext,all,preferred,names)
                    ensureActive()
                    val near=rows.asSequence().filter{it.market==preferred}.map{it.key}.toSet()
                    Triple(rows,GuideOrder.index(all,near,names),LocalDirectory.ordered(rows,preferred).mapNotNull{known[it.key]})
                }
                ensureActive()
                if(request!=preparationId || closed)return@launch
                publishDirectory(prepared.second,prepared.third,true)
                val extra=withContext(Dispatchers.Default){guideCategories(prepared.second.rows)}
                ensureActive()
                if(request!=preparationId || closed)return@launch
                categories.putAll(extra);readyCategories.addAll(extra.keys)
                classified=all;classifiedNames=names;classifiedMarket=preferred
                directory=Directory(identity,all,preferred,names,HashMap(categories),drawerNames)
                if(category in extra)refreshCategoryRows()
                // Persistence follows publication; cached channels/listings stay
                // usable while the local directory is written off the main thread.
                withContext(Dispatchers.IO){LocalDirectory.save(host.applicationContext,identity,prepared.first)}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(request==preparationId)preparationFailed=true}
            finally{
                if(request==preparationId){
                    preparingChannels=false
                    if(!suspended && !fullscreen && !closed)changed()
                }
            }
        }
    }
    private fun categoryStrip(){
        val edges=listOf(14,258,433,602,779,947,1110,1257,1405,1526)
        val row=LinearLayout(host)
        val strip=object:HorizontalScrollView(host){
            override fun onMeasure(widthSpec:Int,heightSpec:Int){
                val available=View.MeasureSpec.getSize(widthSpec)
                val width=if(host.portrait)maxOf(available,host.dp(840)) else available
                for((name,button) in buttons){
                    val i=quick.indexOf(name);val pixels=width*(edges[i+1]-edges[i])/1512
                    if(button.layoutParams.width!=pixels){button.layoutParams.width=pixels;button.forceLayout();row.forceLayout()}
                }
                super.onMeasure(widthSpec,heightSpec)
            }
        }.apply{isHorizontalScrollBarEnabled=false;addView(row)}
        put(strip,rect(14,276,1526,342),rect(5,504,796,585))
        val order=listOf("All Channels","Local","Movies","Kids","Sports","News","Favorites","Recent","A - Z")
        for(name in order){
            val v=GuideChrome.category(host,name){selectCategory(name)}
            v.setOnKeyListener{_,key,e->if(e.action!=KeyEvent.ACTION_DOWN)false else when(key){
                KeyEvent.KEYCODE_DPAD_DOWN->if(items.isEmpty())date.requestFocus() else grid.requestFocus()
                KeyEvent.KEYCODE_MENU->{if(e.repeatCount==0)drawer();true}
                KeyEvent.KEYCODE_DPAD_UP->{if(e.repeatCount==0)host.sectionMenu();true}
                else->false}}
            row.addView(v,1,-1);buttons[name]=v
        }

    }
    private fun selectCategory(name:String,remember:Boolean=true){
        if(displayOnly && name!="Local"){host.message("Waiting for the provider lineup");return};if(remember){savePlace();restore=null;userPosition=true}
        category=name
        items=when(name){
            "Favorites"->host.favorites().mapNotNull(host.stationIndex()::get)
            "Recent"->host.recent().mapNotNull(host.stationIndex()::get)
            else->categories[name]?:if(name.startsWith("› "))emptyList() else groups[name].orEmpty()
        }
        val preference="guide-category-$identity"
        if(host.pref.getString(preference,null)!=name)host.pref.edit().putString(preference,name).apply()
        val anchor=restore?.takeIf{it.category==name && items.isNotEmpty()}
        val restoredRow=anchor?.let{a->items.indexOfFirst{it.key==a.station}}?:-1
        val place=if(restoredRow>=0) Place(restoredRow,restoredRow,anchor!!.offset) else places[name]?:Place(0,0,0)
        if(anchor!=null && (restoredRow>=0 || !categoryPending()))restore=null
        index=place.row.coerceIn(0,(items.size-1).coerceAtLeast(0))
        adapter.notifyDataSetChanged()
        if(grid.isInTouchMode)grid.setSelectionFromTop(place.top.coerceIn(0,(items.size-1).coerceAtLeast(0)),place.y)
        else grid.setSelectionFromTop(index,place.y+(index-place.top)*rowHeight)
        buttons.values.forEach{it.invalidate()}
        if(items.isEmpty() && !categoryPending() && !preparationFailed && host.playing!=null){host.release();host.playing=null}
        changed();preview()
    }
    private fun drawer(){
        val names=drawerNames+listOf("Guide actions…","Main navigation…")
        modal=PremiumMenu.categories(host,names,category){i->
            if(i==names.lastIndex)host.sectionMenu() else if(names[i]=="Guide actions…")footerButtons.firstOrNull()?.requestFocus() else {selectCategory(names[i]);if(items.isNotEmpty())grid.requestFocus() else buttons[category]?.requestFocus()}
        }.also{d->d.window?.apply{setGravity(Gravity.START);setLayout((frame.width*(if(host.portrait).85 else .36)).toInt(),-1)}}
    }
    private fun select(i:Int){
        if(i !in items.indices)return
        userPosition=true;restore=null
        val previous=index
        index=i
        changed(previous)
        preview()
    }
    private fun preview(){pending?.cancel();if(displayOnly||suspended||fullscreen||!rowsDrawn)return
        val s=selected?:return
        pending=host.scope.launch{delay(150);if(selected==s && !host.stopped && !suspended && !fullscreen){tune(s);requestVisible()}}
    }
    fun requestVisible(){if(!displayOnly && !fullscreen && !suspended){
        loadVisible()
        if(listingIndex!=null && (loadedWindow!=wantedWindow || wall !in start until start+span))return
        val a=grid.firstVisiblePosition.coerceIn(0,items.size);val b=(grid.lastVisiblePosition+1).coerceIn(a,items.size)
        val missing=(listOfNotNull(selected)+items.subList(a,b)).distinctBy{it.key}
            .filter{GuideWindow.program(listings(it.key),wall)==null}.take(12)
        if(missing.isNotEmpty())short(missing)
    }}
    private var listingIndex:GuideListingIndex?=null
    private data class Window(val keys:List<String>,val from:Long,val until:Long,val station:String?)
    private var wantedWindow:Window?=null
    private var loadedWindow:Window?=null
    private var windowJob:Job?=null
    private var indexedShows=emptyMap<String,List<Show>>()
    fun useIndex(index:GuideListingIndex?){
        windowJob?.cancel();windowJob=null;wantedWindow=null;loadedWindow=null;indexedShows=emptyMap()
        listingIndex=index
        if(index==null || opening?.saved!=index.savedRevision)opening=null
        if(index!=null)changed()
    }
    fun listings(key:String?):List<Show>{
        if(key==null)return emptyList()
        indexedShows[key]?.let{return it}
        host.shows[key]?.let{return it}
        if(opening==null || listingIndex!=null && loadedWindow!=null)return emptyList()
        val activeSource=source
        val valid=activeSource!=null && openingIdentity==runCatching{GuideSync.cacheIdentity(host,activeSource,host.lineup.guide)}.getOrNull()
        return if(valid && (listingIndex==null || loadedWindow==null))opening?.listings(key,start,span).orEmpty() else emptyList()
    }
    private fun loadVisible(){
        val store=listingIndex?:return
        if(suspended || items.isEmpty())return
        val first=grid.firstVisiblePosition.coerceIn(0,items.lastIndex)
        val end=(maxOf(first+targetRows+1,grid.lastVisiblePosition+1)).coerceAtMost(items.size)
        val station=if(fullscreen)host.playing?.key else selected?.key
        val from=if(fullscreen)GuideWindow.floor(host.playing?.let{host.playbackInstant(it)}?:System.currentTimeMillis()) else start
        val keys=if(fullscreen)listOfNotNull(station) else items.subList(first,end).map{it.key}.let{visible->
            if(station==null || station in visible)visible else visible+station
        }
        val window=Window(keys,from,from+span,station)
        if(wantedWindow==window && (windowJob?.isActive==true || loadedWindow==window))return
        wantedWindow=window
        if(loadedWindow==window || windowJob?.isActive==true)return
        windowJob=host.scope.launch{
            var request=wantedWindow
            while(request!=null && request!=loadedWindow){
                val current=request
                val prior=loadedWindow
                val sameRange=prior!=null && prior.from==current.from && prior.until==current.until
                val existing=indexedShows
                // Query newly visible stations and the selected row's upcoming listings.
                val needed=if(sameRange)current.keys.filter{it==current.station || it !in prior!!.keys} else current.keys
                val entries=withContext(Dispatchers.IO){
                    try{
                        val fresh=store.window(needed,current.from,current.until,current.station)
                        if(!sameRange)fresh else existing.filterKeys{it in current.keys && it !in needed}+fresh
                    }
                    catch(_:android.database.sqlite.SQLiteException){null}
                }
                if(entries==null){
                    useIndex(null)
                    host.restoreGuideSnapshot()
                    return@launch
                }
                if(current==wantedWindow){
                    indexedShows=entries;loadedWindow=current;changed();host.refreshProgramOverlays();requestVisible()
                }
                request=wantedWindow
            }
        }
    }
    private fun redraw(){for(i in 0 until grid.childCount)grid.getChildAt(i).invalidate();header.invalidate()}
    private fun android.widget.TextView.updateText(value:CharSequence){
        if(!android.text.TextUtils.equals(text,value))text=value
    }
    fun changed()=changed(null)
    private fun changed(previousRow:Int?){
        if(suspended || fullscreen)return
        val oldWall=wall
        val oldStart=start
        wall=System.currentTimeMillis()
        if(trackNow){instant=wall;start=GuideWindow.floor(wall)}
        loadVisible()
        val s=selected;val list=listings(s?.key);val e=GuideWindow.program(list,instant)
        title.updateText(e?.title?:if(s==null)when{
            categoryPending()->"Loading channels…"
            preparationFailed->"Channel list unavailable. Use Refresh listings to retry."
            else->"No channels in this category"
        } else if(list.isEmpty())host.guideState else "No listing for this time")
        stationName.updateText(listOfNotNull(s?.name,s?.number?.takeIf{it.isNotBlank()}?.let{"Ch. $it"}).joinToString("   •   "))
        timing.updateText(e?.let{time(it.start)+" – "+time(it.end)}.orEmpty())
        desc.updateText(e?.description.orEmpty());desc.contentDescription=desc.text
        host.logoLoader.bind(heroLogo,s?.logo.orEmpty(),s?.let(SportsMarks::forOptionalStation)?:0)
        next.updateText(GuideWindow.upcoming(list,instant,3).joinToString("\n"){time(it.start)+"   "+it.title})
        val fastMove=previousRow!=null && oldStart==start && oldWall/1000==wall/1000
        if(!fastMove){
            date.updateText("‹   "+formatter.format(Date(start))+"   ›")
            clock.updateText(formatter.format(Date(wall))+"  |  "+clockFormat.format(Date(wall)))
            val weather=HomeWeather.display(homePrefs,wall)
            city.updateText(host.pref.getString("market-name",null)?.takeUnless{it=="Las Vegas, NV"}?:if(weather.contains("unavailable",true))"Las Vegas, NV" else weather)
        }
        // Inside the same second, a vertical move only changes two row selections.
        // Clock, data and timeline updates still repaint the entire visible window.
        if(fastMove){
            grid.getChildAt(previousRow!!-grid.firstVisiblePosition)?.invalidate()
            grid.getChildAt(index-grid.firstVisiblePosition)?.invalidate()
        }else redraw()
    }
    private inner class Ticks:View(host){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c:Canvas){
            val steps=(span/GuideWindow.STEP).toInt();p.typeface=Typeface.create("sans-serif-condensed",1);p.textSize=minOf(height*.38f,width/steps*.24f)
            for(i in 0 until steps){val x=width*i.toFloat()/steps;p.color=EliteMetal.edge;c.drawLine(x,0f,x,height.toFloat(),p);p.color=Color.WHITE;c.drawText(time(start+i*GuideWindow.STEP),x+4,height*.78f,p)}
            if(wall in start until start+span){
                val x=(width*(wall-start).toDouble()/span).toFloat()
                p.color=EliteMetal.gold;p.strokeWidth=2.5f;c.drawLine(x,0f,x,height.toFloat(),p)
                val value=time(wall);p.textSize=height*.28f
                val badge=p.measureText(value)+10;val l=(x-badge/2).coerceIn(0f,(width-badge).coerceAtLeast(0f))
                c.drawRoundRect(l,0f,l+badge,height*.36f,4f,4f,p);p.color=Color.BLACK;c.drawText(value,l+5,height*.28f,p)
            }
        }
    }
    private fun moveTime(direction:Int){
        val list=listings(selected?.key);val e=GuideWindow.program(list,instant)
        val target=if(direction>0)e?.end?:minOf(instant+GuideWindow.STEP,GuideWindow.upcoming(list,instant,1).firstOrNull()?.start?:Long.MAX_VALUE)
            else e?.start?.minus(1)?:instant-GuideWindow.STEP
        setTime(target)
    }
    private fun shift(n:Int){setTime(instant+n*GuideWindow.STEP)}
    private fun setTime(t:Long){trackNow=false;instant=t;if(t !in start until start+span)start=GuideWindow.floor(t);changed()}
    private fun liveNow(){trackNow=true;changed();grid.requestFocus()}
    private fun chooseDate(){val cal=Calendar.getInstance(zone).apply{timeInMillis=instant}
        DatePickerDialog(host,{_,y,m,d->cal.set(y,m,d);setTime(cal.timeInMillis)},cal.get(Calendar.YEAR),cal.get(Calendar.MONTH),cal.get(Calendar.DATE)).show()}
    private fun touchGrid(){
        var downX=0f;var downY=0f
        grid.setOnTouchListener{_,ev->when(ev.actionMasked){
            MotionEvent.ACTION_DOWN->{downX=ev.x;downY=ev.y;false}
            MotionEvent.ACTION_UP->{val dx=ev.x-downX;val dy=ev.y-downY
                if(kotlin.math.abs(dx)>host.dp(40) && kotlin.math.abs(dx)>kotlin.math.abs(dy)){
                    shift(if(dx<0)1 else -1);true
                }else if(kotlin.math.abs(dx)<host.dp(12) && kotlin.math.abs(dy)<host.dp(12)){
                    val i=grid.pointToPosition(ev.x.toInt(),ev.y.toInt())
                    if(i in items.indices){select(i);val left=grid.width*split
                        if(ev.x>=left){val t=start+((ev.x-left)/(grid.width-left)*span).toLong();setTime(t);activate()}else if(ev.x>left*.91f)favorite() else play()}
                    true
                }else false}
            else->false}}
        grid.setOnScrollListener(object:AbsListView.OnScrollListener{
            override fun onScroll(v:AbsListView?,first:Int,count:Int,total:Int){if(count>0)loadVisible()}
            override fun onScrollStateChanged(v:AbsListView?,state:Int){if(state==AbsListView.OnScrollListener.SCROLL_STATE_IDLE)requestVisible()}
        })
    }
    private fun info(){selected?.let{s->val p=GuideWindow.program(listings(s.key),instant)
        AlertDialog.Builder(host).setTitle(p?.title?:s.name).setMessage(listOfNotNull(s.name,p?.let{time(it.start)+" – "+time(it.end)},p?.description?.takeIf{it.isNotBlank()}).joinToString("\n")).setNeutralButton("Fix listing"){_,_->GuideSettings.channel(host,s)}.setPositiveButton("Close",null).show()}}
    private fun favorite(){if(displayOnly)return;selected?.let{s->host.toggle(s);stars=host.favorites();if(category=="Favorites")selectCategory(category) else redraw()}}
    private fun activate(){
        if(displayOnly){host.message("Waiting for the provider lineup");return}
        val s=selected?:return
        val e=GuideWindow.program(listings(s.key),instant)
        when{e==null && instant in GuideWindow.floor(wall) until GuideWindow.floor(wall)+GuideWindow.STEP->play()
            e==null->info();wall in e.start until e.end->play()
            e.start>wall->host.choices(e.title,listOf("Program information","Schedule recording")){if(it==0)info() else host.schedule(s,e)}
            else->{val url=host.replayUrl(s,e)
                if(url==null)info() else host.choices(e.title,listOf("Watch replay","Program information")){if(it==0)play(url,e) else info()}}}
    }
    private fun footer(){
        val actions=listOf("Select" to {activate()},"Back" to {host.onBackPressed()},"Info" to {info()},
            "Add to Favorites" to {favorite()},"Change date" to {chooseDate()},"Previous day" to {setTime(GuideWindow.day(instant,-1,zone))},
            "Next day" to {setTime(GuideWindow.day(instant,1,zone))},"Live now" to {liveNow()},"Recording" to {host.recordings()},
            "Reminder" to {remind()})
        val edges=listOf(17,215,334,449,648,836,939,1061,1224,1374,1522)
        actions.forEachIndexed{i,(name,fn)->val v=GuideChrome.footer(host,name){fn()}
            footerButtons.add(v)
            v.setOnKeyListener{_,key,e->if(e.action!=KeyEvent.ACTION_DOWN)false else when(key){KeyEvent.KEYCODE_DPAD_UP->{if(host.portrait && i>=5)footerButtons[i-5].requestFocus() else grid.requestFocus();true};KeyEvent.KEYCODE_DPAD_DOWN->{if(host.portrait && i<5)footerButtons[i+5].requestFocus();true};KeyEvent.KEYCODE_DPAD_LEFT->{footerButtons.getOrNull(i-1)?.requestFocus();true};KeyEvent.KEYCODE_DPAD_RIGHT->{footerButtons.getOrNull(i+1)?.requestFocus();true};else->false}}
            put(v,rect(edges[i],792,edges[i+1],852),rect(i%5*160,1302+i/5*49,(i%5+1)*160,1351+i/5*49))}
        date.setOnLongClickListener{options();true}
    }
    private fun options(){host.choices("TV Guide",listOf("Change date","Refresh listings","Channel categories","Return to current time","Program information","Fix selected channel listing","EPG Sync & Repair")){when(it){0->chooseDate();1->{updateLocals();refresh(true);requestVisible()};2->drawer();3->liveNow();4->info();5->selected?.let{station->GuideSettings.channel(host,station)};6->GuideSettings.open(host)}}}
    private fun remind(){
        val show=GuideWindow.program(listings(selected?.key),instant)
        if(show==null || show.start<=wall){host.message("Select an upcoming listing for a reminder");return}
        host.pref.edit().putString("guide-reminder-$identity",show.title).putLong("guide-reminder-time-$identity",show.start).apply()
        host.message("Reminder set for ${time(show.start)} while the guide is open")
    }
    private fun checkReminder(){
        val key="guide-reminder-time-$identity";val at=host.pref.getLong(key,0)
        if(at>0 && at<=wall){
            if(wall-at<60000)host.message(host.pref.getString("guide-reminder-$identity","Program").orEmpty()+" is starting")
            host.pref.edit().remove(key).remove("guide-reminder-$identity").apply()
        }
    }
    private fun play(url:String?=null,replay:Show?=null){if(displayOnly){host.message("Waiting for the provider lineup");return};val s=selected?:return
        showVideo(s,url,replay)
    }
    fun channelItems()=items
    private fun showVideo(s:Station,url:String?,replay:Show?){
        playbackAnchor=Place(index,grid.firstVisiblePosition,grid.getChildAt(0)?.top?:0)
        pending?.cancel();windowJob?.cancel();windowJob=null
        playIndex=rowOf(s).takeIf{it>=0}?:index
        quickStation=null
        playbackUrl=url;playbackShow=replay;fullscreen=true;frame.expanded=video
        tune(s,url?:s.url)
        host.noteFullscreenPlayback()
        video.useController=false;video.isFocusable=true;video.requestFocus()
        video.setOnClickListener{host.playbackMenu()};loadVisible()
    }
    private fun playMenu(){host.choices(host.playing?.name?:"Channel",listOf("Previous channel","Next channel",host.playing?.let(host::favoriteAction)?:"Favorites","Return to guide","Fix program listing")){when(it){0->zap(-1);1->zap(1);2->host.playing?.let{host.toggle(it);stars=host.favorites()};3->back();4->host.playing?.let{station->GuideSettings.channel(host,station)}}}}
    fun stepChannel(step:Int){zap(step)}
    private fun zap(step:Int){if(items.isEmpty())return;quickStation=null;playbackUrl=null;playbackShow=null;playIndex=(playIndex+step).coerceIn(items.indices);tune(items[playIndex]);loadVisible()}
    fun key(e:KeyEvent):Boolean{
        if(!fullscreen){
            if(e.keyCode==KeyEvent.KEYCODE_MENU){
                if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)drawer()
                return true
            }
            if(e.action==KeyEvent.ACTION_DOWN && e.keyCode==KeyEvent.KEYCODE_GUIDE){options();return true}
            return false
        }
        val key=e.keyCode
        if(key==KeyEvent.KEYCODE_MENU){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)playMenu()
            return true
        }
        if(key !in listOf(KeyEvent.KEYCODE_CHANNEL_DOWN,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_CHANNEL_UP,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_DPAD_CENTER))return false
        if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)when(key){KeyEvent.KEYCODE_CHANNEL_DOWN,KeyEvent.KEYCODE_DPAD_DOWN->zap(1);KeyEvent.KEYCODE_CHANNEL_UP,KeyEvent.KEYCODE_DPAD_UP->zap(-1);else->host.playbackMenu()}
        return true
    }
    fun back():Boolean{
        if(!fullscreen)return false
        fullscreen=false;stars=host.favorites();frame.expanded=null;video.useController=false;video.setOnClickListener(null);video.isFocusable=false;grid.requestFocus()
        playbackAnchor?.let{place->index=place.row
            if(grid.isInTouchMode)grid.setSelectionFromTop(place.top,place.y)
            else grid.setSelectionFromTop(index,place.y+(index-place.top)*rowHeight)}
        playbackAnchor=null;playbackUrl=null;playbackShow=null
        if(categories[category]!=null && categories[category]!==items){restore=session();selectCategory(category,false)}else{changed();preview()}
        return true
    }
    fun pause(){savePlace();suspended=true;pending?.cancel();windowJob?.cancel();windowJob=null;tick?.cancel()}
    fun resume(){if(displayOnly || !suspended && tick?.isActive==true)return;if(!fullscreen && categories[category]!=null && items!==categories[category]){restore=session();selectCategory(category,false)};if(suspended)stars=host.favorites();suspended=false;tick?.cancel();tick=host.scope.launch{while(isActive){
            val now=if(fullscreen)host.playing?.let{host.playbackInstant(it)}?:System.currentTimeMillis() else System.currentTimeMillis()
            val first=grid.firstVisiblePosition.coerceIn(0,items.size)
            val end=(grid.lastVisiblePosition+1).coerceIn(first,items.size)
            val schedules=(if(fullscreen)listOfNotNull(host.playing) else items.subList(first,end)).map{listings(it.key)}
            delay(GuideWindow.nextChangeDelay(schedules,now))
            if(fullscreen){wall=System.currentTimeMillis();loadVisible()} else changed()
            checkReminder();refresh(false)
        }}
        if(fullscreen)(quickStation?:items.getOrNull(playIndex))?.let{tune(it,playbackUrl?:it.url)} else preview()}
    fun close(){closed=true;pause();fullscreen=false;localWork?.cancel();modal?.dismiss()}
}
