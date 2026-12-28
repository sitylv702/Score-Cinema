package com.niteowltv.player

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets

internal fun Context.isHandheld()=BuildConfig.FLAVOR=="mobile" &&
    resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK!=Configuration.UI_MODE_TYPE_TELEVISION &&
    !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

internal object MobileNavigation {
    private val routes=linkedMapOf("Home" to "home","Live TV" to "live","Sports" to "sports","Game Day" to "gameday",
        "Fight Night & PPV" to "fight","Sports Highlights" to "highlights","MultiView Pro" to "multi","TV Guide" to "timeline",
        "Favorites" to "favorites","Continue Watching" to "recent","Search" to "search","Settings" to "settings")
    fun show(activity:Activity,open:(String)->Unit){
        val items=routes.entries.toList()
        AlertDialog.Builder(activity).setTitle("Navigation").setItems(items.map{it.key}.toTypedArray()){_,i->open(items[i].value)}
            .setNegativeButton("Close",null).show()
    }
    fun safeArea(activity:Activity){
        if(!activity.isHandheld())return
        val root=activity.findViewById<View>(android.R.id.content)?:return
        safeArea(root)
    }
    fun safeArea(root:View){
        root.setOnApplyWindowInsetsListener{view,insets->
            val cut=if(Build.VERSION.SDK_INT>=28)insets.displayCutout else null
            val bars=if(Build.VERSION.SDK_INT>=30)insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime()) else null
            val stable=if(Build.VERSION.SDK_INT>=30)
                insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars() or WindowInsets.Type.mandatorySystemGestures()) else null
            val extra=if(Build.VERSION.SDK_INT>=29)insets.mandatorySystemGestureInsets else null
            val l=maxOf(stable?.left?:0,extra?.left?:0,cut?.safeInsetLeft?:0,bars?.left?:insets.systemWindowInsetLeft)
            val t=maxOf(cut?.safeInsetTop?:0,bars?.top?:insets.systemWindowInsetTop)
            val r=maxOf(stable?.right?:0,extra?.right?:0,cut?.safeInsetRight?:0,bars?.right?:insets.systemWindowInsetRight)
            val b=maxOf(stable?.bottom?:0,extra?.bottom?:0,insets.stableInsetBottom,cut?.safeInsetBottom?:0,bars?.bottom?:insets.systemWindowInsetBottom)
            if(view.paddingLeft!=l || view.paddingTop!=t || view.paddingRight!=r || view.paddingBottom!=b)view.setPadding(l,t,r,b)
            insets
        }
        root.requestApplyInsets()
    }
    fun insideGestureArea(activity:Activity,event:MotionEvent):Boolean{
        val decor=activity.window.decorView
        val safety=(20*activity.resources.displayMetrics.density).toInt()
        val area=if(Build.VERSION.SDK_INT>=29)decor.rootWindowInsets?.systemGestureInsets else null
        return event.x>=maxOf(safety,area?.left?:0) && event.x<decor.width-maxOf(safety,area?.right?:0) &&
            event.y<decor.height-maxOf(safety,area?.bottom?:0)
    }
}
