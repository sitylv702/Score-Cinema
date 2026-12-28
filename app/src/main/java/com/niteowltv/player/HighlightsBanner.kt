package com.niteowltv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import kotlinx.coroutines.*

internal class HighlightsBanner(context:Context,private val scope:CoroutineScope):android.widget.ImageView(context){
    private var work:Job?=null
    private var tier=0
    init{
        contentDescription="Sports Highlights · Full Game Highlights | Game Recaps | Top Plays"
        scaleType=ImageView.ScaleType.FIT_CENTER
        setBackgroundColor(0xff110a1b.toInt());setImageResource(R.drawable.hl_banner_preview)
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        val desired=when{w<=1152->0;w<=2048->2;else->1}
        if(tier==desired)return
        tier=desired;work?.cancel()
        if(desired==0){setImageResource(R.drawable.hl_banner_preview);return}
        val hit=synchronized(cache){cache.get()?.takeIf{it.first==desired}?.second}
        if(hit!=null){setImageBitmap(hit);return}
        work=scope.launch{
            val bitmap=withContext(Dispatchers.IO){BitmapFactory.decodeResource(resources,R.drawable.hl_banner,BitmapFactory.Options().apply{inSampleSize=desired})}?:return@launch
            synchronized(cache){cache.set(desired to bitmap)};if(tier==desired)setImageBitmap(bitmap)
        }
    }
    companion object{private val cache=java.util.concurrent.atomic.AtomicReference<Pair<Int,Bitmap>?>(null)}
}
