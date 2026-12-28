package com.niteowltv.player

import android.graphics.*
import android.view.*
import android.widget.*
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.*

/** Read-only EPG progress. Never exposes a seek target or creates a playback timeline. */
internal object PlaybackInfo {
    fun progress(show:Show?,instant:Long):Float?{
        if(show==null || show.end<=show.start || instant !in show.start until show.end)return null
        return ((instant-show.start).toDouble()/(show.end-show.start)).toFloat().coerceIn(0f,1f)
    }
    fun scoreboard(g:Match?,now:Long):Match?{
        if(g==null || !GuardianPro.live(g,now) || g.second.name.isBlank())return null
        if((g.first.score.toIntOrNull()?:-1)<0 || (g.second.score.toIntOrNull()?:-1)<0)return null
        return g
    }
    fun period(g:Match):String{
        val football=Scoreboards.sport(g.league)=="Football"
        val detail=DirectorPopup.gameLine(g,football)
        return detail.replace("  ·  ","  |  ").replace(Regex("(?i)\\b(1st|2nd|3rd|4th) and ")){it.groupValues[1].uppercase()+" & "}
    }
}

/** No network or polling here. The existing logo cache and Guardian snapshots supply this view. */
internal class PlaybackHeader(private val host:PlayerActivity):FrameLayout(host){
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private val type=TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val bold=Typeface.create("sans-serif",Typeface.BOLD)
    private val compact=Typeface.create("sans-serif-condensed",Typeface.BOLD)
    private var station=""
    private var title=""
    private var times=""
    private var extra=""
    private var extraTitle=""
    private var detail=""
    private var live=false
    private var fraction:Float?=null
    private var game:Match?=null
    private var showBadge=false
    private var showRight=false
    private var homeLogo=false
    private var awayLogo=false
    private lateinit var chip:Shader
    private lateinit var line:Shader
    private lateinit var frame:Shader
    private lateinit var dark:Shader
    private val first=badge()
    private val second=badge()
    private val league=badge()
    private fun badge()=ImageView(host).apply{
        scaleType=ImageView.ScaleType.FIT_CENTER;isFocusable=false;isClickable=false
        this@PlaybackHeader.addView(this,1,1)
    }
    init{
        setWillNotDraw(false);tag="playback-header"
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES
        descendantFocusability=FOCUS_BLOCK_DESCENDANTS
    }
    fun bind(s:Station,show:Show?,instant:Long,verified:Match?,next:Show?,fallback:String){
        val g=PlaybackInfo.scoreboard(verified,System.currentTimeMillis()).takeIf{host.singleLive}
        game=g
        live=host.singleLive && host.player?.playWhenReady==true
        station=listOf(s.name,s.number.takeIf{it.isNotBlank()}?.let{"Ch. "+it}).filterNotNull().joinToString("    |    ")
        title=show?.title?.takeIf{it.isNotBlank()}?:g?.let{it.eventTitle.ifBlank{it.league+" "+Scoreboards.sport(it.league)}}
            ?:fallback.ifBlank{"No current listing available"}
        fraction=PlaybackInfo.progress(show,instant)
        times=if(fraction!=null && show!=null)host.time(show.start)+" – "+host.time(show.end) else ""
        extraTitle=when{
            next!=null && host.singleLive->"UP NEXT    "+host.time(next.start)
            !show?.category.isNullOrBlank()->"PROGRAM"
            !show?.description.isNullOrBlank()->"ABOUT"
            else->""
        }
        extra=when{
            next!=null && host.singleLive->next.title
            !show?.category.isNullOrBlank()->show?.category.orEmpty()
            else->show?.description.orEmpty()
        }
        showRight=g!=null || extra.isNotBlank() && !host.portrait
        detail=g?.let(PlaybackInfo::period).orEmpty()
        showBadge=g!=null || s.logo.startsWith("http")
        host.logoLoader.bind(league,if(g==null)s.logo else "",g?.let{SportsMarks.forLeague(it.league)}?:0)
        awayLogo=g?.first?.logo?.startsWith("http")==true
        homeLogo=g?.second?.logo?.startsWith("http")==true
        host.logoLoader.bind(first,g?.first?.logo.orEmpty())
        host.logoLoader.bind(second,g?.second?.logo.orEmpty())
        val score=g?.let{it.first.short+" "+it.first.score+" – "+it.second.score+" "+it.second.short}.orEmpty()
        contentDescription=listOf(station,title,times,if(live)"LIVE" else "",score,detail,
            if(g==null)extraTitle else "",if(g==null)extra else "").filter{it.isNotBlank()}.joinToString("  ")
        requestLayout();invalidate()
    }
    fun releaseArt(){
        listOf(first,second,league).forEach{host.logoLoader.bind(it,"")}
        game=null
    }
    private val narrow get()=width<height*6
    private fun mark(h:Float,w:Float)=min(h*.92f,w*.105f)
    private fun infoX(w:Float,h:Float)=mark(h,w)+w*.022f
    private fun badgeSize(w:Float,h:Float)=min(h*.48f,w*.052f)
    private fun scoreStart(w:Float,h:Float)=if(!showRight)w*.992f else if(w<h*6)w*.61f else w*.734f
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs)
        setMeasuredDimension(w,h)
        val size=badgeSize(w.toFloat(),h.toFloat()).toInt()
        val team=minOf(size,(w*.052f).toInt()).coerceAtLeast(1)
        fun square(v:View,n:Int){
            val spec=MeasureSpec.makeMeasureSpec(n,MeasureSpec.EXACTLY);v.measure(spec,spec)
        }
        square(league,if(showBadge)size else 0)
        square(first,if(awayLogo)team else 0);square(second,if(homeLogo)team else 0)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        val w=width.toFloat();val h=height.toFloat()
        fun put(v:View,x:Float,y:Float){
            val left=x.toInt();val top=(y-v.measuredHeight/2f).toInt()
            v.layout(left,top,left+v.measuredWidth,top+v.measuredHeight)
        }
        val start=scoreStart(w,h)
        put(league,infoX(w,h),h*.54f)
        put(first,start+(w-start)*.05f,h*.38f);put(second,start+(w-start)*.55f,h*.38f)
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        val hh=h.coerceAtLeast(1).toFloat()
        chip=LinearGradient(0f,hh*.6f,0f,hh*.83f,0xff185535.toInt(),0xff164e3a.toInt(),Shader.TileMode.CLAMP)
        line=LinearGradient(0f,0f,w.coerceAtLeast(1).toFloat(),0f,EliteMetal.gold,EliteMetal.gold,Shader.TileMode.CLAMP)
        frame=LinearGradient(0f,0f,0f,hh,EliteMetal.edge,EliteMetal.edge,Shader.TileMode.CLAMP)
        dark=LinearGradient(0f,0f,0f,hh,EliteMetal.raised,Signature.black,Shader.TileMode.CLAMP)
    }
    private fun label(c:Canvas,value:String,x:Float,y:Float,limit:Float,size:Float,color:Int=Color.WHITE,center:Boolean=false,condensed:Boolean=false){
        if(value.isBlank() || limit<1f)return
        type.typeface=if(condensed)compact else bold;type.color=color;type.textSize=size
        val actual=type.measureText(value)
        if(actual>limit)type.textSize=size*max(.76f,limit/actual)
        val output=TextUtils.ellipsize(value,type,limit,TextUtils.TruncateAt.END).toString()
        type.textAlign=if(center)Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(output,if(center)x+limit*.5f else x,y-(type.ascent()+type.descent())*.5f,type)
    }
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat()
        if(w<2f || h<2f)return
        val crestSize=mark(h,w)
        run { DashboardArt.bitmap(this,DashboardImage.OWL,crestSize.toInt())?.let{
                brush.shader=null;brush.color=Color.WHITE;brush.isFilterBitmap=true
                aspectFit(c,it,RectF(0f,0f,crestSize,h),brush,RectF());brush.colorFilter=null
            } }
        val x=infoX(w,h);val right=scoreStart(w,h);val infoEnd=right-w*.013f
        val start=if(showBadge)x+badgeSize(w,h)+w*.018f else x
        val textWidth=infoEnd-start
        label(c,station,x,h*.151f,infoEnd-x,h*.179f,condensed=true)
        brush.style=Paint.Style.FILL;brush.shader=null
        if(showBadge){
            brush.color=EliteMetal.edge;val divider=start-w*.009f
            c.drawRect(divider,.345f*h,divider+max(1f,h*.008f),.826f*h,brush)
        }
        label(c,title,start,h*.44f,textWidth,h*.278f)
        val liveWidth=if(live)min(h*.66f,textWidth*.26f) else 0f
        val timeWidth=textWidth-liveWidth-w*.01f
        label(c,times,start,h*.711f,timeWidth,h*.173f,EliteMetal.gray,condensed=true)
        if(live){
            val left=if(times.isBlank())start else min(start+timeWidth,start+2.22f*h)
            val r=h*.031f
            brush.shader=chip;c.drawRoundRect(left,h*.594f,left+liveWidth,h*.828f,r,r,brush)
            brush.shader=null;brush.style=Paint.Style.STROKE;brush.strokeWidth=max(1f,h*.007f)
            brush.color=Signature.live;c.drawRoundRect(left,h*.594f,left+liveWidth,h*.828f,r,r,brush)
            label(c,"LIVE",left,h*.707f,liveWidth,h*.153f,center=true,condensed=true)
        }
        brush.style=Paint.Style.FILL;brush.shader=null
        fraction?.let{p->
            val r=max(1f,h*.025f)
            brush.color=EliteMetal.edge
            c.drawRoundRect(start,h*.91f-r,infoEnd,h*.91f+r,r,r,brush)
            brush.shader=line;c.drawRoundRect(start,h*.91f-r,start+textWidth*p,h*.91f+r,r,r,brush)
            brush.shader=null
        }
        if(!showRight)return
        val len=w-right-w*.006f
        val r=h*.044f
        brush.shader=dark;c.drawRoundRect(right,.094f*h,right+len,.896f*h,r,r,brush)
        brush.shader=frame;brush.style=Paint.Style.STROKE;brush.strokeWidth=max(1f,h*.01f)
        c.drawRoundRect(right,.094f*h,right+len,.896f*h,r,r,brush)
        brush.shader=null;brush.style=Paint.Style.FILL
        val g=game
        if(g==null){
            label(c,extraTitle,right+len*.06f,h*.32f,len*.88f,h*.153f,EliteMetal.gray,condensed=true)
            label(c,extra,right+len*.06f,h*.62f,len*.88f,h*.212f,condensed=true)
            return
        }
        val mid=right+len*.5f
        brush.color=EliteMetal.edge;c.drawRect(mid,.24f*h,mid+max(1f,h*.009f),.53f*h,brush)
        fun side(team:Side,logo:Boolean,x0:Float,icon:ImageView){
            val offset=if(logo)icon.measuredWidth+len*.06f else len*.025f
            val value=if(logo)team.score else team.short+" "+team.score
            label(c,value,x0+offset,h*.38f,len*.47f-offset,h*(if(logo).321f else .255f),center=true,condensed=true)
        }
        side(g.first,awayLogo,right,first);side(g.second,homeLogo,mid,second)
        label(c,detail,right+len*.035f,h*.715f,len*.93f,h*.18f,center=true,condensed=true)
    }
}
