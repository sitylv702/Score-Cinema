package com.niteowltv.player

import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*

/** A temporary two-pane MultiView. The activity keeps its original surface, player and lease. */
internal class AlertPair(private val a:PlayerActivity,private val original:ExoPlayer,
                        private var route:GameSwitch.Route):Player.Listener {
    private val failed=mutableSetOf<String>()
    private var recovering:Job?=null
    private var recorded=false
    private val first=a.screen
    private val volume=original.volume
    private val sizing=first.resizeMode
    private val padding=intArrayOf(first.paddingLeft,first.paddingTop,first.paddingRight,first.paddingBottom)
    private val focus=a.currentFocus
    private var second:ExoPlayer?=null
    private var board:MultiBoard?=null
    private var preview:PlayerView?=null
    private var job:Job?=null
    private var timeout:Job?=null
    private var selected=0
    private var rendered=false
    private val press=AlertPress()
    private var ignoreOkUntil=0L
    fun cancelInput()=press.reset()
    private val attached get()=a.alertPair===this && a.player===original && !a.stopped && !a.isFinishing
    private val ready get()=rendered && second?.isPlaying==true && second?.playerError==null

    fun open(){
        // A second OK from the opening click must not immediately close the pair.
        ignoreOkUntil=android.os.SystemClock.uptimeMillis()+android.view.ViewConfiguration.getDoubleTapTimeout()
        val source=a.sources.getOrNull(a.active)?:return fail()
        val limit=source.playbackLimit(a.lineup.simultaneousStreams)
        val key=source.reservationKey()
        if(limit<2 || Connections.count(key)>=limit || a.decoderBudget()<2)return fail("No extra stream available")
        job=a.scope.launch {
            val capacity=withContext(Dispatchers.Default){a.deviceBudget()}
            if(!attached || !a.singleFullscreen() || source!=a.sources.getOrNull(a.active))return@launch close()
            val match=route.game
            if(match!=null){
                val lineup=a.lineup.channels
                val guide=a.shows
                val saved=withContext(Dispatchers.IO){a.tunerMemory()?.first(match,lineup,guide,System.currentTimeMillis())}
                if(!attached || a.lineup.channels!==lineup || a.shows!==guide || source!=a.sources.getOrNull(a.active))return@launch close()
                if(saved!=null && a.eventAllowed(saved.station) && !a.director.switcher.blocked(saved.station) &&
                    saved.station.url!=a.directorStation()?.url)route=route.copy(station=saved.station,feed=saved)
            }
            if(capacity<2 || Connections.count(key)>=limit)return@launch fail("No extra stream available")
            if(route.feed?.until?.let{it<=System.currentTimeMillis()}==true ||
                !a.eventAllowed(route.station) || a.directorStation()?.url==route.station.url)return@launch fail()
            try{
                val tile=a.newTilePlayer()
                second=tile
                if(!Connections.take(tile,key,limit))return@launch fail("No extra stream available")
                tile.volume=0f
                tile.addListener(this@AlertPair)
                GuardianActivity.session(tile,"MultiView")
                mount(tile)
                a.manualTracks.tune(tile,route.station)
                tile.setMediaItem(a.playable(route.station.url))
                deadline()
                tile.prepare()
                if(attached)tile.play()
            }catch(_:RuntimeException){fail()}catch(_:OutOfMemoryError){fail()}
        }
    }
    private fun mount(tile:ExoPlayer){
        val grid=MultiBoard(a).apply{
            tag="alert-pair"
            sideBySideInLandscape=true
            setBackgroundColor(Color.TRANSPARENT)
        }
        board=grid
        val video=PlayerView(a).apply{
            PictureOutput.guard(this)
            useController=false
            isFocusable=false
            isClickable=false
            resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT
            player=tile
        }
        preview=video
        repeat(2){i->
            val pane=FrameLayout(a).apply{
                PictureOutput.guard(this)
                contentDescription=if(i==0)a.directorStation()?.name else route.station.name
                descendantFocusability=FrameLayout.FOCUS_BLOCK_DESCENDANTS
                isFocusableInTouchMode=true
                if(i==1){setBackgroundColor(Color.BLACK);addView(video,-1,-1)}
                // Single tap selects audio. Tapping the selected pane enters fullscreen.
                setOnClickListener{if(i==selected)confirm() else select(i)}
            }
            grid.panes.add(pane);grid.addView(pane)
        }
        grid.state(2,null)
        grid.panes.first().addOnLayoutChangeListener{_,_,_,r,b,_,_,_,_->
            if(attached && grid.width>0 && grid.height>0){
                first.setPadding(0,0,(grid.width-r).coerceAtLeast(0),(grid.height-b).coerceAtLeast(0))
            }
        }
        first.hideController()
        first.resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT
        a.findViewById<FrameLayout>(android.R.id.content).addView(grid,-1,-1)
        GuardianActivity.note(GuardianActivity.Signal.GRID)
        select(0)
    }
    private fun select(index:Int){
        if(!attached)return
        val grid=board
        if(grid?.expanded!=null && grid.expanded!=index){
            if(index==1 && !ready)return
            grid.state(2,index)
        }
        selected=index
        val remoteAudio=index==1 && ready
        // Always mute before unmuting. Keep the original audible until the first new frame.
        if(remoteAudio){original.volume=0f;second?.volume=volume}
        else{second?.volume=0f;original.volume=volume}
        board?.panes?.forEachIndexed{i,v->
            v.foreground=if(grid?.expanded!=null)null else PaneOutline(i==index,(i==1)==remoteAudio,a.resources.displayMetrics.density)
            if(i==index && !v.hasFocus())v.requestFocus()
        }
    }
    private fun confirm(){
        val grid=board?:return
        if(!attached)return
        // Expansion changes only the two pane bounds. Neither MediaItem nor
        // account reservation is transferred. Back always restores the original.
        val expand=grid.expanded==null
        if(expand && selected==1 && !ready)return
        grid.state(2,if(expand)selected else null)
        select(selected)
    }
    fun key(event:KeyEvent):Boolean {
        val code=event.keyCode
        if(AlertPress.volume(code)){press.cancel();return false}
        when(event.action){
            KeyEvent.ACTION_DOWN->if(press.down(event)){
                when(code){
                    KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_UP->{ignoreOkUntil=0L;select(0)}
                    KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_DOWN->{ignoreOkUntil=0L;select(1)}
                    else->if(AlertPress.ok(code) && (board==null || event.eventTime<ignoreOkUntil))press.cancel()
                }
            }
            KeyEvent.ACTION_UP->if(press.up(event)){
                if(code==KeyEvent.KEYCODE_BACK || code==KeyEvent.KEYCODE_ESCAPE)close()
                else if(AlertPress.ok(code) && board!=null && a.window.decorView.hasWindowFocus())confirm()
            }
            else->press.cancel()
        }
        return true
    }
    private fun deadline(){
        if(timeout?.isActive==true)return
        timeout=a.scope.launch {delay(10000);if(attached && !ready)retryFeed()}
    }
    private fun update(){
        if(!attached)return
        if(ready){
            timeout?.cancel();timeout=null
            if(!recorded){
                recorded=true
                route.game?.let{a.learnFeed(it,route.station,false)}
            }
        }else if(recovering?.isActive!=true)deadline()
        select(selected)
    }
    override fun onTracksChanged(tracks:Tracks){second?.let{a.manualTracks.restore(it,tracks)}}
    override fun onRenderedFirstFrame(){rendered=true;update()}
    override fun onIsPlayingChanged(isPlaying:Boolean)=update()
    override fun onPlaybackStateChanged(state:Int){
        if(state==Player.STATE_ENDED)retryFeed() else update()
    }
    override fun onPlayerError(error:PlaybackException){
        if(MultiStreamErrors.response(error)?.responseCode in setOf(429,503,509))fail() else retryFeed()
    }
    // Only the secondary pane is replaced. Keep the original lease, surface and audio.
    private fun retryFeed(){
        val g=route.game?:return fail()
        val tile=second?:return fail()
        if(!attached || recovering?.isActive==true)return
        if(!a.dayGuardian || failed.size>=3)return fail()
        failed.add(route.station.url)
        timeout?.cancel();timeout=null
        rendered=false;recorded=false
        if(board?.expanded==1)select(0) else select(selected)
        val lineup=a.lineup.channels
        val guide=a.shows
        val account=a.sources.getOrNull(a.active)
        recovering=a.scope.launch{
            yield()
            if(!attached || tile!==second)return@launch
            val wall=System.currentTimeMillis()
            val feeds=try{withContext(Dispatchers.Default){
                val rows=EventCoverage.matching(g,lineup,guide,wall,true,true)
                a.tunerMemory()?.rank(g,rows,wall,false)?:rows
            }}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
            if(!attached || tile!==second)return@launch
            if(account!=a.sources.getOrNull(a.active) || lineup!==a.lineup.channels || guide!==a.shows)return@launch fail()
            val next=feeds.firstOrNull{it.current && it.station.url !in failed &&
                it.station.url!=a.directorStation()?.url && a.eventAllowed(it.station) &&
                !a.director.switcher.blocked(it.station) && (it.until?:Long.MAX_VALUE)>System.currentTimeMillis()}?:return@launch fail()
            route=route.copy(station=next.station,feed=next)
            board?.panes?.getOrNull(1)?.contentDescription=next.station.name
            try{
                recovering=null
                tile.setMediaItem(a.playable(next.station.url))
                a.manualTracks.tune(tile,next.station)
                deadline();tile.prepare();tile.play()
            }catch(_:RuntimeException){fail()}
        }
    }
    private fun fail(message:String="Second broadcast unavailable"){
        if(a.alertPair!==this)return
        close()
        if(!a.stopped && !a.isFinishing)a.message(message)
    }
    private fun detach(){
        a.alertPair=null
        job?.cancel();timeout?.cancel();recovering?.cancel()
        preview?.player=null
        board?.let{
            first.setPadding(padding[0],padding[1],padding[2],padding[3]);first.resizeMode=sizing
            (it.parent as? FrameLayout)?.removeView(it)
            if(focus?.isAttachedToWindow==true)focus.requestFocus()
        }
        preview=null;board=null
    }
    fun close(){
        if(a.alertPair!==this)return
        val tile=second
        second=null
        tile?.removeListener(this)
        tile?.volume=0f
        if(a.player===original)original.volume=volume
        detach()
        if(tile!=null){
            try{a.manualTracks.unbind(tile);GuardianActivity.session(tile,null);tile.release()}
            finally{Connections.drop(tile)}
        }
    }
}
