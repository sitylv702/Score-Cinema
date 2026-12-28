package com.niteowltv.player

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** The optional module can yield work while any Live TV screen is in use. */
object LiveVisibility : Application.ActivityLifecycleCallbacks {
    private var cleaned=false
    private val resumed = mutableSetOf<Activity>()
    @Volatile var active = false
        private set
    // Home belongs to the player package too. Keep the normal Live TV / NEXUS
    // guard intact while distinguishing the one screen allowed to request posters.
    @Volatile var eliteHomeOnly=false
        private set
    private fun updateHome(){
        eliteHomeOnly=resumed.singleOrNull() is MainActivity
    }
    @Volatile var onLiveForeground: (() -> Unit)? = null

    override fun onActivityResumed(activity: Activity) {
        if (activity.javaClass.name.startsWith("com.niteowltv.player.")) {
            if(!cleaned){
                cleaned=true
                val app=activity.applicationContext
                java.util.concurrent.ForkJoinPool.commonPool().execute{
                    runCatching{
                        val prefs=app.getSharedPreferences("player",0)
                        if(!prefs.getBoolean("provider-cleanup-345",false)){
                            val complete=LegacyPlaybackCleanup.run(app.cacheDir)
                            prefs.edit().remove("timeshift-on").remove("timeshift-minutes")
                                .putBoolean("provider-cleanup-345",complete).apply()
                        }
                    }
                }
            }
            resumed.add(activity)
            updateHome()
            active = true
            onLiveForeground?.invoke()
        }
    }
    override fun onActivityPaused(activity: Activity) {
        resumed.remove(activity)
        updateHome()
        active = resumed.isNotEmpty()
    }
    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
