package com.niteowltv.player

import android.app.*
import android.content.Intent
import android.os.Build
import android.provider.Settings

internal class EliteHub(private val home:EliteHome){
    private val a=home.host
    var pins=SportsFollows(a,null).summary()
        private set
    fun load(){pins=SportsFollows(a,home.viewer).summary()}
    fun page(name:String) {
        a.startActivity(Intent().setClassName(a,"com.niteowltv.ondemand.MainActivity")
            .putExtra("elite-page",name))
    }
    fun notifications(){
        val notices=runCatching{a.getSystemService(NotificationManager::class.java).activeNotifications.mapNotNull{
            it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        }.distinct().take(8)}.getOrDefault(emptyList())
        AlertDialog.Builder(a).setTitle("Notifications").setMessage(notices.joinToString("\n").ifBlank{"No active Score Cinema notifications."})
            .setPositiveButton("Upcoming episodes"){_,_->page("Episodes")}
            .setNeutralButton("Settings"){_,_->
                val fallback=Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+a.packageName))
                val target=if(Build.VERSION.SDK_INT>=26)Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,a.packageName) else fallback
                runCatching{a.startActivity(target)}.onFailure{runCatching{a.startActivity(fallback)}}
            }.setNegativeButton("Back",null).show()
    }
    fun matchup(e:HomeEvent,date:Long=home.day){
        val info=listOf(e.league,home.details(e)).filter{it.isNotBlank()}.joinToString("\n")
        val b=AlertDialog.Builder(a).setTitle(e.title).setMessage(info).setNegativeButton("Back",null)
        b.setPositiveButton(if(e.live)"Watch Live" else "More Info"){_,_->home.play(e)}
        b.setNeutralButton("Game Day"){_,_->home.gameDay(date)}.show()
        // The original details and Game Day shortcut remain available on Back.
        if(e.canBrowseEarly())a.earlyBroadcasts(e)
    }
    fun sports(){SportsCenter.launch(a,home.day,home.events)}
}
