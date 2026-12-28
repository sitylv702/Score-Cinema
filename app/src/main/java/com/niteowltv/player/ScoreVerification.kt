package com.niteowltv.player

import org.json.JSONObject
import org.json.JSONArray
import kotlin.math.abs

/** Provider adapters used inside ScheduleStore's existing lock, throttle and cache. */
internal object ScoreVerification {
    private val invalid=Regex("(?i)cancel|postpon|suspend|delay|abandon|replay|no[ _-]contest|(?:rain|weather|lightning)[ _-]hold")
    fun state(raw:String,detail:String,completed:Boolean=false):String=when(val flag=invalid.find(detail)?.value?.lowercase()){
        null->if(completed)"post" else raw
        "postpon"->"postponed"
        "replay"->"replay"
        "cancel","abandon"->"cancelled"
        else->if(flag.startsWith("no"))"cancelled" else "delayed"
    }
    // These are provider status fields only. Clocks, scores, guide slots and
    // elapsed wall time never promote an event to live or mark it finished.
    private fun token(value:String)=value.trim().uppercase().removePrefix("STATUS_").replace(' ','_').replace('-','_')
    private fun mapped(value:String)=when(token(value)){
        "POST","FINAL","FINAL_OT","FINAL_SO","FINAL_AFTER_OVERTIME","FULL_TIME","END_OF_GAME","GAME_OVER","FINISHED","COMPLETED"->"post"
        "IN","LIVE","IN_PROGRESS","HALFTIME","HALF_TIME","INTERMISSION","END_PERIOD","END_OF_PERIOD",
        "END_OF_HALF","END_OF_QUARTER","END_OF_REGULATION","OVERTIME","OT","EXTRA_TIME","EXTRA_INNINGS","SHOOTOUT"->"in"
        "PRE","SCHEDULED","PREGAME","PRE_GAME"->"pre"
        else->"unconfirmed"
    }
    fun phase(type:JSONObject?):String{
        if(type==null)return "unconfirmed"
        val raw=mapped(type.optString("state"))
        val name=mapped(type.optString("name"))
        val value=when{
            raw=="post" || name=="post"->"post"
            raw=="in" || name=="in"->"in"
            raw=="pre" || name=="pre"->"pre"
            else->sequenceOf("shortDetail","detail","description").map{mapped(type.optString(it))}
                .firstOrNull{it!="unconfirmed"}?:"unconfirmed"
        }
        val text=type.optString("state")+" "+type.optString("name")+" "+type.optString("description")+" "+
            type.optString("detail")+" "+type.optString("shortDetail")
        return state(value,text,type.optBoolean("completed"))
    }
    fun detail(type:JSONObject?):String{
        if(type==null)return ""
        for(key in listOf("shortDetail","detail","description")){
            val text=type.optString(key).trim()
            if(text.isNotEmpty() && text!="null")return text
        }
        return when(token(type.optString("name").ifBlank{type.optString("state")})){
            "HALFTIME","HALF_TIME"->"Halftime"
            "INTERMISSION"->"Intermission"
            "END_PERIOD","END_OF_PERIOD"->"End of period"
            "END_OF_REGULATION"->"End of regulation"
            "OVERTIME","OT"->"Overtime"
            "EXTRA_TIME"->"Extra time"
            "EXTRA_INNINGS"->"Extra innings"
            "SHOOTOUT"->"Shootout"
            "WEATHER_DELAY","WEATHER_HOLD"->"Weather delay"
            "RAIN_DELAY","RAIN_HOLD"->"Rain delay"
            else->""
        }
    }
    fun tracking(g:Match,now:Long)=g.state=="in" || !g.dateOnly && (g.state=="delayed" ||
        (g.state=="pre" || g.state=="unconfirmed") && now>=g.start-1800000L)
    fun interval(rows:List<Match>,now:Long):Long=when{
        rows.any{it.state=="in" || tracking(it,now) && now-it.start in -300000L..1800000L}->7000L
        rows.any{tracking(it,now)}->15000L
        else->60000L
    }
    fun snapshot(g:Match,stamp:Long,now:Long):Match{
        val row=if(g.verifiedAt==stamp)g else g.copy(verifiedAt=stamp)
        if(row.state=="post")return GameFinish.record(row,null,stamp)
        if(row.state=="pre" && !row.dateOnly && now>=row.start && !GuardianPro.fresh(stamp,now))
            return row.copy(state="unconfirmed",detail=GuardianPro.last(row))
        if(row.state!="in" || GuardianPro.live(row,now))return row
        return row.copy(state="unconfirmed",detail=GuardianPro.last(row))
    }
    private fun key(s:String)=s.lowercase().filter{it.isLetterOrDigit()}
    fun same(a:Match,b:Match):Boolean{
        if(a.league!=b.league)return false
        // A weather hold can move the published start by hours. For cross-feed
        // matching keep the narrow time guard, especially for doubleheaders.
        if(abs(a.start-b.start)>30*60000L && (a.id.isBlank() || a.id!=b.id || a.start<=0 || b.start<=0 ||
                ScheduleDates.key(a.start)!=ScheduleDates.key(b.start)))return false
        fun side(x:Side,y:Side)=key(x.name)==key(y.name) || x.short.length>=2 && key(x.short)==key(y.short)
        return side(a.first,b.first) && side(a.second,b.second)
    }
    fun reconcile(old:Match?,next:Match):Match{
        if(old==null)return GameFinish.record(next,null)
        if(old.verifiedAt>next.verifiedAt || old.state=="post" && next.state!="post" ||
            old.state=="post" && old.first.score.isNotBlank() && old.second.score.isNotBlank() &&
                (next.first.score.isBlank() || next.second.score.isBlank()) ||
            (old.state=="in" || old.state=="delayed") && (next.state=="unconfirmed" ||
                next.state=="pre" && old.start==next.start) ||
            old.state=="in" && next.state=="in" && old.period==next.period && old.period>0 &&
                old.league in listOf("NFL","NBA","NHL","WNBA") && old.context?.clock!=null && next.context?.clock!=null &&
                next.context.clock>old.context.clock+5 && next.first.score==old.first.score && next.second.score==old.second.score ||
            old.state=="in" && next.state=="in" && next.period in 1 until old.period ||
            old.id==next.id && !same(old,next) && old.state=="in"){
            GuardianActivity.note(GuardianActivity.Signal.CONFLICT)
            return old
        }
        if(old.state==next.state && listOf(old.first.score to next.first.score,old.second.score to next.second.score)
                .any{(a,b)->(a.toIntOrNull()?:0)>(b.toIntOrNull()?:Int.MAX_VALUE)}){
            GuardianActivity.note(GuardianActivity.Signal.CORRECT)
        }
        // A partial score pair during a break must not blank or mix two
        // different scoreboard updates. Keep the last complete pair by identity.
        val checked=if((next.state=="in" || next.state=="delayed" || next.state=="post") &&
            (next.first.score.isBlank() || next.second.score.isBlank()) &&
            (old.state=="in" || old.state=="delayed" || old.state=="unconfirmed") &&
            old.first.score.isNotBlank() && old.second.score.isNotBlank() && same(old,next))
            next.copy(first=next.first.copy(score=old.first.score),second=next.second.copy(score=old.second.score))
        else next
        return GameFinish.record(checked,old)
    }
    fun url(league:String,day:String):String?{
        val date=day.take(4)+"-"+day.substring(4,6)+"-"+day.takeLast(2)
        return when(league){
            "MLB"->"https://statsapi.mlb.com/api/v1/schedule?sportId=1&date=$date&hydrate=linescore,team"
            "NHL"->"https://api-web.nhle.com/v1/score/$date"
            else->null
        }
    }
    private fun JSONArray.rows()=List(length()){getJSONObject(it)}
    private fun JSONObject.score()=optInt("score",-1).takeIf{it>=0}?.toString().orEmpty()
    fun official(league:String,body:String,now:Long):List<Match>{
        val root=JSONObject(body)
        val hockey=league=="NHL"
        val games=if(hockey)root.getJSONArray("games").rows() else root.getJSONArray("dates").rows().flatMap{it.getJSONArray("games").rows()}
        return games.mapNotNull{g->
            val start=GameCalendar.instant(g.optString(if(hockey)"startTimeUTC" else "gameDate"))?:return@mapNotNull null
            val id=g.optString(if(hockey)"id" else "gamePk")
            if(id.isBlank())return@mapNotNull null
            fun side(which:String):Side{
                val o=if(hockey)g.getJSONObject(which+"Team") else g.getJSONObject("teams").getJSONObject(which)
                val t=o.optJSONObject("team")?:o
                val name=if(hockey)listOf("placeName","name").mapNotNull{t.optJSONObject(it)?.optString("default")}.joinToString(" ") else t.optString("name")
                return Side(name.trim(),t.optString(if(hockey)"abbrev" else "abbreviation").ifBlank{name.trim()},score=o.score())
            }
            val status=g.optJSONObject("status")
            val detail=status?.optString("detailedState")?:g.optString("gameScheduleState")
            val phase=state(when(g.optString("gameState").ifBlank{status?.optString("abstractGameState").orEmpty()}){
                "LIVE","CRIT","Live"->"in"
                "FINAL","OFF","Final"->"post"
                "FUT","PRE","Preview"->"pre"
                else->"unconfirmed"
            },when(detail){"PPD"->"postponed";"CNCL"->"cancelled";else->detail})
            val line=g.optJSONObject("linescore")
            val period=if(hockey)g.optJSONObject("periodDescriptor")?.optInt("number")?:0 else line?.optInt("currentInning")?:0
            val verified=when{
                phase=="delayed"->detail.ifBlank{"Delayed"}
                phase!="in"->phase.uppercase()
                hockey && g.optJSONObject("clock")?.optBoolean("inIntermission")==true->"Intermission"
                hockey->listOf(when(g.optJSONObject("periodDescriptor")?.optString("periodType")){
                    "OT"->"Overtime";"SO"->"Shootout";else->if(period>0)"Period $period" else ""
                },g.optJSONObject("clock")?.optString("timeRemaining").orEmpty()).joinToString(" ").trim()
                else->listOfNotNull(line?.optString("inningState"),line?.optString("currentInningOrdinal")).joinToString(" ").trim()
            }
            Match("$league/official/$id",league,start,side("away"),side("home"),phase,verified,emptyList(),verifiedAt=now,period=period,
                end=if(phase=="post")GameCalendar.instant(g.optString("endTimeUTC").ifBlank{g.optString("endDate")})?:0L else 0L)
        }
    }
    fun merge(primary:List<Match>,official:List<Match>):List<Match>{
        if(primary.isEmpty())return official
        return primary.map{g->
            val o=official.singleOrNull{same(g,it)}?:return@map g
            if(o.state=="unconfirmed" || o.verifiedAt<g.verifiedAt-15000)return@map g
            if(o.state!=g.state || o.first.score!=g.first.score || o.second.score!=g.second.score)
                GuardianActivity.note(GuardianActivity.Signal.CONFLICT)
            reconcile(g,o.copy(id=g.id,first=g.first.copy(score=o.first.score),second=g.second.copy(score=o.second.score),
                networks=g.networks,context=g.context?.copy(clock=null,redZone=false,situation=""),detail=o.detail.ifBlank{if(o.state==g.state)g.detail else ""}))
        }
    }
}
