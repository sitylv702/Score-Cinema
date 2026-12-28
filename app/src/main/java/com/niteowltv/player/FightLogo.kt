package com.niteowltv.player

import android.content.Context
import android.widget.ImageView

/** Use the local sport marks even when the publisher supplies fighter headshots. */
internal object FightLogo {
    fun view(context:Context,promotion:String):ImageView = ImageView(context).apply {
        scaleType=ImageView.ScaleType.FIT_CENTER
        contentDescription=promotion
        when {
            promotion.equals("BKFC",true) -> setImageResource(R.drawable.sport_bare_knuckle)
            promotion.equals("UFC",true) -> setImageResource(R.drawable.sports_icon_6)
            ScheduleSports.group(promotion)=="Boxing" || promotion in setOf("Combat Calendar","GLORY") ->
                setImageResource(R.drawable.sports_icon_7)
            else -> {
                val wrestling=promotion in setOf("WWE","AEW")
                val mark=if(wrestling)promotion else "MMA"
                setImageDrawable(NeutralFighter(boxing=wrestling,event=true,eventLabel=mark))
            }
        }
    }
}
