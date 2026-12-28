package com.niteowltv.player

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.Date

open class NightScreen : Activity() {
    val ink get() = Signature.black
    val muted get() = Signature.gray
    val gold get() = EliteMetal.gold
    fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    fun box(vertical:Boolean=true)=LinearLayout(this).apply { orientation=if(vertical)1 else 0 }
    fun label(value:String,size:Float=16f)=TextView(this).apply { text=value;textSize=size;setTextColor(Color.WHITE);gravity=Gravity.CENTER_VERTICAL;setPadding(dp(6),dp(2),dp(6),dp(2)) }
    fun skin():StateListDrawable {
        return EliteMetal.control(this)
        fun shape(fill:Int,edge:Int)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(8).toFloat();setStroke(dp(2).coerceAtLeast(1),edge)}
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),shape(0xff452061.toInt(),0xffe567ff.toInt()))
            addState(intArrayOf(android.R.attr.state_pressed),shape(0xff392054.toInt(),0xff57baff.toInt()))
            addState(intArrayOf(),shape(0xff191126.toInt(),0xff503269.toInt()))
        }
    }
    fun action(title:String,run:()->Unit)=Button(this).apply {text=title;isAllCaps=false;minWidth=0;minimumWidth=0;minHeight=dp(36);minimumHeight=dp(36);textSize=14f;background=skin();setTextColor(Color.WHITE);setPadding(dp(8),dp(4),dp(8),dp(4));setOnClickListener{run()} }
    fun weighted(vertical:Boolean,w:Float=1f)=if(vertical)LinearLayout.LayoutParams(-1,0,w) else LinearLayout.LayoutParams(0,-1,w)
    fun hero(id:Int)=ImageView(this).apply{setImageResource(id);scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="Score Cinema • Your Entertainment. Your Choice."}
    override fun onTrimMemory(level:Int){
        super.onTrimMemory(level);LogoLoader.trim(level)
        if(level==android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level>=android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE){
            GuideOrder.trim();GameBroadcasts.trim();DashboardArt.trim();CatalogIndexes.trim();SportsDirectory.trim()
        }
    }
    override fun onLowMemory(){super.onLowMemory();LogoLoader.clearMemoryCache();GuideOrder.trim();GameBroadcasts.trim();DashboardArt.trim();CatalogIndexes.trim();SportsDirectory.trim()}
    override fun onCreate(state:Bundle?) {Signature.init(this);setTheme(Signature.theme);super.onCreate(state); window.decorView.systemUiVisibility=5894;window.addFlags(128);MobileNavigation.safeArea(this)}
}

