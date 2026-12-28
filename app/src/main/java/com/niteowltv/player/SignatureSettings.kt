package com.niteowltv.player

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.*

/** Stable settings indices are shared with the original panel. */
internal class SignatureSettings(private val host:PlayerActivity,open:(Int)->Unit):ScrollView(host) {
    init {
        val m=resources.displayMetrics
        val phone=host.isHandheld()
        val portrait=m.widthPixels<m.heightPixels
        val scale=if(phone)m.density else minOf(m.widthPixels/960f,m.heightPixels/540f)
        fun px(x:Int)=(x*scale).toInt().coerceAtLeast(1)
        fun label(value:String,size:Int,color:Int)=TextView(host).apply{
            text=value;setTextSize(0,scale*size);setTextColor(color);includeFontPadding=false
            gravity=Gravity.CENTER_VERTICAL
        }
        val inset=px(if(phone)16 else 38)
        val content=LinearLayout(host).apply{orientation=LinearLayout.VERTICAL;setPadding(inset,px(16),inset,px(24))}
        val head=LinearLayout(host).apply{gravity=Gravity.CENTER_VERTICAL}
        val back=label("‹   Back",15,EliteMetal.white).apply{
            contentDescription="Back";isFocusable=true;gravity=Gravity.CENTER
            background=EliteMetal.control(host);setOnClickListener{host.finish()}
        }
        head.addView(label("Settings",if(phone)27 else 32,EliteMetal.white).apply{
            typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
        },LinearLayout.LayoutParams(0,-1,1f))
        head.addView(back,px(80),px(if(phone)48 else 38))
        content.addView(FrameLayout(host).apply{
            if(!Signature.reduced)addView(CommandRibbon(host).apply{alpha=.68f},-1,-1)
            addView(head,-1,-1)
            val room=m.widthPixels-2*inset-px(246)
            if(room>=px(36)){
                val wide=room>=px(152)
                val art=if(wide)R.drawable.owl_brand_small else R.drawable.quick_brand
                addView(Signature.platinum(host,art),FrameLayout.LayoutParams(
                    minOf(room,px(if(wide)142 else 65)),px(44),Gravity.CENTER))
            }
        },-1,px(58))
        fun option(title:String,subtitle:String,click:()->Unit)=LinearLayout(host).apply{
            contentDescription=title;isFocusable=true;background=EliteMetal.control(host);gravity=Gravity.CENTER_VERTICAL
            setPadding(px(13),px(8),px(10),px(8))
            addView(Signature.icon(host,title,if(title=="Reduce effects")EliteMetal.gold else EliteMetal.white),px(27),px(27))
            val labels=LinearLayout(host).apply{
                orientation=LinearLayout.VERTICAL;setPadding(px(12),0,0,0)
                addView(label(title,16,EliteMetal.white))
                addView(label(subtitle,12,EliteMetal.gray).apply{setPadding(0,px(4),0,0)})
            }
            addView(labels,LinearLayout.LayoutParams(0,-2,1f))
            setOnClickListener{click()}
        }
        val style=option("Reduce effects",if(Signature.reduced)"On" else "Off"){
            Signature.toggleEffects(host)
            host.recreate()
        }
        content.addView(style,-1,px(70))
        val count=if(portrait)1 else if(phone)2 else 3
        PremiumSettings.titles.indices.chunked(count).forEach{batch->
            val row=LinearLayout(host)
            for(i in batch){
                val v=option(PremiumSettings.titles[i],PremiumSettings.details[i]){open(i)}
                row.addView(v,LinearLayout.LayoutParams(0,-1,1f).apply{if(i%count>0)leftMargin=px(10)})
            }
            content.addView(row,LinearLayout.LayoutParams(-1,px(if(phone)76 else 78)).apply{topMargin=px(10)})
        }
        isVerticalScrollBarEnabled=false;addView(content)
        if(!host.isHandheld())style.requestFocus()
    }
}
