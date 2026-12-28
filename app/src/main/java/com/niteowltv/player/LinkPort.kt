package com.niteowltv.player

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.graphics.drawable.GradientDrawable
import android.graphics.Color

/** Memory-only handoff. Never put this object, a URL, or authentication data in an Intent. */
class LinkMedia(val url:String,val title:String,val live:Boolean,val position:Long=0L,
              val station:Station?=null,val account:String?=null,val slot:Int=-1,
              val customHeaders:Boolean=false,val sourceId:String="",val eventId:String="",
              val until:Long?=null)
interface LinkPort {
    fun linkCurrent(slot:Int):LinkMedia?
    fun linkTake(item:LinkMedia,lease:Any):Boolean
    fun linkRestore(item:LinkMedia,position:Long)
    fun linkAdjacent(item:LinkMedia,step:Int):LinkMedia?=null
    suspend fun linkAlternative(item:LinkMedia,tried:Set<String>):LinkMedia?=null
    fun linkProgress(item:LinkMedia,position:Long,duration:Long){}
    fun linkDetached(item:LinkMedia,position:Long){}
}
interface LinkClient {
    fun open(host:Activity,slot:Int)
    fun owns(host:Activity,slot:Int):Boolean=false
}
interface LinkHost { val link:LinkClient }
object LinkButton {
    fun client(a:Activity)=(a.application as? LinkHost)?.link
    fun attach(a:Activity,parent:FrameLayout?,slot:Int=-1){
        if(!a.isHandheld() || parent==null || a.application !is LinkHost || parent.findViewWithTag<View>("link-cast")!=null)return
        fun dp(n:Int)=(n*a.resources.displayMetrics.density+.5f).toInt()
        val button=ImageButton(a).apply{
            tag="link-cast"
            contentDescription="Score Cinema LINK • Cast and control"
            setImageResource(R.drawable.link_cast)
            setPadding(dp(11),dp(11),dp(11),dp(11))
            background=CommandFinish.focus(a)
            setOnClickListener{client(a)?.open(a,slot)}
            alpha=.82f
            setOnFocusChangeListener{v,focused->v.alpha=if(focused)1f else .82f}
        }
        parent.addView(button,FrameLayout.LayoutParams(dp(46),dp(46),Gravity.TOP or Gravity.END).apply{marginEnd=dp(12);topMargin=dp(10)})
    }
}

/** Only bounded, opt-in monitoring. No access to the network or to a second decoder. */
class LinkPicture {
    private var window=WindowRecovery()
    fun reset(){window=WindowRecovery()}
    fun recovery(){GuardianActivity.note(GuardianActivity.Signal.LINK)}
    fun black(view:android.view.View?,now:Long):Boolean=
        window.dayBlack(view as? android.view.SurfaceView,now)
    fun frozen(now:Long,buffering:Boolean,frames:Int?,position:Long)=
        window.sample(now,buffering,frames,position,GuardianPro.STALL_MS)
    fun audio(now:Long,frames:Int?,expect:Boolean,selected:Boolean)=
        window.dayAudioMissing(now,expect && !selected) || window.audio(now,frames,expect && selected)
}
