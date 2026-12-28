package com.niteowltv.player

import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.view.*
import android.widget.*
import org.json.JSONObject

/** Only the views owned by the Elite Home feed opt into this finish. */
internal object HomeGold {
    val ivory=0xfff5f4f2.toInt()
    val champagne=0xffd9b57f.toInt()
    val edge=0xff917756.toInt()
    val focused=0xffffd082.toInt()

    fun surface(h:EliteHome,trim:Int=edge,clear:Boolean=false,radius:Int=4):GradientDrawable{
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if(clear)intArrayOf(0,0) else intArrayOf(0xff242323.toInt(),0xff121212.toInt(),0xff0b0b0c.toInt(),0xff161515.toInt())).apply{
            cornerRadius=h.px(radius).toFloat()
            if(trim!=0)setStroke(h.px(1),trim)
        }
    }
    fun focus(h:EliteHome,edge:Int=0,clear:Boolean=true):StateListDrawable{
        val active=surface(h,0,true).apply{
            setStroke(h.px(2),focused)
            setColor(0x1cecb665)
        }
        return StateListDrawable().apply{
            addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),active)
            addState(intArrayOf(),surface(h,edge,clear))
        }
    }
    fun header(h:EliteHome,label:String)=h.line(label,if(h.mobile)17 else 18,true,ivory).apply{
        typeface=Typeface.DEFAULT_BOLD
    }
    fun dock(h:EliteHome,dock:View){
        val row=(if(dock is HorizontalScrollView)dock.getChildAt(0) else dock) as LinearLayout
        row.setPadding(h.px(5),0,h.px(5),0)
        row.background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
            0xff353434.toInt(),0xff212121.toInt(),0xff171718.toInt(),0xff131313.toInt(),0xff222121.toInt()))
        for(i in 0 until row.childCount){
            val b=row.getChildAt(i) as LinearLayout
            val label=b.getChildAt(1) as TextView
            label.setTextColor(ivory)
            if(!h.mobile){
                val icon=b.getChildAt(0)
                b.orientation=LinearLayout.HORIZONTAL
                label.setTextSize(0,h.px(13).toFloat())
                label.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
                label.layoutParams=LinearLayout.LayoutParams(-2,-1).apply{marginStart=h.px(6)}
                icon.layoutParams=LinearLayout.LayoutParams(h.px(19),h.px(19))
                b.layoutParams=LinearLayout.LayoutParams(maxOf(b.layoutParams.width,
                    label.paint.measureText(label.text.toString()).toInt()+h.px(36)),-1,1f)
            }
            val divider=if(i==0)0 else h.px(1)
            fun layers(on:Boolean):LayerDrawable{
                val bar=ColorDrawable(if(on)focused else 0)
                return LayerDrawable(arrayOf(ColorDrawable(if(on)0x15ebbb72 else 0),ColorDrawable(0x776e6860),bar)).apply{
                    setLayerWidth(1,divider)
                    setLayerGravity(1,Gravity.START or Gravity.FILL_VERTICAL)
                    setLayerInset(1,0,h.px(10),0,h.px(10))
                    setLayerGravity(2,Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                    setLayerHeight(2,h.px(2))
                    setLayerInset(2,h.px(10),0,h.px(10),0)
                }
            }
            b.background=StateListDrawable().apply{
                addState(intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused),layers(true))
                addState(intArrayOf(),layers(false))
            }
        }
    }
    fun shading()=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0,0,0x18000000,0x9a000000.toInt(),0xee000000.toInt()))
    fun decorate(h:EliteHome,tile:FrameLayout,trim:Int=0xff685f52.toInt()){
        tile.background=surface(h,0)
        tile.clipToOutline=true
        tile.foreground=focus(h,trim)
    }
    fun backdrop(image:Bitmap):Boolean = image.width>=400 && image.width.toFloat()/image.height in 1.5f..2.15f

    // Use only a provider backdrop or the exact title's IMDb background. Never substitute a poster.
    private val imdb=Regex("tt[0-9]+")
    private val tmdb=Regex("https://image[.]tmdb[.]org/t/p/(?:original|w[0-9]+)/([A-Za-z0-9_.-]+)")
    fun backgrounds(item:CinemaTitle):List<String>{
        val meta=runCatching{JSONObject(item.entry)}.getOrNull() ?: JSONObject()
        val choices=linkedSetOf<String>()
        val backup=linkedSetOf<String>()
        val history=item.row=="Continue Watching"
        fun add(value:String){
            val url=value.trim()
            if(!url.startsWith("https://") || url.contains("/poster/") || url==meta.optString("poster"))return
            val tm=tmdb.matchEntire(url)
            if(tm!=null){
                choices+="https://image.tmdb.org/t/p/w1280/"+tm.groupValues[1]
                backup+="https://image.tmdb.org/t/p/w780/"+tm.groupValues[1]
            }else choices+=url.replace("/background/small/","/background/medium/")
            if(history)backup+=url
        }
        for(field in listOf("background","backdrop","banner"))add(meta.optString(field))
        add(item.artwork)
        val id=listOf("id","imdbId","imdb","imdb_id","episodeId","playId").asSequence()
            .map{meta.optString(it).substringBefore(':')}.firstOrNull{imdb.matches(it)}
            ?: Regex("https://images[.]metahub[.]space/poster/[^/]+/(tt[0-9]+)/img").matchEntire(meta.optString("poster"))?.groupValues?.get(1)
        if(id!=null){
            choices+="https://images.metahub.space/background/medium/$id/img"
            backup+="https://images.metahub.space/background/large/$id/img"
        }
        if(history){
            for(field in listOf("backdrop_path","still_path")){
                val path=meta.optString(field)
                if(path.matches(Regex("/[A-Za-z0-9_-]+[.](jpg|png|webp)")))add("https://image.tmdb.org/t/p/w1280$path")
            }
            for(field in listOf("landscapePoster","episodeThumbnail","still","thumbnail"))add(meta.optString(field))
            if(id!=null)backup+="https://images.metahub.space/background/large/$id/img"
            val poster=meta.optString("poster")
            if(poster.startsWith("https://"))backup+=poster
        }
        return (choices+backup).take(if(history)8 else 3)
    }
}

internal class EliteHomeArt(c:Context,private val slot:Int):View(c){
    private val src=Rect()
    private val dst=Rect()
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG)
    private val art=LocalHomeImage.card(this,slot)
    val initialized get()=art.firstAttemptFinished
    override fun onDraw(canvas:Canvas){
        val b=art.bitmap?:return
        if(width<1 || height<1)return
        if(slot==1 || slot==2){
            // Each approved background is a single image. On tall phones reserve
            // the lower part for the existing label so each subject stays in frame.
            val imageHeight=minOf(height,if(slot==1)maxOf(1,width*4/5) else width)
            val sw=minOf(b.width,b.height*width/imageHeight)
            val sh=minOf(b.height,b.width*imageHeight/width)
            val left=if(slot==2)(b.width*2/3-sw/2).coerceIn(0,b.width-sw) else (b.width-sw)/2
            val top=(b.height-sh)/2
            src.set(left,top,left+sw,top+sh)
            dst.set(0,0,width,imageHeight)
            if(imageHeight<height)canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(b,src,dst,ink)
            return
        }
        val w=b.width/3
        val h=b.height/2
        val x=slot%3*w
        val y=slot/3*h
        val sw=minOf(w-6,(h-6)*width/height)
        val sh=minOf(h-6,(w-6)*height/width)
        val left=x+(w-sw)/2
        val top=y+(h-sh)/2
        src.set(left,top,left+sw,top+sh)
        dst.set(0,0,width,height)
        canvas.drawBitmap(b,src,dst,ink)
    }
}
