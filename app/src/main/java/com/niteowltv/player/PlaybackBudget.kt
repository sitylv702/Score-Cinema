package com.niteowltv.player

/** Passive signals only. A short quiet period takes priority over filling nonessential caches. */
internal object PlaybackBudget{
    @Volatile private var until=0L
    @Volatile private var hotUntil=0L
    private var time=0L
    private var cpu=0L
    fun defer(ms:Long=6500L){until=maxOf(until,System.nanoTime()/1000000+ms)}
    fun busy():Boolean{
        val r=Runtime.getRuntime()
        return System.nanoTime()/1000000<hotUntil || System.nanoTime()/1000000<until || r.totalMemory()-r.freeMemory()>r.maxMemory()*85/100
    }
    // Runs inside Guardian's existing active-player sample, never starts a timer.
    fun sample(host:android.content.Context,now:Long){
        if(now-time<3000)return
        val used=android.os.Process.getElapsedCpuTime()
        if(time>0 && now-time<6000 && used-cpu>(now-time)*Runtime.getRuntime().availableProcessors()*.80)defer()
        cpu=used;time=now
        if(android.os.Build.VERSION.SDK_INT>=29)
            if((host.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus?:0)>=3)hotUntil=System.nanoTime()/1000000+8000
    }
}
