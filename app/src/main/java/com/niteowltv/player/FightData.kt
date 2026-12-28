package com.niteowltv.player

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import org.json.*
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal const val FIGHT = "Fight Night & PPV"
internal data class Bout(val id:String,val a:Side,val b:Side,val section:String,val weight:String,val state:String,val result:String)
internal data class Fight(val id:String,val title:String,val promotion:String,val start:Long,val state:String,val venue:String="",val card:List<Bout> = emptyList(),val art:String="",val dateOnly:Boolean=false,val sourceUrl:String="",val prelimStart:Long?=null,val broadcaster:String="",val payPerView:Boolean=false,val verifiedAt:Long=0)
internal enum class AirStatus { CURRENT, CHECK, UPCOMING, PREVIOUS }
internal data class Broadcast(val station:Station,val segment:String,val network:String="",
    val resolution:String="",val until:Long?=null,val starts:Long?=null,val availability:AirStatus=AirStatus.CURRENT){
    val current get()=availability==AirStatus.CURRENT
    val selectable get()=current || availability==AirStatus.CHECK
    val label get()=listOf(station.number.takeIf{it.isNotBlank()}?.let{"Ch. $it"}.orEmpty(),station.name,network.takeUnless{station.name.contains(it,true)}.orEmpty(),segment,resolution,
        starts?.let{GameCalendar.format(it,"h:mm a z")}.orEmpty(),when(availability){
            AirStatus.CHECK->"Check feed · Live status unconfirmed"
            AirStatus.UPCOMING->"Scheduled"
            AirStatus.PREVIOUS->"Earlier segment"
            AirStatus.CURRENT->"Confirmed event · Matched feed"
        })
        .filter(String::isNotBlank).joinToString("  ·  ")
}
private fun JSONArray?.objects()=(0 until (this?.length()?:0)).mapNotNull{this?.optJSONObject(it)}
internal object FightData {
    private val rejected=Regex("""(?i)\b(movie|cinema|adult|documentary|preview|countdown|weigh.in|press conference|recap|highlights?|replay|classic|rerun|talk show|magazine|interviews?|documentaries|rebroadcast|best of|road to|weigh.ins?|archiv(e|es)|news|drama|dramatization|trailer)\b""")
    private val promo=Regex("""(?i)\b(UFC|PFL|ONE Championship|Bellator|Boxing|Boxeo|MMA|WWE|AEW|BKFC|Rizin|WrestleMania|Royal Rumble)\b""")
    private val event=Regex("""(?i)(\bvs\.?\s|\bversus\b|\bfight night\b|\bUFC\s*\d{2,3}\b|championship|world title|wrestlemania|royal rumble|survivor series|summerslam|full gear|all out|all in|double or nothing|wrestledream|revolution|forbidden door|elimination chamber|money in the bank)""")
    private val other=Regex("""(?i)\b(football|rugby|motorsport|racing|golf|tennis|cricket|wrestling|kickboxing)\b""")
    private val ppv=Regex("""(?i)\b(?:ppv|pay[ -]per[ -]view)\b""")
    private val uncertain=Regex("""(?i)\b(?:rumou?rs?|rumou?red|unconfirmed|speculation|possible|possibly|potential|reportedly|tentative|cancelled|canceled|could|might|may be|not yet|TBD|TBA|to be confirmed|no longer|free instead)\b|\?""")
    private val excluded=Regex("""(?i)\b(?:non[- ]?|not (?:an? |on |available (?:on |via )?)?|no |without (?:an? )?|instead of |won't be (?:on )?)(?:ppv|pay[ -]per[ -]view)\b|\b(?:ppv|pay[ -]per[ -]view) (?:not |is not |isn't |unavailable|free|replay|highlights|rumou?r)""")
    fun mergeCard(f:Fight,detail:Fight):List<Bout>{
        val byId=f.card.associateBy{it.id}
        return detail.card.ifEmpty{f.card}.map{b->
            val fresh=byId[b.id]
            when{
                fresh!=null->b.copy(state=fresh.state,result=fresh.result.ifBlank{b.result})
                b.state.endsWith("LIVE")->b.copy(state="UNCONFIRMED")
                else->b
            }
        }
    }
    fun confirmedPpv(text:String)=ppv.containsMatchIn(text) && !uncertain.containsMatchIn(text) && !excluded.containsMatchIn(text)
    fun order(keys:Collection<String>)=(listOf(SportsCatalog.ALL,SportsCatalog.DAY,FIGHT)+keys).distinct()
    private val nameSeparators=Regex("[^\\p{L}\\p{N}]+")
    private fun normalized(s:String)=s.lowercase(java.util.Locale.ROOT).replace(nameSeparators," ").trim()
    private fun status(s:JSONObject?,start:Long,now:Long):String{
        val t=s?.optJSONObject("type");val detail=t?.toString().orEmpty()
        return when{detail.contains("cancel",true)->"CANCELLED";detail.contains("postpon",true)->"POSTPONED"
            detail.contains("delay",true) || detail.contains("suspend",true)->"DELAYED"
            detail.contains("replay",true)->"REPLAY"
            t?.optString("state")=="post" || t?.optBoolean("completed")==true->"FINAL"
            t?.optString("state")=="in"->when(EventCoverage.segment(detail)){
                EventCoverage.EARLY->"EARLY PRELIMS LIVE"
                EventCoverage.PRELIM->"PRELIMS LIVE"
                EventCoverage.MAIN->"MAIN CARD LIVE"
                else->"LIVE"}
            start>now->"UPCOMING";else->"AWAITING UPDATE"}
    }
    fun parse(raw:String,league:String,now:Long,verifiedAt:Long=now,historyDays:Int=2):List<Fight> =
        parse(JSONObject(raw),league,now,verifiedAt,historyDays)
    fun parse(root:JSONObject,league:String,now:Long,verifiedAt:Long,historyDays:Int):List<Fight>{
        val items=linkedMapOf<String,Fight>()
        for(c in root.optJSONArray("leagues").objects().flatMap{it.optJSONArray("calendar").objects()}){
            val date=GameCalendar.instant(c.optString("startDate"))?:continue
            val id=c.optJSONObject("event")?.optString("\$ref")?.substringBefore('?')?.substringAfterLast('/')?:continue
            if(date>now && c.optString("label").isNotBlank())items[id]=Fight("$league/$id",c.getString("label"),league,date,"UPCOMING")
        }
        for(e in root.getJSONArray("events").objects()){
            val id=e.getString("id");val title=e.getString("name");val start=GameCalendar.instant(e.optString("date"))?:continue
            val comps=e.optJSONArray("competitions").objects()
            val titleWords=normalized(title).split(" ")
            val bouts=comps.mapNotNull{c->
                val participants=c.optJSONArray("competitors").objects();if(participants.size!=2)return@mapNotNull null
                fun side(i:Int):Side{val p=participants[i].optJSONObject("athlete");val name=p?.optString("displayName").orEmpty().ifBlank{p?.optString("fullName").orEmpty()}
                    val image=p?.optJSONObject("headshot")?.let{it.optString("href").ifBlank{it.optString("url")}}.orEmpty()
                    return Side(name,p?.optString("shortName").orEmpty(),image.takeIf(FightArtworkPolicy::usable).orEmpty())}
                val a=side(0);val b=side(1);if(a.name.isBlank()||b.name.isBlank())return@mapNotNull null
                val main=listOf(a,b).all{titleWords.contains(normalized(it.name).substringAfterLast(' '))}
                val tag=c.optJSONObject("cardSegment")?.optString("description")?:c.optString("cardSegment")
                val segment=when{main->"Main event";tag.contains("co-main",true)->"Co-main event"
                    c.optBoolean("coMainEvent")->"Co-main event"
                    tag.contains("early",true)->"Early preliminaries";tag.contains("prelim",true)->"Preliminary card"
                    tag.equals("Main Card",true)->"Main card";else->"Fight card"}
                val st=status(c.optJSONObject("status"),start,now)
                val winner=participants.indexOfFirst{it.optBoolean("winner")}
                val result=c.optJSONObject("result");val status=c.optJSONObject("status")
                val method=result?.optString("method").orEmpty().ifBlank{status?.optJSONObject("result")?.optString("displayName").orEmpty()}
                val finish=if(st=="FINAL")listOf(if(winner>=0)"Winner: "+listOf(a,b)[winner].name else "",method,
                    status?.optInt("period")?.takeIf{it>0}?.let{"Round $it"}.orEmpty()).filter{it.isNotBlank()}.joinToString(" · ") else ""
                Bout(c.optString("id"),a,b,segment,c.optJSONObject("type")?.optString("abbreviation").orEmpty(),st,finish)
            }.sortedBy{listOf("main event","co-main event","main card","preliminary card","early preliminaries").indexOf(it.section.lowercase()).let{v->if(v<0)9 else v}}
            val state=status(e.optJSONObject("status"),start,now)
            items[id]=GuardianPro.verified(Fight("$league/$id",title,league,start,state,
                comps.firstOrNull()?.optJSONObject("venue")?.optString("fullName").orEmpty(),bouts,e.optJSONArray("images").objects().map{it.optString("url").ifBlank{it.optString("href")}}.firstOrNull(FightArtworkPolicy::usable).orEmpty(),verifiedAt=verifiedAt),now)
        }
        return items.values.filter{it.start in now-historyDays*86400000L..now+90*86400000L}
    }
    fun visible(events:List<Fight>,now:Long):List<Fight> = visible(events,now,false)
    private fun visible(events:List<Fight>,now:Long,schedule:Boolean):List<Fight> {
        val closed=events.filter{it.state in setOf("CANCELLED","POSTPONED","FINAL")}
        val closedIds=closed.mapTo(hashSetOf()){it.id to it.start}
        val closedDates=closed.filter{it.sourceUrl.isNotBlank() && it.card.isNotEmpty()}.mapTo(hashSetOf()){identity(it)}
        // Calendar syndication occasionally uses an alternate terminal s/z spelling. Only
        // join to a unique publisher listing when both opponents, date and venue agree.
        val promoted=events.filter{it.promotion !in setOf("Combat Calendar","Boxing Schedule","Boxing","World Boxing Association") && FightPosters.group(it)=="BOXING"}
        fun signature(f:Fight)=identity(f).first.split('|').map{if(it.length>=5)it.removeSuffix("z").let{base->if(base!=it)base+"s" else it} else it}.sorted()
        fun syndicated(f:Fight):Fight?{
            if(f.promotion!="Combat Calendar" || f.venue.isBlank())return null
            val place=FightArtworkPolicy.name(f.venue)
            val sig=signature(f)
            if(sig.size!=2)return null
            return promoted.singleOrNull{p->
                val venue=FightArtworkPolicy.name(p.venue)
                p.venue.isNotBlank() && (venue.startsWith(place) || place.startsWith(venue) ||
                    place.substringBefore(' ').length>=5 && place.split(' ').take(2)==venue.split(' ').take(2)) &&
                    abs(p.start-f.start)<28*3600000L && sig==signature(p)
            }
        }
        val timedDates=events.asSequence().filter{!it.dateOnly && it.state=="UPCOMING" && it.start>now}.groupBy{identity(it).first}
        fun groupKey(f:Fight):Pair<String,String>{
            syndicated(f)?.let{return identity(it)}
            val key=identity(f)
            if(!f.dateOnly || key.first.indexOf('|')<0)return key
            // An overseas promoter may publish a venue date one day ahead of Pacific time.
            val nearby=timedDates[key.first].orEmpty().filter{kotlin.math.abs(it.start-f.start)<36*3600000L}
            val dates=nearby.map{identity(it)}.distinct()
            return dates.singleOrNull()?:key
        }
        val cardStarts=mutableMapOf<List<String>,MutableList<Long>>()
        fun boutNames(b:Bout)=listOf(normalized(b.a.name),normalized(b.b.name)).sorted()
        for(card in events.filter{it.card.size>1 && (it.state=="UPCOMING" || it.state.endsWith("LIVE"))}){
            for(b in card.card.filterNot{it.section.equals("Main event",true)}){
                cardStarts.getOrPut(boutNames(b)){mutableListOf()}.add(card.start)
            }
        }
        return events.map{GuardianPro.verified(it,now)}.filterNot{f->f.promotion=="World Boxing Association" && f.card.singleOrNull()?.let{b->
            cardStarts[boutNames(b)]?.any{kotlin.math.abs(it-f.start)<36*3600000L}
        }==true}.filterNot{closed.isNotEmpty() && ((it.id to it.start) in closedIds || identity(it) in closedDates)}.distinctBy { it.id }
        .filter { f -> !rejected.containsMatchIn(f.title) && (f.state.endsWith("LIVE") ||
            f.state in listOf("UNCONFIRMED","DELAYED","AWAITING UPDATE") && (schedule || (f.start<=now || f.dateOnly) && EventCoverage.near(f,now)) ||
            schedule && f.state=="UPCOMING" ||
            f.state=="UPCOMING" && (if(f.dateOnly) GameCalendar.format(f.start,"yyyyMMdd") >= GameCalendar.format(now,"yyyyMMdd") else f.start>now)) }
        .sortedWith(compareBy<Fight>{if(it.state.endsWith("LIVE"))0 else 1}.thenBy{if(it.promotion=="Boxing Schedule")1 else 0}.thenBy{it.start})
        .groupBy(::groupKey).values.map{group->
            // Prefer the established publisher identity used for reminders and detailed cards.
            val f=group.firstOrNull{it.promotion !in setOf("Boxing","World Boxing Association","Combat Calendar","Boxing Schedule")}
                ?:group.firstOrNull{it.promotion=="Boxing Schedule"}?:group.firstOrNull{it.promotion=="Boxing"}?:group.first()
            val timed=group.firstOrNull{!it.dateOnly}
            val evidence=group.firstOrNull{it.card.any{b->b.weight.contains("title",true)}}
            val base=f.card.ifEmpty{evidence?.card?:group.firstOrNull{it.card.isNotEmpty()}?.card.orEmpty()}
            val card=if(base.size==1 && evidence!=null && base[0].weight.isBlank())listOf(base[0].copy(weight=evidence.card.first().weight)) else base
            // Fight Night renders one event image. Card merges retain the named
            // bouts from the selected provider without searching for portraits.
            f.copy(start=if(f.dateOnly)timed?.start?:f.start else f.start,dateOnly=f.dateOnly && timed==null,card=card,
                payPerView=group.any{it.payPerView},broadcaster=group.firstOrNull{it.broadcaster.isNotBlank()}?.broadcaster.orEmpty(),
                art=f.art.takeIf(FightArtworkPolicy::usable)?:group.firstOrNull{FightArtworkPolicy.usable(it.art)}?.art.orEmpty())
        }.sortedWith(compareBy<Fight>{if(it.state.endsWith("LIVE"))0 else 1}.thenBy{it.start})
    }
    /** Home can open a dated published result directly, while normal Fight Night keeps its upcoming/live list. */
    fun onSchedule(snapshot:List<Fight>, now:Long, day:Long):List<Fight> {
        val key=ScheduleDates.key(day)
        val active=visible(snapshot,now,true).filter { ScheduleDates.key(it.start)==key ||
            key==ScheduleDates.key(now) && ScheduleDates.key(it.start)==ScheduleDates.key(ScheduleDates.dayAt(now,-1)) &&
                (it.state.endsWith("LIVE") || it.state=="DELAYED" || it.state=="UNCONFIRMED") }
        val results=snapshot.filter { ScheduleDates.key(it.start)==key && it.state in setOf("FINAL","AWAITING UPDATE") && !rejected.containsMatchIn(it.title) }
        return (active+results).distinctBy { it.id }.distinctBy(::identity)
    }
    private fun identity(f:Fight):Pair<String,String>{
            val bout=f.card.firstOrNull{it.section.equals("Main event",true)}
            val sides=bout?.let{listOf(it.a.name,it.b.name)}?:f.title.split(Regex("""(?i)\s+vs\.?\s+"""))
            val identity=if(sides.size==2)sides.map{FightArtworkPolicy.name(it).split(' ').lastOrNull{n->n !in setOf("jr","sr","ii","iii")}.orEmpty()}.sorted().joinToString("|") else normalized(f.title)
            return identity to GameCalendar.format(f.start,"yyyyMMdd")
    }
    fun broadcasts(f:Fight,stations:List<Station>,listings:Map<String,List<Show>>,now:Long):List<Broadcast> =
        EventCoverage.fights(listOf(f),stations,listings,now)[f.id].orEmpty()
}
internal class FightStore(private val ctx:Context){
    @Volatile var sourceUnavailable=false
        private set
    companion object{
        @Volatile private var snapshot:Triple<String,Long,List<Fight>>?=null
        private val diskLock=Mutex()
        private val lock=Mutex();private val next=mutableMapOf<String,Long>()
        private val http by lazy{Feeds.http.newBuilder().callTimeout(7,TimeUnit.SECONDS).build()}}
    suspend fun load(network:Boolean,force:Boolean=false):List<Fight> =withContext(Dispatchers.IO){
        val disk=FightFeedCache(ctx.cacheDir)
        val directory=ctx.cacheDir.absolutePath
        fun recent()=snapshot?.takeIf{it.first==directory && android.os.SystemClock.elapsedRealtime()-it.second in 0..15000}?.third
        if(!network)recent()?.let{return@withContext it}
        if(network)lock.withLock{
            val now=System.currentTimeMillis()
            val fresh=collect(true,force)
            val existing=if(sourceUnavailable || fresh.isEmpty())disk.read(now).orEmpty() else emptyList()
            val committed=if(existing.isEmpty())fresh else (fresh+existing).distinctBy{it.id}
            disk.save(committed,now)
            snapshot=Triple(directory,android.os.SystemClock.elapsedRealtime(),committed)
            committed
        } else diskLock.withLock{
            recent() ?: (disk.read(System.currentTimeMillis()) ?: collect(false)).let{rows->recent() ?: rows.also{snapshot=Triple(directory,android.os.SystemClock.elapsedRealtime(),it)}}
        }
    }
    suspend fun refreshActive(previous:List<Fight>):List<Fight> =withContext(Dispatchers.IO){
        val now=System.currentTimeMillis()
        val active=previous.filter{EventCoverage.near(it,now)}.map{it.promotion.lowercase()}.toSet()
        val rows=if(active.any{it in listOf("ufc","pfl","rizin")})lock.withLock{collect(true,false,active)} else emptyList()
        val updates=rows.associateBy{it.id}
        previous.map{old->GuardianPro.verified(updates[old.id]?:old,now)}
    }
    private suspend fun collect(network:Boolean,force:Boolean=false,active:Set<String>?=null):List<Fight> =coroutineScope{
        val now=System.currentTimeMillis()
        val official=async { if(active!=null)emptyList() else OfficialFightStore(ctx,if(force)now else 0){sourceUnavailable=true}.load(network) }
        listOf("ufc","pfl","rizin").filter{active==null || it in active}.flatMap{league->
            val file=File(ctx.cacheDir,"fight-$league.json");val cache=AtomicFile(file)
            fun read(body:String,stamp:Long=file.lastModified())=FightData.parse(body,league.uppercase(),now,stamp)
            var rows=runCatching{read(synchronized(lock){cache.readFully()}.toString(Charsets.UTF_8))}.getOrElse{
                runCatching{ctx.assets.open("fight_$league.json").bufferedReader().use{read(it.readText(),0)}}.getOrDefault(emptyList())}
            val ttl=if(rows.any{it.state.endsWith("LIVE")||abs(now-it.start)<6*3600000L})12000L else 900000L
            if(network && now>=(next[league]?:0) && (force || now>=file.lastModified()+ttl)){
                next[league]=now+60000
                try{http.newCall(Request.Builder().url("https://site.api.espn.com/apis/site/v2/sports/mma/$league/scoreboard").build()).readCancellable{r->
                    if(r.code==429)next[league]=now+maxOf(60L,r.header("Retry-After")?.toLongOrNull()?:300L)*1000
                    check(r.isSuccessful);val body=r.body!!.string();check((r.header("Age")?.toLongOrNull()?:0)<45)
                    val fresh=read(body,now)
                    if(fresh.isNotEmpty()){GuardianActivity.provider("ESPN MMA");GuardianActivity.note(GuardianActivity.Signal.EVENT)}
                    synchronized(lock){val os=cache.startWrite();try{os.write(body.toByteArray());cache.finishWrite(os)}catch(e:Exception){cache.failWrite(os);throw e}}
                    rows=fresh;next.remove(league)}}catch(e:CancellationException){throw e}catch(_:Exception){sourceUnavailable=true;GuardianActivity.note(GuardianActivity.Signal.API)}
            }
            rows.map{GuardianPro.verified(it,now)}
        } + official.await()
    }
}
