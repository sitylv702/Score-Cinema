package com.niteowltv.player

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Native virtualized lists keep keyboard, accessibility and touch behavior on both flavors. */
internal object PremiumMenu {
    fun heading(host:PlayerActivity,name:String)=TextView(host).apply{
        text=name;setTextColor(EliteMetal.white);textSize=21f;typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD)
        setPadding(host.dp(14),host.dp(12),host.dp(10),host.dp(8));accessibilityHeadingCompat()
    }
    private fun View.accessibilityHeadingCompat(){if(android.os.Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true}
    fun categories(host:PlayerActivity,names:List<String>,selected:String,choose:(Int)->Unit):AlertDialog {
        val adapter=object:BaseAdapter(){
            override fun getCount()=names.size
            override fun getItem(i:Int)=names[i]
            override fun getItemId(i:Int)=i.toLong()
            override fun getView(i:Int,recycled:View?,parent:ViewGroup):View{
                val row=recycled as? LinearLayout?:LinearLayout(host).apply{
                    gravity=Gravity.CENTER_VERTICAL;minimumHeight=host.dp(43);setPadding(host.dp(8),0,host.dp(8),0)
                    addView(TextView(host).apply{gravity=Gravity.CENTER;setTextColor(EliteMetal.gray);textSize=21f},host.dp(36),-2)
                    addView(TextView(host).apply{setTextColor(Color.WHITE);textSize=16f},LinearLayout.LayoutParams(0,-2,1f))
                    addView(TextView(host).apply{setTextColor(EliteMetal.gold);textSize=19f},host.dp(24),-2)
                }
                val name=names[i]
                (row.getChildAt(0) as TextView).text=when(name){"Favorites"->"☆";"Local"->"⌖";"Recent","Recent Channels"->"◷";"Guide actions…","Main navigation…"->"›";else->"▤"}
                (row.getChildAt(1) as TextView).text=name.removePrefix("› ")
                (row.getChildAt(2) as TextView).text=if(name==selected)"✓" else ""
                row.contentDescription=if(name==selected)"$name, selected" else name
                return row
            }
        }
        return AlertDialog.Builder(host).setCustomTitle(heading(host,"Channel categories")).setAdapter(adapter){_,i->choose(i)}
            .setNegativeButton("Close",null).show().also{dialog->
                dialog.listView.apply{setDrawSelectorOnTop(false);selector=liveFocus();setSelection(names.indexOf(selected).coerceAtLeast(0))}
            }
    }
}
