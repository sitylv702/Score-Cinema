package com.niteowltv.player

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import android.widget.FrameLayout.LayoutParams as Box
import kotlinx.coroutines.*

/** The atlas contains only four independent arena photos. All labels, actions and data are native. */
private class NightArt(ui:SportsSkin,val tile:Int):View(ui.a){
    private val ink=Paint(Paint.FILTER_BITMAP_FLAG)
    private val src=Rect()
    private val dest=RectF()
    override fun onDraw(canvas:Canvas){
        val b=DashboardArt.frame(this,R.drawable.elite_fight_atlas)?:return
        val x=tile%2*b.width/2
        val y=tile/2*b.height/2
        src.set(x+2,y+2,x+b.width/2-2,y+b.height/2-2)
        dest.set(0f,0f,width.toFloat(),height*.90f)
        canvas.drawBitmap(b,src,dest,ink)
    }
}
internal class NightPanels(private val host:EliteFightNight){
    val ui=host.ui
    private val a=ui.a
    private fun shade(top:Int=0,bottom:Int=0xff050505.toInt())=View(a).apply{
        background=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(top,0x04000000,0xcd050504.toInt(),bottom))
    }
    fun heading(label:String)=with(ui){chrome(label,16f,left).apply{setPadding(px(12),0,px(5),0)}}
    fun button(key:String,title:String,tap:()->Unit)=with(ui){
        line(title,if(phone)14f else 13.5f,true).fit(10f).apply{
            tag=key;background=glass(10);setPadding(px(6),0,px(6),0);action(this,title,10,tap)
        }
    }
    fun note(label:String)=with(ui){line(label,13f,false,false,Gravity.CENTER,silver).fit().apply{setPadding(px(8),0,px(8),0)}}
    fun image(url:String="",side:Side?=null,cover:Boolean=false,boxing:Boolean=false,article:String="",failed:(()->Unit)?=null,loaded:(()->Unit)?=null)=object:ImageView(a){
        private var job:Job?=null
        private var ready=false
        init{
            // Keep the complete head and original aspect ratio against the existing arena.
            scaleType=if(side!=null)ScaleType.CENTER_INSIDE else if(cover && article.isNotBlank())ScaleType.CENTER_CROP else ScaleType.FIT_CENTER
            if(side!=null || cover && article.isBlank())setPadding(0,ui.px(2),0,ui.px(2))
            contentDescription=side?.name
        }
        override fun onDraw(c:Canvas){
            // Scroll containers draw only visible children. Off-screen portraits never start a request.
            if(!ready && job==null){
                job=host.work?.launch{
                    try{
                        val direct=if(side!=null)host.data.photo(side) else url
                        val verified=if(direct.isBlank() && boxing && side!=null)host.data.boxer(side) else null
                        val key=direct.ifBlank{verified?.url?:if(article.isNotBlank())host.data.articleImage(article) else ""}
                        if(verified!=null)contentDescription=verified.credit
                        val b=if(key.isNotEmpty())host.data.image(key,maxOf(width,height)) else null
                        if(isActive && b!=null && (side==null || maxOf(b.width,b.height)>=minOf(120,maxOf(width,height)/2))){setImageBitmap(b);loaded?.invoke()}
                    }catch(e:CancellationException){throw e}catch(_:Exception){}finally{if(isActive){ready=true;if(drawable==null)failed?.invoke()}}
                }
            }
            super.onDraw(c)
        }
        override fun onDetachedFromWindow(){job?.cancel();job=null;super.onDetachedFromWindow()}
    }
    private fun mark(p:String,size:Float):View=with(ui){
        if(p=="UFC"||p=="PFL")FrameLayout(a).apply{
            val text=line(p,size,true,true,color=0xffec293b.toInt())
            addView(text,-1,-1)
            val icon=image("https://a.espncdn.com/i/teamlogos/leagues/500/"+p.lowercase()+".png"){text.visibility=View.INVISIBLE}
            addView(icon,-1,-1)
        }else chrome(p.uppercase(),size)
    }
    fun tile(i:Int)=with(ui){
        val label=listOf("BOXING","MMA","PAY-PER-VIEW","FIGHT SCHEDULE")[i]
        val sub=listOf("Title Fights, Schedules & News","UFC, PFL & More","Major Events & Live PPV","Upcoming Fights & Events")[i]
        DiscoveryFrame(ui,13).apply{
            tag="night-nav-$i";addView(NightArt(ui,i),-1,-1);addView(shade(),-1,-1)
            val body=a.box().apply{
                setPadding(px(6),px(2),px(6),px(6))
                slot(if(i==1)mark("UFC",33f) else View(a),55f)
                slot(chrome(label,if(i<2)24f else 20f),28f)
                slot(line(sub,14f).fit(9f),19f)
            }
            addView(body,-1,-1);action(this,label,13){host.destination(i)}
        }
    }
    private fun background(f:Fight?,hero:Boolean=true)=with(ui){
        FrameLayout(a).apply{
            val box=f?.nightSport()=="Boxing"
            addView(if(box)RefinedArt(a,5) else if(f?.nightSport()=="MMA")NightArt(ui,1) else DiscoveryPhoto(ui,3),-1,-1)
            val poster=f?.art?.takeIf(FightArtworkPolicy::usable)
            val posterInset=box && f?.promotion=="Queensberry Boxing"
            val faces=a.box(false).apply{
                visibility=if(poster==null || posterInset)View.VISIBLE else View.GONE
                f?.headliner?.let{b->
                    slot(image(side=b.a,cover=true,boxing=box),if(hero)32f else 42f)
                    slot(View(a),if(hero)36f else 16f)
                    slot(image(side=b.b,cover=true,boxing=box),if(hero)32f else 42f)
                }
            }
            // Reserve the heading area on the left portrait and the lower score text.
            if(hero)faces.setPadding(0,px(25),0,px(10))
            addView(faces,-1,-1)
            if(poster!=null)addView(image(poster,cover=true,failed={faces.visibility=View.VISIBLE}).apply{
                // Keep both faces in the upper portion of a portrait-format fight poster.
                scaleType=ImageView.ScaleType.FIT_CENTER
                if(hero)setPadding(0,px(if(posterInset)3 else 24),0,px(8))
            },-1,-1)
            addView(shade(),-1,-1)
        }
    }
    fun hero(f:Fight?,feature:Boolean=true)=with(ui){
        DiscoveryFrame(ui,13).apply{
            tag=if(feature)"night-featured" else "night-banner"
            addView(background(f),-1,-1)
            if(f==null){
                addView(heading("FEATURED FIGHT"),-1,px(28))
                addView(note(if(host.loading)"Checking confirmed cards…" else "No confirmed event available"),-1,-1)
            }else{
                val match=NightRules.names(f)
                val title=if(feature)"FEATURED FIGHT" else if(f.nightSport()=="Boxing")"BOXING" else f.title
                val source=listOf(f.broadcaster,if(f.payPerView)"PPV" else "").filter{it.isNotBlank()}.joinToString("  |  ")
                val billing=f.headliner?.weight.orEmpty().ifBlank{f.promotion}
                addView(a.box().apply{
                    setPadding(px(6),px(3),px(6),px(5))
                    slot(a.box(false).apply{
                        slot(View(a),34f)
                        slot(mark(if(f.promotion=="Queensberry Boxing")"Queensberry" else if(f.promotion=="World Boxing Association")"WBA" else f.promotion,if(f.promotion.length>10)16f else 26f),32f)
                        slot(View(a),34f)
                    },53f)
                    slot(chrome(match.uppercase(),if(narrow)24f else 30f).apply{setShadowLayer(1.2f,0f,1f,Color.BLACK)},26f)
                    slot(line(billing.uppercase(),11.7f,true,true).fit(),12f)
                    slot(line(listOf(NightRules.whenText(f),source).filter{it.isNotBlank()}.joinToString("     |     "),14f,true).fit(),15f)
                },-1,-1)
                addView(chrome(title.uppercase(),if(feature)16f else 14f).apply{
                    setPadding(px(8),0,px(8),0)
                    background=GradientDrawable().apply{setColor(0xd9090908.toInt());cornerRadius=px(4).toFloat()}
                },Box(px(if(narrow)119 else 165),px(25),Gravity.START or Gravity.TOP))
                if(feature)action(this,"Featured fight  "+f.title,13){host.event(f)}
            }
        }
    }
    fun portrait(s:Side,boxing:Boolean=false,reverse:Boolean=false)=FrameLayout(a).apply{
        val arena:View=if(!boxing)NightArt(ui,1) else when((s.name.hashCode() and Int.MAX_VALUE)%3){
            0->RefinedArt(a,5)
            1->NightArt(ui,0)
            else->DiscoveryPhoto(ui,3)
        }
        arena.alpha=.68f
        if(reverse)arena.scaleX=-1f
        addView(arena,-1,-1)
        val initials=ui.line(s.name.trim().split(Regex("""\s+""")).take(2).joinToString(""){it.take(1)}.uppercase(),15f,true,true)
        if(boxing){
            initials.setShadowLayer(3f,0f,1f,Color.BLACK)
            initials.setBackgroundColor(0x46000409);addView(initials,-1,-1)
        }
        addView(image(side=s,boxing=boxing){arena.visibility=View.GONE;initials.visibility=View.GONE},-1,-1)
    }
    fun eventRow(f:Fight,compact:Boolean=false,key:String="event-"+f.id)=with(ui){
        val title=NightRules.names(f)
        val b=f.headliner
        val label=(if(host.follows.follows(f))"★  " else "")+title
        DiscoveryFrame(ui,9).apply{
            tag=key
            val row=a.box(false)
            val boxing=f.nightSport()=="Boxing"
            if(b!=null)row.slot(portrait(b.a,boxing),14f)
            else if(FightArtworkPolicy.usable(f.art))row.slot(FrameLayout(a).apply{
                addView(if(boxing)RefinedArt(a,5) else NightArt(ui,2),-1,-1)
                addView(image(f.art,cover=true),-1,-1)
            },19f)
            val promoter=when(f.promotion){
                "Queensberry Boxing"->"Queensberry"
                "World Boxing Association"->"WBA"
                else->f.promotion
            }
            row.slot(mark(promoter,if(compact || promoter.length>10)13f else 17f),18f,4)
            row.slot(a.box().apply{
                setPadding(0,px(2),0,px(3))
                slot(line(label,if(compact)15f else 17f,true).fit(10f),1.15f)
                val date=NightRules.whenText(f)
                slot(line(if(!compact && !narrow && f.broadcaster.isNotBlank())date+"   |   "+f.broadcaster else date,12f,color=silver).fit())
            },54f,4)
            if(b!=null)row.slot(portrait(b.b,boxing,true),14f)
            addView(row,-1,-1)
            action(this,f.title+"  "+NightRules.whenText(f),9){host.event(f)}
        }
    }
    fun upcoming(events:List<Fight>)=with(ui){
        DiscoveryFrame(ui,13).apply{
            addView(a.box().apply{
                setPadding(px(5),0,px(5),px(5))
                slot(a.box(false).apply{
                    slot(heading("UPCOMING FIGHTS"))
                    addView(line("View All   ›",13f,true).apply{
                        tag="night-all";action(this,"View All",8){host.destination(3)}
                    },px(79),-1)
                },27f)
                val rows=events.filter{it.state=="UPCOMING"}.take(3)
                if(rows.isEmpty())slot(note(if(host.loading)"Loading cards…" else "No upcoming fights confirmed"),130f)
                else {
                    for(f in rows)slot(eventRow(f,true),43f,2)
                    if(rows.size<3)slot(View(a),43f*(3-rows.size))
                }
            },-1,-1)
        }
    }
    private fun result(f:Fight,b:Bout)=with(ui){
        val winner=b.result.substringBefore(" · ").removePrefix("Winner: ")
        val won=b.people.indexOfFirst{it.name==winner}
        val title=if(won>=0)b.people[won].name.substringAfterLast(' ')+" def. "+b.people[1-won].name.substringAfterLast(' ')
            else b.people.joinToString(" vs "){it.name.substringAfterLast(' ')}
        val clip=host.feed.videos.firstOrNull{NightRules.matches(it,b,f,host.data.now())}
        DiscoveryFrame(ui,8).apply{
            tag="result-"+b.id
            addView(background(f.copy(card=listOf(b)),false),-1,-1)
            addView(a.box().apply{
                setPadding(px(3),0,px(3),px(3))
                slot(if(clip!=null)line("▶",17f,true) else View(a),52f)
                slot(line(title,12.2f,true).fit(),25f)
                val parts=b.result.split(" · ").filterNot{it.startsWith("Winner:")}
                val round=parts.lastOrNull{it.startsWith("Round")}.orEmpty()
                val method=parts.firstOrNull{!it.startsWith("Round")}.orEmpty()
                val detail=object:TextView(a){
                    var asked=false
                    override fun onDraw(canvas:Canvas){
                        if(!asked && method.isBlank()){asked=true;host.resultMethod(f,b,round,this)}
                        super.onDraw(canvas)
                    }
                }.apply{
                    text=parts.joinToString("  ·  ").ifEmpty{f.promotion};maxLines=1
                    gravity=Gravity.CENTER;includeFontPadding=false;setTextColor(silver)
                    typeface=Typeface.create("sans-serif-condensed",Typeface.NORMAL)
                    setTextSize(0,ui.scale*11.4f)
                }.fit(8f)
                slot(detail,23f)
            },-1,-1)
            action(this,title,8){if(clip!=null)host.play(clip) else host.event(f)}
        }
    }
    fun results(events:List<Fight>)=with(ui){
        val rows=events.flatMap{f->f.card.asReversed().filter{it.state=="FINAL"}.sortedBy{if(it.section=="Main event")0 else 1}.map{f to it}}
        strip("RECENT FIGHT RESULTS","night-results",rows.take(12).map{result(it.first,it.second)},"No confirmed recent results")
    }
    fun news(rows:List<NightStory>)=with(ui){
        strip("FIGHT NEWS & UPDATES","night-news",rows.take(12).mapIndexed{index,story->
            val h=story.item
            DiscoveryFrame(ui,8).apply{
                tag="story-"+h.at
                addView(a.box(false).apply{
                    slot(FrameLayout(a).apply{
                        val box=story.sport=="Boxing"
                        addView(if(box && index%2==0)RefinedArt(a,5) else NightArt(ui,if(box)0 else 1),-1,-1)
                        if(h.picture.isNotBlank() || box)addView(image(h.picture,cover=true,article=if(box)h.source.orEmpty() else ""),-1,-1)
                    },34f)
                    slot(a.box().apply{
                        setPadding(0,px(3),px(3),px(4))
                        slot(line(h.title,10.1f,true,false,left).apply{maxLines=4},76f)
                        slot(line("ESPN  ·  "+GameCalendar.format(h.at,"MMM d, h:mm a"),10f,false,false,left,silver).fit(8f),24f)
                    },66f,4)
                },-1,-1)
                action(this,h.title,8){host.article(story)}
            }
        },"No recent stories available")
    }
    private fun strip(title:String,key:String,views:List<View>,empty:String):View=with(ui){
        DiscoveryFrame(ui,13).apply{
            addView(a.box().apply{
                setPadding(px(6),0,px(6),px(7))
                slot(heading(title),25f)
                slot(if(views.isEmpty())note(if(host.loading)"Checking sources…" else empty) else DiscoveryRow(ui,3).apply{
                    tag=key;views.forEach{append(it)}
                },70f)
            },-1,-1)
        }
    }
}
