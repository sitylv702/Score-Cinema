package com.niteowltv.player

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import androidx.media3.ui.PlayerView
import kotlin.math.roundToInt

/** Presentation and focus for the Elite Live TV browser. PlayerActivity owns playback and guide state. */
internal class EliteLiveBoard(
    private val host:PlayerActivity,
    private val video:PlayerView,
    sections:List<Pair<String,String>>,
    private val navigate:(String)->Unit,
    search:()->Unit,
    information:()->Unit,
    options:()->Unit
):FrameLayout(host) {
    private val phone=host.isHandheld()
    private val narrow=host.portrait
    private val metrics=resources.displayMetrics
    private val scale=if(narrow)minOf(metrics.widthPixels/720f,metrics.heightPixels/1370f)
        else minOf(metrics.widthPixels/1536f,metrics.heightPixels/864f)
    private fun px(n:Int)=(n*scale).roundToInt().coerceAtLeast(1)
    private val platinum=0xfff5f4ef.toInt()
    private val muted=0xffc9c8c5.toInt()
    private val gold=HomeGold.champagne
    private val rim=0xff494844.toInt()
    private val stroke=px(1)
    private val gap=px(10)
    private val inset=px(14)
    private val pad=px(7)
    private fun panel(edge:Int=rim,top:Int=0xff1b1b1c.toInt(),bottom:Int=0xff09090a.toInt())=
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(top,bottom)).apply{
            cornerRadius=px(5).toFloat()
            setStroke(stroke,edge)
        }
    private fun previewFocus()=StateListDrawable().apply{
        addState(intArrayOf(android.R.attr.state_focused),panel(gold,0,0))
        addState(intArrayOf(),ColorDrawable(Color.TRANSPARENT))
    }
    private fun focus(clear:Boolean=false)=StateListDrawable().apply{
        addState(intArrayOf(android.R.attr.state_focused),panel(gold,0x425e431b,0x303d2d18))
        addState(intArrayOf(android.R.attr.state_pressed),panel(gold,0x605e431b,0x503d2d18))
        addState(intArrayOf(),if(clear)ColorDrawable(Color.TRANSPARENT) else panel(0xff826c49.toInt()))
    }
    private fun text(value:String,size:Int,bold:Boolean=false,tint:Int=platinum,lines:Int=1)=TextView(host).apply{
        text=value;setTextColor(tint);setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size).toFloat())
        gravity=Gravity.CENTER_VERTICAL;maxLines=lines;ellipsize=TextUtils.TruncateAt.END
        includeFontPadding=false
        if(bold)typeface=Typeface.DEFAULT_BOLD
    }
    private fun line()=LinearLayout(host).apply{gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false}
    private fun stack()=line().apply{orientation=LinearLayout.VERTICAL}
    private fun weight(n:Float)=LinearLayout.LayoutParams(0,-1,n)
    private fun share(n:Float)=LinearLayout.LayoutParams(-1,0,n)
    private val clock=TextClock(host).apply{
        timeZone="America/Los_Angeles";format12Hour="h:mm a";format24Hour="HH:mm"
        setTextColor(platinum);setTextSize(0,px(if(narrow)21 else 29).toFloat())
        typeface=Typeface.DEFAULT_BOLD;gravity=Gravity.CENTER
    }
    private val weather=text("",if(narrow)21 else 26,true)
    private val connection=text("",if(narrow)20 else 24,true).apply{gravity=Gravity.CENTER}
    private val masthead=line().apply{
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xff161618.toInt(),Color.BLACK,0xff101011.toInt()))
        addView(EliteStadium(host),weight(if(narrow)1.3f else 2.65f))
        addView(clock,weight(.46f))
        for(field in listOf(weather,connection)){
            addView(View(host).apply{setBackgroundColor(0xff837963.toInt())},stroke,px(34))
            field.gravity=Gravity.CENTER
            addView(field,weight(if(field===weather).46f else .44f))
        }
    }
    private val bar=line().apply{
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xff262628.toInt(),0xff0e0e0f.toInt(),0xff171718.toInt()))
        setPadding(pad,0,pad,0)
    }
    val tabs=sections.map{(label,key)->
        text(label,if(narrow)24 else 25,key=="live",if(key=="live")gold else platinum).apply{
            tag="live-tab-$key";gravity=Gravity.CENTER;isFocusable=true
            background=focus(true)
            if(key=="live")foreground=GradientDrawable().apply{setColor(gold);setSize(px(130),px(3))}.let{
                android.graphics.drawable.LayerDrawable(arrayOf(it)).apply{
                    setLayerGravity(0,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                    setLayerWidth(0,px(124));setLayerHeight(0,px(3))
                }
            }
            setOnClickListener{navigate(key)}
            bar.addView(this,if(narrow)LinearLayout.LayoutParams(px(156),-1) else weight(1f))
        }
    }
    private val navigation=if(narrow)HorizontalScrollView(host).apply{
        isFocusable=false;isHorizontalScrollBarEnabled=false;addView(bar,-2,-1)
    } else bar
    private fun directory(key:String)=ListView(host).apply{
        tag=key;isFocusable=true;isFocusableInTouchMode=false;isVerticalScrollBarEnabled=true
        divider=ColorDrawable(0xff393938.toInt());dividerHeight=stroke
        setDrawSelectorOnTop(true);setSelector(focus(true))
        setPadding(stroke,0,stroke,stroke)
    }
    val categories=directory("live-categories")
    val channels=directory("live-channels")
    private val searchButton=ImageButton(host).apply{
        tag="live-category-search";contentDescription="Search categories";background=focus(true)
        setPadding(pad,pad,pad,pad);setImageDrawable(Symbol(4,px(33),platinum));isFocusable=true
        setOnClickListener{search()}
    }
    private val sidebar=stack().apply{
        background=panel()
        addView(line().apply{
            setPadding(inset,0,pad,0)
            addView(text("Categories",if(narrow)24 else 29,true),weight(1f))
            addView(searchButton,px(if(narrow)49 else 64),-1)
        },-1,px(if(narrow)70 else 76))
        addView(categories,share(1f))
    }
    private val empty=text("No channels in this category",23,false,muted,2).apply{
        gravity=Gravity.CENTER;visibility=GONE
    }
    private val rows=stack().apply{
        background=panel()
        addView(columnLabels(),-1,px(if(narrow)70 else 45))
        addView(FrameLayout(host).apply{addView(channels,-1,-1);addView(empty,-1,-1)},share(1f))
    }
    private val station=text("",if(narrow)21 else 20,false,muted)
    private val program=text("",if(narrow)25 else 27,true,platinum,2)
    private val whenPlaying=text("",if(narrow)20 else 21,false,muted)
    private val upcoming=text("",if(narrow)21 else 22,false,platinum,2)
    private val slotTime=text("",if(narrow)19 else 20,false,muted)
    private val progress=ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal).apply{
        progressTintList=ColorStateList.valueOf(gold)
        progressBackgroundTintList=ColorStateList.valueOf(0xff494846.toInt())
        max=1000;visibility=INVISIBLE;tag="live-progress"
    }
    private val actions=line()
    private fun action(index:Int,label:String,run:()->Unit)=Button(host).apply{
        tag="live-action-$index";text=label;isAllCaps=false;gravity=Gravity.CENTER;isFocusable=true
        contentDescription=label;setTextSize(0,px(if(narrow)19 else 16).toFloat())
        minWidth=0;minHeight=0;minimumWidth=0;minimumHeight=0
        setPadding(0,0,0,0);setTextColor(platinum);stateListAnimator=null;background=focus()
        includeFontPadding=false;isSingleLine=true;compoundDrawablePadding=px(5)
        setCompoundDrawablesWithIntrinsicBounds(null,Symbol(index,px(if(narrow)34 else 32),gold),null,null)
        setOnClickListener{run()}
        actions.addView(this,weight(if(index==0)1.18f else if(index==1)1.07f else 1f).apply{if(index>0)marginStart=px(7)})
    }
    private val controls=listOf(
        action(0,"Fullscreen"){host.expand(true)},
        action(1,"Favorite"){host.playing?.let{host.toggle(it)}},
        action(2,"Info",information),action(3,"More",options))
    val favorite get()=controls[1]
    private val metadata=stack().apply{
        tag="live-info";setPadding(inset,pad,inset,pad)
        if(narrow)addView(line().apply{
            addView(text("Now Playing",23,true,gold),-2,-1)
            addView(station,weight(1f).apply{marginStart=gap})
        },share(1f)) else{
            addView(text("Now Playing",24,true,gold),share(1.05f))
            addView(station,share(.88f))
            addView(View(host).apply{setBackgroundColor(rim)},-1,stroke)
        }
        addView(program,share(if(narrow)1.5f else 1.65f))
        addView(whenPlaying,share(.81f))
        addView(progress,-1,px(17))
        addView(upcoming,share(1.28f))
        addView(slotTime,share(.79f))
    }
    private val details=stack().apply{
        background=panel()
        if(narrow){
            addView(metadata,share(1f))
            addView(actions,LinearLayout.LayoutParams(-1,px(80)).apply{leftMargin=pad;rightMargin=pad;bottomMargin=pad})
        }else{
            addView(metadata,share(1f))
            addView(actions,LinearLayout.LayoutParams(-1,px(89)).apply{leftMargin=gap;rightMargin=gap;bottomMargin=inset})
        }
    }
    private val chrome=listOf(masthead,navigation,sidebar,rows,details)
    private var beforeFull:View?=null
    init{
        tag="elite-live-board";setBackgroundColor(Color.BLACK)
        for(v in chrome)addView(v,LayoutParams(-1,-1))
        video.tag="live-preview";video.isFocusable=true;video.contentDescription="Video preview, open fullscreen"
        video.foreground=previewFocus()
        addView(video,LayoutParams(-1,-1))
        host.title=station;host.status=program;host.info=metadata;host.detail=metadata;host.star=favorite
        refreshHeader()
    }
    private fun refreshHeader(){
        val saved=host.getSharedPreferences("home-dashboard",Context.MODE_PRIVATE)
        val conditions=HomeWeather.display(saved,System.currentTimeMillis())
        weather.text=if("unavailable" in conditions)"—" else conditions.replace("Las Vegas, NV","").trim()
            .substringBefore("°F").trim().replace(Regex("\\s+")," ")+"°F"
        val online=runCatching{
            val cm=host.getSystemService(ConnectivityManager::class.java)
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
        }.getOrDefault(false)
        connection.text=if(online)"Online" else "Offline"
        connection.setCompoundDrawablesWithIntrinsicBounds(Dot(px(14),if(online)0xff6ccc70.toInt() else 0xff898886.toInt()),null,null,null)
        connection.compoundDrawablePadding=px(6)
    }
    override fun onMeasure(ws:Int,hs:Int){
        val w=MeasureSpec.getSize(ws);val h=MeasureSpec.getSize(hs)
        setMeasuredDimension(w,h)
        fun put(v:View,x:Int,y:Int,width:Int,height:Int){
            val lp=v.layoutParams as LayoutParams;lp.leftMargin=x;lp.topMargin=y
            v.measure(MeasureSpec.makeMeasureSpec(width.coerceAtLeast(1),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1),MeasureSpec.EXACTLY))
        }
        if(host.full){put(video,0,0,w,h);return}
        val head=px(if(narrow)87 else 76)
        val nav=px(if(narrow)68 else 49)
        put(masthead,0,0,w,head);put(navigation,0,head,w,nav)
        val top=head+nav+gap
        val bottom=h-gap
        if(narrow){
            val vh=(w*9+8)/16
            val infoHeight=px(318)
            put(video,0,top,w,vh)
            put(details,pad,top+vh+pad,w-pad*2,infoHeight)
            val y=top+vh+pad+infoHeight+gap
            val cut=(w*.312f).roundToInt()
            put(sidebar,pad,y,cut-pad,bottom-y)
            put(rows,cut+pad,y,w-cut-2*pad,bottom-y)
        }else{
            val x=w/4
            val vw=minOf((w*.493f).roundToInt(),((bottom-top)*.609f*16/9).toInt())
            val vh=(vw*9+8)/16
            put(sidebar,pad,top,x-pad-gap,bottom-top)
            put(video,x,top,vw,vh)
            put(details,x+vw+gap,top,w-pad-x-vw-gap,vh)
            put(rows,x,top+vh+gap,w-x-pad,bottom-top-vh-gap)
        }
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
        for(i in 0 until childCount){
            val child=getChildAt(i)
            if(child.visibility==GONE)continue
            val p=child.layoutParams as LayoutParams
            child.layout(p.leftMargin,p.topMargin,p.leftMargin+child.measuredWidth,p.topMargin+child.measuredHeight)
        }
    }
    private fun columnLabels()=line().apply{
        setPadding(gap,0,gap,0)
        fun col(label:String,portion:Float,center:Boolean=false){
            addView(text(label,20,true,muted).apply{if(center)gravity=Gravity.CENTER},weight(portion))
        }
        if(narrow){col("#",.9f,true);col("Channel / Guide",4.6f);col("★",.55f,true)}
        else{
            col("#",.71f,true);col("Logo",.94f,true);col("Channel",1.90f)
            col("Current Program",3.8f);col("Next / Time",3f);col("★",.49f,true)
        }
    }
    private inner class Category:LinearLayout(host){
        private val name=text("",if(narrow)22 else 24,false,platinum,if(narrow)2 else 1)
        private val count=text("",if(narrow)18 else 22,false,muted)
        private val active=panel(0x7666502b,0xff382e1c.toInt(),0xff1b1710.toInt())
        init{
            gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false;minimumHeight=px(if(narrow)92 else 63)
            setPadding(if(narrow)pad else inset,0,if(narrow)pad else inset,0)
            addView(name,LinearLayout.LayoutParams(0,-2,1f))
            addView(count,LinearLayout.LayoutParams(-2,-2).apply{marginStart=pad})
        }
        fun show(key:String,total:Int){
            name.text=key.removePrefix("› ");count.text=String.format("%,d",total)
            val selected=host.selectedGroup==key
            background=if(selected)active else null
            name.setTextColor(if(selected)gold else platinum)
        }
    }
    private inner class Channel:LinearLayout(host){
        val number=text("",if(narrow)19 else 21,false,muted)
        val logo=ImageView(host).apply{scaleType=ImageView.ScaleType.FIT_CENTER}
        val name=text("",if(narrow)22 else 21,true)
        val current=text("",if(narrow)20 else 21)
        val next=text("",if(narrow)19 else 20,false,muted)
        val saved=text("",if(narrow)25 else 29)
        private val active=panel(0x706c562c,0xff2c271e.toInt(),0xff171511.toInt())
        init{
            gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false;setPadding(gap,0,gap,0)
            minimumHeight=px(if(narrow)115 else if(phone)67 else 46)
            number.gravity=Gravity.CENTER;saved.gravity=Gravity.CENTER
            if(narrow){
                addView(stack().apply{
                    addView(logo,-1,px(40));addView(number,-1,px(28))
                },LinearLayout.LayoutParams(0,-2,.9f))
                addView(stack().apply{
                    addView(name,-1,px(32));addView(current,-1,px(29));addView(next,-1,px(28))
                },LinearLayout.LayoutParams(0,-2,4.6f))
                addView(saved,LinearLayout.LayoutParams(0,-2,.55f))
            }else{
                fun col(view:View,f:Float,h:Int=-2){addView(view,LinearLayout.LayoutParams(0,h,f))}
                logo.setPadding(pad,0,inset,0);name.setPadding(0,0,pad,0);current.setPadding(0,0,gap,0)
                col(number,.71f);col(logo,.94f,px(36));col(name,1.90f);col(current,3.8f);col(next,3f);col(saved,.49f)
            }
        }
        fun show(s:Station,index:Int,favorite:Boolean){
            tag="live-channel-"+s.key
            number.text=s.number.ifBlank{(index+1).toString()}
            host.logoLoader.bind(logo,s.logo,SportsMarks.forOptionalStation(s))
            name.text=s.name
            val guide=host.scheduleFor(s)
            val wall=System.currentTimeMillis()
            current.text=GuideWindow.program(guide,wall)?.title?:"—"
            next.text=GuideWindow.upcoming(guide,wall,1).firstOrNull()?.let{
                host.time(it.start)+"  "+it.title
            }?:"—"
            saved.text=if(favorite)"★" else "☆"
            saved.setTextColor(if(favorite)gold else muted)
            highlight(host.playing?.key)
        }
        fun highlight(key:String?){
            val next=if(key!=null && tag=="live-channel-"+key)active else null
            if(background!==next)background=next
        }
    }
    fun bindLists(size:(String)->Int,isFavorite:(String)->Boolean,choose:(String)->Unit,
                  selected:(Station)->Unit,onIdle:()->Unit){
        categories.adapter=LiveRows({host.groupNames.size}){i,old->
            val key=host.groupNames[i]
            (old as? Category?:Category()).apply{show(key,size(key))}
        }
        categories.setOnItemClickListener{_,_,index,_->host.groupNames.getOrNull(index)?.let(choose)}
        channels.adapter=LiveRows({host.filtered.size}){i,old->
            val s=host.filtered[i]
            (old as? Channel?:Channel()).apply{show(s,i,isFavorite(s.key))}
        }
        channels.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:AdapterView<*>?){}
            override fun onItemSelected(parent:AdapterView<*>?,v:View?,pos:Int,id:Long){
                if(channels.hasFocus() && !host.full && pos in host.filtered.indices)host.position=pos
            }
        }
        channels.setOnScrollListener(object:AbsListView.OnScrollListener{
            override fun onScroll(parent:AbsListView?,first:Int,count:Int,total:Int){}
            override fun onScrollStateChanged(parent:AbsListView?,state:Int){
                if(state==AbsListView.OnScrollListener.SCROLL_STATE_IDLE && !host.full)onIdle()
            }
        })
        channels.setOnItemClickListener{_,_,index,_->
            val s=host.filtered.getOrNull(index)?:return@setOnItemClickListener
            host.position=index
            selected(s)
        }
        channels.setOnItemLongClickListener{_,_,index,_->
            host.filtered.getOrNull(index)?.let{host.options(it)}
            true
        }
    }
    fun changed(searching:Boolean){
        empty.visibility=if(host.filtered.isEmpty())VISIBLE else GONE
        empty.text=when{
            searching->"Searching…"
            host.query.isNotBlank()->"No matching channels"
            else->"No channels in this category"
        }
    }
    private var lastStation:String?=null
    private var headerAt=0L
    fun update(s:Station,show:Show?,instant:Long,next:Show?,saved:Boolean){
        val wall=System.currentTimeMillis()
        if(wall-headerAt>=60000){refreshHeader();headerAt=wall}
        if(lastStation!=s.key){
            lastStation=s.key
            for(i in 0 until channels.childCount)(channels.getChildAt(i) as? Channel)?.highlight(s.key)
        }
        fun textIfChanged(view:TextView,value:String){if(view.text!=value)view.text=value}
        textIfChanged(station,s.name+(if(s.number.isBlank())"" else "  ·  Ch. "+s.number))
        textIfChanged(program,show?.title?:host.guideState)
        textIfChanged(whenPlaying,show?.let{host.time(it.start)+" – "+host.time(it.end)}?:"")
        if(show!=null && show.end>show.start){
            progress.visibility=VISIBLE
            progress.progress=((instant-show.start)*1000/(show.end-show.start)).toInt().coerceIn(0,1000)
        }else progress.visibility=INVISIBLE
        textIfChanged(upcoming,next?.let{"Next: "+it.title}?:"")
        textIfChanged(slotTime,next?.let{host.time(it.start)+" – "+host.time(it.end)}?:"")
        favorite.isSelected=saved
        textIfChanged(favorite,if(saved)"Saved" else "Favorite")
        favorite.contentDescription=if(saved)"Remove from Favorites" else "Add to Favorites"
    }
    private var returnIndex=0
    private var returnY=0
    private fun remember(){
        val pos=channels.selectedItemPosition.takeIf{it in host.filtered.indices}?:host.position
        returnIndex=pos;host.position=pos
        returnY=channels.getChildAt(pos-channels.firstVisiblePosition)?.top?:0
    }
    private fun toChannels(){
        if(host.filtered.isEmpty()){categories.requestFocus();return}
        val pos=returnIndex.coerceIn(host.filtered.indices)
        host.position=pos;channels.requestFocus();channels.setSelectionFromTop(pos,returnY)
    }
    private fun toCategories(){
        val i=host.groupNames.indexOf(host.selectedGroup).coerceAtLeast(0)
        if(host.groupNames.isEmpty()){searchButton.requestFocus();return}
        categories.requestFocus()
        if(categories.selectedItemPosition!=i)categories.setSelection(i)
    }
    fun key(code:Int,choose:(String)->Unit):Boolean{
        val focus=findFocus()?:return false
        val left=KeyEvent.KEYCODE_DPAD_LEFT;val right=KeyEvent.KEYCODE_DPAD_RIGHT
        val up=KeyEvent.KEYCODE_DPAD_UP;val down=KeyEvent.KEYCODE_DPAD_DOWN
        val control=controls.indexOf(focus)
        val tab=tabs.indexOf(focus)
        when{
            focus===categories->when(code){
                right->{
                    val key=host.groupNames.getOrNull(categories.selectedItemPosition)?:return true
                    if(key!=host.selectedGroup)choose(key) else toChannels()
                }
                up->if(categories.selectedItemPosition<=0)searchButton.requestFocus() else return false
                left->tabs[1].requestFocus()
                else->return false
            }
            focus===searchButton->when(code){
                down->toCategories()
                right->toChannels()
                up->tabs[1].requestFocus()
                else->return false
            }
            focus===channels->when(code){
                left->{remember();toCategories()}
                up->if(channels.selectedItemPosition<=0){remember();video.requestFocus()}else return false
                right->{remember();controls[0].requestFocus()}
                else->return false
            }
            video.hasFocus() || control>=0->when(code){
                up->tabs[1].requestFocus()
                down->toChannels()
                right->controls[(control+1).coerceAtMost(controls.lastIndex)].requestFocus()
                left->when{
                    control>0->controls[control-1].requestFocus()
                    control==0->video.requestFocus()
                    else->toCategories()
                }
                else->return false
            }
            tab>=0->when(code){
                down->if(tab<=1)toCategories() else video.requestFocus()
                left->tabs[(tab-1).coerceAtLeast(0)].requestFocus()
                right->tabs[(tab+1).coerceAtMost(tabs.lastIndex)].requestFocus()
                else->return false
            }
            else->return false
        }
        return true
    }
    fun expanded(on:Boolean){
        if(on){
            beforeFull=findFocus()
            if(channels.hasFocus())remember()
        }
        chrome.forEach{it.visibility=if(on)GONE else VISIBLE}
        video.foreground=if(on)null else previewFocus()
        requestLayout()
        if(on)video.requestFocus() else{
            val target=beforeFull
            beforeFull=null
            if(!isInTouchMode){
                if(target==null || target===channels || !target.isShown || !target.requestFocus())toChannels()
            }
        }
    }
    private class Dot(private val size:Int,color:Int):Drawable(){
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{this.color=color}
        override fun getIntrinsicWidth()=size
        override fun getIntrinsicHeight()=size
        override fun draw(c:Canvas){c.drawCircle(bounds.exactCenterX(),bounds.exactCenterY(),size*.43f,paint)}
        override fun setAlpha(alpha:Int){paint.alpha=alpha}
        override fun setColorFilter(f:ColorFilter?){paint.colorFilter=f}
        override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
    private class Symbol(private val index:Int,private val size:Int,color:Int):Drawable(){
        private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{
            this.color=color;style=Paint.Style.STROKE;strokeWidth=1.7f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
        }
        private val star=Path().apply{
            for(i in 0..9){
                val theta=i*Math.PI/5-Math.PI/2
                val r=if(i%2==0)14f else 6.3f
                val x=16+r*kotlin.math.cos(theta).toFloat();val y=16+r*kotlin.math.sin(theta).toFloat()
                if(i==0)moveTo(x,y)else lineTo(x,y)
            }
            close()
        }
        override fun getIntrinsicWidth()=size
        override fun getIntrinsicHeight()=size
        override fun isStateful()=index==1
        override fun onStateChange(state:IntArray):Boolean{
            pen.style=if(index==1 && android.R.attr.state_selected in state)Paint.Style.FILL else Paint.Style.STROKE
            invalidateSelf();return true
        }
        override fun draw(c:Canvas){
            c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat());c.scale(bounds.width()/32f,bounds.height()/32f)
            when(index){
                0->repeat(4){c.drawLine(4f,11f,4f,4f,pen);c.drawLine(4f,4f,11f,4f,pen);c.rotate(90f,16f,16f)}
                1->c.drawPath(star,pen)
                2->{c.drawCircle(16f,16f,13f,pen);c.drawLine(16f,14f,16f,23f,pen);c.drawCircle(16f,9f,.7f,pen)}
                3->{pen.style=Paint.Style.FILL;for(x in 6..26 step 10)c.drawCircle(x.toFloat(),16f,2.4f,pen)}
                4->{c.drawCircle(13f,13f,9.5f,pen);c.drawLine(20f,20f,28f,28f,pen)}
            }
            c.restore()
        }
        override fun setAlpha(alpha:Int){pen.alpha=alpha}
        override fun setColorFilter(f:ColorFilter?){pen.colorFilter=f}
        override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
}
