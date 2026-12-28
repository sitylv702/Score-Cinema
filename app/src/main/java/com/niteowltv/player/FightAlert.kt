package com.niteowltv.player

import android.view.KeyEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal object FightAlert {
    data class Notice(val id:String,val name:String,val start:Long,val sent:Long,val watch:Boolean,val sport:String="Other sports",val route:GameSwitch.Route?=null)
    val current=MutableStateFlow<Notice?>(null)
}
internal class FightAlertView(private val a:PlayerActivity){
    private val popup=DirectorPopup(a)
    private var job:Job?=null
    private var notice:FightAlert.Notice?=null
    val visible get()=popup.visible
    private fun allowed(v:FightAlert.Notice)=a.director.preferences.allows(v.sport,DirectorType.START)
    fun filter(){if(notice?.let{!allowed(it)}==true)dismiss()}
    fun start(){if(job!=null)return
        job=a.scope.launch{FightAlert.current.collect{v->
            if(v==null){notice=null;popup.dismiss();return@collect}
            val age=System.currentTimeMillis()-v.sent
            if(!allowed(v)){FightAlert.current.compareAndSet(v,null);return@collect}
            if(age !in 0..12000 || a.stopped || a.alertPair!=null)return@collect
            a.director.dismissNotice()
            notice=v
            val items=mutableListOf<Pair<String,()->Unit>>()
            if(v.watch)items+="WATCH NOW" to {watch(v)}
            items+="DISMISS" to {dismiss()}
            popup.show("Fight Night",v.name+" • "+GameCalendar.format(v.start,"EEE · h:mm a z"),null,items,
                alsoBrowsing=true,ttlMs=minOf(12000L,NetworkPolicy.duration(a.pref))-age)
        }}
    }
    fun cancelInput()=popup.cancelInput()
    fun back():Boolean{if(!popup.back())return false;dismiss();return true}
    fun key(e:KeyEvent):Boolean{
        val result=popup.key(e)
        if(!visible && notice!=null)dismiss()
        return result
    }
    fun touch(e:android.view.MotionEvent)=popup.touch(e)
    // A system action can outlive its in-app popup. Revalidate the exact fight and account.
    fun notification(id:String){
        val live=notice?.takeIf{it.id==id && it.watch && System.currentTimeMillis()-it.sent in 0L..12000L}
        if(live!=null){watch(live);return}
        val original=a.player?:return
        val channels=a.lineup.channels
        val guide=a.shows
        a.scope.launch{
            val route=withTimeoutOrNull(8000L){
                withContext(Dispatchers.IO){
                    try{
                        val store=FightStore(a)
                        val event=store.refreshActive(store.load(false)).firstOrNull{it.id==id}?:return@withContext null
                        val f=FightCards(a).detail(event,false)
                        val now=System.currentTimeMillis()
                        if(!GuardianPro.verified(f,now).state.endsWith("LIVE"))return@withContext null
                        FightData.broadcasts(f,channels,guide,now).firstOrNull{it.current}?.let{GameSwitch.Route(it.station,null,f,it)}
                    }catch(e:CancellationException){throw e}catch(_:Exception){null}
                }
            }
            if(a.player!==original || a.stopped || a.isFinishing || a.lineup.channels!==channels)return@launch
            val fight=route?.fight
            if(route==null || fight==null || !a.director.preferences.allows(DirectorPreferences.fight(fight),DirectorType.START)){
                a.director.switcher.unavailable();return@launch
            }
            dismiss()
            a.alertWatch(route)
        }
    }
    private fun watch(v:FightAlert.Notice){
        if(!allowed(v) || System.currentTimeMillis()-v.sent !in 0L..12000L)return
        dismiss()
        val route=v.route
        if(route==null || a.lineup.channels.none{it.url==route.station.url} || !a.alertWatch(route)){
            a.message("No second live broadcast available")
        }
    }
    private fun dismiss(){if(notice!=null)FightAlert.current.compareAndSet(notice,null);notice=null;popup.dismiss()}
    fun stop(){job?.cancel();job=null;dismiss()}
}
