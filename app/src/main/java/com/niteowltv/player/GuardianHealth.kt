package com.niteowltv.player

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import java.util.WeakHashMap

/** Score only measured outcomes. Station keys are already hashes. Never persist a stream address. */
internal object ChannelHistory {
    private const val AGE=7*86400000L
    private const val MAX=256
    data class Entry(val at:Long,val startup:Long,val ok:Int,val errors:Int,val stalls:Int,val recovered:Int){
        fun rank()=(ok-3*errors-stalls+(if(startup>6000)-2 else 0)).coerceIn(-12,12)
        fun encode()=listOf(at,startup,ok,errors,stalls,recovered).joinToString(",")
    }
    private val rows=linkedMapOf<String,Entry>()
    private var prefs:android.content.SharedPreferences?=null
    private val hashed=Regex("[a-f0-9]{64}")
    @Synchronized fun open(ctx:Context){
        val p=ctx.applicationContext.getSharedPreferences("guardian-channel-health",0)
        if(p===prefs)return
        prefs=p;rows.clear()
        val editor=p.edit()
        for((key,v) in p.all){
            val parts=(v as? String)?.split(",")?.mapNotNull{it.toLongOrNull()}.orEmpty()
            if(parts.size==6 && hashed.matches(key) && System.currentTimeMillis()-parts[0] in 0..AGE && rows.size<MAX)
                rows[key]=Entry(parts[0],parts[1],parts[2].toInt(),parts[3].toInt(),parts[4].toInt(),parts[5].toInt())
            else editor.remove(key)
        }
        editor.apply()
    }
    @Synchronized fun get(key:String,now:Long=System.currentTimeMillis())=rows[key]?.takeIf{now-it.at in 0..AGE}
    fun bufferSeconds(key:String,configured:Int):Int{
        val recent=get(key)?:return configured
        val risk=recent.stalls>=2 || recent.errors>=2
        return if(risk && configured<25)minOf(25,configured+5) else configured
    }
    @Synchronized fun record(key:String,ms:Long?=null,error:Boolean=false,buffer:Boolean=false,recovered:Boolean=false){
        if(!hashed.matches(key) || prefs==null)return
        val now=System.currentTimeMillis()
        val old=get(key,now)?:Entry(now,0,0,0,0,0)
        val startup=when{ms==null->old.startup;old.startup==0L->ms;else->(3*old.startup+ms)/4}
        val scale=if(old.ok+old.errors+old.stalls>=40)2 else 1
        val next=Entry(now,startup,old.ok/scale+if(ms!=null)1 else 0,
            old.errors/scale+if(error)1 else 0,old.stalls/scale+if(buffer)1 else 0,old.recovered+if(recovered)1 else 0)
        val editor=prefs!!.edit()
        rows.remove(key)
        if(rows.size>=MAX)rows.minByOrNull{it.value.at}?.key?.let{rows.remove(it);editor.remove(it)}
        rows[key]=next;editor.putString(key,next.encode()).apply()
    }
    @Synchronized fun clear(){rows.clear();EventPriority.clear();prefs?.edit()?.clear()?.apply()}
    @Synchronized fun summary():String {
        val now=System.currentTimeMillis()
        val valid=rows.values.filter{now-it.at in 0..AGE}
        return "Channel history • "+valid.size+" recent • "+valid.count{it.rank()<=-3}+" with reliability warnings"
    }
}

/** Only act on sustained depletion after a measured healthy buffer, never on a normal low-latency start. */
internal class BufferTrend{
    private var last=0L
    private var peak=0L
    private var losses=0
    private var stable=0
    var reduced=false
        private set
    fun reset(){losses=0;stable=0;peak=0;last=0}
    fun retryProtection(){reduced=false;reset()}
    fun protect():Int{
        if(reduced)return 0
        reduced=true;stable=0
        return -1
    }
    fun sample(ms:Long,restoreAt:Long=8000L):Int{
        if(ms !in 0..180000L){reset();return 0}
        if(reduced){
            stable=if(ms>=restoreAt)stable+1 else 0
            if(stable>=8){reduced=false;reset();return 1}
            return 0
        }
        if(ms>=last || last-ms<300){peak=ms;losses=0}else losses++
        last=ms
        if(peak>=7000 && losses>=3 && ms<=2200){reduced=true;return -1}
        return 0
    }
}
/** Keep headroom for jitter. If even the floor exceeds the estimate, choose the floor. */
internal fun protectiveBitrate(rates:List<Int>,estimate:Long):Int?{
    if(estimate<=0)return rates.maxOrNull()
    val ceiling=estimate-estimate/5
    return rates.filter{it<=ceiling}.maxOrNull()?:rates.minOrNull()
}
internal class GuardianHealth(private val host:PlayerActivity){
    // Listener data belongs to one decoder only. Do not hold a player or activity in these samples.
    private class Sample(val key:String,val restoreAt:Long):AnalyticsListener{
        val trend=BufferTrend()
        var limit:Int?=null
        var before=Int.MAX_VALUE
        var buffering:Long?=null
        var warned=0L
        var active=true
        var started=false
        var seeking=false
        var suspect=false
        var lastSkipped:Int?=null
        var lastTrend=0L
        var late=0
        var recentDrops=0
        var pressureUntil=0L
        var bps=0L
        var shortBuffers=0
        var lastBufferEnd=0L
        var slowSamples=0
        private var height=0
        private var rate=0f
        override fun onVideoInputFormatChanged(eventTime:EventTime,format:androidx.media3.common.Format,
                                               decoderReuseEvaluation:androidx.media3.exoplayer.DecoderReuseEvaluation?){
            if(!active)return
            height=format.height;rate=format.frameRate
            EventPriority.observe(key,height,rate,recentDrops>=2)
        }
        override fun onIsPlayingChanged(eventTime:EventTime,isPlaying:Boolean){
            if(active && isPlaying){started=true;seeking=false}
        }
        override fun onPositionDiscontinuity(eventTime:EventTime,oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int){
            if(reason==Player.DISCONTINUITY_REASON_SEEK || reason==Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT){
                buffering=null;seeking=true;lastSkipped=null;trend.reset()
            }
        }
        override fun onPlaybackStateChanged(eventTime:EventTime,state:Int){
            if(!active)return
            if(state==Player.STATE_BUFFERING){
                if(started && !seeking && buffering==null)buffering=eventTime.realtimeMs
            }else{
                finishBuffer(eventTime.realtimeMs)
                if(state==Player.STATE_READY)seeking=false
            }
        }
        fun finishBuffer(now:Long){
            val elapsed=now-(buffering?:return)
            buffering=null
            GuardianActivity.rebuffer(elapsed)
            if(elapsed>=150){
                shortBuffers=if(now-lastBufferEnd in 1..18000L)shortBuffers+1 else 1
                lastBufferEnd=now
                if(elapsed>=650 || shortBuffers>=2)PlaybackBudget.defer()
            }
            if(elapsed>=1000L)ChannelHistory.record(key,buffer=true)
        }
        override fun onDroppedVideoFrames(eventTime:EventTime,droppedFrames:Int,elapsedMs:Long){
            if(!active || !started || seeking)return
            GuardianActivity.note(GuardianActivity.Signal.DROP,droppedFrames)
            if(droppedFrames>=8 && elapsedMs in 1..3000L){
                if(eventTime.realtimeMs<=pressureUntil)recentDrops++ else recentDrops=1
                pressureUntil=eventTime.realtimeMs+4500
                if(recentDrops==2)EventPriority.observe(key,height,rate,true)
            }
        }
        override fun onAudioUnderrun(eventTime:EventTime,bufferSize:Int,bufferSizeMs:Long,elapsedSinceLastFeedMs:Long){
            if(active && started && !seeking){
                GuardianActivity.note(GuardianActivity.Signal.UNDER)
                PlaybackBudget.defer(2000)
            }
        }
        override fun onVideoFrameProcessingOffset(eventTime:EventTime,totalProcessingOffsetUs:Long,frameCount:Int){
            if(!active || !started || seeking || frameCount<12)return
            // Late output is evidence of render pressure, not proof of audio/video clock drift.
            late=if(totalProcessingOffsetUs/frameCount < -40000L)late+1 else 0
            if(late==2)GuardianActivity.note(GuardianActivity.Signal.LATE)
        }
        override fun onBandwidthEstimate(eventTime:EventTime,totalLoadTimeMs:Int,totalBytesLoaded:Long,bitrateEstimate:Long){
            if(active && totalLoadTimeMs>0 && totalBytesLoaded>0)bps=bitrateEstimate
        }
        override fun onPlayerError(eventTime:EventTime,error:androidx.media3.common.PlaybackException){
            if(!active)return
            when(error.errorCode){
                in 2000..2999->GuardianActivity.note(GuardianActivity.Signal.NET)
                in 4000..4999->GuardianActivity.note(GuardianActivity.Signal.DECODE)
            }
        }
    }
    private val samples=WeakHashMap<ExoPlayer,Sample>()
    fun start(ex:ExoPlayer,s:Station,bufferSeconds:Int=15){
        ChannelHistory.open(host)
        stop(ex)
        // A pane configured for four seconds can never accumulate eight seconds of headroom.
        samples[ex]=Sample(s.key,(bufferSeconds*800L).coerceIn(3000L,8000L)).also{ex.addAnalyticsListener(it)}
    }
    private fun restore(ex:ExoPlayer,s:Sample){
        val current=ex.trackSelectionParameters
        if(s.limit==current.maxVideoBitrate){
            ex.trackSelectionParameters=current.buildUpon().setMaxVideoBitrate(s.before).build()
            GuardianActivity.note(GuardianActivity.Signal.RESTORE)
        }
        s.limit=null
    }
    fun stop(ex:ExoPlayer){samples.remove(ex)?.let{
        it.active=false
        ex.removeAnalyticsListener(it)
        it.finishBuffer(SystemClock.elapsedRealtime())
        restore(ex,it)
    }}
    fun tick(ex:ExoPlayer,now:Long=SystemClock.elapsedRealtime(),suspect:Boolean=false){
        val s=samples[ex]?:return
        if(!host.pref.getBoolean("guardian-pro-recovery",true)){stop(ex);return}
        if(!ex.playWhenReady || ex.playbackSuppressionReason!=Player.PLAYBACK_SUPPRESSION_REASON_NONE || ex.isPlayingAd){
            s.trend.reset();s.buffering=null;s.suspect=false;return
        }
        if(ex.isPlaying){
            s.started=true;s.seeking=false
            val skipped=ex.videoDecoderCounters?.skippedOutputBufferCount
            if(skipped!=null){
                s.lastSkipped?.let{GuardianActivity.note(GuardianActivity.Signal.SKIP,skipped-it)}
                s.lastSkipped=skipped
            }
        }
        PlaybackBudget.sample(host,now)
        val warning=suspect && !s.suspect
        s.suspect=suspect
        if(warning)GuardianActivity.note(GuardianActivity.Signal.WARN)
        if(!warning && (!ex.isPlaying || now-s.lastTrend<1800))return
        s.lastTrend=now
        val pressure=s.recentDrops>=2 && now<=s.pressureUntil
        val low=ex.totalBufferedDuration
        if(pressure || warning || s.started && low<1100L && ex.isCurrentMediaItemLive)PlaybackBudget.defer()
        val rate=ex.videoFormat?.bitrate?:0
        val starved=rate>0 && s.bps in 1L..rate.toLong() && low<=2500L
        s.slowSamples=if(starved)s.slowSamples+1 else 0
        val repeated=s.shortBuffers>=2 && now-s.lastBufferEnd in 0..18000L && low<2200L
        val decision=when{
            pressure || warning && low<=2200L || repeated || s.slowSamples>=2 ->s.trend.protect()
            else->s.trend.sample(low,s.restoreAt)
        }
        when(decision){
            1->restore(ex,s)
            -1->{
                // A missing format or a manual override is not a successful downshift.
                if(s.warned!=0L && now-s.warned<60000L)return s.trend.retryProtection()
                val t=ex.trackSelectionParameters
                if(t.overrides.keys.any{it.type==C.TRACK_TYPE_VIDEO})return s.trend.retryProtection()
                val current=rate.takeIf{it>0}?:return s.trend.retryProtection()
                val group=ex.currentTracks.groups.firstOrNull{it.type==C.TRACK_TYPE_VIDEO && it.isAdaptiveSupported && it.isSelected}?:return s.trend.retryProtection()
                val choices=(0 until group.length).filter{group.isTrackSupported(it)}.map{group.getTrackFormat(it)}
                    .filter{it.bitrate>0 && it.bitrate<current && it.bitrate<t.maxVideoBitrate}
                val reduced=if(pressure)choices.filter{it.height<=1080}.ifEmpty{choices} else choices
                val target=protectiveBitrate(reduced.map{it.bitrate},s.bps)?:return s.trend.retryProtection()
                s.warned=now
                if(!pressure && !warning)GuardianActivity.note(GuardianActivity.Signal.RISK)
                s.before=t.maxVideoBitrate;s.limit=target
                ex.trackSelectionParameters=t.buildUpon().setMaxVideoBitrate(target).build()
                GuardianActivity.note(GuardianActivity.Signal.PROTECT)
            }
        }
    }
    private fun network():String?=runCatching{
        val manager=host.getSystemService(android.net.ConnectivityManager::class.java)
        val caps=manager.getNetworkCapabilities(manager.activeNetwork)?:return@runCatching null
        val kind=when{
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)->"VPN"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)->"Ethernet"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)->"Wi-Fi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)->"Mobile"
            else->"Connected"
        }
        "Network • "+kind+if(manager.isActiveNetworkMetered)" • metered" else ""
    }.getOrNull()
    fun report():String{
        val runtime=Runtime.getRuntime()
        val heap=(runtime.totalMemory()-runtime.freeMemory())/1048576
        val source=host.sources.getOrNull(host.active)
        val cap=source?.playbackLimit(host.lineup.simultaneousStreams)
        val ex=host.player
        return buildList{
            add(ChannelHistory.summary())
            for((p,s) in samples){
                val state=when{
                    p.playerError!=null->"Error"
                    !p.playWhenReady->"Paused"
                    s.suspect->"Stalled"
                    p.playbackState==Player.STATE_BUFFERING->"Buffering"
                    p.isPlaying->if(s.limit!=null)"Playing • protected" else "Playing"
                    else->"Waiting"
                }
                add(state+" • buffer "+p.totalBufferedDuration.coerceAtLeast(0)+" ms"+
                    if(s.bps>0)" • bandwidth estimate "+s.bps/1000+" kbps" else "")
            }
            network()?.let{add(it)}
            add("App memory • "+heap+" MiB of "+runtime.maxMemory()/1048576+" MiB")
            if(source!=null)add("Local connections • "+Connections.count(source.reservationKey())+if(cap!=null && cap<Int.MAX_VALUE)" of "+cap else " • limit unknown")
            if(ex!=null){
                add("Playback buffer • "+ex.totalBufferedDuration.coerceAtLeast(0)/1000+" seconds")
                ex.videoFormat?.colorInfo?.let{c->
                    val space=when(c.colorSpace){1->"BT.709";2->"BT.601";6->"BT.2020";else->"unknown space"}
                    val range=when(c.colorRange){1->"full";2->"limited";else->"unknown range"}
                    val transfer=when(c.colorTransfer){3->"SDR";6->"PQ";7->"HLG";else->"unknown transfer"}
                    add("Stream color metadata • "+space+" · "+range+" · "+transfer)
                }
                val rate=ex.videoFormat?.bitrate?:-1
                if(rate>0)add("Video track • "+rate/1000+" kbps")
                val entry=samples[ex]?.key?.let{ChannelHistory.get(it)}
                if(entry!=null){
                    if(entry.startup>0)add("Typical startup • "+entry.startup+" ms")
                    add("Recent samples • "+entry.errors+" failures • "+entry.stalls+" stalls • "+entry.recovered+" recoveries")
                }
            }
        }.joinToString("\n")
    }
}
