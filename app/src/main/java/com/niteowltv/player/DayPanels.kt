package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import android.widget.FrameLayout.LayoutParams as Box
import androidx.core.graphics.PathParser
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import kotlin.math.roundToInt

/** Reuse the Platinum masthead's brushed metal behind the fitted local brand. */
internal class DaySkyline(private val ui:SportsSkin):View(ui.a){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src=Rect()
    private val dst=RectF()
    private val fade=Paint()
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int){
        DashboardArt.stadium(this,1536)
        fade.shader=LinearGradient(0f,0f,w.toFloat(),0f,
            intArrayOf(Color.BLACK,Color.BLACK,0x33000000,0x22000000,Color.BLACK),
            floatArrayOf(0f,.25f,.45f,.60f,.79f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(c:Canvas){
        c.drawColor(Color.BLACK)
        val b=DashboardArt.stadium(this,1536)?:return
        val span=width*.53f
        val x=width*.24f
        src.set(b.width*1056/1536,b.height*100/512,b.width,b.height*414/512)
        val size=span*src.height()/src.width()
        val y=height*.5f-size*.57f
        dst.set(x,y,x+span,y+size)
        c.drawBitmap(b,src,dst,paint)
        c.drawPaint(fade)
    }
}
internal fun SportsSkin.dayPanel()=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
    intArrayOf(0xff191918.toInt(),0xff0b0b0c.toInt(),0xff111112.toInt())).apply{
    cornerRadius=px(3).toFloat();setStroke(1.coerceAtLeast(px(1)/2),0xff686664.toInt())
}
internal fun SportsSkin.dayRule()=View(a).apply{
    background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
        intArrayOf(0xff503c23.toInt(),HomeGold.champagne,0xffffedc7.toInt(),HomeGold.champagne,0xff513e29.toInt()))
}
internal fun SportsSkin.dayFocus(v:View){
    v.foreground=android.graphics.drawable.StateListDrawable().apply{
        addState(intArrayOf(android.R.attr.state_focused),Signature.shape(0x00d9b57f,HomeGold.champagne,px(3).coerceAtLeast(2),px(4).toFloat()))
        addState(intArrayOf(android.R.attr.state_pressed),android.graphics.drawable.ColorDrawable(0x25d9b57f))
    }
}

internal fun SportsSkin.symbol(pathData:String,size:Int=16,color:Int=white)=object:View(a){
    private val path=PathParser.createPathFromPathData(pathData)
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE;strokeWidth=1.8f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND;this.color=color
    }
    override fun onDraw(c:Canvas){
        val edge=minOf(width,height,px(size)).toFloat()
        c.translate((width-edge)/2,(height-edge)/2);c.scale(edge/24,edge/24);c.drawPath(path,ink)
    }
}
internal const val DAY_BARS="M3 20V16H5V20Z M9 20V12H11V20Z M15 20V8H17V20Z M21 20V3H22V20Z M3 11L11 5L15 6L21 2"

private const val EXPAND="M3 9V3H9 M15 3H21V9 M21 15V21H15 M9 21H3V15"
internal fun SportsSkin.liveBadge()=line("LIVE",12.5f,true).apply{
    background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
        0xffff5353.toInt(),0xffce0311.toInt(),0xff9c020e.toInt())).apply{cornerRadius=px(5).toFloat()}
}
internal fun Side.dayShort()=short.takeIf{it.length in 1..6}?:name.substringAfterLast(' ').take(7)
internal fun Side.dayName():String{
    val alias=aliases.firstOrNull{it.isNotBlank() && it.length<name.length && name.endsWith(it,true)}
    return if(alias!=null && short.length in 1..4)"$short $alias" else name
}
internal fun Match.dayStatus()=if(state=="post")GameFinish.label(this) else detail.ifBlank{context?.displayClock.orEmpty()}.ifBlank{"In progress"}
private fun SportsSkin.chip(t:String,size:Float=13f)=line(t,size,true).fit(8.5f)
private fun SportsSkin.teamMark(side:Side)=badge(side.logo).apply{contentDescription=side.name}
private fun SportsSkin.shade()=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
    intArrayOf(0x66010810,0,0,0x93010912.toInt(),0xfb000206.toInt()))

internal class DayHero(private val ui:SportsSkin,private val toggle:()->Unit,private val step:(Int)->Unit,
    private val onRatio:(Float)->Unit={},private val feeds:()->Unit=toggle){
    private val a=ui.a
    val frame=FrameLayout(a).apply{tag="day-preview";setBackgroundColor(Color.BLACK)}
    private val cover=FrameLayout(a)
    private val art=ImageView(a).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
    private val marks=a.box(false)
    private val top=a.box(false)
    private val scores=a.box(false)
    private val notice=ui.line("",11.8f,false,false,ui.left,ui.silver)
    private val previous=FrameLayout(a).apply{tag="day-previous"}
    private val next=FrameLayout(a).apply{tag="day-next"}
    private val badge=ui.line("",13f,true).apply{tag="day-channel";visibility=View.GONE}
    private val dismiss=Runnable{badge.visibility=View.GONE}
    val full=FrameLayout(a).apply{tag="day-fullscreen"}
    private val footer=a.box(false)
    private val overlay=a.box()
    private val videoHolder=FrameLayout(a)
    // Leave the entire source frame visible, including graphics near the edges.
    private fun resize()=AspectRatioFrameLayout.RESIZE_MODE_FIT
    private var playerViewCreated=false
    private val playerView by lazy{playerViewCreated=true;a.liveSurface().apply{
        controllerAutoShow=false
        useController=false;isFocusable=false;isClickable=false
        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener{visibility->
            if(expanded && visibility==View.VISIBLE)reveal()
        })
        resizeMode=resize()
        // Media3 reports the display aspect ratio after pixel-aspect correction.
        setAspectRatioListener{target,_,_->if(target.isFinite() && target>0f)onRatio(target)}
    }}
    val screen get()=playerView.also{if(it.parent==null)videoHolder.addView(it,-1,-1)}
    fun detachPlayer(){
        if(playerViewCreated)playerView.player=null
        videoHolder.removeAllViews();overlay.removeCallbacks(hide);badge.removeCallbacks(dismiss)
    }
    private val focusRing:android.graphics.drawable.Drawable?
    private var playing=false
    private var expanded=false
    private val hide=Runnable{if(expanded && playing)overlay.visibility=View.INVISIBLE}
    init{with(ui){
        frame.addView(videoHolder,-1,-1)
        frame.addView(cover,-1,-1)
        cover.addView(DiscoveryPhoto(ui,3),-1,-1)
        cover.addView(marks,Box(-1,px(84),Gravity.CENTER).apply{bottomMargin=px(14)})
        cover.addView(art,-1,-1)
        frame.addView(overlay,-1,-1)
        // The artwork vignette belongs to the placeholder, never the video.
        cover.foreground=shade()
        top.gravity=Gravity.CENTER_VERTICAL
        top.setPadding(px(12),0,0,0)
        scores.gravity=Gravity.CENTER
        scores.background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0x69000811,0xf306101b.toInt(),0xf9000509.toInt(),0xee091620.toInt(),0x62000913))
        overlay.addView(top,-1,px(if(phone)39 else 47))
        overlay.slot(Space(a))
        overlay.addView(scores,-1,px(if(phone)31 else 33))
        overlay.addView(footer,-1,px(if(phone)44 else 29))
        footer.gravity=Gravity.CENTER_VERTICAL;footer.setPadding(px(12),0,px(4),0)
        footer.slot(notice.fit(9f))
        for(b in listOf(previous,next,full))footer.addView(b,px(if(phone)48 else 32),-1)
        previous.addView(symbol("M15 5L8 12L15 19",21),-1,-1)
        next.addView(symbol("M9 5L16 12L9 19",21),-1,-1)
        action(previous,"Previous live game",9){step(-1)}
        action(next,"Next live game",9){step(1)}
        action(full,"Fullscreen",9){toggle()}
        action(frame,"Broadcasts",11){if(expanded)showControls() else feeds()}
        for(v in listOf(frame,full,previous,next))dayFocus(v)
        focusRing=frame.foreground
        // Media3 descendants and the timed overlay must never steal remote focus.
        if(!phone)frame.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
        badge.background=dayPanel()
        badge.setPadding(px(10),0,px(10),0)
        badge.maxWidth=px(if(narrow)260 else 460)
        frame.addView(badge.fit(9f),Box(-2,px(34),Gravity.TOP or Gravity.END).apply{topMargin=px(7);marginEnd=px(9)})
        controls(false)
    }}
    fun channel(b:Broadcast,index:Int,count:Int){
        if(!expanded)return
        val quality=if(playing && videoHolder.childCount>0)a.player?.videoFormat?.height?.takeIf{it>0}?.let{it.toString()+"p"} else null
        badge.text=listOf(b.station.name,"$index of $count",quality?:b.resolution).filter{it.isNotBlank()}.joinToString("  ·  ")
        badge.visibility=View.VISIBLE;badge.removeCallbacks(dismiss);badge.postDelayed(dismiss,3000)
    }
    fun showControls(){
        reveal()
        if(expanded && videoHolder.childCount>0)a.playbackMenu()
    }
    fun controls(wide:Boolean)=with(ui){
        if(full.childCount>0 && wide==expanded)return@with
        expanded=wide
        frame.foreground=if(wide)null else focusRing
        frame.setPadding(0,0,0,0)
        if(videoHolder.childCount>0){
            screen.resizeMode=resize()
            screen.setControllerAutoShow(false);screen.useController=false
            if(!wide)screen.hideController()
        }
        if(!wide){badge.removeCallbacks(dismiss);dismiss.run()}
        previous.visibility=if(wide && phone)View.VISIBLE else View.GONE
        next.visibility=previous.visibility
        full.removeAllViews()
        full.addView(symbol(if(wide)"M3 9H9V3M15 3V9H21M21 15H15V21M9 21V15H3" else EXPAND,19),-1,-1)
        full.contentDescription=if(wide)"Exit fullscreen" else "Fullscreen"
        reveal()
        if(wide && playing)overlay.visibility=View.INVISIBLE
    }
    fun reveal(){
        overlay.removeCallbacks(hide)
        overlay.visibility=if(playing && !expanded)View.INVISIBLE else View.VISIBLE
        full.visibility=if(expanded)View.VISIBLE else View.GONE
        scores.visibility=View.GONE
        if(expanded && playing)overlay.postDelayed(hide,3800)
    }
    fun playback(show:Boolean,message:String){
        playing=show
        if(show && !expanded && videoHolder.childCount>0)screen.resizeMode=resize()
        cover.visibility=if(show)View.INVISIBLE else View.VISIBLE
        notice.text=message
        reveal()
        if(show)overlay.visibility=View.INVISIBLE
    }
    fun picture(bitmap:Bitmap?){art.setImageBitmap(bitmap)}
    private var scoreKey:List<String>?=null
    fun bind(g:Match?,changed:Boolean)=with(ui){
        val sameRow=g?.let{listOf(it.league,it.first.dayShort(),it.second.dayShort(),it.first.logo,it.second.logo)}
        if(!changed && g!=null && g.state=="in" && sameRow==scoreKey && scores.childCount==8){
            fun write(i:Int,text:String){
                val cell=scores.getChildAt(i) as TextView
                if(!text.contentEquals(cell.text))cell.text=text
            }
            write(2,g.first.score.ifEmpty{"—"});write(3,g.dayStatus())
            val down=if(g.state=="in")g.context?.situation.orEmpty() else ""
            write(4,down);scores.getChildAt(4).visibility=if(down.isBlank())View.GONE else View.VISIBLE
            write(5,g.second.score.ifEmpty{"—"})
            scores.contentDescription=g.first.name+" "+g.first.score+" "+g.second.name+" "+g.second.score+" "+g.detail
            return@with
        }
        scoreKey=sameRow
        if(changed){picture(null);playback(false,if(g?.state=="in" && phone)"Tap a game to preview" else "")}
        scores.removeAllViews();top.removeAllViews()
        if(changed || g==null)marks.removeAllViews()
        scores.visibility=if(g!=null && !expanded && !playing && g.state=="pre")View.VISIBLE else View.GONE
        frame.isFocusable=g!=null
        frame.isClickable=frame.isFocusable
        footer.visibility=if(!frame.isFocusable)View.INVISIBLE else View.VISIBLE
        if(g==null)return@with
        top.addView(mark(g.league),px(29),px(34))
        if(g.state=="pre")top.addView(chip("UPCOMING",13f),px(90),px(22))
        else if(g.state=="post")top.addView(chip("FINAL",13f),px(64),px(22))
        else if(g.state=="in")top.addView(liveBadge(),LinearLayout.LayoutParams(px(46),px(19)).apply{marginStart=px(6)})
        if(changed){
            marks.gravity=Gravity.CENTER
            marks.addView(teamMark(g.first),px(87),-1)
            marks.addView(chrome("VS",19f),px(53),-1)
            marks.addView(teamMark(g.second),px(87),-1)
        }
        scores.setPadding(px(if(phone)5 else 27),px(1),px(if(phone)5 else 27),px(1))
        scores.slot(teamMark(g.first),1.4f)
        scores.slot(chip(g.first.dayShort(),17f),1.2f)
        if(g.state=="pre"){
            val time=GameCalendar.format(g.start,"EEE, MMM d   h:mm a z")
            scores.slot(chip(time,14f),5f)
            scores.slot(chip(g.second.dayShort(),17f),1.2f)
            scores.slot(teamMark(g.second),1.4f)
            scores.contentDescription=g.first.name+" vs "+g.second.name+" "+time
            return@with
        }
        scores.slot(chip(g.first.score.ifEmpty{"—"},21f),1.35f)
        scores.slot(chip(g.dayStatus(),14f),2.7f,3)
        val down=if(g.state=="in")g.context?.situation.orEmpty() else ""
        scores.slot(chip(down,13f).apply{if(down.isBlank())visibility=View.GONE},2.5f,3)
        scores.slot(chip(g.second.score.ifEmpty{"—"},21f),1.35f)
        scores.slot(chip(g.second.dayShort(),17f),1.2f)
        scores.slot(teamMark(g.second),1.4f)
        scores.contentDescription=g.first.name+" "+g.first.score+" "+g.second.name+" "+g.second.score+" "+g.detail
    }
}

/** Stable market slots and attribution across partial refreshes, kickoff and score changes. */
internal class DayAnalysis(private val ui:SportsSkin){
    val view=FrameLayout(ui.a).apply{tag="day-insights";setBackgroundColor(Color.BLACK)}
    private val cells=ArrayList<Caption>()
    // Measure the full caption and number together. A single visible line with a
    // second, wrapped value below it would lose the price even without an ellipsis.
    private class Caption(val skin:SportsSkin,private val size:Float,heading:Boolean=false):TextView(skin.a){
        private val probe=Paint(Paint.ANTI_ALIAS_FLAG)
        init{
            gravity=Gravity.CENTER
            isSingleLine=true
            includeFontPadding=false
            typeface=Typeface.create("sans-serif-condensed",if(heading)Typeface.NORMAL else Typeface.BOLD)
            setTextColor(if(heading)skin.silver else skin.white)
        }
        fun show(value:String){
            if(!value.contentEquals(text)){
                text=value
                requestLayout()
            }
        }
        override fun onMeasure(w:Int,h:Int){
            val room=MeasureSpec.getSize(w)-paddingLeft-paddingRight-2
            if(room>0 && text.isNotEmpty()){
                val nominal=size*skin.scale
                probe.set(paint)
                probe.textScaleX=1f
                probe.textSize=nominal
                val factor=(room*.96f/probe.measureText(text.toString()).coerceAtLeast(1f)).coerceAtMost(1f)
                val chosen=maxOf(9f*skin.scale,nominal*factor)
                val stretch=(nominal*factor/chosen).coerceAtMost(1f)
                if(kotlin.math.abs(textSize-chosen)>.01f)setTextSize(0,chosen)
                if(kotlin.math.abs(textScaleX-stretch)>.001f)textScaleX=stretch
            }
            super.onMeasure(w,h)
        }
    }
    private val source=Caption(ui,10.5f,true)
    private val markets=ui.a.box(false)
    private val col=ui.a.box()
    fun arrange()=with(ui){
        view.removeAllViews();cells.clear();markets.removeAllViews();col.removeAllViews()
        (source.parent as? ViewGroup)?.removeView(source)
        view.addView(col,-1,-1)
        col.addView(dayRule(),-1,px(1).coerceAtLeast(1))
        val row=a.box(false)
        col.slot(row)
        row.slot(a.box().apply{
            slot(line("GAME INSIGHTS",if(narrow)14f else 18f,true,true,Gravity.CENTER,HomeGold.champagne).fit(10f))
            slot(source)
        },1.3f)
        fun tile(parent:LinearLayout,weight:Float){
            val cell=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL}
            cell.addView(View(a).apply{setBackgroundColor(0xff998872.toInt())},px(1),px(15))
            val value=Caption(ui,if(narrow)13f else 16f)
            value.setPadding(px(4),0,px(4),0)
            cell.slot(value);parent.slot(cell,weight)
            cells.add(value)
        }
        tile(row,if(narrow)2.2f else 1.35f)
        if(narrow)col.slot(markets) else row.slot(markets,4.4f)
        tile(markets,1.36f);tile(markets,1.65f);tile(markets,.84f);tile(markets,1.34f)
        col.addView(dayRule(),-1,px(1).coerceAtLeast(1))
    }
    fun bind(g:Match?,info:DayInsights?,now:Long){
        val data=if(g!=null)info?.forGame(g,now) else null
        val line=data?.pregameLines?:data?.lines?.takeIf{it.label.startsWith("Pregame")}
        val attribution=line?.let{it.label+" · "+it.provider}?:"Pregame odds · N/A"
        source.show(attribution)
        val summary="Game Insights · "+attribution
        if(view.contentDescription!=summary)view.contentDescription=summary
        fun percent(x:Double,n:Int)=when{ x>0 && x<1->"<1%";x<100 && x>99->">99%";else->"$n%" }
        val projection=if(g==null)null else data?.awayPercent?.let{
            val away=percent(it,it.roundToInt())
            val home=percent(100-it,100-it.roundToInt())
            if(ui.narrow)"$away  /  $home" else g.first.dayShort()+" "+away+"  ·  "+g.second.dayShort()+" "+home
        }
        val matchup=g?.let{it.first.dayShort()+" at "+it.second.dayShort()}
        val fields=listOf(matchup,line?.spread,line?.money,line?.total?.removePrefix("O/U")?.trim(),projection)
        val titles=listOf("Matchup","Spread","Moneyline","Over/Under","Pregame win")
        for((i,text) in cells.withIndex()){
            val full=fields[i]?.takeIf{it.isNotBlank()}?:"N/A"
            // Follow the left-to-right matchup order for paired markets on narrow screens.
            val value=if(ui.narrow && i in 1..2)
                full.split("   |   ").joinToString("  /  "){it.substringAfterLast(' ')}
                else full
            val description=titles[i]+": "+full
            if(text.contentDescription!=description)text.contentDescription=description
            val title=if(ui.narrow && i==3)"O/U" else titles[i]
            val caption="$title: $value"
            text.show(caption)
        }
    }
}
