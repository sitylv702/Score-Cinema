package com.niteowltv.player

import android.content.Intent
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.graphics.Color
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import java.text.DateFormat
import java.util.Date

class PlayerActivity:NightScreen(),LinkPort {
    private fun linkGame()=directorMatch()?.id?:eventPlayer?.currentFight()?.id?:fight?.playingFight()?.id?:""
    override fun linkCurrent(slot:Int):LinkMedia? {
        if(stopped || isFinishing)return null
        val account=sources.getOrNull(active)?.reservationKey()?:return null
        val p=(if(slot<0)player else tiles[slot])?:return null
        val s=(if(slot<0)singleGuardianRoute?.station?:playing else tileSession(slot)?.route)?:return null
        if(!eventAllowed(s))return null
        val url=p.currentMediaItem?.localConfiguration?.uri?.toString()?:return null
        return LinkMedia(url,s.name,slot>=0||singleLive,p.currentPosition.coerceAtLeast(0),s,account,slot,
            sourceId=mode,eventId=if(slot<0)linkGame() else "",until=now(s)?.end)
    }
    override fun linkTake(item:LinkMedia,lease:Any):Boolean{
        val slot=item.slot
        val current=linkCurrent(slot)?:return false
        if(current.url!=item.url || current.account!=item.account || current.eventId!=item.eventId)return false
        val src=sources.getOrNull(active)?:return false
        val owner=if(slot<0)this else tiles[slot]?:return false
        if(!Connections.handoff(owner,lease,src.reservationKey(),src.playbackLimit(lineup.simultaneousStreams)))return false
        if(slot<0)release() else {disposeTile(slot);displayTile(slot);LinkButton.attach(this,tileViews.getOrNull(slot),slot)}
        return true
    }
    private fun linkValid(item:LinkMedia)=!isFinishing && !isDestroyed && mode==item.sourceId &&
        sources.getOrNull(active)?.reservationKey()==item.account && (item.slot>=0 || linkGame()==item.eventId)
    override fun linkRestore(item:LinkMedia,position:Long){
        val station=item.station?:return
        if(!linkValid(item) || stopped || !eventAllowed(station) || item.eventId.isNotEmpty() && (item.until?:Long.MAX_VALUE)<=System.currentTimeMillis())return
        if(item.slot>=0){if(item.slot !in assigned)attach(item.slot,station);return}
        if(player!=null || !::screen.isInitialized || !screen.isAttachedToWindow)return
        if(mode=="event" && eventPlayer?.currentFeed()?.station?.url!=item.url){eventPlayer?.resume();return}
        if(elitePreview!=null && !elitePreview!!.owns(item.url)){elitePreview?.game?.let{elitePreview?.select(it,true)};return}
        tune(station,item.url)
        if(!item.live && position>0L)player?.seekTo(position)
    }
    override fun linkDetached(item:LinkMedia,position:Long){
        if(!linkValid(item) || stopped || item.slot>=0 || player!=null)return
        if(item.eventId.isNotEmpty()){
            message("LINK disconnected. Select the event to resume.")
            return
        }
        val s=item.station?:return
        if(eventAllowed(s))retryPrompt=AlertDialog.Builder(this).setTitle("Score Cinema LINK")
            .setMessage("Disconnected from TV. Resume "+s.name+" here?")
            .setNegativeButton("Close",null).setPositiveButton("Resume"){_,_->linkRestore(item,position)}.show()
    }
    private fun linkRoute(item:LinkMedia,s:Station,until:Long?)=LinkMedia(s.url,s.name,true,station=s,
        account=item.account,slot=item.slot,sourceId=mode,eventId=item.eventId,until=until)
    override fun linkAdjacent(item:LinkMedia,step:Int):LinkMedia?{
        if(!linkValid(item) || stopped || !item.live || item.eventId.isNotEmpty() || mode !in listOf("live","multi"))return null
        val list=if(mode=="live" && filtered.isNotEmpty())filtered else lineup.channels
        val index=list.indexOfFirst{it.url==item.url}
        if(index<0)return null
        for(n in 1 until list.size){
            val s=list[(index+step*n+list.size)%list.size]
            if(s.url!=item.url && eventAllowed(s) && !occupiedElsewhere(item.slot,s.url))return linkRoute(item,s,now(s)?.end)
        }
        return null
    }
    override suspend fun linkAlternative(item:LinkMedia,tried:Set<String>):LinkMedia?{
        if(!guardianEnabled() || !item.live || item.slot>=0 || !linkValid(item))return null
        val station=item.station?:return null
        val channels=lineup.channels;val guide=shows;val game=directorMatch()
        val combat=eventPlayer?.currentFight()?:fight?.playingFight()
        val wall=System.currentTimeMillis()
        val options=withContext(Dispatchers.Default){
            if(game==null && combat==null){
                if(mode!="live")emptyList() else GuardianPro.routes(station,item.url,channels,guide,wall).filter{it.until==null}
            }else{
                val rows=if(game!=null)EventCoverage.games(game,channels,guide,wall,true) else
                    FightData.broadcasts(requireNotNull(combat),channels,guide,wall)
                val old=rows.firstOrNull{it.current && it.station.url==item.url}
                rows.filter{old!=null && it.current && EventCoverage.compatible(old.segment,it.segment)}
                    .map{GuardianPro.Route(it.station,it.until)}
            }
        }
        if(!linkValid(item) || guide!==shows || channels!==lineup.channels)return null
        val next=options.firstOrNull{it.station.url !in tried && eventAllowed(it.station) &&
            !GuardianPro.expired(it,System.currentTimeMillis()) && !director.switcher.blocked(it.station)}?:return null
        return linkRoute(item,next.station,next.until)
    }

    val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    val logoLoader by lazy { LogoLoader(scope) }
    val pref by lazy {getSharedPreferences("player",Context.MODE_PRIVATE)}
    val vault by lazy {Vault(this)}
    var sources=listOf<Source>();var active=0
    var lineup=Lineup(emptyList(),"",Int.MAX_VALUE)
    var guideNames:Map<String,String> = emptyMap()
    var shows=mapOf<String,List<Show>>()
    private var appliedGuideSnapshot:GuideCache.Snapshot?=null
    var player:ExoPlayer?=null;lateinit var screen:PlayerView
    lateinit var page:LinearLayout
    var playing:Station?=null
    private var reconnect:Job?=null
    var load:Job?=null;var version=0
    var mode="live"
        set(value){if(field!=value){field=value;CuratedRefresh.playbackChanged()}}
    var full=false
        set(value){if(field!=value){field=value;CuratedRefresh.playbackChanged()}}
    internal val delayCuratedNetwork get()=mode=="multi" || full || mode=="fight" && fight?.expanded==true ||
        mode=="event" || mode=="gameday" && gameDay?.quickAvailable==true || mode=="timeline" && officialGuide?.immersivePlayback==true
    var selectedGroup="All channels";var filtered=listOf<Station>();var position=0
    var query="";var groupQuery="";var stopped=false
    var pending:Job?=null
    lateinit var channels:ListView;lateinit var groups:ListView;lateinit var detail:LinearLayout
    lateinit var title:TextView;lateinit var status:TextView
    var detailsRefresh:Job?=null
    private var sportsCenter:SportsCenter?=null
    private val elitePreview get()=if(mode==SportsCenter.MODE)sportsCenter?.preview else null
    internal val centerVisible get()=sportsCenter!=null
    internal fun openSportsCenter(tab:Int){
        sportsCenter?.let{it.reopen(tab);return}
        val surface=SportsCenter(this,tab,::exitCenter)
        sportsCenter=surface
        surface.mount()
    }
    internal fun nightAlerts(){if(mode=="fight")sportsCenter?.dashboardCard(3)}
    internal fun dismissCenterForPlayback(){if(mode!=SportsCenter.MODE && centerVisible)exitCenter()}
    private fun exitCenter(){
        val center=sportsCenter?:return
        if((mode==SportsCenter.MODE || center.networkVisible) && center.backToLanding())return
        sportsCenter=null;center.detach()
        if(mode==SportsCenter.MODE)finish()
    }
    internal fun sportsPreferencesChanged(){sportsCenter?.readFavorites()}
    internal fun centerFavoritesChanged(){director.invalidate();sportsCenter?.favoritesChanged()}
    private var directoryLoad:Job?=null
    internal fun commandLineup(){
        if(mode!=SportsCenter.MODE || stopped || directoryLoad?.isActive==true)return
        val source=sources.getOrNull(active)?:return
        if(lineup.channels.isNotEmpty() && Feeds.warm(source)===lineup)return
        directoryLoad=scope.launch{
            ChannelStartup.observe(applicationContext,source){feed->
                if(!isActive || mode!=SportsCenter.MODE || stopped || isFinishing ||
                    sources.getOrNull(active)!=source || lineup===feed)return@observe
                val previous=lineup
                lineup=feed
                GuideSync.remember(source,feed)
                if(previous.guide!=feed.guide){
                    guideJob?.cancel();guideJob=null;shows=emptyMap();appliedGuideSnapshot=null
                }
                GuideSync.current(this@PlayerActivity,source)?.snapshot?.let{shows=it.entries;appliedGuideSnapshot=it}
                if(previous.channels!==feed.channels || previous.guide!=feed.guide){
                    sportsCenter?.lineupReady()
                    if(shows.isEmpty() || elitePreview!=null)refreshGuide(false)
                }
            }
        }
    }
    internal fun endDayRequests(){
        if(mode!=SportsCenter.MODE)return
        directoryLoad?.cancel();directoryLoad=null
        shortJob?.cancel();shortJob=null
        guideJob?.cancel();guideJob=null
    }
    internal val dayGuardian get()=guardianEnabled()
    internal val dayGuideLoading get()=mode==SportsCenter.MODE && guideJob?.isActive==true
    internal val dayLookingUp get()=mode==SportsCenter.MODE &&
        (directoryLoad?.isActive==true || shortJob?.isActive==true || guideJob?.isActive==true)
    internal suspend fun awaitLineupAndGuide(timeoutMs:Long=5000L){
        if(mode!=SportsCenter.MODE || stopped || isFinishing)return
        val deadline=android.os.SystemClock.elapsedRealtime()+timeoutMs
        if(lineup.channels.isEmpty()){
            commandLineup()
            val remaining=(deadline-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if(remaining>0L)withTimeoutOrNull(remaining){directoryLoad?.join()}
            if(lineup.channels.isEmpty()){
                val src=sources.getOrNull(active)
                if(src!=null){
                    val saved=ChannelStartup.saved(applicationContext,src)
                    if(saved!=null && !stopped && !isFinishing && sources.getOrNull(active)==src){
                        lineup=saved;GuideSync.remember(src,saved)
                        GuideSync.current(this@PlayerActivity,src)?.snapshot?.takeIf{it.saved>0}?.let{
                            shows=it.entries;appliedGuideSnapshot=it
                        }
                    }
                }
            }
        }
        if(lineup.channels.isNotEmpty() && shows.isEmpty()){
            if(guideJob?.isActive!=true)refreshGuide(false)
            val remaining=(deadline-android.os.SystemClock.elapsedRealtime()).coerceIn(0L,3000L)
            if(remaining>0L)withTimeoutOrNull(remaining){guideJob?.join()}
        }
    }
    override fun onCreate(state:Bundle?){super.onCreate(state);mode=intent.getStringExtra("mode")?:"live"
        val eliteDay=(intent.getBooleanExtra("elite-day",false) ||
            mode=="sports" && intent.getStringExtra("initial-sport")==SportsCatalog.DAY)
        if(eliteDay)mode=SportsCenter.MODE
        if(mode==SportsCenter.MODE){
            if(state?.containsKey("day-date")==true)intent.putExtra(ScheduleDates.EXTRA,state.getLong("day-date"))
            root();openSportsCenter(state?.getInt("sports-tab")?:if(eliteDay)SportsCenter.DAY else 0)
        }
        vault.cachedSources()?.let{startSection(it);return}
        if(mode!="sports" && mode!="timeline" && !getSharedPreferences("subscriptions",0).contains("data")){startSection(emptyList());return}
        scope.launch{
            val saved=withContext(Dispatchers.IO){runCatching{vault.get()}}
            startSection(saved.getOrElse{message("Saved subscriptions could not be opened");emptyList()})
        }
    }
    private fun startSection(saved:List<Source>){
        if(pref.contains("live-commentary") || pref.contains("audio-language"))
            pref.edit().remove("live-commentary").remove("audio-language").apply()
        val selected=pref.getInt("active",0).coerceIn(0,(saved.size-1).coerceAtLeast(0))
        val source=saved.getOrNull(selected)
        if(source==null){startPreparedSection(saved);return}
        scope.launch{
            // Warm independent local stores together. No EPG, checks or network I/O
            // are required to make an imported playlist usable.
            val history=launch(Dispatchers.IO){if(guardianEnabled())ChannelHistory.open(applicationContext)}
            val savedLineup=if(mode!="settings" && mode!="playlists")launch(Dispatchers.IO){ChannelStartup.saved(applicationContext,source)} else null
            withContext(Dispatchers.IO){runCatching{GuidePreferences.get(applicationContext,source)}}
            if(mode==SportsCenter.MODE || mode=="event")withTimeoutOrNull(2000L){savedLineup?.join()}
            history.join()
            if(!isFinishing)startPreparedSection(saved)
        }
    }
    private fun startPreparedSection(saved:List<Source>){
        sources=saved
        active=pref.getInt("active",0).coerceIn(0,(sources.size-1).coerceAtLeast(0))
        scope.launch {
            GuideSync.importProgress.collect{state->
                if(state!=null && !stopped && shows.isEmpty() && sources.getOrNull(active)==state.first){
                    guideState="Loading listings… ${state.second} programmes"
                    if(mode=="live" && ::channels.isInitialized)updateDetails()
                }
            }
        }
        scope.launch {
            GuideSync.latest.collect { update ->
                if(update!=null && sources.getOrNull(active)==update.source && lineup.channels.isNotEmpty() &&
                    GuideSync.current(this@PlayerActivity,update.source)?.snapshot===update.snapshot && appliedGuideSnapshot!==update.snapshot){
                    appliedGuideSnapshot=update.snapshot
                    guideWindowOnly=false;officialGuide?.useIndex(null)
                    if(guideNames!==update.snapshot.identities){guideNames=update.snapshot.identities;officialGuide?.updateLocals()}
                    shows=update.snapshot.entries;sportsCenter?.lineupReady();eventPlayer?.guideChanged();guideState="No current listing available";queueSportsUpdate()
                    when(mode){
                        "timeline"->officialGuide?.changed()
                        "gameday"->gameDay?.guideChanged()
                        "fight"->fight?.guideChanged()
                        "live","sports","favorites"->if(::channels.isInitialized){
                            if(query.isNotBlank())renderLists() else (channels.adapter as? BaseAdapter)?.notifyDataSetChanged()
                            updateDetails()
                        }
                    }
                    refreshProgramOverlays()
                }
            }
        }
        startGuideTicker()
        if(mode==SportsCenter.MODE){
            if(sportsCenter?.currentTab==SportsCenter.COMMAND || sportsCenter?.preview!=null)commandLineup()
        }else if(mode=="event"){
            val selected=EventRequest.find(intent.getStringExtra("event-token"))
            if(selected==null){finish();return}
            eventPlayer=EventPlayer(this,selected).also{it.start()}
        }else if(mode=="fight"){
            openMode()
            sources.getOrNull(active)?.let{src->scope.launch{
                ChannelStartup.observe(applicationContext,src){feed->
                    if(mode!="fight" || isFinishing || sources.getOrNull(active)!=src)return@observe
                    lineup=feed;GuideSync.remember(src,feed);gameDay?.guideChanged();fight?.guideChanged();refreshGuide(false)
                }
            }}
        }else if(mode=="playlists"){settings();family.authorize(this){providerSettings()}} else if(sources.isEmpty() || mode=="settings")settings() else refresh()
    }
    internal fun favoriteAction(s:Station)=if(s.key in favorites()) "Remove from Favorites" else "Add to Favorites"
    internal fun playbackMenu(){
        if(singleFullscreen()){showTools();return}
        val station=playing?:return
        choices(station.name,listOf(favoriteAction(station),"Player controls","Recent Channels","Fix program listing")){
            when(it){0->toggle(station);1->providerPlayback.standalone();2->playbackList(false);3->GuideSettings.channel(this,station)}
        }
    }
    fun fullscreenFavorite(){
        playing?.let{s->choices(s.name,listOf(favoriteAction(s))){toggle(s)}}
    }
    fun message(s:String){Toast.makeText(this,s,Toast.LENGTH_LONG).show()}
    fun root(){page=box().apply{setBackgroundColor(ink);setPadding(dp(6),dp(4),dp(6),dp(4))};setContentView(page)}
    override fun onConfigurationChanged(config:android.content.res.Configuration){
        super.onConfigurationChanged(config)
        if(isHandheld() && mode=="settings")settings()
    }
    fun settings(){release();mode="settings";root();page.setPadding(0,0,0,0)
        page.addView(SignatureSettings(this,::openSetting),-1,-1)
    }
    private val family by lazy{FamilyRestrictions(this)}
    private fun allowed(s:Station)= !family.enabled || (!family.blocked(s) && !family.blocked(stationIndex()[s.key]?:s))
    private fun settingLineup(next:(List<Station>)->Unit){
        val src=sources.getOrNull(active)?:return message("Add a playlist first.")
        scope.launch{
            val rows=withContext(Dispatchers.IO) {
                runCatching {
                    (ChannelStartup.saved(applicationContext,src)?:ChannelStartup.fresh(applicationContext,src)).channels
                }.getOrNull()
            }
            if (sources.getOrNull(active) != src || isFinishing) return@launch
            if(rows==null)message("Could not read the active playlist.") else next(rows)
        }
    }
    private fun pickRestrictions(categories:Boolean,visibility:Boolean=false)=settingLineup{rows->
        val names=if(categories)rows.map{it.group}.distinct().sorted() else rows.map{it.name}
        val field=EditText(this).apply{hint="Filter "+if(categories)"categories" else "channels"}
        val list=ListView(this);val col=box();col.addView(field);col.addView(list,LinearLayout.LayoutParams(-1,dp(300)))
        var indices=emptyList<Int>()
        fun rebuild(){
            val term=field.text.toString()
            indices=names.indices.filter{names[it].contains(term,true)}
            val hidden=pref.getStringSet("hidden-channels",emptySet()).orEmpty()
            list.adapter=android.widget.ArrayAdapter(this,android.R.layout.simple_list_item_multiple_choice,indices.map{names[it]})
            list.choiceMode=ListView.CHOICE_MODE_MULTIPLE
            indices.forEachIndexed{pos,i->list.setItemChecked(pos,when{visibility->rows[i].key in hidden;categories->family.blockedGroup(names[i]);else->family.channelLocked(rows[i])})}
        }
        rebuild()
        field.addTextChangedListener(object:android.text.TextWatcher{
            override fun afterTextChanged(s:android.text.Editable?){rebuild()}
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
        })
        list.setOnItemClickListener{_,_,pos,_->val i=indices[pos];val checked=list.isItemChecked(pos)
            if(visibility){val hidden=pref.getStringSet("hidden-channels",emptySet()).orEmpty()
                pref.edit().putStringSet("hidden-channels",if(checked)hidden+rows[i].key else hidden-rows[i].key).apply()
                refreshHiddenChannels()}
            else if(categories)family.restrictGroup(names[i],checked) else family.restrict(rows[i],checked)
        }
        AlertDialog.Builder(this).setTitle(if(visibility)"Hidden channels" else "Restricted "+if(categories)"categories" else "channels").setView(col).setPositiveButton("Done",null).show()
    }
    private fun openSetting(index:Int){
        fun destination(name:String){startActivity(android.content.Intent(this,PlayerActivity::class.java).putExtra("mode",name))}
        fun size(){val options=listOf("Compact","Standard","Large");val cur=pref.getString("guide-type","Standard")
            AlertDialog.Builder(this).setTitle("TV Guide text size").setSingleChoiceItems(options.toTypedArray(),options.indexOf(cur)){d,i->pref.edit().putString("guide-type",options[i]).apply();d.dismiss()}.setNegativeButton("Cancel",null).show()}
        val scale=listOf("Fit","Fill","Stretch")
        when(index){
            0->family.authorize(this){providerSettings()}
            1->choices("Player",listOf("Playback buffer • ${pref.getInt("buffer",15)} seconds","MultiView settings & saved layouts","Provider, recording & backup options","Playback engine information","Guardian Pro recovery • "+(if(guardianEnabled())"On" else "Off"),"Guardian Pro 3.0 Activity Center","Sports Command Center","Sports Director Notification Preferences","Audio tracks")+(if(application is LinkHost)listOf("Score Cinema LINK") else emptyList())){when(it){
                9->family.authorize(this){LinkButton.client(this)?.open(this,-1)}
                5->providerPlayback.activity();6->director.desk.open();7->director.desk.preferences();8->manualTracks.menu()
                0->choices("Playback buffer",listOf("5 seconds","15 seconds","30 seconds")){i->pref.edit().putInt("buffer",listOf(5,15,30)[i]).apply()}
                1->destination("multi");2->family.authorize(this){providerSettings()}
                4->{val next=!guardianEnabled();pref.edit().putBoolean("guardian-pro-recovery",next).apply();message("Guardian Pro "+(if(next)"enabled" else "disabled"))}
                else->AlertDialog.Builder(this).setTitle("Player").setMessage("AndroidX Media3 uses available device decoders and built-in playback recovery. MultiView recovers each stream independently.").setPositiveButton("OK",null).show()
            }}
            2->choices("Display",listOf("Default video aspect ratio","Stacked MultiView scaling","TV Guide text size")){i->
                if(i==2)size() else choices(if(i==0)"Video aspect ratio" else "Two-screen scaling",scale){n->
                    if(i==0)pref.edit().putInt("video-aspect",listOf(0,4,3)[n]).apply()
                    else pref.edit().putString("stacked-scaling",StackedScaling.values()[n].name).apply()}
            }
            3->choices("Audio",listOf("Select MultiView audio window","Audio tracks")){
                if(it==0)destination("multi") else manualTracks.menu()
            }
            4->choices("TV Guide",listOf("Text size • "+pref.getString("guide-type","Standard"),"Guide source","Refresh EPG","Open TV Guide · Pacific time","EPG Sync & Repair")){when(it){0->size();1->family.authorize(this){sources.getOrNull(active)?.let{sourceForm(it.xtream,it)}?:providerSettings()};2->refreshFromSettings();3->destination("timeline");4->GuideSettings.open(this)}}
            5->family.manage(this){categories->pickRestrictions(categories)}
            6->choices("Favorites",listOf("Manage saved channels","Sorting")){if(it==0)destination("favorites") else choices("Favorites order",listOf("Custom order","Name A–Z","Channel number")){order->pref.edit().putInt("favorites-sort",order).apply()}}
            7->choices("Channel Options",listOf("Local TV Market • "+pref.getString("market-name","Choose ZIP code"),"Hidden channels","Live TV channel order","Manage custom groups")){when(it){
                0->LocalMarket.edit(this);1->pickRestrictions(false,true)
                2->choices("Live TV order",listOf("Provider order","Name A–Z","Channel number")){order->pref.edit().putInt("channel-order",order).apply()}
                3->destination("live")
            }}
            8->CacheMaintenance.open(this)
            9->refreshFromSettings()
            10->startActivity(android.content.Intent(this,ApplicationUpdates::class.java))
            11->AlertDialog.Builder(this).setIcon(R.drawable.platinum_foreground).setTitle("About Score Cinema").setMessage("Version ${BuildConfig.VERSION_NAME}\n${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}\nYOUR ENTERTAINMENT. YOUR CHOICE.\n\nWeather: Open-Meteo. AndroidX Media3 and OkHttp: Apache License 2.0. jsoup: MIT.").setNeutralButton("Artwork credits"){_,_->AlertDialog.Builder(this).setTitle("Sports Highlights artwork").setMessage(assets.open("SPORTS-BANNER-CREDITS.txt").bufferedReader().use{it.readText()}).setPositiveButton("Close",null).show()}.setPositiveButton("Close",null).show()
        }
    }
    private fun refreshFromSettings(){
        val src=sources.getOrNull(active)?:return message("No active playlist.")
        val dialog=AlertDialog.Builder(this).setTitle("Refresh EPG").setMessage("Refreshing guide data…").setPositiveButton("Close",null).show()
        scope.launch{val result=try{GuideSync.refreshSummary(src,GuideSync.refresh(this@PlayerActivity,src).await())}
            catch(e:CancellationException){throw e}catch(_:Exception){GuideSync.failureMessage(src)}
            if(dialog.isShowing)dialog.setMessage(result) else message(result)}
    }

    fun providerSettings(){release();mode="providers";root();val sc=ScrollView(this);page.addView(sc);val col=box();sc.addView(col)
        col.addView(label("Subscriptions",23f))
        if(sources.isNotEmpty()){
            col.addView(action("Refresh active playlist"){mode="live";refresh(sources[active],true)})
            col.addView(action("Provider connection information"){
                val src=sources[active]
                scope.launch{val counters=withContext(Dispatchers.IO){runCatching{Feeds.accountCounters(src)}.getOrNull()}
                    AlertDialog.Builder(this@PlayerActivity).setTitle(src.displayHost()).setMessage("Provider limit: "+(counters?.maximum?.toString()?:"Unavailable")+"\nActive connections: "+(counters?.active?.toString()?:"Unavailable")).setPositiveButton("Close",null).show()}
            })
        }
        sources.forEachIndexed{i,s->col.addView(action((if(i==active)"●  " else "")+s.displayHost()){active=i;pref.edit().putInt("active",i).apply();mode="live";refresh()})}
        if(sources.isNotEmpty())col.addView(action("Edit active subscription • guide & stream limit"){sourceForm(sources[active].xtream,sources[active])})
        col.addView(action("Add M3U playlist"){sourceForm(false)})
        col.addView(action("Add Xtream Codes subscription"){sourceForm(true)})
        col.addView(action("Playback buffer • ${pref.getInt("buffer",15)} seconds"){choices("Playback buffer",listOf("5 seconds","15 seconds","30 seconds")){pref.edit().putInt("buffer",listOf(5,15,30)[it]).apply();settings()}})
        col.addView(action("Local TV Market • "+pref.getString("market-name","Choose ZIP code")){LocalMarket.edit(this)})
        col.addView(action("Clear Cache"){CacheMaintenance.open(this)})
        col.addView(action("Application Updates"){startActivity(android.content.Intent(this,ApplicationUpdates::class.java))})
        col.addView(action("Recording folder • internal or USB"){document(51)})
        col.addView(action("Recordings"){recordings()})
        col.addView(action("Back up subscriptions & settings"){document(52)})
        col.addView(action("Restore backup"){document(53)})
        if(sources.isNotEmpty())col.addView(action("Remove active subscription"){AlertDialog.Builder(this).setMessage("Remove this subscription from this device?").setNegativeButton("Cancel",null).setPositiveButton("Remove"){_,_->sources=sources.filterIndexed{i,_->i!=active};vault.put(sources);active=0;pref.edit().putInt("active",0).apply();settings()}.show()})
    }
    fun choices(name:String,items:List<String>,fn:(Int)->Unit){AlertDialog.Builder(this).setTitle(name).setItems(items.toTypedArray()){_,i->fn(i)}.setNegativeButton("Cancel",null).show()}
    fun sourceForm(x:Boolean,existing:Source?=null){
        val col=box();fun field(h:String,secret:Boolean=false)=EditText(this).apply{hint=h;isSingleLine=true;if(secret)inputType=129;col.addView(this)}
        val url=field(if(x)"Server URL (https://…)" else "M3U playlist URL");val user=if(x)field("Username") else null;val pass=if(x)field("Password",true) else null;val epg=field("XMLTV URL (optional)");val lim=field("Provider connection limit");lim.inputType=2;lim.hint="Auto • optional lower device limit"
        url.setText(existing?.url);user?.setText(existing?.user);pass?.setText(existing?.pass);epg.setText(existing?.guide)
        lim.setText(existing?.limit?.takeIf{it>0}?.toString()?:"")
        val dialog=AlertDialog.Builder(this).setTitle(if(x)"Xtream Codes" else "M3U playlist").setView(ScrollView(this).apply{addView(col)}).setNegativeButton("Cancel",null).setPositiveButton("Connect",null).create()
        dialog.show();dialog.getButton(-1).setOnClickListener{
            val s=Source(url.text.toString().trim(),user?.text?.toString()?.trim().orEmpty(),pass?.text?.toString().orEmpty(),epg.text.toString().trim(),lim.text.toString().toIntOrNull()?.coerceIn(1,16)?:0)
            if(!s.url.matches(Regex("https?://.+")) || (x && (s.user.isEmpty()||s.pass.isEmpty()))){url.error="Enter the provider URL and required login";return@setOnClickListener}
            dialog.dismiss();refresh(if(existing==null)s else s.copy(favoritesId=existing.favoritesId.ifBlank{sourceKey(existing)}),existing!=null)
        }
    }
    private fun prepareCatalog(raw:Lineup):Triple<Lineup,Map<String,List<Station>>,FavoriteIndex>{
        val hidden=pref.getStringSet("hidden-channels",emptySet()).orEmpty()
        val order=pref.getInt("channel-order",0)
        return CatalogIndexes.get(raw,hidden,order).also{prepared->
            val stations=prepared.first.channels
            if(mode=="sports" && stations.size<=128 && SportsDirectory.find(stations)==null)
                SportsDirectory.remember(stations,SportsIndex(stations))
        }
    }
    private fun applyCatalog(source:Source,data:Triple<Lineup,Map<String,List<Station>>,FavoriteIndex>,complete:Boolean=true){
        val (feed,groups,fav)=data
        groupedFor=feed.channels;categoryIndex=groups;keyedStations=fav.byKey
        favoriteIndex=fav;favoriteStations=feed.channels;lineup=feed
        if(complete)library()?.migrate()
    }
    fun refresh(adding:Source?=null,editing:Boolean=false){
        val source=adding?:sources.getOrNull(active)?:return settings()
        val token=++version
        reconnect?.cancel();reconnect=null
        load?.cancel();guideJob?.cancel();lastGuideAttempt=0
        val openingBrowser=adding==null && !::page.isInitialized && (mode=="sports" || mode=="timeline")
        channelPlaces.clear();release()
        if(!openingBrowser)root()
        load=scope.launch{
            var published=false
            var partial=false
            var loadingLabel:android.widget.TextView?=null
            try{
                if(adding!=null || vault.cachedSources()?.getOrNull(active)!=source)withContext(Dispatchers.IO){runCatching{GuidePreferences.get(applicationContext,source)}}
                if(version!=token)return@launch
                val warm=if(adding==null)Feeds.warm(source) else null
                val memory=if(adding==null)warm?:Feeds.lastKnown(source) else null
                if(memory==null && adding==null && mode=="timeline" && lineup.channels.isEmpty() && pref.getString("guide-category-"+sourceKey(source),"")=="Local"){
                    val market=pref.getString("market-name","").orEmpty()
                    val local=withContext(Dispatchers.IO){LocalDirectory.ordered(LocalDirectory.read(this@PlayerActivity,sourceKey(source)),market)}
                    if(local.isNotEmpty() && !stopped && version==token)timeline(LocalDirectory.display(local))
                }
                val cached=if(adding==null)memory?:ChannelStartup.saved(applicationContext,source) else null
                if(cached==null && officialGuide?.displayOnly!=true){
                    if(!::page.isInitialized)root()
                    page.addView(label("Connecting to provider…",20f).also{loadingLabel=it})
                }
                val canPage=adding==null && cached==null && mode=="live" && pref.getInt("channel-order",0)==0
                val progress:(Int)->Unit={n->loadingLabel?.post{
                    if(token==version && !published && !stopped)loadingLabel?.text="Importing $n channels…"
                }}
                val raw=cached?:when{
                    adding!=null->runInterruptible(Dispatchers.IO){Feeds.openLineup(source,true,progress)}
                    !canPage->ChannelStartup.fresh(applicationContext,source,progress)
                    else->ChannelStartup.fresh(applicationContext,source,progress){prefix->
                        val pageData=withContext(Dispatchers.Default){prepareCatalog(prefix)}
                        if(token==version && !published && !stopped && mode=="live" && pageData.first.channels.isNotEmpty()){
                            partial=true;applyCatalog(source,pageData,false);guide()
                        }
                    }
                }
                val ready=if(cached!=null)
                    CatalogIndexes.peek(raw,pref.getStringSet("hidden-channels",emptySet()).orEmpty(),pref.getInt("channel-order",0)) else null
                val data=ready?:withContext(Dispatchers.Default){prepareCatalog(raw)}
                if(version!=token)return@launch
                if(adding!=null){
                    val all=if(editing)sources.toMutableList().apply{set(active,source)} else sources+source
                    withContext(Dispatchers.IO){vault.put(all)}
                    sources=all;if(!editing)active=all.lastIndex
                    pref.edit().putInt("active",active).apply();mode="live"
                }
                // A warm Guide must open with its existing snapshot. Starting with empty
                // identities otherwise launches category classification twice before a frame.
                // Shared guide matching uses the complete playlist, not the filtered browsing view.
                GuideSync.remember(source,raw)
                val openingGuide=if(adding==null)GuideSync.current(this@PlayerActivity,source)?.snapshot?.takeIf{it.saved>0} else null
                appliedGuideSnapshot=openingGuide
                guideNames=openingGuide?.identities.orEmpty();shows=openingGuide?.entries.orEmpty();shortRequests.clear();if(!partial)playing=null
                if(openingGuide!=null){guideWindowOnly=false;lastGuideAttempt=openingGuide.saved}
                guideState=if(openingGuide!=null)"No current listing available" else "Loading listings…"
                applyCatalog(source,data);published=true
                if(partial){if(mode=="live" && ::channels.isInitialized)renderLists()}else openMode()
                if(openingGuide==null || mode!="timeline")refreshGuide(false)
                if(warm!=null)return@launch
                val fresh=if(cached==null)raw else ChannelStartup.fresh(applicationContext,source)
                if(version!=token)return@launch
                if(cached!=null && (fresh.channels!==raw.channels || fresh!=raw)){
                    val update=withContext(Dispatchers.Default){prepareCatalog(fresh)}
                    val anchor=filtered.getOrNull(position)
                    GuideSync.remember(source,fresh)
                    applyCatalog(source,update)
                    when(mode){
                        "live"->if(::channels.isInitialized){
                            if(sportsBrowser)reindexSports() else{
                                if(anchor!=null)position=BrowserPosition.resolve(groupsMap()[selectedGroup].orEmpty(),anchor.key,position)
                                renderLists()
                            }
                        }
                        "timeline"->officialGuide?.updateLocals()
                        "gameday"->gameDay?.guideChanged()
                        "fight"->fight?.guideChanged()
                    }
                    if(fresh.guide!=raw.guide){
                        guideJob?.cancel();guideWindowOnly=false;officialGuide?.useIndex(null)
                        appliedGuideSnapshot=null;shows=emptyMap();guideNames=emptyMap();guideState="Loading listings…"
                        guideChanged();refreshGuide(false)
                    }
                }
                if(adding!=null)withContext(Dispatchers.IO){PlaylistCache.write(applicationContext,source,fresh)}
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(!published && !partial && officialGuide?.displayOnly!=true){
                    if(adding==null && mode=="live" && e is java.io.IOException){
                        loadingLabel?.text="Could not load subscription. Check the URL, login and network."
                        reconnect=ChannelStartup.listen(applicationContext,scope){
                            if(!stopped && !isFinishing && token==version && mode=="live" && sources.getOrNull(active)==source)refresh()
                        }
                    }else settings()
                }
                val safe=e.message?.takeIf{it.matches(Regex("HTTP [0-9]+|Provider rejected login|No playable channels"))}
                message(safe?:if(partial && !published)"Playlist interrupted. Showing the channels received." else if(published)"Playlist refresh unavailable. Showing saved channels." else "Could not load subscription. Check the URL, login and network.")
            }
        }
    }
    private fun reindexSports(){
        val stations=lineup.channels
        sportsWork?.cancel()
        sportsWork=scope.launch{
            val cache=withContext(Dispatchers.Default){(SportsDirectory.find(stations) ?: SportsDirectory.remember(stations,SportsIndex(stations))).index}
            val guide=shows;val events=sportsEvents
            val index=withContext(Dispatchers.Default){cache.update(guide,System.currentTimeMillis(),events=events,owner=sportsOwner)}
            if(lineup.channels!==stations)return@launch
            sportsCache=cache;indexedSports=stations;sportsIndex=index
            if(mode=="live" && sportsBrowser && ::channels.isInitialized){
                if(selectedGroup !in index)selectedGroup=SportsCatalog.ALL
                val anchor=filtered.getOrNull(position)
                if(anchor!=null)position=BrowserPosition.resolve(index[selectedGroup].orEmpty(),anchor.key,position)
                renderLists()
            }
            sportsWork=null;queueSportsUpdate()
        }
    }
    private var guideJob:Job?=null
    private var lastGuideAttempt=0L
    private var guideWindowOnly=false
    internal fun restoreGuideSnapshot(){
        guideWindowOnly=false
        guideJob?.cancel()
        refreshGuide(false,allowIndex=false)
    }
    private fun refreshGuide(manual:Boolean,allowIndex:Boolean=true){
        val source=sources.getOrNull(active)?:return
        val feed=lineup;val token=version
        if(guideJob?.isActive==true)return
        guideJob?.cancel();lastGuideAttempt=System.currentTimeMillis()
        if(manual)shortRequests.clear()
        guideJob=scope.launch{
            val identity=withContext(Dispatchers.IO){runCatching{GuideSync.cacheIdentity(applicationContext,source,feed.guide)}.getOrNull()}
            if(token!=version || sources.getOrNull(active)!=source)return@launch
            if(identity==null){guideState="EPG settings unavailable. Open EPG Sync & Repair.";updateDetails();return@launch}
            fun stillCurrent()=token==version && sources.getOrNull(active)==source && lineup.guide==feed.guide &&
                identity==runCatching{GuideSync.cacheIdentity(this@PlayerActivity,source,feed.guide)}.getOrNull()
            if(!stillCurrent())return@launch
            val cache=GuideCache(cacheDir,identity)
            fun publish(entries:Map<String,List<Show>>,state:String){
                if(!stillCurrent())return
                shows=entries;guideState=state;queueSportsUpdate();sportsCenter?.lineupReady()
                if(mode=="live" && ::channels.isInitialized){
                    if(query.isNotBlank())renderLists() else (channels.adapter as? BaseAdapter)?.notifyDataSetChanged()
                    updateDetails();requestShort()
                }else guideChanged()
            }
            if(!manual && feed.guide.isBlank() && !runCatching{GuideSync.hasGuide(applicationContext,source,feed.guide)}.getOrDefault(true)){
                guideState="No current listing available"
                if(mode=="live" && ::channels.isInitialized){updateDetails();requestShort()}
                return@launch
            }
            if(!manual && (shows.isEmpty() || !allowIndex)){
                fun sharedSnapshot()=GuideSync.current(this@PlayerActivity,source)?.snapshot
                    ?.takeIf{it.saved>0 && it.entries.values.any{events->events.isNotEmpty()}}
                val known=sharedSnapshot()
                val diskIndex=if(allowIndex && known==null && mode=="timeline" && officialGuide!=null)
                    withContext(Dispatchers.IO){
                        val index=GuideListingIndex(applicationContext,identity)
                        try{index.metadata(System.currentTimeMillis(),cache.revision())?.let{index to it}}
                        catch(_:android.database.sqlite.SQLiteException){null}
                    } else null
                if(!stillCurrent())return@launch
                // A recovered snapshot may arrive while the index or disk cache is being read.
                // Recheck memory after each suspension so a stale empty cache cannot cover it.
                val current=sharedSnapshot()
                if(diskIndex!=null && current==null && mode=="timeline" && officialGuide!=null){
                    val (index,metadata)=diskIndex
                    guideWindowOnly=true
                    guideNames=metadata.identities;guideState="No current listing available"
                    officialGuide?.updateLocals();officialGuide?.useIndex(index)
                    if(!GuideSync.due(this@PlayerActivity,source)){lastGuideAttempt=metadata.saved;return@launch}
                }else{
                    val disk=current?:withContext(Dispatchers.IO){cache.read(System.currentTimeMillis())}
                    if(!stillCurrent())return@launch
                    val shared=sharedSnapshot()
                    val cached=shared?:disk?.takeIf{it.saved>0 && it.entries.values.any{events->events.isNotEmpty()}}
                    if(cached!=null){
                        guideWindowOnly=false;officialGuide?.useIndex(null)
                        guideNames=cached.identities;officialGuide?.updateLocals();publish(cached.entries,"No current listing available")
                        if(shared==null)GuideSync.adopt(this@PlayerActivity,source,feed,cached,identity)
                        if(shared==null && mode=="timeline")GuideSync.index(applicationContext,identity,cached)
                        if(!GuideSync.due(this@PlayerActivity,source)){lastGuideAttempt=cached.saved;return@launch}
                    }
                }
            }
            if(!manual && !GuideSync.due(this@PlayerActivity,source)){
                if(shows.isEmpty())guideState="No current listing available"
                updateDetails();return@launch
            }
            try{
                val refreshed=GuideSync.refresh(this@PlayerActivity,source,automatic=!manual).await()
                if(manual && stillCurrent())message(GuideSync.refreshSummary(source,refreshed))
            }catch(e:CancellationException){throw e}catch(_:Exception){
                if(stillCurrent()){
                    guideState="Guide unavailable";if(manual)message(GuideSync.failureMessage(source));updateDetails();requestShort()
                }
            }
        }
    }
    fun playable(url:String):MediaItem{
        val b=MediaItem.Builder().setUri(url)
        if(lineup.channels.size==1 && lineup.channels[0].name=="Live stream")b.setMimeType(MimeTypes.APPLICATION_M3U8)
        return b.build()
    }
    override fun onNewIntent(next:Intent){
        super.onNewIntent(next)
        if(!next.getBooleanExtra("fight-watch",false))return
        val id=next.getStringExtra("fight-id")?:return
        if(player!=null && singleLive && !stopped && (singleFullscreen() || mode=="live")){
            fightAlerts.notification(id)
        }else{
            startActivity(Intent(next).apply{flags=flags and Intent.FLAG_ACTIVITY_SINGLE_TOP.inv()})
        }
    }
    internal fun fightNoticeVisible()=fightAlerts.visible
    internal fun filterFightNotice()=fightAlerts.filter()
    internal fun directorReady()=!centerVisible && singleFullscreen() && !toolsOpen && playbackDialog==null &&
        !stopped && !isFinishing && ::screen.isInitialized && !screen.isControllerFullyVisible && retry?.isActive!=true
    internal fun directorStation()=singleGuardianRoute?.station?:playing
    internal fun eventSession()=eventPlayer
    internal fun directorMatch()=director.switcher.current()?:eventPlayer?.matchForDirector()?:elitePreview?.game?:gameDay?.matchForDirector()
    private var teamHighlightsBack:(()->Unit)?=null
    internal fun directorHighlights(selection:TeamHighlights?=null,back:(()->Unit)?=null){
        val origin=currentFocus
        teamHighlightsBack=if(origin==null)back else {
            {
                back?.invoke()
                val tag=origin.tag
                origin.post {
                    if(origin.isShown)origin.requestFocus()
                    else if(tag is String)window.decorView.findViewWithTag<View>(tag)?.requestFocus()
                }
                Unit
            }
        }
        startActivityForResult(HighlightsActivity.launchIntent(this,selection),966)
    }
    internal fun openDirectorGame(request:EventRequest){
        release()
        request.open(this)
    }
    private var rankedScope:String?=null
    private val rankedGames=mutableMapOf<String,String>()
    private var rankedScores=emptyMap<String,Match>()
    private var rankedFeed:Job?=null
    private var watchedLeagues=emptySet<String>()
    private fun observeRanked(){
        if(rankedScope==null || stopped || mode!="multi")return
        val leagues=rankedActiveIds().map{it.substringBefore('/')}.filterTo(linkedSetOf()){it in Scoreboards.feeds}
        if(leagues==watchedLeagues && rankedFeed?.isActive==true)return
        rankedFeed?.cancel();watchedLeagues=leagues
        if(leagues.isEmpty()){rankedScores=emptyMap();return}
        rankedFeed=scope.launch{
            delay(250)
            val store=withContext(Dispatchers.IO){ScheduleStore(cacheDir)}
            val now=System.currentTimeMillis()
            store.observe(now,leagues,leagues){slate,pending->
                val activeIds=rankedActiveIds()
                val fresh=slate.events.filter{it.id in activeIds}.associateBy{it.id}
                rankedScores=if(pending)rankedScores.filterKeys{it in activeIds}+fresh else fresh
                for((slot,station) in assigned){
                    val g=rankedGames[station.key]?.let{rankedScores[it]}?:continue
                    val pane=tileViews.getOrNull(slot)?:continue
                    pane.contentDescription="Screen "+(slot+1)+" • "+station.name+" • "+GuardianPro.score(g)
                }
            }
        }
    }
    internal fun directorCategory()=when{
        mode=="multi"->rankedScope
        mode=="gameday"->gameDay?.rankedCategory()
        mode=="live" && sportsBrowser && selectedGroup in SportsCatalog.labels->selectedGroup
        else->null
    }
    internal fun rankedActiveIds()=assigned.values.mapNotNull{rankedGames[it.key]}.toSet()
    internal fun rankedReplacement(slot:Int,row:AirPick){
        if(stopped || mode!="multi" || slot !in tileViews.indices || !director.current(row) ||
            row.pick.game.id in rankedActiveIds() || assigned.values.any{it.url==row.station.url}){
            message("Coverage changed or already playing");return
        }
        val old=assigned[slot]?.key
        attach(slot,row.station)
        if(assigned[slot]?.key==row.station.key){
            if(old!=null)rankedGames.remove(old)
            rankedGames[row.station.key]=row.pick.game.id
            rankedScores=rankedScores+(row.pick.game.id to row.pick.game)
            observeRanked()
        }
    }
    internal fun openDirectorGrid(items:List<AirPick>,category:String){
        val stations=items.map{it.station}
        release()
        GuardianActivity.note(GuardianActivity.Signal.GRID)
        startActivity(android.content.Intent(this,PlayerActivity::class.java).putExtra("mode","multi")
            .putStringArrayListExtra("director-grid",ArrayList(stations.map{it.key}))
            .putStringArrayListExtra("director-events",ArrayList(items.map{it.pick.game.id}))
            .putExtra("director-category",category)
            .putExtra("director-expiry",items.minOf{minOf(it.feed.until?:Long.MAX_VALUE,it.pick.game.verifiedAt+GuardianPro.FRESH_MS)})
            .putExtra("director-selected",System.currentTimeMillis()))
    }
    internal val health by lazy{GuardianHealth(this)}
    internal val director by lazy{SportsDirector(this)}
    internal val providerPlayback by lazy{ProviderPlayback(this)}
    internal fun returnToGame(){hideOverlay();director.returnToGame()}
    internal fun resetWatch(){watch.resetSample()}
    internal fun resetBlackWatch(){watch.resetBlack()}
    internal fun verifiedScore()=director.switcher.current()?.let{GuardianPro.score(it)}?:eventPlayer?.score()?:elitePreview?.game?.let{GuardianPro.score(it)}?:gameDay?.score()?:director.game()?.let{GuardianPro.score(it)}.orEmpty()
    private val lowMemoryDevice by lazy{
        getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice==true ||
            Runtime.getRuntime().maxMemory()<=160L*1024*1024
    }
    private fun isMeteredOrCellular():Boolean = runCatching{
        val cm=getSystemService(android.net.ConnectivityManager::class.java)?:return@runCatching false
        if(cm.isActiveNetworkMetered)return@runCatching true
        val caps=cm.getNetworkCapabilities(cm.activeNetwork)?:return@runCatching false
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
            !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)
    fun engine(live:Boolean=false,buffered:Boolean=false,station:Station?=null):ExoPlayer {
        val configured=pref.getInt("buffer",15)
        val sec=1000*if(station!=null && buffered && guardianEnabled()){
            ChannelHistory.open(applicationContext);ChannelHistory.bufferSeconds(station.key,configured)
        }else configured
        val metered=live && isMeteredOrCellular()
        val minBuf=if(metered)maxOf(sec,25_000) else sec
        val ceiling=when{
            metered->maxOf(sec*2,30_000)
            live && lowMemoryDevice->maxOf(sec,20_000)
            else->sec*2
        }
        val playMs=if(metered)3_000 else if(live)350 else 700
        val rebufMs=if(metered)6_000 else if(live)1000 else 1800
        val builder=if(live) ExoPlayer.Builder(this,DefaultRenderersFactory(this).setEnableDecoderFallback(true)) else ExoPlayer.Builder(this)
        val base=OkHttpDataSource.Factory(Feeds.http).setUserAgent("NiteOwlTV/1.0")
        return builder.setMediaSourceFactory(DefaultMediaSourceFactory(base).apply{if(live)setLoadErrorHandlingPolicy(MultiStreamErrors())})
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS).setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(minBuf,ceiling,playMs,rebufMs)
                .apply{if(live && lowMemoryDevice)setTargetBufferBytes(24*1024*1024).setPrioritizeTimeOverSizeThresholds(false)}.build()).build()
    }
    private var eventPlayer:EventPlayer?=null
    @Volatile private var cachedHidden:Set<String>?=null
    @Volatile private var hiddenListenerRegistered=false
    private val hiddenListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(key==null || key=="hidden-channels")cachedHidden=null
    }
    private fun hiddenChannels():Set<String>{
        if(!hiddenListenerRegistered){
            hiddenListenerRegistered=true
            pref.registerOnSharedPreferenceChangeListener(hiddenListener)
        }
        return cachedHidden?:pref.getStringSet("hidden-channels",emptySet()).orEmpty().toSet().also{cachedHidden=it}
    }
    internal fun refreshHiddenChannels(){cachedHidden=null}
    internal fun eventAllowed(s:Station)=s.key !in hiddenChannels() && allowed(s)
    internal fun eventAllowedPredicate():(Station)->Boolean{
        val hidden=hiddenChannels()
        val policy=FamilyRestrictions(this)
        return {s->s.key !in hidden && !policy.blocked(s)}
    }
    private var retry:Job?=null
    private var streamWatch:Job?=null
    private var watch=WindowRecovery()
    private var failedUrl:String?=null
    private var recoveryAt:Long?=null
    internal fun recoveringEvent(start:Long){recoveryAt=start}
    private var tuneStarted:Long?=null
    private var retryPrompt:AlertDialog?=null
    private var selectedLiveKey:String?=null
    internal var singleLive=true;private set
    internal var replayListing:Show?=null;private set
    private var singleHistory=MultiRouteRecovery()
    private var singleRecoveryPending=false
    private val guardianReliability=GuardianReliability()
    private var singleGuardian=GuardianAttempt()
    private var singleGuardianRoute:GuardianPro.Route?=null
    private fun guardianEnabled()=pref.getBoolean("guardian-pro-recovery",true)
    internal suspend fun guardianAlternative(original:Station,uri:String,attempt:GuardianAttempt,history:MultiRouteRecovery,occupied:Set<String> = emptySet()):GuardianPro.Route?{
        if(!guardianEnabled())return null
        val channels=lineup.channels;val listings=shows
        val rankedId=if(mode=="multi")rankedGames[original.key] else null
        val locked=if(rankedId!=null)rankedScores[rankedId] else if(mode!="multi" && playing?.key==original.key)
            director.switcher.current()?:eventPlayer?.matchForDirector()?:elitePreview?.game?:gameDay?.matchForDirector() else null
        val card=if(mode=="fight" && locked==null)fight?.playingFight() else null
        if(rankedId!=null && locked==null || locked==null && card==null && !attempt.canSwitch())return null
        val wall=System.currentTimeMillis();val now=android.os.SystemClock.elapsedRealtime()
        val (current,routes)=withContext(Dispatchers.Default){
            val current=if(original.url==uri)original else channels.firstOrNull{it.url==uri}?:original
            if(locked!=null || card!=null){
                val feeds=if(locked!=null)EventCoverage.matching(locked,channels,listings,wall,true,mode!="multi",guardianReliability::score)
                    else FightData.broadcasts(requireNotNull(card),channels,listings,wall)
                val prior=feeds.firstOrNull{it.station.url==uri && it.current}
                val matches=if(prior==null && (locked==null || mode=="multi"))emptyList() else feeds
                    .filter{it.current && it.station.url!=uri && (prior==null || EventCoverage.compatible(prior.segment,it.segment))}
                return@withContext current to matches.map{GuardianPro.Route(it.station,it.until)}
            }
            // Seeing a score on a manually tuned channel does not opt it into event routing.
            current to GuardianPro.routes(original,uri,channels,listings,wall).filter{it.until==null}
                .sortedWith(compareByDescending<GuardianPro.Route>{guardianReliability.score(it.station.key)}
                    .thenByDescending{GuardianPro.qualityRank(it.station)})
        }
        if(lineup.channels!==channels || shows!==listings || !guardianEnabled())return null
        attempt.fail(current.key,now);guardianReliability.record(current.key,false)
        return routes.firstOrNull{it.station.url !in occupied && eventAllowed(it.station) && attempt.eligible(it.station.key,now) &&
            ((locked==null && card==null) || attempt.unused(it.station.key)) && history.eligible(it.station.url,now) && !GuardianPro.expired(it,System.currentTimeMillis())}
    }
    internal val manualTracks by lazy {ManualTracks(this)}
    internal fun audioStation(p:ExoPlayer):Station?=if(player===p)directorStation()
        else tiles.entries.firstOrNull{it.value===p}?.key?.let{tileSession(it)?.route}
    // A tuning request may be a preview, a failed load or an archive. Only rendered
    // live video promoted to fullscreen belongs in the playback menu.
    private var renderedSingle:Station?=null
    private val recentMenuKey get()="fullscreen-recent-v1-"+sources.getOrNull(active)?.reservationKey()
    internal fun watchedChannels()=pref.getString(recentMenuKey,null).orEmpty().split(',').filter{it.isNotEmpty()}
    private fun recordWatched(station:Station){
        if(stopped || isFinishing)return
        val keys=watchedChannels()
        if(keys.firstOrNull()==station.key)return
        val watched=PlaybackChannels.watched(keys,station.key)
        // Keep the independent browser history and its existing retention policy.
        val history=(listOf(station.key)+recent().filter{it!=station.key}).take(60)
        pref.edit().putString(recentMenuKey,watched.joinToString(","))
            .putString("recent",history.joinToString(",")).apply()
    }
    internal fun videoFrame(ex:ExoPlayer){
        if(ex!==player || !singleLive)return
        renderedSingle=directorStation()
        noteFullscreenPlayback()
    }
    internal fun noteFullscreenPlayback(){
        val station=renderedSingle?:return
        if(singleLive && singleFullscreen() && station.key==directorStation()?.key && player?.playWhenReady==true)
            recordWatched(station)
    }
    internal var alertPair:AlertPair?=null
    internal fun alertWatch(route:GameSwitch.Route):Boolean{

        val current=player?:return false
        if(!singleLive || !current.playWhenReady || mode=="multi")return false
        director.dismissNotice()
        if(alertPair!=null)return true
        if(mode=="live" && !full)expand(true)
        if(!singleFullscreen() || screen.player!==current || director.switcher.busy || directorStation()?.url==route.station.url ||
            !eventAllowed(route.station) || director.switcher.blocked(route.station) || route.feed?.current!=true){
            message("No second live broadcast available")
            return true
        }
        val pair=AlertPair(this,current,route)
        alertPair=pair
        pair.open()
        return true
    }
    private fun retireSingle(){
        alertPair?.close()
        renderedSingle=null
        director.endPlayback()
        val previous=player;player=null
        if(previous!=null){manualTracks.unbind(previous);health.stop(previous);GuardianActivity.session(previous,null)}
        streamWatch?.cancel();streamWatch=null
        try{if(::screen.isInitialized)screen.player=null}finally{try{previous?.release()}finally{Connections.drop(this)}}
    }
    private fun recoverLive(p:ExoPlayer?,station:Station,uri:String,reason:String,error:PlaybackException?) {
        val source=sources.getOrNull(active)?:return
        if(mode=="event" && eventPlayer?.channelOnly!=true){
            val status=error?.let(MultiStreamErrors::status)
            val limited=status in setOf(429,509)
            eventPlayer?.failed(if(limited)"Provider connection limit reached" else reason,limited)
            return
        }
        val response=error?.let(MultiStreamErrors::response)
        val code=response?.responseCode
        val day=elitePreview
        if(day!=null && day.owns(uri)){
            // Preserve provider throttling. A failed event route must never fall through to
            // a generic same-network replacement without verifying the actual matchup.
            val cooldown=if(code in setOf(429,503,509))
                MultiStreamErrors.retryAfterMs(response?.headerFields.orEmpty(),System.currentTimeMillis()).coerceAtLeast(30_000L) else 0L
            day.failed(cooldown)
            return
        }
        val history=singleHistory
        val verifiedEvent=directorMatch()!=null || mode=="fight" && fight?.playingFight()!=null
        if(history.exhausted() && (!verifiedEvent || !guardianEnabled() || code in setOf(429,503,509))){GuardianActivity.note(GuardianActivity.Signal.FAILED);release();message("Recovery stopped. Select the channel to retry.");return}
        val segment=code==404 && p!=null && isHlsSegment(p,response,uri)
        val metadata=code in setOf(401,403,404,410) && !(segment && history.retryLiveEdge(response!!.dataSpec.uri.toString()))
        if(metadata)history.reject(uri,requireNotNull(code),android.os.SystemClock.elapsedRealtime())
        if(code!=null && MultiStreamErrors.terminal(code) && !metadata && !segment && code !in setOf(429,509)){
            release();failedUrl=station.url;message(reason);return
        }
        val minimum=if(code in setOf(429,503,509))
            MultiStreamErrors.retryAfterMs(response?.headerFields.orEmpty(),System.currentTimeMillis()).coerceAtLeast(30_000)
            else 0L
        val eventTarget=director.switcher.current()!=null || mode=="gameday" || mode=="fight" || elitePreview!=null
        val tryGuardian=guardianEnabled() && (verifiedEvent || singleGuardian.canSwitch()) && minimum==0L &&
            (verifiedEvent || metadata && eventTarget || !metadata && GuardianPro.shouldTry(reason,code))
        val guardian=singleGuardian
        var wait=history.delayMs(metadata,minimum,tryGuardian).let{if(tryGuardian && verifiedEvent)200L else it}
        val decoder=(error?.errorCode?:0) in 4000..4999 || reason.contains("video output")
        if(p==null || metadata || tryGuardian || wait>=30_000 || (decoder && singleRecoveryPending))retireSingle() else p.stop()
        singleRecoveryPending=true
        watch.resetSample()
        retry=scope.launch {
            var next=uri
            var guardianResolved=false
            while(isActive){
                delay(wait)
                if(stopped || leftForSection || isFinishing || playing!=station || singleHistory!==history || sources.getOrNull(active)!=source)return@launch
                if(!allowed(station)){release();playing=null;return@launch}
                if(tryGuardian && !guardianResolved && guardian===singleGuardian){
                    guardianResolved=true
                    val candidate=guardianAlternative(station,uri,guardian,history)
                    if(stopped || leftForSection || isFinishing || playing!=station || singleHistory!==history || sources.getOrNull(active)!=source)return@launch
                    if(candidate!=null && allowed(candidate.station)){next=candidate.station.url;singleGuardianRoute=candidate;guardian.switched();GuardianActivity.note(GuardianActivity.Signal.ALT)}
                    else if(verifiedEvent){
                        GuardianActivity.note(GuardianActivity.Signal.FAILED)
                        retry=null;failedUrl=station.url
                        retryPrompt=AlertDialog.Builder(this@PlayerActivity).setTitle("Guardian Pro")
                            .setMessage("No other broadcast for this event could be verified.")
                            .setNegativeButton("Close",null).setPositiveButton("Retry"){_,_->
                                if(!stopped && playing==station && allowed(station)){
                                    failedUrl=null;val verified=directorMatch()
                                    if(verified!=null)scope.launch{
                                        val guide=shows;val pool=lineup.channels;val wall=System.currentTimeMillis()
                                        val choices=withContext(Dispatchers.Default){EventCoverage.matching(verified,pool,guide,wall,true,true)}
                                        if(!stopped && directorMatch()?.id==verified.id && shows===guide && lineup.channels===pool){
                                            val retryFeed=choices.firstOrNull{it.current && eventAllowed(it.station)}
                                            if(retryFeed!=null)tune(retryFeed.station) else message("Please refresh the game listing.")
                                        }
                                    }else message("Reopen this event to refresh the listings.")
                                }
                            }.show()
                        return@launch
                    }
                    else if(GuardianPro.expired(singleGuardianRoute,System.currentTimeMillis())){next=station.url;singleGuardianRoute=null}
                }
                if(metadata && next==uri){
                    val options=recoveryRoutes(source,station,history)
                    val now=android.os.SystemClock.elapsedRealtime()
                    val match=options.firstOrNull{eventAllowed(it) && history.eligible(it.url,now)}
                    if(match==null){
                        if(history.exhausted()){GuardianActivity.note(GuardianActivity.Signal.FAILED);retry=null;message("No verified alternate broadcast");return@launch}
                        wait=history.delayMs(true);continue
                    }
                    next=match.url;singleGuardianRoute=null
                }
                if(GuardianPro.expired(singleGuardianRoute,System.currentTimeMillis())){next=station.url;singleGuardianRoute=null}
                if(player==null && Connections.count(source.reservationKey())>=source.playbackLimit(lineup.simultaneousStreams)){
                    retry=null;recoveryAt=null;singleRecoveryPending=false
                    GuardianActivity.note(GuardianActivity.Signal.FAILED)
                    message("Provider connection limit reached. Select the channel to retry.")
                    return@launch
                }
                retry=null
                tuneInternal(station,next,recovering=true)
                return@launch
            }
        }
    }
    private fun recoverSingle(p:ExoPlayer,why:String,error:PlaybackException?=null){
        if(stopped || isFinishing || leftForSection || player!==p || retry?.isActive==true)return
        if(director.switcher.pendingFailure(error?.let(MultiStreamErrors::status)))return
        val s=playing?:return
        if(!allowed(s)){release();playing=null;return}
        val uri=p.currentMediaItem?.localConfiguration?.uri?.toString()?:return
        GuardianActivity.note(GuardianActivity.Signal.STALL)
        if(why=="video output stalled")GuardianActivity.note(GuardianActivity.Signal.FREEZE)
        if(recoveryAt==null)recoveryAt=android.os.SystemClock.elapsedRealtime()
        if(singleLive && guardianEnabled())ChannelHistory.record((singleGuardianRoute?.station?:s).key,error=true)
        if(singleLive){
            recoverLive(p,s,uri,why,error);return
        }
        val terminal=error?.let(MultiStreamErrors::status)?.let(MultiStreamErrors::terminal)==true
        val wait=if(terminal)null else watch.nextDelay()
        if (BuildConfig.DEBUG) android.util.Log.i("NiteOwlPlayback","$why; attempt ${watch.attempts}")
        if(wait==null){
            val replay=replayListing
            GuardianActivity.note(GuardianActivity.Signal.FAILED)
            release()
            failedUrl=uri
            if(terminal){message(why);return}
            retryPrompt=AlertDialog.Builder(this).setTitle("Playback paused").setMessage("$why after automatic recovery.")
                .setNegativeButton("Close",null).setPositiveButton("Retry"){_,_->if(!stopped && playing==s){failedUrl=null;tune(s,uri,replay)}}.show()
            return
        }
        val archivePosition=if(uri!=s.url)p.currentPosition else null
        p.stop()
        retry=scope.launch{
            delay(wait)
            retry=null
            if(!stopped && player===p && playing==s){
                if(!allowed(s)){release();playing=null;return@launch}
                try{
                    if(watch.attempts>=2 && why=="video output stalled" && screen.player===p){screen.player=null;screen.player=p}
                    if(archivePosition==null)p.setMediaItem(playable(uri)) else p.setMediaItem(playable(uri),archivePosition);p.prepare();p.play()}catch(_:RuntimeException){recoverSingle(p,"Player prepare failure")}
            }
        }
    }
    private var probationMs:Long?=null
    private var probationAt=0L
    private fun rememberVerifiedGame(station:Station){
        if(eventPlayer?.acceptPregame(station)==true)return
        val game=director.switcher.current()?:eventPlayer?.matchForDirector()?:elitePreview?.game?:return
        EventPriority.confirmed(game,station.key,System.currentTimeMillis())
        val day=elitePreview
        if(day!=null && day.owns(station.url)){
            val explicit=day.pendingManual
            day.verified(station.key)
            if(explicit)return
        }
        learnFeed(game,station,eventPlayer?.verified(station)==true)
    }
    private fun monitorSingle(p:ExoPlayer){
        streamWatch?.cancel()
        var nextDirector=0L
        streamWatch=scope.launch{while(isActive && player===p){
            delay(if(singleLive && guardianEnabled())GuardianPro.SAMPLE_MS else 2000L)
            if(player!==p)break
            val now=android.os.SystemClock.elapsedRealtime()
            val metered=singleLive && isMeteredOrCellular()
            if(!stopped && retry?.isActive!=true && now>=nextDirector){
                nextDirector=now+2000;director.tick(p)
            }
            val playingAd:Boolean
            val playReady:Boolean
            val suppression:Int
            try{
                playingAd=p.isPlayingAd;playReady=p.playWhenReady;suppression=p.playbackSuppressionReason
            }catch(_:IllegalStateException){
                if(player!==p)break
                watch.resetSample();continue
            }
            if(stopped || retry?.isActive==true || playingAd || !playReady || suppression!=Player.PLAYBACK_SUPPRESSION_REASON_NONE){
                watch.resetSample();continue
            }
            val eventStartup=singleLive && (elitePreview!=null || eventPlayer?.matchForDirector()!=null)
            // DayPreview owns the retry-aware first-frame watchdog for elitePreview streams.
            // Only enforce the startup cutoff here for EventPlayer to avoid double-teardown races.
            if(singleLive && elitePreview==null && eventPlayer?.matchForDirector()!=null && guardianEnabled() &&
                tuneStarted?.let{now-it>=(if(metered)15_000L else 11_000L)}==true){
                recoverSingle(p,"no first video frame");continue
            }
            if(!::screen.isInitialized){watch.resetSample();continue}
            val isPlaying:Boolean
            val tracks:Tracks
            val params:androidx.media3.common.TrackSelectionParameters
            val volume:Float
            val playbackState:Int
            val position:Long
            val videoFrames:Int?
            val audioFrames:Int?
            try{
                isPlaying=p.isPlaying
                tracks=p.currentTracks
                params=p.trackSelectionParameters
                volume=p.volume
                playbackState=p.playbackState
                position=p.currentPosition
                val videoSelected=screen.isShown && tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
                videoFrames=if(videoSelected)p.videoDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount} else null
                audioFrames=if(guardianEnabled() && videoSelected && volume>0f && isPlaying && tracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
                    p.audioDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount} else null
            }catch(_:IllegalStateException){
                if(player!==p)break
                watch.resetSample();continue
            }
            val video=screen.isShown && tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
            if(guardianEnabled() && singleLive && screen.isShown && isPlaying && watch.missingVideo(now,
                !video && (directorMatch()!=null || mode=="event" || mode=="fight") && C.TRACK_TYPE_VIDEO !in params.disabledTrackTypes)){
                GuardianActivity.note(GuardianActivity.Signal.MISSING);recoverSingle(p,"missing video");continue
            }
            if(guardianEnabled() && watch.dayAudioMissing(now,
                isPlaying && video && volume>0 && !params.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO) &&
                    !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO))){
                GuardianActivity.note(GuardianActivity.Signal.AUDIO)
                recoverSingle(p,"missing audio");continue
            }
            val surface=if(video)screen.videoSurfaceView as? SurfaceView else null
            if(surface!=null && (!surface.isAttachedToWindow || !surface.holder.surface.isValid)){
                watch.resetSample();continue
            }
            if(singleLive && GuardianPro.expired(singleGuardianRoute,System.currentTimeMillis()) && directorMatch()==null){
                val original=playing
                if(original!=null){singleGuardianRoute=null;retireSingle();tuneInternal(original,original.url,recovering=true)}
                continue
            }
            if(guardianEnabled() && video && volume>0f && isPlaying && tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)){
                if(watch.audio(now,audioFrames,true)){
                    GuardianActivity.note(if(watch.darkWithStall())GuardianActivity.Signal.DARK else GuardianActivity.Signal.AUDIO)
                    recoverSingle(p,"audio decoder stalled");continue
                }
            }else watch.audio(now,null,false)
            if(guardianEnabled() && video && isPlaying && !playingAd){
                if(watch.dayBlack(surface,now)){
                    GuardianActivity.note(GuardianActivity.Signal.DARK)
                    recoverSingle(p,"persistent black video");continue
                }
            }
            val stallLimit=if(singleLive && guardianEnabled())(if(metered)15_000L else GuardianPro.STALL_MS) else 15_000L
            val failure=watch.sample(now,playbackState==Player.STATE_BUFFERING,videoFrames,position,stallLimit)
            if(failure!=null){recoverSingle(p,failure);continue}
            health.tick(p,now,watch.suspect)
            if(singleLive && !guardianEnabled() && eventStartup && isPlaying && video && (videoFrames?:0)>1 &&
                probationMs!=null && now-probationAt>2000L){
                playing?.let{rememberVerifiedGame(it)}
                probationMs=null
            }
            if(singleLive && guardianEnabled() && isPlaying && video && (videoFrames?:0)>1 &&
                (watch.confirmedVideo() || surface==null && watch.visibleOutput() && now-probationAt>2000L)){
                probationMs?.let{ms->
                    (singleGuardianRoute?.station?:playing)?.let{
                        guardianReliability.startup(it.key,ms);ChannelHistory.record(it.key,ms)
                        val station=it
                        rememberVerifiedGame(station)
                        GuardianActivity.note(GuardianActivity.Signal.VERIFIED)
                    }
                    recoveryAt?.let{GuardianActivity.recovered(now-it);recoveryAt=null}
                    probationMs=null
                }
                if(watch.stable(now))eventPlayer?.stable()
            }
            if(singleRecoveryPending && watch.stable(now)){singleRecoveryPending=false;singleHistory.stable();singleGuardian.stable()
                if(singleLive && guardianEnabled())(singleGuardianRoute?.station?:playing)?.let{guardianReliability.record(it.key,true);ChannelHistory.record(it.key,recovered=true)}}
        }}
    }
    fun tune(s:Station,url:String=s.url,replay:Show?=null)=tuneInternal(s,url,false,replay)
    private fun tuneInternal(s:Station,url:String,recovering:Boolean,replay:Show?=null){if(!allowed(s)){release();playing=null;message("Restricted channel");return};if(leftForSection || stopped || isFinishing || failedUrl==url)return
        if(isHandheld() && LinkButton.client(this)?.owns(this,-1)==true){if(::screen.isInitialized)LinkButton.attach(this,screen.overlayFrameLayout);return}
        failedUrl=null
        if(!recovering && singleLive && url==s.url && selectedLiveKey==s.key &&
            (retry?.isActive==true || player?.let{it.playerError==null && it.playbackState!=Player.STATE_IDLE}==true))return
        if(!recovering && player?.currentMediaItem?.localConfiguration?.uri?.toString()==url && playing?.key==s.key && (retry?.isActive==true || player?.playbackState!=Player.STATE_IDLE && player?.playerError==null))return
        val account=sources.getOrNull(active)?:return
        val cap=account.playbackLimit(lineup.simultaneousStreams)
        if(!Connections.take(this,account.reservationKey(),cap)){
            message("Stream limit reached: $cap in use for this account");return
        }
        retry?.cancel();retry=null;probationMs=null;watch=WindowRecovery();retryPrompt?.dismiss();retryPrompt=null
        if(!recovering){
            recoveryAt=null
            val sameReplay=playing?.key==s.key && player?.currentMediaItem?.localConfiguration?.uri?.toString()==url
            singleLive=url==s.url;replayListing=if(singleLive)null else replay?:replayListing?.takeIf{sameReplay}
            selectedLiveKey=if(singleLive)s.key else null;singleRecoveryPending=false;singleHistory=MultiRouteRecovery();singleGuardian=GuardianAttempt();singleGuardianRoute=null
        }
        try{
            ensureSportsVideo()
            alertPair?.close()
            val p=player?:engine(true,true,if(singleLive)singleGuardianRoute?.station?:s else null).also{ex->player=ex;ex.addListener(object:Player.Listener{
                override fun onTracksChanged(tracks:Tracks){if(player===ex)manualTracks.restore(ex,tracks)}
                override fun onRenderedFirstFrame(){
                    if(player===ex){
                        val day=elitePreview
                        if(day!=null){
                            val uri=ex.currentMediaItem?.localConfiguration?.uri?.toString()?:return
                            if(!day.owns(uri) || playing?.url!=uri)return
                        }
                        director.switcher.frame();videoFrame(ex);day?.frame()
                    }

                    if(player===ex)tuneStarted?.let{start->
                        val ms=android.os.SystemClock.elapsedRealtime()-start
                        GuardianActivity.frame(ms)
                        probationMs=ms;probationAt=android.os.SystemClock.elapsedRealtime()
                        if (BuildConfig.DEBUG) android.util.Log.i("NiteOwlPlayback","Single-channel first frame after "+(android.os.SystemClock.elapsedRealtime()-start)+" ms")
                        tuneStarted=null
                    }
                }
                override fun onIsPlayingChanged(isPlaying:Boolean){if(player===ex && (sportsBrowser || favoriteBrowser))sportsLiveBadge?.visibility=if(!full && isPlaying)View.VISIBLE else View.GONE}
                override fun onPlaybackStateChanged(state:Int){
                    if(state==Player.STATE_READY)updateDetails()
                    if(state==Player.STATE_ENDED && player===ex){
                        if(singleLive)recoverSingle(ex,"Live stream ended")
                        else if((replayListing?.end?:0)>System.currentTimeMillis()){message("Catch-up finished. Returning to live.");playing?.let{tune(it)}} else release()
                    }
                }
                override fun onPlayerError(error:PlaybackException){
                    if(player!==ex || ex.playerError!==error)return
                    recoverSingle(ex,MultiStreamErrors.describe(error),error)
                }
            });monitorSingle(ex)}
            tuneStarted=android.os.SystemClock.elapsedRealtime()
            // DayHero owns dashboard fit and fullscreen controls across retunes.
            if(elitePreview==null && pref.contains("video-aspect"))screen.resizeMode=pref.getInt("video-aspect",0)
            director.switcher.changing(recovering)
            director.endPlayback()
            if(singleLive)PlaybackBudget.defer(900)
            if(guardianEnabled() && singleLive)health.start(p,singleGuardianRoute?.station?:s,pref.getInt("buffer",15)) else health.stop(p)
            GuardianActivity.session(p,if(singleLive)"Channel" else "Archive")
            GuardianActivity.compatibility(s.archive>0)
            renderedSingle=null
            PictureOutput.guard(screen)
            if(screen.player!==p)screen.player=p
            LinkButton.attach(this,screen.overlayFrameLayout)
            elitePreview?.let{p.volume=it.volume}
            playing=s
            p.setMediaItem(playable(url))
            manualTracks.tune(p,singleGuardianRoute?.station?:s)
            p.prepare();p.play()
        }catch(_:OutOfMemoryError){
            LogoLoader.clearMemoryCache();failedAllocation(s,url,"Insufficient decoder memory");return
        }catch(_:RuntimeException){failedAllocation(s,url,"Unable to prepare decoder");return}
        if(recovering)return
        requestShort(s)
        updateDetails()
    }
    private fun failedAllocation(station:Station,url:String,reason:String){
        if(director.switcher.rollback())return
        if(singleLive){
            playing=station;retireSingle();recoverLive(null,station,url,reason,null)
        }else{release();failedUrl=url;message(reason)}
    }
    var guideState="Loading listings…"
    private var shortJob:Job?=null
    private val shortRequests=mutableMapOf<String,Long>()
    internal fun requestFightGuide(rows:List<Station>){
        if(mode!="fight" || stopped || sources.getOrNull(active)?.xtream!=true)return
        val targets=rows.filter{it.streamId.isNotBlank() && now(it)==null}.distinctBy{it.key}.take(8)
        if(targets.isNotEmpty())requestShort(null,targets)
    }
    internal val dayRetryPending get()=(mode==SportsCenter.MODE || mode=="gameday") && retry?.isActive==true
    internal fun cancelDayListings(){if(mode==SportsCenter.MODE)shortJob?.cancel()}
    internal fun dayListings(candidates:List<Station>){
        if((elitePreview!=null || mode=="event") && candidates.isNotEmpty())requestShort(null,candidates)
    }
    internal suspend fun awaitEventGuide(){withTimeoutOrNull(1800L){shortJob?.join()}}
    private fun requestShort(preferred:Station?=playing,gameCandidates:List<Station>?=null){
        val source=sources.getOrNull(active)?:return
        if(stopped || mode !in listOf("live","gameday","timeline","fight","multi") && (elitePreview==null && mode!="event" || gameCandidates==null))return
        val token=version
        shortJob?.cancel()
        shortJob=scope.launch{
            if(gameCandidates==null)delay(500)
            if(token!=version || sources.getOrNull(active)!=source || stopped)return@launch
            GuideSync.care(this@PlayerActivity,source,preferred?:gameCandidates?.firstOrNull())
            if(!source.xtream)return@launch
            val visible=if(gameCandidates==null && mode=="live" && ::channels.isInitialized && !full){
                val first=channels.firstVisiblePosition.coerceAtLeast(0)
                filtered.subList(first.coerceAtMost(filtered.size),(first+(channels.lastVisiblePosition-first+1).coerceIn(0,12)).coerceAtMost(filtered.size))
            } else emptyList()
            val candidates=gameCandidates?:(listOfNotNull(preferred)+visible).distinctBy{it.key}
            for(station in candidates){
                val current=System.currentTimeMillis()
                if(station.streamId.isBlank() || now(station)!=null || current-(shortRequests[station.key]?:0L)<300000L)continue
                // The provider short guide is scoped to this stream ID, including its regional feed.
                try{
                    GuideSync.short(this@PlayerActivity,source,station).await()
                    if(token!=version || sources.getOrNull(active)!=source)return@launch
                    shortRequests[station.key]=current
                }catch(e:CancellationException){throw e}catch(_:Exception){if(token==version)shortRequests[station.key]=current}
            }
        }
    }
    fun recent()=pref.getString("recent","").orEmpty().split(',').filter{it.isNotEmpty()}
    private var favoriteIndex:FavoriteIndex?=null
    private var favoriteStations:List<Station>?=null
    private var librarySource:Source?=null
    private var libraryIndex:FavoriteIndex?=null
    private var currentLibrary:FavoriteLibrary?=null
    private fun library():FavoriteLibrary?{
        val source=sources.getOrNull(active)?:return null
        if(favoriteStations!==lineup.channels){favoriteIndex=FavoriteIndex(lineup.channels);favoriteStations=lineup.channels}
        if(libraryIndex!==favoriteIndex || librarySource!=source){
            currentLibrary=FavoriteLibrary(pref,"fav-order-"+source.favoritesId.ifBlank{sourceKey(source)},favoriteIndex!!)
            libraryIndex=favoriteIndex;librarySource=source
        }
        return currentLibrary
    }
    fun favorites()=library()?.also{it.migrate()}?.channelKeys().orEmpty()
    fun toggle(s:Station){
        library()?.toggle(s);guideChanged()
        if(favoriteBrowser && !full && mode=="live")previewFavorite()
    }
    private val favoriteBrowser get()=intent.getStringExtra("mode")=="favorites"
    private fun previewFavorite(){
        val next=filtered.getOrNull(position)
        if(next!=null){tune(next);return}
        release();playing=null;sportsLiveBadge?.visibility=View.GONE;title.text="No matching favorites";status.text="";sportsListings.forEach{it.text=""}
        logoLoader.bind(stationLogo,"");previewProgress?.visibility=View.GONE;startDetailsTicker();groups.requestFocus()
    }
    private fun searchFavorites(){ask("Search favorites",query){query=it.trim();position=0;renderLists();previewFavorite();if(filtered.isNotEmpty())channels.requestFocus()}}
    private fun manageFavorites(){
        val station=filtered.getOrNull(position)
        val actions=mutableListOf("Search favorites")
        if(station!=null){if(position>0)actions+="Move up";if(position<filtered.lastIndex)actions+="Move down";actions+="Remove favorite"}
        choices(station?.name?:"Manage favorites",actions){i->when(actions[i]){
            "Search favorites"->searchFavorites()
            "Remove favorite"->station?.let(::toggle)
            else->{val j=position+if(actions[i]=="Move up")-1 else 1;val target=filtered.getOrNull(j)
                if(target!=null && station!=null){pref.edit().putInt("favorites-sort",0).apply();library()?.move(station,target);position=j;renderLists();channels.requestFocus()}}
        }}
    }
    private val favoriteCategories = FavoriteCategories()
    private fun favoriteGroups(): Map<String, List<Station>> {
        val favorites = library()?.channels().orEmpty()
        val custom = pref.getStringSet("custom", emptySet()).orEmpty().map { group ->
            pref.getStringSet("group:" + group, emptySet()).orEmpty()
        }
        return favoriteCategories.resolve(favorites, pref.getInt("favorites-sort", 0), custom)
    }
    fun release(){recoveryAt=null;failedUrl=null;tuneStarted=null;clearBanner();streamWatch?.cancel();streamWatch=null;retryPrompt?.dismiss();retryPrompt=null;if(toolsOpen)hideOverlay();if(elitePreview==null)shortJob?.cancel();retry?.cancel();pending?.cancel();detailsRefresh?.cancel();singleRecoveryPending=false;selectedLiveKey=null;singleGuardianRoute=null;retireSingle()}
    internal fun scheduleFor(s:Station):List<Show> = shows[s.key]?:officialGuide?.listings(s.key).orEmpty()
    fun now(s:Station)=GuideWindow.program(scheduleFor(s),System.currentTimeMillis())
    internal fun playbackInstant(s:Station):Long{
        val wall=System.currentTimeMillis()
        if(playing?.key!=s.key)return wall
        replayListing?.takeIf{!singleLive}?.let{return it.start+(player?.currentPosition?:0L).coerceAtLeast(0)}
        val p=player?:return wall
        // Media3 exposes an offset only when the manifest supplies a reliable live timeline.
        val offset=if(singleLive && p.isCurrentMediaItemLive)p.currentLiveOffset else C.TIME_UNSET
        return if(offset!=C.TIME_UNSET && offset>=0)wall-offset else wall
    }
    internal fun viewingProgram(s:Station):Show?{
        if(playing?.key==s.key && !singleLive)return replayListing
        return GuideWindow.program(scheduleFor(s),playbackInstant(s))
    }
    // Activity-owned formatter. All view bindings run on the main thread and locale changes recreate the activity.
    private val shortTime by lazy { DateFormat.getTimeInstance(DateFormat.SHORT).apply { timeZone=GuideReader.vegas } }
    fun time(t:Long)=shortTime.format(Date(t))
    lateinit var header:LinearLayout;lateinit var body:LinearLayout;lateinit var left:LinearLayout;lateinit var middle:LinearLayout
    lateinit var right:LinearLayout;lateinit var info:LinearLayout;private var previewProgress:ProgressBar?=null;lateinit var star:Button
    var groupNames=listOf<String>()
    val portrait get()=resources.configuration.orientation==1
    var timelineOffset=0
    internal fun stationIndex():Map<String,Station>{
        if(groupedFor!==lineup.channels)groupsMap()
        return keyedStations
    }
    fun groupsMap():Map<String,List<Station>> {
        val all=lineup.channels;val fav=favorites()
        if(groupedFor!==all){categoryIndex=all.groupBy{it.group};keyedStations=all.associateBy{it.key};groupedFor=all}
        val keyed=keyedStations
        val out=linkedMapOf("All channels" to all,"Favorites" to fav.mapNotNull{keyed[it]},"Recently watched" to recent().mapNotNull{keyed[it]})
        pref.getStringSet("custom",emptySet()).orEmpty().sorted().forEach{g->val keys=pref.getStringSet("group:"+g,emptySet()).orEmpty();out["★ "+g]=keys.mapNotNull{keyed[it]}}
        categoryIndex.forEach{(k,v)->out["› "+k]=v};return out
    }
    fun custom(s:Station){val names=pref.getStringSet("custom",emptySet()).orEmpty().sorted();fun save(name:String){if(name.isBlank())return;val key="group:"+name;val members=pref.getStringSet(key,emptySet()).orEmpty().toMutableSet();if(!members.add(s.key))members.remove(s.key);pref.edit().putStringSet("custom",names.toSet()+name).putStringSet(key,members).apply();guideChanged()}
        choices("Custom group • "+s.name,names+"Create group"){if(it==names.size)ask("Group name",""){v->save(v.trim())} else save(names[it])}
    }
    fun ask(h:String,initial:String,fn:(String)->Unit){val field=EditText(this).apply{hint=h;setText(initial);isSingleLine=true};AlertDialog.Builder(this).setTitle(h).setView(field).setPositiveButton("Apply"){_,_->fn(field.text.toString())}.setNegativeButton("Cancel",null).show()}
    fun rows(list:ListView,texts:List<String>){list.adapter=object:BaseAdapter(){
        override fun getCount()=texts.size
        override fun getItem(i:Int)=texts[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun getView(i:Int,v:View?,p:ViewGroup):View=(v as? TextView?:label("",14f)).apply{text=texts[i];setPadding(dp(8),dp(6),dp(4),dp(6));minHeight=dp(39)}
    };list.setSelector(android.graphics.drawable.ColorDrawable(Signature.raised));list.isFocusable=true}
    internal fun fightCategories()=intent.getStringArrayListExtra("fight-categories")?.toList()?:SportsCatalog.labels
    internal fun fightCount(cat:String):Int?=intent.getIntArrayExtra("fight-counts")?.getOrNull(fightCategories().indexOf(cat))

    private var fight:FightScreen?=null
    fun openMode(){when(mode){
        "fight"->{release();playing=null;fight=FightScreen(this,::navigateSection).also{it.open()}}
        "timeline"->timeline()
        "favorites","recent"->{selectedGroup=if(mode=="favorites") "All Favorites" else "Recently watched";guide()}
        "sports"->sports();"multi"->{
            intent.getStringArrayListExtra("director-grid")?.let{keys->
                val age=System.currentTimeMillis()-intent.getLongExtra("director-selected",0L)
                intent.removeExtra("director-grid");intent.removeExtra("director-selected")
                val directory=stationIndex()
                val valid=keys.distinct().mapNotNull{directory[it]}.filter(::eventAllowed)
                val ids=intent.getStringArrayListExtra("director-events").orEmpty()
                val expiry=intent.getLongExtra("director-expiry",0L)
                val category=intent.getStringExtra("director-category")
                intent.removeExtra("director-events");intent.removeExtra("director-expiry");intent.removeExtra("director-category")
                if(age !in 0..30000 || System.currentTimeMillis()>=expiry || keys.size !in 2..MultiLayout.sizes.last() ||
                    valid.size!=keys.size || valid.distinctBy{it.url}.size!=keys.size ||
                    ids.size!=keys.size || ids.distinct().size!=keys.size || category==null){
                    message("Director selection expired. Refresh live games.");finish();return
                }
                rankedScope=category
                rankedGames.clear();rankedGames.putAll(keys.zip(ids))
                preset=keys;layoutCount=MultiLayout.rankedSize(keys.size);primary=0;lastTile=0
            }
            intent.getStringExtra("initial-multi-station")?.let{preset=listOf(it);primary=0;lastTile=0;intent.removeExtra("initial-multi-station")}
            multi()
        };"settings"->settings();else->{val search=mode=="search";mode="live"
            val fromHome=intent.getStringExtra("signature-channel")
            intent.removeExtra("signature-channel")
            val channel=fromHome?.let{key->lineup.channels.firstOrNull{it.key==key && eventAllowed(it)}}
            if(channel!=null)watch(channel) else {guide();if(search)searchChannels()}}}}
    fun searchChannels(){ask("Search channels",query){query=it;selectedGroup=if(sportsBrowser) SportsCatalog.ALL else "All channels";renderLists();channels.requestFocus()}}
    private val savedListRoute get()=intent.getStringExtra("mode")=="recent"
    private fun savedListGuide(){release();mode="live";full=false;root();header=RecentSkyline(this);page.addView(header,LinearLayout.LayoutParams(-1,dp(42)))
        header.addView(View(this).apply{contentDescription="Score Cinema"},weighted(false))
        fun headerAction(name:String,open:()->Unit){
            header.addView(action(name,open).apply{contentDescription=name;setTextColor(Color.TRANSPARENT);background=SkylineButton(name,navigationTab=true);stateListAnimator=null})
        }
        headerAction("TV Guide"){openSection("timeline")};headerAction("Search"){searchChannels()};headerAction("Settings"){openSection("settings")}
        body=box(portrait);page.addView(body,weighted(true));left=box();middle=box();right=box();body.addView(left,weighted(portrait,0.85f));body.addView(middle,weighted(portrait,1.15f));body.addView(right,weighted(portrait,1.55f))
        left.addView(action("Categories ⌕"){ask("Search categories",groupQuery){groupQuery=it;renderLists()}})
        groups=ListView(this);left.addView(groups,weighted(true));middle.addView(label("Channels",16f));channels=ListView(this);middle.addView(channels,weighted(true))
        screen=liveSurface();screen.setOnClickListener{expand(true)};right.addView(screen,weighted(true,1.1f))
        val sc=ScrollView(this);right.addView(sc,weighted(true));info=box();sc.addView(info);detail=info
        title=label("",16f);status=label("",13f);info.addView(title);info.addView(status);previewProgress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).also{info.addView(it)}
        val controls=box(false);info.addView(controls);controls.addView(action("Fullscreen"){expand(true)});star=action("Favorite"){playing?.let{toggle(it)}};controls.addView(star);controls.addView(action("More"){playing?.let{options(it)}})
        groups.setOnItemClickListener{_,_,i,_->jumpCategory(groupNames[i])}
        channels.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(a:AdapterView<*>?){}
            override fun onItemSelected(a:AdapterView<*>?,v:View?,i:Int,id:Long){if(!channels.hasFocus()||full)return;position=i;val s=filtered.getOrNull(i)?:return;pending?.cancel();pending=scope.launch{delay(150);if(!stopped && mode=="live" && !full && playing!=s)tune(s)}}
        }
        channels.setOnScrollListener(object:AbsListView.OnScrollListener{
            override fun onScroll(view:AbsListView?,first:Int,count:Int,total:Int){}
            override fun onScrollStateChanged(view:AbsListView?,state:Int){if(state==AbsListView.OnScrollListener.SCROLL_STATE_IDLE)requestShort()}
        })
        channels.setOnItemClickListener{_,_,i,_->val s=filtered[i];pending?.cancel();position=i;if(s!=playing||player==null)tune(s);expand(true)}
        channels.setOnItemLongClickListener{_,_,i,_->if(favoriteBrowser){position=i;manageFavorites()}else options(filtered[i]);true}
        renderLists();groups.useNavigationFocus();channels.useNavigationFocus();channels.requestFocus();(playing?:filtered.getOrNull(position))?.let{tune(it)}
        startDetailsTicker()
    }
    private fun savedListRender(){val map=groupsMap();groupNames=map.keys.filter{it.contains(groupQuery,true)};rows(groups,groupNames.map{"$it  ${map[it]?.size?:0}"});groups.useNavigationFocus();groups.setSelection(groupNames.indexOf(selectedGroup).coerceAtLeast(0))
        val members=map[selectedGroup].orEmpty()
        filtered=if(query.isBlank())members else members.filter{it.name.contains(query,true)||now(it)?.title?.contains(query,true)==true}
        val fav=favorites()
        channels.adapter=object:BaseAdapter(){
            override fun getCount()=filtered.size
            override fun getItem(i:Int)=filtered[i]
            override fun getItemId(i:Int)=i.toLong()
            override fun getView(i:Int,old:View?,parent:ViewGroup):View{
                val row=old as? LinearLayout?:box(false).apply{
                    gravity=Gravity.CENTER_VERTICAL;addView(ImageView(this@PlayerActivity),LinearLayout.LayoutParams(dp(42),dp(38)));addView(label("",14f),LinearLayout.LayoutParams(0,-2,1f));minimumHeight=dp(42)
                }
                val s=filtered[i];val n=now(s);val icon=row.getChildAt(0) as ImageView
                logoLoader.bind(icon,s.logo,SportsMarks.forOptionalStation(s))
                (row.getChildAt(1) as TextView).text="${s.number}   ${s.name} ${if(s.key in fav)"♥" else ""}"+(n?.let{"\n${time(it.start)}   ${it.title}"}?:"")
                return row
            }
        }
        channels.useNavigationFocus()
        position=position.coerceIn(0,(filtered.size-1).coerceAtLeast(0));channels.setSelection(position)
    }
    private fun savedListDetails(){if(mode!="live"||!::title.isInitialized)return;val s=playing?:return;val n=viewingProgram(s);title.text=s.name;val vf=player?.videoFormat
        status.text=(n?.let{"${time(it.start)} – ${time(it.end)}   ${it.title}"}?:guideState)+(vf?.takeIf{it.height>0}?.let{"\n${it.width} × ${it.height}   ${it.sampleMimeType.orEmpty().removePrefix("video/")}"}?:"")
        previewProgress?.progress=n?.let{((playbackInstant(s)-it.start)*100/(it.end-it.start)).toInt().coerceIn(0,100)}?:0;star.text=if(s.key in favorites())"♥ Favorite" else "♡ Favorite"
        while(info.childCount>4)info.removeViewAt(4);GuideWindow.upcoming(scheduleFor(s),playbackInstant(s),3).takeIf{singleLive}.orEmpty().forEach{info.addView(label("${time(it.start)}   ${it.title}",13f))}
    }
    private fun savedListExpand(on:Boolean){if(playing==null)return
        if(on){browserAnchor=filtered.getOrNull(position)?.key;savedOffset=channels.getChildAt(position-channels.firstVisiblePosition)?.top?:0}
        full=on;if(on)noteFullscreenPlayback();listOf(header,left,middle,right.getChildAt(1)).forEach{it.visibility=if(on)View.GONE else View.VISIBLE};screen.useController=false
        if(on){screen.requestFocus();screen.setOnLongClickListener{fullscreenFavorite();true};screen.setOnClickListener{playbackMenu()}}else{screen.setOnLongClickListener(null);screen.setOnClickListener{expand(true)};channels.requestFocus()
            browserAnchor?.let{position=BrowserPosition.resolve(filtered,it,position)};browserAnchor=null
            channels.setSelectionFromTop(position,savedOffset);filtered.getOrNull(position)?.let{if(it!=playing || player==null)tune(it)}
        }
    }
    private var eliteLive:EliteLiveBoard?=null
    private lateinit var board:LiveBoard
    private lateinit var countLabel:TextView
    private lateinit var stationLogo:ImageView
    private var toolFavorite:Button?=null
    private lateinit var toolPanel:LinearLayout
    private lateinit var toolHeader:PlaybackHeader
    private var headerMatch:Match?=null
    private var headerLookup:Job?=null
    private var beforeTools:View?=null
    private var hideTools:Job?=null
    private var savedTop=0
    private var savedOffset=0
    private var entryPosition=0
    private var browserAnchor:String?=null
    private var favKeys=setOf<String>()
    private var groupedFor:List<Station>?=null
    private var categoryIndex=mapOf<String,List<Station>>()
    private var keyedStations=mapOf<String,Station>()
    private var visibleGroups=mapOf<String,List<Station>>()
    private fun chrome(name:String,click:()->Unit)=Button(this).apply{
        contentDescription=name;background=Signature.focus(this@PlayerActivity,Signature.raised,0);text=""
        if(name !in sections.map{it.first}){
            text=when(name){"Program information"->"Info";"Search categories"->"⌕";else->name}
            if(name=="Search categories"){text="";background=SkylineButton("","Search")}
            isAllCaps=false;setTextColor(Signature.white);gravity=Gravity.CENTER;minWidth=0;minHeight=0
            if(android.os.Build.VERSION.SDK_INT>=26)setAutoSizeTextTypeUniformWithConfiguration(8,32,1,0)
        };setPadding(0,0,0,0);stateListAnimator=null;setOnClickListener{click()}
    }
    private val navButtons=mutableListOf<View>()
    private val sections=listOf("Home" to "home","Live TV" to "live","Sports" to "sports","MultiView" to "multi",
        "Favorites" to "favorites","TV Guide" to "timeline","Search" to "search","Settings" to "settings")
    private fun currentSection()=when{
        mode!="live"->mode
        sportsBrowser->"sports"
        favoriteBrowser->"favorites"
        savedListRoute->"recent"
        else->"live"
    }
    internal fun sectionMenu(){
        Signature.menu(this){dest->when(dest){
            "exit"->AlertDialog.Builder(this).setTitle("Exit Score Cinema?").setNegativeButton("Stay",null)
                .setPositiveButton("Exit"){_,_->finishAffinity()}.show()
            "demand"->{release();startActivity(android.content.Intent().setClassName(this,"com.niteowltv.ondemand.MainActivity"))}
            else->navigateSection(dest)
        }}
    }
    private fun navigateSection(dest:String){
        // The Sports tab is a global shortcut, even in the sports channel browser.
        // Use the normal section handoff so Back restores the originating browser.
        if(dest=="sports" || dest=="elite-sports" || dest==SportsCenter.MODE){
            if(mode==SportsCenter.MODE)sportsCenter?.goToLanding()
            else if(!leftForSection)openSection(SportsCenter.MODE)
            return
        }
        if(dest=="home"){
            startActivity(android.content.Intent(this,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();return
        }
        if(dest=="search" && mode=="live"){if(favoriteBrowser)searchFavorites() else searchChannels();return}
        if(dest==currentSection()){if(mode=="live")groups.requestFocus();return}
        openSection(dest)
    }
    private var paneAnchor:ChannelPlace?=null
    private fun focusNavigation():Boolean{
        if(savedListRoute)return header.getChildAt(1).requestFocus()
        val idx=sections.indexOfFirst{it.second==currentSection()}.coerceAtLeast(0)
        return navButtons.getOrNull(idx)?.requestFocus()==true
    }
    private fun browseKey(e:KeyEvent):Boolean{
        if(full || mode!="live" || !::channels.isInitialized || !channels.isShown || e.action!=KeyEvent.ACTION_DOWN)return false
        if(e.keyCode!=KeyEvent.KEYCODE_MENU)eliteLive?.let{return it.key(e.keyCode,::jumpCategory)}
        val focus=currentFocus
        return when(e.keyCode){
            KeyEvent.KEYCODE_MENU->{if(e.repeatCount==0)sectionMenu();true}
            KeyEvent.KEYCODE_DPAD_LEFT->when(focus){channels->{paneAnchor=rememberChannel();groups.requestFocus()};groups->run { sectionMenu();true };else->false}
            KeyEvent.KEYCODE_DPAD_RIGHT->if(focus===groups && filtered.isNotEmpty()){
                val anchor=paneAnchor;channels.requestFocus()
                if(anchor!=null){position=BrowserPosition.resolve(filtered,anchor.key,anchor.index);channels.setSelectionFromTop(position,anchor.y)}
                true
            }else false
            KeyEvent.KEYCODE_DPAD_DOWN->if(focus in navButtons)groups.requestFocus() else false
            else->false
        }
    }
    private data class ChannelPlace(val key:String,val index:Int,val y:Int)
    private val channelPlaces=mutableMapOf<String,ChannelPlace>()
    private fun rememberChannel():ChannelPlace?{
        val item=filtered.getOrNull(position)?:return null
        val offset=channels.getChildAt(position-channels.firstVisiblePosition)?.top?:0
        return ChannelPlace(item.key,position,offset)
    }
    private fun jumpCategory(group:String){
        paneAnchor=null;rememberChannel()?.let{channelPlaces[selectedGroup]=it}
        selectedGroup=group;position=0;query="";pending?.cancel();renderLists()
        val place=channelPlaces[group]
        if(place!=null && filtered.isNotEmpty()){
            position=BrowserPosition.resolve(filtered,place.key,place.index)
            channels.setSelectionFromTop(position,place.y)
        }
        if(filtered.isNotEmpty())channels.requestFocus() else groups.requestFocus()
        if(eliteLive!=null){requestShort();return}
        val first=filtered.getOrNull(position)
        if(first==null && savedListRoute){release();playing=null;title.text="No channels";status.text="";return}
        if(first==null){release();startDetailsTicker();playing=null;sportsLiveBadge?.visibility=View.GONE;sportsListings.forEach{it.text=""};title.text=if(sportsBrowser)"No channels in this category" else "";status.text="No channels in this category";previewProgress?.visibility=View.GONE;logoLoader.bind(stationLogo,"")}
        else if(channels.isInTouchMode)tune(first) else schedulePreview(first)
    }
    private fun schedulePreview(s:Station,initial:Boolean=false){
        if(sportsBrowser && !sportsRowsDrawn){afterSportsRows();return}
        pending?.cancel()
        val owner=channels
        pending=scope.launch{
            // The first preview has no competing selection. Coalesce repeat-key bursts after it.
            delay(if(initial)32L else 95L)
            if(stopped || mode!="live" || full)return@launch
            if(sportsBrowser && (isFinishing || leftForSection || channels!==owner || !owner.isShown || filtered.getOrNull(position)?.key!=s.key))return@launch
            if(channels===owner && filtered.getOrNull(position)?.key==s.key && (initial || channels.hasFocus()))tune(s)
        }
    }
    private var sportsSlot:FrameLayout?=null
    private var sportsRowsDrawn=false
    private var sportsDrawFor:ListView?=null
    internal fun liveSurface()=PlayerView(this).apply{
        PictureOutput.guard(this)
        useController=false
        setShowSubtitleButton(true)
        resizeMode=androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    private fun browserVideo()=liveSurface().apply{
        setOnClickListener{if(full)showTools() else expand(true)}
    }
    private fun ensureSportsVideo(){
        if(!sportsBrowser || mode!="live")return
        val slot=sportsSlot?:return
        if(slot.childCount==0){screen=browserVideo();slot.addView(screen,FrameLayout.LayoutParams(-1,-1))}
    }
    private fun afterSportsRows(){
        if(filtered.isEmpty() || sportsRowsDrawn || sportsDrawFor===channels)return
        val list=channels
        sportsDrawFor=list
        androidx.core.view.OneShotPreDrawListener.add(list){
            list.post{
                if(sportsDrawFor!==list)return@post
                sportsDrawFor=null
                if(mode!="live" || !sportsBrowser || list!==channels || !list.isShown || stopped || isFinishing || leftForSection || full)return@post
                if(list.childCount==0 || filtered.isEmpty())return@post
                sportsRowsDrawn=true
                if(player==null && playing==null && sources.isNotEmpty())filtered.getOrNull(position)?.let{schedulePreview(it,initial=true)}
            }
        }
    }
    private fun rowLabel()=box(false).apply{
        gravity=Gravity.CENTER_VERTICAL
        minimumHeight=if(isHandheld())dp(48) else if(portrait)dp(38) else (resources.displayMetrics.heightPixels*(if(sportsBrowser || favoriteBrowser).049f else .068f)).toInt()
        setPadding(dp(5),0,dp(4),0)
        addView(ImageView(this@PlayerActivity).apply{scaleType=ImageView.ScaleType.FIT_CENTER},LinearLayout.LayoutParams(dp(if(portrait)26 else 35),if(sportsBrowser)minimumHeight.coerceAtMost(dp(28)) else dp(30)))
        addView(liveText("",23).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END},LinearLayout.LayoutParams(0,-2,1f))
        addView(liveText("",22))
    }
    private fun markRow(row:View,selected:Boolean){
        row.background=if(selected)android.graphics.drawable.ColorDrawable(Signature.raised) else null
    }
    private var returningOffset:Int?=null
    private fun sportsChoice(key:String){
        val offset=returningOffset?:sportsPanel?.anchor(key)?.second?:0
        returningOffset=null
        val row=groupNames.indexOf(key)
        when(key){
            HIGHLIGHTS->openSection("highlights",sportsOffset=offset)
            FIGHT->openSection("fight",sportsOffset=offset)
            SportsCatalog.DAY->openGameDay(row to offset)
            else->{jumpCategory(key);if(row>=0)sportsPanel?.restore(row,offset)}
        }
    }
    private var sportsPanel:SportsPanel?=null
    private fun initialiseLists(){
        if(!sportsBrowser){
        groups.adapter=LiveRows({groupNames.size}){i,old->
            val row=old as? LinearLayout?:rowLabel();val key=groupNames[i]
            val logo=row.getChildAt(0) as ImageView;val names=row.getChildAt(1) as TextView
            val glyph=if(favoriteBrowser)when(key){"All Favorites"->"★";"Sports Favorites"->"◈";"Movies Favorites"->"▤";"News Favorites"->"▧";"Kids Favorites"->"♧";"Custom"->"▱";else->"▣"} else when(key){"All channels"->"▦";"Favorites"->"★";"Recently watched"->"◷";else->""}
            logo.visibility=if(glyph.isEmpty())View.VISIBLE else View.GONE
            val providerLogo=if(glyph.isEmpty())visibleGroups[key]?.firstOrNull()?.logo.orEmpty() else ""
            logoLoader.bind(logo,providerLogo,0)
            names.text=listOf(glyph,key.removePrefix("› ")).filter{it.isNotEmpty()}.joinToString("  ")
            (row.getChildAt(2) as TextView).text=String.format("%,d",visibleGroups[key]?.size?:0)
            markRow(row,key==selectedGroup)
            if(favoriteBrowser && !portrait && !isHandheld())row.minimumHeight=(resources.displayMetrics.heightPixels*.06f).toInt()
            row
        }
        groups.setOnItemClickListener{_,_,i,_->jumpCategory(groupNames[i])}
        }
        channels.adapter=LiveRows({filtered.size}){i,old->
            val row=old as? LinearLayout?:rowLabel().apply{
                if(sportsBrowser || favoriteBrowser) addView(liveText("",21).apply{gravity=Gravity.CENTER},0,LinearLayout.LayoutParams(dp(39),-1))
            };val s=filtered[i]
            val offset=if(sportsBrowser || favoriteBrowser)1 else 0
            if(sportsBrowser || favoriteBrowser)(row.getChildAt(0) as TextView).text=s.number.ifBlank{(i+1).toString()}
            logoLoader.bind(row.getChildAt(offset) as ImageView,s.logo,if(sportsBrowser)SportsMarks.forStation(s) else SportsMarks.forOptionalStation(s))
            val current=if(i==position)now(s)?.title else null
            (row.getChildAt(offset+1) as TextView).text=if(sportsBrowser || favoriteBrowser)s.name else (s.number.ifBlank{(i+1).toString()}+"    "+s.name)+(current?.let{"\n$it"}?:"")
            (row.getChildAt(offset+2) as TextView).apply{text=if(s.key in favKeys)"★" else "☆";setTextColor(if(s.key in favKeys && !favoriteBrowser)gold else Color.WHITE)}
            markRow(row,i==position);row
        }
        listOf(groups,channels).forEach{
            it.isFocusable=true;it.divider=android.graphics.drawable.ColorDrawable(Signature.edge);it.dividerHeight=1
            it.useNavigationFocus();it.isVerticalScrollBarEnabled=false
        }
        channels.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(a:AdapterView<*>?){}
            override fun onItemSelected(a:AdapterView<*>?,v:View?,i:Int,id:Long){
                if(!channels.hasFocus()||full)return
                val s=filtered.getOrNull(i)?:return
                if(position!=i){
                    val previous=position
                    position=i
                    channels.getChildAt(previous-channels.firstVisiblePosition)?.let{markRow(it,false)}
                    channels.getChildAt(i-channels.firstVisiblePosition)?.let{markRow(it,true)}
                }
                schedulePreview(s)
            }
        }
        channels.setOnScrollListener(object:AbsListView.OnScrollListener{
            override fun onScroll(view:AbsListView?,first:Int,count:Int,total:Int){}
            override fun onScrollStateChanged(view:AbsListView?,state:Int){if(state==AbsListView.OnScrollListener.SCROLL_STATE_IDLE)requestShort()}
        })
        channels.setOnItemClickListener{_,_,i,_->pending?.cancel();position=i;val previewOnly=favoriteBrowser && channels.isInTouchMode && playing?.key!=filtered[i].key
            tune(filtered[i]);if(!previewOnly && playing==filtered[i])expand(true)}
        channels.setOnItemLongClickListener{_,_,i,_->if(favoriteBrowser){position=i;manageFavorites()}else options(filtered[i]);true}
    }
    private fun openEliteLive(){
        screen=browserVideo()
        val live=EliteLiveBoard(this,screen,sections,::navigateSection,{
            ask("Search categories",groupQuery){value->
                groupQuery=value.trim()
                renderLists()
                if(groupNames.isNotEmpty())groups.requestFocus()
            }
        },::programInfo,::liveOptions)
        eliteLive=live
        page.addView(live,-1,-1)
        navButtons.clear();navButtons.addAll(live.tabs)
        groups=live.categories;channels=live.channels
        live.bindLists({visibleGroups[it]?.size?:0},{it in favKeys},::jumpCategory,{station->
            pending?.cancel()
            tune(station)
        },{requestShort()})
        renderLists()
        if(filtered.isEmpty())groups.requestFocus() else channels.requestFocus()
        if(sources.isNotEmpty())(playing?:filtered.getOrNull(position))?.let{tune(it)}
        startDetailsTicker()
    }
    fun guide(sportsView:Boolean=false){
        eliteLive=null
        if(guideWindowOnly)restoreGuideSnapshot()
        sportsBrowser=sportsView
        sportsSlot=null;sportsRowsDrawn=false;sportsDrawFor=null
        sportsListings.clear()
        sportsLiveBadge=null
        if(savedListRoute){savedListGuide();return}
        release();mode="live";full=false;root();page.setPadding(0,0,0,0)
        if(!sportsBrowser && !favoriteBrowser){openEliteLive();return}
        board=LiveBoard(this,sportsBrowser,favoriteBrowser);page.addView(board,-1,-1)
        val clock=TextClock(this).apply{timeZone="America/Los_Angeles";format12Hour="h:mm a '(PT)'";format24Hour="HH:mm '(PT)'"
            gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL;setTextColor(Color.WHITE);textSize=if(portrait)15f else 22f}
        clock.skylineShadow();board.at(clock,1180,4,1504,51)
        val headerInfo=box(false).apply{gravity=Gravity.RIGHT or Gravity.CENTER_VERTICAL}
        val date=TextClock(this).apply{timeZone="America/Los_Angeles";format12Hour="EEE, MMM d";format24Hour=format12Hour;setTextColor(Color.WHITE);textSize=if(portrait)8f else 12f}
        val weatherPrefs=getSharedPreferences("home-dashboard",Context.MODE_PRIVATE)
        val reading=HomeWeather.display(weatherPrefs,System.currentTimeMillis())
        val location=if("Weather unavailable" in reading)"Las Vegas, NV" else reading.substringAfter("Las Vegas, NV","").trim().let{"Las Vegas, NV $it"}
        date.skylineShadow();headerInfo.addView(date);headerInfo.addView(liveText("  |  $location",16).apply{skylineShadow();maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
        board.at(headerInfo,1160,52,1510,90)
        val edges=listOf(15 to 189,205 to 392,407 to 581,597 to 785,801 to 981,997 to 1175,1191 to 1352,1367 to 1525)
        navButtons.clear()
        sections.forEachIndexed{i,(name,destination)->
            val button=chrome(name){navigateSection(destination)}.apply{background=SkylineButton(name,navigationTab=true)}
            navButtons+=button;board.at(button,edges[i].first,119,edges[i].second,179)
        }
        if(favoriteBrowser)board.at(chrome("Manage Favorites"){manageFavorites()},29,749,376,799)
        if(!sportsBrowser)board.at(chrome("Search categories"){ask("Search categories",groupQuery){groupQuery=it;renderLists();groups.requestFocus()}},312,216,377,279)
        countLabel=liveText("",if(favoriteBrowser)26 else 21).apply{gravity=if(favoriteBrowser)Gravity.LEFT or Gravity.CENTER_VERTICAL else Gravity.RIGHT or Gravity.CENTER_VERTICAL;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END}
        board.at(countLabel,648,216,890,278)
        left=box();middle=box();groups=ListView(this);channels=ListView(this);left.addView(groups,-1,-1);middle.addView(channels,-1,-1)
        if(sportsBrowser){
            left.removeAllViews()
            val side=SportsPanel(this,logoLoader,{groupNames},{visibleGroups[it]?.size},{selectedGroup},::sportsChoice){
                ask("Search categories",groupQuery){groupQuery=it;renderLists();groups.requestFocus()}
            }
            sportsPanel=side;groups=side.list;board.at(side,8,198,385,843)
        }else board.at(left,23,290,385,819)
        board.at(middle,417,290,898,819)
        val viewport=if(sportsBrowser)FrameLayout(this).apply{setBackgroundColor(Color.BLACK);sportsSlot=this}
            else browserVideo().also{screen=it}
        board.video=viewport;board.at(viewport,934,217,1519,568)
        if(sportsBrowser || favoriteBrowser){
            sportsLiveBadge=liveText("PLAYING",20).apply{
                gravity=Gravity.CENTER
                background=liveShape(0xff166448.toInt(),0,0)
                visibility=View.GONE
                board.at(this,944,222,1007,254)
            }
        }
        stationLogo=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER};board.at(stationLogo,948,582,1022,653)
        title=liveText("",28).apply{maxLines=2;setTypeface(null,android.graphics.Typeface.BOLD)};board.at(title,1042,578,1508,654)
        val sc=ScrollView(this);info=box();sc.addView(info);detail=info;board.at(sc,948,661,1510,736)
        status=liveText("",21);info.addView(status)
        if(sportsBrowser || favoriteBrowser) {
            sc.visibility=View.GONE
            for((top,bottom) in listOf(574 to 622,639 to 685,690 to 739)){
                val listing=liveText("",20).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
                sportsListings.add(listing);board.at(listing,1084,top,1506,bottom)
            }
        }
        previewProgress=if(sportsBrowser)null else ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{
            progressTintList=android.content.res.ColorStateList.valueOf(if(favoriteBrowser)Signature.gold else gold)
            board.at(this,948,737,1509,742)
        }
        board.at(chrome("Fullscreen"){expand(true)},943,755,1097,809)
        star=chrome("Favorite"){playing?.let{toggle(it)}};board.at(star,1104,755,1259,809)
        board.at(chrome("Program information"){programInfo()},1268,755,1388,809)
        board.at(chrome("More"){liveOptions()},1396,755,1513,809)
        initialiseLists();renderLists();channels.requestFocus()
        if(sportsBrowser)afterSportsRows() else if(sources.isNotEmpty())(if(favoriteBrowser)filtered.getOrNull(position) else playing?:filtered.getOrNull(position))?.let{tune(it)}
        if(favoriteBrowser && filtered.isEmpty())previewFavorite()
        if(sportsBrowser && filtered.isEmpty()){title.text="No sports channels";previewProgress?.visibility=View.GONE;groups.requestFocus()}
        startDetailsTicker()
    }
    private data class SearchResult(val rows:List<Station>,val from:Long,val until:Long)
    private var searchMembers:List<Station>?=null
    private var searchGuide:Map<String,List<Show>>?=null
    private var searchTerm=""
    private var result:SearchResult?=null
    private var searchWork:Job?=null
    private fun searchRows(members:List<Station>,term:String):List<Station>{
        if(term.isBlank()){
            searchWork?.cancel();searchWork=null
            return members
        }
        val now=System.currentTimeMillis();val guide=shows
        if(searchMembers===members && searchGuide===guide && searchTerm==term){
            result?.let{if(now in it.from until it.until)return it.rows}
            if(searchWork?.isActive==true)return emptyList()
        }
        val narrower=if(searchMembers===members && searchGuide===guide && term.startsWith(searchTerm,true))
            result?.takeIf{now in it.from until it.until} else null
        val pool=narrower?.rows?:members
        searchWork?.cancel();searchMembers=members;searchGuide=guide;searchTerm=term;result=null
        fun find(job:Job?):SearchResult {
            var expiry=narrower?.until?:Long.MAX_VALUE
            val hits=ArrayList<Station>()
            for((i,s) in pool.withIndex()){
                if(i%256==0)job?.ensureActive()
                if(s.name.contains(term,true)){hits+=s;continue}
                val listings=guide[s.key]?:continue
                val pos=GuideWindow.first(listings,now)
                val item=listings.getOrNull(pos)?:continue
                val active=now in item.start until item.end
                val edge=if(active)item.end else if(item.start>now)item.start else listings.getOrNull(pos+1)?.start
                if(edge!=null && edge>now)expiry=minOf(expiry,edge)
                if(active && item.title.contains(term,true))hits+=s
            }
            return SearchResult(hits,now,expiry)
        }
        if(pool.size<2000)return find(null).also{result=it}.rows
        pending?.cancel()
        searchWork=scope.launch{
            val found=withContext(Dispatchers.Default){find(coroutineContext[Job])}
            result=found;searchWork=null
            if(mode=="live" && query==term && shows===guide && searchMembers===members && ::channels.isInitialized){
                filtered=found.rows;bindChannelRows(null)
            }
        }
        return emptyList()
    }
    fun renderLists(){
        val rowOffset=if(::channels.isInitialized && channels.selectedItemPosition==position)channels.selectedView?.top else null
        if(savedListRoute){savedListRender();return}
        visibleGroups=if(favoriteBrowser)favoriteGroups() else if(sportsBrowser)sportsIndex else groupsMap();groupNames=(if(sportsBrowser)HighlightCatalog.sidebar(visibleGroups.keys) else visibleGroups.keys).filter{it.contains(groupQuery,true)}
        val members=visibleGroups[selectedGroup].orEmpty()
        filtered=searchRows(members,query)
        bindChannelRows(rowOffset)
    }
    private fun bindChannelRows(rowOffset:Int?){
        favKeys=favorites();position=position.coerceIn(0,(filtered.size-1).coerceAtLeast(0))
        (groups.adapter as BaseAdapter).notifyDataSetChanged();(channels.adapter as BaseAdapter).notifyDataSetChanged()
        val index=groupNames.indexOf(selectedGroup).coerceAtLeast(0)
        if(!sportsBrowser || groups.childCount==0 || !groups.hasFocus() && groups.selectedItemPosition!=index){
            val top=groups.getChildAt(index-groups.firstVisiblePosition)?.top
            if(sportsBrowser && top!=null)groups.setSelectionFromTop(index,top) else groups.setSelection(index)
        }
        if(rowOffset!=null)channels.setSelectionFromTop(position,rowOffset) else channels.setSelection(position)
        eliteLive?.let{it.changed(searchWork?.isActive==true && result==null);return}
        countLabel.text=(if(favoriteBrowser)"★  " else "")+"${selectedGroup.removePrefix("› ")} (${String.format("%,d",filtered.size)})"
    }
    fun guideChanged(){when(mode){"gameday"->gameDay?.guideChanged();"fight"->fight?.guideChanged();"live"->if(::channels.isInitialized){renderLists();updateDetails()};"timeline"->officialGuide?.changed();"sports"->sports()};refreshProgramOverlays()}
    private fun listings(s:Station):String{
        val current=viewingProgram(s);val next=if(singleLive)GuideWindow.upcoming(scheduleFor(s),playbackInstant(s),3) else emptyList()
        val lines=mutableListOf(current?.let{"${time(it.start)} – ${time(it.end)}   ${it.title}"}?:guideState)
        current?.description?.takeIf{it.isNotBlank()}?.let{lines+=it}
        next.forEach{lines+="${time(it.start)} – ${time(it.end)}   ${it.title}"}
        return lines.joinToString("\n")
    }
    fun updateDetails(){if(mode!="live" || !::title.isInitialized || stopped)return
        if(full && (savedListRoute || !toolsOpen))return
        if(savedListRoute){savedListDetails();return}
        val s=playing?:return
        eliteLive?.let{live->
            val instant=playbackInstant(s)
            val guide=if(singleLive)scheduleFor(s) else emptyList()
            val n=if(singleLive)GuideWindow.program(guide,instant) else replayListing
            val next=if(singleLive)GuideWindow.upcoming(guide,instant,1).firstOrNull() else null
            live.update(s,n,instant,next,s.key in favKeys)
            if(toolsOpen)toolDetails()
            return
        }
        val n=viewingProgram(s)
        if(sportsBrowser || favoriteBrowser){
            sportsLiveBadge?.visibility=if(!full && player?.isPlaying==true)View.VISIBLE else View.GONE
            val upcoming=if(singleLive)GuideWindow.upcoming(scheduleFor(s),playbackInstant(s),2) else emptyList()
            sportsListings.forEachIndexed{i,v->
                val show=if(i==0)n else upcoming.getOrNull(i-1)
                v.text=show?.let{"${it.title}\n${time(it.start)} – ${time(it.end)}"}?:if(i==0)guideState else "—"
            }
        }
        title.text=if(sportsBrowser && s.number.isNotBlank())"${s.name} (${s.number})" else s.name+(s.number.takeIf{it.isNotBlank()}?.let{"   ·   Ch. $it"}?:"");logoLoader.bind(stationLogo,s.logo,if(sportsBrowser)SportsMarks.forStation(s) else SportsMarks.forOptionalStation(s))
        status.text=listings(s)+(player?.videoFormat?.takeIf{it.height>0 && it.width>0}?.let{"\n${it.width} × ${it.height}   ${it.sampleMimeType.orEmpty().removePrefix("video/")}"}?:"");previewProgress?.visibility=if(full || n==null)View.GONE else View.VISIBLE
        previewProgress?.progress=n?.let{((playbackInstant(s)-it.start)*100/(it.end-it.start)).toInt().coerceIn(0,100)}?:0
        star.contentDescription=favoriteAction(s)
        star.isSelected=s.key in favKeys
        if(star is TextView)(star as TextView).text=if(star.isSelected)"★ Saved" else "Favorite"
        if(toolsOpen)toolDetails()
    }
    private fun toolDetails(){
        val s=playing?:return
        val instant=playbackInstant(s)
        val n=viewingProgram(s)
        toolFavorite?.text=favoriteAction(s)
        val upcoming=if(singleLive)GuideWindow.upcoming(scheduleFor(s),instant,1).firstOrNull() else null
        val verified=director.switcher.current()?:eventPlayer?.matchForDirector()?:elitePreview?.game?:director.game()?:headerMatch
        toolHeader.bind(s,n,instant,verified,upcoming,guideState)
    }
    internal fun playbackScoresChanged(){
        if(!toolsOpen)return
        headerMatch=null
        toolDetails()
    }
    private fun programInfo(){playing?.let{s->AlertDialog.Builder(this).setTitle(s.name).setMessage(listings(s)).setNeutralButton("Fix listing"){_,_->GuideSettings.channel(this,s)}.setPositiveButton("Close",null).show()}}
    private fun liveOptions(){choices(if(sportsBrowser)"Sports" else "Live TV",listOf("Refresh guide","Aspect ratio","Channel options","Sports Command Center")){when(it){0->refreshGuide(true);1->aspect();2->playing?.let{options(it)};3->director.desk.open()}}}
    private fun aspect(){ensureSportsVideo();choices("Aspect ratio",listOf("Fit","Fill","Zoom")){screen.resizeMode=listOf(0,3,4)[it]}}
    private lateinit var toolRow:LinearLayout
    private lateinit var toolReturn:Button
    private var portraitTools=false
    private val toolsOpen get()=::toolPanel.isInitialized && toolPanel.isShown
    internal fun singleFullscreen()=when(mode){
        SportsCenter.MODE->elitePreview?.fullscreen==true
        "timeline"->officialGuide?.immersivePlayback==true
        "gameday"->gameDay?.quickAvailable==true
        "fight"->fight?.expanded==true
        "event"->playing!=null
        "live"->full
        else->false
    }
    // A single, reusable two-line panel. Narrow phones scroll the same row horizontally.
    private fun installBrowserTools(){
        val holder=findViewById<FrameLayout>(android.R.id.content)
        val narrow=portrait
        if(::toolPanel.isInitialized){
            if(portraitTools==narrow){
                if(toolPanel.parent==null)holder.addView(toolPanel)
                return
            }
            (toolPanel.parent as? ViewGroup)?.removeView(toolPanel)
        }
        portraitTools=narrow
        val size=resources.displayMetrics
        val w=holder.width.takeIf{it>0}?:size.widthPixels
        val h=holder.height.takeIf{it>0}?:size.heightPixels
        toolPanel=PlaybackPanel(this)
        holder.addView(toolPanel,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply{
            leftMargin=(w*.016f).toInt();rightMargin=leftMargin;bottomMargin=(h*.024f).toInt()
        })
        toolHeader=PlaybackHeader(this)
        toolPanel.addView(toolHeader,weighted(true,.63f))
        toolRow=box(false).apply{isBaselineAligned=false;tag="playback-actions"}
        val strip=if(narrow)HorizontalScrollView(this).apply{
            isHorizontalScrollBarEnabled=false;isFocusable=false;addView(toolRow,-2,-1)
        }else toolRow
        toolPanel.addView(strip,weighted(true,.31f).apply{
            topMargin=(h*(if(narrow).009f else .016f)).toInt()
        })
        val actions=listOf<Pair<String,()->Unit>>(
            "RETURN TO GAME" to {returnToGame()},
            "Recent Channels" to {playbackList(false)},
            "Channels" to {pickChannel()},
            "Add to Favorites" to {playing?.let(::toggle);toolDetails();armHide()},
            "Aspect" to {aspect()},
            "Info" to {programInfo()},
            "Director" to {hideOverlay();director.desk.open()},
            "Player" to {hideOverlay();providerPlayback.standalone()})
        for((i,entry) in actions.withIndex()){
            val (name,fn)=entry
            val factor=when(i){0->1.7f;1->1.78f;2->1.22f;3->1.58f;4->1.1f;5->.85f;6->1.17f;else->1f}
            val button=PlaybackButton(this,i,name,fn)
            if(i==0)toolReturn=button
            if(i==3)toolFavorite=button
            val params=if(narrow)LinearLayout.LayoutParams(dp((100*factor).toInt()),-1) else weighted(false,factor)
            params.marginStart=maxOf(2,(w*.0032f).toInt());params.marginEnd=params.marginStart
            toolRow.addView(button,params)
            if(i==2 && elitePreview!=null){
                val feeds=PlaybackButton(this,8,"Broadcasts"){
                    hideOverlay()
                    sportsCenter?.dayBroadcasts()
                }
                val size=if(narrow)LinearLayout.LayoutParams(dp(138),-1) else weighted(false,1.38f)
                size.marginStart=params.marginStart;size.marginEnd=params.marginEnd
                toolRow.addView(feeds,size)
            }
        }
    }
    private fun hideOverlay(){
        hideTools?.cancel();headerLookup?.cancel();headerLookup=null;headerMatch=null
        if(::toolPanel.isInitialized){toolPanel.visibility=View.GONE;toolHeader.releaseArt()}
        if(singleFullscreen() && ::screen.isInitialized){
            val restore=beforeTools?.takeIf{it.isShown && it.isAttachedToWindow}
            if(restore?.requestFocus()!=true)screen.requestFocus()
        }
        beforeTools=null
    }
    private fun showTools(){
        if(!singleFullscreen() || playing==null)return
        if(!toolsOpen)beforeTools=currentFocus
        director.dismissNotice();clearBanner()
        installBrowserTools()
        screen.hideController();screen.useController=false;toolPanel.visibility=View.VISIBLE
        toolReturn.visibility=if(director.hasReturn)View.VISIBLE else View.GONE
        (toolRow.parent as? HorizontalScrollView)?.scrollTo(0,0)
        val first=toolRow.getChildAt(if(director.hasReturn)0 else 1)
        if(!first.isInTouchMode)first.requestFocus()
        toolDetails();armHide()
        val station=playing?:return
        if(singleLive && elitePreview==null && director.game()==null && eventPlayer?.matchForDirector()==null && director.switcher.current()==null){
            headerLookup?.cancel()
            val guide=scheduleFor(station)
            val candidate=gameDay?.matchForDirector()
            headerLookup=scope.launch{
                val match=director.cachedScore(station,guide,candidate)
                if(toolsOpen && singleLive && playing?.key==station.key && !stopped){
                    headerMatch=match;toolDetails()
                }
            }
        }
    }
    private fun armHide(){hideTools?.cancel();hideTools=scope.launch{delay(5000);hideOverlay()}}
    private fun pickChannel(){
        hideTools?.cancel()
        if(mode=="event" && eventPlayer?.channelOnly!=true){hideOverlay();eventPlayer?.channels();return}
        val items=when(mode){
            SportsCenter.MODE->elitePreview?.stations().orEmpty()
            "event"->lineup.channels.filter(::eventAllowed)
            "timeline"->officialGuide?.channelItems().orEmpty()
            "gameday"->gameDay?.channelItems().orEmpty()
            "fight"->fight?.channelItems().orEmpty()
            else->filtered
        }
        if(items.isEmpty()){hideOverlay();playbackList(false);return}
        val list=ListView(this)
        list.adapter=LiveRows({items.size}){i,old->(old as? TextView?:label("",16f)).apply{text="${items[i].number}   ${items[i].name}";minHeight=dp(40)}}
        val dialog=AlertDialog.Builder(this).setTitle(if(mode=="live")selectedGroup else "Channels").setView(list).setNegativeButton("Close",null).create()
        list.setOnItemClickListener{_,_,i,_->
            val s=items[i]
            when(mode){
                SportsCenter.MODE->elitePreview?.tuneStation(s)
                "event"->eventPlayer?.pickStation(s)
                "timeline"->officialGuide?.quickTune(s)
                "gameday"->gameDay?.quickTune(s)
                "fight"->fight?.quickTune(s)
                else->{position=i;tune(s)}
            }
            dialog.dismiss()
        }
        dialog.setOnDismissListener{if(singleFullscreen())showTools()};dialog.show()
        list.setSelection(items.indexOfFirst{it.key==playing?.key}.coerceAtLeast(0));list.requestFocus()
    }
    private fun startDetailsTicker(){detailsRefresh?.cancel();detailsRefresh=null;startGuideTicker()}
    fun expand(on:Boolean){
        if(savedListRoute){savedListExpand(on);return}
        if(on && sportsBrowser && mode=="live" && !full){
            if(playing==null)filtered.getOrNull(position)?.let{tune(it)}
            if(playing!=null)ensureSportsVideo()
        }
        if(playing==null || on==full)return
        eliteLive?.let{live->
            pending?.cancel()
            full=on
            if(on)noteFullscreenPlayback()
            screen.useController=false;screen.hideController();hideOverlay()
            live.expanded(on)
            if(!on){updateDetails();requestShort()}
            return
        }
        if(on){browserAnchor=filtered.getOrNull(position)?.key;savedTop=channels.firstVisiblePosition;savedOffset=channels.getChildAt(position-savedTop)?.top?:0;entryPosition=position}
        pending?.cancel();full=on;board.fullscreen=on
        if(on)noteFullscreenPlayback()
        for(i in 0 until board.childCount){val v=board.getChildAt(i);if(v!==board.video)v.visibility=if(on)View.GONE else View.VISIBLE}
        screen.useController=false;screen.hideController();hideOverlay()
        if(on)screen.requestFocus() else{
            channels.requestFocus()
            if(browserAnchor!=null){
                val anchorIndex=filtered.indexOfFirst{it.key==browserAnchor}
                if(anchorIndex>=0)position=anchorIndex
                val restored=filtered.getOrNull(position)
                if(restored!=null && restored.key!=playing?.key)tune(restored) else if(restored==null && favoriteBrowser)previewFavorite()
                browserAnchor=null
            }
            if(sportsBrowser || favoriteBrowser){info.parent.let{(it as View).visibility=View.GONE};updateDetails()}
            if(position==entryPosition || favoriteBrowser){channels.setSelectionFromTop(position,savedOffset)}
            else channels.setSelection(position)
            (channels.adapter as BaseAdapter).notifyDataSetChanged();updateDetails()
        }
    }
    private var touchX=0f
    private var touchY=0f
    private var tracking=false
    private var consumedSwipe=false
    private fun fullscreenStation():Station?=when{
        toolsOpen->null
        mode=="multi" && tileExpanded!=null && !multiBoard.controlsVisible->assigned[tileExpanded]
        mode=="fight" && fight?.expanded==true->playing
        mode=="timeline" && officialGuide?.quickAvailable==true->playing
        mode=="gameday" && gameDay?.quickAvailable==true->playing
        mode=="live" && full->playing
        else->null
    }
    private var playbackDialog:android.app.Dialog?=null
    private var listLookup:Job?=null
    internal fun openPlaybackGrid(){
        val station=playing?:return
        leftForSection=true
        when(mode){
            "gameday"->gameDay?.back()
            "fight"->fight?.back()
            "timeline"->officialGuide?.back()
            "live"->expand(false)
        }
        openSection("multi",station.key)
    }
    internal fun playbackList(favorite:Boolean){
        if(playbackDialog!=null || listLookup?.isActive==true || stopped)return
        val slot=if(mode=="multi")tileExpanded else null
        val current=(if(slot!=null)assigned[slot] else playing)?:return
        val keys=if(favorite)favorites().toList() else watchedChannels()
        val stations=lineup.channels
        val index=when{
            groupedFor===stations->keyedStations
            favoriteStations===stations->favoriteIndex?.byKey
            else->null
        }
        val originalMode=mode
        hideOverlay()
        listLookup=scope.launch{
            // Reuse the browser index. If it is cold, collect only requested keys off the UI thread.
            val rows=if(index!=null)PlaybackChannels.resolve(keys,index) else withContext(Dispatchers.Default){
                val wanted=keys.toSet()
                PlaybackChannels.resolve(keys,stations.asSequence().filter{it.key in wanted}.associateBy{it.key})
            }
            if(stopped || isFinishing || mode!=originalMode || lineup.channels!==stations ||
                (if(slot!=null)assigned[slot] else playing)?.url!=current.url || slot!=tileExpanded)return@launch
            val items=if(favorite)rows.filter{it.url!=current.url && eventAllowed(it)}
                else rows.filter(::eventAllowed).take(PlaybackChannels.LIMIT)
            if(items.isEmpty()){
                message(if(favorite)"No other favorite channels" else "No recent channels yet")
                return@launch
            }
            showPlaybackList(items,favorite,slot,current)
        }
    }
    private fun recentRow(s:Station,rowH:Int,inset:Int,current:Boolean)=box(false).apply{
        layoutParams=AbsListView.LayoutParams(-1,rowH)
        gravity=Gravity.CENTER_VERTICAL
        setPadding(inset,0,inset,0)
        val mark=SportsMarks.forOptionalStation(s)
        if(s.logo.isNotBlank() || mark!=0){
            val icon=ImageView(this@PlayerActivity).apply{scaleType=ImageView.ScaleType.FIT_CENTER}
            addView(icon,rowH-inset,rowH-inset)
            logoLoader.bind(icon,s.logo,mark)
        }
        val info=box()
        addView(info,weighted(false))
        val name=listOf(s.number,s.name).filter{it.isNotBlank()}.joinToString("  ")
        info.addView(liveText(if(current)"▶  "+name else name,20).apply{
            isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END
        },weighted(true,1.2f))
        now(s)?.let{p->info.addView(liveText(time(p.start)+" – "+time(p.end)+"   "+p.title,16).apply{
            setTextColor(Signature.gray);isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END
        },weighted(true))}
    }
    private fun showPlaybackList(items:List<Station>,favorite:Boolean,slot:Int?,current:Station){
        val root=findViewById<FrameLayout>(android.R.id.content)
        val w=root.width.takeIf{it>0}?:resources.displayMetrics.widthPixels
        val h=root.height.takeIf{it>0}?:resources.displayMetrics.heightPixels
        val rowH=maxOf(dp(40),(h*if(favorite).059f else .074f).toInt()).coerceAtMost(h/6)
        val compactRows=if(favorite)null else items.map{recentRow(it,rowH,maxOf(3,rowH/6),it.url==current.url)}
        val inset=maxOf(3,rowH/6)
        val list=ListView(this).apply{
            tag="playback-channel-list";selector=liveFocus();setDrawSelectorOnTop(true)
            dividerHeight=0;isFocusable=true
            adapter=LiveRows({items.size}){i,old->
                compactRows?.get(i) ?: (old as? TextView?:liveText("",23)).apply{
                    text=listOf(items[i].number,items[i].name).filter{it.isNotBlank()}.joinToString("   ")
                    isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END
                    setPadding(inset,0,inset,0);setHeight(rowH)
                }
            }
        }
        val panel=box().apply{
            background=EliteMetal.smoked(context)
            setPadding(inset,0,inset,inset)
            addView(liveText(if(favorite)"Favorites" else "Recent Channels",24),-1,rowH)
            addView(list,-1,rowH*minOf(items.size,5,(h*2/3/rowH).coerceAtLeast(1)))
        }
        val dialog=android.app.Dialog(this)
        playbackDialog=dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(panel)
        dialog.window?.apply{
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setGravity(Gravity.BOTTOM or Gravity.START)
            attributes=attributes.apply{x=inset;y=inset}
        }
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener{
            if(playbackDialog===dialog)playbackDialog=null
            if(!stopped && singleFullscreen())screen.requestFocus()
        }
        list.setOnItemClickListener{_,_,i,_->
            val next=items[i]
            dialog.dismiss()
            if(!eventAllowed(next) || stopped || isFinishing || next.url==current.url)return@setOnItemClickListener
            when{
                slot!=null && tileExpanded==slot->{
                    val existing=assigned.entries.firstOrNull{it.value.url==next.url && it.key in tiles}
                    if(existing!=null)expandTile(existing.key) else attach(slot,next)
                }
                mode=="multi"->Unit
                elitePreview?.fullscreen==true->{
                    if(elitePreview?.tuneStation(next)!=true){
                        // An explicit non-game recent channel must not inherit the game's score or recovery lock.
                        elitePreview?.leaveFull()
                        openDirectorGame(EventRequest(next.name,choice=EventCoverage.option(next,null,"Channel")))
                    }
                }
                mode=="event"->eventPlayer?.pickStation(next)
                mode=="fight"->fight?.quickTune(next)
                mode=="timeline"->officialGuide?.quickTune(next)
                mode=="gameday"->gameDay?.quickTune(next)
                else->{filtered.indexOfFirst{it.key==next.key}.takeIf{it>=0}?.let{position=it};tune(next)}
            }
        }
        dialog.show()
        dialog.window?.setLayout((w*if(w<h).87f else .40f).toInt(),-2)
        list.requestFocus()
        // Keep one-press switching to the previous station, with the newest still first.
        if(!favorite && items.size>1 && items.first().url==current.url)list.setSelection(1)
    }
    private var banner:PopupWindow?=null
    private var bannerJob:Job?=null
    private var bannerLabel:TextView?=null
    private var bannerDetails=false
    private fun clearBanner(){bannerJob?.cancel();banner?.dismiss();banner=null;bannerLabel=null}
    private fun bannerText(station:Station,details:Boolean):String{
        val event=viewingProgram(station)
        return listOfNotNull(listOf(station.number,station.name).filter{it.isNotBlank()}.joinToString("   "),
            event?.let{time(it.start)+" – "+time(it.end)+"   "+it.title}?:guideState,
            event?.description?.takeIf{details && it.isNotBlank()}).joinToString("\n")
    }
    internal fun refreshProgramOverlays(){
        if(toolsOpen)toolDetails()
        val label=bannerLabel?:return
        val station=playing?:return
        val text=bannerText(station,bannerDetails)
        if(label.text.toString()!=text)label.text=text
    }
    private fun channelBanner(details:Boolean){
        val station=playing?:return
        clearBanner()
        bannerDetails=details
        val info=label("",16f).apply{
            setPadding(dp(18),dp(8),dp(18),dp(8))
            background=EliteMetal.smoked(context)
            maxLines=if(details)5 else 2
            text=bannerText(station,details)
        }
        bannerLabel=info
        banner=PopupWindow(info,-2,-2,false).apply{isTouchable=false;showAtLocation(screen,Gravity.BOTTOM or Gravity.START,dp(12),dp(12))}
        bannerJob=scope.launch{delay(5000);clearBanner()}
    }
    private fun singleRemote(e:KeyEvent):Boolean{
        if(mode=="multi" || fullscreenStation()==null)return false
        if(screen.isControllerFullyVisible)return false
        val key=e.keyCode
        if(key !in listOf(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN))return false
        if(e.action!=KeyEvent.ACTION_DOWN || e.repeatCount>0)return true
        /* GAMEDAY_UPDOWN_BROADCAST_FIX */
        when(key){
            KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_UP->if(elitePreview?.fullscreen==true){
                val step=if(key==KeyEvent.KEYCODE_DPAD_DOWN)1 else -1
                elitePreview?.cycleBroadcast(step){message("No other broadcast available for this game")}
            }else if(mode=="gameday"){
                val step=if(key==KeyEvent.KEYCODE_DPAD_DOWN)1 else -1
                gameDay?.stepChannel(step)
                channelBanner(false)
            }else if(key==KeyEvent.KEYCODE_DPAD_DOWN){
                showTools()
            }else{
                channelBanner(true)
            }
            else->{
                val step=if(key==KeyEvent.KEYCODE_DPAD_RIGHT)1 else -1
                when(mode){
                    "timeline"->officialGuide?.stepChannel(step)
                    "fight"->fight?.step(step)
                    "gameday"->gameDay?.stepChannel(step)
                    else->if(filtered.isNotEmpty()){
                        position=(position+step).coerceIn(filtered.indices);tune(filtered[position])
                    }
                }
                channelBanner(false)
            }
        }
        return true
    }
    private var openingToolsKey=-1
    private var centerBackOwner:SportsCenter?=null
    private val fightAlerts by lazy{FightAlertView(this)}
    override fun dispatchKeyEvent(e:KeyEvent):Boolean{
        if(alertPair?.key(e)==true)return true
        if(fightAlerts.key(e) || mode!="multi" && director.key(e))return true
        if(centerVisible && (sportsCenter?.networkVisible==true || elitePreview?.fullscreen!=true || !::screen.isInitialized)){
            if(e.keyCode==KeyEvent.KEYCODE_MENU){
                if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)sectionMenu()
                return true
            }
            if(e.keyCode==KeyEvent.KEYCODE_BACK){
                // Dialog dismissal, focus changes and remote repeats can deliver an orphan UP.
                if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)centerBackOwner=sportsCenter
                if(e.action==KeyEvent.ACTION_UP){
                    val owner=centerBackOwner;centerBackOwner=null
                    if(!e.isCanceled && owner===sportsCenter)exitCenter()
                }
                return true
            }
            return super.dispatchKeyEvent(e)
        }
        if(mode in listOf("live","settings","sports","gameday","timeline","fight") && !full && !toolsOpen && !singleFullscreen() && e.keyCode==KeyEvent.KEYCODE_MENU){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)sectionMenu()
            return true
        }
        if(e.action==KeyEvent.ACTION_UP && e.keyCode==openingToolsKey){openingToolsKey=-1;return true}
        if(singleFullscreen() && (e.keyCode==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || e.keyCode==KeyEvent.KEYCODE_MEDIA_PAUSE || e.keyCode==KeyEvent.KEYCODE_MEDIA_PLAY)){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)player?.let{p->
                if(e.keyCode==KeyEvent.KEYCODE_MEDIA_PAUSE || e.keyCode==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && p.playWhenReady)p.pause() else p.play()
            }
            return true
        }
        if(toolsOpen){
            val key=e.keyCode
            if(key==KeyEvent.KEYCODE_BACK){
                if(e.action==KeyEvent.ACTION_DOWN){openingToolsKey=key;hideOverlay()}
                return true
            }
            if(e.action==KeyEvent.ACTION_DOWN)armHide()
            if(key==KeyEvent.KEYCODE_DPAD_LEFT || key==KeyEvent.KEYCODE_DPAD_RIGHT){
                if(e.action==KeyEvent.ACTION_DOWN){
                    val first=if(toolReturn.visibility==View.VISIBLE)0 else 1
                    // The window can lag behind the row when a remote key follows menu entry.
                    val i=(first until toolRow.childCount).firstOrNull{toolRow.getChildAt(it).hasFocus()}
                    val step=if(key==KeyEvent.KEYCODE_DPAD_RIGHT)1 else -1
                    val next=if(i==null)first else (i+step).coerceIn(first,toolRow.childCount-1)
                    val button=toolRow.getChildAt(next)
                    if(!button.requestFocus())button.requestFocusFromTouch()
                }
                return true
            }
            if(key==KeyEvent.KEYCODE_DPAD_DOWN || key==KeyEvent.KEYCODE_DPAD_UP)return true
            if(e.repeatCount>0 && key in listOf(KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_NUMPAD_ENTER))return true
            return super.dispatchKeyEvent(e)
        }
        if(singleFullscreen() && !screen.isControllerFullyVisible &&
            (e.keyCode==KeyEvent.KEYCODE_ENTER || e.keyCode==KeyEvent.KEYCODE_DPAD_CENTER ||
             e.keyCode==KeyEvent.KEYCODE_NUMPAD_ENTER || (e.keyCode==KeyEvent.KEYCODE_DPAD_DOWN && mode!="gameday" && elitePreview?.fullscreen!=true) || mode=="live" && !savedListRoute && e.keyCode==KeyEvent.KEYCODE_MENU)){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0){openingToolsKey=e.keyCode;showTools()}
            return true
        }
        val expanded=tileExpanded
        if(mode=="multi" && expanded!=null && !multiBoard.controlsVisible &&
            e.keyCode in listOf(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT)){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0){
                val step=if(e.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT)1 else -1
                val next=MultiLayout.cycle(expanded,layoutCount,assigned.keys,step)
                if(next!=expanded)expandTile(next)
            }
            return true
        }
        // A phone may have no focused view after dismissing the toolbar. Route the
        // sports arrows before any generic channel navigation, even in touch mode.
        if(mode==SportsCenter.MODE && (e.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT || e.keyCode==KeyEvent.KEYCODE_DPAD_LEFT)
            && sportsCenter?.fullscreenGameKey(e)==true)return true
        if(mode=="event" && directorReady() && eventPlayer?.remote(e)==true)return true
        if(singleRemote(e))return true
        if(singleFullscreen() && screen.isControllerFullyVisible &&
            e.keyCode in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER))
            return super.dispatchKeyEvent(e)
        if(browseKey(e))return true
        if(mode=="settings" && e.keyCode==KeyEvent.KEYCODE_MENU && e.action==KeyEvent.ACTION_DOWN && sources.isNotEmpty()){if(e.repeatCount==0)sectionMenu();return true}
        if(e.keyCode==KeyEvent.KEYCODE_MENU && (mode=="gameday" || savedListRoute) && mode!="multi" && fullscreenStation()!=null){if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)fullscreenFavorite();return true}
        if(e.keyCode==KeyEvent.KEYCODE_BOOKMARK && mode!="multi" && fullscreenStation()!=null){if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)playing?.let(::toggle);return true}
        if(mode=="multi" && expanded!=null && !multiBoard.controlsVisible && e.keyCode==KeyEvent.KEYCODE_DPAD_DOWN){
            if(e.action==KeyEvent.ACTION_DOWN && e.repeatCount==0)tileMenu(expanded)
            return true
        }
        if(mode=="timeline" && officialGuide?.key(e)==true)return true
        if(mode=="multi" && ::multiBoard.isInitialized && e.action==KeyEvent.ACTION_DOWN &&
            e.keyCode in listOf(KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER)){
            markMultiNavigation()
            if(e.keyCode==KeyEvent.KEYCODE_DPAD_DOWN && !multiBoard.controlsVisible && tileExpanded==null &&
                multiBoard.bottom(tileViews.indexOf(currentFocus))){
                multiBoard.showControls(true);return true
            }
        }
        if(full && savedListRoute && e.action==KeyEvent.ACTION_DOWN && !screen.isControllerFullyVisible && filtered.isNotEmpty()){
            val step=when(e.keyCode){KeyEvent.KEYCODE_CHANNEL_UP,KeyEvent.KEYCODE_DPAD_UP->1;KeyEvent.KEYCODE_CHANNEL_DOWN,KeyEvent.KEYCODE_DPAD_DOWN->-1;else->0};if(step!=0){position=(position+step).coerceIn(filtered.indices);tune(filtered[position]);return true}
        }
        if(full && !savedListRoute && e.action==KeyEvent.ACTION_DOWN){
            val native=screen.isControllerFullyVisible
            val step=when(e.keyCode){KeyEvent.KEYCODE_CHANNEL_UP->1;KeyEvent.KEYCODE_CHANNEL_DOWN->-1
                KeyEvent.KEYCODE_DPAD_UP->if(!native)1 else 0;KeyEvent.KEYCODE_DPAD_DOWN->if(!native)-1 else 0;else->0}
            if(step!=0 && filtered.isNotEmpty()){position=(position+step).coerceIn(filtered.indices);tune(filtered[position]);return true}
        };return super.dispatchKeyEvent(e)
    }
    override fun onBackPressed(){
        alertPair?.let{it.close();return}
        if(fightAlerts.back() || director.alertBack())return
        if(toolsOpen && elitePreview?.fullscreen==true){hideOverlay();return}
        if(centerVisible){exitCenter();return}
        if(toolsOpen){hideOverlay();return}
        if(singleFullscreen() && ::screen.isInitialized && screen.isControllerFullyVisible){screen.hideController();return}
        if(mode=="event"){eventPlayer?.pause();release();finish();return}
        if(mode=="providers"){settings();return}
        if(banner!=null){clearBanner();return}
        if(mode=="fight"){if(fight?.back()!=true)finish();return}
        if(mode=="timeline"){if(officialGuide?.back()==true)return;officialGuide?.close();officialGuide=null}
        if(mode=="multi" && ::multiBoard.isInitialized && multiBoard.controlsVisible){hideMultiControls();return};if(mode=="multi" && tileExpanded!=null){expandTile(null);return};if(mode=="multi"){finish();return};if(mode=="gameday"){gameDay?.back();return};when{full->expand(false); mode==intent.getStringExtra("mode") && mode in listOf("timeline","sports","multi")->finish();mode=="timeline"||mode=="sports"||mode=="multi"->{endMulti();guide()};else->{stopped=true;release();super.onBackPressed()}}}
    private var officialGuide:OfficialGuide?=null
    fun timeline(cachedLocals:List<Station>?=null){
        val session=officialGuide?.session()
        officialGuide?.close()
        release();full=false;mode="timeline";root()
        officialGuide=OfficialGuide(this,{manual->
            if(manual || sources.getOrNull(active)?.let{GuideSync.due(this,it)}==true)refreshGuide(manual)
        },{stations->requestShort(null,stations)},cachedLocals,session).also{it.open()}
    }
    fun watch(s:Station){endMulti();selectedGroup="All channels";query="";position=lineup.channels.indexOf(s).coerceAtLeast(0);playing=s;guide();expand(true)}
    internal fun replayUrl(s:Station,p:Show):String?{
        val source=sources.getOrNull(active)?:return null
        if(s.archive<=0 || !source.xtream || p.start<System.currentTimeMillis()-s.archive*86400000L)return null
        val stamp=java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm",java.util.Locale.US).apply{ProviderZone.zone(source)?.let{timeZone=it}}.format(Date(p.start))
        return android.net.Uri.parse(source.url).buildUpon().appendPath("timeshift").appendPath(source.user).appendPath(source.pass)
            .appendPath(((p.end-p.start)/60000).coerceAtLeast(1).toString()).appendPath(stamp).appendPath(s.streamId+".ts").build().toString()
    }
    fun program(s:Station,p:Show){val now=System.currentTimeMillis();when{
        p.start>now->schedule(s,p);p.end>now->watch(s);else->{
            val uri=replayUrl(s,p)?:return message("Replay unavailable for this listing")
            watch(s);tune(s,uri,p)
        }
    }}
    fun options(s:Station){choices(s.name,listOf("Watch fullscreen","Toggle favorite","Custom groups","Audio & subtitles","Fix program listing")){when(it){0->if(sportsBrowser && mode=="live"){position=filtered.indexOf(s).coerceAtLeast(0);tune(s);expand(true)}else watch(s);1->toggle(s);2->custom(s);3->{if(playing!=s)tune(s);expand(true);screen.showController()};4->GuideSettings.channel(this,s)}}}
    private val sportsOwner=Any()
    private var sportsBrowser = false
    private var sportsIndex: Map<String,List<Station>> = emptyMap()
    internal fun sportsReady()=indexedSports===lineup.channels
    private var indexedSports: List<Station>? = null
    private var sportsCache:SportsIndex?=null
    private var sportsEvents=emptyMap<String,String>()
    private var eventRefresh=0L
    internal fun gameDayFeeds(events:Map<String,String>){
        eventRefresh=android.os.SystemClock.elapsedRealtime()
        if(events==sportsEvents)return
        sportsEvents=events;queueSportsUpdate()
    }
    private var sportsWork:Job?=null
    private val changedSportsKeys=mutableSetOf<String>()
    private var fullSportsUpdate=false
    private var sportsUpdatePending=false
    private fun queueSportsUpdate(key:String?=null){
        if(android.os.SystemClock.elapsedRealtime()-eventRefresh>120000L)sportsEvents=emptyMap()
        val cache=sportsCache?:return
        if(indexedSports!==lineup.channels || !sportsBrowser)return
        if(key==null)fullSportsUpdate=true else changedSportsKeys+=key
        sportsUpdatePending=true
        if(sportsWork?.isActive==true)return
        sportsWork=scope.launch{
            while(sportsUpdatePending && cache===sportsCache && indexedSports===lineup.channels){
                sportsUpdatePending=false
                val keys=if(fullSportsUpdate)null else changedSportsKeys.toSet()
                fullSportsUpdate=false;changedSportsKeys.clear()
                val guide=shows;val events=sportsEvents
                val updated=withContext(Dispatchers.Default){cache.update(guide,System.currentTimeMillis(),keys,events,sportsOwner)}
                if(cache!==sportsCache || indexedSports!==lineup.channels)return@launch
                if(updated===sportsIndex)continue
                val anchor=filtered.getOrNull(position)
                sportsIndex=updated
                if(mode=="gameday")gameDay?.categoriesChanged()
                if(mode=="live" && sportsBrowser && ::channels.isInitialized){
                    if(selectedGroup !in updated)selectedGroup=SportsCatalog.ALL
                    val members=updated[selectedGroup].orEmpty()
                    if(query.isBlank() && anchor!=null)position=members.indexOf(anchor).coerceAtLeast(0)
                    renderLists()
                    if(!full && playing!=null && playing !in sportsResult){
                        val replacement=filtered.getOrNull(position)
                        if(replacement!=null)tune(replacement) else {release();playing=null;updateDetails();startDetailsTicker()}
                    }
                }
            }
        }
    }
    val sportsResult get() = sportsIndex[SportsCatalog.ALL].orEmpty()
    internal fun fightIcon(cat:String)=if(cat==HIGHLIGHTS)R.drawable.sports_highlights_icon else sportsIcons.getOrNull(if(cat==FIGHT)7 else SportsCatalog.labels.indexOf(cat)) ?: SportsMarks.forLeague(cat)
    private val sportsIcons = intArrayOf(R.drawable.sports_icon_0, R.drawable.sports_icon_1, R.drawable.sports_icon_2, R.drawable.sports_icon_3, R.drawable.sports_icon_4, R.drawable.sports_icon_5, R.drawable.sports_icon_6, R.drawable.sports_icon_7, R.drawable.sports_icon_8, R.drawable.sports_icon_9, R.drawable.sports_icon_10, R.drawable.sports_icon_11, R.drawable.sports_icon_12)
    private val sportsListings = mutableListOf<TextView>()
    private var sportsLiveBadge: TextView? = null
    private var gameDay:GameDay?=null
    private fun openGameDay(focus:Pair<Int,Int>){
        startActivity(Intent(this,PlayerActivity::class.java).putExtra("mode",SportsCenter.MODE).putExtra("elite-day",true))
    }
    private data class BrowserReturn(val place:ChannelPlace?,val top:Int,val topY:Int,
        val group:Int,val groupY:Int,val focus:View?)
    private var returningToBrowser:BrowserReturn?=null
    private var leftForSection=false
    private fun openSection(destination: String, initialStation:String?=null,sportsOffset:Int?=null,highlights:TeamHighlights?=null) {
        if(mode=="live" && !full && ::channels.isInitialized && channels.isShown){
            val g=groups.selectedItemPosition
            returningToBrowser=BrowserReturn(rememberChannel(),channels.firstVisiblePosition,channels.getChildAt(0)?.top?:0,
                g,groups.getChildAt(g-groups.firstVisiblePosition)?.top?:0,currentFocus)
        }
        leftForSection=true
        if(mode=="multi" && tileViews.isNotEmpty()){preset=currentSlots();resumeExpanded=tileExpanded;endMulti()}
        release()
        if(destination=="highlights"){
            val names=ArrayList(sportsIndex.keys.take(1000))
            startActivityForResult(HighlightsActivity.launchIntent(this,highlights)
                .putExtra("sports-offset",sportsOffset?:groups.selectedView?.top?:0).putStringArrayListExtra("categories",names)
                .putExtra("counts",names.map{sportsIndex[it].orEmpty().size}.toIntArray()),966)
            return
        }
        val next=android.content.Intent(this,PlayerActivity::class.java).putExtra("mode",destination)
        if(destination=="multi" && initialStation!=null)next.putExtra("initial-multi-station",initialStation)
        if(destination=="fight"){val names=sportsIndex.keys.take(1000);next.putExtra("sports-offset",sportsOffset?:groups.selectedView?.top?:0).putStringArrayListExtra("fight-categories",ArrayList(names));next.putExtra("fight-counts",names.map{sportsIndex[it].orEmpty().size}.toIntArray());startActivityForResult(next,966)} else startActivity(next)
    }
    private var fightReturn:String?=null
    override fun onPostResume(){super.onPostResume();val next=fightReturn?:return;fightReturn=null
        if(mode=="live" && sportsBrowser){if(next.startsWith("nav:")){returningOffset=null;navigateSection(next.removePrefix("nav:"))}else sportsChoice(next)}
    }
    private fun restoreBrowser(saved:BrowserReturn){
        if(eliteLive!=null)playing?.let{tune(it)}
        val anchor=saved.place
        if(anchor!=null && filtered.isNotEmpty()){
            position=BrowserPosition.resolve(filtered,anchor.key,anchor.index)
            if(eliteLive==null)filtered[position].let{if(it!=playing || player==null)tune(it)}
        }
        if(!page.isInTouchMode)saved.focus?.takeIf{it.isShown}?.requestFocus()
        if(saved.group in groupNames.indices)groups.setSelectionFromTop(saved.group,saved.groupY)
        if(filtered.isNotEmpty()){
            if(page.isInTouchMode)channels.setSelectionFromTop(saved.top.coerceIn(filtered.indices),saved.topY)
            else channels.setSelectionFromTop(position,anchor?.y?:0)
        }
    }
    private var openingSportsFor:List<Station>?=null
    private fun initialSportsCategory(){
        val key=intent.getStringExtra("initial-sport")?:return
        if(key !in listOf(SportsCatalog.DAY,FIGHT,HIGHLIGHTS) && key !in sportsIndex)return
        intent.removeExtra("initial-sport")
        sportsChoice(key)
    }
    private fun showSportsUpdate(index:Map<String,List<Station>>){
        if(index===sportsIndex)return
        val anchor=filtered.getOrNull(position)
        sportsIndex=index
        if(mode=="gameday")gameDay?.categoriesChanged()
        if(!sportsBrowser || mode!="live")return
        if(selectedGroup !in index)selectedGroup=SportsCatalog.ALL
        val members=index[selectedGroup].orEmpty()
        if(query.isBlank() && anchor!=null)position=BrowserPosition.resolve(members,anchor.key,position)
        renderLists()
        initialSportsCategory()
        if(mode!="live" || full || stopped)return
        if(!sportsRowsDrawn){
            if(anchor==null && filtered.isNotEmpty() && groups.hasFocus() && !page.isInTouchMode)channels.requestFocus()
            afterSportsRows()
            return
        }
        if(playing!=null && playing in sportsResult)return
        val first=filtered.getOrNull(position)
        if(first!=null)tune(first) else if(playing!=null){release();playing=null;startDetailsTicker()}
    }
    fun sports() {
        val stations=lineup.channels
        if(openingSportsFor===stations && sportsWork?.isActive==true)return
        selectedGroup=SportsCatalog.ALL;query="";groupQuery="";position=0;playing=null
        if(indexedSports===stations){guide(true);initialSportsCategory();queueSportsUpdate();return}
        sportsCache=null;sportsEvents=emptyMap();sportsWork?.cancel()
        changedSportsKeys.clear();sportsUpdatePending=false
        val saved=SportsDirectory.find(stations)
        if(saved!=null){
            openingSportsFor=null
            sportsCache=saved.index;indexedSports=stations;sportsIndex=saved.initial
            guide(true);initialSportsCategory();queueSportsUpdate()
            return
        }
        mode="sports";openingSportsFor=stations
        val initialGuide=shows
        sportsWork=scope.launch{
            val prefix=minOf(128,stations.size)
            val (cache,initial)=withContext(Dispatchers.Default){
                val rows=stations.subList(0,prefix)
                val index=SportsIndex(rows)
                if(prefix==stations.size)SportsDirectory.remember(stations,index)
                val listings=when{
                    initialGuide.isEmpty() || prefix==stations.size->initialGuide
                    else->rows.mapNotNull{row->initialGuide[row.key]?.let{row.key to it}}.toMap()
                }
                index to index.update(listings,System.currentTimeMillis(),owner=sportsOwner)
            }
            if(lineup.channels!==stations || mode!="sports" || isFinishing)return@launch
            if(prefix==stations.size){indexedSports=stations;sportsCache=cache}
            sportsIndex=initial
            guide(true);initialSportsCategory()
            if(prefix<stations.size){
                if(mode=="live" && filtered.isEmpty())title.text="Loading sports channels…"
                val wholeGuide=shows
                val complete=withContext(Dispatchers.Default){
                    if(initialGuide.isNotEmpty())cache.update(emptyMap(),System.currentTimeMillis(),owner=sportsOwner)
                    cache.append(stations.subList(prefix,stations.size))
                    SportsDirectory.remember(stations,cache)
                    cache.update(wholeGuide,System.currentTimeMillis(),owner=sportsOwner)
                }
                if(lineup.channels!==stations || isFinishing)return@launch
                indexedSports=stations;sportsCache=cache
                showSportsUpdate(complete)
            }
            sportsWork=null;openingSportsFor=null;queueSportsUpdate()
        }
    }

    val layouts=MultiLayout.sizes
    var layoutCount=2
    var preset=listOf<String>()
    val tiles=mutableMapOf<Int,ExoPlayer>()
    val assigned=mutableMapOf<Int,Station>()
    var primary=0
    var tileExpanded:Int?=null
    val tileViews=mutableListOf<FrameLayout>()
    private lateinit var multiBoard:MultiBoard
    private class TileSession(val requested:Station, val pane:FrameLayout) {
        var route=requested
        val watch=WindowRecovery()
        val history=MultiRouteRecovery()
        val guardian=GuardianAttempt()
        var guardianRoute:GuardianPro.Route?=null
        var job:Job?=null
        var ready:CompletableDeferred<Unit>?=null
        var failedAt=0L
        var outageSince=0L
        var prepareAt=0L
        var rendered=false
        var waitingSince=0L
        var recoveryCount=0
        var metadataReads=0
        var phase="queued"
    }
    private val sessions=mutableMapOf<FrameLayout,TileSession>()
    private val startupPermits=kotlinx.coroutines.sync.Semaphore(2)
    private val routeCatalog=MultiRouteCatalog()
    private fun tileSession(slot:Int)=tileViews.getOrNull(slot)?.let(sessions::get)
    private fun slotOf(session:TileSession)=tileViews.indexOf(session.pane).takeIf{
        it>=0 && sessions[session.pane]===session && mode=="multi" && !stopped && !isFinishing && !leftForSection
    }
    private fun tileMetrics(slot:Int, event:String) {
        android.util.Log.i("NiteOwlMulti","screen=${slot+1} $event")
    }
    private var watchdog:Job?=null
    private var nextTileStats=0L
    private fun logRecovery(slot:Int,detail:String){
        val line="${System.currentTimeMillis()}  Screen ${slot+1}  $detail"
        if (BuildConfig.DEBUG) android.util.Log.i("NiteOwlMulti",line)
        val last=pref.getString("multi-diagnostics","").orEmpty().lines().filter{it.isNotEmpty()}.takeLast(19)
        pref.edit().putString("multi-diagnostics",(last+line).joinToString("\n")).apply()
    }
    private fun monitorTiles(){
        watchdog?.cancel()
        watchdog=scope.launch{while(isActive){
            delay(if(guardianEnabled() && thermalLevel<4)1000L else 2000L)
            val now=android.os.SystemClock.elapsedRealtime()
            val sampleStats=now>=nextTileStats
            if(sampleStats)nextTileStats=now+60_000
            for(slot in 0 until layoutCount){
                val p=tiles[slot]?:continue
                val session=tileSession(slot)?:continue
                val watch=session.watch
                if(sampleStats){
                    val counters=p.videoDecoderCounters
                    counters?.ensureUpdated()
                    tileMetrics(slot,"sample rendered=${counters?.renderedOutputBufferCount?:0} dropped=${counters?.droppedBufferCount?:0} buffered_ms=${p.totalBufferedDuration} recoveries=${session.recoveryCount}")
                }
                if(stopped || thermalLevel>=4 || p.isPlayingAd || !p.playWhenReady || p.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE){
                    watch.resetSample();continue
                }
                if(session.phase!="active")continue
                val visible=tileExpanded==null || tileExpanded==slot
                val surface=(tileViews.getOrNull(slot)?.getChildAt(0) as? PlayerView)?.videoSurfaceView as? SurfaceView
                val frames=if(visible && p.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)){
                    if(surface!=null && (!surface.isAttachedToWindow || !surface.holder.surface.isValid)){
                        watch.resetSample();continue
                    }
                    p.videoDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}
                }else null
                if(GuardianPro.expired(session.guardianRoute,System.currentTimeMillis())){
                    session.guardianRoute=null;session.route=session.requested;session.watch.resetSample();session.phase="waiting"
                    releaseTilePlayer(slot);scheduleTile(session,1000);continue
                }
                if(guardianEnabled() && p.volume>0 && p.isPlaying && p.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)){
                    val audio=p.audioDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}
                    if(watch.audio(now,audio,true)){
                        GuardianActivity.note(GuardianActivity.Signal.AUDIO)
                        recoverTile(p,"audio decoder stalled");continue
                    }
                }else watch.audio(now,null,false)
                val failure=watch.sample(now,p.playbackState==Player.STATE_BUFFERING,frames,p.currentPosition,if(guardianEnabled())GuardianPro.STALL_MS else 15_000L)
                if(failure!=null){recoverTile(p,failure);continue}
                health.tick(p,now,watch.suspect)
                if(session.failedAt>0 && watch.stable(now)){
                    session.failedAt=0;session.history.stable();session.guardian.stable();if(guardianEnabled())guardianReliability.record(session.route.key,true);logRecovery(slot,"playback stable for 30s")
                }
            }
        }}
    }
    private var lastTile=0
    private var multiFocusVisible=true
    private val multiIdle=Runnable{if(mode=="multi" && !stopped && hasWindowFocus())hideMultiControls()}
    private fun armMultiIdle(){
        multiBoard.removeCallbacks(multiIdle)
        multiBoard.postDelayed(multiIdle,5000L)
    }
    private fun markMultiNavigation(){
        if(!multiFocusVisible){
            multiFocusVisible=true
            tileViews.indices.forEach(::border)
        }
        armMultiIdle()
    }
    private fun hideMultiControls(){
        multiBoard.removeCallbacks(multiIdle)
        val selected=tileViews.getOrNull(tileExpanded?:lastTile)
        if(!multiBoard.isInTouchMode)selected?.requestFocus()
        multiBoard.showControls(false)
        multiFocusVisible=false
        tileViews.indices.forEach(::border)
    }
    private fun cancelAlertInput(){
        alertPair?.cancelInput()
        fightAlerts.cancelInput()
        director.cancelAlertInput()
    }
    override fun onWindowFocusChanged(hasFocus:Boolean){
        super.onWindowFocusChanged(hasFocus)
        if(!hasFocus)cancelAlertInput()
        if(mode=="multi" && ::multiBoard.isInitialized && !stopped){
            if(hasFocus && (multiBoard.controlsVisible || multiFocusVisible))armMultiIdle()
            else multiBoard.removeCallbacks(multiIdle)
        }
    }
    private var touchTile:Int?=null
    override fun dispatchTouchEvent(event:MotionEvent):Boolean{
        if(alertPair!=null)return super.dispatchTouchEvent(event)
        if(centerVisible)return super.dispatchTouchEvent(event)
        if(fightAlerts.touch(event) || mode!="multi" && director.touch(event))return super.dispatchTouchEvent(event)
        if(isHandheld() && mode=="multi" && tileExpanded!=null && !multiBoard.controlsVisible){
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->touchTile=tileExpanded.takeIf{MobileNavigation.insideGestureArea(this,event)}
                MotionEvent.ACTION_MOVE->touchTile?.let{slot->
                    val dx=event.x-touchX;val dy=event.y-touchY
                    if(kotlin.math.abs(dx)>dp(64) && kotlin.math.abs(dx)>kotlin.math.abs(dy)*1.5f){
                        touchTile=null
                        val cancel=MotionEvent.obtain(event);cancel.action=MotionEvent.ACTION_CANCEL;super.dispatchTouchEvent(cancel);cancel.recycle()
                        val next=MultiLayout.cycle(slot,layoutCount,assigned.keys,if(dx<0)1 else -1)
                        if(next!=slot)expandTile(next)
                        consumedSwipe=true;return true
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->touchTile=null
            }
        }
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{touchX=event.x;touchY=event.y;tracking=fullscreenStation()!=null && (!isHandheld() || MobileNavigation.insideGestureArea(this,event));consumedSwipe=false}
            MotionEvent.ACTION_MOVE->if(tracking && PlaybackChannels.swipe(event.x-touchX,event.y-touchY,dp(42))){
                tracking=false;fullscreenStation()?.let{
                    val cancel=MotionEvent.obtain(event);cancel.action=MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel);cancel.recycle();consumedSwipe=true
                    if(mode=="multi")tileExpanded?.let(::tileMenu) else showTools()
                }
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP->tracking=false
        }
        if(consumedSwipe)return true
        if(mode=="multi" && ::multiBoard.isInitialized && multiBoard.controlsVisible &&
            (event.actionMasked==MotionEvent.ACTION_DOWN || event.actionMasked==MotionEvent.ACTION_UP))armMultiIdle()
        return super.dispatchTouchEvent(event)
    }
    private var resumeExpanded:Int?=null
    private val hardwareCapacity by lazy {
        val codecs=runCatching{android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            .filter{!it.isEncoder && it.supportedTypes.any{type->type.equals("video/avc",true)}}}.getOrDefault(emptyList())
        val hardware=codecs.filter{if(android.os.Build.VERSION.SDK_INT>=29)it.isHardwareAccelerated else !it.name.startsWith("OMX.google") && !it.name.startsWith("c2.android")}
        val instances=hardware.ifEmpty{codecs}.mapNotNull{runCatching{it.getCapabilitiesForType("video/avc").maxSupportedInstances}.getOrNull()}.maxOrNull()
        val memory=(getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).memoryClass
        minOf(instances?.coerceAtLeast(1)?:12,(memory/20).coerceAtLeast(1),12)
    }
    fun deviceBudget()=hardwareCapacity
    fun decoderBudget()=minOf(sources.getOrNull(active)?.multiWindowCap?:0,12)
    fun currentSlots()=(0 until layoutCount).map{assigned[it]?.key.orEmpty()}
    private var lastTileIssue:String?=null
    private fun reportTileIssue(reason:String){lastTileIssue=reason;message(reason)}
    private var counterRequest:Deferred<Unit>?=null
    private var checkedAt=0L
    private var counterStatus="Account data has not been refreshed"
    private fun checkAccount(force:Boolean=false):Deferred<Unit>? {
        val src=sources.getOrNull(active)?:return null
        if(src.accountSource()==null){counterStatus="This playlist has no account endpoint";return null}
        counterRequest?.takeIf{it.isActive}?.let{return it}
        val now=android.os.SystemClock.elapsedRealtime()
        if(!force && checkedAt!=0L && now-checkedAt<15000)return null
        val token=version
        val task=scope.async{
            val data=withContext(Dispatchers.IO){try{Feeds.accountCounters(src)}catch(e:CancellationException){throw e}catch(_:Exception){null}}
            if(token!=version || mode!="multi" || stopped || sources.getOrNull(active)!=src)return@async
            checkedAt=android.os.SystemClock.elapsedRealtime()
            val maximum=data?.maximum?:lineup.reported
            counterStatus=when{data==null->"Account refresh unavailable";data.maximum==null && maximum>0->"Last known provider maximum retained";else->"Account refreshed"}
            lineup=lineup.copy(limit=Feeds.connectionLimit(src.limit,maximum),reported=maximum,providerActive=data?.active,simultaneousStreams=data?.simultaneousStreams?:lineup.simultaneousStreams)
        }
        counterRequest=task
        return task
    }
    private fun releaseTilePlayer(i:Int){
        val p=tiles.remove(i)?:return
        val s=tileSession(i)
        s?.ready?.cancel();s?.ready=null
        val counters=p.videoDecoderCounters
        counters?.ensureUpdated()
        tileMetrics(i,"release rendered=${counters?.renderedOutputBufferCount?:0} dropped=${counters?.droppedBufferCount?:0} recovery_count=${s?.recoveryCount?:0} route_lookups=${s?.metadataReads?:0}")
        (tileViews.getOrNull(i)?.getChildAt(0) as? PlayerView)?.player=null
        try{manualTracks.unbind(p);health.stop(p);GuardianActivity.session(p,null);p.release()}finally{Connections.drop(p)}
    }
    private fun disposeTile(i:Int){
        val pane=tileViews.getOrNull(i)
        val session=pane?.let(sessions::get)
        session?.job?.cancel()
        releaseTilePlayer(i)
        if(pane!=null)sessions.remove(pane)
        assigned.remove(i)
    }
    private var thermalMonitor:MultiThermal?=null
    private var thermalLevel=0
    fun endMulti(){
        watchdog?.cancel();watchdog=null
        rankedFeed?.cancel();rankedFeed=null;watchedLeagues=emptySet();rankedScores=emptyMap()
        if(::multiBoard.isInitialized)multiBoard.removeCallbacks(multiIdle)
        counterRequest?.cancel();counterRequest=null;checkedAt=0L
        thermalMonitor?.close();thermalMonitor=null;thermalLevel=0
        tileViews.indices.forEach{disposeTile(it)}
        assigned.clear();tileViews.clear();tileExpanded=null
    }
    fun multi(){
        if(mode=="multi" && tileViews.isNotEmpty() && ::multiBoard.isInitialized && multiBoard.isAttachedToWindow){resizeTiles(layoutCount);return}
        release();endMulti();lastTileIssue=null;mode="multi";root();page.setPadding(0,0,0,0)
        multiBoard=MultiBoard(this);page.addView(multiBoard,-1,-1)
        multiFocusVisible=true
        multiBoard.configure({size->resizeTiles(size);hideMultiControls()},{
            val slots=currentSlots()
            val editor=pref.edit().putString("layout",slots.joinToString(",")).putInt("count",layoutCount).putInt("primary",primary)
            rememberLayoutIdentities(editor,slots)
            editor.apply()
            message("Layout saved")
        },{loadMulti();hideMultiControls()},::multiLimits,{chooseSwap(lastTile.coerceIn(0,layoutCount-1))},{hideMultiControls()},{if(layoutCount==2)chooseStackedScaling(lastTile) else message("Video scaling is available in the two-screen layout")})
        checkAccount();monitorTiles()
        armMultiIdle()
        val audio=primary
        val focusBefore=lastTile
        if(android.os.Build.VERSION.SDK_INT>=29){
            thermalMonitor=MultiThermal(this){level->
                if(!stopped && mode=="multi" && level!=thermalLevel){
                    thermalLevel=level
                    tiles.forEach{(i,p)->quality(i,p);p.playWhenReady=level<4}
                    if(level>=4)message("MultiView paused while the device cools")
                }
            }
        }
        resizeTiles(layoutCount);val byKey=stationIndex()
        preset.take(layoutCount).forEachIndexed{i,key->byKey[key]?.let{attach(i,it,followFocus=false)}}
        observeRanked()
        selectAudio(audio.takeIf{it in assigned}?:assigned.keys.firstOrNull()?:0)
        val restored=resumeExpanded?.takeIf{it in assigned};resumeExpanded=null
        if(restored!=null)expandTile(restored) else tileViews.getOrNull(focusBefore.coerceIn(0,layoutCount-1))?.requestFocus()
    }
    private fun multiLimits(){
        val src=sources.getOrNull(active)
        fun details():String {
            val local=src?.let{Connections.count(it.reservationKey())}?:0
            return listOf(
                "Account max_connections (reported): "+lineup.reported.takeIf{it>0}.let{it?.toString()?:"Unreported"},
                "Provider active_cons (account-wide snapshot): "+(lineup.providerActive?.toString()?:"Unreported"),
                "MultiView local cap: "+(src?.limit?.takeIf{it>0}?.toString()?:"Automatic"),
                "Local reservations: $local • MultiView windows: ${tiles.size}",
                "Estimated decoder capacity: ${deviceBudget()}",
                counterStatus,
                "Playing windows with rendered video: "+tiles.values.count{it.isPlaying && (it.videoDecoderCounters?.renderedOutputBufferCount?:0)>0},
                pref.getString("multi-diagnostics","")?.takeIf{it.isNotEmpty()},
                lastTileIssue?.let{"Last MultiView error: $it"}
            ).filterNotNull().joinToString("\n")
        }
        val dialog=AlertDialog.Builder(this).setTitle("MultiView stream limits").setMessage(details())
            .setNegativeButton("Close",null).setPositiveButton("Edit subscription"){_,_->if(src!=null){preset=currentSlots();endMulti();settings();sourceForm(src.xtream,src)}}.show()
        checkAccount(true)?.let{task->scope.launch{task.await();if(dialog.isShowing)dialog.setMessage(details())}}
    }
    private fun resizeTiles(size:Int){
        if(size !in layouts)return
        // Keep active windows from the truncated tail wherever the retained grid has empty slots.
        if(size<layoutCount){
            val holes=(0 until size).filter{it !in assigned}
            val occupied=(size until tileViews.size).filter{it in assigned}
            holes.zip(occupied).forEach{(to,from)->swapTiles(to,from)}
        }
        layoutCount=size;tileExpanded=null
        while(tileViews.size>size){
            val i=tileViews.lastIndex;disposeTile(i);multiBoard.removeView(tileViews.removeAt(i));multiBoard.panes.removeAt(i)
        }
        while(tileViews.size<size){
            val pane=FrameLayout(this).apply{
                PictureOutput.guard(this)
                isFocusable=true;isClickable=true;descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setOnClickListener{
                    val index=tileViews.indexOf(this)
                    if(index>=0){
                        lastTile=index
                        markMultiNavigation()
                        if(index in tiles)selectAudio(index)
                        tileMenu(index)
                    }
                }
                setOnLongClickListener{lastTile=tileViews.indexOf(this);multiBoard.showControls(true);armMultiIdle();true}
                setOnFocusChangeListener{_,focused->val i=tileViews.indexOf(this)
                    if(i>=0){if(focused){lastTile=i;if(i in tiles)selectAudio(i)};border(i)}}
            }
            tileViews.add(pane);multiBoard.panes.add(pane);multiBoard.addView(pane);displayTile(tileViews.lastIndex)
        }
        lastTile=lastTile.coerceIn(0,size-1)
        if(primary !in assigned)selectAudio(assigned.keys.minOrNull()?:lastTile)
        multiBoard.state(size,null);tiles.forEach{(i,p)->quality(i,p)}
    }
    private fun border(i:Int){
        val v=tileViews[i]
        if(multiBoard.expanded==i){v.foreground=null;return}
        val chosen=multiFocusVisible && v.hasFocus() && !multiBoard.controlsVisible && !v.isInTouchMode
        v.foreground=PaneOutline(chosen && v.hasWindowFocus(),i==primary && tiles[i]?.volume==1f,resources.displayMetrics.density)
    }
    private fun stackedResizeMode():Int {
        val mode=StackedScaling.effective(pref.getString("stacked-scaling","FIT"),layoutCount,tileExpanded!=null)
        return when(mode){
            StackedScaling.FILL -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            StackedScaling.STRETCH -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
            StackedScaling.FIT -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
    }
    private fun chooseStackedScaling(i:Int){
        val modes=StackedScaling.values()
        val selected=StackedScaling.effective(pref.getString("stacked-scaling","FIT"),2,false)
        AlertDialog.Builder(this).setTitle("Stacked video scaling")
            .setSingleChoiceItems(arrayOf("Fit — entire picture","Fill — crops picture","Stretch — distorts picture"),selected.ordinal){dialog,which->
                pref.edit().putString("stacked-scaling",modes[which].name).apply()
                tileViews.forEach{pane->(pane.getChildAt(0) as? PlayerView)?.resizeMode=stackedResizeMode()}
                dialog.dismiss()
            }.setNegativeButton("Cancel",null).setOnDismissListener{tileViews.getOrNull(i)?.requestFocus()}.show()
    }
    fun displayTile(i:Int){
        val pane=tileViews.getOrNull(i)?:return
        val p=tiles[i];val current=pane.getChildAt(0) as? PlayerView
        if(p!=null){
            val view=current?:PlayerView(this).apply{PictureOutput.guard(this);useController=false;isFocusable=false;isClickable=false;resizeMode=androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                pane.removeAllViews();pane.addView(this,-1,-1)}
            view.resizeMode=stackedResizeMode()
            if(view.player!==p)view.player=p
            LinkButton.attach(this,view.overlayFrameLayout,i)
        }else{
            current?.player=null;pane.removeAllViews()
            if(i !in assigned){
                // Inside the blank pane, away from its centered Add channel action.
                pane.addView(Signature.platinum(this),FrameLayout.LayoutParams(
                    dp(42),dp(17),Gravity.TOP or Gravity.START).apply{topMargin=dp(6);marginStart=dp(7)})
            }
            pane.addView(liveText(if(tileSession(i)?.phase=="terminal")"Retry screen ${i+1}" else if(i in assigned)"" else "＋  Add channel",22).apply{gravity=Gravity.CENTER;setTextColor(Signature.white)},-1,-1)
        }
        pane.setBackgroundColor(Color.BLACK);pane.contentDescription="Screen ${i+1}: "+(assigned[i]?.name?:"Add channel")
        border(i)
    }
    private fun quality(i:Int,p:ExoPlayer){
        (tileViews.getOrNull(i)?.getChildAt(0) as? PlayerView)?.resizeMode=stackedResizeMode()
        val (w,h)=if(thermalLevel>=3)640 to 360 else MultiLayout.cap(layoutCount,tileExpanded==i)
        val bitrate=when{thermalLevel>=3->800000;tileExpanded==i->Int.MAX_VALUE;layoutCount<=4->4000000;layoutCount<=9->1800000;else->900000}
        val current=p.trackSelectionParameters
        if(current.maxVideoWidth!=w || current.maxVideoHeight!=h || current.maxVideoBitrate!=bitrate)
            p.trackSelectionParameters=current.buildUpon().setMaxVideoSize(w,h).setMaxVideoBitrate(bitrate).build()
    }
    private fun selectAudio(i:Int){
        if(primary==i && tiles.all{(slot,p)->p.volume==(if(slot==i)1f else 0f)})return
        primary=i
        tiles.forEach{(slot,ex)->val value=if(slot==i)1f else 0f;if(ex.volume!=value)ex.volume=value}
        tileViews.indices.forEach(::border)
    }
    internal fun newTilePlayer():ExoPlayer{
        val seconds=pref.getInt("buffer",15).coerceIn(4,12)
        val bytes=((if(lowMemoryDevice)20 else 32)*1024*1024/layoutCount).coerceIn(2*1024*1024,8*1024*1024)
        val buffer=DefaultLoadControl.Builder().setBufferDurationsMs(2000,seconds*1000,400,1000)
            .setTargetBufferBytes(bytes).setPrioritizeTimeOverSizeThresholds(false).build()
        return ExoPlayer.Builder(this,DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
            .setLoadControl(buffer).setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(Feeds.http).setUserAgent("NiteOwlTV/1.0")).setLoadErrorHandlingPolicy(MultiStreamErrors())).build()
    }
    fun attach(i:Int,s:Station,followFocus:Boolean=true){
        if(!allowed(s)){message("Restricted channel");return}
        if(i !in tileViews.indices || stopped || isFinishing || leftForSection)return
        val src=sources.getOrNull(active)?:return
        val old=tileSession(i)
        if(old?.requested?.url==s.url && old.phase!="terminal")return
        if(occupiedElsewhere(i,s.url)){message("This channel is already open in another window");return}
        val cap=src.playbackLimit(lineup.simultaneousStreams)
        if(i !in tiles && Connections.count(src.reservationKey())>=cap && followFocus){
            reportTileIssue("Stream limit reached: $cap in use for this account");return
        }
        old?.job?.cancel()
        old?.ready?.cancel();old?.ready=null
        if(i !in tiles)checkAccount()
        val session=TileSession(s,tileViews[i])
        assigned[i]=s
        sessions[session.pane]=session
        // A replacement relinquishes the previous URL while waiting for its startup turn.
        tiles[i]?.stop()
        if(i !in tiles)displayTile(i)
        if(primary !in assigned || (followFocus && session.pane.hasFocus()))selectAudio(i)
        scheduleTile(session,0)
    }
    private fun occupiedElsewhere(slot:Int,url:String)=assigned.any{(other,ch)->
        other!=slot && (ch.url==url || tileSession(other)?.route?.url==url)
    }

    private suspend fun recoveryRoutes(source:Source,original:Station,history:MultiRouteRecovery,occupied:Set<String> = emptySet()):List<Station>{
        val previousChannels=lineup.channels
        return try{withContext(Dispatchers.IO){
            val feed=routeCatalog.read(source){Feeds.openLineup(source,true)}
            val channels=feed?.channels?:previousChannels
            val matching=MultiRouteRecovery.equivalent(original,channels)
            val now=android.os.SystemClock.elapsedRealtime()
            if(matching!=null && matching.url !in occupied && history.eligible(matching.url,now))listOf(matching)
            else emptyList()
        }} catch(e:CancellationException){throw e} catch(_:Exception){emptyList()}
    }
    private fun scheduleTile(s:TileSession,wait:Long,refreshRoute:Boolean=false,tryGuardian:Boolean=false){
        s.job?.cancel()
        s.phase=if(wait>0)"waiting" else "queued"
        val task=scope.launch(start=CoroutineStart.LAZY){
            if(wait>0)delay(wait)
            val index=slotOf(s)?:return@launch
            val source=sources.getOrNull(active)?:return@launch
            if(!allowed(s.requested)){disposeTile(index);displayTile(index);return@launch}
            if(refreshRoute)s.guardianRoute=null
            if((tryGuardian || refreshRoute && rankedGames.containsKey(s.requested.key)) && guardianEnabled()){
                s.phase="resolving"
                val occupied=assigned.filterKeys{it!=index}.values.mapTo(mutableSetOf()){it.url}
                sessions.values.filter{it!==s}.mapTo(occupied){it.route.url}
                val candidate=guardianAlternative(s.requested,s.route.url,s.guardian,s.history,occupied)
                val slot=slotOf(s)?:return@launch
                if(sources.getOrNull(active)!=source)return@launch
                if(candidate!=null && allowed(candidate.station) && !occupiedElsewhere(slot,candidate.station.url)){
                    s.route=candidate.station;s.guardianRoute=candidate;s.guardian.switched();GuardianActivity.note(GuardianActivity.Signal.ALT)
                    logRecovery(slot,"Guardian Pro selected equivalent broadcast")
                }else if(GuardianPro.expired(s.guardianRoute,System.currentTimeMillis())){s.route=s.requested;s.guardianRoute=null}
            }
            if(refreshRoute && s.guardianRoute==null){
                s.phase="resolving"
                val current=s.route
                s.metadataReads++
                val occupied=assigned.filterKeys{it!=index}.values.mapTo(mutableSetOf()){it.url}
                sessions.values.filter{it!==s}.mapTo(occupied){it.route.url}
                val candidates=recoveryRoutes(source,s.requested,s.history,occupied)
                val slot=slotOf(s)?:return@launch
                val now=android.os.SystemClock.elapsedRealtime()
                val eventId=rankedGames[s.requested.key]
                val game=eventId?.let{rankedScores[it]}
                val routes=if(eventId==null)candidates else if(game==null)emptyList() else withContext(Dispatchers.Default){
                    EventCoverage.games(game,candidates,shows,System.currentTimeMillis(),true).filter{it.current}.map{it.station}
                }
                if(slotOf(s)!=slot)return@launch
                val selected=routes.firstOrNull{eventAllowed(it) && !occupiedElsewhere(slot,it.url) && s.history.eligible(it.url,now)}
                if(selected==null){
                    val backoff=s.history.delayMs(true)
                    tileMetrics(slot,"provider_route_unavailable next_ms=$backoff")
                    scheduleTile(s,backoff,refreshRoute=true)
                    return@launch
                }
                if(current.url!=selected.url)tileMetrics(slot,"provider_route_updated")
                s.route=selected;s.guardianRoute=null
            }
            while(thermalLevel>=4)delay(2000)
            startupPermits.withPermit {
                val slot=slotOf(s)?:return@withPermit
                if(GuardianPro.expired(s.guardianRoute,System.currentTimeMillis())){s.route=s.requested;s.guardianRoute=null}
                if(occupiedElsewhere(slot,s.route.url)){
                    releaseTilePlayer(slot)
                    scheduleTile(s,60_000,refreshRoute=true);return@withPermit
                }
                if(!allowed(s.route)){disposeTile(slot);displayTile(slot);return@withPermit}
                try{
                    var p=tiles[slot]
                    if(p==null){
                        val cap=source.playbackLimit(lineup.simultaneousStreams)
                        val key=source.reservationKey()
                        if(Connections.count(key)>=cap){scheduleTile(s,60_000);return@withPermit}
                        p=newTilePlayer()
                        if(!Connections.take(p,key,cap)){p.release();scheduleTile(s,60_000);return@withPermit}
                        tiles[slot]=p
                        GuardianActivity.session(p,"MultiView")
                        listenTile(p)
                    }
                    val signal=CompletableDeferred<Unit>()
                    s.ready=signal
                    s.phase="preparing"
                    s.rendered=false
                    s.prepareAt=android.os.SystemClock.elapsedRealtime()
                    p.volume=if(primary==slot)1f else 0f
                    if(guardianEnabled())health.start(p,s.route,pref.getInt("buffer",15).coerceIn(4,12))
                    quality(slot,p)
                    p.setMediaItem(playable(s.route.url))
                    manualTracks.tune(p,s.route)
                    displayTile(slot)
                    p.prepare()
                    p.playWhenReady=thermalLevel<4
                    tileMetrics(slot,"prepare local_reservations=${Connections.count(source.reservationKey())} recovering=${s.failedAt>0}")
                    // Match the existing stall watchdog. A hung preparation cannot retain a permit forever.
                    if(withTimeoutOrNull(if(guardianEnabled() && s.failedAt>0)GuardianPro.STARTUP_MS else 15_000L){signal.await();true}!=true){
                        if(thermalLevel>=4)scheduleTile(s,2000) else recoverTile(p,"startup timeout")
                    }
                }catch(e:CancellationException){throw e}
                catch(_:OutOfMemoryError){LogoLoader.clearMemoryCache();deferTile(s,"insufficient decoder memory",recreate=true)}
                catch(_:RuntimeException){deferTile(s,"decoder initialization failed",recreate=true)}
            }
        }
        s.job=task
        task.start()
    }
    private fun deferTile(s:TileSession,reason:String,metadata:Boolean=false,recreate:Boolean=false,retryAfter:Long=0L,tryGuardian:Boolean=false) {
        val slot=slotOf(s)?:return
        val now=android.os.SystemClock.elapsedRealtime()
        if(s.failedAt==0L)s.failedAt=now
        if(s.outageSince==0L)s.outageSince=now
        if(s.history.exhausted()){
            GuardianActivity.note(GuardianActivity.Signal.FAILED)
            releaseTilePlayer(slot);s.phase="failed";logRecovery(slot,"Recovery stopped");return
        }
        GuardianActivity.note(GuardianActivity.Signal.STALL)
        s.recoveryCount++
        if(reason=="video output stalled")GuardianActivity.note(GuardianActivity.Signal.FREEZE)
        if(guardianEnabled())ChannelHistory.record(s.route.key,error=true)
        val wait=s.history.delayMs(metadata,retryAfter,tryGuardian)
        logRecovery(slot,"$reason; automatic recovery in ${wait/1000}s")
        tileMetrics(slot,"recovery=$reason delay_ms=$wait count=${s.recoveryCount}")
        s.phase="waiting"
        s.watch.resetSample()
        if(metadata || recreate || tryGuardian || wait>=30_000)releaseTilePlayer(slot) else tiles[slot]?.stop()
        scheduleTile(s,wait,metadata,tryGuardian)
    }
    private fun isHlsSegment(p:ExoPlayer,response:androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException,stream:String):Boolean {
        val hls=p.currentManifest is androidx.media3.exoplayer.hls.HlsManifest || stream.substringBefore('?').endsWith(".m3u8",true)
        return MultiStreamErrors.hlsSegment(response,stream,hls)
    }
    private fun recoverTile(p:ExoPlayer,reason:String,error:PlaybackException?=null) {
        val slot=tiles.entries.firstOrNull{it.value===p}?.key?:return
        val s=tileSession(slot)?:return
        if(slotOf(s)==null || s.phase !in setOf("preparing","active"))return
        val response=error?.let{MultiStreamErrors.response(it)}
        val code=response?.responseCode
        if(response!=null && code!=null && code in setOf(404,410,401,403)){
            val detail=response.dataSpec.uri.toString()
            val hlsPart=code==404 && isHlsSegment(p,response,s.route.url)
            if(hlsPart && s.history.retryLiveEdge(detail)){
                deferTile(s,"HLS segment HTTP 404; reload live edge")
            }else{
                s.history.reject(s.route.url,code,android.os.SystemClock.elapsedRealtime())
                deferTile(s,if(hlsPart)"HLS segment HTTP $code" else "Provider route HTTP $code",metadata=true)
            }
            return
        }
        if(code!=null && MultiStreamErrors.terminal(code) && code !in setOf(429,509)){
            s.job?.cancel();s.phase="terminal";logRecovery(slot,reason);releaseTilePlayer(slot);displayTile(slot)
            reportTileIssue("$reason on screen ${slot+1}");return
        }
        val retryAfter=if(code==429 || code==503 || code==509)
            MultiStreamErrors.retryAfterMs(response?.headerFields.orEmpty(),System.currentTimeMillis()).coerceAtLeast(30_000)
            else 0L
        // First transient fault reuses the player. Escalate repeated renderer stalls independently.
        val decoder=(error?.errorCode?:0) in 4000..4999 || reason.contains("video output")
        deferTile(s,reason,recreate=decoder && s.failedAt>0,retryAfter=retryAfter,tryGuardian=guardianEnabled() && s.guardian.canSwitch() && retryAfter==0L && GuardianPro.shouldTry(reason,code))
    }
    private fun listenTile(p:ExoPlayer){
        p.addListener(object:Player.Listener{
            private fun slot()=tiles.entries.firstOrNull{it.value===p}?.key
            override fun onTracksChanged(tracks:Tracks){manualTracks.restore(p,tracks)}
            override fun onPlaybackStateChanged(state:Int){
                if(p.playbackState!=state)return
                val index=slot()?:return
                val s=tileSession(index)?:return
                val now=android.os.SystemClock.elapsedRealtime()
                when(state){
                    Player.STATE_READY->{
                        s.ready?.complete(Unit);s.ready=null;s.phase="active"
                        if(s.waitingSince>0){
                            tileMetrics(index,"buffer_ms=${now-s.waitingSince}")
                            s.waitingSince=0
                        }
                    }
                    Player.STATE_BUFFERING->if(s.waitingSince==0L)s.waitingSince=now
                    Player.STATE_ENDED->recoverTile(p,"live stream ended")
                }
            }
            override fun onRenderedFirstFrame(){
                val index=slot()?:return
                val s=tileSession(index)?:return
                val now=android.os.SystemClock.elapsedRealtime()
                s.rendered=true
                if(tileExpanded==index && p.playWhenReady)recordWatched(s.route)
                if(s.prepareAt>0){
                    tileMetrics(index,"first_frame_ms=${now-s.prepareAt} recovery_ms=${if(s.outageSince>0)now-s.outageSince else 0}")
                    if(s.outageSince>0)GuardianActivity.recovered(now-s.outageSince)
                    if(guardianEnabled())ChannelHistory.record(s.route.key,ms=now-s.prepareAt,recovered=s.outageSince>0)
                    s.prepareAt=0;s.outageSince=0
                }
            }
            override fun onPlayerError(error:PlaybackException){
                if(p.playerError===error)recoverTile(p,MultiStreamErrors.describe(error),error)
            }
        })
    }
    private fun expandTile(i:Int?){
        val old=tileExpanded;tileExpanded=i;multiBoard.state(layoutCount,i);tiles.forEach{(slot,p)->quality(slot,p)}
        val focus=i?:old?:lastTile;lastTile=focus;tileViews.getOrNull(focus)?.requestFocus()
        if(i!=null){
            selectAudio(i)
            tileSession(i)?.takeIf{it.rendered && tiles[i]?.playWhenReady==true}?.let{recordWatched(it.route)}
        }
    }
    private fun swapTiles(a:Int,b:Int){
        if(a==b)return
        fun <T> swap(map:MutableMap<Int,T>){val left=map.remove(a);val right=map.remove(b);if(left!=null)map[b]=left;if(right!=null)map[a]=right}
        swap(tiles);swap(assigned)
        java.util.Collections.swap(tileViews,a,b);java.util.Collections.swap(multiBoard.panes,a,b)
        if(primary==a)selectAudio(b) else if(primary==b)selectAudio(a)
        displayTile(a);displayTile(b);multiBoard.requestLayout()
    }
    private fun chooseSwap(i:Int){
        val others=tileViews.indices.filter{it!=i}
        choices("Swap screen ${i+1} with",others.map{"Screen ${it+1}  ·  "+(assigned[it]?.name?:"Empty")}){j->
            val dest=others[j];swapTiles(i,dest);if(tileExpanded!=null)expandTile(dest) else tileViews[dest].requestFocus()}
    }
    private fun rememberLayoutIdentities(editor:android.content.SharedPreferences.Editor,keys:List<String>){
        val src=sources.getOrNull(active)?:return
        val index=favoriteIndex?:return
        val ids=org.json.JSONObject()
        keys.forEachIndexed{i,key->assigned[i]?.let{if(key.isNotBlank())ids.put(key,index.identity(it))}}
        editor.putString("layout-account",src.reservationKey()).putString("layout-identities",ids.toString())
    }
    private fun loadMulti(){
        val saved=pref.getString("layout",null)?:return message("No saved layout")
        val size=MultiLayout.restoreSize(pref.getInt("count",2))
        val old=saved.split(',')
        val savedSlots=MultiLayout.restoreSlots(old,size)
        val audio=old.getOrNull(pref.getInt("primary",0))?.takeIf{it.isNotBlank()}?.let{savedSlots.indexOf(it)}?:0
        val byKey=stationIndex()
        val savedAccount=pref.getString("layout-account",null)
        val index=favoriteIndex
        val ids=if(savedAccount!=null && sources.getOrNull(active)?.reservationKey()==savedAccount)
            runCatching{org.json.JSONObject(pref.getString("layout-identities","{}").orEmpty())}.getOrNull() else null
        val occupiedKeys=assigned.values.mapTo(mutableSetOf()){it.key}
        val missing=savedSlots.filter{it.isNotBlank() && it !in byKey && it !in occupiedKeys}
        val rotated=if(ids!=null && index!=null && missing.isNotEmpty()){
            val needed=missing.mapTo(mutableSetOf()){ids.optString(it)}
            val matches=lineup.channels.filter{index.identity(it) in needed}.groupBy(index::identity)
            missing.associateWith{matches[ids.optString(it)]?.singleOrNull()?.key}
        }else emptyMap()
        val target=savedSlots.map{rotated[it]?:it}
        // Reconcile common stations before dropping surplus windows.
        if(size>layoutCount)resizeTiles(size)
        target.forEachIndexed{i,key->if(key.isNotEmpty())assigned.entries.firstOrNull{it.value.key==key}?.key?.let{swapTiles(i,it)}}
        resizeTiles(size)
        tileViews.indices.filter{assigned[it]?.key!=target.getOrNull(it)}.forEach{disposeTile(it);displayTile(it)}
        target.forEachIndexed{i,key->if(i !in tiles)byKey[key]?.let{attach(i,it,followFocus=false)}}
        if(savedAccount==null && savedSlots.filter{it.isNotBlank()}.all{it in byKey}){
            val editor=pref.edit();rememberLayoutIdentities(editor,savedSlots);editor.apply()
        }
        val chosen=audio.takeIf{it in assigned}?:assigned.keys.minOrNull()?:0
        tileViews[chosen].requestFocus();selectAudio(chosen)
    }
    private fun formatHealthBadge(s:Station):String{
        val entry=ChannelHistory.get(s.key)?:return s.name
        val dot=when{entry.rank()>=1->"● ";entry.rank()<=-3->"○ ";else->""}
        val ms=if(entry.startup>0)" · ${entry.startup}ms" else ""
        return dot+s.name+ms
    }
    private fun otherBroadcasts(slot:Int){
        val station=assigned[slot]?:return
        val channels=lineup.channels
        val guide=shows
        val listView=ListView(this)
        val statusView=label("Checking current broadcasts…",14f).apply{setPadding(dp(16),dp(10),dp(16),dp(10))}
        val container=box().apply{addView(statusView,-1,-2);addView(listView,-1,dp(280))}
        var alternatives=emptyList<Station>()
        val dialog=AlertDialog.Builder(this).setTitle("Channels Broadcasting This Game")
            .setView(container).setNegativeButton("Close",null).show()
        fun apply(rows:List<Station>,checking:Boolean){
            if(!dialog.isShowing || stopped || assigned[slot]!=station)return
            if(rows.isNotEmpty()){
                alternatives=rows
                val selectedIdx=listView.selectedItemPosition
                val labels=rows.map(::formatHealthBadge)
                listView.adapter=ArrayAdapter(this,android.R.layout.simple_list_item_1,labels)
                if(selectedIdx in rows.indices)listView.setSelection(selectedIdx)
                statusView.text=if(checking)"Showing ${rows.size} instant matches · verifying live feeds…" else "${rows.size} matching broadcasts"
                listView.visibility=View.VISIBLE
            }else if(!checking){
                alternatives=emptyList()
                listView.visibility=View.GONE
                statusView.text="No verified alternative broadcast is available."
            }
        }
        listView.setOnItemClickListener{_,_,n,_->
            val target=alternatives.getOrNull(n)?:return@setOnItemClickListener
            dialog.dismiss()
            if(mode=="multi" && !stopped && assigned[slot]==station)attach(slot,target,followFocus=false)
        }
        val job=scope.launch{
            val now=System.currentTimeMillis()
            val store=ScheduleStore(cacheDir)
            val allow=eventAllowedPredicate()
            val occupied=assigned.values.mapTo(HashSet()){it.url}
            val local=try{withContext(Dispatchers.Default){
                val games=store.available(now).filter{GuardianPro.live(it,now)}
                    .ifEmpty{store.cached(now)?.events.orEmpty().filter{GuardianPro.live(it,now)}}
                val fights=FightStore(this@PlayerActivity).load(false)
                val eventMatches=MultiBroadcasts.find(station,channels,guide,games,fights,now)
                val routeMatches=GuardianPro.routes(station,station.url,channels,guide,now).map{it.station}
                (eventMatches+routeMatches).distinctBy{it.url}.filter{it.url !in occupied && allow(it)}
            }}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
            if(!dialog.isShowing || stopped || assigned[slot]!=station)return@launch
            if(local.isNotEmpty())apply(local,checking=true)
            val refreshed=try{withContext(Dispatchers.IO){
                val fights=FightStore(this@PlayerActivity).load(false)
                val slate=store.load(now)
                val games=if(slate.stale)slate.events.filter{GuardianPro.live(it,now)} else slate.events
                val eventMatches=MultiBroadcasts.find(station,channels,guide,games,fights,System.currentTimeMillis())
                val routeMatches=GuardianPro.routes(station,station.url,channels,guide,System.currentTimeMillis()).map{it.station}
                (local+eventMatches+routeMatches).distinctBy{it.url}.filter{it.url !in occupied && allow(it)}
            }}catch(e:CancellationException){throw e}
            catch(_:Exception){if(local.isEmpty() && dialog.isShowing)statusView.text="Broadcast information is unavailable.";return@launch}
            apply(refreshed,checking=false)
        }
        dialog.setOnDismissListener{job.cancel()}
    }
    fun tileMenu(i:Int){
        if(i !in assigned){chooseMultiChannel(i);return}
        val actions=listOf<Pair<String,()->Unit>>(
            "Change Channel" to {chooseMultiChannel(i)},
            "Channels Broadcasting This Game" to {otherBroadcasts(i)},
            "Fullscreen" to {
                if(i !in tiles)assigned[i]?.let{attach(i,it)}
                expandTile(i)
            },
            "Remove Screen" to {
                disposeTile(i);observeRanked();displayTile(i);if(tileExpanded==i)expandTile(null)
                if(primary==i)selectAudio(tiles.keys.minOrNull()?:i)
            })
        val base=(if(rankedScope==null)actions else actions+("Other live games" to {director.desk.otherGames(i)}))+("Audio tracks" to {manualTracks.menu(tiles[i])})
        val options=if(tileExpanded!=i)base else base+listOf<Pair<String,()->Unit>>(
            "Recent Channels" to {playbackList(false)},"Favorites" to {playbackList(true)})
        val game=assigned[i]?.key?.let{rankedGames[it]}?.let{rankedScores[it]}
        val score=game?.let{"\n"+GuardianPro.score(it)}.orEmpty()
        val menu=AlertDialog.Builder(this).setIcon(R.drawable.platinum_foreground).setTitle("Screen ${i+1}  ·  ${assigned[i]?.name.orEmpty()}"+score)
            .setItems(options.map{it.first}.toTypedArray()){_,which->options[which].second()}.create()
        val idle=Runnable{if(menu.isShowing){menu.dismiss();hideMultiControls()}}
        fun resetIdle(){multiBoard.removeCallbacks(idle);multiBoard.postDelayed(idle,5000L)}
        menu.setOnDismissListener{multiBoard.removeCallbacks(idle)}
        menu.setOnKeyListener{_,_,_->resetIdle();false}
        menu.show()
        menu.listView.setOnTouchListener{_,_->resetIdle();false}
        resetIdle()
    }
    private fun chooseMultiChannel(i:Int){
        MultiPicker(this,i){s->
            attach(i,s)
            assigned[i]?.url==s.url && tileSession(i)?.phase!="terminal"
        }.open{tileViews.getOrNull(i)?.requestFocus()}
    }
    fun schedule(s:Station,p:Show){if(!allowed(s))return message("Restricted channel");scope.launch{
        if(diskSettings.data.first()[folderKey]==null){message("Choose a recording folder in Settings first");return@launch}
        AlertDialog.Builder(this@PlayerActivity).setTitle("Schedule recording?").setMessage("${s.name}\n${p.title}\n${time(p.start)} – ${time(p.end)}").setNegativeButton("Cancel",null).setPositiveButton("Schedule"){_,_->
            val data=androidx.work.workDataOf("source" to sourceKey(sources[active]),"station" to s.key,"title" to p.title,"end" to p.end)
            val work=androidx.work.OneTimeWorkRequestBuilder<Recorder>().setInputData(data).setInitialDelay((p.start-System.currentTimeMillis()).coerceAtLeast(0),java.util.concurrent.TimeUnit.MILLISECONDS).build()
            val name="record-"+s.key+"-"+p.start
            scope.launch{val wm=androidx.work.WorkManager.getInstance(this@PlayerActivity);val op=wm.beginUniqueWork(name,androidx.work.ExistingWorkPolicy.KEEP,work).enqueue()
                withContext(Dispatchers.IO){op.result.get()};val enqueued=withContext(Dispatchers.IO){wm.getWorkInfosForUniqueWork(name).get()}.firstOrNull{!it.state.isFinished}
                if(enqueued!=null && enqueued.id==work.id)LibraryDb.get(this@PlayerActivity).recordings().save(Capture(work.id.toString(),p.title,"Scheduled"))
                message("Recording scheduled")}
        }.show()
    }}
    fun recordings(){scope.launch{val records=LibraryDb.get(this@PlayerActivity).recordings().recent();if(records.isEmpty())message("No recordings yet")else choices("Recordings",records.map{it.name+" • "+it.status}){i->val r=records[i]
        if(r.status=="Finished" && r.uri.isNotBlank()){val intent=android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(r.uri),"video/mp2t").addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);runCatching{startActivity(intent)}.onFailure{message("No video viewer available")}}
        else if(r.status in listOf("Scheduled","Recording")) AlertDialog.Builder(this@PlayerActivity).setMessage("Cancel "+r.name+"?").setNegativeButton("Keep",null).setPositiveButton("Cancel recording"){_,_->androidx.work.WorkManager.getInstance(this@PlayerActivity).cancelWorkById(java.util.UUID.fromString(r.job));scope.launch{LibraryDb.get(this@PlayerActivity).recordings().save(r.copy(status="Cancelled"))}}.show()
    }}}
    fun password(title:String,fn:(CharArray)->Unit){
        val input=EditText(this).apply{isSingleLine=true;inputType=129;hint="Backup passphrase"}
        val d=AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton("Cancel",null).setPositiveButton("Continue",null).create();d.show()
        d.getButton(-1).setOnClickListener{if(input.length()<8){input.error="Use at least 8 characters"}else{val secret=input.text.toString().toCharArray();input.text.clear();d.dismiss();fn(secret)}}
    }
    fun document(code:Int){val intent=when(code){
        51->android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT_TREE)
        52->android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(android.content.Intent.EXTRA_TITLE,"ScoreCinema-settings.json")
        else->android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).setType("*/*")}
        runCatching{startActivityForResult(intent,code)}.onFailure{message("Document picker unavailable on this device")}
    }
    override fun onActivityResult(req:Int,res:Int,data:android.content.Intent?){super.onActivityResult(req,res,data)
        if(req==966){
            val back=teamHighlightsBack
            teamHighlightsBack=null
            if(res==RESULT_OK){
                fightReturn=data?.getStringExtra("category")
                returningOffset=data?.getIntExtra("sports-offset",0)
            }else if(!isFinishing)back?.invoke()
            return
        }
        val uri=data?.data?:return;if(res!=RESULT_OK)return
        scope.launch{try{when(req){
            51->{contentResolver.takePersistableUriPermission(uri,data.flags and 3);diskSettings.edit{it[folderKey]=uri.toString()};message("Recording folder saved")}
            52->{password("Encrypt backup"){secret->scope.launch{try{val json=org.json.JSONObject().put("format","NiteOwlTV-1");pref.all.forEach{(k,v)->if(k!="active")json.put(k,if(v is Set<*>)org.json.JSONArray(v.toList()) else v)}
                json.put("subscriptions",org.json.JSONArray(sources.map{it.json()})).put("active",active)
                withContext(Dispatchers.IO){contentResolver.openOutputStream(uri,"wt")!!.use{it.write(Backup.encrypt(json.toString(),secret))}};message("Encrypted backup saved")}catch(_:Exception){message("Backup failed")}finally{secret.fill(' ')} }}}
            53->{password("Unlock backup"){secret->scope.launch{try{val json=withContext(Dispatchers.IO){contentResolver.openInputStream(uri)!!.bufferedReader().use{r->val a=CharArray(1048577);var n=0;while(n<a.size){val count=r.read(a,n,a.size-n);if(count<0)break;n+=count};require(n<a.size);org.json.JSONObject(Backup.decrypt(String(a,0,n),secret))}}
                require(json.optString("format")=="NiteOwlTV-1")
                val saved=json.getJSONArray("subscriptions");val restored=(0 until saved.length()).map{Source.from(saved.getJSONObject(it))}
                AlertDialog.Builder(this@PlayerActivity).setMessage("Replace subscriptions, groups, favorites and playback settings with this backup?").setNegativeButton("Cancel",null).setPositiveButton("Restore"){_,_->
                    vault.put(restored);sources=restored;active=json.optInt("active",0).coerceIn(0,(restored.size-1).coerceAtLeast(0));val edit=pref.edit().clear().putInt("active",active);for(k in json.keys()){val v=json.get(k);when{
                        (k in listOf("favorites","custom")||k.startsWith("group:"))&&v is org.json.JSONArray->edit.putStringSet(k,(0 until v.length()).map{v.optString(it)}.toSet())
                        (k in listOf("recent","layout")||k.startsWith("fav-order-"))&&v is String->edit.putString(k,v)
                        k=="count" && v is Int && v in layouts->edit.putInt(k,v)
                        k=="primary" && v is Int && v in 0..15->edit.putInt(k,v)
                        k=="buffer" && v is Int && v in listOf(5,15,30)->edit.putInt(k,v)
                    }};edit.apply();settings();message("Backup restored")}.show()}catch(_:Exception){message("Unable to unlock backup")}finally{secret.fill(' ')} }}}
        }}catch(_:Exception){message("Could not access the selected document")}}
    }

    // Android starts the returning activity before stopping the outgoing one.
    // Relinquish the departing screen's players before its parent requests preview.
    override fun finish(){
        stopped=true
        endMulti()
        release()
        super.finish()
    }
    override fun onPause(){
        cancelAlertInput()
        centerBackOwner=null
        if(isFinishing){stopped=true;endMulti();release()}
        super.onPause()
    }
    override fun onSaveInstanceState(out:Bundle){
        sportsCenter?.let{
            out.putInt("sports-tab",it.currentTab)
            if(it.preview!=null)out.putLong("day-date",it.selectedDate)
        }
        super.onSaveInstanceState(out)
    }
    override fun onStop(){alertPair?.close();sportsCenter?.pause();director.stop();eventPlayer?.pause();guideTicker?.cancel();guideTicker=null;fightAlerts.stop();stopped=true;listLookup?.cancel();playbackDialog?.dismiss();playbackDialog=null;fight?.pause();officialGuide?.pause();gameDay?.pause();if(mode=="multi" && tileViews.isNotEmpty()){preset=currentSlots();resumeExpanded=tileExpanded};endMulti();release();super.onStop()}
    override fun onStart(){
        val returning=stopped
        super.onStart();stopped=false;refreshHiddenChannels();director.start();fightAlerts.start();startGuideTicker();sportsCenter?.resume()
        if(returning && reconnect!=null && mode=="live"){refresh();return}
        if(returning && mode=="event"){eventPlayer?.resume();return}
        // A warm Sports launch may have bound the first rows synchronously in onCreate.
        if(!returning && sportsBrowser && intent.getStringExtra("mode")=="sports")return
        if(returning && mode=="live" && sportsBrowser && ::channels.isInitialized && !sportsRowsDrawn && playing==null){
            sportsDrawFor=null
            afterSportsRows()
        }
        val saved=returningToBrowser;returningToBrowser=null
        if(leftForSection){
            leftForSection=false
            val cached=vault.cachedSources()
            if(cached!=null){
                val selected=pref.getInt("active",0).coerceIn(0,(cached.size-1).coerceAtLeast(0))
                if(sources!=cached || active!=selected){
                    sources=cached;active=selected;fight?.pause();fight=null;officialGuide?.close();officialGuide=null;gameDay?.close();gameDay=null
                    mode=intent.getStringExtra("mode")?:"live";refresh();return
                }
            }else{
                scope.launch{
                    val latest=withContext(Dispatchers.IO){runCatching{vault.get()}.getOrNull()}?:return@launch
                    if(stopped || isFinishing)return@launch
                    val selected=pref.getInt("active",0).coerceIn(0,(latest.size-1).coerceAtLeast(0))
                    if(sources!=latest || active!=selected){
                        sources=latest;active=selected;fight?.pause();fight=null;officialGuide?.close();officialGuide=null;gameDay?.close();gameDay=null
                        mode=intent.getStringExtra("mode")?:"live";refresh()
                    }
                }
            }
        }
        if(mode=="fight")fight?.resume();if(mode=="timeline")officialGuide?.resume();if(mode=="gameday")gameDay?.foreground();if(mode=="multi" && ::multiBoard.isInitialized && multiBoard.isAttachedToWindow && tileViews.isEmpty())multi();if(mode=="live" && ::screen.isInitialized && screen.isAttachedToWindow)run{if(saved!=null){renderLists();restoreBrowser(saved);if(filtered.isEmpty() && favoriteBrowser)previewFavorite()}
            else if(favoriteBrowser && !full){renderLists();previewFavorite()}
            else{favKeys=favorites();(channels.adapter as? BaseAdapter)?.notifyDataSetChanged();playing?.let{tune(it)}}
            startDetailsTicker()}}
    private var guideTicker:Job?=null
    private fun startGuideTicker(){
        if(guideTicker?.isActive==true || stopped)return
        guideTicker=scope.launch{
            var lastMinute=-1L
            while(isActive && !stopped){
                val source=sources.getOrNull(active)
                val watching=fullscreenStation()?:playing
                // The coordinator queues cheap hints here; guide IO and decisions run off the UI thread.
                if(source!=null && lineup.channels.isNotEmpty() && mode!="live" && fullscreenStation()==null)GuideSync.care(this@PlayerActivity,source,watching)
                val wall=System.currentTimeMillis()
                val visible=if(mode=="live" && !full && ::channels.isInitialized){
                    val first=channels.firstVisiblePosition.coerceIn(0,filtered.size)
                    val end=(channels.lastVisiblePosition+1).coerceIn(first,filtered.size)
                    filtered.subList(first,end)
                }else emptyList()
                val schedules=(visible+listOfNotNull(watching)).distinctBy{it.key}.map(::scheduleFor)
                updateDetails();refreshProgramOverlays()
                if(mode=="live" || fullscreenStation()!=null)requestShort(watching)
                if(wall/60000!=lastMinute){queueSportsUpdate();lastMinute=wall/60000}
                val wait=if(watching!=null && singleLive)minOf(GuideWindow.nextChangeDelay(schedules,wall),
                    GuideWindow.nextChangeDelay(listOf(scheduleFor(watching)),playbackInstant(watching)))
                    else GuideWindow.nextChangeDelay(schedules,wall)
                delay(wait)
                if(!stopped && mode=="live" && !full && ::channels.isInitialized){
                    if(query.isNotBlank())renderLists() else (channels.adapter as? BaseAdapter)?.notifyDataSetChanged()
                }
            }
        }
    }
    override fun onDestroy(){if(hiddenListenerRegistered){hiddenListenerRegistered=false;runCatching{pref.unregisterOnSharedPreferenceChangeListener(hiddenListener)}};sportsCenter?.detach();sportsCenter=null;director.stop();eventPlayer?.close();officialGuide?.close();scope.cancel();endMulti();release();super.onDestroy()}
}
