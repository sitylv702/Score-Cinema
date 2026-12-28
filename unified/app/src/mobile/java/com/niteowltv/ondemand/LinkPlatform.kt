package com.niteowltv.ondemand

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import com.niteowltv.player.*
import java.lang.ref.WeakReference
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One phone-owned session. Device discovery lives exactly as long as the picker. */
internal class LinkPlatform(private val app:Context):LinkClient {
    private class Session(host:Activity,val tv:LinkTransport,var item:LinkMedia){
        val owner=WeakReference(host)
        val lease=Any()
        val tried=hashSetOf(item.url)
        var status=LinkStatus("connecting",item.position)
        var position=item.position
        var message="Connecting…"
        var started=SystemClock.elapsedRealtime()
        var since=0L
        val signals=LinkPicture()
        var lastPosTick=0L
        var saved=0L
        var misses=0
        var loop:Job?=null
        var badge:WeakReference<TextView>?=null
        val port get()=owner.get() as? LinkPort
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val gate=Mutex()
    private var current:Session?=null
    private var connecting=false
    private var update:(()->Unit)?=null
    override fun owns(host:Activity,slot:Int)=current?.let{it.owner.get()===host && it.item.slot==slot}==true
    private fun toast(a:Activity?,msg:String){Toast.makeText(a?:app,msg,Toast.LENGTH_LONG).show()}
    private fun mirror(a:Activity){
        try{a.startActivity(Intent(Settings.ACTION_CAST_SETTINGS))}
        catch(_:Exception){toast(a,"Open Smart View or DeX from Quick Settings if available.")}
    }
    private fun text(a:Activity,value:String,size:Float):TextView=TextView(a).apply{
        text=value;textSize=size;setTextColor(EliteMetal.white);setPadding(18,12,18,12)
    }
    private fun panel(a:Activity)=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;setPadding(22,20,22,20)}
    private fun action(a:Activity,caption:String,go:()->Unit)=Button(a).apply{
        text=caption;textSize=15f;isAllCaps=false;setTextColor(EliteMetal.white);setPadding(22,15,22,15)
        background=EliteMetal.control(a)
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply{topMargin=10}
        setOnClickListener{go()}
    }
    private fun dialog(a:Activity,body:LinearLayout):AlertDialog{
        val shell=ScrollView(a).apply{background=EliteMetal.smoked(a);addView(body)}
        return (AlertDialog.Builder(a)).setView(shell).create()
    }
    override fun open(host:Activity,slot:Int){
        if(host.isFinishing || host.isDestroyed)return
        current?.let{controls(host,it);return}
        if(connecting){toast(host,"Connecting to receiver…");return}
        val port=host as? LinkPort
        val item=port?.linkCurrent(slot)
        val direct=item!=null && !item.customHeaders && internetUrl(item.url)
        val body=panel(host)
        val picker=dialog(host,body)
        body.addView(text(host,"SCORE CINEMA  LINK",21f))
        val status=text(host,when{
            direct->"Looking for TVs on this network…"
            item==null->"Open a video for direct casting. Smart View and compatible DeX displays are available through your phone."
            else->"This source needs local playback or private headers. Use Smart View or DeX."
        },15f)
        body.addView(status)
        val devices=panel(host);body.addView(devices)
        body.addView(action(host,"System casting  /  Smart View"){picker.dismiss();mirror(host)})
        body.addView(text(host,"Samsung DeX and Smart View can also be opened from Quick Settings. For native LINK, open Settings › Player › Score Cinema LINK on the TV.",13f))
        val scan=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val seen=hashSetOf<String>()
        fun add(tv:LinkTransport){
            if(!picker.isShowing || !seen.add(tv.id) || item==null)return
            status.text="Choose a trusted, idle TV"
            devices.addView(action(host,tv.name+"   •   "+tv.protocol){
                picker.dismiss()
                AlertDialog.Builder(host).setTitle(tv.name).setMessage(
                    tv.note+"\n\nSend "+item.title+" directly to this receiver? Only continue if you can see it is idle. The TV receives the original stream address, which may contain account credentials."+
                    (if(tv is DlnaLink)" DLNA sends this address unencrypted on the local network." else "")+
                    " Another screen may count against your provider limit.").setNegativeButton("Cancel",null)
                    .setPositiveButton("Connect"){_,_->connect(host,tv,item)}.show()
            })
        }
        picker.setOnDismissListener{scan.cancel()}
        picker.show()
        if(!direct)return
        scan.launch{try{googleScan(app,::add)}catch(_:Exception){}}
        scan.launch{try{discoverLink(app,::add)}catch(_:Exception){}}
        scan.launch{
            delay(15000)
            if(seen.isEmpty())status.text="No compatible receiver found. Check Wi-Fi, local network access and receiver settings."
        }
    }
    private fun connect(a:Activity,tv:LinkTransport,item:LinkMedia){
        if(connecting || current!=null)return
        val port=a as? LinkPort?:return
        connecting=true
        val pending=AlertDialog.Builder(a).setTitle(tv.name).setMessage(if(tv is NativeLink)tv.note else "Checking receiver availability…")
            .setCancelable(false).show()
        scope.launch{
            try{
                tv.idle()
                val media=port.linkCurrent(item.slot)
                if(a.isDestroyed || a.isFinishing || media==null || media.url!=item.url ||
                    media.account!=item.account || media.customHeaders || media.sourceId!=item.sourceId || media.eventId!=item.eventId)throw LinkChanged()
                val s=Session(a,tv,media)
                if(!port.linkTake(media,s.lease))throw LinkBusy()
                current=s
                try{
                    tv.load(media,true)
                    s.started=SystemClock.elapsedRealtime()
                }catch(e:Exception){
                    if(e is LinkUnsupported || e is LinkBusy || e is LinkChanged){
                        finish(s,true);throw e
                    }
                    s.message="Waiting for TV confirmation"
                }
                showSession(s)
                watch(s)
                if(current===s && !a.isDestroyed && !a.isFinishing)controls(a,s)
            }catch(e:Exception){
                if(current==null)runCatching{tv.close()}
                toast(a,when(e){
                    is LinkBusy->"Receiver busy, pairing declined or stream limit reached."
                    is LinkChanged->"Playback changed. No further commands sent."
                    else->"Direct playback could not start. Check receiver compatibility or use Smart View."
                })
            }finally{
                connecting=false
                if(!a.isDestroyed)pending.dismiss()
            }
        }
    }
    private fun showSession(s:Session){
        val a=s.owner.get()?:return
        if(a.isFinishing || a.isDestroyed || s.item.slot>=0)return
        val icon=a.window.decorView.findViewWithTag<View>("link-cast")?:return
        val parent=icon.parent as? FrameLayout?:return
        val badge=text(a,"",15f).apply{
            gravity=Gravity.CENTER
            background=EliteMetal.smoked(a)
            setOnClickListener{if(current===s)controls(a,s)}
        }
        parent.addView(badge,FrameLayout.LayoutParams(-2,-2,Gravity.CENTER))
        s.badge=WeakReference(badge)
        updateSession(s)
    }
    private fun updateSession(s:Session){
        s.badge?.get()?.text="Score Cinema LINK   •   "+s.tv.name+"\n"+s.item.title+"\n"+s.message
        update?.invoke()
    }
    private fun save(s:Session){
        if(!s.item.live && s.status.duration>0 && s.position>0)
            s.port?.linkProgress(s.item,s.position,s.status.duration)
    }
    private fun finish(s:Session,restore:Boolean){
        if(current!==s)return
        s.loop?.cancel();current=null
        runCatching{save(s)}
        s.badge?.get()?.let{v->(v.parent as? ViewGroup)?.removeView(v)}
        Connections.drop(s.lease)
        runCatching{s.tv.close()}
        update?.invoke()
        val a=s.owner.get()
        if(a!=null && !a.isFinishing && !a.isDestroyed){
            if(restore)s.port?.linkRestore(s.item,s.position) else s.port?.linkDetached(s.item,s.position)
        }
    }
    private suspend fun replace(s:Session,next:LinkMedia){
        if(next.account!=s.item.account || next.eventId!=s.item.eventId || !internetUrl(next.url) ||
            next.customHeaders || (next.until?:Long.MAX_VALUE)<=System.currentTimeMillis())throw LinkUnsupported()
        s.tv.load(next,false)
        s.item=next;s.position=next.position;s.started=SystemClock.elapsedRealtime();s.since=0;s.lastPosTick=0
        s.status=LinkStatus("connecting");s.message="Waiting for TV confirmation"
    }
    private suspend fun refresh(s:Session){
        val r=s.tv.status()
        val now=SystemClock.elapsedRealtime()
        s.status=r;s.misses=0
        val advanced=r.pos!=s.position
        if(r.pos>0L)s.position=r.pos
        if(s.lastPosTick==0L || advanced || r.state!="playing")s.lastPosTick=now
        val stalled=r.state=="playing" && r.duration>0L && r.pos>0L && now-s.lastPosTick>18000L
        if(now-s.saved>12000){s.saved=now;save(s)}
        if(!stalled && r.state in listOf("playing","paused")){
            s.since=0
            s.message=if(r.state=="playing")"Playing • reported by TV" else "Paused on TV"
            return
        }
        if(r.state=="ended" && !s.item.live){
            s.message="Playback ended on TV"
            return
        }
        if(s.since==0L)s.since=now
        if(stalled || r.state=="error" || r.state=="ended" || now-s.since>18000){
            s.message="TV playback interrupted. Return to phone or choose another source."
            if(!s.tried.add("checked:"+s.item.url))return
            val next=s.port?.linkAlternative(s.item,s.tried)?:return
            if(!s.tried.add(next.url))return
            s.signals.recovery()
            s.message="Guardian Pro • switching broadcast"
            update?.invoke()
            replace(s,next)
        }else s.message="Waiting for TV playback…"
    }
    private fun watch(s:Session){
        s.loop=scope.launch{
            while(isActive && current===s){
                gate.withLock{
                    if(current!==s)return@launch
                    try{refresh(s)}catch(_:LinkChanged){
                        finish(s,false);toast(null,"TV playback changed. LINK released its connection.");return@launch
                    }catch(e:CancellationException){if(!isActive)throw e}
                    catch(_:Exception){
                        s.misses++
                        s.message="TV status unavailable • reconnecting. Check the TV before starting another stream."
                    }
                    updateSession(s)
                }
                delay(when{
                    s.misses>2->15000L
                    s.status.state=="ended" && !s.item.live->30000L
                    s.misses>0->4000L
                    s.tv is NativeLink && s.status.state!="paused"->1800L
                    update!=null || s.since>0->2800L
                    else->8500L
                })
            }
        }
    }
    private fun controls(a:Activity,s:Session){
        val body=panel(a);val d=dialog(a,body)
        val label=text(a,"",16f)
        body.addView(text(a,"SCORE CINEMA  LINK",21f));body.addView(label)
        var busyCommand=false
        fun run(action:String,value:Long=0){
            if(busyCommand)return
            busyCommand=true
            scope.launch{try{gate.withLock{
                if(current!==s)return@launch
                try{
                    when(action){
                        "prev","next"->{
                            val next=s.port?.linkAdjacent(s.item,if(action=="next")1 else -1)?:throw LinkUnsupported()
                            replace(s,next);s.tried.clear();s.tried.add(next.url)
                        }
                        "return","stop"->{
                            s.tv.command("stop");finish(s,action=="return");return@launch
                        }
                        else->s.tv.command(action,value)
                    }
                    refresh(s)
                }catch(_:LinkChanged){finish(s,false);toast(a,"The TV is no longer playing this session.")}
                catch(_:Exception){s.message="TV did not confirm that action. Check the receiver."}
                if(current===s)updateSession(s)
            }}finally{busyCommand=false}}
        }
        val toggle=action(a,"Pause"){run(if(s.status.state=="paused")"play" else "pause")}
        body.addView(toggle)
        val seek=SeekBar(a).apply{
            max=1000
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onStartTrackingTouch(bar:SeekBar){}
                override fun onProgressChanged(bar:SeekBar,n:Int,user:Boolean){}
                override fun onStopTrackingTouch(bar:SeekBar){run("seek",s.status.duration*bar.progress/1000)}
            })
        }
        body.addView(seek,-1,(48*a.resources.displayMetrics.density).toInt())
        fun pair(left:String,right:String,op:(Boolean)->Unit):LinearLayout{
            val row=LinearLayout(a);body.addView(row)
            for((i,name) in listOf(left,right).withIndex())row.addView(action(a,name){op(i==1)},LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(4,10,4,0)})
            return row
        }
        val channels=pair("Previous channel","Next channel"){run(if(it)"next" else "prev")}
        val volume=pair("Volume −","Volume +"){run("volume",((s.status.volume?:0)+if(it)5 else -5).coerceIn(0,100).toLong())}
        val back=action(a,"Return to phone"){run("return")};body.addView(back)
        body.addView(action(a,"Stop and disconnect"){run("stop")})
        val forget=action(a,"Release lost connection"){
            AlertDialog.Builder(a).setTitle("Confirm the TV stopped").setMessage("Only release the account slot after stopping playback on the TV.")
                .setNegativeButton("Cancel",null).setPositiveButton("TV stopped"){_,_->finish(s,false)}.show()
        }
        body.addView(forget)
        fun visible(v:View,show:Boolean){v.visibility=if(show)View.VISIBLE else View.GONE}
        val paint:()->Unit={
            if(current!==s || a.isDestroyed || a.isFinishing){if(d.isShowing)d.dismiss()}
            else{
                val status=s.status
                label.text=s.tv.name+"   •   "+s.tv.protocol+"\n"+s.item.title+"\n"+s.message+
                    (if(!s.item.live && status.duration>0)"\n"+DlnaLink.time(s.position)+" / "+DlnaLink.time(status.duration) else "")+
                    (status.volume?.let{"   •   Volume "+it+"%"}?:"")
                toggle.text=if(status.state=="paused")"Play" else "Pause"
                visible(toggle,status.state in listOf("playing","paused"))
                visible(volume,status.volume!=null)
                visible(channels,s.item.live && s.item.eventId.isEmpty() && s.item.sourceId in setOf("live","multi"))
                visible(back,a===s.owner.get())
                visible(forget,s.misses>=2)
                visible(seek,!s.item.live && status.duration>0)
                if(!seek.isPressed && status.duration>0)seek.progress=(s.position*1000/status.duration).toInt()
            }
        }
        update=paint;d.setOnDismissListener{if(update===paint)update=null}
        paint();d.show()
    }
}
