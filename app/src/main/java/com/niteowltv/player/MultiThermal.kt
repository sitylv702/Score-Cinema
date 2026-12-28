package com.niteowltv.player

import android.content.Context
import android.os.PowerManager
import androidx.annotation.RequiresApi

@RequiresApi(29)
internal class MultiThermal(context:Context,changed:(Int)->Unit){
    private val power=context.getSystemService(PowerManager::class.java)
    private val listener=PowerManager.OnThermalStatusChangedListener{level->changed(level)}
    private val registered=runCatching{
        power.addThermalStatusListener(listener)
        true
    }.getOrDefault(false)
    fun close(){if(registered)runCatching{power.removeThermalStatusListener(listener)}}
}
