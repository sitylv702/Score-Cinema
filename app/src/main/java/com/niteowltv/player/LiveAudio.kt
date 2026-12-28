package com.niteowltv.player

import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer

/** Provider audio unless the viewer explicitly chose a track for this channel. */
internal class ManualTracks(private val a:PlayerActivity){
    private val prefs get()=a.pref
    private val saved=mutableMapOf<ExoPlayer,String>()
    private data class Choice(val group:Tracks.Group,val index:Int){
        val format get()=group.getTrackFormat(index)
        val signature get()=listOf(format.language,format.label,format.roleFlags,format.id,index).joinToString("|")
        val override get()=TrackSelectionOverride(group.mediaTrackGroup,index)
    }
    private fun choices(t:Tracks)=t.groups.filter{it.type==C.TRACK_TYPE_AUDIO}.flatMap{g->
        (0 until g.length).filter{g.isTrackSupported(it)}.map{Choice(g,it)}
    }
    private fun apply(p:ExoPlayer,choice:Choice?){
        val before=p.trackSelectionParameters
        val builder=before.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if(choice!=null)builder.setOverrideForType(choice.override)
        val after=builder.build()
        if(after!=before)p.trackSelectionParameters=after
    }
    fun unbind(p:ExoPlayer){saved.remove(p)}
    fun tune(p:ExoPlayer,s:Station){
        unbind(p)
        apply(p,null)
        prefs.getString("audio-track-"+s.key,null)?.let{saved[p]=it}
    }
    // Reuse existing player callbacks. No track scan unless restoring a precise manual choice.
    fun restore(p:ExoPlayer,tracks:Tracks){
        val key=saved[p]?:return
        val choice=choices(tracks).singleOrNull{it.signature==key}?:return
        saved.remove(p)
        apply(p,choice)
    }
    fun menu(p:ExoPlayer?=a.player?:a.tiles[a.primary]){
        if(p==null){a.message("Open Audio tracks during playback.");return}
        val station=a.audioStation(p)?:return
        val rows=choices(p.currentTracks)
        if(rows.isEmpty()){a.message("No audio tracks available yet.");return}
        val labels=rows.mapIndexed{i,row->
            val info=listOfNotNull(row.format.label,row.format.language).distinct().joinToString(" · ")
            (if(row.group.isTrackSelected(row.index))"✓  " else "")+"Track "+(i+1)+if(info.isBlank())"" else " · "+info
        }
        a.choices("Audio tracks",listOf("Original broadcast audio")+labels){i->
            if(a.audioStation(p)?.url!=station.url)return@choices
            val current=choices(p.currentTracks)
            val chosen=if(i==0)null else current.firstOrNull{it==rows[i-1]}?:return@choices
            val prior=prefs.getStringSet("audio-stations",emptySet()).orEmpty().filter{it!=station.key}
            val keys=if(chosen==null)prior else prior+station.key
            val edit=prefs.edit().putString("audio-track-"+station.key,chosen?.signature)
            keys.dropLast(32).forEach{edit.remove("audio-track-"+it)}
            edit.putStringSet("audio-stations",keys.takeLast(32).toSet()).apply()
            unbind(p)
            apply(p,chosen)
        }
    }
}
