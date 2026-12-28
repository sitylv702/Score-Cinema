package com.niteowltv.player

import android.app.AlertDialog
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import java.util.TimeZone

internal object ProviderZone {
    private val zones=java.util.WeakHashMap<Source,TimeZone>()
    private val availableIds by lazy { TimeZone.getAvailableIDs().toHashSet() }
    @Synchronized fun register(s:Source,id:String){
        zones.remove(s)
        if(id.isNotBlank() && id in availableIds)zones[s]=TimeZone.getTimeZone(id)
    }
    @Synchronized fun zone(source:Source?)=zones[source]
}

/** Only live-edge controls. Guide catch-up uses its own provider URL and time zone. */
internal class ProviderPlayback(private val a:PlayerActivity){
    private val p get()=a.player
    fun goLive(){
        val ex=p?:return
        if(!a.singleLive){a.playing?.let{a.tune(it)};return}
        a.resetWatch()
        if(ex.isCurrentMediaItemLive && ex.isCurrentMediaItemSeekable)ex.seekToDefaultPosition()
        else if(ex.isCurrentMediaItemLive || !ex.playWhenReady){
            val item=ex.currentMediaItem?:return
            ex.setMediaItem(item);ex.prepare()
        }
        ex.play()
    }
    fun standalone(){
        a.choices("Player",listOf("GO LIVE","Player controls","Favorites","MultiView Pro","Audio tracks")){
            when(it){
                0->goLive()
                1->{a.screen.useController=true;a.screen.showController()}
                2->a.playbackList(true)
                3->a.openPlaybackGrid()
                4->a.manualTracks.menu()
            }
        }
    }
    fun activity(){
        a.scope.launch{
            val report=withContext(Dispatchers.IO){
                ChannelHistory.open(a)
                GuardianActivity.describe()
            }
            if(a.isFinishing || a.stopped)return@launch
            val state=if(a.pref.getBoolean("guardian-pro-recovery",true))"on" else "off"
            AlertDialog.Builder(a).setTitle("Guardian Pro Activity Center")
                .setMessage(listOf("Guardian Pro 3.0 • Recovery "+state,a.health.report(),report).joinToString("\n"))
                .setNegativeButton("Close",null).setNeutralButton("Clear Activity History"){_,_->GuardianActivity.clear()}.show()
        }
    }
}

/** Old installs may have left files behind after a process kill. Never traverse subdirectories. */
internal object LegacyPlaybackCleanup{
    fun run(cache:java.io.File):Boolean{
        val dir=java.io.File(cache,"guardian-shift")
        if(!dir.isDirectory || dir.canonicalFile!=java.io.File(cache.canonicalFile,dir.name))return true
        var success=true
        for(file in dir.listFiles()?:return false){
            if(file.name.startsWith("live-") && file.name.endsWith(".ring") && file.isFile && !file.delete())success=false
        }
        dir.delete() // succeeds only when empty
        return success
    }
}
