package com.niteowltv.player

import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal data class Side(val name:String,val short:String,val logo:String="",val score:String="",val aliases:List<String> = emptyList(),val teamId:String="",val record:String="")
internal data class Match(val id:String,val league:String,val start:Long,val first:Side,val second:Side,
    val state:String,val detail:String,val networks:List<String>,val listing:Station?=null,val end:Long=0,val eventTitle:String="",val dateOnly:Boolean=false,val verifiedAt:Long=0,val period:Int=0,val context:GameContext?=null) {
    val highlightLeague by lazy(LazyThreadSafetyMode.PUBLICATION){HighlightCoverage.family(league)}
    @Volatile private var participants:GameBroadcasts.Teams?=null
    fun teams():GameBroadcasts.Teams = participants ?: GameBroadcasts.Teams(this).also{participants=it}
}
internal object GameCalendar {
    val zone=TimeZone.getTimeZone("America/Los_Angeles")
    // Schedule rows share a small set of patterns. Each worker owns its mutable formatters.
    private val formats=object:ThreadLocal<LinkedHashMap<String,SimpleDateFormat>>(){
        override fun initialValue()=linkedMapOf<String,SimpleDateFormat>()
    }
    fun format(ms:Long,pattern:String):String{
        val cache=formats.get()!!
        val formatter=cache[pattern]?:SimpleDateFormat(pattern,Locale.US).apply{
            timeZone=zone
            if(cache.size>=24)cache.remove(cache.keys.first())
            cache[pattern]=this
        }
        return formatter.format(Date(ms))
    }
    fun shift(ms:Long,days:Int):Long=Calendar.getInstance(zone).run{timeInMillis=ms;set(Calendar.HOUR_OF_DAY,12);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);add(Calendar.DAY_OF_MONTH,days);timeInMillis}
    private val timestamps=object:ThreadLocal<List<SimpleDateFormat>>(){
        override fun initialValue()=listOf("yyyy-MM-dd'T'HH:mm:ss.SSSXXX","yyyy-MM-dd'T'HH:mm:ssXXX","yyyy-MM-dd'T'HH:mmXXX")
            .map{SimpleDateFormat(it,Locale.US).apply{isLenient=false}}
    }
    fun instant(raw:String):Long? {
        val position=java.text.ParsePosition(0)
        val formats=timestamps.get()!!
        // ESPN normally omits seconds or milliseconds. Unusual timestamps keep the
        // original ordered fallback and the same strict calendar and time zone rules.
        val preferred=when{
            raw.length==17 && raw[16]=='Z' && raw[10]=='T' -> 2
            raw.length==20 && raw[19]=='Z' && raw[10]=='T' && raw[16]==':' -> 1
            else -> -1
        }
        if(preferred>=0)formats[preferred].parse(raw,position)?.let{return it.time}
        for(formatter in formats){
            position.index=0;position.errorIndex=-1
            formatter.parse(raw,position)?.let{return it.time}
        }
        return null
    }
}
private fun JSONArray?.objects()=(0 until (this?.length()?:0)).mapNotNull{this?.optJSONObject(it)}
internal object Scoreboards {
    val feeds=linkedMapOf("NFL" to "football/nfl","NBA" to "basketball/nba","MLB" to "baseball/mlb","NHL" to "hockey/nhl",
        "NCAA Football" to "football/college-football","NCAA Men" to "basketball/mens-college-basketball","NCAA Women" to "basketball/womens-college-basketball",
        "Premier League" to "soccer/eng.1","MLS" to "soccer/usa.1","Champions League" to "soccer/uefa.champions","UFC" to "mma/ufc","WNBA" to "basketball/wnba",
        "UFL" to "football/ufl",
        "CFL" to "football/cfl",
        "EuroLeague" to "basketball/euroleague",
        "FIBA World Cup" to "basketball/fiba",
        "NCAA Baseball" to "baseball/college-baseball",
        "World Baseball Classic" to "baseball/world-baseball-classic",
        "NCAA Hockey" to "hockey/mens-college-hockey",
        "Europa League" to "soccer/uefa.europa",
        "La Liga" to "soccer/esp.1",
        "Bundesliga" to "soccer/ger.1",
        "Serie A" to "soccer/ita.1",
        "Ligue 1" to "soccer/fra.1",
        "Liga MX" to "soccer/mex.1",
        "FIFA World Cup" to "soccer/fifa.world",
        "International Friendlies" to "soccer/fifa.friendly",
        "NWSL" to "soccer/usa.nwsl",
        "F1" to "racing/f1",
        "NASCAR Cup" to "racing/nascar-premier",
        "IndyCar" to "racing/irl",
        "ATP" to "tennis/atp",
        "WTA" to "tennis/wta",
        "PGA Tour" to "golf/pga",
        "LPGA" to "golf/lpga",
        "NCAA Softball" to "baseball/college-softball",
        "NCAA Volleyball" to "volleyball/womens-college-volleyball",
        "NCAA Lacrosse" to "lacrosse/mens-college-lacrosse",
        "Six Nations" to "rugby/180659",
        "IPL" to "cricket/8048",
        "NCAA Women’s Hockey" to "hockey/womens-college-hockey")
    private val combatLeagues=setOf("PFL","RIZIN","BKFC","UFC","Boxing","ONE","ONE Championship","MMA","GLORY","Bellator")
    private val combatNames=Regex("(?i)boxing|matchroom|queensberry|golden boy|top rank|world boxing|one championship|combat calendar")
    fun sport(league:String):String=when {
        league=="NCAA Softball"->"Softball"
        league in combatLeagues->"Combat sports"
        league=="MotoGP"->"Motorsports"
        league=="WWE" || league=="AEW"->"Wrestling"
        combatNames.containsMatchIn(league)->"Combat sports"
        else->(feeds[league]?.substringBefore('/')?:league).let{if(it=="racing")"Motorsports" else it.replaceFirstChar(Char::uppercase)}
    }
    fun groups(league:String)=when(league){
        "NCAA Men","NCAA Women"->"&groups=50"
        "NCAA Football"->"&groups=80"
        else->""
    }
    fun parse(league:String,body:String,highlightEvidence:Boolean=false):List<Match>{
        val result=mutableListOf<Match>()
        val document=JSONObject(body)
        check(document.isNull("error") && (document.optJSONArray("errors")?.length()?:0)==0)
        for(event in document.getJSONArray("events").objects()){
            val sport=sport(league)
            val comps=event.optJSONArray("competitions").objects()
            if(sport in setOf("Golf","Tennis","Motorsports")){
                val title=event.optString("name")
                val date=GameCalendar.instant(event.optString("date"))?:continue
                val end=GameCalendar.instant(event.optString("endDate"))?:0
                val race=comps.lastOrNull{it.optJSONObject("type")?.optString("abbreviation").equals("Race",true)}?:comps.singleOrNull().takeIf{sport=="Motorsports"}
                val dateOnly=sport!="Motorsports" || race==null
                fun calendarDate(raw:String,fallback:Long):Long {
                    if(!highlightEvidence || !dateOnly || raw.isBlank())return fallback
                    return runCatching{java.time.LocalDate.parse(raw.take(10)).atTime(12,0)
                        .atZone(java.time.ZoneId.of("America/Los_Angeles")).toInstant().toEpochMilli()}.getOrDefault(fallback)
                }
                val begin=race?.let{GameCalendar.instant(it.optString("date"))}?:calendarDate(event.optString("date"),date)
                val finish=calendarDate(event.optString("endDate"),end)
                val venue=(race?:comps.firstOrNull())?.optJSONObject("venue")?.optString("fullName").orEmpty()
                val eventLabel=if(highlightEvidence && venue.isNotBlank())title+" · "+venue else title
                val state=(race?.optJSONObject("status")?:event.optJSONObject("status"))?.let{it.optJSONObject("type")?:it}
                if(title.isNotBlank())result+=Match(league+"/"+event.optString("id"),league,begin,Side(title,title),Side("",""),
                    ScoreVerification.phase(state),ScoreVerification.detail(state),emptyList(),end=finish,eventTitle=eventLabel,dateOnly=dateOnly)
                continue
            }
            for(c in comps){
                val teams=c.optJSONArray("competitors").objects().sortedBy{if(it.optString("homeAway")=="away")0 else 1}
                if(teams.size!=2)continue
                fun side(i:Int):Side? {
                    val item=teams[i];val t=item.optJSONObject("team")?:item.optJSONObject("athlete")?:return null
                    val name=t.optString("displayName").ifBlank{t.optString("fullName")}
                    if(name.isBlank())return null
                    return Side(name,t.optString("abbreviation").ifBlank{t.optString("shortName").ifBlank{name}},t.optString("logo").ifBlank{t.optJSONObject("headshot")?.optString("href").orEmpty()},when(val value=item.opt("score")){
                        is JSONObject -> value.optString("displayValue")
                        is Number,is String -> value.toString()
                        else -> ""
                    }.takeIf{it.toIntOrNull()!=null}.orEmpty(),
                        listOf("nickname","name","shortDisplayName","fullName").map{t.optString(it)}.filter{it.isNotBlank()},
                        t.optString("id").ifBlank{item.optString("id")}.takeIf{it.toLongOrNull()!=null}.orEmpty(),
                        item.optJSONArray("records").objects().firstOrNull{it.optString("type")=="total"}?.optString("summary").orEmpty())
                }
                val a=side(0)?:continue;val b=side(1)?:continue
                val start=GameCalendar.instant(c.optString("date").ifBlank{event.optString("date")})?:continue
                val local=c.optJSONObject("status")
                val parent=event.optJSONObject("status")
                val phase=ScoreVerification.phase(local?.optJSONObject("type")?:local)
                val outer=ScoreVerification.phase(parent?.optJSONObject("type")?:parent)
                val single=comps.size==1
                val useParent=phase=="unconfirmed" && outer!="unconfirmed" || single && when(phase){
                    "pre","in"->outer in listOf("post","cancelled","delayed","postponed","replay") || phase=="pre" && outer=="in"
                    "delayed"->outer in listOf("post","cancelled","postponed","replay")
                    else->false
                }
                val status=if(useParent)parent else local
                val type=status?.optJSONObject("type")?:status
                val verified=if(useParent)outer else phase
                val detail=ScoreVerification.detail(type)
                if(highlightEvidence && Regex("(?i)cancel|postpon|suspend|abandon|no contest").containsMatchIn(type?.toString().orEmpty()))continue
                val period=status?.optInt("period")?:0
                val clock=status?.optString("displayClock").orEmpty()
                val unit=when(sport){"Soccer"->"Half ";"Baseball","Softball"->"Inning ";"Hockey"->"Period ";"Combat sports"->"Round ";else->when(league){"NHL"->"Period ";"MLB"->"Inning ";"UFC"->"Round ";"NCAA Men","Premier League","MLS","Champions League"->"Half ";else->"Q"}}
                val liveDetail=if(verified=="in")listOf(
                    detail.takeUnless{it.equals("In Progress",true)}.orEmpty(),
                    if(period>0 && !Regex("""(?i)\b(\d+(st|nd|rd|th)|q\d+|period|inning|half|halftime|intermission|OT|overtime|extra time|extra innings|shootout|round|top|bottom|end|mid)\b""").containsMatchIn(detail))unit+period else "",
                    clock.takeUnless{it=="0:00" || detail.contains(it)}.orEmpty()
                ).filter{it.isNotBlank()}.joinToString(" · ") else detail
                val names=c.optJSONArray("broadcasts").objects().flatMap{obj->val arr=obj.optJSONArray("names");(0 until (arr?.length()?:0)).map{arr!!.optString(it)}}.filter{it.isNotBlank()}
                val finish=if(verified=="post")GameCalendar.instant(c.optString("endDate").ifBlank{
                    if(single)event.optString("endDate") else ""
                })?:0L else 0L
                val id=c.optString("id").ifBlank{if(single)event.optString("id") else ""}.ifBlank{"$start-${a.name}-${b.name}"}
                result+=Match(league+"/"+id,league,start,a,b,verified,liveDetail,(names+c.optJSONArray("geoBroadcasts").objects().mapNotNull{it.optJSONObject("media")?.optString("shortName")}).distinct(),end=finish,eventTitle=if(highlightEvidence) evidenceTitle(league,sport,document,event,c) else "",period=period,context=GameContext.read(event,c,status))
            }
        }
        val saved=document.optJSONObject("_niteowlFinal")?:return result
        return result.map{g->
            val end=saved.optLong(g.id)
            if(g.state=="post" && end>g.start && (g.end<=g.start || end<g.end))g.copy(end=end) else g
        }
    }
    private fun evidenceTitle(league:String,sport:String,scoreboard:JSONObject,event:JSONObject,competition:JSONObject):String {
        if(sport=="Combat sports"){
            val venue=competition.optJSONObject("venue")?:event.optJSONObject("venue")
            val address=venue?.optJSONObject("address")
            return listOf(event.optString("name"),venue?.optString("fullName"),address?.optString("city"),address?.optString("country"))
                .filterNotNull().filter(String::isNotBlank).distinct().joinToString(" · ")
        }
        if(league=="NFL"){
            val week=event.optJSONObject("week")?.optInt("number")?:scoreboard.optJSONObject("week")?.optInt("number")
            if(week!=null && week>0)return "Week $week"
        }
        return ""
    }
}
private val scheduleClient by lazy { Feeds.http.newBuilder().callTimeout(8,java.util.concurrent.TimeUnit.SECONDS).build() }
private class FeedLimit(val waitMs:Long):java.io.IOException()
private suspend fun readScoreboard(url:String):String = readTimed(url){}
private suspend fun readTimed(url:String,age:(Long)->Unit):String =
    scheduleClient.newCall(okhttp3.Request.Builder().url(url).header("Cache-Control","no-cache").build()).readCancellable{response->
        if(response.code==429 || response.code==503){
            val value=response.header("Retry-After").orEmpty()
            val wait=value.toLongOrNull()?.coerceIn(0,Int.MAX_VALUE.toLong())?.times(1000)
                ?:runCatching{SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z",Locale.US).parse(value)!!.time-System.currentTimeMillis()}.getOrNull()
            throw FeedLimit(maxOf(60000L,wait?:120000L))
        }
        val seconds=(response.header("Age")?.toLongOrNull()?:0L).coerceAtLeast(0)
        if(seconds>45)throw java.io.IOException("Expired scoreboard")
        age(seconds*1000L)
        if(!response.isSuccessful)throw java.io.IOException("Scoreboard HTTP "+response.code)
        response.body?.string()?:throw java.io.IOException("Empty scoreboard")
    }
internal data class Slate(val events:List<Match>,val unavailable:Int,val stale:Boolean,val primaryReady:Boolean=false){
    fun waitingForSports()=!primaryReady && events.none{Scoreboards.sport(it.league)!="Combat sports"}
    fun retaining(previous:Slate,pending:Boolean,now:Long):Slate{
        if(previous.events.isEmpty())return this
        val partial=pending || unavailable>0 || stale
        val present=events.mapTo(HashSet()){it.id}
        val missing=previous.events.filter{(partial || GameFinish.recent(it,now)) && it.id !in present && it.state !in listOf("cancelled","replay")}
        // A late partial (or a second endpoint on a date boundary) cannot
        // resurrect a prior Final or restart its five-minute clock.
        val finals=previous.events.filter{it.state=="post" && it.id in present}.associateBy{it.id}
        val updated=if(finals.isEmpty())events else events.map{g->
            val old=finals[g.id]
            if(old!=null && GameFinish.same(old,g))ScoreVerification.reconcile(old,g) else g
        }
        return if(missing.isEmpty() && updated===events)this else copy(events=updated+missing.map{ScoreVerification.snapshot(it,it.verifiedAt,now)})
    }
}
internal class ScheduleStore(cache:File,private val fetch:suspend (String)->String=::readScoreboard) {
    private val dir=File(cache,"game-days")
    private class Shared {
        val windows=BoardSchedules()
        // Suspend HTTP independently. Cap simultaneous parsing and disk work on small TV boxes.
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val io=Dispatchers.IO.limitedParallelism(3)
        val cacheReads=Array(4){kotlinx.coroutines.sync.Mutex()}
        val gate=Semaphore(2)
        val live=Semaphore(3)
        val cleaning=java.util.concurrent.atomic.AtomicLong()
        val mutexes=java.util.concurrent.ConcurrentHashMap<String,kotlinx.coroutines.sync.Mutex>()
        val snapshots=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,Slate>>()
        val lastCheck=java.util.concurrent.ConcurrentHashMap<String,Long>()
        val locks=Array(48){kotlinx.coroutines.sync.Mutex()}
        val limitedUntil=java.util.concurrent.atomic.AtomicLong()
        val retry=java.util.concurrent.ConcurrentHashMap<String,Long>()
        val secondary=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<Match>>>()
        val accepted=java.util.concurrent.ConcurrentHashMap<String,List<Match>>()
        val parsed=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<Match>>>()
    }
    companion object{
        internal fun parseBkfcResults(body:String,now:Long):List<Match>{
            val rows=org.jsoup.Jsoup.parse(body).select(".events_item")
            require(rows.isNotEmpty()){"BKFC past-results list unavailable"}
            val time=SimpleDateFormat("MMMM d, yyyy h:mm a",Locale.US).apply{
                isLenient=false;timeZone=TimeZone.getTimeZone("America/New_York")
            }
            return rows.mapNotNull{row->
                val result=row.selectFirst("a[data-event-label='See Results']")?:return@mapNotNull null
                val title=result.attr("data-event-context").trim()
                val path=result.attr("href").takeIf{it.startsWith("/events/")}?:return@mapNotNull null
                val a=row.selectFirst("[fs-cmsfilter-field=fighterA]")?.text().orEmpty()
                val b=row.selectFirst("[fs-cmsfilter-field=fighterB]")?.text().orEmpty()
                val start=runCatching{time.parse(row.selectFirst("[data-event-date-est]")?.text().orEmpty())?.time}.getOrNull()?:return@mapNotNull null
                if(title.isBlank() || a.isBlank() || b.isBlank() || a==b || !HighlightFreshness.eligible(start,now))return@mapNotNull null
                Match("BKFC/"+path.substringAfterLast('/'),"BKFC",start,Side(a,a.substringAfterLast(' ')),Side(b,b.substringAfterLast(' ')),
                    "post","Final",emptyList(),eventTitle=title)
            }.distinctBy{it.id}
        }
        private val states=object:LinkedHashMap<File,Shared>(4,.75f,true){override fun removeEldestEntry(e:MutableMap.MutableEntry<File,Shared>?)=size>4}
    }
    private val shared=synchronized(states){states.getOrPut(dir){Shared()}}
    internal val windows get()=shared.windows
    private val parsed get()=shared.parsed
    private val retry get()=shared.retry
    private fun dates(day:Long)=listOf(GameCalendar.format(day,"yyyyMMdd"),GameCalendar.format(GameCalendar.shift(day,1),"yyyyMMdd"))
    private fun onDay(event:Match,key:String):Boolean{
        val first=GameCalendar.format(event.start,"yyyyMMdd")
        return first==key || event.dateOnly && event.end>event.start && key in first..GameCalendar.format(event.end,"yyyyMMdd") ||
            first<key && key==ScheduleDates.key(System.currentTimeMillis()) && GameFinish.overnight(event,System.currentTimeMillis())
    }
    // Serialize only the first disk read for a date. No HTTP or view work under this lock.
    suspend fun initial(day:Long):Slate?{
        recent(day)?.let{return it}
        val key=ScheduleDates.key(day)
        return shared.cacheReads[key.hashCode() and 3].withLock{
            recent(day)?:cached(day)?.also{if(it.events.isNotEmpty())remember(key,it)}
        }
    }
    private fun remember(key:String,slate:Slate){
        val cache=shared.snapshots
        synchronized(cache){
            if(cache.size>=4 && key !in cache.keys)cache.keys.firstOrNull()?.let{cache.remove(it)}
            cache[key]=System.currentTimeMillis() to slate
        }
    }
    // Publish disk-backed schedules before waiting for network refresh.
    suspend fun cached(day:Long):Slate?=withContext(Dispatchers.IO){
        val days=dates(day);val key=days.first()
        val parts=Scoreboards.feeds.flatMap{(league,path)->days.mapNotNull{date->
            val f=File(dir,"${path.replace('/','_')}-$date.json")
            val stamp=f.lastModified()
            if(parsed[f.name]?.first?.let{it!=stamp}==true)shared.accepted.remove(f.name)
            val rows=shared.accepted[f.name]?.takeIf{stamp==0L || parsed[f.name]?.first==stamp}?:if(stamp==0L)null else parsed[f.name]?.takeIf{it.first==stamp}?.second?:
                runCatching{Scoreboards.parse(league,f.readText())}.getOrNull()?.also{parsed[f.name]=stamp to it}
            rows?.map{ScoreVerification.snapshot(it,it.verifiedAt.takeIf{v->v>0}?:stamp,System.currentTimeMillis())}
        }}
        val now=System.currentTimeMillis()
        val carry=if(key==ScheduleDates.key(now))tasks(day,emptySet(),null).filter{it.date<key}.flatMap{task->
            shared.accepted[task.file].orEmpty().filter{GameFinish.overnight(it,now)}.map{ScoreVerification.snapshot(it,it.verifiedAt,now)}
        } else emptyList()
        if(parts.isEmpty() && carry.isEmpty())null else Slate((parts.flatten()+carry).distinctBy{it.id}.filter{onDay(it,key)},0,true)
    }
    private suspend fun bkfcEvidence(now:Long,network:Boolean):Slate{
        dir.mkdirs()
        val name="highlight-bkfc-results.html"
        val file=File(dir,name)
        return shared.locks[(file.hashCode() and Int.MAX_VALUE)%shared.locks.size].withLock{
            val stamp=file.lastModified()
            val prior=if(file.isFile)runCatching{parseBkfcResults(file.readText(),now)}.getOrNull() else null
            if(!network || prior!=null && now-stamp in 0 until 3600000L || now<(retry[name]?:0L))
                return@withLock Slate(prior.orEmpty(),if(prior==null)1 else 0,prior!=null && now-stamp>=3600000L)
            try{
                val body=shared.gate.withPermit{fetch("https://www.bkfc.com/event-past/past")}
                val events=parseBkfcResults(body,now)
                val tmp=File.createTempFile("bkfc-results",".tmp",dir)
                try{tmp.writeText(body);tmp.renameTo(file)}finally{tmp.delete()}
                retry.remove(name)
                Slate(events,0,false)
            }catch(e:CancellationException){throw e}catch(e:Exception){
                retry[name]=now+if(e is FeedLimit)e.waitMs else 300000L
                Slate(prior.orEmpty(),1,prior!=null)
            }
        }
    }
    // Highlights uses a bounded, league-specific schedule lookup even if Game Day was never opened.
    // Read existing per-day schedule caches first. Never interpret a failed request as a successful empty schedule.
    suspend fun highlightEvidence(league:String,now:Long,network:Boolean,daysBack:Int=7):Slate=withContext(Dispatchers.IO){
        dir.mkdirs()
        if(league=="BKFC")return@withContext bkfcEvidence(now,network)
        val paths=when(league){
            "Soccer"->Scoreboards.feeds.filterValues{it.startsWith("soccer/")}
            "Broadcasters"->Scoreboards.feeds.filterKeys{it in setOf("NFL","NBA","NHL","MLB","NCAA Football","NCAA Men","NCAA Women")}
            "MMA"->mapOf("PFL" to "mma/pfl","RIZIN" to "mma/rizin")
            "NCAA"->Scoreboards.feeds.filterKeys{it in setOf("NCAA Football","NCAA Men","NCAA Women")}
            "Tennis"->Scoreboards.feeds.filterKeys{it=="ATP" || it=="WTA"}
            "Golf"->Scoreboards.feeds.filterKeys{it=="PGA Tour" || it=="LPGA"}
            "Motorsports"->Scoreboards.feeds.filterKeys{it=="F1" || it=="NASCAR Cup" || it=="IndyCar"}
            // ESPN has no working boxing, BKFC or wrestling scoreboard endpoint.
            // Unavailable schedule evidence must never erase independent publisher evidence.
            else->Scoreboards.feeds.filterKeys{it==league}
        }
        if(paths.isEmpty())return@withContext Slate(emptyList(),1,true)
        val today=GameCalendar.format(now,"yyyyMMdd")
        val utcDay=java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC).toLocalDate().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)
        val days=(0..daysBack.coerceIn(0,7)).map{GameCalendar.format(GameCalendar.shift(now,-it),"yyyyMMdd")}+utcDay
        val rows=coroutineScope{paths.flatMap{(name,path)->days.distinct().map{date->async{
            val original=File(dir,"${path.replace('/','_')}-$date.json")
            val file=File(dir,"highlight-${path.replace('/','_')}-$date.json")
            shared.locks[(file.hashCode() and Int.MAX_VALUE)%shared.locks.size].withLock{shared.gate.withPermit{
                fun parse(f:File)=runCatching{Scoreboards.parse(name,f.readText(),true)}.getOrNull()
                val files=listOf(original,file).sortedByDescending{it.lastModified()}
                var stamp=0L
                val old=files.firstNotNullOfOrNull{cached->
                    if(!cached.isFile)null else parse(cached)?.also{stamp=cached.lastModified()}
                }
                val ttl=when{
                    old.orEmpty().any{it.state=="in"} || date>=today -> 300000L
                    old.orEmpty().all{it.state=="post"} -> 24*3600000L
                    else -> 1800000L
                }
                if(!network || now-stamp in 0 until ttl && old!=null || now<maxOf(shared.limitedUntil.get(),retry[file.name]?:0L))
                    return@withPermit Triple(old.orEmpty(),old==null || network && now-stamp>=ttl,old!=null && now-stamp>=ttl)
                try{
                    val raw=fetch("https://site.api.espn.com/apis/site/v2/sports/$path/scoreboard?dates=$date&limit=500")
                    val fresh=Scoreboards.parse(name,raw,true)
                    val tmp=File.createTempFile("highlight-score",".tmp",dir)
                    try{tmp.writeText(raw);tmp.renameTo(file)}finally{tmp.delete()}
                    retry.remove(file.name)
                    Triple(fresh,false,false)
                }catch(e:CancellationException){throw e}catch(e:Exception){
                    if(e is FeedLimit)shared.limitedUntil.updateAndGet{maxOf(it,now+e.waitMs)}
                    retry[file.name]=now+120000L
                    Triple(old.orEmpty(),true,old!=null)
                }
            }}
        }}}.awaitAll()}
        val eligible=rows.flatMap{it.first}.filter{HighlightFreshness.eligible(it.start,now)}.distinctBy{it.id}
        Slate(eligible,rows.count{it.second},rows.any{it.third})
    }
    private data class Task(val league:String,val date:String,val path:String,val priority:Boolean){
        val file=path.replace('/','_')+"-"+date+".json"
    }
    private fun tasks(day:Long,priority:Set<String>,only:String?):List<Task>{
        val days=dates(day)
        fun forDay(date:String)=Scoreboards.feeds.entries.filter{only==null || it.key==only}.map{
            Task(it.key,date,it.value,it.key in priority)
        }.sortedBy{!it.priority}
        val regular=days.flatMap(::forDay)
        val now=System.currentTimeMillis()
        if(days.first()!=ScheduleDates.key(now))return regular
        // Reuse the already tracked endpoints across midnight. Never fan out
        // another day's requests for leagues without an unresolved game.
        return regular+forDay(ScheduleDates.key(GameCalendar.shift(day,-1))).filter{task->
            shared.accepted[task.file]?.any{GameFinish.overnight(it,now)}==true
        }
    }
    private suspend fun response(url:String,timeout:Long):Pair<String,Long>{
        var age=0L
        val body=withTimeoutOrNull(timeout){
            if(fetch==::readScoreboard)readTimed(url){age=it} else fetch(url)
        }?:throw java.io.IOException("Score request timeout")
        return body to (System.currentTimeMillis()-age)
    }
    private suspend fun one(task:Task):Slate{
        val name=task.file
        val f=File(dir,name)
        val league=task.league
        val date=task.date
        val urgent=task.priority || shared.accepted[name]?.any{it.state=="in"}==true
        return shared.mutexes.getOrPut(name){kotlinx.coroutines.sync.Mutex()}.withLock{
            (if(urgent)shared.live else shared.gate).withPermit{
                val now=System.currentTimeMillis()
                val stamp=f.lastModified()
                val changed=parsed[name]?.first?.let{it!=stamp}==true
                if(changed){shared.accepted.remove(name);shared.lastCheck.remove(name)}
                val old=if(stamp==0L)null else parsed[name]?.takeIf{it.first==stamp}?.second?:runCatching{
                    Scoreboards.parse(league,f.readText())
                }.getOrNull()?.also{parsed[name]=stamp to it}
                val prior=shared.accepted[name]?:old.orEmpty().map{GameFinish.record(it.copy(verifiedAt=stamp),null)}
                val ttl=when{
                    date<GameCalendar.format(now,"yyyyMMdd") && prior.none{GameFinish.overnight(it,now)}->86400000L
                    old!=null && prior.isEmpty()->1800000L
                    prior.isNotEmpty() && prior.all{it.state=="post"}->1800000L
                    else->ScoreVerification.interval(prior,now)-1000L
                }
                val due=now-(shared.lastCheck[name]?:stamp) !in 0 until ttl
                var failed=now<(retry[name]?:0L)
                var events=prior
                val endpoint="/apis/site/v2/sports/"+task.path+"/scoreboard?dates="+date+"&limit=500"+Scoreboards.groups(league)
                val active=urgent || ttl<=15000L
                if(!failed && due && !(PlaybackBudget.busy() && !active)){
                    try{
                        val (raw,at)=response("https://site.api.espn.com"+endpoint,if(active)2400 else 4500)
                        val fresh=Scoreboards.parse(league,raw)
                        val priorIndex=prior.associateBy{it.id}
                        val freshIds=fresh.mapTo(hashSetOf()){it.id}
                        check(fresh.isNotEmpty() || prior.isEmpty())
                        // A truncated response is not a cancellation. Never advance the
                        // verification time of missing games or write a partial disk snapshot.
                        val retained=prior.filter{it.id !in freshIds && it.state !in listOf("cancelled","replay") &&
                            fresh.none{n->ScoreVerification.same(it,n)}}
                        events=fresh.map{g->ScoreVerification.reconcile(priorIndex[g.id]?:prior.singleOrNull{ScoreVerification.same(g,it)},g.copy(verifiedAt=at))}+retained
                        if(retained.isEmpty() && events.all{it.verifiedAt==at}){
                            if(old!=fresh || now-stamp>30000L){
                                runCatching{
                                    val tmp=File.createTempFile("score",".tmp",dir)
                                    try{
                                        tmp.writeText(GameFinish.cacheBody(raw,events));tmp.setLastModified(at)
                                        if(tmp.renameTo(f))parsed[name]=f.lastModified() to events.map{it.copy(verifiedAt=0)}
                                    }finally{tmp.delete()}
                                }
                            }
                        }else failed=true
                        shared.lastCheck[name]=System.currentTimeMillis()
                        if(events.isNotEmpty()){
                            GuardianActivity.provider("ESPN");GuardianActivity.note(GuardianActivity.Signal.EVENT)
                            if(events.any{it.verifiedAt==at && it.first.score.isNotEmpty() && it.state in listOf("post","in")})GuardianActivity.note(GuardianActivity.Signal.SCORE)
                        }
                    }catch(e:CancellationException){throw e}catch(e:Exception){
                        retry[name]=now+((e as? FeedLimit)?.waitMs?:if(active)14000L else 60000L)
                        failed=true;GuardianActivity.note(GuardianActivity.Signal.API)
                    }
                }
                val official=ScoreVerification.url(league,date)
                val late=events.any{it.state in listOf("pre","unconfirmed") && !it.dateOnly && now-it.start in 0..21600000L}
                val stale=events.any{it.state=="in" && now-it.verifiedAt>20000L}
                val url=official?:"https://site.web.api.espn.com"+endpoint
                if(failed || late || stale || official!=null && events.any{it.state=="in"}){
                    var backup=shared.secondary[name]
                    if(now>=(retry[url]?:0) && now-(backup?.first?:0L)>=(if(failed || late || stale)6000L else 30000L)){
                        try{
                            val (raw,at)=response(url,2500L)
                            val rows=if(official!=null)ScoreVerification.official(league,raw,at)
                                else Scoreboards.parse(league,raw).map{it.copy(verifiedAt=at)}
                            check(rows.isNotEmpty() || backup?.second.isNullOrEmpty())
                            backup=at to rows;shared.secondary[name]=backup
                            GuardianActivity.provider(if(official!=null)league+" official" else "ESPN alternate")
                            if((failed || late || stale) && rows.isNotEmpty())GuardianActivity.note(GuardianActivity.Signal.BACKUP)
                        }catch(e:CancellationException){throw e}catch(e:Exception){
                            retry[url]=now+((e as? FeedLimit)?.waitMs?:30000L);GuardianActivity.note(GuardianActivity.Signal.API)
                        }
                    }
                    val alt=backup?.second.orEmpty()
                    if(backup!=null && GuardianPro.fresh(backup.first,System.currentTimeMillis()) && alt.isNotEmpty()){
                        if(official!=null)events=ScoreVerification.merge(events,alt)
                        else{
                            val originals=events.associateBy{it.id}
                            val ids=alt.mapTo(hashSetOf()){it.id}
                            events=alt.map{ScoreVerification.reconcile(originals[it.id],it)}+events.filter{it.id !in ids}
                        }
                        if(events.all{GuardianPro.fresh(it.verifiedAt,System.currentTimeMillis())})failed=false
                    }
                }
                shared.accepted[name]=events
                val wall=System.currentTimeMillis()
                val result=events.map{ScoreVerification.snapshot(it,it.verifiedAt,wall)}
                Slate(result,if(failed && old==null && result.isEmpty())1 else 0,failed || result.any{it.state=="unconfirmed"})
            }
        }
    }
    private fun cleanup(){
        val now=System.currentTimeMillis()
        val last=shared.cleaning.get()
        if(now-last<900000L || !shared.cleaning.compareAndSet(last,now))return
        retry.entries.removeAll{it.value<=now}
        shared.secondary.entries.removeAll{now-it.value.first>3600000L}
        shared.lastCheck.entries.removeAll{now-it.value>3600000L}
        shared.accepted.entries.removeAll{it.value.isEmpty() || it.value.all{g->now-g.verifiedAt>86400000L}}
        dir.listFiles()?.filter{it.name.endsWith(".json") && now-it.lastModified()>8*86400000L}?.forEach{
            it.delete();parsed.remove(it.name);retry.remove(it.name)
        }
        if(shared.mutexes.size>512)shared.mutexes.entries.removeAll{!it.value.isLocked && it.key !in shared.lastCheck.keys}
        for(cache in listOf(shared.accepted,parsed,shared.secondary,shared.lastCheck)){
            if(cache.size>512)cache.keys.take(cache.size-512).forEach{cache.remove(it)}
        }
    }
    private fun combine(parts:Collection<Slate>,key:String):Slate{
        val events=linkedMapOf<String,Match>()
        for(part in parts)for(g in part.events){
            if(!onDay(g,key))continue
            val old=events[g.id]
            events[g.id]=if(old==null)g else ScoreVerification.reconcile(old,g)
        }
        return Slate(events.values.toList(),parts.sumOf{it.unavailable},parts.any{it.stale})
    }
    suspend fun load(day:Long):Slate=load(day,emptySet()){}
    suspend fun load(day:Long,priority:Set<String>,only:String?=null,partial:suspend(Slate)->Unit):Slate=withContext(Dispatchers.IO){
        dir.mkdirs();cleanup()
        val list=tasks(day,priority,only)
        val key=GameCalendar.format(day,"yyyyMMdd")
        val inbox=Channel<Slate>(Channel.UNLIMITED)
        list.forEach{task->launch(shared.io){inbox.send(one(task))}}
        val all=mutableListOf<Slate>()
        repeat(list.size){
            val part=inbox.receive();all.add(part)
            if(part.events.isNotEmpty())partial(combine(all,key))
        }
        combine(all,key)
    }
    // A read-only view of accepted league responses. Never advances the age of a score.
    fun available(day:Long,leagues:Set<String>?=null):List<Match>{
        val key=ScheduleDates.key(day)
        val now=System.currentTimeMillis()
        val latest=linkedMapOf<String,Match>()
        for(task in tasks(day,emptySet(),null)){
            if(leagues!=null && task.league !in leagues)continue
            for(g in shared.accepted[task.file].orEmpty()){
                if(!onDay(g,key))continue
                val previous=latest[g.id]
                if(previous==null || previous.verifiedAt<g.verifiedAt)
                    latest[g.id]=ScoreVerification.snapshot(g,g.verifiedAt,now)
            }
        }
        return latest.values.toList()
    }
    fun recent(day:Long):Slate?{
        val (at,rows)=shared.snapshots[ScheduleDates.key(day)]?:return null
        val now=System.currentTimeMillis()
        return rows.takeIf{now-at in 0..12000L && it.events.none{r->
            r.state=="in" && !GuardianPro.live(r,now) ||
                r.state=="pre" && now>=r.start && !GuardianPro.fresh(r.verifiedAt,now)}}
    }
    /** Each endpoint refreshes independently. A slow response cannot block other leagues.
     * Shared file locks and TTLs coalesce simultaneous Home, Director and Game Day reads. */
    suspend fun observe(day:Long,priority:Set<String>,tracked:Set<String>?=null,publish:suspend(Slate,Boolean)->Unit)=coroutineScope{
        val key=GameCalendar.format(day,"yyyyMMdd")
        val output=Channel<Pair<Slate,Boolean>>(Channel.CONFLATED)
        launch(shared.io){
            dir.mkdirs();cleanup()
            val list=tasks(day,priority+setOf("NFL","NBA","NHL","MLB"),null).filter{tracked==null || it.league in tracked}
            val priorityToday=list.filter{it.date==key && it.priority}.map{it.file}
            val inbox=Channel<Pair<String,Slate>>(Channel.UNLIMITED)
            val parts=linkedMapOf<String,Slate>()
            for(task in list)launch{
                var previous:Slate?=null
                while(isActive){
                    val start=System.nanoTime()
                    val at=System.currentTimeMillis()
                    if(!PlaybackBudget.busy() || previous==null || previous.events.any{ScoreVerification.tracking(it,at)} || task.priority){
                        val part=one(task)
                        if(part!=previous){inbox.send(task.file to part);previous=part}
                    }
                    val wall=System.currentTimeMillis()
                    val next=when{
                        key!=GameCalendar.format(wall,"yyyyMMdd") && previous?.events?.any{GameFinish.overnight(it,wall)}!=true->900000L
                        previous?.unavailable==1->if(task.priority)15000L else 60000L
                        PlaybackBudget.busy() && previous?.events?.isEmpty()==true->if(task.priority)15000L else 5000L
                        previous?.events?.isEmpty()==true->300000L
                        else->ScoreVerification.interval(previous?.events.orEmpty(),wall)
                    }
                    delay((next-(System.nanoTime()-start)/1000000L).coerceAtLeast(1000L))
                }
            }
            while(isActive){
                val (file,rows)=inbox.receive();parts[file]=rows
                delay(if(parts.size==1)12L else 45L)
                while(true){val more=inbox.tryReceive().getOrNull()?:break;parts[more.first]=more.second}
                val complete=parts.size==list.size
                // A valid empty first wave lets a combat-only day render without
                // waiting for every low-priority sport or tomorrow's endpoints.
                val ready=complete || tracked==null && priorityToday.all{it in parts}
                if(!ready && parts.values.none{it.events.isNotEmpty()})continue
                val current=combine(parts.values,key)
                if(ready || current.events.isNotEmpty()){
                    val result=current.copy(primaryReady=ready)
                    if(tracked==null && complete)remember(key,result)
                    output.send(result to !complete)
                }
            }
        }
        // Expire live evidence even when every endpoint is stalled. Wake only at
        // a data change or the actual expiry deadline, never poll the UI thread.
        var expiry:Long?=null
        var published:Pair<Slate,Boolean>?=null
        while(isActive){
            val due=expiry
            val next=if(due==null)output.receive() else withTimeoutOrNull(
                (due-System.currentTimeMillis()).coerceAtLeast(1L)){output.receive()}?:published!!
            val wall=System.currentTimeMillis()
            val clean=withContext(Dispatchers.Default){
                var soonest=Long.MAX_VALUE
                var stale=false
                val checked=next.first.events.map{g->
                    if(g.state!="in")g else if(GuardianPro.live(g,wall)){
                        soonest=minOf(soonest,g.verifiedAt+GuardianPro.FRESH_MS+1);g
                    }else{
                        stale=true
                        ScoreVerification.snapshot(g,g.verifiedAt,wall)
                    }
                }
                expiry=soonest.takeIf{it<Long.MAX_VALUE}
                if(stale)next.first.copy(events=checked,stale=true) to next.second else next
            }
            if(clean!=published){published=clean;publish(clean.first,clean.second)}
        }
    }
}
