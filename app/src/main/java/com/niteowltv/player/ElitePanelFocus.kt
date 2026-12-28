package com.niteowltv.player

import android.view.View
import android.view.ViewGroup

/** Large dashboard sections are a single D-pad stop until explicitly entered. */
internal class ElitePanelFocus(private val ui:SportsSkin){
    private var inside:ViewGroup?=null
    fun attach(panel:ViewGroup,title:String,open:(()->Unit)?=null){
        if(ui.phone)return
        panel.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
        ui.action(panel,title,12){
            if(open!=null)open() else {
                leave(false)
                panel.descendantFocusability=ViewGroup.FOCUS_AFTER_DESCENDANTS
                val first=panel.getFocusables(View.FOCUS_FORWARD).firstOrNull{it!==panel && it.isShown}
                if(first==null){panel.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS;return@action}
                inside=panel
                if(first.requestFocus())panel.isFocusable=false else leave(true)
            }
        }
    }
    fun changed(){if(inside?.hasFocus()==false)leave(false)}
    fun leave(restore:Boolean):Boolean{
        val panel=inside?:return false
        inside=null
        panel.isFocusable=true
        panel.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
        return restore && panel.isShown && panel.requestFocus()
    }
}
