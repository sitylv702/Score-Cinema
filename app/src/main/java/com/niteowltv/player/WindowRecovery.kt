package com.niteowltv.player

/** All times are monotonic. Each live player owns its own progress sample and retry budget. */
internal class WindowRecovery {
    private var audioCount:Int?=null
    private var audioAt=0L
    private var dark=0
    private var sampling=false
    private var sampleBitmap:android.graphics.Bitmap?=null
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val pixelBuf=IntArray(96)
    private fun surfaceReady(surface:android.view.SurfaceView?):Boolean =
        surface!=null && surface.isAttachedToWindow && surface.width>0 && surface.height>0 && surface.holder.surface.isValid
    private fun reusableSample():android.graphics.Bitmap{
        val existing=sampleBitmap
        if(existing!=null && !existing.isRecycled)return existing
        return android.graphics.Bitmap.createBitmap(12,8,android.graphics.Bitmap.Config.ARGB_8888).also{sampleBitmap=it}
    }
    /** Count decoded output, never loudness. A quiet soundtrack still produces audio buffers. */
    fun audio(now:Long,count:Int?,playing:Boolean):Boolean{
        if(!playing || count==null || count<=0 || count!=audioCount){
            audioAt=now;audioCount=count?.takeIf{playing && it>0};dark=0;return false
        }
        return now-audioAt>=14000L
    }
    fun inspect(surface:android.view.SurfaceView?,now:Long){
        if(audioCount==null || now-audioAt<6000 || sampling || !surfaceReady(surface))return
        sampling=true
        val sample=try{reusableSample()}catch(_:RuntimeException){sampling=false;return}
        runCatching{android.view.PixelCopy.request(surface!!,sample,{result->
            if(result==android.view.PixelCopy.SUCCESS && !sample.isRecycled){
                sample.getPixels(pixelBuf,0,12,0,0,12,8)
                if(pixelBuf.all{android.graphics.Color.red(it)<12 && android.graphics.Color.green(it)<12 && android.graphics.Color.blue(it)<12})dark++ else dark=0
            }
            sampling=false
        },mainHandler)}.onFailure{sampling=false}
    }
    // Require successive black samples over a sustained interval,
    // not a single fade or a still scoreboard. Never retain screen contents.
    private var videoAbsent=-1L
    fun missingVideo(now:Long,missing:Boolean):Boolean{
        if(!missing)videoAbsent=-1L else if(videoAbsent<0)videoAbsent=now
        return videoAbsent>=0 && now-videoAbsent>=7000
    }
    fun visibleOutput()=blackSince<0
    private var silentSince=-1L
    private var blackSince=-1L
    private var sampledAt=-1L
    private var seenLight=false
    fun confirmedVideo()=seenProgress && healthySince>=0 && visibleOutput() && seenLight
    fun resetBlack(){blackSince=-1L;sampledAt=-1L;dark=0}
    fun dayAudioMissing(now:Long,missing:Boolean):Boolean{
        if(!missing)silentSince=-1L else if(silentSince<0)silentSince=now
        return silentSince>=0 && now-silentSince>=7000
    }
    fun blackSample(now:Long,black:Boolean){
        if(!black){blackSince=-1L;seenLight=true} else if(blackSince<0)blackSince=now
    }
    fun dayBlack(surface:android.view.SurfaceView?,now:Long):Boolean{
        if(!surfaceReady(surface)){blackSince=-1;return false}
        if(now-sampledAt>5000)blackSince=-1
        if(blackSince>=0 && now-blackSince>=(if(seenLight)20000 else 12000) && now-sampledAt<2500)return true
        if(sampling || sampledAt>=0 && now-sampledAt<2500)return false
        sampling=true;sampledAt=now
        val b=try{reusableSample()}catch(_:RuntimeException){sampling=false;blackSince=-1;return false}
        runCatching{android.view.PixelCopy.request(surface!!,b,{result->
            if(result==android.view.PixelCopy.SUCCESS && !b.isRecycled)b.getPixels(pixelBuf,0,12,0,0,12,8)
            if(sampledAt==now && result!=android.view.PixelCopy.SUCCESS)blackSince=-1
            if(sampledAt==now && result==android.view.PixelCopy.SUCCESS && !b.isRecycled)blackSample(now,pixelBuf.all{
                android.graphics.Color.red(it)<10 && android.graphics.Color.green(it)<10 && android.graphics.Color.blue(it)<10})
            sampling=false
        },mainHandler)}.onFailure{sampling=false;blackSince=-1}
        return false
    }
    fun darkWithStall()=dark>=3
    var suspect=false
        private set
    private var missingSince=-1L
    private var healthySince=-1L
    private var lastFrames=-1
    private var lastPosition=-1L
    private data class BufferSample(val start:Long,val end:Long,val episode:Int)
    private val recentBuffer=java.util.ArrayDeque<BufferSample>()
    private var lastSampleAt=-1L
    private var wasBuffering=false
    private var bufferEpisode=0
    private var seenProgress=false
    var attempts=0
        private set
    fun resetSample(){seenLight=false;videoAbsent=-1;silentSince=-1;blackSince=-1;sampledAt=-1;suspect=false;audioCount=null;dark=0;missingSince=-1L;healthySince=-1L;lastFrames=-1;lastPosition=-1L
        recentBuffer.clear();lastSampleAt=-1L;wasBuffering=false;bufferEpisode=0;seenProgress=false}
    private fun repeatedBuffer(now:Long,buffering:Boolean,progress:Boolean):Boolean {
        val previous=lastSampleAt
        if(buffering && !wasBuffering)bufferEpisode++
        if(previous>=0 && wasBuffering && seenProgress && now-previous in 1L..2500L)
            recentBuffer.addLast(BufferSample(previous,now,bufferEpisode))
        lastSampleAt=now;wasBuffering=buffering
        if(progress)seenProgress=true
        val since=now-20_000L
        while(recentBuffer.isNotEmpty() && recentBuffer.peekFirst().end<=since)recentBuffer.removeFirst()
        if(!buffering || recentBuffer.isEmpty() || recentBuffer.peekFirst().episode==recentBuffer.peekLast().episode)return false
        val total=recentBuffer.sumOf{it.end-maxOf(since,it.start)}
        return total>=8_000L
    }
    fun sample(now:Long,buffering:Boolean,frames:Int?,position:Long,stallMs:Long=15_000L):String?{
        val rapid=stallMs==GuardianPro.STALL_MS
        val previous=lastSampleAt
        // A backgrounded player or a long main-thread gap supplies no evidence of a continuous stall.
        // An unchanged decoded picture with an advancing media clock is independent
        // evidence of a freeze, even if the first two observations were far apart.
        val firstFreeze=!seenProgress && !buffering && !wasBuffering && frames!=null &&
            frames>0 && frames==lastFrames && position>lastPosition
        if(rapid && previous>=0 && (now<previous || now-previous>2500L && !firstFreeze))resetSample()
        val pictureMoving=frames!=null && lastFrames>=0 && frames>lastFrames
        val clockMoving=lastPosition>=0 && position>lastPosition
        val progress=!buffering && (if(frames!=null)pictureMoving else clockMoving)
        lastFrames=frames?:-1;lastPosition=position
        if(rapid && repeatedBuffer(now,buffering,progress))return "repeated buffering"
        if(progress){
            suspect=false;missingSince=-1L
            if(healthySince<0)healthySince=now
            if(now-healthySince>=30000)attempts=0
            return null
        }
        healthySince=-1L
        val observed=rapid && seenProgress && previous>=0
        if(missingSince<0)missingSince=if(observed)previous else now
        val elapsed=now-missingSince
        if(!suspect && observed && elapsed>=1500L)GuardianActivity.warning(elapsed)
        suspect=observed && elapsed>=1500L
        // Never cut short initial preparation. Require longer evidence for a stationary picture
        // with a still advancing clock (low frame rate or a legitimate transition).
        val limit=when{
            !observed->stallMs
            !buffering && frames!=null && clockMoving->4500L
            else->3000L
        }
        if(elapsed<limit)return null
        return when{buffering->"buffering timeout";frames!=null->"video output stalled";else->"playback position stalled"}
    }
    fun stable(now:Long)=healthySince>=0 && now-healthySince>=30000
    fun nextDelay():Long?{
        if(attempts>=3)return null
        resetSample()
        return 1000L shl attempts++
    }
}
