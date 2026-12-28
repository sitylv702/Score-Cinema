package com.niteowltv.player

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import kotlinx.coroutines.selects.select

/** A bounded read from the installed On Demand catalogs. No playback or NEXUS session. */
interface EliteReleaseSource {
    fun releases(profile:String,type:String):List<CinemaTitle>
}

interface ProgressiveReleases:EliteReleaseSource {
    fun collectReleases(profile:String,type:String,emit:(List<CinemaTitle>)->Unit)
}

internal object ShelfImages{
    private val limit=(Runtime.getRuntime().maxMemory()/32).coerceIn(2L shl 20,12L shl 20).toInt()
    val recent=object:android.util.LruCache<String,Bitmap>(limit){
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    fun trim(){recent.evictAll()}
}

internal class EliteReleases(private val home:EliteHome,private val scroll:ScrollView,
    private val anchor:View):LinearLayout(home.host){
    private val movies=Shelf("movie","New Movies")
    private val shows=Shelf("series","New Shows")
    private var owner:String?=null
    private var task:Job?=null
    private var dialog:Dialog?=null
    private var restore:String?=null
    private var pendingDown:View?=null
    private var pendingSeries=false
    private var retryAt=0L
    private var retried=false
    private val retry=Runnable{nearby()}
    private fun retryMissing(){
        if(retried || session==null)return
        retried=true
        postDelayed(retry,31_000L)
    }
    private val watch=anchor.findViewWithTag<View>("watch-group")
    private val layout=OnLayoutChangeListener{_,_,_,_,_,_,_,_,_->nearby()}
    private val viewport=ViewTreeObserver.OnScrollChangedListener{nearby()}
    private var session:CoroutineScope?=null
    private var art:(suspend (String)->Bitmap?)?=null
    private var source:EliteReleaseSource?=null
    init{
        orientation=VERTICAL
        tag="elite-releases"
        addView(movies.group,-1,-2);addView(shows.group,-1,-2)
    }
    fun start(scope:CoroutineScope,id:String,provider:EliteReleaseSource,poster:suspend (String)->Bitmap?){
        stop()
        owner=id;session=scope;art=poster;source=provider
        if(home.mobile){
            scroll.addOnLayoutChangeListener(layout)
            scroll.viewTreeObserver.addOnScrollChangedListener(viewport)
        }
        nearby()
    }
    fun stop(){
        if(scroll.viewTreeObserver.isAlive)scroll.viewTreeObserver.removeOnScrollChangedListener(viewport)
        scroll.removeOnLayoutChangeListener(layout)
        pendingDown=null;retryAt=0L;retried=false;removeCallbacks(retry)
        task?.cancel();task=null;session=null;source=null;art=null;owner=null
        dialog?.dismiss();dialog=null
        movies.clear();shows.clear()
    }
    fun restore(key:String){
        restore=key
        if(movies.recover() || shows.recover())return
        nearby()
    }
    // Remember a Down press during the first fetch, but never take focus back after
    // the viewer has moved elsewhere. Hidden rows have no artificial focus targets.
    fun down(origin:View):Boolean{
        val series=movies.group.hasFocus()
        if(!series && !watch.hasFocus())return false
        if(!series && movies.focusPoster() || shows.focusPoster())return true
        if(session==null)return false
        pendingDown=origin
        pendingSeries=series
        nearby()
        return true
    }
    private fun deliverFocus(){
        val from=pendingDown?:return
        if(!from.hasFocus()){pendingDown=null;return}
        if(!pendingSeries && movies.focusPoster() || shows.focusPoster())pendingDown=null
    }
    fun networkRestored(){
        if(session==null)return
        retryAt=0L;retried=false;removeCallbacks(retry)
        nearby()
    }
    private fun nearby(){
        val scope=session?:return
        if(task?.isActive==true)return
        val id=owner?:return
        val catalog=source?:return
        val shelves=listOf(movies,shows).filter{it.missing()}
        if(shelves.isEmpty() || android.os.SystemClock.elapsedRealtime()<retryAt)return
        task=scope.launch{
            // TV needs both first pages even on constrained heaps. Budget optional
            // prefetch below instead of skipping the cache and deferring the entire row.
            // A playback budget limits speculative art, never an encrypted local page.
            for(shelf in shelves)launch shelfRead@{
                var received=false
                val send:(List<CinemaTitle>)->Unit={rows->
                    val valid=rows.asSequence().filter{it.profile==id && it.name.isNotBlank() && HomeGold.backgrounds(it).isNotEmpty()}
                        .distinctBy{it.identity}.take(24).toList()
                    if(valid.isNotEmpty()){
                        received=true
                        launch(Dispatchers.Main.immediate){
                            if(isActive && owner==id && home.viewer==id && source===catalog)shelf.begin(valid)
                        }
                    }
                }
                try{runInterruptible(Dispatchers.IO){
                    if(!FamilyRestrictions(context).enabled){
                        if(catalog is ProgressiveReleases)catalog.collectReleases(id,shelf.type,send)
                        else send(catalog.releases(id,shelf.type))
                    }
                }}catch(e:CancellationException){throw e}catch(_:Exception){}
                if(!received && owner==id)retryMissing()
            }
            retryAt=android.os.SystemClock.elapsedRealtime()+20_000L
        }
    }
    private inner class Shelf(val type:String,val label:String){
        val group=home.stack()
        private val width=home.cinemaWidth
        private val gap=home.cardGap
        private val height=home.cinemaHeight
        private val row=home.row()
        private val strip=HorizontalScrollView(context).apply{
            isFocusable=false;isHorizontalScrollBarEnabled=false;overScrollMode=OVER_SCROLL_NEVER
            addView(row,-2,-1)
        }
        private val all=home.control("View All  ›"){browse()}.apply{
            background=HomeGold.focus(home)
            tag="all-$type";contentDescription="View All $label"
            setOnFocusChangeListener{_,on->if(on)home.railFocus("all-$type")}
        }
        private val entries=mutableListOf<Pair<CinemaTitle,Bitmap>>()
        private var page=emptyList<CinemaTitle>()
        private var index=0
        private var reader:Job?=null
        private var grid:GridLayout?=null
        private var columns=1
        private var goal=0
        init{
            group.visibility=GONE;group.tag="releases-$type"
            val header=home.row()
            header.addView(HomeGold.header(home,label),home.weight())
            header.addView(all,-2,home.px(if(home.mobile)40 else 28))
            group.addView(header,-1,home.px(if(home.mobile)51 else 41))
            group.addView(strip,-1,height)
            home.trackSection(group)
            strip.setOnScrollChangeListener{_,x,_,_,_->if(x+strip.width+width*2>=row.width)more(entries.size+5)}
        }
        fun clear(){
            reader?.cancel();reader=null;index=0;goal=0;page=emptyList();entries.clear()
            strip.scrollTo(0,0);row.removeAllViews();group.visibility=GONE;grid=null
        }
        fun missing()=entries.isEmpty() && reader?.isActive!=true
        fun focusPoster():Boolean{
            if(group.visibility!=VISIBLE || row.childCount==0)return false
            val index=((strip.scrollX+width/2)/(width+gap)).coerceIn(0,row.childCount-1)
            val tile=row.getChildAt(index)
            if(tile.height==0){
                return false
            }
            if(!tile.requestFocus())return false
            val top=this@EliteReleases.top+group.top
            val reveal=top+group.height-scroll.height+home.px(5)
            scroll.smoothScrollTo(0,reveal.coerceIn(0,top))
            return true
        }
        private var replacement=false
        fun begin(items:List<CinemaTitle>){
            if(items==page && (reader?.isActive==true || entries.isNotEmpty()))return
            // Preserve D-pad position and any open grid. A refreshed snapshot is also
            // saved for the next visit if the viewer is currently interacting with a row.
            if(entries.isNotEmpty() && (group.hasFocus() || grid!=null || strip.scrollX>0))return
            if(page.isNotEmpty() && entries.isNotEmpty() && page.take(index)==items.take(index) && reader?.isActive!=true){
                page=items;more(goal);return
            }
            reader?.cancel();reader=null;index=0;goal=0
            replacement=entries.isNotEmpty()
            page=items
            val position=page.indexOfFirst{key(it)==restore}
            val visible=(home.resources.displayMetrics.widthPixels/(width+gap)).coerceIn(2,7)
            val ahead=if(PlaybackBudget.busy())0 else 2
            more(maxOf(visible+ahead,position+1))
        }
        private fun key(item:CinemaTitle)="poster:$type:"+item.identity
        fun recover():Boolean{
            val key=restore?:return false
            if(group.visibility!=VISIBLE || home.isInTouchMode)return false
            val target=group.findViewWithTag<View>(key)?:return false
            restore=null
            target.post{if(target.isAttachedToWindow && owner!=null)target.requestFocus()}
            return true
        }
        private fun more(count:Int){
            val scope=session?:return
            val decode=art?:return
            goal=maxOf(goal,count).coerceAtMost(page.size)
            if(reader?.isActive==true || index>=page.size)return
            val target=(home.gridWidth+home.gridWidth/5).coerceIn(480,960)
            suspend fun picture(item:CinemaTitle):Bitmap?{
                for(url in HomeGold.backgrounds(item)){
                    val cacheKey=item.profile+"|"+target+"|"+url
                    ShelfImages.recent.get(cacheKey)?.let{return it}
                    val decoded=try{decode(url)}catch(e:CancellationException){throw e}catch(_:Exception){null}
                    currentCoroutineContext().ensureActive()
                    if(decoded==null || !HomeGold.backdrop(decoded))continue
                    val image=if(decoded.width<=target)decoded else withContext(Dispatchers.Default){
                        Bitmap.createScaledBitmap(decoded,target,decoded.height*target/decoded.width,true)
                    }
                    ShelfImages.recent.put(cacheKey,image)
                    return image
                }
                return null
            }
            reader=scope.launch{
                val batch=page
                val active=mutableMapOf<Int,Deferred<Bitmap?>>()
                var bound=if(replacement)0 else entries.size
                while((index<batch.size || active.isNotEmpty()) && bound<goal){
                    // Reserve up to two slots per row. A stalled TV image must not
                    // hold the adjacent one hostage. Insert by the original catalog rank.
                    while(index<batch.size && active.size<2 && bound+active.size<goal){
                        val slot=index++
                        active[slot]=async{picture(batch[slot])}
                    }
                    val ready=select<Int>{
                        for((slot,job) in active)job.onAwait{slot}
                    }
                    val item=batch[ready]
                    val image=active.remove(ready)!!.await()?:continue
                    // Fetch, decode and cache concurrently. Suspend only publication,
                    // even on an instant cache hit. Recheck this session after resume.
                    home.awaitBranding()
                    ensureActive()
                    if(page!==batch)return@launch
                    if(replacement){
                        if(group.hasFocus() || grid!=null || strip.scrollX>0)return@launch
                        row.removeAllViews();entries.clear();replacement=false
                    }
                    bound++
                    if(owner!=item.profile || home.viewer!=owner)return@launch
                    val at=
                        entries.indexOfFirst{batch.indexOf(it.first)>ready}.takeIf{it>=0}?:entries.size
                    entries.add(at,item to image)
                    row.addView(card(item,image,false),at,LinearLayout.LayoutParams(width,-1).apply{marginEnd=gap})
                    group.visibility=VISIBLE
                    if(entries.size==1)group.addOnLayoutChangeListener(object:OnLayoutChangeListener{
                        override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int){
                            v.removeOnLayoutChangeListener(this)
                            if(pendingDown!=null)v.post{deliverFocus()}
                        }
                    })
                    grid?.let{append(it,item,image,at)}
                    recover()
                    if(bound<goal)yield()
                }
                if(entries.isEmpty())retryMissing()
            }
        }
        private fun card(item:CinemaTitle,image:Bitmap,inGrid:Boolean):View{
            val tile=FrameLayout(context)
            tile.tag=key(item)
            HomeGold.decorate(home,tile)
            tile.addView(ImageView(context).apply{
                scaleType=ImageView.ScaleType.CENTER_CROP
                setImageBitmap(image)
            },-1,-1)
            tile.addView(View(context).apply{background=HomeGold.shading()},-1,-1)
            tile.addView(home.stack().apply{
                setPadding(home.px(10),0,home.px(10),home.px(8))
                addView(home.line(item.name,16,true,HomeGold.ivory,2).apply{
                    typeface=android.graphics.Typeface.DEFAULT_BOLD
                },-1,-2)
                addView(home.line(item.meta,13,true,HomeGold.champagne),-1,-2)
            },FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
            EliteGlass.button(tile,item.name+" · "+item.meta){
                if(home.viewer==item.profile && owner==item.profile && !FamilyRestrictions(context).enabled){
                    home.railFocus(key(item));dialog?.dismiss();item.asSpotlight(home.host).invoke()
                }
            }
            tile.setOnFocusChangeListener{_,on->if(on && !inGrid){
                home.railFocus(key(item))
                if(tile.right+width*2>=row.width)more(entries.size+5)
            }}
            return tile
        }
        private fun append(parent:GridLayout,item:CinemaTitle,image:Bitmap,at:Int=parent.childCount){
            parent.addView(card(item,image,true),at,GridLayout.LayoutParams().apply{
                width=home.gridWidth;height=home.gridWidth/16*9;marginEnd=gap;bottomMargin=gap
            })
        }
        private fun browse(){
            if(entries.isEmpty() || dialog!=null || !home.isAttachedToWindow)return
            val panel=home.stack()
            panel.setBackgroundColor(Color.BLACK)
            panel.setPadding(gap,gap,gap,gap)
            val window=Dialog(home.host,android.R.style.Theme_Material_NoActionBar)
            val head=home.row()
            head.addView(home.line(label,20,true),home.weight())
            head.addView(home.control("Back"){window.dismiss()},-2,home.px(41))
            panel.addView(head,-1,home.px(55))
            columns=((home.width-2*gap)/(home.gridWidth+gap)).coerceAtLeast(1)
            val list=GridLayout(context).apply{columnCount=columns}
            for((item,image) in entries)append(list,item,image)
            grid=list
            panel.addView(ScrollView(context).apply{addView(list,-1,-2)},-1,-1)
            window.setContentView(panel)
            window.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
            window.setOnDismissListener{if(window===dialog){grid=null;dialog=null}}
            dialog=window;window.show()
            if(!isInTouchMode)list.getChildAt(0)?.requestFocus()
            more(page.size)
        }
    }
}
