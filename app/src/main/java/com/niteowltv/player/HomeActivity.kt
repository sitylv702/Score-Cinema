package com.niteowltv.player

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File

class MainActivity:NightScreen(){

    private lateinit var dashboard:HomePanel
    private val prefs by lazy { getSharedPreferences("home-dashboard",Context.MODE_PRIVATE) }
    private var selected=HomeItem.SPORTS
    internal val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var eventsJob:Job?=null
    private var fightJob:Job?=null
    private var guideJob:Job?=null
    private var networkJob:Job?=null
    private val guideFeed=kotlinx.coroutines.flow.MutableStateFlow<HomeGuide?>(null)
    private val fightFeed=kotlinx.coroutines.flow.MutableStateFlow<List<Fight>?>(null)
    private val eventCache=object:LinkedHashMap<String,HomeSchedule>(8,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,HomeSchedule>?)=size>6
    }
    private var day=ScheduleDates.today()
    private var sport=ScheduleSports.ALL
    private var currentSchedule=HomeSchedule(emptyList(),true,false)
    private var anchor=day
    private var followToday=true
    private val eventStore by lazy { HomeEvents(this) }; internal val logos by lazy { LogoLoader(scope) }
    private var weatherJob:Job?=null
    private var updateJob:Job?=null
    private var sportDialog:AlertDialog?=null
    private var dialog:AlertDialog?=null
    private val installed by lazy { packageManager.getPackageInfo(packageName,PackageManager.GET_SIGNATURES) }

    override fun onCreate(state:Bundle?){
        super.onCreate(state)

        selected=HomeItem.values().firstOrNull{it.name==state?.getString("homeFocus")}?:HomeItem.SPORTS
        dashboard=EliteHome(this,::activate,{selected=it})
        day=state?.getLong("homeEventDate",day)?:day
        anchor=state?.getLong("homeDateAnchor",day)?:day
        followToday=state?.getBoolean("homeFollowToday",true)?:true
        sport=if(dashboard is EliteHome)ScheduleSports.ALL else state?.getString("homeSport")?:ScheduleSports.ALL
        dashboard.setSport(sport)
        dashboard.onSport={
            val options=ScheduleSports.choices(currentSchedule.rows)
            sportDialog=AlertDialog.Builder(this).setTitle("Sport").setItems(options.toTypedArray()){_,index->
                val choice=options[index]
                if(choice!=sport){sport=choice;dashboard.setSport(choice);showSchedule(currentSchedule)}
            }.setNegativeButton("Cancel",null).setOnDismissListener{sportDialog=null}.show()
        }
        dashboard.onDate=::chooseDate
        dashboard.setEventDate(day,anchor)
        val initial=selected
        setContentView(dashboard.panel)
        if(!dashboard.panel.isInTouchMode)dashboard.buttons.getValue(initial).requestFocus()
        if(state!=null)dashboard.restoreRail(state) else routeElite(intent)
    }
    private fun restoreFocus(){dashboard.buttons.getValue(selected).requestFocus()}
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putString("homeFocus",selected.name);out.putString("homeSport",sport)
        out.putLong("homeEventDate",day);out.putLong("homeDateAnchor",anchor);out.putBoolean("homeFollowToday",followToday)
        dashboard.rememberRail(out)}
    override fun onResume(){super.onResume()
        EventRequest.lastHomeKey?.let{dashboard.returnToEvent(it);EventRequest.lastHomeKey=null}
        if(!dashboard.restoreReturningCard() && currentFocus==null && !dashboard.panel.isInTouchMode)restoreFocus()}
    private val refreshHome=Runnable{startHomeData()}
    override fun onStart(){
        super.onStart()
        homeVisible=true
        if(!isHandheld())return
        dashboard.panel.removeCallbacks(refreshHome)
        if(currentSchedule.rows.isNotEmpty())dashboard.panel.post(refreshHome)
        else dashboard.panel.postOnAnimation{if(homeVisible)dashboard.panel.post(refreshHome)}
    }
    // TV can attach or replace its window before the first animation callback.
    // Start after LiveVisibility has seen resume, independent of focus and layout.
    override fun onPostResume(){
        super.onPostResume()
        if(!isHandheld())startHomeData()
    }
    private var homeVisible=false
    private fun startHomeData(){
        if(!homeVisible)return
        (dashboard as? EliteHome)?.start(scope)
        if(weatherJob?.isActive==true)return
        if(followToday && day!=ScheduleDates.today()){day=ScheduleDates.today();anchor=day;dashboard.setEventDate(day,anchor)}
        scope.launch(Dispatchers.IO){
            if(prefs.contains("interface-layout"))prefs.edit().remove("interface-layout").apply()
        }

        watchDate()
        fun watchChannels(){
            guideJob?.cancel()
            guideJob=scope.launch{withContext(Dispatchers.IO){eventStore}.watchGuide{guideFeed.value=it}}
        }
        watchChannels()
        networkJob?.cancel()
        networkJob=ChannelStartup.listen(applicationContext,scope){
            if(homeVisible){
                watchChannels()
                (dashboard as? EliteHome)?.networkRestored()
            }
        }
        fightJob=scope.launch{
            val store=withContext(Dispatchers.IO){eventStore}
            store.watchFights{feed->fightFeed.value=feed}
        }
        weatherJob=scope.launch {
            while(isActive){
                val now=System.currentTimeMillis()
                val today=ScheduleDates.dayAt(now,0)
                if(followToday && today!=day)chooseDate(today,true) else dashboard.setEventDate(day,anchor)
                val (shown,needFetch)=withContext(Dispatchers.IO){
                    val text=HomeWeather.display(prefs,now)
                    val last=prefs.getLong("weatherAt",0);val attempt=prefs.getLong("attempt",0)
                    text to (now-last !in 0 until HomeWeather.PERIOD && now-attempt !in 0 until HomeWeather.RETRY)
                }
                if(!android.text.TextUtils.equals(dashboard.weather.text,shown))dashboard.weather.text=shown
                if(needFetch){
                    val updated=withContext(Dispatchers.IO){
                        prefs.edit().putLong("attempt",now).apply()
                        val fresh=runCatching{HomeWeather.read()}.getOrNull()
                        val done=System.currentTimeMillis()
                        if(fresh!=null)prefs.edit().putLong("weatherAt",done).putString("weatherText",fresh).apply()
                        HomeWeather.display(prefs,done)
                    }
                    if(!android.text.TextUtils.equals(dashboard.weather.text,updated))dashboard.weather.text=updated
                }
                delay(60_000L)
            }
        }
    }
    private fun chooseDate(value:Long,moveAnchor:Boolean) {
        val next=ScheduleDates.dayAt(value,0)
        followToday=next==ScheduleDates.today()
        if(moveAnchor)anchor=next
        val changed=day!=next;day=next;dashboard.setEventDate(day,anchor)
        if(changed)watchDate()
    }
    private var finalExpiry:Job?=null
    private fun showSchedule(snapshot:HomeSchedule) {
        currentSchedule=snapshot
        val label=GameCalendar.format(day,"EEEE, MMMM d")
        val at=System.currentTimeMillis()
        val filtered=snapshot.filtered(sport).filter{it.listed(at)}
        finalExpiry?.cancel()
        val deadline=filtered.mapNotNull{it.finalDeadline(at)}.minOrNull()
        if(deadline!=null)finalExpiry=scope.launch{
            delay((deadline-System.currentTimeMillis()).coerceAtLeast(1L))
            if(isActive && homeVisible && currentSchedule===snapshot)showSchedule(snapshot)
        }
        val message=when {
            snapshot.loading -> dashboard.loadingMessage()
            snapshot.incomplete -> "Schedule unavailable for $label. Check back for updates."
            else -> if(sport==ScheduleSports.ALL)"No events scheduled for $label." else "No $sport events scheduled for $label."
        }
        dashboard.showEvents(filtered,logos,message){event->
            val now=System.currentTimeMillis()
            val g=event.game
            val f=event.combat
            when {
                event.canBrowseEarly() -> earlyBroadcasts(event)
                f!=null && !GuardianPro.verified(f,now).state.endsWith("LIVE") -> startActivity(Intent(this,PlayerActivity::class.java).putExtra("mode","fight")
                    .putExtra(ScheduleDates.EXTRA,if(dashboard is EliteHome)ScheduleDates.dayAt(f.start,0) else day)
                    .putExtra("fight-id",event.id))
                event.live && (f!=null || g!=null && GuardianPro.live(g,now)) || GameFinish.recent(g,now) ->
                    EventRequest(event.title,g,f,true,info=event.status,rail=filtered,filter=sport,day=day).open(this)
                else -> {
                    val names=(g?.networks.orEmpty()+event.network).filter(String::isNotBlank).distinct()
                    val availability=if(names.isEmpty())"Broadcast not yet confirmed" else "Scheduled broadcast · "+names.joinToString(", ")
                    val prompt=AlertDialog.Builder(this).setTitle(event.title)
                        .setMessage(event.status+"\n"+availability).setNegativeButton("Back",null)
                    if(g!=null && !g.dateOnly && g.state!="post" && g.start>now)
                        prompt.setPositiveButton("Reminder"){_,_->GameAlert.show(this,event)}
                    prompt.show()
                }
            }
        }
    }
    private fun watchDate(){
        eventsJob?.cancel()
        val requested=day
        val key=ScheduleDates.key(requested)
        val now=System.currentTimeMillis()
        val saved=eventCache[key]?.let{cached->cached.copy(rows=cached.rows.map{event->
            val stale=event.live && !GuardianPro.fresh(event.game?.verifiedAt?:event.combat?.verifiedAt?:0L,now)
            if(!stale)event else{
                val detail=event.game?.let{GuardianPro.last(it)}?:"Status unconfirmed"
                event.copy(live=false,phase=1,score="",timeLabel=detail,status=detail)
            }
        })}
        if(saved!=null)eventCache[key]=saved
        showSchedule(saved?:HomeSchedule(emptyList(),true,false))
        eventsJob=scope.launch{
            withContext(Dispatchers.IO){eventStore}.observe(requested,fightFeed,guideFeed){snapshot->
                if(day==requested && isActive){
                    val prior=eventCache[key]
                    if(snapshot.rows.isNotEmpty() || prior?.rows.isNullOrEmpty() || (!snapshot.loading && !snapshot.incomplete)){
                        val shown=if(snapshot.loading && !prior?.rows.isNullOrEmpty()){
                            val merged=(snapshot.rows+prior!!.rows).distinctBy{it.fight to it.id}.sortedWith(HomeEvents.order)
                            snapshot.copy(rows=merged)
                        }else snapshot
                        if(shown!=prior){eventCache[key]=shown;showSchedule(shown)}
                    }
                }
            }
        }
    }
    override fun onStop(){
        homeVisible=false;finalExpiry?.cancel()
        (dashboard as? EliteHome)?.stop()
        dashboard.panel.removeCallbacks(refreshHome)
        networkJob?.cancel();networkJob=null
        eventsJob?.cancel();fightJob?.cancel();guideJob?.cancel();weatherJob?.cancel()
        guideFeed.value=null
        // Revalidate provider listings against the active playlist and family rules on return.
        eventCache.entries.forEach{entry->
            if(entry.value.rows.any{it.id.startsWith("epg/")})entry.setValue(entry.value.copy(rows=entry.value.rows.filterNot{it.id.startsWith("epg/")}))
        }
        super.onStop()
    }
    override fun onDestroy(){sportDialog?.dismiss();dialog?.dismiss();scope.cancel();super.onDestroy()}

    private fun routeElite(request:Intent) {
        val data=request.data
        if(data!=null && data.scheme=="niteowl" && data.host=="open"){
            val tab=data.lastPathSegment?.lowercase().orEmpty()
            request.data=null
            dashboard.panel.post{
                when(tab){
                    "home"->Unit
                    "live"->activate(HomeItem.LIVE)
                    "sports"->activate(HomeItem.SPORTS)
                    "multi","multiview"->activate(HomeItem.MULTI)
                    "demand","ondemand","on_demand"->activate(HomeItem.ON_DEMAND)
                    "fight"->enter("fight")
                    "guide"->activate(HomeItem.GUIDE)
                    "favorites"->activate(HomeItem.FAVORITES)
                    "recent"->activate(HomeItem.RECENT)
                    "search"->activate(HomeItem.SEARCH)
                    "settings"->activate(HomeItem.SETTINGS)
                }
            }
            return
        }
        val target=request.getStringExtra("elite-hub")?:return
        request.removeExtra("elite-hub")
        if(target=="sports")(dashboard as? EliteHome)?.post{(dashboard as? EliteHome)?.route(target)}
    }
    override fun onNewIntent(next:Intent) {super.onNewIntent(next);routeElite(next)}
    internal fun openNavigation(){
        (dashboard as EliteHome).dockFocus()
    }
    override fun onKeyDown(code:Int,event:android.view.KeyEvent):Boolean{
        if(code==android.view.KeyEvent.KEYCODE_MENU){if(event.repeatCount==0)openNavigation();return true}
        return super.onKeyDown(code,event)
    }
    override fun onConfigurationChanged(change:Configuration){
        super.onConfigurationChanged(change)
        recreate()
    }
    internal fun mobileMenu()=openNavigation()
    override fun onActivityResult(request:Int,result:Int,data:Intent?){
        super.onActivityResult(request,result,data)
        if(request!=211 || result!=RESULT_OK)return
        val category=data?.getStringExtra("category")?:return
        if(category=="nav:home")return
        if(category.startsWith("nav:"))enter(category.removePrefix("nav:"))
        else if(category==FIGHT)enter("fight")
        else startActivity(Intent(this,PlayerActivity::class.java).putExtra("mode","sports").putExtra("initial-sport",category))
    }
    fun enter(mode:String){
        if(mode=="sports" || mode=="elite-sports")SportsCenter.launch(this,day,currentSchedule.rows)
        else startActivity(Intent(this,PlayerActivity::class.java).putExtra("mode",mode))
    }
    private fun show(builder:AlertDialog.Builder){
        dialog?.dismiss();dialog=builder.create().apply{setOnDismissListener{restoreFocus()};show()}
    }
    private fun notice(title:String,message:String){show(AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("Close",null))}
    private fun exitPrompt(){show(AlertDialog.Builder(this).setTitle("Exit Score Cinema?").setNegativeButton("Stay",null).setPositiveButton("Exit"){_,_->finish()})}
    override fun onBackPressed(){exitPrompt()}
    private fun activate(item:HomeItem){
        when(item){
            HomeItem.SEARCH->enter("search");HomeItem.SETTINGS->enter("settings");HomeItem.EXIT->exitPrompt()
            HomeItem.LIVE->enter("live");HomeItem.SPORTS->enter("sports");HomeItem.MULTI->enter("multi")
            HomeItem.ON_DEMAND->startActivity(Intent().setClassName(this,"com.niteowltv.ondemand.MainActivity"))
            HomeItem.GUIDE->enter("timeline");HomeItem.FAVORITES->enter("favorites");HomeItem.RECENT->enter("recent")
            HomeItem.PLAYLISTS->enter("playlists")
            HomeItem.ABOUT->show(AlertDialog.Builder(this).setTitle("About Score Cinema").setMessage("Version ${installed.versionName}\nYOUR ENTERTAINMENT. YOUR CHOICE.\n\nLas Vegas weather by Open-Meteo.\n\nSkyline artwork from the approved Score Cinema header.").setNeutralButton("Artwork credits"){_,_->notice("Sports Highlights artwork",assets.open("SPORTS-BANNER-CREDITS.txt").bufferedReader().use{it.readText()})}.setPositiveButton("Close",null))
            HomeItem.UPDATE->refreshEpg()
            HomeItem.CLEAR->CacheMaintenance.open(this,scope)
        }
    }
    private var refreshJob:Job?=null
    private var progressDialog:AlertDialog?=null
    private fun refreshEpg(){
        if(refreshJob?.isActive==true){progressDialog?.show();return}
        val progress=AlertDialog.Builder(this).setTitle("Refresh EPG").setMessage("Refreshing guide data…").setPositiveButton("Close",null).create()
        dialog?.dismiss();dialog=progress;progressDialog=progress;progress.setOnDismissListener{restoreFocus()};progress.show()
        refreshJob=scope.launch{
            val status=try{
                val source=withContext(Dispatchers.IO){Vault(this@MainActivity).get().getOrNull(getSharedPreferences("player",0).getInt("active",0))}
                if(source==null)"No active playlist." else try{
                    val result=GuideSync.refresh(this@MainActivity,source).await()
                    GuideSync.refreshSummary(source,result)
                }catch(e:CancellationException){throw e}catch(_:Exception){GuideSync.failureMessage(source)}
            }catch(e:CancellationException){throw e}catch(_:Exception){"Guide refresh could not start. Open Live TV, then try again."}
            if(progress.isShowing)progress.setMessage(status) else android.widget.Toast.makeText(this@MainActivity,status,android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
