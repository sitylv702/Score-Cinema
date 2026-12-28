package com.niteowltv.player

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class NightStory(val sport:String,val item:SportsDesk.Headline)
internal data class NightProfile(val stats:List<Pair<String,String>>,val history:List<Fight>)
internal data class NightFeed(val schedule:List<Fight>,val results:List<Fight>,val stories:List<NightStory>,val videos:List<Highlight>)
internal data class NightPerson(val side:Side,val sport:String,val promotion:String)
internal val Bout.people get()=listOf(a,b)
internal val Fight.headliner get()=card.firstOrNull{it.section.equals("Main event",true)}?:card.singleOrNull()
internal fun Fight.nightSport()=when(promotion){
    "GLORY"->"Kickboxing"
    "BKFC"->"Bare-knuckle"
    "WWE","AEW"->"Wrestling"
    "World Boxing Association","Queensberry Boxing","Matchroom Boxing","Boxing","Boxing Schedule"->"Boxing"
    else->if(FightPosters.group(this)=="BOXING")"Boxing" else "MMA"
}
internal fun Fight.has(side:Side)=card.any{b->b.people.any{NightRules.same(it,side)}}
internal object NightRules{
    val promotions=listOf("UFC","PFL","RIZIN")+PromotionSchedules.feeds.keys
    val sports=listOf("Boxing","MMA","Kickboxing","Bare-knuckle","Wrestling")
    val publishers=promotions+listOf("Boxing","Boxing Schedule","Combat Calendar")
    const val day=86400000L
    fun same(x:Side,y:Side)=if(x.teamId.isNotEmpty() && y.teamId.isNotEmpty())x.teamId==y.teamId else FightArtworkPolicy.samePerson(x.name,y.name)
    fun key(x:Side)=x.teamId.ifEmpty{FightArtworkPolicy.name(x.name)}
    fun order(f:Fight):Fight{
        val title=" "+FightArtworkPolicy.name(f.title)+" "
        val card=f.card.map{b->
            fun position(s:Side)=title.indexOf(" "+FightArtworkPolicy.name(s.name).substringAfterLast(' ')+" ")
            if(b.section=="Main event" && position(b.a)>position(b.b) && position(b.b)>=0)b.copy(a=b.b,b=b.a) else b
        }.sortedBy{b->when{
            b.section.equals("Main event",true)->0
            b.section.contains("co-main",true)->1
            b.section.equals("Main card",true)->2
            b.section.contains("early",true)->4
            b.section.contains("prelim",true)->3
            else->5
        }}
        return if(card==f.card)f else f.copy(card=card)
    }
    fun names(f:Fight,short:Boolean=true):String{
        val b=f.headliner?:return f.title
        return b.people.joinToString("  vs  "){if(short)it.name.substringAfterLast(' ') else it.name}
    }
    fun whenText(f:Fight)=when{
        f.state.endsWith("LIVE")->f.state
        f.dateOnly->GameCalendar.format(f.start,"EEE, MMM d") + "   •   Time TBA"
        else->GameCalendar.format(f.start,"EEE, MMM d   •   h:mm a z")
    }
    fun mentions(text:String,side:Side)=FightArtworkPolicy.name(side.name).let{it.isNotBlank() && " $it " in " "+FightArtworkPolicy.name(text)+" "}
    fun video(clip:Highlight,now:Long)=clip.source in HighlightCatalog.sources &&
        clip.source.league in setOf("Boxing","MMA","UFC","BKFC","Wrestling") &&
        HighlightCatalog.videoId.matches(clip.id) && HighlightFreshness.eligible(clip.eventAt,now) && clip.published<=now
    fun matches(clip:Highlight,b:Bout,f:Fight,now:Long)=video(clip,now) && b.state=="FINAL" &&
        kotlin.math.abs(clip.eventAt-f.start)<day && b.people.all{p->mentions(clip.title,p)||clip.participants.any{FightArtworkPolicy.samePerson(it,p.name)}}
    fun countdown(f:Fight,now:Long):String?{
        if(f.state!="UPCOMING" || f.dateOnly || f.start<=now)return null
        val s=(f.start-now+999)/1000
        return String.format(Locale.US,"%dd   %02d:%02d:%02d",s/86400,s/3600%24,s/60%60,s%60)
    }
    fun eligible(f:Fight,now:Long)=f.promotion in publishers && GuardianPro.verified(f,now).state.endsWith("LIVE")
    fun join(f:Fight,detail:Fight):Fight{
        if(f.id!=detail.id || f.start!=detail.start)return f
        val card=f.card.map{b->
            val more=detail.card.firstOrNull{it.id==b.id && b.people.all{x->it.people.any{p->same(x,p)}}}?:return@map b
            fun enrich(x:Side):Side{
                val y=more.people.first{same(x,it)}
                return x.copy(teamId=x.teamId.ifEmpty{y.teamId},record=x.record.ifEmpty{y.record},logo=x.logo.ifEmpty{y.logo})
            }
            b.copy(a=enrich(b.a),b=enrich(b.b),section=if(b.section=="Fight card")more.section else b.section,
                weight=b.weight.ifBlank{more.weight},result=if(more.result.length>b.result.length && more.state==b.state)more.result else b.result)
        }
        val joined=if(detail.card.size>card.size && f.nightSport()=="Boxing" && f.state=="UPCOMING")
            fullCard(f.copy(card=card),detail).card else card
        return f.copy(card=joined.ifEmpty{detail.card},art=f.art.takeIf(FightArtworkPolicy::usable)?:detail.art,broadcaster=f.broadcaster.ifEmpty{detail.broadcaster},payPerView=f.payPerView||detail.payPerView)
    }
    // An undercard may be published by the calendar before the promoter expands
    // the event. Require both full names and the same event date before joining.
    fun exactPair(a:Bout,b:Bout)=a.people.all{x->b.people.count{same(x,it)}==1}
    fun supplement(f:Fight,listings:List<Fight>):Fight?{
        val main=f.headliner?:return null
        return listings.singleOrNull{row->
            row.headliner?.let{exactPair(main,it)}==true &&
                (ScheduleDates.key(f.start)==ScheduleDates.key(row.start) ||
                    (f.dateOnly || row.dateOnly) && kotlin.math.abs(f.start-row.start)<30*3600000L)
        }
    }
    fun fullCard(f:Fight,source:Fight):Fight{
        if(supplement(f,listOf(source))==null)return f
        if(source.state in listOf("POSTPONED","CANCELLED"))return f.copy(state=source.state)
        val extra=source.card.filter{it.state !in listOf("CANCELLED","POSTPONED","REPLAY")}
        val card=f.card.map{b->
            val d=extra.singleOrNull{exactPair(b,it)}?:return@map b
            fun merge(s:Side):Side{
                val other=d.people.single{same(s,it)}
                return s.copy(logo=s.logo.takeIf(FightArtworkPolicy::usable)?:other.logo,record=s.record.ifBlank{other.record})
            }
            b.copy(a=merge(b.a),b=merge(b.b),weight=if(d.weight.contains("championship",true))d.weight else b.weight.ifBlank{d.weight},
                section=if(d.section.contains("co-main",true) && b.section=="Undercard")d.section else b.section)
        }+extra.filter{d->f.card.none{b->exactPair(b,d)} && !d.section.equals("Main event",true)}
        return f.copy(card=card,broadcaster=f.broadcaster.ifBlank{source.broadcaster},payPerView=f.payPerView||source.payPerView)
    }
    fun combine(base:List<Fight>,extra:List<Fight>,now:Long):Pair<List<Fight>,List<Fight>>{
        val byId=extra.associateBy{it.id}
        val primary=base.map{f->val d=byId[f.id]
            when{d==null->f
                f.state in listOf("CANCELLED","POSTPONED","FINAL")->join(f,d)
                d.verifiedAt>f.verifiedAt && d.state in listOf("FINAL","POSTPONED","CANCELLED")->d
                d.verifiedAt>f.verifiedAt && f.state=="UPCOMING" && d.state=="UPCOMING"->join(d,f)
                else->join(f,d)}}
        val ids=primary.mapTo(hashSetOf()){it.id}
        val all=(primary+extra.filterNot{it.id in ids}).filter{it.promotion in publishers}
        val schedule=FightData.visible(all,now).filter{it.state=="UPCOMING"||it.state.endsWith("LIVE")}
        return schedule.map(::order) to all.filter{it.state=="FINAL" && now-it.start in 0..21*day}.sortedByDescending{it.start}.map(::order)
    }
    // Preserve the provider's status and billing. Never infer a co-main from array position.
    fun board(doc:JSONObject,league:String,now:Long,stamp:Long):List<Fight>{
        if(league !in listOf("UFC","PFL","RIZIN"))return emptyList()
        return doc.optJSONArray("events").deskObjects().mapNotNull{e->
            val start=GameCalendar.instant(e.optString("date"))?:return@mapNotNull null
            if(start !in now-21*day..now+90*day || !e.optString("id").matches(Regex("[0-9]+")))return@mapNotNull null
            val competitions=e.optJSONArray("competitions").deskObjects().associateBy{it.optString("id")}
            val raw=JSONObject().put("events",org.json.JSONArray().put(e))
            val f=runCatching{FightData.parse(raw,league,now,stamp,21).singleOrNull()}.getOrNull()?:return@mapNotNull null
            val card=f.card.filterNot{it.state in listOf("CANCELLED","POSTPONED","REPLAY")}.map{b->
                val people=competitions[b.id]?.optJSONArray("competitors").deskObjects()
                fun augment(s:Side):Side{
                    val p=people.singleOrNull{it.optJSONObject("athlete")?.optString("displayName")==s.name}?:return s
                    val id=p.optString("id").takeIf{it.matches(Regex("[0-9]+"))}?:return s
                    return s.copy(teamId=id,record=p.optJSONArray("records").deskObjects().firstOrNull{it.optString("type")=="total"}?.optString("summary").orEmpty())
                }
                b.copy(a=augment(b.a),b=augment(b.b))
            }
            val main=card.firstOrNull{it.section=="Main event"}?.let{competitions[it.id]}
            val broadcasts=main?.optJSONArray("broadcasts").deskObjects()+e.optJSONArray("broadcasts").deskObjects()
            val broadcast=(broadcasts.flatMap{row->
                val names=row.optJSONArray("names")
                List(names?.length()?:0){names!!.optString(it)}
            }+main?.optJSONArray("geoBroadcasts").deskObjects().mapNotNull{it.optJSONObject("media")?.optString("shortName")})
                .filter{it.isNotBlank()}.distinct().joinToString(" / ")
            GuardianPro.verified(f.copy(card=card,broadcaster=broadcast,dateOnly=e.has("timeValid")&&!e.optBoolean("timeValid") ||
                competitions.values.all{it.has("timeValid")&&!it.optBoolean("timeValid")},payPerView=FightData.confirmedPpv(broadcast) || main?.optBoolean("isPayPerView")==true || e.optBoolean("isPayPerView")),now)
        }
    }
    fun boxingProfile(html:String,side:Side):NightProfile?{
        val rows=Jsoup.parse(html).select(".filterDiv table").mapNotNull{table->
            val names=table.select("tr:has(td span:matchesOwn(^VS$)) h4").eachText()
            val index=names.indexOfFirst{FightArtworkPolicy.samePerson(it,side.name)}
            if(names.size!=2 || index<0)return@mapNotNull null
            val stats=table.select("tr").mapNotNull row@{row->
                val cells=row.select("td")
                if(cells.size!=3)return@row null
                val label=cells[1].text().uppercase()
                val value=cells[index*2].text()
                if(label !in listOf("HEIGHT","REACH","RECORD","COUNTRY","KO'S") || value.isBlank() || value=="---")return@row null
                (if(label=="RECORD")"W-L-D" else label) to value
            }
            stats.takeIf{it.isNotEmpty()}
        }
        return rows.distinct().singleOrNull()?.let{NightProfile(it,emptyList())}
    }
    fun profile(d:JSONObject,p:NightPerson,now:Long):NightProfile?{
        val a=d.optJSONObject("athlete")?:return null
        if(p.side.teamId.isEmpty() || a.optString("id")!=p.side.teamId || !FightArtworkPolicy.samePerson(p.side.name,a.optString("displayName")))return null
        val stats=a.optJSONObject("statsSummary")?.optJSONArray("statistics").deskObjects().map{it.optString("abbreviation") to it.optString("displayValue")}+
            listOf("Height" to a.optString("displayHeight"),"Reach" to a.optString("displayReach"),"Stance" to a.optJSONObject("stance")?.optString("text").orEmpty(),
                "Division" to a.optJSONObject("weightClass")?.optString("text").orEmpty(),"Gym" to a.optJSONObject("association")?.optString("name").orEmpty())
        val events=d.optJSONObject("eventsMap")
        val history=events?.keys()?.asSequence()?.mapNotNull{k->
            val item=events.optJSONObject(k)?:return@mapNotNull null
            val date=GameCalendar.instant(item.optString("gameDate").replace(Regex("\\.\\d+[+]00:00$"),"Z"))?:return@mapNotNull null
            val opp=item.optJSONObject("opponent")?:return@mapNotNull null
            val name=opp.optString("displayName")
            val result=item.optString("gameResult")
            val title=item.optString("name")
            val league=listOf("UFC","PFL","RIZIN").firstOrNull{title.startsWith(it,true)}?:return@mapNotNull null
            if(date>now || name.isBlank() || result !in listOf("W","L","D","NC"))return@mapNotNull null
            val st=item.optJSONObject("status")
            val label=listOf(result,st?.optJSONObject("result")?.optString("displayName").orEmpty(),st?.optInt("period")?.takeIf{it>0}?.let{"Round $it"}.orEmpty()).filter(String::isNotBlank).joinToString("  ·  ")
            val bout=Bout(k.substringAfterLast("~c:"),p.side,Side(name,"",teamId=opp.optString("id")),"Fight card","","FINAL",label)
            Fight(league+"/"+item.optString("id"),title,league,date,"FINAL",card=listOf(bout))
        }?.sortedByDescending{it.start}?.take(5)?.toList().orEmpty()
        return NightProfile(stats.filter{it.first.isNotBlank() && it.second.isNotBlank()},history)
    }
}

/** Saved identities survive gaps between cards. Never write into league or team preferences. */
internal class NightFollows(c:Context,private val viewer:String?){
    private val prefs=c.getSharedPreferences("elite-fight-night",0)
    private fun read(k:String)=if(viewer==null)emptySet() else prefs.getStringSet("$viewer/$k",emptySet()).orEmpty()
    private fun save(k:String,values:Set<String>){if(viewer!=null)prefs.edit().putStringSet("$viewer/$k",values).apply()}
    val promotions=read("promotions").intersect(NightRules.promotions.toSet()).toMutableSet()
    val people=read("fighters").mapNotNull{row->
        runCatching{val j=JSONObject(row)
            NightPerson(Side(j.getString("name"),"",j.optString("logo"),teamId=j.optString("id")),j.getString("sport"),j.getString("promotion"))}.getOrNull()
    }.associateBy{NightRules.key(it.side)}.toMutableMap()
    fun follows(x:Side)=people.containsKey(NightRules.key(x))||people.values.any{NightRules.same(x,it.side)}
    fun follows(f:Fight)=f.card.any{follows(it.a)||follows(it.b)}
    fun toggle(p:NightPerson){
        val k=NightRules.key(p.side)
        if(k.isBlank() || p.sport !in NightRules.sports || p.promotion !in NightRules.publishers)return
        val old=people.entries.firstOrNull{NightRules.same(it.value.side,p.side)}?.key
        if(old!=null)people.remove(old) else people[k]=p
        save("fighters",people.values.mapTo(mutableSetOf()){v->JSONObject().put("name",v.side.name).put("id",v.side.teamId)
            .put("logo",v.side.logo).put("sport",v.sport).put("promotion",v.promotion).toString()})
    }
    fun toggle(p:String){
        if(p !in NightRules.promotions)return
        if(!promotions.remove(p))promotions.add(p)
        save("promotions",promotions.toSet())
    }
    fun rank(events:List<Fight>)=events.sortedWith(compareByDescending<Fight>{it.state.endsWith("LIVE")}
        .thenByDescending{follows(it)}.thenByDescending{it.promotion in promotions}
        .thenByDescending{it.payPerView||it.headliner?.weight?.contains("title",true)==true || Regex("^UFC [0-9]+").containsMatchIn(it.title)}
        .thenBy{it.start})
    fun dayFilter()=read("calendar")
    fun dayFilter(fighter:Boolean,promo:Boolean)=save("calendar",listOfNotNull("fighter".takeIf{fighter},"promo".takeIf{promo}).toSet())
}

internal open class NightData(val a:PlayerActivity){
    private val pictures by lazy{FightPhotography(a,FightPublicHttp.client)}
    private val cards by lazy{FightCards(a)}
    private val highlights by lazy{HighlightStore(a)}
    private val client by lazy{Feeds.http.newBuilder().callTimeout(7,TimeUnit.SECONDS).build()}
    open fun now()=System.currentTimeMillis()
    open suspend fun viewer()=withContext(Dispatchers.IO){SportsFollows.viewer(a)}
    internal open suspend fun merge(rows:List<Fight>,more:List<Fight>)=withContext(Dispatchers.Default){
        NightRules.combine(rows,more,now())
    }
    open suspend fun observe(send:(List<Fight>)->Unit)=HomeEvents(a).watchFights(send)
    private val memory=linkedMapOf<String,Pair<Long,String>>()
    private val locks=Array(6){Mutex()}
    internal open suspend fun request(url:String):Pair<Long,String>?=withContext(Dispatchers.IO){
        locks[(url.hashCode() and Int.MAX_VALUE)%locks.size].withLock{
            val old=synchronized(memory){memory[url]}
            if(old!=null && now()-old.first in 0..899999L)return@withLock old
            val doc=try{
                client.newCall(Request.Builder().url(url).build()).readCancellable{r->
                    val body=r.body
                    if(!r.isSuccessful || body==null || body.source().request(4000001L))null
                    else (now()-1000L*(r.header("Age")?.toLongOrNull()?:0L)) to body.string()
                }
            }catch(e:java.io.IOException){null}
            if(doc!=null)synchronized(memory){
                memory[url]=doc
                while(memory.size>14)memory.remove(memory.keys.first())
            }
            doc?:old?.takeIf{now()-it.first in 0..3600000}
        }
    }
    private val official by lazy{OfficialFightStore(a)}
    internal open suspend fun publisher(url:String)=official.page(url,true)
    // Read through the same on-disk cache and locks as Home. An ESPN-only refresh
    // cannot populate a cold boxing or PPV tab. Keep independent sources isolated.
    internal suspend fun published(key:String):List<Fight>{
        val url=PromotionSchedules.feeds[key]?:key
        val raw=publisher(url)?:return emptyList()
        return when(key){
            BoxingDiscovery.CHRONICLE, BoxingDiscovery.CURRENT->BoxingDiscovery.parse(raw,key==BoxingDiscovery.CHRONICLE).events
            BoxingCalendar.URL->BoxingCalendar.parse(raw)
            else->PromotionSchedules.parse(key,raw){u->publisher(u)?.let{Jsoup.parse(it,u)}}
        }
    }
    internal open suspend fun publishers(send:(String,List<Fight>)->Unit)=coroutineScope{
        val sources=listOf("World Boxing Association","AEW",BoxingDiscovery.CHRONICLE,BoxingDiscovery.CURRENT,
            BoxingCalendar.URL,"Queensberry Boxing","Matchroom Boxing")
        sources.forEach{key->launch{
            try{
                val rows=withContext(Dispatchers.IO){published(key)}
                if(rows.isNotEmpty())send(key,rows)
            }catch(e:CancellationException){throw e}catch(_:Exception){/* Keep the last verified schedule for this publisher. */}
        }}
    }
    open suspend fun schedule():List<Fight> = withContext(Dispatchers.IO){
        val t=now()
        val dates=GameCalendar.format(GameCalendar.shift(t,-21),"yyyyMMdd")+"-"+GameCalendar.format(GameCalendar.shift(t,90),"yyyyMMdd")
        listOf("UFC","PFL","RIZIN").map{league->async{
            val doc=request("https://site.api.espn.com/apis/site/v2/sports/mma/"+league.lowercase()+"/scoreboard?dates="+dates)
            if(doc==null)emptyList() else runCatching{NightRules.board(JSONObject(doc.second),league,t,doc.first)}.getOrDefault(emptyList())
        }}.awaitAll().flatten()
    }
    private fun thumbnail(url:String)=url.takeIf{
        it.startsWith("https://") && runCatching{java.net.URI(it).host}.getOrNull() in
            setOf("a.espncdn.com","a1.espncdn.com","a2.espncdn.com","a3.espncdn.com","a4.espncdn.com") &&
            (it.contains("/photo/") || it.contains("%2Fphoto%2F",true)) && FightArtworkPolicy.usable(it)
    }.orEmpty()
    private val thumbs=android.util.LruCache<String,String>(32)
    internal open suspend fun articleImage(url:String):String=withContext(Dispatchers.IO){
        if(!url.startsWith("https://www.espn.com/boxing/story/_/id/"))return@withContext ""
        thumbs.get(url)?.let{return@withContext it}
        val raw=request(url)?.second?:return@withContext ""
        val head=Jsoup.parse(raw.substringBefore("</head>"),url)
        val canonical=head.selectFirst("link[rel=canonical]")?.absUrl("href").orEmpty()
        if(canonical.isNotBlank() && canonical.substringAfter("/id/").substringBefore('/')!=url.substringAfter("/id/").substringBefore('/'))return@withContext ""
        val src=thumbnail(head.selectFirst("meta[property=og:image]")?.absUrl("content").orEmpty())
        thumbs.put(url,src)
        synchronized(memory){memory.remove(url)}
        src
    }
    internal open suspend fun boxer(s:Side)=pictures.namedBoxer(s.name)
    open suspend fun stories():List<NightStory> = withContext(Dispatchers.IO){
        val boxing=async{
            val body=request("https://www.espn.com/espn/rss/boxing/news")?.second?:return@async emptyList()
            val parser=SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z",Locale.US)
            Jsoup.parse(body,"",org.jsoup.parser.Parser.xmlParser()).select("item").mapNotNull{row->
                fun value(tag:String)=row.selectFirst(tag)?.text().orEmpty()
                val time=runCatching{parser.parse(value("pubDate"))?.time}.getOrNull()?:return@mapNotNull null
                val title=value("title")
                if(now()-time !in 0..7*NightRules.day || title.isBlank())return@mapNotNull null
                val image=row.getAllElements().firstNotNullOfOrNull{el->
                    if(el.tagName() in setOf("media:content","media:thumbnail","enclosure"))thumbnail(el.attr("url")).ifBlank{null} else null
                }.orEmpty()
                NightStory("Boxing",SportsDesk.Headline(title,time,"ESPN",value("description"),"",value("link").takeIf{it.startsWith("https://www.espn.com/boxing/")},image))
            }
        }
        val mma=mmaNews()?.let{SportsDesk.headlines(it,now()).map{h->NightStory("MMA",h)}}.orEmpty()
        (mma+boxing.await()).distinctBy{it.item.title}.sortedByDescending{it.item.at}
    }
    open suspend fun mmaNews()=SportsDesk.get("UFC","news",300000L)
    open suspend fun videos():List<Highlight> =withContext(Dispatchers.IO){
        HighlightCatalog.sources.filter{it.league in listOf("Boxing","MMA","UFC","BKFC","Wrestling")}.flatMap{highlights.cached(it)}
            .filter{NightRules.video(it,now())}.distinctBy{it.id}
    }
    open suspend fun profile(p:NightPerson):NightProfile?=withContext(Dispatchers.IO){
        if(p.sport=="Boxing"){
            val url=PromotionSchedules.feeds.getValue("World Boxing Association")
            val page=OfficialFightStore(a).page(url,true)?:return@withContext null
            return@withContext NightRules.boxingProfile(page,p.side)
        }
        if(!p.side.teamId.matches(Regex("[0-9]+"))||p.promotion !in listOf("UFC","PFL","RIZIN"))return@withContext null
        val url="https://site.web.api.espn.com/apis/common/v3/sports/mma/"+p.promotion.lowercase()+"/athletes/"+p.side.teamId
        val raw=request(url)?.second?:return@withContext null
        runCatching{NightRules.profile(JSONObject(raw),p,now())}.getOrNull()
    }
    open suspend fun detail(f:Fight):Fight=withContext(Dispatchers.IO){
        val base=cards.detail(f,true)
        if(base.nightSport()!="Boxing" || base.headliner==null || base.state!="UPCOMING" ||
            base.sourceUrl.startsWith("https://thecompanychronicle.com/"))return@withContext base
        val source=NightRules.supplement(base,published(BoxingDiscovery.CHRONICLE))?:return@withContext base
        NightRules.fullCard(base,cards.detail(source,true))
    }
    open suspend fun method(f:Fight,b:Bout):String=withContext(Dispatchers.IO){
        if(!f.id.matches(Regex("(UFC|PFL|RIZIN)/[0-9]+")) || !b.id.matches(Regex("[0-9]+")) || b.state!="FINAL")return@withContext ""
        val path="leagues/"+f.promotion.lowercase()+"/events/"+f.id.substringAfter('/')+"/competitions/"+b.id+"/status"
        val j=cards.record(path,"status-"+b.id,86400000,true)
        if(j?.optJSONObject("type")?.optBoolean("completed")==true)j.optJSONObject("result")?.optString("displayName").orEmpty() else ""
    }
    open suspend fun photo(s:Side):String=withContext(Dispatchers.IO){
        AthleteArt.fighter(s.logo,s.teamId).takeIf{it.isNotBlank()}?.let{return@withContext it}
        val id=s.teamId.takeIf{it.matches(Regex("[0-9]+"))}?:return@withContext ""
        val doc=cards.record("athletes/$id","athlete-$id",86400000,true)?:return@withContext ""
        if(doc.optString("id")!=id || !FightArtworkPolicy.samePerson(s.name,doc.optString("displayName")))return@withContext ""
        AthleteArt.portrait(doc)
    }
    private val downloads=kotlinx.coroutines.sync.Semaphore(3)
    open suspend fun image(url:String,edge:Int):Bitmap?=withContext(Dispatchers.IO){
        if(url.startsWith("https://"))downloads.withPermit{pictures.bitmap(url,edge)} else null
    }
    open suspend fun options(f:Fight):List<Broadcast>{
        val t=now()
        if(!NightRules.eligible(f,t))return emptyList()
        val channels=a.lineup.channels
        val shows=a.shows
        return withContext(Dispatchers.Default){
            EventCoverage.fights(listOf(f),channels,shows,t,true)[f.id].orEmpty().filter{it.current && (it.until?:Long.MAX_VALUE)>t && a.eventAllowed(it.station)}
        }
    }
}
