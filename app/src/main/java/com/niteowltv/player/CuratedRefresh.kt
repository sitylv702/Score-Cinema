package com.niteowltv.player

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class CuratedSection { FIGHTS, HIGHLIGHTS }
internal data class CuratedState(val revision:Long=0, val message:String="")

/** A foreground wall-clock schedule. A sleeping/closed app has no wakeup work; its
 * persisted next midnight remains due until the next eligible foreground session. */
internal object CuratedRefresh : Application.ActivityLifecycleCallbacks {
    private val handler=Handler(Looper.getMainLooper())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private lateinit var app:Application
    private val visible=mutableSetOf<Activity>()
    private val manual=mutableSetOf<CuratedSection>()
    private val running=mutableMapOf<CuratedSection,Job>()
    private val states=CuratedSection.values().associateWith{MutableStateFlow(CuratedState())}
    internal var clock:()->Long=System::currentTimeMillis
    internal var runSection:suspend (CuratedSection,Boolean)->Boolean=::refreshSection
    private val wake=Runnable{evaluate()}
    private val prefs get()=app.getSharedPreferences("curated-midnight-v1",Context.MODE_PRIVATE)
    fun state(section:CuratedSection)=states.getValue(section)
    fun revisions(section:CuratedSection)=state(section).map{it.revision}.distinctUntilChanged()
    private fun publish(section:CuratedSection,message:String,changed:Boolean=false){
        val stream=state(section)
        stream.value=stream.value.copy(revision=stream.value.revision+if(changed)1 else 0,message=message)
    }
    fun install(application:Application){
        app=application
        app.registerActivityLifecycleCallbacks(this)
        val receiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context,intent:Intent){ playbackChanged() }
        }
        val filter=IntentFilter().apply{
            addAction(Intent.ACTION_TIME_CHANGED);addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF)
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        }
        app.registerReceiver(receiver,filter)
        // Warm the existing deadline preferences away from Home's first frame.
        scope.launch(Dispatchers.IO){prefs.contains(CuratedSection.FIGHTS.name)}
    }
    fun playbackChanged(){
        if(!::app.isInitialized)return
        handler.removeCallbacks(wake)
        handler.post(wake)
    }
    fun manual(section:CuratedSection){
        if(section in running || !manual.add(section))return
        publish(section,"Queued")
        playbackChanged()
    }
    internal fun due(next:Long,now:Long)=next>0L && next<=now
    private fun evaluate(){
        handler.removeCallbacks(wake)
        if(visible.isEmpty() && running.isEmpty() && manual.isEmpty())return
        val now=clock()
        val upcoming=HighlightFreshness.nextPacificMidnight(now)
        if(visible.isNotEmpty())handler.postDelayed(wake,(upcoming-now).coerceAtLeast(1))
        val deadlines=prefs
        val scheduledSections=CuratedSection.values().filter{section->
            val next=deadlines.getLong(section.name,0L)
            if(next==0L)deadlines.edit().putLong(section.name,upcoming).apply()
            due(next,now)
        }
        if(scheduledSections.isEmpty() && manual.isEmpty() && running.isEmpty())return
        val blocked=PlaybackBudget.busy() || visible.isEmpty() || visible.any{it is HighlightPlayerActivity || it is PlayerActivity && it.delayCuratedNetwork} ||
            !app.getSystemService(PowerManager::class.java).isInteractive
        val online=app.getSystemService(ConnectivityManager::class.java).activeNetwork!=null
        for(section in CuratedSection.values().sortedByDescending{it in manual}){
            val scheduled=section in scheduledSections
            if(blocked || !online){
                running[section]?.cancel()
                if(scheduled || section in manual)publish(section,if(online)"Deferred" else "Waiting for network")
                continue
            }
            if(running.isNotEmpty() || (!scheduled && section !in manual))continue
            val force=section in manual
            publish(section,"Refreshing…")
            val job=scope.launch(start=CoroutineStart.LAZY){
                try{
                    val complete=withContext(Dispatchers.IO){runSection(section,force)}
                    ensureActive()
                    finish(section,if(complete)"Updated" else "Some sources unavailable · cached results kept")
                }catch(e:CancellationException){throw e}
                catch(_:Exception){finish(section,"Refresh unavailable · cached results kept")}
            }
            running[section]=job
            job.invokeOnCompletion{handler.post{
                if(running[section]===job)running.remove(section)
                evaluate()
            }}
            job.start()
        }
    }
    private fun finish(section:CuratedSection,message:String){
        manual.remove(section)
        prefs.edit().putLong(section.name,HighlightFreshness.nextPacificMidnight(clock())).apply()
        publish(section,message,true)
    }
    private suspend fun refreshSection(section:CuratedSection,force:Boolean):Boolean=when(section){
        CuratedSection.FIGHTS->refreshFights(force)
        CuratedSection.HIGHLIGHTS->HighlightStore(app).refreshSection(force){
            withContext(Dispatchers.Main.immediate){publish(section,"Refreshing thumbnails…",true)}
        }
    }
    private suspend fun refreshFights(force:Boolean):Boolean=coroutineScope{
        val store=FightStore(app)
        val feed=store.load(true,force)
        FightReminders.reconcile(app,feed)
        withContext(Dispatchers.Main.immediate){publish(CuratedSection.FIGHTS,"Refreshing artwork…",true)}
        val events=FightData.visible(feed,System.currentTimeMillis())
        val cards=FightCards(app)
        val posters=FightPosterStore(app,this)
        // Resolve publisher metadata and artwork once per event in this section pass.
        for(f in events){ensureActive();posters.refresh(f,cards.detail(f,true))}
        cards.prune(System.currentTimeMillis())
        !store.sourceUnavailable
    }
    override fun onActivityResumed(a:Activity){visible.add(a);playbackChanged()}
    override fun onActivityPaused(a:Activity){visible.remove(a);playbackChanged()}
    override fun onActivityDestroyed(a:Activity){visible.remove(a);playbackChanged()}
    override fun onActivityCreated(a:Activity,b:Bundle?)=Unit
    override fun onActivityStarted(a:Activity)=Unit
    override fun onActivityStopped(a:Activity)=Unit
    override fun onActivitySaveInstanceState(a:Activity,b:Bundle)=Unit
}
