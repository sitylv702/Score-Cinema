package com.niteowltv.ondemand

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/** The On Demand overlay. Playback, media choices, profile state and recovery stay in CinemaPlayer. */
internal class CinemaPro(context:Context, private val television:Boolean, private val series:Boolean,
                        private val action:(String)->Unit):LinearLayout(context) {
    private val platinum=0xfff0f0f1.toInt()
    private val pale=0xffd8d9dc.toInt()
    private val density=resources.displayMetrics.density
    private fun dp(n:Int)=(n*density).roundToInt()
    private fun line(color:Int=platinum)=TextView(context).apply {
        includeFontPadding=false
        maxLines=1
        ellipsize=TextUtils.TruncateAt.END
        gravity=Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(color)
        setShadowLayer(3f,0f,1f,Color.BLACK)
    }
    private fun row()=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private val header=row()
    private val titles=LinearLayout(context).apply { orientation=VERTICAL;gravity=Gravity.CENTER_VERTICAL }
    companion object {
        @Volatile private var brandArt:Bitmap?=null
        private fun cachedBrand(ctx:Context):Bitmap? = brandArt ?: synchronized(this){
            brandArt ?: runCatching{ctx.applicationContext.assets.open("art/compact-owl.webp").use{BitmapFactory.decodeStream(it)}}.getOrNull()?.also{brandArt=it}
        }
    }
    private val brand=ImageView(context).apply {
        tag="cinema-brand"
        contentDescription="Score Cinema"
        scaleType=ImageView.ScaleType.FIT_CENTER
        cachedBrand(context)?.let(::setImageBitmap)
    }
    private val rule=View(context).apply { setBackgroundColor(0x82cccccc.toInt()) }
    val title=line().apply { letterSpacing=if(television).14f else .08f }
    val subtitle=line(pale).apply { letterSpacing=.032f }
    val status=line(0xffffdf9c.toInt()).apply { visibility=GONE }
    val elapsed=line().apply { text="0:00" }
    val remaining=line().apply { text="—" }
    val timeline:SeekBar=GoldTimeline(context)
    private val time=row()
    private val buttons=row()
    private val strip:View=if(television)buttons else HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled=false;isFocusable=false
        overScrollMode=View.OVER_SCROLL_NEVER
        isFillViewport=true
        addView(buttons,-2,-1)
    }
    private fun button(code:String,label:String,description:String=label)=CinemaAction(context,code).apply {
        text=label
        contentDescription=description
        tag="cinema-$code"
        setOnClickListener{action(code)}
        buttons.addView(this,LayoutParams(-2,-1))
    }
    val play:TextView
    val skip:TextView
    init {
        tag="cinema-pro"
        orientation=VERTICAL
        layoutDirection=View.LAYOUT_DIRECTION_LTR
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT,0x40000000,0x94000000.toInt(),0xbe020507.toInt(),0xe004080b.toInt()))
        header.addView(brand,LayoutParams(0,-1))
        header.addView(rule,LayoutParams(1,-1))
        titles.addView(title,-1,-2)
        titles.addView(subtitle,-1,-2)
        header.addView(titles,LayoutParams(0,-1,1f))
        addView(header,LayoutParams(-1,-2))
        addView(status,-1,-2)
        time.addView(elapsed,-2,-1)
        time.addView(timeline,LayoutParams(0,-1,1f))
        time.addView(remaining,-2,-1)
        addView(time,LayoutParams(-1,-2))
        addView(strip,LayoutParams(-1,-2))
        skip=button("skip","Skip").apply{visibility=GONE}
        button("rewind","Rewind 10s","Rewind ten seconds")
        play=button("play","","Play or pause")
        button("forward","Forward 10s","Forward ten seconds")
        button("audio","Audio")
        button("subtitles","Subtitles")
        if(series){
            button("episodes","Episodes")
            button("next","Next Episode")
        }
        button("sources","Sources")
        button("more","More")
    }

    // A transport update must not bring the gradient back over a hidden player.
    // Do not clear a separate recovery message when buffering completes.
    fun buffering(active:Boolean,notify:Boolean){
        val label="NEXUS CINEMA PRO  ·  Buffering"
        if(active && notify){
            status.text=label
            status.visibility=VISIBLE
        }else if(status.text.toString()==label)status.visibility=GONE
    }

    fun playing(on:Boolean){
        (play as CinemaAction).glyph=if(on)"pause" else "play"
        play.contentDescription=if(on)"Pause" else "Play"
        play.invalidate()
    }
    fun bind(item:JSONObject){
        fun value(key:String)=item.optString(key).trim().takeUnless{it=="null"}.orEmpty()
        title.text=value("name").uppercase(Locale.ROOT)
        val number=item.optInt("episodeNumber",-1)
        val season=item.optInt("episodeSeason",-1)
        val details=when {
            !series->""
            season>=0 && number>=0->listOf("S$season E$number",value("episodeTitle")).filter{it.isNotBlank()}.joinToString(" · ")
            else->value("episodeLabel").ifBlank{value("episodeTitle")}
        }
        subtitle.text=details
        subtitle.visibility=if(details.isBlank())GONE else VISIBLE
    }

    // Anchor to visible video dimensions. On narrow phones maintain touch targets and allow
    // horizontal scrolling instead of compressing or clipping the controls.
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
        val width=MeasureSpec.getSize(widthMeasureSpec)
        val height=MeasureSpec.getSize(heightMeasureSpec)
        val scale=if(height>0)minOf(width/1536f,height/864f) else width/1536f
        fun px(units:Int,floor:Int=0)=maxOf((units*scale).roundToInt(),if(television)0 else dp(floor))
        fun TextView.font(units:Int,floor:Int){
            val v=px(units,floor).toFloat()
            if(textSize!=v)setTextSize(TypedValue.COMPLEX_UNIT_PX,v)
        }
        val side=px(60,16)
        val bottom=px(49,12)
        setPadding(side,px(190),side,bottom)
        title.font(27,14);subtitle.font(20,11);status.font(18,10)
        elapsed.font(20,11);remaining.font(20,11)
        header.layoutParams.height=px(76,37)
        brand.layoutParams.width=minOf(px(275),width/5)
        (rule.layoutParams as LayoutParams).apply {
            this.width=px(1).coerceAtLeast(1);this.height=px(54,23)
            leftMargin=px(23,8);rightMargin=px(31,11)
        }
        time.layoutParams.height=px(60,34)
        val gutter=px(18,8)
        timeline.setPadding(gutter,0,gutter,0)
        val rowHeight=px(107,54)
        strip.layoutParams.height=rowHeight
        val count=buttons.childCount-(if(skip.visibility==GONE)1 else 0)
        val share=(width-2*side).coerceAtLeast(0)/count
        val slot=if(television)share else maxOf(share,dp(68))
        for(i in 0 until buttons.childCount){
            val b=buttons.getChildAt(i) as CinemaAction
            b.layoutParams.width=slot
            b.font(18,10)
        }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
}

/** Keep a single focus target per action, including both its vector mark and caption. */
private class CinemaAction(context:Context,var glyph:String):TextView(context) {
    init{
        isFocusable=true;isClickable=true
        if(android.os.Build.VERSION.SDK_INT>=26)setDefaultFocusHighlightEnabled(false)
        // A horizontally scrolling single-line TextView centers inside a virtual canvas
        // that can be over a million pixels wide. Keep the icon and label in local bounds.
        maxLines=1;setHorizontallyScrolling(false);ellipsize=TextUtils.TruncateAt.END
        gravity=Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        includeFontPadding=false
        setTextColor(0xffeeeeef.toInt())
        setShadowLayer(2f,0f,1f,Color.BLACK)
    }
    override fun onDraw(c:Canvas){
        val active=isFocused || isPressed
        val center=glyph=="play" || glyph=="pause"
        val diameter=minOf(height*(if(center).79f else .63f),width*.88f)
        CinemaIcons.draw(c,glyph,width*.5f,height*(if(center).50f else .42f),diameter,active)
        super.onDraw(c)
    }
}

/** The full row remains scrubbable using SeekBar's existing touch, remote and accessibility logic. */
private class GoldTimeline(context:Context):SeekBar(context) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.ROUND}
    init{
        tag="cinema-timeline";contentDescription="Playback position";max=10000;isFocusable=true
        background=null
        if(android.os.Build.VERSION.SDK_INT>=26)setDefaultFocusHighlightEnabled(false)
    }
    override fun onDraw(c:Canvas){
        val l=paddingLeft.toFloat()
        val r=(width-paddingRight).toFloat()
        if(r<=l)return
        val y=height*.5f
        val x=l+(r-l)*progress/max.coerceAtLeast(1)
        val active=isFocused || isPressed
        ink.strokeWidth=height*(if(active).094f else .061f)
        ink.color=0x75c7c7ca
        c.drawLine(l,y,r,y,ink)
        ink.color=0xffffda94.toInt()
        if(x>l)c.drawLine(l,y,x,y,ink)
        if(active){
            ink.color=0x65ffdc91
            c.drawCircle(x,y,height*.29f,ink)
            ink.color=0xffffd58c.toInt()
            c.drawCircle(x,y,height*.215f,ink)
        }
        ink.color=0xfff7f5ef.toInt()
        c.drawCircle(x,y,height*.15f,ink)
    }
}
