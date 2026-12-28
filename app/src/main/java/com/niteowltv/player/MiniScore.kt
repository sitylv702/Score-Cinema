package com.niteowltv.player

import android.view.*
import android.widget.*
import android.util.TypedValue
import kotlinx.coroutines.*

/** No ticker or request of its own. Only adjacent, verified Guardian snapshots can produce a card. */
internal class ScoreChanges {
    data class Update(val game:Match,val first:Boolean,val event:String)
    private val seen=linkedMapOf<String,Long>()
    private var last=0L
    fun accept(old:Match?,g:Match,now:Long,current:String?,prefs:DirectorPreferences,teams:Set<String>):Update?{
        if(g.id==current || !prefs.scores(g,teams) || old==null || old.id!=g.id || old.verifiedAt>=g.verifiedAt ||
            now-g.verifiedAt !in 0..15000L || g.verifiedAt-old.verifiedAt>30000L || !GuardianPro.live(old,now) ||
            !GuardianPro.live(g,now) || !ScoreVerification.same(old,g) || g.period<old.period ||
            last!=0L && now-last<12000L)return null
        fun delta(a:Side,b:Side):Int?{
            if(a.teamId.isNotBlank() && b.teamId.isNotBlank() && a.teamId!=b.teamId)return null
            val x=a.score.toIntOrNull()?.takeIf{it>=0}?:return null
            val y=b.score.toIntOrNull()?.takeIf{it>=0}?:return null
            return y-x
        }
        val x=delta(old.first,g.first)?:return null
        val y=delta(old.second,g.second)?:return null
        if(!(x>0 && y==0 || y>0 && x==0))return null
        val team=if(x>0)g.first else g.second
        val points=x+y
        val sport=Scoreboards.sport(g.league)
        val c=g.context
        val play=c?.takeIf{it.scoringPlay && it.playId.isNotBlank() && it.playId!="null"}
        if(play!=null && (play.playId==old.context?.playId ||
            play.scoringTeamId.isNotBlank() && play.scoringTeamId!=team.teamId))return null
        val named=play?.playType.orEmpty().lowercase()
        val event=when(sport){
            "Football"->when{
                points in 6..8 && "touchdown" in named->"TOUCHDOWN"
                points==3 && "field goal" in named->"FIELD GOAL"
                points in 2..8->"SCORE +$points"
                else->return null
            }
            "Hockey","Soccer"->if(points==1)"GOAL" else return null
            "Baseball","Softball"->when{
                points>4->return null
                "home run" in named || "homer" in named->"HOME RUN"
                points==1->"RUN"
                else->"$points RUNS"
            }
            "Basketball"->if(points in 3..6)"SCORE +$points" else return null
            else->return null
        }
        seen.entries.removeAll{now-it.value>3600000L}
        val key=g.id+"|"+g.first.score+"|"+g.second.score
        val playKey=play?.let{g.id+"|play|"+it.playId}
        if(key in seen || playKey!=null && playKey in seen ||
            sport=="Basketball" && now-(seen[g.id]?:0L)<90000L)return null
        while(seen.size>125)seen.remove(seen.keys.first())
        seen[key]=now
        if(playKey!=null)seen[playKey]=now
        seen[g.id]=now;last=now
        return Update(g,x>0,event)
    }
}

internal class MiniScore(private val a:PlayerActivity){
    private var card:View?=null
    private var timer:Job?=null
    private var active:Match?=null
    fun update(rows:List<Match>,current:String?){
        val old=active?:return
        val g=rows.firstOrNull{it.id==old.id}
        if(g==null || g.id==current || !GuardianPro.live(g,System.currentTimeMillis()) ||
            g.first.score!=old.first.score || g.second.score!=old.second.score || !ScoreVerification.same(g,old))dismiss()
    }
    fun show(update:ScoreChanges.Update){
        val g=update.game
        if(a.stopped || a.isFinishing || !a.singleFullscreen() || !GuardianPro.live(g,System.currentTimeMillis()))return
        dismiss()
        val root=a.findViewById<FrameLayout>(android.R.id.content)
        val w=root.width.takeIf{it>0}?:a.resources.displayMetrics.widthPixels
        val h=root.height.takeIf{it>0}?:a.resources.displayMetrics.heightPixels
        val width=(w*.179f).toInt()
        val height=(h*.078f).toInt()
        val pad=maxOf(1,height/17)
        val b=a.box().apply{
            tag="director-mini-score"
            descendantFocusability=ViewGroup.FOCUS_BLOCK_DESCENDANTS
            isClickable=false;isFocusable=false
            background=liveShape(Signature.surface,Signature.edge,maxOf(1,h/720))
            setPadding(pad,pad,pad,pad)
            elevation=a.dp(6).toFloat()
        }
        val white=Signature.white
        fun label(value:String,f:Float)=TextView(a).apply{
            text=value;gravity=Gravity.CENTER;isSingleLine=true;setHorizontallyScrolling(false)
            includeFontPadding=false;typeface=android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(white)
            val size=minOf(width*f,height*.39f).toInt().coerceAtLeast(8)
            setTextSize(TypedValue.COMPLEX_UNIT_PX,size.toFloat())
            if(android.os.Build.VERSION.SDK_INT>=26)setAutoSizeTextTypeUniformWithConfiguration(5,size,1,TypedValue.COMPLEX_UNIT_PX)
        }
        val scoring=if(update.first)g.first else g.second
        val title=label(update.event+"  ·  "+scoring.short,.081f).apply{setTextColor(Signature.gold)}
        b.addView(title,LinearLayout.LayoutParams(-1,(height*.39f).toInt()))
        val row=a.box(false).apply{gravity=Gravity.CENTER_VERTICAL;isBaselineAligned=false}
        fun logo(s:Side){
            val size=minOf(width/9,height*2/5)
            val image=ImageView(a).apply{scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=s.name}
            row.addView(image,size,size)
            a.logoLoader.bind(image,s.logo,SportsMarks.forLeague(g.league))
        }
        logo(g.first)
        val name=g.first.short+" "+g.first.score+" – "+g.second.score+" "+g.second.short
        val start=if(update.first)g.first.short.length+1 else name.indexOf(" – ")+3
        val tint=android.text.SpannableString(name).apply{
            setSpan(android.text.style.ForegroundColorSpan(Signature.live),start,start+scoring.score.length,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val score=label(name,.09f).apply{text=tint}
        row.addView(score,a.weighted(false))
        logo(g.second)
        b.addView(row,a.weighted(true))
        card=b;active=g
        root.addView(b,FrameLayout.LayoutParams(width,height,Gravity.BOTTOM or Gravity.LEFT).apply{
            leftMargin=(w*.018f).toInt();bottomMargin=(h*.088f).toInt()
        })
        b.translationX=-width*1.2f
        b.animate().translationX(0f).setDuration(150L).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        GuardianActivity.note(GuardianActivity.Signal.DIRECTOR)
        timer=a.scope.launch{
            delay(1500L)
            if(card===b)score.text=name
            delay(3500L)
            if(card===b)dismiss()
        }
    }
    fun dismiss(){
        timer?.cancel();timer=null
        card?.let{it.animate().cancel();(it.parent as? ViewGroup)?.removeView(it)}
        card=null;active=null
    }
}
