package com.niteowltv.player

import android.content.Context
import android.graphics.*
import android.view.View

/** Elite Home masthead. Reuse the existing Home cache entry and its lifecycle. */
internal class EliteStadium(c:Context):View(c){
    companion object{
        const val ART="NITEOWL-TV-Elite-Platinum.webp"
        private const val WIDTH=1536
        private const val HEIGHT=512
        private const val TOP=99
        private const val BOTTOM=415
        fun sampleFor(pixels:Int,bytes:Int):Int{
            // At 3 MiB the supplied file fits the original dashboard artwork budget.
            // Keep the trim on whole source rows, even on a narrow phone.
            return if(pixels>0 && bytes>=WIDTH*HEIGHT*4)1 else 2
        }
    }
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG)
    private val source=Rect()
    private val frame=RectF()
    internal val decodeWidth=WIDTH
    init{
        tag="elite-stadium"
        contentDescription="Score Cinema"
    }
    override fun onMeasure(widthSpec:Int,heightSpec:Int){
        val w=MeasureSpec.getSize(widthSpec)
        val h=(w*(BOTTOM-TOP)*115+WIDTH*50)/(WIDTH*100)
        setMeasuredDimension(w,resolveSize(h,heightSpec))
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        if(w<=0 || h<=0)return
        frame.set(0f,0f,w.toFloat(),h.toFloat())
        DashboardArt.stadium(this,decodeWidth)
    }
    override fun onDraw(canvas:Canvas){
        val art=DashboardArt.stadium(this,decodeWidth)?:return
        // Exclude only the black matte. Never crop the wings or the lower metal edge.
        source.set(0,(TOP*art.height+HEIGHT/2)/HEIGHT,art.width,(BOTTOM*art.height+HEIGHT/2)/HEIGHT)
        val nativeWidth=height*art.width.toFloat()/source.height()
        if(width<=nativeWidth+1f){
            // Crop only the decorative right edge on phones. Keep the complete wordmark.
            val drawn=minOf(nativeWidth,width*WIDTH/1060f)
            val pad=(height-drawn*source.height()/art.width)/2f
            frame.set(0f,pad,drawn,height-pad)
            canvas.drawBitmap(art,source,frame,ink)
        }else{
            // Keep the owl and lettering at their original aspect. Extend only
            // the decorative ribbons to meet the separate status panel.
            val split=art.width*1048/WIDTH
            val x=height*split.toFloat()/source.height()
            source.right=split
            frame.set(0f,0f,x,height.toFloat())
            canvas.drawBitmap(art,source,frame,ink)
            source.left=split;source.right=art.width
            frame.set(x,0f,width.toFloat(),height.toFloat())
            canvas.drawBitmap(art,source,frame,ink)
        }
    }
}
