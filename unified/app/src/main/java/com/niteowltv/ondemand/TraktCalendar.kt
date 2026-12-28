package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadLocalRandom

internal data class TraktCalendarSession(val generation:Long,val account:String,val name:String,val connected:Boolean)

internal fun traktCalendarRetry(error:Exception,attempts:Int):Long{
    val status=error as? ApiStatus
    if(status?.status in listOf(401,403))return 5*60_000L
    val base=if(status?.status==429)60_000L else 30_000L
    val delay=minOf(15*60_000L,base*(1L shl (attempts-1).coerceIn(0,5)))
    val jittered=minOf(15*60_000L,delay+ThreadLocalRandom.current().nextLong(delay/5+1))
    return maxOf(jittered,status?.retryAfterMs?:0L)
}

/** Personal records use Store's encrypted, profile-scoped trakt-data namespace. */
internal class TraktCalendar(
    private val e:Engine,
    private val session:()->TraktCalendarSession,
    private val request:(TraktCalendarSession,String)->Pair<Any,Map<String,String>>,
    private val publish:(TraktCalendarSession,()->Unit)->Unit,
    private val toRow:(JSONObject)->JSONObject
){
    private val flights=ConcurrentHashMap<String,FutureTask<JSONObject>>()
    private val watchedFlights=ConcurrentHashMap<TraktCalendarSession,FutureTask<JSONObject>>()
    private val zone=ZoneId.of("America/Los_Angeles")
    private val freshness=15*60*1000L
    private val prefix="personal-calendar:v1:"
    private val watchedKey="personal-calendar-watched:v1"
    private val retryKey="personal-calendar-retry:v1"
    private data class Window(val day:LocalDate,val days:Int){val key get()=day.toString()+":"+days}
    private fun window(a:JSONObject):Window {
        val day=a.optString("day",LocalDate.now(zone).toString())
        require(day.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))){"Choose a valid calendar date."}
        val parsed=runCatching{LocalDate.parse(day)}.getOrNull()
        val days=a.optInt("days",7)
        require(parsed!=null&&days in 1..31){"Choose a calendar window of 1 to 31 days."}
        return Window(parsed,days)
    }
    private fun bucket(s:TraktCalendarSession)="trakt-data:"+s.account
    private fun stored(s:TraktCalendarSession,key:String):JSONObject? =
        e.db.read(bucket(s),key)?.let{runCatching{JSONObject(it.second)}.getOrNull()}
    private fun isFresh(saved:Long,now:Long)=saved>0&&now>=saved&&now-saved<freshness
    private fun flightKey(s:TraktCalendarSession,w:Window)=s.generation.toString()+"|"+s.account+"|"+w.key
    private fun cancelled(){if(Thread.currentThread().isInterrupted)throw CancellationException("Calendar request canceled.")}
    private fun current(s:TraktCalendarSession){cancelled();if(session()!=s)throw CancellationException("Trakt account changed.")}
    private fun safeAdd(now:Long,delay:Long)=if(delay>Long.MAX_VALUE-now)Long.MAX_VALUE else now+delay.coerceAtLeast(0)

    fun read(a:JSONObject):JSONObject=read(window(a))
    private fun read(w:Window):JSONObject{
        val s=session();val now=System.currentTimeMillis()
        val identified=s.connected&&s.account.isNotBlank()
        val previous=if(identified)stored(s,prefix+w.key)else null
        val watched=if(identified)watchedSnapshot(s)else null
        val retry=if(identified)stored(s,retryKey)else null
        val saved=previous?.optLong("savedAt")?:0L
        val fresh=isFresh(saved,now)
        val rows=previous?.optJSONArray("items")?:JSONArray()
        val result=obj("connected" to s.connected,"account" to s.account,"accountName" to s.name,
            "day" to w.day.toString(),"days" to w.days,"timeZone" to zone.id,
            "items" to decorate(rows,watched),"savedAt" to saved,"fresh" to fresh,"stale" to (saved>0&&!fresh),
            "refreshing" to flights.containsKey(flightKey(s,w)),"retryAt" to (retry?.optLong("until")?:0L),
            "watchedSavedAt" to (watched?.optLong("savedAt")?:0L),"watchedComplete" to (watched?.optBoolean("complete")==true),
            "watchedStale" to !isFresh(watched?.optLong("savedAt")?:0L,now))
        if(retry!=null&&retry.optLong("until")>now)result.put("message",retry.optString("message"))
        else if(saved>0&&!fresh)result.put("message","Saved calendar entries are shown while the calendar updates.")
        if(!s.connected)result.put("message","Connect your Trakt account to see your calendar.")
        else if(!identified)result.put("message","Trakt account details are still loading.")
        // A disconnect or account change during disk reads must never expose the prior account.
        if(session()!=s)return empty(w,session())
        return result
    }
    private fun empty(w:Window,s:TraktCalendarSession)=obj("connected" to s.connected,"account" to s.account,
        "accountName" to s.name,"day" to w.day.toString(),"days" to w.days,"timeZone" to zone.id,
        "items" to JSONArray(),"savedAt" to 0,"fresh" to false,"stale" to false,"refreshing" to false,
        "retryAt" to 0,"watchedSavedAt" to 0,"watchedComplete" to false,"watchedStale" to true)

    fun refresh(a:JSONObject):JSONObject{
        val w=window(a);val s=session();val prior=read(w);val now=System.currentTimeMillis()
        if(!s.connected||s.account.isBlank()||prior.optLong("retryAt")>now||(!a.optBoolean("force")&&prior.optBoolean("fresh")))return prior
        if(e.playing)return prior.put("message","Calendar refresh paused during playback.")
        val key=flightKey(s,w)
        val mine=FutureTask{load(s,w,a.optBoolean("force"))}
        val work=flights.putIfAbsent(key,mine)?:mine
        try{
            if(work===mine)mine.run()
            val result=try{work.get()}catch(ex:ExecutionException){throw (ex.cause?:ex)}
            return if(session()==s)JSONObject(result.toString()).put("refreshing",false)else read(w)
        }finally{if(work===mine)flights.remove(key,mine)}
    }
    private fun load(s:TraktCalendarSession,w:Window,force:Boolean):JSONObject{
        try{
            current(s)
            // A Pacific date spans two UTC dates, including either DST transition.
            val path="/calendars/my/shows/"+w.day+"/"+(w.days+1)+"?extended=full"
            val raw=request(s,path).first as? JSONArray?:error("Invalid calendar response.")
            current(s)
            val rows=events(raw,w)
            val data=obj("savedAt" to System.currentTimeMillis(),"items" to rows)
            publish(s){
                e.db.write(bucket(s),prefix+w.key,data.toString())
                e.db.keys(bucket(s)).filter{it.startsWith(prefix)&&it!=prefix+w.key}.drop(23).forEach{e.db.del(bucket(s),it)}
            }
            // Publish the schedule first; a failed progress pull cannot discard real episodes.
            try{watched(s,force);publish(s){e.db.del(bucket(s),retryKey)}}catch(ex:Exception){
                current(s)
                failure(s,ex,"Calendar updated. Watched status could not refresh.")
            }
            current(s)
            return read(w)
        }catch(ex:Exception){
            if(ex is CancellationException||ex is InterruptedException||Thread.currentThread().isInterrupted)throw ex
            if(session()!=s)return read(w)
            failure(s,ex)
            return read(w)
        }
    }
    private fun failure(s:TraktCalendarSession,error:Exception,prefixMessage:String=""){
        val previous=stored(s,retryKey)
        val attempts=((previous?.optInt("attempts")?:0)+1).coerceIn(1,6)
        val status=error as? ApiStatus
        val delay=traktCalendarRetry(error,attempts)
        val message=when{
            status?.status==429->"Trakt asked us to wait before refreshing again."
            status?.status==401->"Reconnect Trakt to refresh your calendar."
            status?.status==403->"Trakt has not granted access to this calendar. Check your account or app permissions."
            prefixMessage.isNotEmpty()->prefixMessage
            else->"Trakt calendar is temporarily unavailable. Saved entries are still shown."
        }
        val retry=obj("until" to safeAdd(System.currentTimeMillis(),delay),"attempts" to attempts,"message" to message)
        publish(s){e.db.write(bucket(s),retryKey,retry.toString())}
    }
    private fun events(raw:JSONArray,w:Window):JSONArray{
        val first=w.day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end=w.day.plusDays(w.days.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        val unique=linkedMapOf<String,JSONObject>()
        for(i in 0 until raw.length()){
            val value=raw.optJSONObject(i)?:error("Invalid calendar entry.")
            val show=value.optJSONObject("show")?:error("Missing calendar show.")
            val episode=value.optJSONObject("episode")?:error("Missing calendar episode.")
            val at=runCatching{Instant.parse(value.getString("first_aired")).toEpochMilli()}.getOrNull()
                ?:error("Invalid calendar air time.")
            val showId=showRef(show)
            require(showId.isNotEmpty()&&show.optString("title").isNotBlank()){"Invalid calendar show identity."}
            val season=episode.optInt("season",-1);val number=episode.optInt("number",-1)
            require(season>=0&&number>=0){"Invalid calendar episode number."}
            if(at<first||at>=end)continue
            val item=toRow(show).put("episodeSeason",season).put("episodeNumber",number)
                .put("episodeLabel","S"+season+" · E"+number+"  "+episode.optString("title"))
                .put("episodeTraktIds",episode.optJSONObject("ids")?:JSONObject())
            val id="trakt-calendar:"+showId+":"+season+":"+number
            val kinds=linkedSetOf("Episode")
            when(episode.optString("episode_type")){
                "series_premiere"->{kinds.add("Series premiere");kinds.add("Season premiere")}
                "season_premiere"->kinds.add("Season premiere")
                "series_finale"->{kinds.add("Series finale");kinds.add("Season finale")}
                "season_finale"->kinds.add("Season finale")
            }
            if(number==1&&season>0){kinds.add("Season premiere");if(season==1)kinds.add("Series premiere")}
            unique.putIfAbsent(id,obj("eventId" to id,"item" to item,"day" to Instant.ofEpochMilli(at).atZone(zone).toLocalDate().toString(),
                "at" to at,"season" to season,"number" to number,"title" to episode.optString("title"),
                "summary" to episode.optString("overview"),"channel" to show.optString("network"),
                "kinds" to JSONArray(kinds.toList()),"source" to "Trakt · personal calendar","watchKey" to (showId+":"+season+":"+number)))
        }
        return JSONArray(unique.values.sortedWith(compareBy<JSONObject>{it.optLong("at")}.thenBy{it.getString("eventId")}))
    }
    private fun showRef(show:JSONObject):String{
        val ids=show.optJSONObject("ids")?:return ""
        val trakt=ids.optLong("trakt")
        if(trakt>0)return "trakt:"+trakt
        return ids.optString("imdb").takeIf{it.matches(Regex("tt[0-9]+"))}?.let{"imdb:"+it}.orEmpty()
    }
    private fun watchedSnapshot(s:TraktCalendarSession):JSONObject?{
        stored(s,watchedKey)?.takeIf{it.optBoolean("complete")&&it.optJSONArray("keys")!=null}?.let{return it}
        // Older full syncs can prove a watched episode, but never prove an absent one unwatched.
        val legacy=e.db.read(bucket(s),"Watched shows")?:return null
        val rows=runCatching{JSONArray(legacy.second)}.getOrNull()?:return null
        val keys=linkedSetOf<String>()
        for(row in arrayObjects(rows)){
            val show=obj("ids" to (row.optJSONObject("traktIds")?:JSONObject()))
            val ref=showRef(show);if(ref.isEmpty())continue
            for(season in arrayObjects(row.optJSONArray("seasons")))for(episode in arrayObjects(season.optJSONArray("episodes"))){
                val sn=season.optInt("number",-1);val en=episode.optInt("number",-1)
                if(sn>=0&&en>=0&&episode.optInt("plays",1)>0)keys.add(ref+":"+sn+":"+en)
            }
        }
        return obj("savedAt" to legacy.first,"complete" to false,"keys" to JSONArray(keys.toList()))
    }
    private fun decorate(rows:JSONArray,watched:JSONObject?):JSONArray{
        val known=watched?.optJSONArray("keys")?.let{a->(0 until a.length()).map{a.optString(it)}.toSet()}?:emptySet()
        val complete=watched?.optBoolean("complete")==true
        return JSONArray(arrayObjects(rows).map{row->JSONObject(row.toString()).apply{
            put("watchedState",if(row.optString("watchKey") in known)"watched" else if(complete)"unwatched" else "unknown")
            remove("watchKey")
        }})
    }
    private fun watched(s:TraktCalendarSession,force:Boolean):JSONObject{
        val cached=stored(s,watchedKey)
        if(!force&&cached?.optBoolean("complete")==true&&isFresh(cached.optLong("savedAt"),System.currentTimeMillis()))return cached
        val mine=FutureTask{loadWatched(s)}
        val work=watchedFlights.putIfAbsent(s,mine)?:mine
        try{
            if(work===mine)mine.run()
            return try{work.get()}catch(ex:ExecutionException){throw (ex.cause?:ex)}
        }finally{if(work===mine)watchedFlights.remove(s,mine)}
    }
    private fun loadWatched(s:TraktCalendarSession):JSONObject{
        val keys=linkedSetOf<String>();val seenPages=hashSetOf<String>()
        var page=1;var maximum:Int?=null;var headerMode:Boolean?=null
        do{
            require(page<=100){"Watched pagination exceeded the safe limit."}
            current(s)
            val response=request(s,"/sync/watched/shows?extended=progress&limit=100&page="+page)
            current(s)
            val raw=response.first as? JSONArray?:error("Invalid watched response.")
            val header=response.second["x-pagination-page-count"]
            require(headerMode==null||headerMode==(header!=null)){"Watched pagination headers changed."}
            headerMode=header!=null
            if(header!=null){
                val reported=header.toIntOrNull()?:error("Invalid watched pagination.")
                require(reported>=0&&(reported!=0||(page==1&&raw.length()==0))){"Invalid empty watched pagination."}
                val total=reported.coerceAtLeast(1)
                require(total in 1..100&&(maximum==null||maximum==total)){"Incomplete watched pagination."}
                maximum=total
            }
            response.second["x-pagination-page"]?.let{require(it.toIntOrNull()==page){"Unexpected watched page."}}
            require(raw.length()>0||maximum==null||page==maximum){"Incomplete watched page."}
            val identity=mutableListOf<String>()
            for(i in 0 until raw.length()){
                val row=raw.optJSONObject(i)?:error("Invalid watched row.")
                val ref=showRef(row.optJSONObject("show")?:error("Missing watched show."))
                require(ref.isNotEmpty()){"Invalid watched show identity."}
                // extended=progress is necessary for episode details in the current API.
                val seasons=row.optJSONArray("seasons")?:error("Watched episode progress is missing.")
                identity.add(ref)
                for(si in 0 until seasons.length()){
                    val season=seasons.getJSONObject(si);val sn=season.optInt("number",-1)
                    val episodes=season.optJSONArray("episodes")?:error("Watched episodes are missing.")
                    require(sn>=0)
                    identity.add(ref+":"+sn)
                    for(ei in 0 until episodes.length()){
                        val episode=episodes.getJSONObject(ei);val en=episode.optInt("number",-1)
                        require(en>=0)
                        val key=ref+":"+sn+":"+en
                        identity.add(key+":"+episode.optInt("plays",1))
                        if(episode.optInt("plays",1)>0)keys.add(key)
                    }
                }
            }
            if(raw.length()>0)require(seenPages.add(identity.sorted().joinToString("|"))){"Watched pagination repeated a page."}
            // Without headers, only an empty terminal page proves we saw the whole set.
            if((maximum!=null&&page==maximum)||(maximum==null&&raw.length()==0))break
            page++
        }while(true)
        val data=obj("savedAt" to System.currentTimeMillis(),"complete" to true,"pages" to page,"keys" to JSONArray(keys.toList()))
        publish(s){e.db.write(bucket(s),watchedKey,data.toString())}
        return data
    }
}
