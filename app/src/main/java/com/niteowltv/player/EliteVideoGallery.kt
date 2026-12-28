package com.niteowltv.player

import android.content.Intent
import android.graphics.*
import android.graphics.drawable.*
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.roundToInt

/** The existing Highlights activity owns this full-screen Elite presentation. */
internal class EliteVideoGallery(
    private val a:HighlightsActivity,private val scope:CoroutineScope,private val store:HighlightStore,
    private val initial:TeamHighlights?,saved:Bundle?
){
    private val m=a.resources.displayMetrics
    private val phone=a.isHandheld()
    private val narrow=phone && m.widthPixels/m.density<650
    private val scale=if(phone)m.density else minOf(m.widthPixels/960f,m.heightPixels/540f)
    private fun px(n:Int)=(n*scale).roundToInt()
    private val columns=if(!phone)4 else if(narrow)2 else 3
    private val filters=ArrayList<TextView>()
    private val categories=ArrayList<TextView>()
    private val all="All Leagues"
    private val any="All Sports"
    private var league=saved?.getString("league")?:initial?.league?:all
    private var sport=saved?.getString("sport")?:any
    private var team=saved?.getString("team")?:initial?.name.orEmpty()
    private var sort=saved?.getString("sort")?:"Newest"
    private var tab=saved?.getInt("tab")?:0
    private var restore=saved?.getString("video")
    private val clips=linkedMapOf<String,List<Highlight>>()
    private var shown=emptyList<Highlight>()
    private var task:Job?=null
    private var popup:ListPopupWindow?=null
    private var complete=false
    private var delayed=false
    private val images by lazy{LogoLoader(scope,HighlightStore.thumbnailClient(a))}
    private val durations=HighlightDurations(a)
    private val progress=a.getSharedPreferences("highlight-progress",0)
    private val permits=Semaphore(2)
    private val attempted=hashSetOf<String>()
    private val title=text("",if(phone)20 else 26,true,Gravity.START or Gravity.CENTER_VERTICAL)
    private val message=text("",15,false).apply{tag="gallery-state"}
    private val grid=GridView(a).apply{
        tag="gallery-grid";numColumns=columns;stretchMode=GridView.STRETCH_COLUMN_WIDTH
        horizontalSpacing=px(if(phone)8 else 9);verticalSpacing=px(10)
        selector=ColorDrawable(0);isVerticalScrollBarEnabled=false;clipToPadding=false
    }
    private fun row()=LinearLayout(a).apply{gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false}
    private fun col()=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
    private fun LinearLayout.part(v:View,ratio:Float=1f,gap:Int=0){
        addView(v,LinearLayout.LayoutParams(0,-1,ratio).apply{marginStart=px(gap)})
    }
    private fun text(s:String,size:Int,bold:Boolean=false,align:Int=Gravity.CENTER)=TextView(a).apply{
        text=s;setTextSize(0,scale*size);setTextColor(HomeGold.ivory);gravity=align
        typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding=false;maxLines=1;ellipsize=TextUtils.TruncateAt.END
    }
    private fun surface(selected:Boolean=false)=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        if(selected)intArrayOf(0xffa3844d.toInt(),0xff564124.toInt(),0xff312515.toInt())
        else intArrayOf(0xff242424.toInt(),0xff101010.toInt(),0xff090909.toInt())).apply{
        cornerRadius=px(4).toFloat()
        setStroke(px(1).coerceAtLeast(1),if(selected)HomeGold.focused else 0xff605e5a.toInt())
    }
    private fun edge()=Signature.shape(0,HomeGold.focused,px(2),px(4).toFloat())
    private fun selectable()=StateListDrawable().apply{
        addState(intArrayOf(android.R.attr.state_focused),edge())
        addState(intArrayOf(android.R.attr.state_pressed),edge())
        addState(intArrayOf(),ColorDrawable(0))
    }
    private fun button(v:View,label:String,press:()->Unit){
        EliteGlass.button(v,label,press);v.background=surface();v.foreground=selectable()
    }
    private val adapter=object:BaseAdapter(){
        override fun getCount()=shown.size
        override fun getItem(i:Int)=shown[i]
        override fun getItemId(i:Int)=i.toLong()
        override fun getView(i:Int,old:View?,parent:ViewGroup):View=(old as? Card?:Card()).apply{bind(shown[i])}
    }
    val root=col().apply{tag="elite-highlights";setBackgroundColor(Color.BLACK)}
    init{
        val header=FrameLayout(a)
        header.addView(CommandRibbon(a),-1,-1)
        val band=row().apply{
            setPadding(px(if(phone)6 else 18),0,px(6),0)
            val back=text("‹",29)
            button(back,"Back"){a.finish()}
            addView(back,px(if(phone)42 else 31),px(if(phone)41 else 30))
            part(EliteStadium(a).apply{
                if(!narrow)foreground=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0,0,0,0,Color.BLACK))
            },if(narrow)39f else 27f,if(phone)4 else 14)
            addView(View(a).apply{setBackgroundColor(HomeGold.edge)},px(1),px(27))
            part(text("SPORTS HIGHLIGHTS",if(narrow)15 else 23,true,Gravity.START or Gravity.CENTER_VERTICAL).apply{
                letterSpacing=.025f
                androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this,px(10),px(if(phone)19 else 23),1,0)
            },if(narrow)55f else 66f,if(phone)6 else 24)
        }
        band.background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(Color.BLACK,Color.BLACK,0x99090909.toInt(),0x18000000))
        header.addView(band,-1,-1)
        root.addView(header,-1,px(if(phone)50 else 46))
        root.addView(View(a).apply{setBackgroundColor(HomeGold.edge)},-1,1)
        val lines=if(narrow)2 else 1
        for(i in 0 until lines){
            val bar=row()
            val pad=if(phone)9 else 25
            bar.setPadding(px(pad),px(if(phone)3 else 12),px(pad),px(if(phone)3 else 12))
            for(j in 0 until 4/lines){
                val k=filters.size
                val field=text("",if(phone)13 else 14,false,Gravity.START or Gravity.CENTER_VERTICAL)
                field.setPadding(px(10),0,0,0)
                filters.add(field)
                val box=row().apply{
                    tag="gallery-filter-$k"
                    part(field);addView(text("⌄",18),px(29),-1)
                    button(this,""){choose(k,this)}
                }
                bar.part(box,1f,if(j==0)0 else if(phone)6 else 12)
            }
            root.addView(bar,-1,px(if(phone)48 else 54))
        }
        root.addView(View(a).apply{setBackgroundColor(0xff3e3c38.toInt())},-1,1)
        val heading=row()
        val inset=px(if(phone)9 else 18)
        heading.setPadding(inset,px(if(phone)4 else 13),inset,px(if(phone)4 else 13))
        if(narrow){
            title.setPadding(inset,0,0,0)
            root.addView(title,-1,px(36))
        }else heading.part(title,if(phone)1.6f else 3.5f,if(phone)0 else 8)
        EliteGalleryFeed.sections.forEachIndexed{i,label->
            val item=text(label,if(narrow)12 else 14)
            androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(item,px(9),px(if(phone)13 else 14),1,0)
            categories.add(item)
            item.tag="gallery-tab-$i"
            button(item,label){tab=i;render(true)}
            heading.part(item,if(i==1)1.16f else 1f,if(narrow && i==0)0 else if(phone)4 else 12)
        }
        root.addView(heading,-1,px(if(phone)50 else 55))
        grid.adapter=adapter
        grid.setOnItemClickListener{_,_,i,_->shown.getOrNull(i)?.let(::play)}
        grid.setRecyclerListener{(it as? Card)?.release()}
        val area=FrameLayout(a)
        area.addView(grid,-1,-1)
        button(message,"Retry"){reload()}
        area.addView(message,FrameLayout.LayoutParams(-1,px(52),Gravity.CENTER))
        root.addView(area,LinearLayout.LayoutParams(-1,0,1f).apply{marginStart=inset;marginEnd=inset;topMargin=px(3)})
        render(false)
        if(!phone)categories[tab].requestFocus()
    }
    private fun leagues()=EliteGalleryFeed.leagues.filter{sport==any || EliteGalleryFeed.sport(it)==sport}
    private fun allowed()=if(league==all)leagues() else listOf(league)
    private fun teams():List<String>{
        val options=allowed().flatMap{HighlightCoverage.teams[it].orEmpty()}.toMutableList()
        if(initial!=null && initial.league in allowed())options.add(initial.name)
        clips.values.flatten().forEach{clip->
            if(clip.league !in HighlightCoverage.teams){
                if(clip.league in HighlightCoverage.combat)options.add(clip.source.name)
                clip.matchup?.split(Regex("""(?i)\s+(?:at|vs\.?|versus|@)\s+"""))?.takeIf{it.size==2}?.let{options.addAll(it)}
            }
        }
        return options.distinct().sorted()
    }
    private fun choose(i:Int,anchor:View){
        val values=when(i){
            0->listOf(any)+EliteGalleryFeed.leagues.map(EliteGalleryFeed::sport).distinct().sorted()
            1->listOf(all)+leagues()
            2->listOf("All Teams")+teams()
            else->listOf("Newest","Oldest","Title A–Z")
        }
        popup?.dismiss()
        val menu=ListPopupWindow(a)
        popup=menu
        menu.anchorView=anchor;menu.isModal=true
        menu.width=maxOf(anchor.width,px(220)).coerceAtMost(m.widthPixels-px(16))
        val h=px(if(phone)46 else 35)
        menu.height=minOf(values.size*h+px(4),m.heightPixels/2)
        menu.setBackgroundDrawable(surface())
        menu.setAdapter(object:BaseAdapter(){
            override fun getCount()=values.size
            override fun getItem(i:Int)=values[i]
            override fun getItemId(i:Int)=i.toLong()
            override fun getView(i:Int,old:View?,parent:ViewGroup)=text(values[i],14,false,Gravity.START or Gravity.CENTER_VERTICAL).apply{
                setPadding(px(10),0,px(6),0);layoutParams=AbsListView.LayoutParams(-1,h)
            }
        })
        menu.setListSelector(edge())
        menu.setOnItemClickListener{_,_,j,_->
            menu.dismiss()
            val value=values[j]
            if(value==filters[i].text.toString())return@setOnItemClickListener
            when(i){
                0->{sport=value;league=all;team=""}
                1->{league=value;team=""}
                2->{
                    team=if(j==0)"" else value
                    if(league==all && team.isNotEmpty())league=allowed().firstOrNull{team in HighlightCoverage.teams[it].orEmpty()}
                        ?:initial?.takeIf{it.name==team}?.league?:all
                }
                else->{sort=value;render(true);return@setOnItemClickListener}
            }
            reload()
        }
        menu.show();menu.setSelection(values.indexOf(filters[i].text.toString()).coerceAtLeast(0))
    }
    private fun choice()=if(team.isBlank())null else initial?.takeIf{it.league==league && it.name==team}?:TeamHighlights(league,team,"")
    fun start(){
        if(complete || task?.isActive==true)return
        val sources=EliteGalleryFeed.sources(allowed(),choice())
        task=scope.launch {
            val done=withTimeoutOrNull(14000){
                for(network in listOf(false,true)){
                    coroutineScope{
                        sources.map{s->launch{
                            val result=store.gallery(s,network)
                            ensureActive()
                            if(result.delayed && result.clips.isEmpty())delayed=true
                            if(result.clips.isNotEmpty() && clips[s.key]!=result.clips){
                                clips[s.key]=result.clips
                                render(false)
                            }
                        }}.joinAll()
                    }
                }
                true
            }
            complete=true;delayed=delayed || done==null;render(false)
        }
    }
    private fun reload(){
        task?.cancel();complete=false;delayed=false;restore=null
        clips.clear();render(true);start()
    }
    fun stop(){popup?.dismiss();task?.cancel()}
    fun save(out:Bundle){
        out.putString("sport",sport);out.putString("league",league);out.putString("team",team)
        out.putString("sort",sort);out.putInt("tab",tab)
        out.putString("video",restore?:shown.getOrNull(grid.selectedItemPosition)?.id)
    }
    private fun render(reset:Boolean){
        listOf(sport,league,team.ifEmpty{"All Teams"},sort).forEachIndexed{i,s->
            filters[i].text=s
            (filters[i].parent as View).contentDescription=listOf("Sport","League","Team","Sort")[i]+", "+s
        }
        title.text=if(team.isEmpty())"Sports Highlights" else "Team Highlights"
        categories.forEachIndexed{i,b->b.isSelected=i==tab;b.background=surface(i==tab)}
        val club=choice()
        val videos=clips.values.flatten().filter{h->
            (club==null || club.matches(h) || h.source.name==team ||
                league==all && TeamHighlights(h.league,team,"").matches(h)) &&
                (tab==0 || EliteGalleryFeed.category(h)==tab)
        }.distinctBy{it.id}
        val sorted=when(sort){
            "Title A–Z"->videos.sortedBy{it.normalizedTitle}
            "Oldest"->videos.sortedBy{it.published}
            else->videos.sortedByDescending{it.published}
        }
        if(sorted!=shown || reset){
            val id=if(reset)null else restore?:shown.getOrNull(grid.selectedItemPosition)?.id
            val position=sorted.indexOfFirst{it.id==id}
            val focused=grid.hasFocus()
            shown=sorted
            adapter.notifyDataSetChanged()
            if(position>=0 || reset)grid.setSelection(position.coerceAtLeast(0))
            if(position>=0 && restore!=null){restore=null;if(!phone)grid.requestFocus()}
            else if(focused && shown.isNotEmpty())grid.requestFocus()
        }
        grid.visibility=if(shown.isEmpty())View.GONE else View.VISIBLE
        message.visibility=if(shown.isEmpty())View.VISIBLE else View.GONE
        message.text=when{
            !complete->"Loading publisher videos…"
            delayed && clips.isEmpty()->"Publisher unavailable  ·  Retry"
            else->"No matching videos  ·  Retry"
        }
        message.contentDescription=message.text
        message.isEnabled=complete;message.isFocusable=complete
    }
    private fun play(h:Highlight){
        val intent=Intent(Intent.ACTION_VIEW,Uri.parse(h.watchUrl))
        try{a.startActivity(intent)}catch(_:android.content.ActivityNotFoundException){
            Toast.makeText(a,"Install YouTube or a browser to open this video.",Toast.LENGTH_LONG).show()
        }
    }
    private inner class Card:LinearLayout(a){
        private val pic=ImageView(a).apply{scaleType=ImageView.ScaleType.CENTER_CROP}
        private val name=text("",if(phone)13 else 14,true,Gravity.START or Gravity.CENTER_VERTICAL)
        private val credit=text("",if(phone)11 else 12,false,Gravity.START or Gravity.CENTER_VERTICAL)
        private val badge=text("",12,true).apply{setBackgroundColor(0xce000000.toInt());setPadding(px(5),0,px(5),0)}
        private var lookup:Job?=null
        private var idNow=""
        init{
            orientation=VERTICAL;background=surface();clipToOutline=true
            setPadding(px(1),px(1),px(1),px(3))
            foreground=StateListDrawable().apply{
                addState(intArrayOf(android.R.attr.state_selected),edge())
                addState(intArrayOf(android.R.attr.state_pressed),edge())
                addState(intArrayOf(),Signature.shape(0,0xff615d56.toInt(),px(1),px(4).toFloat()))
            }
            val frame=object:FrameLayout(a){
                override fun onMeasure(w:Int,h:Int)=super.onMeasure(w,MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w)*9/16,MeasureSpec.EXACTLY))
            }
            frame.addView(pic,-1,-1)
            val play=text("▶",12).apply{setBackgroundColor(0xb6000000.toInt())}
            frame.addView(play,FrameLayout.LayoutParams(px(23),px(19),Gravity.START or Gravity.BOTTOM).apply{marginStart=px(6);bottomMargin=px(4)})
            frame.addView(badge,FrameLayout.LayoutParams(-2,px(19),Gravity.END or Gravity.BOTTOM).apply{marginEnd=px(6);bottomMargin=px(4)})
            addView(frame,-1,-2)
            name.maxLines=2;name.setPadding(px(8),0,px(6),0)
            if(phone)credit.maxLines=2
            credit.setPadding(px(8),0,px(4),0);credit.setTextColor(0xffc7c6c3.toInt())
            addView(name,-1,px(if(phone)36 else 34));addView(credit,-1,px(if(phone)31 else 17))
        }
        fun release(){lookup?.cancel();idNow="";images.videoStill(pic,"")}
        fun bind(h:Highlight){
            if(idNow==h.id)return
            lookup?.cancel();idNow=h.id;tag="video-"+h.id
            name.text=h.title
            credit.text=h.source.name+(if(phone)"\n" else "  ·  ")+GameCalendar.format(h.published,"MMM d, yyyy")
            images.videoStill(pic,h.image)
            fun badgeValue():Boolean{
                val length=h.duration?:progress.getInt("duration-"+h.id,0)
                badge.visibility=if(length>0)View.VISIBLE else View.GONE
                badge.text=if(length>0)HighlightCatalog.duration(length) else ""
                contentDescription=h.title+", "+credit.text+" "+badge.text
                return length>0
            }
            if(!badgeValue() && h.id !in attempted)lookup=scope.launch{
                permits.withPermit{
                    if(h.id !in attempted){
                        durations.fetch(h);attempted.add(h.id)
                    }
                }
                if(idNow==h.id)badgeValue()
            }
        }
    }
}
