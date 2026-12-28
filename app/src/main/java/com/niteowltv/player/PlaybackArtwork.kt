package com.niteowltv.player

import android.graphics.*
import android.view.*
import android.widget.*
import androidx.core.graphics.PathParser
import kotlin.math.*

private fun purple(x:Long)=x.toInt()
private fun stops(x:Float,y:Float,xx:Float,yy:Float,vararg colors:Long)=
    LinearGradient(x,y,xx,yy,IntArray(colors.size){colors[it].toInt()},null,Shader.TileMode.CLAMP)
private fun vector(d:String)=requireNotNull(PathParser.createPathFromPathData(d))

/** Native vector crest for the playback panel. All paths use a fixed 100-unit view box. */
internal class PlaybackCrest{
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val gold=stops(7f,4f,32f,79f,0xff6d2f07,0xffffce4b,0xfffff0a0,0xffa15a05,0xffffb618,0xff451629)
    private val violet=stops(0f,3f,0f,96f,0xff8641a1,0xff351151,0xff0b0117,0xff351050,0x00160623)
    private val crown=stops(18f,10f,60f,43f,0xffd88ee9,0xff49126e,0xff291033,0xffef9216)
    private val head=vector("M5,97 Q11,70 6,57 Q7,29 25,22 Q49,5 79,26 Q95,39 88,71 L82,94 L69,80 L59,99 L37,79 L32,97 L24,82Z")
    private val brow=vector("M4,2 Q20,12 43,16 Q58,19 70,29 Q84,24 96,13 L89,34 Q98,43 86,61 L63,48 L39,36 Q8,29 4,2Z")
    private val flare=vector("M4,2 Q18,16 42,23 Q57,27 75,48 L68,51 Q53,35 30,29 Q11,25 4,2Z M94,17 Q89,31 75,42 L72,39Z")
    private val browLine=vector("M4,2 Q15,10 34,14 Q50,17 65,33 Q45,19 35,18 Q17,15 4,2Z")
    private val face=vector("M19,28 Q29,49 57,46 Q56,65 37,67 Q22,67 14,53Z M77,46 L89,35 Q93,62 80,65 L75,56Z")
    private val cheek=vector("M20,29 Q9,33 4,44 L13,41 Q2,55 0,68 L12,58 L5,91 L20,70 Q27,77 43,75 Q21,68 18,54 Q13,46 20,29Z M89,46 Q97,57 94,75 L88,65 Q90,73 86,79 L80,67Z")
    private val eyes=vector("M26,38 Q37,45 54,47 C51,63 24,64 26,38Z M78,48 L87,41 C89,55 82,61 78,48Z")
    private val beak=vector("M54,59 L67,48 L77,54 Q79,66 68,77 L68,61 L59,72Z")
    private val glint=vector("M57,59 L67,49 L73,54 L66,56 L60,68Z M18,20 Q48,30 63,42 Q42,29 18,20Z")
    fun draw(c:Canvas,left:Float,top:Float,size:Float){
        c.save();c.translate(left,top);c.scale(size/100f,size/100f)
        ink.shader=violet;c.drawPath(head,ink)
        ink.shader=crown;c.drawPath(brow,ink)
        ink.shader=gold;c.drawPath(cheek,ink);c.drawPath(browLine,ink)
        ink.shader=null;ink.color=purple(0xff10051d);c.drawPath(face,ink)
        ink.color=purple(0xffffb714);c.drawPath(eyes,ink)
        ink.color=purple(0xff19061f);c.drawCircle(41f,46f,8f,ink);c.drawCircle(82f,47f,4f,ink)
        ink.color=Color.WHITE;c.drawCircle(44f,49f,2.4f,ink);c.drawCircle(84f,49f,1.6f,ink)
        ink.shader=gold;c.drawPath(beak,ink);c.drawPath(flare,ink)
        ink.shader=null;ink.color=purple(0xffffe399);c.drawPath(glint,ink);c.restore()
    }
}

/** Only the bottom panel paints a background. No window dimming, filters or animation loop. */
internal class PlaybackPanel(private val host:PlayerActivity):LinearLayout(host){
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path()
    private lateinit var surface:Shader
    private lateinit var rim:Shader
    private lateinit var divider:Shader
    init{setWillNotDraw(false);orientation=VERTICAL;tag="playback-controls";visibility=GONE;isClickable=true}
    override fun onMeasure(ws:Int,hs:Int){
        val h=MeasureSpec.getSize(hs)
        val w=MeasureSpec.getSize(ws)
        val size=if(w>=h && !host.isHandheld())h*.218f else if(w<h)max(h*.19f,host.dp(114).toFloat()) else max(h*.26f, minOf(92f,h*.295f))
        val height=size.toInt().coerceAtMost(h)
        val side=(w*.012f).toInt()
        setPadding(side,(height*.02f).toInt(),side,(height*.067f).toInt())
        super.onMeasure(ws,MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY))
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        val x=w.toFloat();val y=h.toFloat();val r=y*.042f
        shape.reset();shape.addRoundRect(1f,1f,x-1,y-1,r,r,Path.Direction.CW)
        surface=stops(0f,0f,0f,y,0xf7393835,0xf61c1c1b,0xf30a0a0a,0xf71c1b19,0xf3070707)
        rim=stops(0f,0f,x,0f,0xff77654d,0xffede1c7,0xff706e68,0xffcaa873,0xff675d50)
        divider=stops(0f,0f,x,0f,0x447f6f56,0xffbd9b68,0xff676460,0xffceb488,0x447f6f56)
    }
    override fun onDraw(c:Canvas){
        val w=width.toFloat();val h=height.toFloat()
        if(w<2 || h<2)return
        brush.style=Paint.Style.FILL;brush.shader=surface;c.drawPath(shape,brush)
        brush.style=Paint.Style.STROKE;brush.strokeWidth=max(1f,h*.007f)
        brush.shader=rim;c.drawPath(shape,brush)
        brush.shader=divider;c.drawLine(w*.01f,h*.625f,w*.99f,h*.625f,brush)
        brush.shader=null
    }
}

/** Each control remains a real accessible Button with a normal Android click action. */
internal class PlaybackButton(private val host:PlayerActivity,private val index:Int,name:String,action:()->Unit):Button(host){
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG)
    private val label=Paint(Paint.ANTI_ALIAS_FLAG).apply{typeface=Typeface.create("sans-serif-condensed",Typeface.BOLD)}
    private val icon=vector(when(index){
        0->"M10 4 L3 11 L10 18 M3 11 H15 Q21 11 21 17 V20"
        1->"M3 5 A9 9 0 1 1 3 17 M3 2 V7 H8 M12 6 V12 L16 15"
        2->"M8 5 H22 M8 12 H22 M8 19 H22 M2 5 H3 M2 12 H3 M2 19 H3"
        3->"M12 1 L15.4 8 L23 9 L17 14.5 L19 22.5 L12 18.5 L5 22.5 L7 14.5 L1 9 L8.6 8Z"
        4->"M4 4 H20 Q22 4 22 6 V18 Q22 20 20 20 H4 Q2 20 2 18 V6 Q2 4 4 4Z M5 10 V7 H9 M15 17 H19 V14"
        5->"M12 2 A10 10 0 1 0 12.01 2 M10 11 H12 V17 M10 17 H14 M12 7 V7.6"
        6->"M2 10 H22 V21 H2 Z M2 10 L1 5 L20 1 L21 6 L2 10 M5 4 L9 8 M12 3 L16 7 M6 10 L10 14 M13 10 L17 14 M2 14 H22"
        8->"M5 4 Q-2 11 5 18 M8 7 Q4 11 8 15 M19 4 Q26 11 19 18 M16 7 Q20 11 16 15 M12 9 A2 2 0 1 1 11.99 9 M12 13 L9 22 H15 Z"
        else->"M10 2 H14 L15 5 L18 6 L21 5 L23 9 L20 12 L21 15 L22 17 L19 20 L16 19 L14 22 H10 L8 19 L5 20 L2 17 L4 14 L4 10 L1 8 L4 5 L7 6 L9 5 Z M12 8 A4 4 0 1 0 12.01 8"
    })
    private lateinit var base:Shader
    private lateinit var active:Shader
    private var caption=""
    private var iconSize=0f
    private var labelWidth=0f
    private var gap=0f
    init{
        text=name;isAllCaps=false;maxLines=1;setHorizontallyScrolling(false)
        minHeight=0;minimumHeight=0;minWidth=0;minimumWidth=0
        stateListAnimator=null;setPadding(0,0,0,0);gravity=Gravity.CENTER
        // Draw in fixed button bounds. TextView can scroll its centered text layout
        // far outside the visible area after a focus move on a hardware canvas.
        background=object:android.graphics.drawable.Drawable(){
            override fun draw(canvas:Canvas)=paintButton(canvas)
            override fun setAlpha(alpha:Int){}
            override fun setColorFilter(filter:ColorFilter?){}
            @Deprecated("Required by Drawable") override fun getOpacity()=PixelFormat.TRANSLUCENT
        }
        setWillNotDraw(false)
        if(android.os.Build.VERSION.SDK_INT>=26)defaultFocusHighlightEnabled=false
        setOnClickListener{action()};isFocusable=true
        brush.strokeJoin=Paint.Join.ROUND;brush.strokeCap=Paint.Cap.ROUND
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        val y=maxOf(1,h).toFloat()
        base=stops(0f,0f,0f,y,0xff242423,0xff121212,0xff0b0b0a)
        active=stops(0f,0f,0f,y,0xff524432,0xff2d2417,0xff18140f)
        caption=""
    }
    // The drawable includes the label. Retain the accessible name and Button input behavior.
    override fun onDraw(c:Canvas){}
    override fun scrollTo(x:Int,y:Int)=super.scrollTo(0,0)
    override fun drawableStateChanged(){super.drawableStateChanged();background?.invalidateSelf();invalidate()}
    private fun paintButton(c:Canvas){
        val w=width.toFloat();val h=height.toFloat()
        if(h<1 || w<1)return
        val selected=hasFocus() && hasWindowFocus()
        val stroke=max(1f,.022f*h)
        val r=h*.065f;val pad=stroke*2.5f
        brush.shader=null
        run { brush.style=Paint.Style.FILL;brush.color=if(selected)EliteMetal.raised else EliteMetal.surface
            brush.shader=if(selected||isPressed)active else base
            c.drawRoundRect(pad,pad,w-pad,h-pad,r,r,brush)
            brush.shader=null
            if(selected){
                brush.color=EliteMetal.gold;brush.style=Paint.Style.STROKE;brush.strokeWidth=stroke*1.5f
                c.drawRoundRect(pad,pad,w-pad,h-pad,r,r,brush)
            } }
        if(caption!=text.toString()){
            caption=text.toString()
            label.textSize=h*.405f
            val ratio=min(1f,(w-pad*3f)/(label.measureText(caption)+h*.81f))
            label.textSize*=ratio
            labelWidth=label.measureText(caption);iconSize=h*.54f*ratio;gap=h*.18f*ratio
        }
        val start=(w-iconSize-gap-labelWidth)/2
        label.color=HomeGold.ivory
        c.drawText(caption,start+iconSize+gap,h*.5f-(label.descent()+label.ascent())*.5f,label)
        if(iconSize<=0f)return
        c.save();c.translate(start,(h-iconSize)/2);c.scale(iconSize/24f,iconSize/24f)
        brush.style=if(index==3 && caption.startsWith("Add"))Paint.Style.FILL else Paint.Style.STROKE
        brush.strokeWidth=if(index==2)2.4f else 1.85f
        brush.color=if(selected)EliteMetal.gold else EliteMetal.white
        c.drawPath(icon,brush);c.restore()
    }
}
