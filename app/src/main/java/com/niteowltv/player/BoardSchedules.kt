package com.niteowltv.player

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.IOException
import okio.buffer
import com.google.gson.stream.JsonReader
import com.google.gson.JsonParser
import java.util.concurrent.TimeUnit

/** Provider week boundaries, including byes, postseason rounds and cross-year weeks. */
internal data class NflWeek(val year:Int,val type:Int,val number:Int,val label:String,val start:Long,val end:Long){
    val section get()=when(type){1->"Preseason";2->"Regular season";else->"Postseason"}
}
internal object NflCalendar{
    fun weeks(doc:JSONObject,year:Int?):List<NflWeek>{
        val league=doc.optJSONArray("leagues").deskObjects().firstOrNull{it.optString("abbreviation")=="NFL"}?:return emptyList()
        val season=league.optJSONObject("season")?.optInt("year")?:return emptyList()
        if(season !in 1900..2200 || year!=null && season!=year)return emptyList()
        return league.optJSONArray("calendar").deskObjects().flatMap{group->
            val type=group.optInt("value")
            if(type !in 1..3)emptyList() else group.optJSONArray("entries").deskObjects().mapNotNull{item->
                val number=item.optInt("value")
                val start=GameCalendar.instant(item.optString("startDate"))?:return@mapNotNull null
                val end=GameCalendar.instant(item.optString("endDate"))?:return@mapNotNull null
                if(number<=0 || end<=start || GameCalendar.format(start,"yyyy").toInt() !in season..season+1)return@mapNotNull null
                NflWeek(season,type,number,item.optString("label").ifBlank{"Week $number"},start,end)
            }
        }.distinctBy{it.type to it.number}.sortedBy{it.start}
    }
    fun applicable(weeks:List<NflWeek>,now:Long)=weeks.lastOrNull{it.start<=now}?:weeks.firstOrNull()
    fun finals(doc:JSONObject,w:NflWeek)=games(doc,w)?.filter{it.state=="post"}
    fun games(doc:JSONObject,w:NflWeek):List<Match>?{
        val events=doc.getJSONArray("events").deskObjects()
        val eligible=events.filter{event->
            val season=event.optJSONObject("season")
            val number=event.optJSONObject("week")?.optInt("number")
            season?.optInt("year")==w.year && season.optInt("type")==w.type && number==w.number
        }
        if(events.isNotEmpty() && eligible.isEmpty())return null
        return Scoreboards.parse("NFL",JSONObject().put("events",org.json.JSONArray(eligible)).toString())
            .distinctBy{it.id}.sortedBy{it.start}
    }
}

/** One bounded schedule cache per ScheduleStore, separate from its live verification cache.
 * Only foreground requests perform work. No coroutine outlives its caller. */
internal class BoardSchedules(private val read:(suspend(String)->String)?=null){
    private data class Entry(val at:Long,val value:Any)
    private val cache=object:LinkedHashMap<String,Entry>(96,.75f,true){
        override fun removeEldestEntry(e:MutableMap.MutableEntry<String,Entry>?)=size>96
    }
    private val retry=java.util.concurrent.ConcurrentHashMap<String,Long>()
    private val locks=Array(64){Mutex()}
    private val gate=Semaphore(3)
    @Volatile private var limited=0L
    private val client by lazy{Feeds.http.newBuilder().callTimeout(15,TimeUnit.SECONDS).build()}
    private suspend fun request(l:String,query:String)=fetch(l,query){JSONObject(it.readText())}
    private suspend fun <T> fetch(l:String,query:String,parse:(java.io.Reader)->T):Pair<T,Long>{
        val path=Scoreboards.feeds.getValue(l)
        val url="https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard"+if(query.isEmpty())"" else "?$query"
        val at=System.currentTimeMillis()
        if(at<limited)throw IOException("Schedule refresh deferred")
        if(read!=null)return parse(read.invoke(url).reader()) to at
        return client.newCall(okhttp3.Request.Builder().url(url).build()).readCancellable{r->
            if(r.code==429 || r.code==503){
                limited=at+(r.header("Retry-After")?.toLongOrNull()?.coerceIn(60,3600)?:120)*1000L
            }
            val b=r.body?:throw IOException()
            if(!r.isSuccessful)throw IOException()
            // A busy baseball month exceeds 7 MB. Bound the decompressed stream
            // without building an entire season of JSON objects in memory.
            val limit=if(query.substringAfter("dates=","").substringBefore('&').length==6)16_000_000L else 6_000_000L
            if(b.contentLength()>limit)throw Oversized()
            val source=object:okio.ForwardingSource(b.source()){
                var remaining=limit
                override fun read(sink:okio.Buffer,byteCount:Long):Long{
                    val n=super.read(sink,minOf(byteCount,remaining+1))
                    if(n>remaining)throw Oversized()
                    if(n>0)remaining-=n
                    return n
                }
            }
            val age=r.header("Age")?.toLongOrNull()?.coerceIn(0,86400)?:0
            source.buffer().inputStream().bufferedReader().use(parse) to (at-age*1000)
        }
    }
    private class Oversized:IOException()
    private fun entry(k:String)=synchronized(cache){cache[k]}
    private fun key(l:String,period:String)="$l/$period"
    @Suppress("UNCHECKED_CAST")
    fun peek(l:String,from:Long,to:Long):List<Match>?{
        val first=ScheduleDates.key(from);val last=ScheduleDates.key(to)
        val period=if(first==last)first else first.take(6)
        val item=entry(key(l,period))?:return null
        if(System.currentTimeMillis()-item.at !in 0..86400000)return null
        return (item.value as? List<Match>)?.filter{ScheduleDates.key(it.start) in first..last}
    }
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T:Any> load(k:String,ttl:Long,get:suspend()->T?):T?=withContext(Dispatchers.IO){
        locks[(k.hashCode() and Int.MAX_VALUE)%locks.size].withLock{
            val now=System.currentTimeMillis()
            val prior=entry(k)
            if(prior!=null && now-prior.at in 0 until ttl)return@withLock prior.value as T
            if(now<(retry[k]?:0L) || now<limited)return@withLock null
            val value=gate.withPermit{
                try{withTimeoutOrNull(20000L){get()}}
                catch(e:CancellationException){throw e}catch(_:Exception){null}
            }
            ensureActive()
            if(value!=null){
                synchronized(cache){cache[k]=Entry(System.currentTimeMillis(),value)}
                retry.remove(k)
            }else{
                retry.entries.removeAll{it.value<=now}
                retry[k]=now+60000
            }
            value
        }
    }
    // ESPN rejects YYYYMMDD-YYYYMMDD on the scoreboard route. Fetch one
    // supported calendar key per request, then slice in the app's Pacific zone.
    private class Page(val games:List<Match>,val capped:Boolean):List<Match> by games
    private fun events(l:String,reader:java.io.Reader):Page{
        val json=JsonReader(reader)
        val rows=ArrayList<Match>()
        var count=-1
        json.beginObject()
        while(json.hasNext())when(json.nextName()){
            "error"->json.nextNull()
            "errors"->{json.beginArray();check(!json.hasNext());json.endArray()}
            "events"->{
                count=0;json.beginArray()
                while(json.hasNext()){
                    val event=JsonParser.parseReader(json)
                    rows+=Scoreboards.parse(l,"""{"events":[$event]}""")
                    count++
                }
                json.endArray()
            }
            else->json.skipValue()
        }
        json.endObject()
        check(count>=0 && (count==0 || rows.isNotEmpty()))
        return Page(rows,count>=500)
    }
    private suspend fun period(l:String,date:String,suffix:String=""):Page?{
        val k=key(l,date+suffix)
        val prior=entry(k)?.value as? Page
        val ttl=if(date==ScheduleDates.key(System.currentTimeMillis()) || prior?.any{it.state=="in"}==true)30000L else 600000L
        return load(k,ttl){
            val (page,stamp)=fetch(l,"dates=$date&limit=500"+Scoreboards.groups(l)+suffix){events(l,it)}
            val now=System.currentTimeMillis()
            val fresh=page.filter{ScheduleDates.key(it.start).startsWith(date)}
            if(fresh.isEmpty() && !prior.isNullOrEmpty())return@load null
            val rows=prior.orEmpty().associateByTo(linkedMapOf()){it.id}
            for(g in fresh)rows[g.id]=ScoreVerification.reconcile(rows[g.id],ScoreVerification.snapshot(g,stamp,now))
            Page(rows.values.sortedBy{it.start},page.capped)
        }
    }
    fun capped(l:String,date:String)=(entry(key(l,date.take(6)))?.value as? Page)?.capped==true
    suspend fun month(l:String,from:Long,to:Long):List<Match>?=withContext(Dispatchers.IO){
        val a=ScheduleDates.key(from);val z=ScheduleDates.key(to)
        if(z<a)return@withContext null
        val days=mutableListOf<String>()
        var cursor=from
        while(ScheduleDates.key(cursor)<=z && days.size<366){
            days+=ScheduleDates.key(cursor);cursor=GameCalendar.shift(cursor,1)
        }
        val matches=linkedMapOf<String,Match>()
        fun add(page:Page?){
            for(g in page.orEmpty())if(ScheduleDates.key(g.start) in a..z)
                matches[g.id]=ScoreVerification.reconcile(matches[g.id],g)
        }
        var failed=false
        for((m,part) in days.groupBy{it.take(6)}){
            val daily=days.size<=2
            val main=if(daily)null else period(l,m)
            add(main)
            if(!daily && main==null){failed=true;continue}
            // In December the default college football month can contain only bowls.
            if(l=="NCAA Football" && !daily && m.endsWith("12")){
                val regular=period(l,m,"&seasontype=2")
                if(regular==null)failed=true else add(regular)
            }
            // A capped month cannot establish absence. Narrow windows use daily
            // scoreboards. Calendar requests the selected day on demand.
            if(daily || main?.capped==true && days.size<=14){
                for(date in part){
                    ensureActive()
                    val page=period(l,date)
                    if(page==null){failed=true;break}
                    add(page)
                }
            }
        }
        if(failed && matches.isEmpty())null else matches.values.sortedBy{it.start}
    }
    // Recover already verified games when a different date range returns an
    // incomplete response. Reuse the original timestamp, including for live rows.
    fun overlapping(first:Long,last:Long,leagues:Set<String>):List<Match>{
        val now=System.currentTimeMillis()
        val start=ScheduleDates.key(first)
        val end=ScheduleDates.key(last)
        val snapshots=synchronized(cache){cache.entries.filter{
            it.key.substringBefore('/') in leagues && now-it.value.at in 0..86400000L
        }.map{it.value.value}}
        val matches=linkedMapOf<String,Match>()
        for(value in snapshots)for(row in (value as? List<*>).orEmpty()){
            if(row !is Match || row.league !in leagues || now-row.verifiedAt !in 0..86400000L ||
                ScheduleDates.key(row.start) !in start..end)continue
            matches[row.id]=ScoreVerification.reconcile(matches[row.id],row)
        }
        return matches.values.map{ScoreVerification.snapshot(it,it.verifiedAt,now)}
    }
    suspend fun calendar(year:Int?):List<NflWeek>?{
        val k="nfl/calendar/"+year
        return load(k,3600000L){
            val query=if(year==null)"" else "dates=$year&seasontype=2&week=1"
            NflCalendar.weeks(request("NFL",query).first,year).takeIf{it.isNotEmpty()}
        }?:entry(k)?.value as? List<NflWeek>
    }
    fun weekKey(w:NflWeek)="nfl/week/"+w.year+"/"+w.type+"/"+w.number
    @Suppress("UNCHECKED_CAST")
    fun savedWeek(w:NflWeek)=entry(weekKey(w))?.value as? List<Match>
    suspend fun week(w:NflWeek):List<Match>?=load(weekKey(w),if(System.currentTimeMillis()>w.end+86400000L)3600000L else 60000L){
        val primary=try{
            val (doc,stamp)=request("NFL","dates="+w.year+"&seasontype="+w.type+"&week="+w.number+"&limit=100")
            NflCalendar.games(doc,w)?.map{ScoreVerification.snapshot(it,stamp,System.currentTimeMillis())}
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
        if(primary!=null && (primary.isNotEmpty() || w.end>=System.currentTimeMillis()))primary else{
            // Date-window fallback still has to match provider season, phase and week.
            val dates=listOf(w.start,w.end).map{ScheduleDates.key(it).take(6)}.distinct()
            val rows=dates.flatMap{date->
                val (doc,stamp)=request("NFL","dates="+date+"&limit=500")
                NflCalendar.games(doc,w).orEmpty().map{ScoreVerification.snapshot(it,stamp,System.currentTimeMillis())}
            }
            rows.distinctBy{it.id}.sortedBy{it.start}.takeIf{it.isNotEmpty()}
        }
    }
}
