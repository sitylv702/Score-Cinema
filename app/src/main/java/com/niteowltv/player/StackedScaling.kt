package com.niteowltv.player

internal enum class StackedScaling {
    FIT, FILL, STRETCH;
    companion object {
        fun effective(saved:String?,count:Int,expanded:Boolean):StackedScaling =
            if(count!=2 || expanded) FIT else values().firstOrNull{it.name==saved} ?: FIT
    }
}
