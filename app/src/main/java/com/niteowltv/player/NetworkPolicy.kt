package com.niteowltv.player

import android.content.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** A delivery filter and bounded receipt log. Producers stay in Director and the existing reminder jobs. */
internal object NetworkPolicy{
    const val prefix="director-network-"
    // Older releases stored exclusions only. Absence from an exclusion list is
    // not evidence of consent. Individual scheduled reminders remain explicit.
    const val subscriptions=prefix+"subscriptions-v2"
    fun selected(p:SharedPreferences)=p.values(subscriptions)
    fun active(p:SharedPreferences,key:String)=key in selected(p) && key !in blocked(p)
    fun leagues(p:SharedPreferences)=selected(p).mapNotNull{key->
        when{key.startsWith("league:")->key.substringAfter(':')
            key.startsWith("team:")->key.substringAfter(':').substringBefore('|')
            else->null}
    }.toSet()
    const val disabled=prefix+"disabled"
    const val extras=prefix+"extras"
    const val history=prefix+"receipts"
    const val delay=prefix+"duration"
    const val interval=prefix+"interval"
    const val cooldown=prefix+"cooldown"
    const val quiet=prefix+"quiet"
    const val begin=prefix+"from"
    const val end=prefix+"until"
    const val delivery=prefix+"delivery"
    const val silent=prefix+"silent"
    const val lead=prefix+"lead"
    const val enabled="director-on"
    val extended=listOf("Final scores","Major upsets","Recommended games","MultiView opportunities","Team news","Injury updates","Upcoming fights","Fight results")
    val combat=setOf("UFC / MMA","Boxing","Wrestling")
    fun SharedPreferences.values(k:String)=getStringSet(k,emptySet()).orEmpty()
    fun blocked(p:SharedPreferences)=p.values(disabled)
    fun extra(p:SharedPreferences,k:String)=k in p.values(extras)
    // Only a provider's final-game headline can describe an upset. Never infer odds from the score.
    private val description=Regex("""(?i)\b(major|massive|stunning|huge|historic|monumental|biggest) upset\b""")
    fun upset(g:Match)=g.state=="post" && description.containsMatchIn(g.context?.headline.orEmpty())
    fun duration(p:SharedPreferences)=p.getInt(delay,10).coerceIn(4,20)*1000L
    fun overlay(p:SharedPreferences)=p.getString(delivery,"")!="History only"
    fun muted(p:SharedPreferences,now:Long):Boolean{
        if(!p.getBoolean(quiet,false))return false
        val h=Calendar.getInstance().apply{timeInMillis=now}.get(Calendar.HOUR_OF_DAY)
        val l=p.getInt(begin,22);val r=p.getInt(end,7)
        return if(l<=r)h in l until r else h>=l || h<r
    }
    fun league(p:SharedPreferences,l:String):Boolean{
        val off=blocked(p)
        return "league:"+l !in off && "sport:"+Scoreboards.sport(l) !in off && "promotion:"+l !in off
    }
    fun permits(p:SharedPreferences,g:Match):Boolean{
        if(!league(p,g.league))return false
        val keys=listOf(g.first,g.second).map{"team:"+DirectorRules.teamKey(g.league,it)}
        if(keys.any{it in blocked(p)})return false
        return active(p,"league:"+g.league) || keys.any{active(p,it)}
    }
    fun event(f:Fight)="event:"+f.id
    fun fighter(t:Side)="fighter:"+t.name.trim().lowercase(java.util.Locale.ROOT)
    fun fight(p:SharedPreferences,f:Fight,manual:Boolean=false):Boolean{
        val keys=f.card.flatMap{listOf(fighter(it.a),fighter(it.b))}
        val off=blocked(p)
        if(DirectorPreferences.fight(f) in p.values(DirectorPreferences.SPORTS) || keys.any{it in off})return false
        if(manual)return league(p,f.promotion)
        return active(p,event(f)) || active(p,"promotion:"+f.promotion) || keys.any{active(p,it)}
    }
    data class Receipt(val at:Long,val title:String,val text:String,val league:String,val id:String,val logo:String)
    fun read(p:SharedPreferences):List<Receipt> = runCatching{
        JSONArray(p.getString(history,"[]")).deskObjects().map{
            Receipt(it.optLong("at"),it.optString("title"),it.optString("text"),it.optString("league"),it.optString("id"),it.optString("logo"))
        }
    }.getOrDefault(emptyList())
    @Synchronized fun record(p:SharedPreferences,id:String,title:String,text:String,l:String,logo:String="",now:Long=System.currentTimeMillis(),manual:Boolean=false,scoped:Boolean=false):Boolean{
        if(!manual && !scoped && !active(p,"league:"+l))return false
        if(!p.getBoolean(enabled,manual) || muted(p,now) || !scoped && !league(p,l))return false
        val past=read(p)
        if(past.any{it.id==id && now-it.at in 0..86400000L})return false
        if(!manual && past.any{now-it.at in 0 until p.getInt(interval,0)*1000L ||
            it.league==l && now-it.at in 0 until p.getInt(cooldown,0)*1000L})return false
        val data=JSONArray()
        for(item in listOf(Receipt(now,title.take(160),text.take(240),l,id,logo))+past.take(49)){
            data.put(JSONObject().put("at",item.at).put("title",item.title).put("text",item.text)
                .put("league",item.league).put("id",item.id).put("logo",item.logo))
        }
        p.edit().putString(history,data.toString()).apply()
        return true
    }
    fun game(p:SharedPreferences,g:Match,reason:String,key:String,now:Long=System.currentTimeMillis()):Boolean{
        if(!permits(p,g))return false
        val score=listOf(g.first.score,g.second.score).takeIf{it.all(String::isNotBlank)}?.joinToString(" – ")?: "vs"
        return record(p,g.id+"|"+key,g.first.short+"  "+score+"  "+g.second.short,reason+"  ·  "+g.detail,g.league,g.first.logo,now,scoped=true)
    }
    // Team news and injuries are opt-in, on-demand inbox updates. Never launch another poll.
    fun team(p:SharedPreferences,c:Club,news:List<SportsDesk.Headline>?,people:List<SportsDesk.Person>?,now:Long){
        if(!p.getBoolean(enabled,false) || !active(p,"team:"+c.key) || !DirectorPreferences(p).sportOn(c.league))return
        if(extra(p,"Team news"))news?.firstOrNull{now-it.at in 0..86400000L}?.let{
            record(p,"news:"+c.key+it.at,c.side.name,it.title,c.league,c.side.logo,now,scoped=true)
        }
        if(extra(p,"Injury updates") && !people.isNullOrEmpty()){
            val key=prefix+"injury-"+c.key
            val rows=people.flatMap{t->t.injuries.map{t.name+" • "+it}}.toSet()
            val change=rows-p.values(key)
            if(p.contains(key) && change.isNotEmpty())record(p,key+change.hashCode(),c.side.name+" • Injury update",change.first(),c.league,c.side.logo,now,scoped=true)
            p.edit().putStringSet(key,rows).apply()
        }
    }
    fun fights(p:SharedPreferences,old:List<Fight>?,fresh:List<Fight>,now:Long){
        if(!p.getBoolean(enabled,false) || old==null || (!extra(p,"Upcoming fights") && !extra(p,"Fight results")))return
        val past=old.associateBy{it.id}
        for(f in fresh){
            if(!fight(p,f))continue
            val prev=past[f.id]
            val text=when{
                extra(p,"Upcoming fights") && f.state=="UPCOMING" && f.start>now && !f.dateOnly && prev?.start!=f.start->
                    GameCalendar.format(f.start,"EEE, MMM d  h:mm a z")
                extra(p,"Fight results") && f.state=="FINAL" && prev?.state?.endsWith("LIVE")==true && now-f.start in 0..43200000L->
                    f.card.firstOrNull{it.result.isNotBlank() && it.section.equals("Main event",true)}?.result?:"Final"
                else->continue
            }
            record(p,"fight-"+f.id+f.state+f.start,f.title,text,f.promotion,now=now,scoped=true)
        }
    }
}
