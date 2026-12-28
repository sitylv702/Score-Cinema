package com.niteowltv.player

import android.app.Application
import androidx.work.Configuration

open class NiteOwlApplication : Application(), Configuration.Provider {
    override fun onCreate(){super.onCreate();registerActivityLifecycleCallbacks(LiveVisibility);CuratedRefresh.install(this)}
    override fun onTrimMemory(level:Int){
        super.onTrimMemory(level)
        if(level in 10..15 || level>=40)PlaybackBudget.defer(15000L)
    }
    override val workManagerConfiguration by lazy { Configuration.Builder().build() }
}
