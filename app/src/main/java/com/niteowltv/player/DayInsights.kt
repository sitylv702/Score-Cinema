package com.niteowltv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

// The schedule is not a status signal. Wait for the event feed to report kickoff.
internal fun Match.upcoming(@Suppress("UNUSED_PARAMETER") at:Long)=state=="pre" || state=="delayed"
internal const val NO_DATA="Data Unavailable"
internal data class DayLines(val label:String,val provider:String,val spread:String?,val money:String?,val total:String?,val timestamp:Long?,val published:Long?=timestamp)
internal data class DayInsights(val awayPercent:Double?=null,val lines:DayLines?=null,val art:String="",
    val awayColor:Int=0xff2154a0.toInt(),val homeColor:Int=0xffaa273b.toInt(),val checked:Long=0L,
    val play:String="",val score:String="",val id:String="",val pregame:Boolean=false,val headline:String="",
    val awayId:String="",val homeId:String="",val kickoff:Long=0,val period:Int=0,
    val awayRecord:String="",val homeRecord:String="",val pregameLines:DayLines?=null){
    fun belongsTo(g:Match)=id==g.id && id.substringBefore('/')==g.league && g.first.teamId==awayId &&
        g.second.teamId==homeId && g.start==kickoff

    fun forGame(g:Match,now:Long):DayInsights{
        if(!belongsTo(g))return DayInsights()
        // A historical pregame quote survives kickoff and score updates. Only live prices expire.
        val same=period==g.period && play==g.context?.playId.orEmpty() && score==g.first.score+"/"+g.second.score
        return copy(lines=lines?.takeIf{
            if(it.timestamp!=null)GuardianPro.live(g,now) && same && GuardianPro.fresh(checked,now) &&
                GuardianPro.fresh(it.timestamp,now)
            else it.label.startsWith("Pregame") && (it.label!="Pregame" || pregame && checked<kickoff)
        })
    }
    companion object{
        private val linePattern=Regex("""[+-]?\d{1,4}(?:\.\d{1,2})?""")
        private fun lines(m:JSONObject,g:Match,now:Long,same:Boolean,preOnly:Boolean=false):DayLines?{
            val provider=m.optJSONObject("provider")?.optString("name")?.trim()?.takeIf{it.isNotEmpty() && it!="null"}?:return null
            for((key,side) in listOf("away" to g.first,"home" to g.second)){
                val info=m.optJSONObject(key+"TeamOdds")
                val id=info?.optString("teamId").orEmpty().ifBlank{info?.optJSONObject("team")?.optString("id").orEmpty()}
                if(id.isNotBlank() && id!=side.teamId)return null
            }
            val at=GameCalendar.instant(m.optString("lastUpdated").ifBlank{m.optString("updateTime")})
            if(at!=null && at>now)return null
            val live=!preOnly && same && g.state=="in" && m.optBoolean("isLive") && at!=null && at>=g.start && GuardianPro.fresh(at,now)
            // Only explicitly time-stamped in-play quotes or named pregame snapshots.
            // A generic market on an in-progress event is not a live quote.
            for(stage in if(live)listOf("live","close","open") else if(g.state=="pre" && !m.optBoolean("isLive"))listOf("current","close","open") else listOf("close","open")){
                fun number(type:String,side:String,key:String):String?{
                    val entry=m.optJSONObject(type)?.optJSONObject(side)?:return null
                    val team=entry.optString("teamId").ifBlank{entry.optJSONObject("team")?.optString("id").orEmpty()}
                    if(type!="total" && team.isNotEmpty() && team!=(if(side=="away")g.first.teamId else g.second.teamId))return null
                    val raw=entry.optJSONObject(stage)?.optString(key)
                        ?.trim()?.replace('−','-')?:return null
                    val value=if(type=="total")raw.lowercase().removePrefix("o").removePrefix("u") else raw
                    return value.takeIf{linePattern.matches(it)}
                }
                fun pair(type:String,key:String):String?{
                    val left=number(type,"away",key)?:return null
                    val right=number(type,"home",key)?:return null
                    if(type=="pointSpread" && left.toDouble()!=-right.toDouble())return null
                    if(type=="moneyline" && listOf(left,right).any{(it.toIntOrNull()?.let{kotlin.math.abs(it)}?:0)<100})return null
                    fun signed(s:String)=if(s.toDouble()>0 && !s.startsWith("+"))"+$s" else s
                    return g.first.short+" "+signed(left)+"   |   "+g.second.short+" "+signed(right)
                }
                val spread=pair("pointSpread","line")
                val money=pair("moneyline","odds")
                val total=number("total","over","line")?.takeIf{it.toDouble()>0 && it.toDouble()==number("total","under","line")?.toDouble()}
                if(spread==null && money==null && total==null)continue
                val label=when(stage){"current"->"Pregame";"live"->"Live odds";"close"->"Pregame close";else->"Pregame open"}
                return DayLines(label,provider.take(32),spread,money,total?.let{"O/U  $it"},at.takeIf{stage=="live"},at?.takeIf{it<=now && (stage=="live" || stage=="current" && it<g.start)})
            }
            return null
        }
        fun read(g:Match,doc:JSONObject,at:Long):DayInsights?{
            val pre=g.upcoming(at)
            if(!pre && !GuardianPro.live(g,at))return null
            val id=g.id.substringAfterLast('/')
            val header=doc.optJSONObject("header")?:return null
            if(header.optString("id")!=id)return null
            val c=header.optJSONArray("competitions").deskObjects().singleOrNull{it.optString("id")==id}?:return null
            val date=GameCalendar.instant(c.optString("date"))
            if(date!=g.start)return null
            val status=c.optJSONObject("status")
            if(ScoreVerification.phase(status?.optJSONObject("type"))!=g.state)return null
            val sides=c.optJSONArray("competitors").deskObjects()
            fun team(k:String,s:Side)=sides.singleOrNull{it.optString("homeAway")==k && s.teamId.isNotEmpty() &&
                it.optJSONObject("team")?.optString("id")==s.teamId}
            if(g.first.teamId==g.second.teamId)return null
            val away=team("away",g.first)?:return null
            val home=team("home",g.second)?:return null
            val same=away.optString("score")==g.first.score && home.optString("score")==g.second.score &&
                g.first.score.isNotEmpty() && g.second.score.isNotEmpty() && (g.period==0 || status?.optInt("period")==g.period)
            val play=g.context?.playId.orEmpty()
            // A two-way chart would misrepresent an explicit draw outcome.
            val prediction=doc.optJSONObject("predictor")
            fun forecast(key:String,s:Side)=prediction?.optJSONObject(key)?.takeIf{it.optString("id")==s.teamId}
                ?.optDouble("gameProjection")?.takeIf{it in 0.0..100.0}
            val probability=if(pre){
                val a=forecast("awayTeam",g.first)
                val h=forecast("homeTeam",g.second)
                a?.takeIf{h!=null && kotlin.math.abs(it+h-100.0)<.00001 && (!prediction!!.has("tiePercentage") || prediction.optDouble("tiePercentage")==0.0)}
            }else null
            val markets=doc.optJSONArray("pickcenter").deskObjects()+doc.optJSONArray("odds").deskObjects()
            val prices=markets.mapNotNull{lines(it,g,at,same)}.maxWithOrNull(
                compareBy<DayLines>{when(it.label){"Live odds"->4;"Pregame"->3;"Pregame close"->2;else->1}}
                    .thenBy{it.published?:0L}.thenBy{listOfNotNull(it.spread,it.money,it.total).size})
            fun record(side:JSONObject)=side.optJSONArray("record").deskObjects()
                .plus(side.optJSONArray("records").deskObjects())
                .firstOrNull{it.optString("type")=="total"}?.optString("summary")?.takeIf{it.matches(Regex("[0-9]+(-[0-9]+){1,2}"))}.orEmpty()
            val article=doc.optJSONObject("article")?.takeIf{it.optString("gameId")==id}
            val photo=article?.optJSONArray("images").deskObjects().map{it.optString("url")}
                .firstOrNull{it.startsWith("https://a.espncdn.com/")}.orEmpty()
            fun color(t:JSONObject,default:Int,key:String="color")=t.optJSONObject("team")?.optString(key)
                ?.takeIf{it.matches(Regex("[a-fA-F0-9]{6}"))}?.toIntOrNull(16)?.or(0xff000000.toInt())?:default
            val left=color(away,0xff2154a0.toInt())
            val right=color(home,0xffaa273b.toInt())
            fun contrast(x:Int,y:Int)=listOf(0,8,16).sumOf{kotlin.math.abs(((x shr it) and 255)-((y shr it) and 255))}
            val alternate=color(home,right,"alternateColor")
            val distinct=if(contrast(left,right)<140 && contrast(left,alternate)>contrast(left,right))alternate else right
            return DayInsights(probability,prices,photo,left,distinct,at,
                play,g.first.score+"/"+g.second.score,g.id,pre,article?.optString("headline").orEmpty().take(180),
                g.first.teamId,g.second.teamId,g.start,g.period,record(away),record(home),if(prices?.label=="Live odds")markets.mapNotNull{lines(it,g,at,same,true)}.maxByOrNull{if(it.label=="Pregame close")1 else 0} else null)
        }
    }
}

internal open class DayData(private val a:PlayerActivity){
    // Only a verified pre-kickoff predictor may populate this small, device-local cache.
    // IDs, team order and start time protect against reschedules or a reversed home/away feed.
    private val forecasts by lazy{a.getSharedPreferences("day-pregame-v1",0)}
    private val odds by lazy{a.getSharedPreferences("day-pregame-markets-v1",0)}
    fun forecast(g:Match,details:DayInsights?,at:Long):DayInsights?{
        val key=DayPregame.key(g)?:return null
        if(at>g.start+48*3600000L)return null
        val valid=details?.takeIf{it.belongsTo(g) && it.checked in 1..at}
        val known=odds.getString(key,null)
        val (record,markets)=DayPregame.resolve(g,at,known,valid)
        if(record!=null && record!=known){
            val writer=odds.edit()
            if(known==null && odds.all.size>=128)
                odds.all.keys.sortedBy{it.substringAfterLast('|').toLongOrNull()?:0}.take(16).forEach{writer.remove(it)}
            writer.putString(key,record).apply()
        }
        val result=prediction(g,valid,at,key)
        if(markets==null)return result?.copy(lines=null,pregameLines=null)
        return (result?:DayInsights(id=g.id,awayId=g.first.teamId,homeId=g.second.teamId,
            kickoff=g.start,pregame=g.upcoming(at),checked=at)).copy(lines=null,pregameLines=markets)
    }
    private fun prediction(g:Match,details:DayInsights?,at:Long,key:String):DayInsights?{
        if(details?.pregame==true && details.awayPercent!=null && details.checked in 1 until g.start &&
            details.checked<=at && details.awayPercent in 0.0..100.0){
            val value=details.checked.toString()+"|"+details.awayPercent
            if((forecasts.getString(key,null)?.substringBefore('|')?.toLongOrNull()?:0L)<details.checked){
                val writer=forecasts.edit()
                if(forecasts.all.size>=128)forecasts.all.keys.sortedBy{it.substringAfterLast('|').toLongOrNull()?:0}.take(16).forEach{writer.remove(it)}
                writer.putString(key,value).apply()
            }
            return details
        }
        val entry=forecasts.getString(key,null)?:return details
        val stamp=entry.substringBefore('|').toLongOrNull()?:return details
        val percent=entry.substringAfter('|').toDoubleOrNull()?.takeIf{it in 0.0..100.0}?:return details
        if(stamp>at || stamp>=g.start || at>g.start+48*3600000L)return details
        return (details?.takeIf{it.id==g.id}?:DayInsights(id=g.id,awayId=g.first.teamId,homeId=g.second.teamId,
            kickoff=g.start,pregame=g.upcoming(at),checked=stamp)).copy(awayPercent=percent)
    }
    private val cache=linkedMapOf<String,Pair<Long,DayInsights?>>()
    private val images by lazy{Feeds.http.newBuilder().cache(SharedArt.cache(a)).followRedirects(false)
        .callTimeout(6,TimeUnit.SECONDS).build()}
    open suspend fun insights(g:Match):DayInsights?{
        val id=g.id.substringAfterLast('/')
        if(g.league !in Scoreboards.feeds || !id.matches(Regex("[0-9]{1,15}")))return null
        val at=System.currentTimeMillis()
        val key=listOf(g.id,g.first.teamId,g.second.teamId,g.start,g.state,g.period,g.first.score,g.second.score,g.context?.playId).joinToString("/")
        cache[key]?.takeIf{at-it.first in 0..14999}?.let{return it.second}
        val doc=SportsDesk.get(g.league,"summary?event=$id",15000)
        val result=doc?.let{withContext(Dispatchers.Default){DayInsights.read(g,it,at)}}
        if(cache.size>=12)cache.remove(cache.keys.first())
        cache[key]=at to result
        return result
    }
    open suspend fun art(url:String):Bitmap?{
        if(!url.startsWith("https://a.espncdn.com/"))return null
        return images.newCall(okhttp3.Request.Builder().url(url).build()).readCancellable{r->
            val body=r.body?:return@readCancellable null
            if(!r.isSuccessful || body.source().request(3_000_001))return@readCancellable null
            val bytes=body.bytes()
            val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)
            if(opt.outWidth !in 120..8192 || opt.outHeight !in 60..8192)return@readCancellable null
            opt.inJustDecodeBounds=false;opt.inSampleSize=1
            while(maxOf(opt.outHeight,opt.outWidth)/opt.inSampleSize>1920)opt.inSampleSize*=2
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opt)
        }
    }
}
