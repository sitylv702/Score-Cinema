package com.niteowltv.player

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.*

/** Single gallery for both team selections and general Highlights. */
internal class HighlightsActivity:Activity() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private lateinit var gallery:EliteVideoGallery

    override fun onCreate(saved:Bundle?){
        super.onCreate(saved)
        MobileNavigation.safeArea(this)
        gallery=EliteVideoGallery(this,scope,HighlightStore(this),teamSelection(intent),saved)
        setContentView(gallery.root)
    }
    override fun onStart(){super.onStart();gallery.start()}
    override fun onStop(){gallery.stop();super.onStop()}
    override fun onSaveInstanceState(state:Bundle){super.onSaveInstanceState(state);gallery.save(state)}
    override fun onDestroy(){scope.cancel();super.onDestroy()}
    override fun onTrimMemory(level:Int){super.onTrimMemory(level);LogoLoader.trim(level)}
    override fun onLowMemory(){super.onLowMemory();LogoLoader.clearMemoryCache()}

    companion object{
        fun launchIntent(host:Activity,selection:TeamHighlights?)=Intent(host,HighlightsActivity::class.java).apply{
            if(selection!=null){
                putExtra("highlights-competition",selection.competition)
                putExtra("highlights-club",selection.name)
                putExtra("highlights-code",selection.code)
            }
        }
        fun teamSelection(source:Intent):TeamHighlights?{
            val competition=source.getStringExtra("highlights-competition")?:return null
            val name=source.getStringExtra("highlights-club")?:return null
            return TeamHighlights(competition,name,source.getStringExtra("highlights-code").orEmpty())
        }
    }
}
