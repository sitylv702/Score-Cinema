package com.niteowltv.player

import java.util.ArrayDeque
import java.util.WeakHashMap

/** Process-local, bounded counters. No provider URLs, station names, exception text or account identifiers. */
internal object GuardianActivity {
    enum class Signal(val title:String){
        SCORE("Score verification"), EVENT("Event verification"), EPG("Guide verification"),
        API("Provider error"), REJECT("Rejected broadcast"), EXPIRE("Expired status"),
        CONFLICT("Conflicting data"), CORRECT("Score correction"), BACKUP("Provider failover"),
        STALL("Playback interruption"), AUDIO("Audio decoder stalled"), DARK("Persistent black video"), MISSING("No video output"), VERIFIED("Video output confirmed"), LINK("Remote recovery attempted"),
        RECOVERED("Playback recovered"), FAILED("Recovery exhausted"), START("First frame"),
        ACTION("Notification action"), SWITCH("Game switched"), MISSED("Game switch unavailable"),
        RISK("Rapid buffer loss"),PROTECT("Reduced adaptive video bitrate"),RESTORE("Restored video bitrate limit"),
        BUFFER("Sustained rebuffer"),DIRECTOR("Director alert"),RETURN_GAME("Returned to game"),
        GRID("Director MultiView opened"),
        WARN("Progress stalled"), FREEZE("Video output stalled"), DROP("Dropped video frames"),
        SKIP("Skipped video buffers"), LATE("Late video frame batches"), UNDER("Audio underruns"),
        NET("Network or input errors"), DECODE("Decoder errors"), ALT("Alternate selected"),
        MICRO("Brief rebuffer"), REBUFFER("Rebuffer"),
        MANUAL("Unconfirmed feed inspected")
    }
    private val counts=mutableMapOf<Signal,Int>()
    private val last=mutableMapOf<Signal,Long>()
    private val history=ArrayDeque<Pair<Long,Signal>>()
    private val sessions=WeakHashMap<Any,String>()
    private val providers=linkedMapOf<String,Long>()
    private var recoveries=0L
    private var lastWarning:Long?=null
    @Synchronized fun warning(duration:Long){lastWarning=duration}
    private var totalRecovery=0L
    private var totalRebuffer=0L
    @Synchronized fun recovered(ms:Long){
        if(ms<0)return
        totalRecovery+=ms;recoveries++
        note(Signal.RECOVERED)
    }
    @Synchronized fun rebuffer(ms:Long){
        if(ms<=0)return
        totalRebuffer+=ms
        note(when{ms<1000->Signal.MICRO;ms<1800->Signal.REBUFFER;else->Signal.BUFFER})
    }
    private var first=0L
    private var compatibility=""
    @Synchronized fun session(owner:Any,role:String?){if(role==null)sessions.remove(owner) else sessions[owner]=role}
    @Synchronized fun compatibility(archive:Boolean){compatibility="Last channel • Provider archive "+(if(archive)"declared" else "not declared")}
    @Synchronized fun provider(name:String){providers[name]=System.currentTimeMillis()}
    @Synchronized fun note(signal:Signal,n:Int=1){
        if(n<=0)return
        val time=System.currentTimeMillis()
        counts[signal]=(counts[signal]?:0)+n
        val ago=time-(last.put(signal,time)?:0L)
        if(ago<2000)return
        history.addFirst(time to signal)
        if(history.size>48)history.removeLast()
    }
    @Synchronized fun frame(duration:Long){first=duration.coerceAtLeast(0);note(Signal.START)}
    @Synchronized fun clear(){lastWarning=null;recoveries=0;totalRecovery=0;totalRebuffer=0;ChannelHistory.clear();counts.clear();last.clear();history.clear();providers.clear();first=0;compatibility=""}
    @Synchronized fun describe():String=buildString{
        fun stamp(at:Long)=GameCalendar.format(at,"MMM d h:mm:ss a z")
        appendLine("Monitored sessions • "+sessions.size+" "+sessions.values.joinToString())
        appendLine("Configured • ESPN and promotion schedules")
        appendLine("Official cross-check and backup • NHL and MLB")
        providers.forEach{(name,time)->appendLine(name+" • "+stamp(time))}
        if(compatibility.isNotBlank())appendLine(compatibility)
        lastWarning?.let{appendLine("Last warning since observed progress • "+it+" ms")}
        if(recoveries>0)appendLine("Average recovery to first frame • "+totalRecovery/recoveries+" ms")
        if(totalRebuffer>0)appendLine("Measured rebuffer time • "+totalRebuffer+" ms")
        if(first>0)appendLine("Last first frame • $first ms")
        for((signal,n) in counts)appendLine(signal.title+" ×"+n+" • "+stamp(last.getValue(signal))+
            if(signal in listOf(Signal.SCORE,Signal.EVENT) && !GuardianPro.fresh(last.getValue(signal),System.currentTimeMillis()))" • stale" else "")
        if(history.isNotEmpty())appendLine("\nRecent activity")
        for((at,event) in history)appendLine(stamp(at)+"  "+event.title)
    }.trim()
}
