package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

/** Four independent photo regions, decoded once by DashboardArt. No baked labels or controls. */
internal class DiscoveryPhoto(ui:SportsSkin,private val piece:Int):View(ui.a){
    private val paint=Paint(Paint.FILTER_BITMAP_FLAG)
    private val src=Rect()
    private val box=RectF()
    private val fade=Paint()
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int){
        val hero=piece==3
        fade.shader=LinearGradient(0f,0f,0f,h.toFloat(),
            intArrayOf(0x14000916,0,0xb800050b.toInt(),0xfe030910.toInt()),
            if(hero)floatArrayOf(0f,.48f,.8f,1f) else floatArrayOf(0f,.43f,.66f,.91f),Shader.TileMode.CLAMP)
        box.set(0f,if(piece==2)-h*.12f else 0f,w.toFloat(),h*if(piece==3)1f else .94f)
    }
    override fun onDraw(c:Canvas){
        DashboardArt.frame(this,R.drawable.discovery_atlas)?.let{b->
            val x=piece%2*b.width/2;val y=piece/2*b.height/2
            src.set(x+2,y+2,x+b.width/2-2,y+b.height/2-2)
            c.drawBitmap(b,src,box,paint)
        }
        c.drawPaint(fade)
    }
}
internal fun SportsSkin.chrome(text:String,size:Float,align:Int=Gravity.CENTER)=with(this){
    line(text,size,true,true,align).apply{
        letterSpacing=-.024f
        addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->
            paint.shader=LinearGradient(0f,height*.04f,0f,height*.96f,
                intArrayOf(0xff758392.toInt(),white,white,0xff97a3b1.toInt(),0xffeff6ff.toInt(),0xff8e99a4.toInt()),
                floatArrayOf(0f,.24f,.45f,.54f,.78f,1f),Shader.TileMode.CLAMP)
        }
    }.fit(10f)
}
internal fun SportsSkin.glass(r:Int=14)=if(platinum)GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xff222223.toInt(),0xff0b0b0c.toInt(),0xff040404.toInt(),0xff151515.toInt())).apply{cornerRadius=px(minOf(6,r)).toFloat();setStroke(maxOf(1,px(1)),0xb095825f.toInt())} else GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
    0xff182937.toInt(),0xff07121b.toInt(),0xff000308.toInt(),0xff030b13.toInt(),0xff10212e.toInt())).apply{
    cornerRadius=px(r).toFloat();setStroke(maxOf(1,px(1)),0x909cb4c6.toInt())

}
// Photographs and league marks use the existing image cache and retain bundled fallbacks.
private fun logo(l:String)=when(l){
    "NFL","NBA","MLB","NHL","UFC","WNBA"->"https://a.espncdn.com/i/teamlogos/leagues/500/"+l.lowercase()+".png"
    "NASCAR Cup"->"https://a.espncdn.com/combiner/i?img=/redesign/assets/img/icons/ESPN-icon-NASCAR.png"
    "PGA Tour"->"https://a.espncdn.com/combiner/i?img=/i/teamlogos/leagues/500/pgatour.png"
    else->""
}
internal fun SportsSkin.mark(l:String)=ImageView(a).apply{
    scaleType=ImageView.ScaleType.FIT_CENTER
    a.logoLoader.bind(this,logo(l),SportsMarks.forLeague(l))
}
/** Only the Browse by League rail uses these local, transparent marks.
 * Keep the small station fallbacks and the player image cache independent. */
private fun SportsSkin.browseMark(key:String):ImageView{
    val art=when(key){
        "NFL"->R.drawable.zz_row_nfl
        "NBA"->R.drawable.zz_row_nba
        "MLB"->R.drawable.zz_row_mlb
        "NHL"->R.drawable.zz_row_nhl
        "UFC"->R.drawable.zz_row_ufc
        "WNBA"->R.drawable.zz_row_wnba
        "Boxing"->R.drawable.zz_row_boxing
        "NASCAR Cup"->R.drawable.zz_row_nascar
        "PGA Tour"->R.drawable.zz_row_pga
        "Soccer"->R.drawable.zz_row_soccer
        "NCAA"->R.drawable.zz_row_ncaa
        else->when{
            key.startsWith("NCAA ")->R.drawable.zz_row_ncaa
            Scoreboards.sport(key)=="Soccer"->R.drawable.zz_row_soccer
            else->SportsMarks.forLeague(key)
        }
    }
    return object:ImageView(a){
        init {
            scaleType=ScaleType.FIT_CENTER
            if(key=="NASCAR Cup")setPadding(px(4),0,px(4),0)
        }
        // Reduce from the original in filtered stages once per size. A single
        // 500 -> 77 px draw can skip fine strokes on a 1080p Android TV.
        override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
            super.onSizeChanged(w,h,oldw,oldh)
            if(w<=0 || h<=0)return
            val mark=context.getDrawable(art)
            if(mark !is android.graphics.drawable.BitmapDrawable){
                setImageDrawable(mark)
                return
            }
            val src=mark.bitmap
            val ratio=minOf(1f,w.toFloat()/src.width,h.toFloat()/src.height)
            val scaled=androidx.core.graphics.BitmapCompat.createScaledBitmap(src,
                (src.width*ratio).roundToInt().coerceAtLeast(1),(src.height*ratio).roundToInt().coerceAtLeast(1),null,false)
            setImageBitmap(scaled)
        }
    }
}
internal fun SportsSkin.badge(url:String,default:Int=0,crop:Boolean=false)=ImageView(a).apply{
    scaleType=if(crop)ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
    a.logoLoader.bind(this,url,default)
}

/** Keep photo corners and the inset metallic edge identical on hardware and software canvases. */
internal class DiscoveryFrame(ui:SportsSkin,r:Int):FrameLayout(ui.a){
    private val curve=ui.px(r).toFloat()
    private val metal=ui.platinum
    private val outlinePath=Path()
    private val stroke=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE
        strokeWidth=ui.scale.coerceAtLeast(1f)
    }
    init{background=ui.glass(r)}
    override fun onSizeChanged(w:Int,h:Int,oldW:Int,oldH:Int){
        val edge=stroke.strokeWidth*.5f
        outlinePath.reset()
        outlinePath.addRoundRect(edge,edge,w-edge,h-edge,curve,curve,Path.Direction.CW)
        stroke.shader=LinearGradient(0f,0f,0f,h.toFloat(),
            if(metal)intArrayOf(0xbad1cabc.toInt(),0x708c867d,0x708c867d,0xbad6b771.toInt()) else intArrayOf(0xb3d0e8f6.toInt(),0x6087a0b4,0x6087a0b4,0x98a4c2d6.toInt()),
            floatArrayOf(0f,.16f,.84f,1f),Shader.TileMode.CLAMP)
    }
    override fun dispatchDraw(canvas:Canvas){
        val saved=canvas.save()
        canvas.clipPath(outlinePath)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saved)
        canvas.drawPath(outlinePath,stroke)
    }
}

/** Cell widths follow the available space, including after in-place phone rotation. */
internal class DiscoveryRow(val ui:SportsSkin,val desired:Int):HorizontalScrollView(ui.a){
    val strip=ui.a.box(false)
    init{
        isFocusable=false;isHorizontalScrollBarEnabled=true;scrollBarSize=ui.px(1);scrollBarStyle=SCROLLBARS_INSIDE_INSET
        overScrollMode=OVER_SCROLL_NEVER
        addView(strip,-2,-1)
    }
    fun append(v:View){
        val gap=if(strip.childCount==0)0 else ui.px(5)
        strip.addView(v,LinearLayout.LayoutParams(1,-1).apply{marginStart=gap})
    }
    override fun onMeasure(w:Int,h:Int){
        val width=MeasureSpec.getSize(w)
        val per=ui.px(if(desired==3)113 else 57)
        val count=if(ui.phone)(width/per).coerceIn(1,desired) else desired
        val total=width-ui.px(5)*(count-1)
        for(i in 0 until strip.childCount){
            val v=strip.getChildAt(i)
            val size=total/count+if(i%count<total%count)1 else 0
            if(v.layoutParams.width!=size)v.layoutParams=v.layoutParams.apply{this.width=size}
        }
        super.onMeasure(w,h)
    }
}

/** A single, lazily decoded image provides all four edge-to-edge menu photos. */
internal class CenterPhoto(private val ui:SportsSkin,private val part:Int):View(ui.a){
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG)
    private val src=Rect()
    private val dest=RectF()
    private val fade=Paint()
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        if(h>0)fade.shader=LinearGradient(0f,h*.52f,0f,h.toFloat(),
            intArrayOf(0,0x4d000000,0xf8000000.toInt()),floatArrayOf(0f,.47f,1f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(c:Canvas){
        val atlas=DashboardArt.frame(this,R.drawable.zz_sports_center)?:return
        val w=atlas.width/2;val h=atlas.height/2
        val x=part%2*w;val y=part/2*h
        src.set(x+2,y+2,x+w-2,y+h-2)
        val scale=maxOf(width.toFloat()/src.width(),height.toFloat()/src.height())
        val dx=(width-src.width()*scale)/2
        val dy=(height-src.height()*scale)*.36f
        dest.set(dx,dy,dx+src.width()*scale,dy+src.height()*scale)
        c.drawBitmap(atlas,src,dest,ink);c.drawPaint(fade)
    }
}
internal class DiscoveryPanels(private val ui:SportsSkin,private val center:SportsCenter,
    private val browse:(String)->Unit,private val cycle:(Int)->Unit){
    private val a=ui.a
    private val title=ui.line("",13f,true)
    private val year=ui.line("",10f,false,false,Gravity.CENTER,ui.silver)
    private val leagueLogo=ImageView(a)
    private val table=a.box(false)
    private val matchup=FrameLayout(a)
    private val shortcuts=DiscoveryRow(ui,11)
    private var rendered:HomeEvent?=null
    private var featureLine:TextView?=null
    private fun featureText(e:HomeEvent,g:Match):String{
        val state=when{
            g.state=="post"->GameFinish.label(g)
            g.state=="delayed"->g.detail.ifBlank{"Delayed"}
            g.state=="in"->if(e.live)g.detail.ifBlank{"Live"} else "Awaiting update"
            g.state=="unconfirmed"->"Awaiting update"
            else->GameCalendar.format(g.start,"EEE, MMM d    │    h:mm a z")
        }
        val points=if(g.state=="in" || g.state=="post" || g.state=="delayed")e.score else ""
        return listOf((if(e.live)"LIVE  ·  " else "")+g.league,points,state,e.network.ifBlank{g.networks.firstOrNull().orEmpty()})
            .filter{it.isNotBlank()}.joinToString("    │    ")
    }
    private var loading:Boolean?=null
    private var brands=listOf<String>()
    private fun shell(key:String)=DiscoveryFrame(ui,6).apply{
        tag=key
        val inset=ui.px(1);setPadding(inset,inset,inset,inset)
    }
    private fun heading(name:String)=with(ui){
        a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            addView(View(a).apply{
                background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(
                    0xfffae4b0.toInt(),0xff9d7842.toInt(),gold));rotation=26f
            },LinearLayout.LayoutParams(px(8),px(24)).apply{marginStart=px(9);marginEnd=px(8)})
            slot(chrome(name,if(phone)16.5f else 19.5f,left))
        }
    }
    private fun arrow(delta:Int,week:Boolean=false)=with(ui){
        val name=if(delta<0)"Previous" else "Next"
        line(if(delta<0)"‹" else "›",if(week)34f else 24f,true,color=gold).apply{
            tag=if(week)if(delta<0)"week-prev" else "week-next" else "leaders-"+name.lowercase()
            action(this,name+if(week)" matchup" else " league",4){if(week)slide(delta)else cycle(delta)}
        }
    }
    private val previous=arrow(-1,true)
    private val forward=arrow(1,true)
    private val dots=a.box(false).apply{gravity=Gravity.CENTER}
    private var slide:(Int)->Unit={}
    private var entered=false
    var interacting=false;private set
    private var filter=WeekFilter.FOLLOWING
    private var options=listOf(WeekFilter.FOLLOWING,WeekFilter.ALL)
    private var select:(String)->Unit={}
    private var menu:ListPopupWindow?=null
    val filterButton:TextView=with(ui){
        line("",13.5f,true,color=gold).fit(9f).apply{
            tag="week-filter";background=glass(5);setPadding(px(5),0,px(5),0)
            action(this,"Game of the Week leagues",5){showFilter()}
        }
    }
    fun filter(choice:String,items:List<String>,onSelect:(String)->Unit){
        select=onSelect
        if(items!=options || choice!=filter)closeFilter()
        filter=choice;options=items
        val title="$choice  ▾"
        if(filterButton.text!=title)filterButton.text=title
        filterButton.contentDescription="Game of the Week, $choice, choose league"
    }
    fun closeFilter(){menu?.dismiss()}
    private fun showFilter():Unit=with(ui){
        if(menu!=null || !filterButton.isAttachedToWindow)return@with
        val choices=options
        val active=choices.indexOf(filter).coerceAtLeast(0)
        val h=px(if(phone)46 else 35)
        val popup=ListPopupWindow(a)
        popup.anchorView=filterButton
        popup.width=minOf(px(234),a.resources.displayMetrics.widthPixels-px(22))
        popup.height=minOf(h*minOf(choices.size,6)+px(4),(a.resources.displayMetrics.heightPixels/2-px(24)).coerceAtLeast(h))
        popup.isModal=true
        popup.inputMethodMode=PopupWindow.INPUT_METHOD_NOT_NEEDED
        popup.setBackgroundDrawable(glass(5))
        var cursor=active
        popup.setListSelector(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        popup.setAdapter(object:BaseAdapter(){
            override fun getCount()=choices.size
            override fun getItem(position:Int)=choices[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View{
                val row=convertView as? TextView?:line("",15f,true,false,left).fit(10f).apply{
                    layoutParams=AbsListView.LayoutParams(-1,h);setPadding(px(9),0,px(9),0)
                }
                row.text=(if(position==active)"✓  " else "")+choices[position]
                row.setTextColor(if(position==active)gold else white)
                row.background=if(position==cursor)Signature.shape(0x35d9ac6c,gold,px(2),px(4).toFloat()) else null
                return row
            }
        })
        fun pick(i:Int){popup.dismiss();select(choices[i])}
        popup.setOnItemClickListener{_,_,i,_->pick(i)}
        popup.setOnDismissListener{
            menu=null
            if(!phone && filterButton.isShown)filterButton.requestFocus()
        }
        menu=popup
        popup.show()
        popup.listView?.apply{
            tag="week-options"
            setOnKeyListener{_,key,event->
                val step=when(key){
                    KeyEvent.KEYCODE_DPAD_UP->-1
                    KeyEvent.KEYCODE_DPAD_DOWN->1
                    KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER->0
                    else->return@setOnKeyListener false
                }
                if(step==0){
                    if(event.action==KeyEvent.ACTION_UP && !event.isCanceled)pick(cursor)
                }else if(event.action==KeyEvent.ACTION_DOWN){
                    cursor=(cursor+step).coerceIn(0,choices.lastIndex)
                    setSelection(cursor);invalidateViews()
                }
                true
            }
        }
        popup.setSelection(active)
    }
    val hero=with(ui){shell("week").apply{
        addView(DiscoveryPhoto(ui,3),-1,-1)
        addView(matchup,-1,-1)
        addView(a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            setPadding(0,0,px(5),0)
            slot(heading("GAME OF THE WEEK").apply{
                background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0xf8131313.toInt(),0x90121212.toInt(),0))
            })
            addView(filterButton,px(if(phone)133 else 154),px(if(phone)28 else 24))
        },FrameLayout.LayoutParams(-1,px(if(phone)30 else 27),Gravity.TOP))
        for(b in listOf(previous,forward)){
            val side=if(b===previous)Gravity.START else Gravity.END
            addView(b,FrameLayout.LayoutParams(px(if(phone)38 else 25),px(66),Gravity.CENTER_VERTICAL or side))
        }
        addView(dots,FrameLayout.LayoutParams(-1,px(18),Gravity.BOTTOM))
        if(!phone){
            previous.isFocusable=false;forward.isFocusable=false
            descendantFocusability=ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        setOnTouchListener{_,ev->
            interacting=ev.actionMasked!=MotionEvent.ACTION_CANCEL && ev.actionMasked!=MotionEvent.ACTION_UP
            false
        }
    }}
    private var page=-1
    private var total=0
    fun pagination(index:Int,count:Int,move:(Int)->Unit){
        slide=move
        if(page==index && total==count)return
        page=index;total=count
        previous.visibility=if(count>1)View.VISIBLE else View.GONE
        forward.visibility=previous.visibility
        if(count<=1)entered=false
        dots.removeAllViews()
        val n=minOf(count,9)
        val pos=index-(index-4).coerceIn(0,count-n)
        for(i in 0 until n){
            val w=ui.px(if(i==pos)7 else 5)
            dots.addView(View(a).apply{background=GradientDrawable().apply{
                shape=GradientDrawable.OVAL;setColor(if(i==pos)ui.gold else 0x70878787)
            }},LinearLayout.LayoutParams(w,w).apply{marginStart=ui.px(4)})
        }
    }
    fun leave():Boolean{
        if(!entered)return false
        entered=false;hero.requestFocus()
        return true
    }
    val leaders=with(ui){shell("leaders").apply{
        val body=a.box()
        body.setPadding(px(5),0,px(5),px(5))
        val head=a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL
            slot(heading("LEAGUE LEADERS"))
            addView(year,px(if(narrow)31 else 44),-1)
            addView(arrow(-1),px(if(phone)37 else 27),-1)
            addView(leagueLogo,px(19),px(21))
            addView(title.apply{fit(8f)},px(if(narrow)41 else 61),-1)
            addView(arrow(1),px(if(phone)37 else 27),-1)
        }
        body.addView(head,-1,px(if(phone)43 else 34))
        body.slot(table)
        addView(body,-1,-1)
    }}
    val leagues=with(ui){shell("browse").apply{
        val body=a.box()
        body.setPadding(px(7),0,px(7),px(5))
        body.addView(heading("BROWSE BY LEAGUE"),-1,px(if(phone)30 else 27))
        shortcuts.tag="browse-row"
        body.slot(shortcuts)
        addView(body,-1,-1)
    }}
    private var emptyText=""
    fun feature(e:HomeEvent?,busy:Boolean){with(ui){
        val empty=when{
            filter==WeekFilter.FOLLOWING && options.size==2 && !busy->"Follow leagues in Score Cinema Director to see matchups"
            busy->"Checking the week’s schedule…"
            filter==WeekFilter.FOLLOWING->"No matchups this week in your followed leagues"
            filter==WeekFilter.ALL->"No confirmed matchups this week"
            else->"No confirmed $filter matchups this week"
        }
        if(e==rendered && (e!=null || busy==loading && emptyText==empty))return
        val old=rendered?.game
        rendered=e;loading=busy;emptyText=empty
        val fresh=e?.game
        if(old!=null && fresh!=null && featureLine!=null && GameFinish.same(old,fresh) &&
            old.first.logo==fresh.first.logo && old.second.logo==fresh.second.logo &&
            old.first.name==fresh.first.name && old.second.name==fresh.second.name){
            val next=featureText(e,fresh)
            if(featureLine?.text?.toString()!=next)featureLine?.text=next
            hero.contentDescription="Matchup, "+e.title+", "+next
            return
        }
        featureLine=null
        matchup.removeAllViews()
        val g=e?.game
        if(g==null){
            matchup.addView(line(empty,15f,true).fit(9f),-1,-1)
            matchup.addView(line("Explore All Sports  ›",13f),FrameLayout.LayoutParams(-1,px(45),Gravity.BOTTOM))
        }else{
            fun team(t:Side)=a.box().apply{
                val name=t.name.trim()
                val nick=t.aliases.filter{it.isNotBlank() && name.endsWith(it,true) && it.length<name.length}.maxByOrNull{it.length}
                    ?:name.substringAfterLast(' ')
                val location=name.dropLast(nick.length).trim()
                slot(badge(t.logo,SportsMarks.forLeague(g.league)),53f)
                if(location.isNotBlank())slot(line(location.uppercase(),13.6f,true,true).fit(9f),15f)
                slot(chrome(nick.uppercase(),24f),24f)
            }
            val caption=featureText(e,g)
            matchup.addView(a.box().apply{
                setPadding(px(23),px(30),px(23),px(16))
                slot(a.box(false).apply{
                    slot(team(g.first))
                    addView(chrome("VS",29f),px(if(narrow)41 else 58),-1)
                    slot(team(g.second))
                })
                addView(line(caption,13.6f,true).fit(9f).also{featureLine=it},-1,px(22))
            },-1,-1)
        }
        if(hero.id==View.NO_ID){
            action(hero,"Game of the Week",6){
                val selected=rendered
                if(total>1 && !phone && !entered && selected?.canBrowseEarly()!=true)entered=true
                else if(selected==null)browse("")
                else if(selected.live)center.dashboardEvent(selected,listOf(selected))
                else center.featuredInfo(selected)
            }
            hero.nextFocusUpId=filterButton.id
            filterButton.nextFocusDownId=hero.id
            filterButton.setOnKeyListener{_,key,event->
                if(key!=KeyEvent.KEYCODE_DPAD_DOWN)false else{
                    if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0)hero.requestFocus()
                    true
                }
            }
            hero.setOnFocusChangeListener{_,focused->if(!focused)entered=false}
            hero.setOnKeyListener{_,key,event->
                val step=when(key){KeyEvent.KEYCODE_DPAD_LEFT->-1;KeyEvent.KEYCODE_DPAD_RIGHT->1;else->0}
                if(key==KeyEvent.KEYCODE_DPAD_UP){
                    if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0)filterButton.requestFocus()
                    true
                }else if(step==0 || total<2)false else{
                    if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0){entered=true;slide(step)}
                    true
                }
            }
        }
        hero.contentDescription=if(g==null)"Game of the Week, $empty, Explore All Sports" else "Matchup, "+e.title+", "+GameCalendar.format(g.start,"EEE MMM d h:mm a z")
    }}
    fun stats(league:String,result:SeasonLeaders.Table?,pending:Boolean){with(ui){
        title.text=league;a.logoLoader.bind(leagueLogo,logo(league),SportsMarks.forLeague(league))
        year.text=result?.season.orEmpty()
        table.removeAllViews()
        if(result==null || result.cards.isEmpty()){
            table.addView(line(if(pending)"Loading $league season leaders…" else "No published $league leaders available",13f,false,false,Gravity.CENTER,silver).fit(),-1,-1)
            return
        }
        result.cards.forEachIndexed{i,c->
            val tile=a.box().apply{
                tag="leader-"+c.top.category
                background=glass(6);clipToOutline=true;setPadding(px(2),px(2),px(2),px(3))
                val fallback=SportsMarks.forLeague(league)
                val face=if(c.picture.isBlank())badge(c.badge,fallback) else a.logoLoader.athlete(a,c.picture,fallback,myTeam=true)
                slot(face,55f)
                val parts=c.name.split(" ")
                val who=if(parts.size==1)c.name else parts.first().take(1)+". "+parts.drop(1).joinToString(" ")
                slot(line(who.uppercase(),13.7f,true).fit(9f),14f)
                addView(View(a).apply{setBackgroundColor(0x65836e4d)},-1,1)
                slot(line(c.top.number,22f,true,true,color=gold).fit(11f),20f)
                slot(line(c.top.category,11.2f,true).fit(8f),12f)
                contentDescription=listOf(c.name,c.club,c.top.category,c.top.number,result.season).joinToString(", ")
            }
            table.slot(tile,1f,if(i==0)0 else 5)
        }
    }}
    fun shortcuts(favorites:Set<String>){with(ui){
        val initial=listOf("NFL","NBA","MLB","NHL","NCAA","UFC","Boxing","Soccer","NASCAR Cup","PGA Tour")
        val items=(initial+listOf("More")+favorites.filter{it in Scoreboards.feeds}.sorted()).distinct()
        if(items==brands)return
        val focus=shortcuts.findFocus()?.tag
        brands=items;shortcuts.strip.removeAllViews()
        for(key in items){
            val label=when(key){"NASCAR Cup"->"NASCAR";"PGA Tour"->"PGA";"More"->"More";else->key.uppercase()}
            val tile=a.box().apply{
                tag="league-"+key;background=glass(5)
                setPadding(px(2),px(3),px(2),px(2))
                slot(if(key=="More")line("• • •",15f,true,color=gold)else browseMark(key),2.25f)
                slot(line(label,if(phone)11f else 12f,true).fit(8f))
                action(this,key,5){browse(if(key=="More")"" else key)}
            }
            shortcuts.append(tile)
        }
        if(focus!=null)shortcuts.findViewWithTag<View>(focus)?.requestFocus()
    }}
}
