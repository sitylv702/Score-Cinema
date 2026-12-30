package com.niteowltv.ondemand

import com.niteowltv.player.Signature
import com.niteowltv.player.EliteMetal
import com.niteowltv.player.LinkPort
import com.niteowltv.player.LinkMedia

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.media3.common.*
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.*
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import org.json.*
import java.util.Locale
import java.util.concurrent.Executors

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CinemaPlayer:Activity(),LinkPort{
    private var castAway=false
    override fun linkCurrent(slot:Int):LinkMedia?{
        if(!foreground || !ready || castAway || ended || !::source.isInitialized)return null
        return LinkMedia(source.url,item.optString("name").ifBlank{"On Demand"},false,player.currentPosition.coerceAtLeast(0),
            customHeaders=source.headers.isNotEmpty() || source.external,sourceId=entry)
    }
    override fun linkTake(item:LinkMedia,lease:Any):Boolean{
        if(linkCurrent(-1)?.url!=item.url || item.sourceId!=entry)return false
        flushProgressAsync();generation++;count++;lookupPending=false;castAway=true;ready=false
        player.pause();player.stop();player.clearMediaItems()
        menu.visibility=View.GONE;menu.removeAllViews();overlay.descendantFocusability=ViewGroup.FOCUS_AFTER_DESCENDANTS;menuOrigin=null;hideControls()
        return true
    }
    override fun linkRestore(item:LinkMedia,position:Long){
        if(!castAway || !foreground || isDestroyed || isFinishing || entry!=item.sourceId || source.url!=item.url)return
        castAway=false;loadSource(source,position.coerceAtLeast(0));reveal()
    }
    override fun linkDetached(item:LinkMedia,position:Long){
        if(!castAway || isDestroyed || isFinishing || entry!=item.sourceId || source.url!=item.url)return
        castAway=false
        options("LINK disconnected",listOf(
            "Resume on phone" to {loadSource(source,position.coerceAtLeast(0))},
            "Return to On Demand" to {finish()}))
    }
    override fun linkProgress(item:LinkMedia,position:Long,duration:Long){
        if(castAway && !isDestroyed && item.sourceId==entry && position>0L && duration>0L)
            e.db.asProfile(viewer){saveProgress(position,duration)}
    }

    private lateinit var e:Engine
    private lateinit var player:ExoPlayer
    private lateinit var screen:FrameLayout
    private lateinit var video:PlayerView
    private lateinit var overlay:CinemaPro
    private lateinit var menu:LinearLayout
    private lateinit var play:TextView
    private lateinit var skip:TextView
    private lateinit var nexusStatus:TextView
    private var sourceLoadedAt=0L
    private var lastVideoFrameAt=0L
    private var lastPositionAdvanceAt=0L
    private var lastSamplePosition=0L
    private var lastRenderedFrames=-1
    private var firstFrameSeen=false
    private var rendererRecoveryCount=0
    private var sourceFailoverCount=0
    private var sourceLookupAttempts=0
    private var lookupPending=false
    private var recoveryInProgress=false
    private var lastRecoveryAt=0L
    private var initialSourceToken=""
    private var manualAudioSelection=false
    private val audioHealth=CinemaAudioHealthMonitor()
    private data class AudioChoice(val selection:TrackSelectionOverride,val kind:CinemaAudioKind,val supported:Boolean,val selected:Boolean)
    private var lastSelectedAudio:TrackSelectionOverride?=null
    private var lastAudioDecoder:androidx.media3.exoplayer.DecoderCounters?=null
    private var pendingAudioChoice:TrackSelectionOverride?=null
    private var audioChoiceRequestedAt=0L
    private val failedAudioTracks=mutableSetOf<TrackSelectionOverride>()
    private var recoveryExhausted=false
    private val failedSourceUrls=mutableSetOf<String>()
    // Failover budgets intentionally survive automatic loadSource calls.
    private data class Alternate(val source:Source,val title:String,val description:String,val key:String)
    private val alternateQueue=java.util.ArrayDeque<Alternate>()
    private val attemptedSourceKeys=mutableSetOf<String>()
    private var firstFrameAt=0L
    private var firstFrameCount=-1
    private var currentSourceConfirmed=false
    private var currentFailureRecorded=false
    private var currentSourceFailureCount=0
    private var diagnosis="Waiting for video"
    private val cinemaPolicy=CinemaHealthPolicy
    private val chapters=linkedMapOf<String,Triple<String,Long,Long>>()
    private fun currentMarker()=chapters.values.firstOrNull{player.currentPosition in it.second until it.third && (player.duration<=0||it.third<=player.duration)}
    private fun parseMarkers(m:Metadata?){
        if(m==null)return
        for(i in 0 until m.length()){
            val ch=m[i] as? ChapterFrame?:continue
            val label=(0 until ch.subFrameCount).mapNotNull{(ch.getSubFrame(it) as? TextInformationFrame)?.takeIf{v->v.id=="TIT2"}?.values?.firstOrNull()}.firstOrNull()?.trim()?.lowercase()
            val name=when(label){"intro","opening credits","opening titles"->"Skip intro";"recap","previously on"->"Skip recap";"credits","end credits","closing credits"->"Skip credits";else->continue}
            if(ch.startTimeMs>=0&&ch.endTimeMs>ch.startTimeMs)chapters[ch.chapterId]=Triple(name,ch.startTimeMs.toLong(),ch.endTimeMs.toLong())
        }
    }
    private lateinit var elapsed:TextView
    private lateinit var remaining:TextView
    private lateinit var timeline:SeekBar
    private lateinit var sourceFactory:DefaultHttpDataSource.Factory
    private lateinit var source:Source
    private var entry="";private var media="";private var type="";private var item=JSONObject()
    private var ready=false;private var ended=false;private var retries=0;private var generation=0
    private var seeking=false;private var focusBefore:View?=null;private var lastSaved=0L
    private var nexusSession=java.util.UUID.randomUUID().toString();private var nexusBucket=-1;private var nexusStarted=false;private var nexusEnded=false
    private var count=0;private var lastScrobble="";private var foreground=false;private var resumePercent=0.0
    private val main=Handler(Looper.getMainLooper())
    private val pool=Executors.newFixedThreadPool(2){r->Thread(r,"niteowl-cinema").apply{isDaemon=true}}
    private val saveIo=Executors.newSingleThreadExecutor{r->Thread(r,"niteowl-cinema-io").apply{isDaemon=true}}
    private var controlTimeoutMs=5000L
    private val gold=EliteMetal.gold
    private val hide=Runnable{if(!isDestroyed&&!isFinishing&&::player.isInitialized&&::menu.isInitialized&&!seeking&&player.playWhenReady&&menu.visibility!=View.VISIBLE)hideControls()}
    private val tick=object:Runnable{override fun run(){
        if(isDestroyed||isFinishing||!::player.isInitialized)return
        if(castAway){main.postDelayed(this,1500);return}
        runCatching{
            if(overlay.visibility==View.VISIBLE&&!seeking){val d=player.duration;val p=player.currentPosition
                val marker=currentMarker()
                if(marker==null && skip.isFocused)play.requestFocus()
                skip.visibility=if(marker==null)View.GONE else View.VISIBLE
                if(marker!=null && !skip.text.contentEquals(marker.first)){skip.text=marker.first;skip.contentDescription=marker.first}
                val elText=clock(p);val remText=if(d>0)"−"+clock((d-p).coerceAtLeast(0)) else "—"
                if(!elapsed.text.contentEquals(elText))elapsed.text=elText
                if(!remaining.text.contentEquals(remText))remaining.text=remText
                if(d<=0 && timeline.isFocused)play.requestFocus()
                timeline.isEnabled=d>0
                if(d>0)timeline.progress=(10000.0*p/d).toInt().coerceIn(0,10000)
            }
            if(ready&&player.isPlaying&&SystemClock.elapsedRealtime()-lastSaved>5000){saveAsync();lastSaved=SystemClock.elapsedRealtime()}
            if(::video.isInitialized && foreground && NexusMasterGate.isOperational(this@CinemaPlayer))checkVideoHealth()
        }
        if(!isDestroyed&&!isFinishing)main.postDelayed(this,550)
    }}
    private fun clock(ms:Long):String{val sec=ms.coerceAtLeast(0)/1000;return if(sec>=3600)String.format(Locale.US,"%d:%02d:%02d",sec/3600,sec/60%60,sec%60)else String.format(Locale.US,"%d:%02d",sec/60,sec%60)}
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private lateinit var viewer:String
    private fun setting(k:String,f:String)=e.db.asProfile(viewer){
        e.db.read("ui",k)?.second ?: (if(k in listOf("nexusAutoSourceFailover","nexusAutoVideoRecovery") && viewer!=Profiles.PRIMARY)
            e.db.asProfile(Profiles.PRIMARY){e.db.read("ui",k)?.second} else null) ?: f
    }
    private fun text(s:String,size:Int,color:Int=Color.WHITE)=TextView(this).apply{text=s;textSize=size.toFloat();setTextColor(color);includeFontPadding=false}
    private fun shape(color:Int,stroke:Boolean=false)=GradientDrawable().apply{
        run { colors=if(stroke)intArrayOf(0xff403728.toInt(),0xff1c1710.toInt()) else intArrayOf(0xff272726.toInt(),0xff0b0b0b.toInt())
            cornerRadius=dp(4).toFloat()
            setStroke(dp(1).coerceAtLeast(1),if(stroke)gold else EliteMetal.edge) }
    }
    private fun control(label:String,description:String=label,action:()->Unit):TextView{
        return text(label,14).apply{gravity=Gravity.CENTER;contentDescription=description;isFocusable=true;isClickable=true;minHeight=dp(44)
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            setPadding(dp(16),dp(8),dp(16),dp(8));background=shape(EliteMetal.surface)
            setOnFocusChangeListener{_,on->background=shape(if(on)EliteMetal.raised else EliteMetal.surface,on);if(on)deadline()}
            setOnClickListener{deadline();action()}
        }
    }
    private fun label(){overlay.bind(item)}
    private fun cinemaAction(code:String){
        deadline()
        when(code){
            "skip"->currentMarker()?.let{player.seekTo(it.third)}
            "rewind"->player.seekBack()
            "play"->if(player.playWhenReady)player.pause() else{if(ended){player.seekTo(0);ended=false};player.play()}
            "forward"->player.seekForward()
            "audio"->tracks(C.TRACK_TYPE_AUDIO)
            "subtitles"->tracks(C.TRACK_TYPE_TEXT)
            "episodes"->episodeMenu()
            "next"->adjacent(1)?.let{episode(it)}?:Toast.makeText(this,"No next episode available",Toast.LENGTH_SHORT).show()
            "sources"->chooseSource(media,item,entry,true)
            "more"->more()
        }
    }
    override fun onCreate(saved:Bundle?){Signature.init(this);setTheme(Signature.theme);super.onCreate(saved)
        e=Engine.get(this);viewer=intent.getStringExtra("profile")?:e.db.profiles.active();e.playing=true
        initialSourceToken=intent.getStringExtra("token").orEmpty()
        source=e.sources[initialSourceToken]?:run{finish();return}
        entry=intent.getStringExtra("entry").orEmpty();media=intent.getStringExtra("media").orEmpty();item=JSONObject(intent.getStringExtra("item")?:"{}");type=intent.getStringExtra("type").orEmpty()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);window.decorView.systemUiVisibility=5894
        sourceFactory=DefaultHttpDataSource.Factory().setUserAgent("NITEOWL-On-Demand/1.1").setAllowCrossProtocolRedirects(false)
        controlTimeoutMs=1000L*(setting("timeout","5").toIntOrNull()?.takeIf{it in listOf(3,5,10)}?:5)
        val am=getSystemService(android.app.ActivityManager::class.java)
        val lowRam=am?.isLowRamDevice==true || Runtime.getRuntime().maxMemory()<=256L*1024*1024
        player=ExoPlayer.Builder(this)
            .setRenderersFactory(androidx.media3.exoplayer.DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(sourceFactory))
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(25_000,50_000,1_500,3_000)
                .apply{if(lowRam)setTargetBufferBytes(32*1024*1024).setPrioritizeTimeOverSizeThresholds(false)}.build())
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setSeekBackIncrementMs(10000).setSeekForwardIncrementMs(10000).build()
        screen=FrameLayout(this);screen.setBackgroundColor(Color.BLACK);video=PlayerView(this);com.niteowltv.player.PictureOutput.guard(screen);com.niteowltv.player.PictureOutput.guard(video);video.useController=false;video.player=player;video.resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT;screen.addView(video,FrameLayout.LayoutParams(-1,-1))
        player.trackSelectionParameters=player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(preferredAudioLanguage()).setPreferredTextLanguage(setting("subLang","en")).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,setting("subs","off")!="on").build()
        overlay=CinemaPro(this,BuildConfig.TELEVISION,type=="series",::cinemaAction)
        screen.addView(overlay,FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        nexusStatus=overlay.status;elapsed=overlay.elapsed;remaining=overlay.remaining
        play=overlay.play;skip=overlay.skip;timeline=overlay.timeline
        timeline.setOnFocusChangeListener{_,_->deadline()}
        label()
        timeline.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onStartTrackingTouch(s:SeekBar){seeking=true;main.removeCallbacks(hide)}
            override fun onProgressChanged(s:SeekBar,n:Int,user:Boolean){if(user&&player.duration>0){val pos=player.duration*n/10000;elapsed.text=clock(pos);if(!seeking)player.seekTo(pos);deadline()}}
            override fun onStopTrackingTouch(s:SeekBar){if(player.duration>0)player.seekTo(player.duration*s.progress/10000);seeking=false;deadline()}
        })
        menu=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(20),dp(24),dp(20));background=EliteMetal.smoked(context);elevation=dp(12).toFloat();visibility=View.GONE}
        screen.addView(menu,FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels-dp(32),dp(420)),-2,Gravity.CENTER))
        video.setOnClickListener{if(overlay.visibility==View.VISIBLE&&player.isPlaying)hideControls() else reveal()};screen.isFocusableInTouchMode=true
        setContentView(screen);applyCaptions();com.niteowltv.player.LinkButton.attach(this,screen)
        player.addListener(object:Player.Listener{
            override fun onMetadata(metadata:Metadata){parseMarkers(metadata)}
            override fun onRenderedFirstFrame(){
                // First-frame callback alone is insufficient to declare a source healthy.
                firstFrameSeen=true
                firstFrameAt=SystemClock.elapsedRealtime()
                firstFrameCount=player.videoDecoderCounters?.renderedOutputBufferCount?:0
                lastVideoFrameAt=firstFrameAt
                diagnosis="First frame received · verifying audio and video"
                if(recoveryInProgress)setNexusStatus("Verifying replacement audio and video",true)
            }
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
                if(reason==Player.DISCONTINUITY_REASON_SEEK){val now=SystemClock.elapsedRealtime();lastVideoFrameAt=now;lastPositionAdvanceAt=0L;lastSamplePosition=newPosition.positionMs;audioHealth.reset();if(!firstFrameSeen)sourceLoadedAt=now}
            }
            override fun onTracksChanged(tracks:Tracks){
                for(g in tracks.groups)for(i in 0 until g.length)if(g.isTrackSelected(i))parseMarkers(g.getTrackFormat(i).metadata)
                ensureEnglishAudio(tracks)
            }
            override fun onPlaybackStateChanged(state:Int){
                if(state==Player.STATE_BUFFERING && !recoveryInProgress)
                    overlay.buffering(true,NexusMasterGate.isOperational(this@CinemaPlayer))
                if(state==Player.STATE_READY)overlay.buffering(false,false)
                if(state==Player.STATE_READY){if(!ready){ready=true;if(!NexusMasterGate.isOperational(this@CinemaPlayer))e.db.asProfile(viewer){e.db.write("ui","successfulInstance",source.owner)};if(resumePercent>0&&player.duration>0){player.seekTo((player.duration*resumePercent/100).toLong());resumePercent=0.0}}}
                if(state==Player.STATE_ENDED&&!ended){ended=true;flushProgressAsync();scrobble("stop");if(setting("autoNext","on")=="on"&&adjacent(1)!=null)countdown() else reveal()}}
            override fun onIsPlayingChanged(on:Boolean){overlay.playing(on);if(on){resetHealthGrace();deadline();scrobble("start")}else if(!player.playWhenReady&&ready&&!ended){reveal();flushProgressAsync();scrobble("pause")}}
            override fun onPlayerError(error:PlaybackException){
                val generationAtFailure=generation
                val response=generateSequence<Throwable>(error){it.cause}.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                if(response==429 || response==509){
                    options("Provider connection limit reached",listOf("Try again" to {retries=0;player.prepare();player.play()}));return
                }
                val temporary=response==408||response!=null&&response in 500..599||response==null&&error.errorCode in listOf(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
                if(temporary&&retries<2){val delay=1000L shl retries++;main.postDelayed({if(generation==generationAtFailure&&foreground&&!isFinishing){player.prepare();player.play()}},delay);return}
                val message=when(response){401,403->"Provider access denied · check authentication";404,410->"This source is no longer available";else->"Playback interrupted"}
                // An unreachable media file can be replaced by a different authorized source;
                // never attempt to bypass authorization, entitlement or DRM failures.
                val authorizationProblem=response in listOf(401,403) || error.errorCode in 6000..6999
                val audioError=error.errorCode in 5001..5004 || (error as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.sampleMimeType?.startsWith("audio/")==true
                if(!authorizationProblem && NexusMasterGate.isOperational(this@CinemaPlayer) && setting("nexusAutoVideoRecovery","on")=="on"){
                    if(audioError&&ensureEnglishAudio(player.currentTracks,tryAnother=true)){
                        audioHealth.reset();player.prepare();player.play();return
                    }
                    if(recoverVideo(if(audioError)"Audio decoder or output failed" else message,preferAlternate=audioError))return
                }
                options(message,listOf("Refresh sources" to {chooseSource(media,item,entry,true)},"Try again" to {retries=0;player.prepare();player.play()}))
            }
        })
        resumePercent=item.optDouble("remotePercent",0.0).takeIf{intent.getLongExtra("position",0)==0L}?:0.0
        loadSource(source,intent.getLongExtra("position",0));reveal();main.post(tick)
    }
    private fun loadSource(src:Source,pos:Long,automaticFailover:Boolean=false){
        if(castAway)return
        generation++;picture.reset();chapters.clear();val g=generation
        if(!automaticFailover)resetAutoFailover()
        source=src;ready=false;ended=false;retries=0;lastScrobble=""
        manualAudioSelection=false
        audioHealth.reset();lastSelectedAudio=null;lastAudioDecoder=null;pendingAudioChoice=null;failedAudioTracks.clear();recoveryExhausted=false
        if(NexusMasterGate.isEnabled(this))player.trackSelectionParameters=player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,false).setPreferredAudioLanguage("en").build()
        currentSourceConfirmed=false;currentFailureRecorded=false;currentSourceFailureCount=0
        firstFrameAt=0;firstFrameCount=-1
        sourceFactory.setDefaultRequestProperties(src.headers)
        sourceLoadedAt=SystemClock.elapsedRealtime();lastVideoFrameAt=sourceLoadedAt;lastPositionAdvanceAt=0L;lastSamplePosition=pos;lastRenderedFrames=-1;firstFrameSeen=false;rendererRecoveryCount=0;recoveryInProgress=automaticFailover;diagnosis="Waiting for audio and video";setNexusStatus("Loading playback · NEXUS Cinema Pro",true)
        fun build(subs:List<Triple<String,String,String>>)=MediaItem.Builder().setUri(src.url).setSubtitleConfigurations(subs.distinctBy{it.first}.map{(u,l,_)->MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(u)).setLanguage(l).setMimeType(if(u.substringBefore('?').endsWith(".srt",true))MimeTypes.APPLICATION_SUBRIP else MimeTypes.TEXT_VTT).build()}).build()
        player.setMediaItem(build(src.subtitles),pos.coerceAtLeast(0));player.prepare();player.playWhenReady=true
        pool.execute{val subs=runCatching{e.subtitles(type,media)}.getOrDefault(emptyList());runOnUiThread{if(g==generation&&subs.isNotEmpty()&&!isDestroyed&&!isFinishing)player.replaceMediaItem(0,build(src.subtitles+subs))}}
    }
    // Visible recovery status only when needed; no permanent overlay during healthy playback.
    private fun setNexusStatus(message:String,visible:Boolean,restoreControls:Boolean=true){
        if(!::nexusStatus.isInitialized)return
        nexusStatus.text="NEXUS CINEMA PRO  ·  "+message
        nexusStatus.visibility=if(visible && NexusMasterGate.isOperational(this))View.VISIBLE else View.GONE
        if(restoreControls && nexusStatus.visibility==View.VISIBLE && ::overlay.isInitialized)reveal()
    }
    private fun preferredAudioLanguage()=if(NexusMasterGate.isEnabled(this))"en" else setting("audioLang","en")
    private fun audioChoices(tracks:Tracks):List<AudioChoice> {
        val result=mutableListOf<AudioChoice>()
        for(g in tracks.groups)if(g.type==C.TRACK_TYPE_AUDIO)for(i in 0 until g.length){
            val f=g.getTrackFormat(i)
            val secondaryRole=(f.roleFlags and (C.ROLE_FLAG_DESCRIBES_VIDEO or C.ROLE_FLAG_COMMENTARY))!=0
            val kind=CinemaEnglishAudioPolicy.kind(f.language,f.label,secondaryRole)
            result.add(AudioChoice(TrackSelectionOverride(g.mediaTrackGroup,listOf(i)),kind,g.isTrackSupported(i),g.isTrackSelected(i)))
        }
        return result
    }
    private fun selectedAudio(tracks:Tracks=player.currentTracks)=audioChoices(tracks).firstOrNull{it.selected&&it.supported}
    private fun ensureEnglishAudio(tracks:Tracks,tryAnother:Boolean=false):Boolean{
        if(!foreground || isFinishing || manualAudioSelection || !NexusMasterGate.isOperational(this))return false
        val choices=audioChoices(tracks);val selected=choices.firstOrNull{it.selected&&it.supported}
        val now=SystemClock.elapsedRealtime()
        pendingAudioChoice?.let{pending->
            if(selected?.selection==pending)pendingAudioChoice=null
            else if(now-audioChoiceRequestedAt<CinemaAudioHealthMonitor.GRACE_MS)return false
            else{failedAudioTracks.add(pending);pendingAudioChoice=null}
        }
        if(tryAnother)selected?.let{failedAudioTracks.add(it.selection)}
        // Prefer standard English dialogue, then unlabelled normal audio. Never automatically
        // prefer a commentary/descriptive track solely because it is tagged English.
        val best=choices.filter{it.supported&&it.kind.automatic&&it.selection !in failedAudioTracks}
            .maxByOrNull{it.kind.rank}?:return false
        if(selected?.selection==best.selection || (!tryAnother&&selected!=null&&selected.kind.rank>=best.kind.rank&&selected.selection !in failedAudioTracks))return false
        val next=player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,false).setPreferredAudioLanguage("en").setOverrideForType(best.selection).build()
        if(next!=player.trackSelectionParameters){
            pendingAudioChoice=best.selection;audioChoiceRequestedAt=now;audioHealth.reset()
            player.trackSelectionParameters=next
            return true
        }
        return false
    }
    private fun audioRenderedBuffers():Int=player.audioDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}?:-1
    private val picture=com.niteowltv.player.LinkPicture()
    private fun resetHealthGrace(){
        picture.reset()
        val now=SystemClock.elapsedRealtime();lastVideoFrameAt=now;lastPositionAdvanceAt=0L
        lastSamplePosition=player.currentPosition.coerceAtLeast(0)
        audioHealth.reset()
        if(!firstFrameSeen)sourceLoadedAt=now
    }
    private fun videoOutputHealthy(now:Long):Boolean {
        val rendered=player.videoDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}?:-1
        val selected=player.currentTracks.groups.any{g->g.type==C.TRACK_TYPE_VIDEO && (0 until g.length).any{g.isTrackSelected(it)}}
        return player.playbackState==Player.STATE_READY&&lastPositionAdvanceAt>0&&now-lastPositionAdvanceAt<=CinemaHealthPolicy.PROGRESS_FRESH_MS&&
            now-lastVideoFrameAt<=CinemaHealthPolicy.PROGRESS_FRESH_MS&&
            CinemaAutoFailoverPolicy.videoConfirmed(firstFrameSeen,rendered-firstFrameCount,now-firstFrameAt,player.isPlaying,selected)
    }
    private fun audioOutputHealthy(now:Long):Boolean {
        val selected=selectedAudio()?:return false
        return selected.selection==lastSelectedAudio && pendingAudioChoice==null && player.audioDecoderCounters===lastAudioDecoder &&
            (manualAudioSelection||selected.kind.automatic) && audioHealth.isFreshlyHealthy(now)
    }
    private fun checkVideoHealth(){
        val now=SystemClock.elapsedRealtime();val pos=player.currentPosition.coerceAtLeast(0)
        if(pos+1500<lastSamplePosition){resetHealthGrace()}
        else if(pos>lastSamplePosition+250L){lastPositionAdvanceAt=now;lastSamplePosition=pos}
        val rendered=player.videoDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}?:-1
        if(lastRenderedFrames>=0 && rendered>lastRenderedFrames){
            lastVideoFrameAt=now
            if(!firstFrameSeen){firstFrameSeen=true;firstFrameAt=now;firstFrameCount=lastRenderedFrames}
        }
        if(lastRenderedFrames>=0&&rendered>=0&&rendered<lastRenderedFrames){
            // Decoder was recreated; the previous renderer's counts cannot verify this one.
            firstFrameSeen=false;firstFrameAt=0L;firstFrameCount=-1;lastVideoFrameAt=now;sourceLoadedAt=now
        }
        lastRenderedFrames=rendered
        val videoTrack=player.currentTracks.groups.any{g->g.type==C.TRACK_TYPE_VIDEO && (0 until g.length).any{g.isTrackSelected(it)}}
        val audioTrack=selectedAudio()
        val audioDecoder=player.audioDecoderCounters
        if(lastSelectedAudio!=audioTrack?.selection || lastAudioDecoder!==audioDecoder){
            lastSelectedAudio=audioTrack?.selection;lastAudioDecoder=audioDecoder;audioHealth.reset()
        }
        if(pendingAudioChoice!=null&&pendingAudioChoice==audioTrack?.selection)pendingAudioChoice=null
        else if(pendingAudioChoice!=null&&now-audioChoiceRequestedAt>=CinemaAudioHealthMonitor.GRACE_MS){
            if(ensureEnglishAudio(player.currentTracks))return
        }
        val active=foreground&&player.isPlaying&&player.playbackState==Player.STATE_READY&&!seeking&&menu.visibility!=View.VISIBLE
        val progressFresh=lastPositionAdvanceAt>0L&&now-lastPositionAdvanceAt<=CinemaHealthPolicy.PROGRESS_FRESH_MS
        val audioDecision=audioHealth.sample(now,active,progressFresh,audioTrack?.kind,audioRenderedBuffers(),manualAudioSelection)
        val decision=cinemaPolicy.decide(CinemaVideoSnapshot(foreground,player.isPlaying,player.playbackState==Player.STATE_BUFFERING,true,videoTrack,audioTrack!=null,pos,now,sourceLoadedAt,lastVideoFrameAt,lastPositionAdvanceAt,firstFrameSeen,rendered,seeking))
        // Do not record success merely because video frames are advancing. Both renderer
        // outputs must be current, and automatic audio must not be commentary/description.
        if(active && videoTrack && picture.black(video.videoSurfaceView,now)){
            diagnosis="Sustained black video"
            if(setting("nexusAutoVideoRecovery","on")=="on" && !recoveryExhausted && !lookupPending)
                recoverVideo(diagnosis,preferAlternate=true)
            else setNexusStatus(diagnosis+" · Check Sources",true)
            return
        }
        if(active && videoOutputHealthy(now) && audioOutputHealthy(now)){
            if(!currentSourceConfirmed){
                currentSourceConfirmed=true
                recordSourceResult(true)
                e.db.asProfile(viewer){e.db.write("ui","successfulInstance",source.owner)}
                diagnosis=when {
                    manualAudioSelection->"Video + audio output verified · manual track"
                    audioTrack?.kind==CinemaAudioKind.ENGLISH->"Video + English audio output verified"
                    else->"Video + audio output verified · language unlabelled"
                }
                recoveryInProgress=false;recoveryExhausted=false
                if(::nexusStatus.isInitialized&&nexusStatus.visibility==View.VISIBLE)setNexusStatus(diagnosis,true,restoreControls=false)
            }
            return
        }
        if(!active)return
        if(menu.visibility==View.VISIBLE)return // Do not override an active user source/audio menu.
        if(decision in listOf(CinemaVideoDecision.MISSING_VIDEO,CinemaVideoDecision.FIRST_FRAME_TIMEOUT,CinemaVideoDecision.FRAME_STALL)){
            diagnosis=when(decision){CinemaVideoDecision.MISSING_VIDEO->"Video track missing";CinemaVideoDecision.FIRST_FRAME_TIMEOUT->"Video frames not rendering";else->"Video frames stalled"}
            if(NexusMasterGate.isOperational(this) && setting("nexusAutoVideoRecovery","on")=="on") recoverVideo(diagnosis,preferAlternate=true)
            else if(!recoveryInProgress){recoveryInProgress=true;setNexusStatus(diagnosis+" · Check Sources",true)}
            return
        }
        if(!audioDecision.failure || !videoTrack)return
        diagnosis=when(audioDecision){
            CinemaAudioDecision.MISSING_AUDIO->"No supported audio track"
            CinemaAudioDecision.SECONDARY_AUDIO->"Narration or commentary track"
            CinemaAudioDecision.FOREIGN_AUDIO->"No normal English audio selected"
            else->"Audio output stalled"
        }
        if(setting("nexusAutoVideoRecovery","on")!="on"){
            if(!recoveryInProgress){recoveryInProgress=true;setNexusStatus(diagnosis+" · Check Sources",true)}
            return
        }
        if(lookupPending||recoveryExhausted)return
        // Try another compatible standard track in the same source before spending a
        // source-switch budget. Do not loop through the failed tracks again.
        if(ensureEnglishAudio(player.currentTracks,tryAnother=true)){
            setNexusStatus("Correcting audio · checking another track",true);return
        }
        recoverVideo(diagnosis,preferAlternate=true,allowDecoderRetry=audioDecision==CinemaAudioDecision.AUDIO_OUTPUT_STALL)
    }
    private fun resetAutoFailover(){
        sourceFailoverCount=0;sourceLookupAttempts=0;lookupPending=false;lastRecoveryAt=0L;recoveryExhausted=false
        alternateQueue.clear();attemptedSourceKeys.clear();failedSourceUrls.clear()
    }
    /** Per-profile, device-local, hashed reliability history. Never persist URLs or headers. */
    private fun previousSourceScore(key:String,stored:JSONObject):Int {
        if(key.isEmpty())return 0
        val row=stored.optJSONObject(key)?:return 0
        val recordedAt=row.optLong("at",0)
        if(System.currentTimeMillis()-recordedAt>30L*24*60*60*1000)return 0
        return (row.optInt("success",0)*18-row.optInt("failure",0)*45).coerceIn(-140,140)
    }
    private fun recordSourceResult(success:Boolean){
        if(success && currentSourceConfirmed.not())return
        if(!success && currentFailureRecorded)return
        if(!success)currentFailureRecorded=true
        val key=CinemaAutoFailoverPolicy.sourceKey(source.url)
        if(key.isEmpty())return
        val profile=viewer
        saveIo.execute{runCatching{e.db.asProfile(profile){
            val stored=runCatching{JSONObject(setting("nexusVideoSourceScores","{}"))}.getOrDefault(JSONObject())
            val now=System.currentTimeMillis()
            // Prune old records and keep no more than 64 recent entries.
            val ordered=stored.keys().asSequence().mapNotNull{k->stored.optJSONObject(k)?.let{k to it}}.filter{now-it.second.optLong("at",0)<30L*24*60*60*1000}.sortedByDescending{it.second.optLong("at",0)}.take(63).toList()
            val updated=JSONObject()
            for((k,row) in ordered)if(k!=key)updated.put(k,row)
            val existing=stored.optJSONObject(key)?:JSONObject()
            val good=(existing.optInt("success",0)+if(success)1 else 0).coerceAtMost(20)
            val bad=(existing.optInt("failure",0)+if(success)0 else 1).coerceAtMost(20)
            updated.put(key,JSONObject().put("success",good).put("failure",bad).put("at",now))
            e.db.write("ui","nexusVideoSourceScores",updated.toString())
        }}}
    }
    private fun enqueueAlternatives(rows:List<JSONObject>){
        if(!NexusMasterGate.isOperational(this))return
        val currentKey=CinemaAutoFailoverPolicy.sourceKey(source.url)
        val choices=rows.asSequence().filter{!it.optBoolean("external")&&it.optBoolean("full",true)}.mapNotNull{r->
            val src=e.sources[r.optString("token")]?:return@mapNotNull null
            val key=CinemaAutoFailoverPolicy.sourceKey(src.url)
            if(src.external||key.isEmpty()||key==currentKey||src.url==source.url||key in attemptedSourceKeys||src.url in failedSourceUrls)return@mapNotNull null
            Alternate(src,r.optString("name"),r.optString("description"),key)
        }.toList()
        val history=runCatching{JSONObject(setting("nexusVideoSourceScores","{}"))}.getOrDefault(JSONObject())
        val ranked=(alternateQueue.toList()+choices).distinctBy{it.key}
            .filter{it.key!=currentKey&&it.key !in attemptedSourceKeys&&it.source.url !in failedSourceUrls}
            .sortedByDescending{CinemaAutoFailoverPolicy.candidateScore(it.title,it.description,previousSourceScore(it.key,history))}
            .take(CinemaAutoFailoverPolicy.MAX_RETAINED_ALTERNATES)
        alternateQueue.clear();ranked.forEach{alternateQueue.addLast(it)}
    }
    private fun retryCurrentDecoder(reason:String,position:Long):Boolean{
        if(rendererRecoveryCount>=1)return false
        val current=player.currentMediaItem?:return false
        rendererRecoveryCount++
        val now=SystemClock.elapsedRealtime();lastRecoveryAt=now
        diagnosis=reason+" · decoder retry"
        setNexusStatus("Recovering playback · retrying decoder",true)
        sourceLoadedAt=now;lastVideoFrameAt=now;lastPositionAdvanceAt=0L;lastSamplePosition=position
        firstFrameSeen=false;firstFrameAt=0;firstFrameCount=-1;lastRenderedFrames=-1
        audioHealth.reset();lastAudioDecoder=null;pendingAudioChoice=null
        player.setMediaItem(current,position);player.prepare();player.playWhenReady=true
        return true
    }
    private fun recoverVideo(reason:String,preferAlternate:Boolean=false,allowDecoderRetry:Boolean=true,forceSwitch:Boolean=false):Boolean{
        if(!NexusMasterGate.isOperational(this))return false
        val now=SystemClock.elapsedRealtime()
        if(!foreground||isFinishing||(!forceSwitch&&recoveryExhausted)||now-lastRecoveryAt<CinemaAutoFailoverPolicy.RECOVERY_COOLDOWN_MS)return false
        if(lookupPending)return true
        lastRecoveryAt=now;recoveryInProgress=true
        val resume=player.currentPosition.coerceAtLeast(0)
        // For a confirmed black-screen symptom, use a matched alternate first instead of
        // waiting through a second first-frame grace on the same stream.
        if(allowDecoderRetry && !preferAlternate && retryCurrentDecoder(reason,resume))return true
        if(setting("nexusAutoSourceFailover","on")=="on"){
            if(CinemaAutoFailoverPolicy.canSwitch(true,sourceFailoverCount,false)){
                recordSourceResult(false)
                val failedKey=CinemaAutoFailoverPolicy.sourceKey(source.url)
                if(failedKey.isNotEmpty())attemptedSourceKeys.add(failedKey)
                failedSourceUrls.add(source.url)
                if(playQueuedAlternative(resume))return true
                if(CinemaAutoFailoverPolicy.canLookUp(sourceLookupAttempts)){
                    findSafeAlternative(resume,allowDecoderRetry,forceSwitch)
                    return true
                }
            }
        }
        if(allowDecoderRetry&&retryCurrentDecoder(reason,resume))return true
        recordSourceResult(false);recoveryExhausted=true
        diagnosis=reason+" · recovery unavailable"
        setNexusStatus("No working alternative yet · Sources for manual options",true)
        return false
    }
    private fun playQueuedAlternative(position:Long):Boolean{
        while(alternateQueue.isNotEmpty() && sourceFailoverCount<CinemaAutoFailoverPolicy.MAX_SOURCE_SWITCHES){
            val next=alternateQueue.removeFirst()
            if(next.key in attemptedSourceKeys || next.source.url in failedSourceUrls)continue
            attemptedSourceKeys.add(next.key)
            sourceFailoverCount++
            setNexusStatus("Trying alternative ${sourceFailoverCount}/${CinemaAutoFailoverPolicy.MAX_SOURCE_SWITCHES} · verifying audio and video",true)
            // Preserve source/session attempt budgets. Don't claim success before frames render.
            loadSource(next.source,position,automaticFailover=true)
            return true
        }
        return false
    }
    private fun findSafeAlternative(position:Long,allowDecoderRetry:Boolean,forceSwitch:Boolean){
        val g=generation;val m=JSONObject(item.toString());val id=media
        sourceLookupAttempts++;lookupPending=true
        val force=sourceLookupAttempts>1
        setNexusStatus("Finding another compatible source · preserving playback",true)
        val episodesNow=if(type=="series")episodes().singleOrNull{it.clean("id")==id} else null
        pool.execute{
            if(!NexusMasterGate.isOperational(e.ctx)){runOnUiThread{if(g==generation)lookupPending=false};return@execute}
            val found=runCatching{e.db.asProfile(viewer){e.playback.find(m,episodesNow,id,force)}}.getOrNull()
            val candidates=arrayObjects(found?.optJSONArray("items"))
            runOnUiThread{
                if(isDestroyed||isFinishing||g!=generation)return@runOnUiThread
                lookupPending=false
                if(!foreground||!NexusMasterGate.isOperational(this)||!player.playWhenReady||seeking||menu.visibility==View.VISIBLE)return@runOnUiThread
                enqueueAlternatives(candidates)
                val now=SystemClock.elapsedRealtime()
                // Moving pictures alone must never cancel recovery from missing/broken audio.
                val healthyAgain=!forceSwitch&&videoOutputHealthy(now)&&audioOutputHealthy(now)
                if(healthyAgain){recoveryInProgress=false;setNexusStatus("Audio and video output restored",true);return@runOnUiThread}
                val resume=player.currentPosition.coerceAtLeast(0).takeIf{ready}?:position
                if(!playQueuedAlternative(resume)){
                    if(CinemaAutoFailoverPolicy.canLookUp(sourceLookupAttempts))findSafeAlternative(resume,allowDecoderRetry,forceSwitch)
                    else if(!allowDecoderRetry||!retryCurrentDecoder("No alternate source",resume)){recoveryExhausted=true;diagnosis="No alternative with verified audio and video";setNexusStatus("No available alternative · choose Sources",true)}
                }
            }
        }
    }
    private fun deadline(){if(!::menu.isInitialized)return;main.removeCallbacks(hide);if(player.playWhenReady&&!seeking&&menu.visibility!=View.VISIBLE)main.postDelayed(hide,controlTimeoutMs)}
    private fun reveal(){if(castAway){com.niteowltv.player.LinkButton.client(this)?.open(this,-1);return};if(!::overlay.isInitialized)return;val hidden=overlay.visibility!=View.VISIBLE;overlay.visibility=View.VISIBLE;if(hidden&&BuildConfig.TELEVISION)(focusBefore?.takeIf{it.isShown}?:play).requestFocus();deadline()}
    private fun hideControls(){if(menu.visibility==View.VISIBLE)return;focusBefore=currentFocus;overlay.visibility=View.GONE;screen.requestFocus();main.removeCallbacks(hide)}
    private var menuOrigin:View?=null
    private fun closeMenu(){
        count++;menu.visibility=View.GONE;menu.removeAllViews()
        overlay.descendantFocusability=ViewGroup.FOCUS_AFTER_DESCENDANTS
        reveal()
        if(BuildConfig.TELEVISION)(menuOrigin?.takeIf{it.isShown && it.isEnabled}?:play).requestFocus()
        menuOrigin=null
    }
    private fun options(name:String,values:List<Pair<String,()->Unit>>){
        reveal();main.removeCallbacks(hide)
        if(menu.visibility!=View.VISIBLE)menuOrigin=overlay.findFocus()
        overlay.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
        menu.removeAllViews();menu.visibility=View.VISIBLE;menu.addView(text(name,20))
        val scroll=ScrollView(this);val list=LinearLayout(this);list.orientation=LinearLayout.VERTICAL
        for((label,action) in values+("Close" to {})){val b=control(label){closeMenu();action()};list.addView(b,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)})}
        scroll.addView(list);menu.addView(scroll,LinearLayout.LayoutParams(-1,minOf(dp((values.size+1)*45),resources.displayMetrics.heightPixels*55/100)));list.getChildAt(0)?.requestFocus()
    }
    private fun more(){val opts=mutableListOf<Pair<String,()->Unit>>("Start over" to {player.seekTo(0)},"Playback speed" to {options("Playback speed",listOf(.5f,.75f,1f,1.25f,1.5f,2f).map{it.toString()+"×" to {player.setPlaybackSpeed(it)}})},"Aspect ratio" to {options("Aspect ratio",listOf("Original" to {video.resizeMode=AspectRatioFrameLayout.RESIZE_MODE_FIT},"Zoom" to {video.resizeMode=AspectRatioFrameLayout.RESIZE_MODE_ZOOM}))},"Subtitle appearance" to {captions()},"Playback information" to {info()},"Watchlist" to {toggleList()})
        opts+="NEXUS playback diagnostics" to {options("NEXUS Cinema Pro · "+diagnosis,listOf(
            "Video engine · Media3 ExoPlayer" to {info()},
            "Rendered video frames: "+(player.videoDecoderCounters?.renderedOutputBufferCount?:0) to {info()},
            "Rendered audio buffers: "+audioRenderedBuffers().coerceAtLeast(0) to {info()},
            "Automatically switched sources: "+sourceFailoverCount to {info()},
            "Try next compatible source" to {rendererRecoveryCount=1;lastRecoveryAt=0;recoveryExhausted=false;recoverVideo("Manual source recovery",preferAlternate=true,allowDecoderRetry=false,forceSwitch=true)},
            "Retry video decoder" to {rendererRecoveryCount=0;lastRecoveryAt=0;recoveryExhausted=false;recoverVideo("Manual video repair")}
        ))}
        opts+=("Auto video recovery: "+setting("nexusAutoVideoRecovery","on")) to {val new=if(setting("nexusAutoVideoRecovery","on")=="on")"off" else "on";e.db.asProfile(viewer){e.db.write("ui","nexusAutoVideoRecovery",new)};more()}
        opts+=("Auto source failover: "+setting("nexusAutoSourceFailover","on")) to {val new=if(setting("nexusAutoSourceFailover","on")=="on")"off" else "on";e.db.asProfile(viewer){e.db.write("ui","nexusAutoSourceFailover",new)};more()}
        if(adjacent(-1)!=null)opts+="Previous episode" to {episode(adjacent(-1)!!)};if(adjacent(1)!=null)opts+="Next episode" to {episode(adjacent(1)!!)};options("Playback options",opts)
    }
    private fun tracks(type:Int){val opts=mutableListOf<Pair<String,()->Unit>>()
        fun select(o:TrackSelectionOverride?,off:Boolean){
            if(type==C.TRACK_TYPE_AUDIO){manualAudioSelection=o!=null;pendingAudioChoice=null;failedAudioTracks.clear();audioHealth.reset();recoveryExhausted=false}
            val b=player.trackSelectionParameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type,off)
            if(type==C.TRACK_TYPE_AUDIO&&o==null)b.setPreferredAudioLanguage(preferredAudioLanguage())
            o?.let{b.setOverrideForType(it)};player.trackSelectionParameters=b.build()
            if(type==C.TRACK_TYPE_AUDIO&&o==null)ensureEnglishAudio(player.currentTracks)
        }
        opts+="Automatic" to {select(null,false)};if(type==C.TRACK_TYPE_TEXT)opts+="Off" to {select(null,true)}
        for(g in player.currentTracks.groups.filter{it.type==type})for(i in 0 until g.length)if(g.isTrackSupported(i)){val f=g.getTrackFormat(i);val label=listOfNotNull(f.label,f.language,f.sampleMimeType?.substringAfter('/'),f.channelCount.takeIf{it>0}?.let{it.toString()+" ch"}).distinct().joinToString(" · ");opts+=(label.ifBlank{"Track "+(i+1)}) to {select(TrackSelectionOverride(g.mediaTrackGroup,listOf(i)),false)}}
        options(if(type==C.TRACK_TYPE_AUDIO)"Audio tracks" else "Subtitles",opts)
    }
    private fun captions(){options("Subtitle appearance",listOf("Small","Medium","Large","White","Warm ivory","Dark backing","Clear backing").map{label->label to {e.db.write("ui",when(label){"Small","Medium","Large"->"captionSize";"White","Warm ivory"->"captionColor";else->"captionBack"},label);applyCaptions()}})}
    private fun applyCaptions(){val v=video.subtitleView?:return;v.setApplyEmbeddedStyles(false);v.setFractionalTextSize(when(setting("captionSize","Medium")){"Small"->.038f;"Large"->.071f;else->.0533f});v.setStyle(CaptionStyleCompat(if(setting("captionColor","White")=="White")Color.WHITE else 0xffffe8c1.toInt(),if(setting("captionBack","Dark backing")=="Dark backing")0x99000000.toInt() else Color.TRANSPARENT,Color.TRANSPARENT,CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,Color.BLACK,null))}
    private fun info(){val fields=mutableListOf<String>();for(g in player.currentTracks.groups)for(i in 0 until g.length)if(g.isTrackSelected(i)){
        val f=g.getTrackFormat(i);if(f.width>0&&f.height>0)fields+=f.width.toString()+" × "+f.height;f.sampleMimeType?.let{fields+=it};f.codecs?.let{fields+=it};val transfer=f.colorInfo?.colorTransfer;if(transfer==C.COLOR_TRANSFER_ST2084)fields+="PQ transfer";if(transfer==C.COLOR_TRANSFER_HLG)fields+="HLG";if(f.sampleMimeType==MimeTypes.VIDEO_DOLBY_VISION)fields+="Dolby Vision";if(f.sampleMimeType==MimeTypes.AUDIO_E_AC3_JOC)fields+="Dolby Atmos · E-AC-3 JOC";if(f.channelCount>0)fields+=f.channelCount.toString()+" audio channels";if(f.language!=null)fields+=f.language!!
    };options(fields.distinct().joinToString("  ·  ").ifEmpty{"Waiting for track information"},emptyList())}
    private fun toggleList()=e.db.asProfile(viewer){toggleViewerList()}
    private fun toggleViewerList(){val rows=arrayObjects(JSONArray(setting("watchlist","[]"))).toMutableList();val has=rows.removeAll{it.optString("id")==item.optString("id")&&it.optString("type")==type};if(!has)rows.add(0,JSONObject(item.toString()));e.db.write("ui","watchlist",JSONArray(rows).toString());e.trakt.record(if(has)"list-remove" else "list-add",item);Toast.makeText(this,if(has)"Removed from Watchlist" else "Saved to Watchlist",Toast.LENGTH_SHORT).show()}
    private fun episodes()=arrayObjects(e.episodeQueue)
    private fun adjacent(by:Int):JSONObject?{val eps=episodes();val at=eps.indexOfFirst{it.optString("id")==media};return if(at>=0)eps.getOrNull(at+by)else null}
    private fun episodeMenu(){val eps=episodes();options("Seasons",eps.map{it.optInt("season")}.distinct().map{s->"Season "+s to {options("Season "+s,eps.filter{it.optInt("season")==s}.map{v->v.optInt("episode").toString()+". "+v.optString("title") to {episode(v)}})}})}
    private fun episode(v:JSONObject){val id=v.getString("id");val entryNew=item.getString("type")+"|"+item.getString("id")+"|"+id;val m=JSONObject(item.toString());m.put("entryKey",entryNew);m.put("episodeId",id);m.put("episodeTitle",v.clean("title"));m.put("episodeDate",v.clean("released").take(10));m.put("episodeLabel","S"+v.optInt("season")+" · E"+v.optInt("episode")+"  "+v.optString("title"));m.put("episodeSeason",v.optInt("season"));m.put("episodeNumber",v.optInt("episode"));m.remove("nextItem");val eps=episodes();eps.getOrNull(eps.indexOfFirst{it.optString("id")==id}+1)?.let{n->val next=JSONObject(m.toString());next.put("episodeId",n.clean("id"));next.put("episodeTitle",n.clean("title"));next.put("episodeDate",n.clean("released").take(10));next.put("episodeSeason",n.optInt("season"));next.put("episodeNumber",n.optInt("episode"));next.put("episodeLabel","Next · "+n.optString("title"));m.put("nextItem",next)};chooseSource(id,m,entryNew,false)}
    private fun chooseSource(id:String,m:JSONObject,ref:String,manual:Boolean){
        val g=++generation;lookupPending=false;options("Checking playback sources…",emptyList());val session=count
        pool.execute{if(isDestroyed||g!=generation)return@execute
            val found=runCatching{e.db.asProfile(viewer){e.playback.find(m,if(type=="series")episodes().singleOrNull{it.clean("id")==id} else null,id,manual)}}.getOrNull()
            val rows=arrayObjects(found?.optJSONArray("items")).filter{!it.optBoolean("external")&&it.optBoolean("full",true)}
            val issues=found?.optJSONArray("issues")
            val good=setting("successfulInstance","");val sorted=rows.sortedByDescending{it.optString("instance")==good}
            runOnUiThread{if(isDestroyed||isFinishing||g!=generation||session!=count)return@runOnUiThread
                fun use(r:JSONObject){val src=e.sources[r.optString("token")]?:return;resetAutoFailover();val pos=if(ref==entry)player.currentPosition else JSONObject(e.db.read("ui","progress:"+ref)?.second?:"{}").let{if(it.optBoolean("finished"))0L else it.optLong("position")};flushProgressAsync();scrobble("pause");entry=ref;media=id;item=m;nexusBucket=-1;nexusStarted=false;nexusEnded=false;nexusSession=java.util.UUID.randomUUID().toString();if(type=="series")e.db.write("ui","episode:"+type+"|"+item.optString("id"),obj("id" to id,"season" to item.optInt("episodeSeason")).toString());label();closeMenu();loadSource(src,pos);enqueueAlternatives(rows)}
                if(sorted.isEmpty())options(if(issues!=null&&issues.length()>0)issues.optString(0) else "No authorized internal source available",listOf("Refresh sources" to {chooseSource(id,m,ref,true)}))else if(!manual&&setting("sourceMode","auto")=="auto")use(sorted.first())else options("Choose source",sorted.map{r->listOf(r.optString("provider"),r.optString("name"),r.optString("description").take(85)).filter{it.isNotBlank()}.joinToString(" · ") to {use(r)}})
            }}
    }
    private fun countdown(){val ep=adjacent(1)?:return;val id=++count
        fun update(n:Int){if(id!=count||isFinishing||!foreground)return;if(n==0){closeMenu();episode(ep);return};options("Next in "+n+" s · "+ep.optString("title"),listOf("Play now" to {episode(ep)},"Cancel next episode" to {}));main.postDelayed({update(n-1)},1000)};update(8)
    }
    private var lastFlushedEntry=""
    private var lastFlushedPos=-1L
    private var lastFlushedEnded=false
    private fun flushProgressAsync(){
        if(castAway || !::player.isInitialized || !ready)return
        val pos=player.currentPosition.coerceAtLeast(0);val d=player.duration.coerceAtLeast(0);val fin=ended
        val ref=entry;val profile=viewer
        if(ref==lastFlushedEntry && fin==lastFlushedEnded && kotlin.math.abs(pos-lastFlushedPos)<1000L)return
        lastFlushedEntry=ref;lastFlushedPos=pos;lastFlushedEnded=fin;lastSaved=SystemClock.elapsedRealtime()
        item.put("position",pos);item.put("duration",d);item.put("finished",fin);item.put("at",System.currentTimeMillis());item.put("entryKey",ref)
        val snap=item.toString()
        if(d>0){val pct=(100.0*pos/d).toInt().coerceIn(0,100);val bucket=pct/10
            if(bucket!=nexusBucket || (fin&&!nexusEnded) || !nexusStarted){
                if(NexusMasterGate.isOperational(this))e.nexus.recordPlayback(profile,item,nexusSession,pct,fin,!nexusStarted)
                nexusBucket=bucket;nexusStarted=true;if(fin)nexusEnded=true
            }
        }
        if(!saveIo.isShutdown){
            runCatching{
                saveIo.execute{runCatching{e.db.asProfile(profile){
                    e.db.write("ui","progress:"+ref,snap)
                    synchronized(e){val keys=JSONArray(setting("progressIndex","[]"));val rest=(0 until keys.length()).map{keys.getString(it)}.filter{it!=ref};e.db.write("ui","progressIndex",JSONArray(listOf(ref)+rest).toString())}
                }}}
            }
        }
    }
    private fun saveAsync()=flushProgressAsync()
    private fun save()=flushProgressAsync()
    private fun saveProgress(position:Long=player.currentPosition.coerceAtLeast(0),d:Long=player.duration.coerceAtLeast(0)){if(!ready && !castAway)return;item.put("position",position);item.put("duration",d);item.put("finished",ended);item.put("at",System.currentTimeMillis());item.put("entryKey",entry);e.db.write("ui","progress:"+entry,item.toString());synchronized(e){val keys=JSONArray(setting("progressIndex","[]"));val rest=(0 until keys.length()).map{keys.getString(it)}.filter{it!=entry};e.db.write("ui","progressIndex",JSONArray(listOf(entry)+rest).toString())
        if(d>0){val pct=(100.0*position/d).toInt().coerceIn(0,100);val bucket=pct/10
            if(bucket!=nexusBucket || (ended&&!nexusEnded) || !nexusStarted){
                if(NexusMasterGate.isOperational(this))e.nexus.recordPlayback(viewer,item,nexusSession,pct,ended,!nexusStarted)
                nexusBucket=bucket;nexusStarted=true;if(ended)nexusEnded=true
            }
        }
    }}
    private fun scrobble(action:String)=e.db.asProfile(viewer){sendScrobble(action)}
    private fun sendScrobble(action:String){if(player.duration<=0||lastScrobble==action)return;lastScrobble=action;e.trakt.record(action,item,100.0*player.currentPosition/player.duration)}
    override fun onBackPressed(){if(menu.visibility==View.VISIBLE)closeMenu() else if(overlay.visibility==View.VISIBLE)hideControls() else finish()}
    private var consumeUp=false
    override fun dispatchKeyEvent(event:KeyEvent):Boolean{
        if(::player.isInitialized&&event.keyCode in listOf(KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,KeyEvent.KEYCODE_MEDIA_REWIND,KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)){
            if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0){
                when(event.keyCode){
                    KeyEvent.KEYCODE_MEDIA_PAUSE->{player.pause();reveal()}
                    KeyEvent.KEYCODE_MEDIA_PLAY->player.play()
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE->if(player.playWhenReady){player.pause();reveal()}else player.play()
                    KeyEvent.KEYCODE_MEDIA_REWIND->player.seekBack()
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD->player.seekForward()
                }
            }
            return true
        }
        if(::overlay.isInitialized&&event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER)){
            if(event.action==KeyEvent.ACTION_UP&&consumeUp){consumeUp=false;return true}
            if(event.action==KeyEvent.ACTION_DOWN&&overlay.visibility!=View.VISIBLE){consumeUp=true;reveal();return true}
        }
        if(::overlay.isInitialized&&event.action==KeyEvent.ACTION_DOWN&&overlay.visibility==View.VISIBLE)deadline()
        return super.dispatchKeyEvent(event)
    }
    override fun onStart(){super.onStart();NexusMasterGate.onDemandOpened(this)}
    override fun onResume(){super.onResume();NexusMasterGate.onDemandOpened(this);foreground=true
        if(::player.isInitialized){
            resetHealthGrace()
            if(NexusMasterGate.isOperational(this)){
                if(initialSourceToken.isNotEmpty())enqueueAlternatives(e.db.asProfile(viewer){e.playback.retainedCandidates(item,media,initialSourceToken)})
                ensureEnglishAudio(player.currentTracks)
            }
            initialSourceToken=""
        }
    }
    override fun onPause(){
        foreground=false;NexusMasterGate.onDemandClosed(this,this);super.onPause()
    }
    override fun onStop(){NexusMasterGate.onDemandClosed(this,this);foreground=false;count++;generation++;lookupPending=false;if(::player.isInitialized){flushProgressAsync();player.pause()};super.onStop()}
    override fun finish(){if(::player.isInitialized)flushProgressAsync();setResult(RESULT_OK,Intent().putExtra("action","back").putExtra("entry",entry));super.finish()}
    override fun onDestroy(){generation++;main.removeCallbacksAndMessages(null);pool.shutdownNow();if(::player.isInitialized){flushProgressAsync();saveIo.shutdown();player.release()}else saveIo.shutdown();e.playing=false;RefreshReceiver.foreground(this);super.onDestroy()}
}
