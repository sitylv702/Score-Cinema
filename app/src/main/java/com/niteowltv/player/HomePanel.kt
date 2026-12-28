package com.niteowltv.player

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.widget.*
import kotlinx.coroutines.*

/** Only the selected presenter is constructed. The activity owns all subscriptions. */
internal interface HomePanel {
    val panel:View get()=this as View
    val buttons:Map<HomeItem,View>
    val weather:TextView
    var onDate:(Long,Boolean)->Unit
    var onSport:()->Unit
    fun setSport(value:String)
    fun loadingMessage():String
    fun setEventDate(day:Long,anchor:Long)
    fun showEvents(rows:List<HomeEvent>,logos:LogoLoader?,message:String,open:(HomeEvent)->Unit)
    fun returnToEvent(key:String)
    fun restoreReturningCard():Boolean
    fun rememberRail(out:Bundle)
    fun restoreRail(saved:Bundle)
}

internal enum class HomeItem(val title:String){
    SEARCH("Search"), SETTINGS("Settings"), EXIT("Exit"), LIVE("LIVE TV"), SPORTS("SPORTS"), MULTI("MULTIVIEW PRO"), ON_DEMAND("ON DEMAND"), GUIDE("TV Guide"), FAVORITES("Favorites"), RECENT("Recent"), PLAYLISTS("Playlists"), UPDATE("Refresh EPG"), CLEAR("Clear Cache"), ABOUT("About")
}
