package com.niteowltv.player

import android.view.*
import android.widget.*
import kotlinx.coroutines.*

/** Never turn a repeat, a chord, or the release of somebody else's key into a click.
 * Android TV remotes can rewrite downTime on release. Match the device and key
 * and require an uninterrupted down/up sequence instead. */
internal class AlertPress {
    private val held=mutableSetOf<Int>()
    private var key=-1
    private var device=-1
    private var started=0L
    val pending get()=held.isNotEmpty()
    fun owns(code:Int)=code in held
    fun cancel(){key=-1}
    fun reset(){cancel();held.clear()}
    private fun clean(e:KeyEvent)=e.repeatCount==0 && !e.isCanceled && !e.isLongPress &&
        e.flags and KeyEvent.FLAG_CANCELED_LONG_PRESS==0
    fun down(e:KeyEvent):Boolean{
        cancel()
        if(!held.add(e.keyCode) || held.size!=1 || !clean(e))return false
        key=e.keyCode;device=e.deviceId;started=e.eventTime
        return true
    }
    fun up(e:KeyEvent):Boolean{
        val accepted=held.remove(e.keyCode) && key==e.keyCode && device==e.deviceId &&
            e.eventTime>=started && clean(e)
        cancel()
        return accepted
    }
    companion object {
        fun ok(code:Int)=code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER ||
            code==KeyEvent.KEYCODE_NUMPAD_ENTER
        fun volume(code:Int)=code==KeyEvent.KEYCODE_VOLUME_UP || code==KeyEvent.KEYCODE_VOLUME_DOWN ||
            code==KeyEvent.KEYCODE_VOLUME_MUTE || code==KeyEvent.KEYCODE_MUTE
    }
}

/** Inside the content frame so touch and the Activity key dispatcher own the same controls. */
internal class DirectorPopup(private val a:PlayerActivity){
    private var panel:View?=null
    private var previous:View?=null
    private var keys=listOf<View>()
    private var timeout:Job?=null
    private var valid:(()->Boolean)?=null
    private val press=AlertPress()
    private var entered=false
    private var armed:View?=null
    private var safeIndex=0
    private fun disarm(){armed?.isPressed=false;armed=null;press.cancel()}
    private var touching=false
    private var game:String?=null
    private var zone=false
    val visible get()=panel!=null
    private var detail:TextView?=null
    private var headline:TextView?=null
    private var score:TextView?=null
    private var last:Match?=null
    private var expires=0L
    private var caption=""
    private var narrow=false

    companion object{
        fun offense(g:Match):Side?{
            val id=g.context?.possessionId?.takeIf{it.isNotBlank()}?:return null
            return listOf(g.first,g.second).singleOrNull{it.teamId==id}
        }
        fun zoneKey(g:Match):String?{
            val c=g.context?:return null
            if(!c.redZone || Scoreboards.sport(g.league)!="Football" || c.scoringPlay ||
                g.first.score.toIntOrNull()==null || g.second.score.toIntOrNull()==null)return null
            val side=offense(g)?:return null
            return side.teamId+"|"+c.drive
        }
        fun gameLine(g:Match,zone:Boolean):String{
            val c=g.context
            if(!zone)return g.detail
            val quarter=when(g.period){in 1..4->"Q"+g.period;else->""}
            val period=if(quarter.isNotBlank() && !c?.displayClock.isNullOrBlank())quarter+" "+c?.displayClock else g.detail.ifBlank{quarter}
            return listOf(period,c?.situation.orEmpty()).filter{it.isNotBlank()}.joinToString("  ·  ")
        }
    }
    private fun refresh(g:Match){
        last=g
        val attacking=if(zone)offense(g) else null
        headline?.text=if(!zone)caption else if(attacking!=null)
            attacking.name.substringAfterLast(' ').ifBlank{attacking.short}.uppercase()+" IN RED ZONE"
            else ""
        val clock=gameLine(g,zone)
        detail?.text=clock.ifBlank{g.eventTitle}
        val points=if(g.first.score.isNotBlank() && g.second.score.isNotBlank())
            g.first.score+" – "+g.second.score else "vs"
        score?.text=g.first.short+"  "+points+"  "+g.second.short
        panel?.contentDescription=listOf(headline?.text,g.first.name,points,g.second.name,clock).joinToString("  ")
    }
    fun update(rows:List<Match>){
        val id=game?:return
        val current=rows.firstOrNull{it.id==id}
        if(current==null || valid?.invoke()==false || !GuardianPro.live(current,System.currentTimeMillis()) ||
            zone && (zoneKey(current)==null || zoneKey(current)!=last?.let(::zoneKey)) ||
            last?.let{!ScoreVerification.same(it,current)}==true){dismiss();return}
        if(current.verifiedAt>(last?.verifiedAt?:0L))refresh(current)
    }
    private fun expiry(box:View){
        timeout?.cancel()
        timeout=a.scope.launch{
            val active=box.hasFocus() || touching
            val due=if(active)Long.MAX_VALUE else expires-android.os.SystemClock.elapsedRealtime()
            val fresh=last?.let{it.verifiedAt+GuardianPro.FRESH_MS-System.currentTimeMillis()}?:Long.MAX_VALUE
            if(minOf(due,fresh)==Long.MAX_VALUE)return@launch
            delay(minOf(due,fresh).coerceAtLeast(1L))
            if(panel!==box)return@launch
            if(last?.let{!GuardianPro.live(it,System.currentTimeMillis())}==true ||
                !touching && !box.hasFocus() && android.os.SystemClock.elapsedRealtime()>=expires)dismiss()
            else expiry(box)
        }
    }
    fun show(title:String,body:String,g:Match?,items:List<Pair<String,()->Unit>>,redZone:Boolean=false,alsoBrowsing:Boolean=false,ttlMs:Long=10000L,stillValid:(()->Boolean)?=null){
        dismiss()
        if(redZone && (g==null || zoneKey(g)==null))return
        if(a.stopped || a.isFinishing || !a.singleFullscreen() && !alsoBrowsing ||
            g!=null && !GuardianPro.live(g,System.currentTimeMillis()))return
        val holder=a.findViewById<FrameLayout>(android.R.id.content)
        val pixels=a.resources.displayMetrics
        val w=holder.width.takeIf{it>0}?:pixels.widthPixels
        val h=holder.height.takeIf{it>0}?:pixels.heightPixels
        narrow=w<h || w<800
        // The dense three-line layout scales to TV resolution. Expand only for small displays.
        val minimum=when{
            w<h->maxOf(252,a.dp(232),(h*.35f).toInt())
            narrow->maxOf(252,a.dp(210))
            else->232
        }
        val placement=EliteMetal.notice(w,h,a.isHandheld())
        val width=placement?.width?:maxOf((w*.238f).toInt(),minOf((w*.88f).toInt(),minimum))
        val height=placement?.height?:maxOf((h*.079f).toInt(),if(narrow)maxOf(55,a.dp(53)) else 46).coerceAtMost((h*.20f).toInt())
        val pad=maxOf(2,height/20)
        val border=maxOf(1,height/65)
        val gold=HomeGold.champagne
        val box=a.box(false).apply{
            tag="director-top-bar";gravity=Gravity.CENTER_VERTICAL
            isClickable=true;isFocusable=false;isBaselineAligned=false
            descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
            background=EliteMetal.smoked(a)
            setPadding(pad*2,pad,pad,pad)
            elevation=a.dp(5).toFloat()
        }
        fun TextView.fit(size:Float){
            includeFontPadding=false;setHorizontallyScrolling(false)
            val max=size.toInt().coerceAtLeast(9)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,max.toFloat())
            if(android.os.Build.VERSION.SDK_INT>=26)setAutoSizeTextTypeUniformWithConfiguration(
                (max*.64f).toInt().coerceAtLeast(7),max,1,android.util.TypedValue.COMPLEX_UNIT_PX)
            ellipsize=android.text.TextUtils.TruncateAt.END
        }
        fun label(value:String,titleLine:Boolean=false)=TextView(a).apply{
            text=value;isSingleLine=true
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)
            setTextColor(if(titleLine)gold else Signature.white)
            fit(height*(if(titleLine).262f else .235f))
        }
        val info=a.box().apply{gravity=Gravity.CENTER_VERTICAL}
        headline=label(title,true).also{info.addView(it,a.weighted(true))}
        if(g!=null){
            val badge=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false}
            fun logo(side:Side){
                if(side.logo.isBlank())return
                val icon=ImageView(a).apply{scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=side.name}
                val size=(height*.28f).toInt()
                badge.addView(icon,LinearLayout.LayoutParams(size,size).apply{marginEnd=pad})
                a.logoLoader.bind(icon,side.logo)
            }
            logo(g.first)
            score=label("").also{it.fit(height*.27f);badge.addView(it,-2,-1)}
            logo(g.second)
            info.addView(badge,a.weighted(true))
        }
        detail=label(body).also{
            if(g==null){it.isSingleLine=false;it.maxLines=2;it.setHorizontallyScrolling(false)}
            info.addView(it,a.weighted(true,if(g==null)2f else 1f))
        }
        val actions=if(items.isNotEmpty())a.box(false).apply{
            gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false
        } else null
        if(actions!=null){
            box.orientation=LinearLayout.VERTICAL
            // Keep the score and both logos on one line above the actions.
            info.removeView(detail)
            box.addView(info,a.weighted(true,2f))
            actions.addView(detail,a.weighted(false))
            box.addView(actions,a.weighted(true))
        }else box.addView(info,a.weighted(false))
        panel=box;game=g?.id;zone=redZone
        safeIndex=items.indexOfFirst{it.first=="DISMISS"}.coerceAtLeast(0)
        valid=stillValid;caption=title
        if(g!=null)refresh(g)
        keys=items.map{(textValue,fn)->
            val button=a.action(textValue){
                if(panel===box && !a.stopped && !a.isFinishing){
                    disarm()
                    GuardianActivity.note(GuardianActivity.Signal.ACTION)
                    fn()
                }
            }.apply{
                isFocusable=false;isFocusableInTouchMode=false
                minWidth=0;minHeight=0;minimumWidth=0;minimumHeight=0
                setPadding(border*2,0,border*2,0);maxLines=if(textValue=="WATCH NOW")2 else 1
                typeface=android.graphics.Typeface.create("sans-serif-condensed",android.graphics.Typeface.BOLD)
                fit(minOf(height*.211f,width*.042f))
                if(textValue=="WATCH NOW"){text="Watch Now";maxLines=1}
                if(textValue=="DISMISS")text="Dismiss"
                background=CommandFinish.focus(a)
                setOnFocusChangeListener{_,has->
                    if(!has && panel===box){
                        disarm()
                        box.post{if(panel===box && entered && !box.hasFocus())cancelInput()}
                    }
                }
            }
            val fraction=if(textValue=="DISMISS").177f else .204f
            val portion=if(actions==null)fraction else if(textValue=="WATCH NOW").25f else .22f
            (actions?:box).addView(button,LinearLayout.LayoutParams((width*portion).toInt(),-1).apply{marginStart=pad})
            button
        }
        holder.addView(box,placement?:FrameLayout.LayoutParams(width,height,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply{
            topMargin=(h*.018f).toInt()
        })
        box.translationY=if(placement!=null)height*1.32f else -height*1.22f
        box.animate().translationY(0f).setDuration(165L).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        if(items.isNotEmpty())GuardianActivity.note(GuardianActivity.Signal.DIRECTOR)
        expires=android.os.SystemClock.elapsedRealtime()+ttlMs.coerceAtMost(10000L)
        expiry(box)
    }
    fun touch(e:MotionEvent):Boolean{
        if(e.actionMasked==MotionEvent.ACTION_DOWN){
            disarm()
            val r=android.graphics.Rect()
            touching=panel?.getGlobalVisibleRect(r)==true && r.contains(e.rawX.toInt(),e.rawY.toInt())
        }
        val consume=touching
        if(e.actionMasked==MotionEvent.ACTION_UP || e.actionMasked==MotionEvent.ACTION_CANCEL){
            touching=false
            if(consume)panel?.let(::expiry)
        }
        return consume
    }
    fun back():Boolean{if(!entered)return false;dismiss();return true}
    fun cancelInput(){
        disarm();press.reset()
        val box=panel as? ViewGroup?:return
        if(!entered)return
        entered=false
        val restore=previous.takeIf{box.hasFocus()}
        previous=null
        box.descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
        keys.forEach{it.isFocusable=false}
        if(restore?.isAttachedToWindow==true && restore.isShown)restore.requestFocus()
        expiry(box)
    }
    private fun focus(box:ViewGroup,i:Int){
        val button=keys[i.coerceIn(keys.indices)]
        if(!button.requestFocus())button.requestFocusFromTouch()
        if(!button.hasFocus())cancelInput() else expiry(box)
    }
    fun key(e:KeyEvent):Boolean{
        val code=e.keyCode
        val box=panel as? ViewGroup
        // Consume the rest of a captured press even if the alert expired or changed.
        if(box==null || keys.isEmpty()){
            if(!press.owns(code))return false
            if(e.action==KeyEvent.ACTION_UP)press.up(e)
            return true
        }
        if(entered && !box.hasFocus())cancelInput()
        if(AlertPress.volume(code)){disarm();return false}
        val menu=code==KeyEvent.KEYCODE_MENU
        if(!entered && !menu && !press.pending)return false
        if(!a.window.decorView.hasWindowFocus() || a.stopped || a.isFinishing){
            cancelInput();return true
        }
        val index=keys.indexOfFirst{it.hasFocus()}
        when(e.action){
            KeyEvent.ACTION_DOWN->{
                disarm()
                if(!press.down(e) || !entered)return true
                when(code){
                    KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE->dismiss()
                    KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_UP->focus(box,index-1)
                    KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_DOWN->focus(box,index+1)
                    else->if(AlertPress.ok(code) && index>=0){
                        armed=keys[index]
                        armed?.isPressed=true
                    }
                }
            }
            KeyEvent.ACTION_UP->{
                val target=armed
                val accepted=press.up(e)
                disarm()
                if(!accepted)return true
                if(menu && !entered){
                    previous=a.currentFocus
                    entered=true
                    box.descendantFocusability=ViewGroup.FOCUS_AFTER_DESCENDANTS
                    keys.forEach{it.isFocusable=true}
                    focus(box,safeIndex)
                }else if(entered && AlertPress.ok(code) && target!=null &&
                    target in keys && target.hasFocus() && target.isEnabled && target.isShown){
                    target.performClick()
                }
            }
            else->disarm()
        }
        return true
    }
    fun dismiss(){
        disarm();entered=false
        timeout?.cancel();timeout=null
        val restore=if(panel?.hasFocus()==true)previous else null
        panel?.let{it.animate().cancel();(it.parent as? ViewGroup)?.removeView(it)}
        detail=null;score=null;headline=null;last=null
        panel=null;valid=null;previous=null;game=null;keys=emptyList();touching=false
        if(restore?.isAttachedToWindow==true && restore.isShown)restore.requestFocus()
    }
}
