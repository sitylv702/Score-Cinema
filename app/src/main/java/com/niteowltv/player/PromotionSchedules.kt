package com.niteowltv.player

import okio.ByteString.Companion.encodeUtf8

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal object PromotionSchedules {
    val feeds = linkedMapOf(
        "World Boxing Association" to "https://www.wbaboxing.com/wba-fights-schedule",
        "Matchroom Boxing" to "https://www.matchroomboxing.com/events/",
        "Queensberry Boxing" to "https://queensberry.co.uk/pages/events",
        "ONE Championship" to "https://www.onefc.com/events/",
        "BKFC" to "https://www.bkfc.com/events",
        "GLORY" to "https://glorykickboxing.com/watch",
        "WWE" to "https://www.wwe.com/events",
        "AEW" to "https://www.allelitewrestling.com/aew-on-ppv"
    )
    private val premium = Regex("""(?i)^(?:WWE\s+)?(?:Royal Rumble|WrestleMania|SummerSlam|Elimination Chamber|Wrestlepalooza|Survivor Series|Clash at the Castle|Money in the Bank|Backlash|Crown Jewel|Night of Champions|King and Queen of the Ring|Bad Blood|Evolution|Payback)\b""")
    private fun date(value:String,pattern:String,zone:String):Long? = runCatching {
        SimpleDateFormat(pattern,Locale.US).apply { timeZone=TimeZone.getTimeZone(zone);isLenient=false }.parse(value)?.time
    }.getOrNull()
    private fun Element.image():String {
        val images=select("img")
        for(image in images){
            val value=listOf("data-src","data-lazy-src","src").map(image::absUrl).firstOrNull(FightArtworkPolicy::usable)
            if(value!=null)return value
        }
        return ""
    }
    internal fun eventPoster(doc:Document,title:String):String {
        val officialHost=runCatching{java.net.URI(doc.location()).host}.getOrNull()?:return ""
        if(officialHost !in setOf("www.matchroomboxing.com","matchroomboxing.com","queensberry.co.uk","www.queensberry.co.uk","www.onefc.com","www.bkfc.com","glorykickboxing.com"))return ""
        val headings=listOf(doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty(),doc.selectFirst("h1")?.text().orEmpty())
        if(headings.none{FightArtworkPolicy.eventTitleMatches(title,it)})return ""
        if(officialHost=="www.matchroomboxing.com" || officialHost=="matchroomboxing.com"){
            val hero=doc.selectFirst(".single-event-hero .background-image")?.image().orEmpty()
            if(hero.isNotEmpty())return hero
        }
        return listOf("meta[property=og:image]","meta[name=twitter:image]").mapNotNull{doc.selectFirst(it)?.absUrl("content")}
            .firstOrNull(FightArtworkPolicy::usable).orEmpty()
    }
    // The official AEW PPV list defers image src assignment to the page client.
    // Read only the media attached to the same publisher ID, title and start.
    private fun ppvImages(doc:Document):Map<Triple<String,String,Long>,String>{
        val json=doc.selectFirst("script[data-nuxt-data]")?.data()?:return emptyMap()
        val data=runCatching{org.json.JSONArray(json)}.getOrNull()?:return emptyMap()
        return buildMap{
            for(i in 0 until data.length()){
                val e=data.optJSONObject(i)?:continue
                val image=data.optJSONObject(e.optInt("image",-1))?:continue
                fun value(k:String)=data.optString(e.optInt(k,-1),"")
                val at=instant(value("eventStartAt"))?:continue
                val url=data.optString(image.optInt("src",-1),"")
                if(url.startsWith("https://www.allelitewrestling.com/imgproxy/") && FightArtworkPolicy.usable(url))
                    put(Triple(value("id"),value("title"),at),url)
            }
        }
    }
    private fun instant(s:String)=GameCalendar.instant(s.replace(Regex("""\.\d+(?=Z|[+-]\d\d:)"""),""))
    suspend fun parse(promo:String,html:String,detail:suspend (String)->Document?):List<Fight> {
        val home=feeds.getValue(promo)
        val doc=Jsoup.parse(html,home)
        if(promo=="World Boxing Association")return wba(doc,home)
        val selector=when(promo){
            "Matchroom Boxing"->".events-upcoming .fight-card"
            "Queensberry Boxing"->".custom-upcoming-events .upcoming-events-blocks"
            "ONE Championship"->".box-post-event:has(.event-live-status.is-live),#upcoming-events-section .simple-post-card"
            "BKFC"->".hero-slider_slide"
            "GLORY"->".events .card"
            "WWE"->".event-item .event-link"
            else->"article.event-card"
        }
        val posters=if(promo=="AEW")ppvImages(doc) else emptyMap()
        val out=mutableListOf<Fight>()
        for(row in doc.select(selector)){
            fun text(css:String)=row.selectFirst(css)?.text().orEmpty()
            fun link(css:String)=row.selectFirst(css)?.absUrl("href").orEmpty()
            var venue="";var artwork=row.image();var dayOnly=false;var bouts=emptyList<Bout>()
            val title:String;val url:String;val start:Long
            when(promo){
                "Matchroom Boxing"->{
                    val anchor=row.selectFirst("a[href][title]")?:continue
                    url=anchor.absUrl("href");title=anchor.attr("title").trim();venue=text(".location")
                    val page=detail(url)?:continue
                    val day=page.selectFirst(".single-event-hero .date")?.text()?:continue
                    start=date(day,"EEEE d MMMM yyyy","America/Los_Angeles")?:continue
                    dayOnly=true;bouts=boxingCard(page);if(!FightArtworkPolicy.usable(artwork))artwork=eventPoster(page,title)
                }
                "Queensberry Boxing"->{
                    url=link(".upcoming-first-btn a");venue=text(".upcoming-second-icon-text")
                    start=date(text(".upcoming-first-icon-text"),"EEEE, d MMMM yyyy","America/Los_Angeles")?:continue
                    dayOnly=true
                    bouts=detail(url)?.select(".fighter-result-info-flex").orEmpty().mapIndexedNotNull { i,match ->
                        val sides=match.select(".fighter-result-info-image-content")
                        if(sides.size!=2)return@mapIndexedNotNull null
                        fun side(n:Int)=Side(sides[n].selectFirst("h3")?.ownText().orEmpty(),"",sides[n].image())
                        val a=side(0);val b=side(1)
                        if(a.name.isBlank() || b.name.isBlank())return@mapIndexedNotNull null
                        Bout(a.name+"|"+b.name,a,b,if(i==0)"Main event" else "Undercard",sides[0].selectFirst("h3 span")?.text().orEmpty(),"","")
                    }
                    title=bouts.firstOrNull()?.let{it.a.name+" vs "+it.b.name}?:text("h3")
                    artwork=row.selectFirst(".upcoming-events-image")?.image().orEmpty()
                }
                "ONE Championship"->{
                    url=link("a.title,.info-content .title a");title=text("a.title,.info-content .title a");venue=text(".location,.event-location")
                    start=(row.selectFirst("[data-timestamp]")?.attr("data-timestamp")?.toLongOrNull()?:continue)*1000
                }
                "BKFC"->{
                    url=link("a[data-track-event=event_detail_click]");title=text(".hero_heading")
                    start=date(text("[data-event-date-est]"),"MMMM d, yyyy h:mm a","America/New_York")?:continue
                    artwork=row.selectFirst("img.hero_image")?.absUrl("src").orEmpty()
                }
                "GLORY"->{
                    url=link("a[href*=/events/]");val info=row.select(".heading .info span")
                    if(info.size<2 || url.isBlank())continue
                    title=url.substringAfterLast('/').replace('-',' ').uppercase(Locale.US)
                    start=date(info[0].text()+" "+info[1].text(),"MMM d, yyyy HH:mm z","GMT")?:continue
                    venue=info.getOrNull(2)?.text().orEmpty()
                    val pair=row.selectFirst("h2");val a=pair?.selectFirst(".white-corner")?.text().orEmpty();val b=pair?.selectFirst(".black-corner")?.text().orEmpty()
                    if(a.isNotBlank() && b.isNotBlank())bouts=listOf(Bout("headline",Side(a,a),Side(b,b),"Main event","","",""))
                }
                "WWE"->{
                    title=text(".le-card-meta-title");if(!premium.containsMatchIn(title))continue
                    url=row.absUrl("href");venue=text(".le-card-meta-venue")
                    start=instant(detail(url)?.selectFirst("time[datetime]")?.attr("datetime").orEmpty())?:continue
                }
                else->{
                    title=text(".event-card__title");url=link(".event-card__title-link");venue=text(".events-location")
                    start=instant(row.selectFirst("time")?.attr("datetime").orEmpty())?:continue
                }
            }
            if(title.isEmpty() || !url.startsWith("https://"))continue
            if(promo=="AEW"){
                if(!url.startsWith("https://www.allelitewrestling.com/events/"))continue
                if(artwork.isBlank())artwork=posters[Triple(url.substringAfterLast('/'),title,start)].orEmpty()
            }
            val state=if(promo=="ONE Championship" && row.selectFirst(".event-live-status.is-live")!=null)"LIVE" else "UPCOMING"
            out+=Fight(url,title,promo,start,state,venue,bouts,artwork,dayOnly,url,payPerView=promo=="AEW" || FightData.confirmedPpv(row.text()))
        }
        return out.distinctBy{it.id}
    }
    private fun wba(doc:Document,home:String):List<Fight> = doc.select(".filterDiv table").mapNotNull{table->
        val header=table.selectFirst(".custom-widget-header h4")?.text()?:return@mapNotNull null
        val whenWhere=Regex("""([A-Za-z]+ \d{1,2}, \d{4})\s+-\s+(.+)$""").find(header)?:return@mapNotNull null
        val start=date(whenWhere.groupValues[1],"MMMM d, yyyy","America/Los_Angeles")?:return@mapNotNull null
        val names=table.select("tr:has(td span:matchesOwn(^VS$)) h4").eachText()
        if(names.size!=2 || names.any{it.isBlank() || it.equals("TBA",true)})return@mapNotNull null
        val title=names.joinToString(" vs ")
        val id=home+"#"+names.sorted().joinToString("-").lowercase(Locale.US).replace(' ','-')
        // The official schedule supplies bout facts. Artwork needs a separate reuse grant.
        val record=table.select("tr").map{it.select("td")}.firstOrNull{it.size==3 && it[1].text().equals("record",true)}
        fun side(i:Int):Side{
            val value=record?.get(i*2)?.text()?.replace(" ","").orEmpty()
            return Side(names[i],"",record=value.takeIf{Regex("""\d+-\d+-\d+""").matches(it)}.orEmpty())
        }
        val bout=Bout(id,side(0),side(1),"Sanctioned bout",header.substringBefore(whenWhere.value).trim(),"","")
        Fight(id,title,"World Boxing Association",start,"UPCOMING",whenWhere.groupValues[2],listOf(bout),dateOnly=true,sourceUrl=home)
    }

    fun chronicleCard(f:Fight,doc:Document):Fight {
        val event=doc.select("script[type=application/ld+json]").mapNotNull{runCatching{org.json.JSONObject(it.data())}.getOrNull()}.firstOrNull{it.optString("@type")=="SportsEvent" && it.optString("name").equals(f.title,true) && it.optString("url")==f.sourceUrl}?:return f
        val whenListed=instant(event.optString("startDate"))
        if(whenListed!=null && kotlin.math.abs(whenListed-f.start)>18*3600000L)return f
        val state=event.optString("eventStatus").substringAfterLast('/')
        if(state in setOf("EventCancelled","EventPostponed"))return f.copy(state=if(state=="EventCancelled")"CANCELLED" else "POSTPONED")
        val card=doc.select("table.fight-card tr").mapNotNull{row->
            val cells=row.select("td");val names=cells.firstOrNull()?.select("b")?.eachText().orEmpty()
            if(names.size!=2)return@mapNotNull null
            Bout(names.joinToString("|"),Side(names[0],""),Side(names[1],""),row.selectFirst(".tag")?.text()?:"Undercard",cells.getOrNull(1)?.text().orEmpty(),"","")
        }
        val channel=doc.selectFirst(".page-head .dek")?.text()?.split('·')?.takeIf{it.size>=3}?.last()?.trim().orEmpty()
        val network=channel.takeUnless{it.uppercase() in setOf("TBA","TBD","N/A")}.orEmpty()
        val main=card.firstOrNull{it.section.equals("Main event",true)}
        if(main!=null && f.headliner?.people?.all{x->main.people.any{NightRules.same(x,it)}}==false)return f
        return f.copy(card=card.ifEmpty{f.card},broadcaster=f.broadcaster.ifBlank{network},
            payPerView=f.payPerView || FightData.confirmedPpv(network))
    }

    fun bkfcCard(doc:Document):List<Bout> = doc.select(".fight-card_wrapper").mapNotNull { row ->
        val faces=row.select("a.fight-card_headshot")
        if(faces.size!=2)return@mapNotNull null
        fun side(i:Int)=Side(faces[i].attr("data-event-label"),"",faces[i].image())
        val a=side(0);val b=side(1)
        if(a.name.isBlank() || b.name.isBlank())return@mapNotNull null
        val headings=row.select(".fight-card_heading").eachText()
        val kind=headings.firstOrNull().orEmpty()
        val section=when{
            kind.equals("Main event",true)->"Main event"
            kind.contains("co-main",true)->"Co-main event"
            row.parents().any{it.attr("data-w-tab").contains("prelim",true)}->"Preliminary card"
            else->"Main card"
        }
        Bout(a.name+"|"+b.name,a,b,section,headings.lastOrNull().orEmpty(),"","")
    }.distinctBy{it.id}

    fun gloryCard(f:Fight,doc:Document):Fight {
        val script=doc.selectFirst("script#__NUXT_DATA__")?:return f
        val nodes=try{org.json.JSONArray(script.data())}catch(e:org.json.JSONException){return f}
        fun obj(node:org.json.JSONObject,k:String)=nodes.optJSONObject(node.optInt(k,-1))
        fun str(node:org.json.JSONObject?,k:String)=(nodes.opt(node?.optInt(k,-1)?:-1) as? String).orEmpty()
        fun list(node:org.json.JSONObject,k:String):List<org.json.JSONObject>{
            val items=nodes.optJSONArray(node.optInt(k,-1))?:return emptyList()
            return (0 until items.length()).mapNotNull{nodes.optJSONObject(items.optInt(it,-1))}
        }
        val event=(0 until nodes.length()).mapNotNull(nodes::optJSONObject).firstOrNull{
            it.has("programs") && str(it,"slug")==f.sourceUrl.substringAfterLast('/')
        }?:return f
        val main=setOf(str(obj(event,"white_corner"),"title"),str(obj(event,"black_corner"),"title"))
        val bouts=list(event,"programs").flatMap { group ->
            list(group,"fight_cards").mapNotNull { bout ->
                fun side(k:String):Side? {
                    val person=obj(bout,k)?:return null
                    val name=str(person,"title").takeIf{it.isNotBlank()}?:return null
                    return Side(name,name,str(obj(person,"thumbnail"),"url"))
                }
                val a=side("white_corner")?:return@mapNotNull null
                val b=side("black_corner")?:return@mapNotNull null
                val section=if(setOf(a.name,b.name)==main)"Main event" else str(group,"title")
                Bout(str(bout,"id").ifBlank{a.name+"|"+b.name},a,b,section,str(obj(bout,"weight_class"),"title"),"","")
            }
        }
        return f.copy(card=bouts.ifEmpty{f.card},prelimStart=instant(str(event,"prelims_starts_at")))
    }
    fun boxingCard(doc:Document):List<Bout> = doc.select(".single-event-hero .event-details,.undercard .fight").mapNotNull { row ->
        fun side(css:String):Side? {
            val boxer=row.selectFirst(css)?:return null
            val name=boxer.select("h2 span").eachText().joinToString(" ").trim()
            return if(name.isBlank())null else Side(name,name,boxer.image())
        }
        val a=side(".boxer-1")?:return@mapNotNull null
        val b=side(".boxer-2")?:return@mapNotNull null
        Bout(a.name+"|"+b.name,a,b,if(row.hasClass("event-details"))"Main event" else "Undercard",
            row.selectFirst(".additional-information")?.text().orEmpty(),"","")
    }
    fun oneCard(doc:Document):List<Bout> = doc.select(".event-matchup").mapNotNull { row ->
        val names=row.select("tr.vs td a")
        if(names.size!=2)return@mapNotNull null
        fun side(i:Int)=Side(names[i].text(),names[i].text(),row.selectFirst(".face"+(i+1))?.image().orEmpty())
        Bout(names[0].absUrl("href")+"|"+names[1].absUrl("href"),side(0),side(1),"Fight card",row.selectFirst(".title")?.text().orEmpty(),"","")
    }
}

internal class OfficialFightStore(context:Context,private val refreshSince:Long=0,private val unavailable:()->Unit={}){
    private val dir=File(context.cacheDir,"official-fights").apply{mkdirs()}
    companion object{
        private val http=FightPublicHttp.client
        private val permits=Semaphore(3)
        private val locks=Array(16){Mutex()}
        private val retry=ConcurrentHashMap<String,Long>()
    }
    private fun key(url:String)=url.encodeUtf8().sha256().hex()
    internal suspend fun page(url:String,network:Boolean):String? {
        if(!url.startsWith("https://"))return null
        val posterSearch=url.startsWith("https://www.bing.com/news/search?format=rss&")
        val calendar=url==BoxingDiscovery.CHRONICLE || url==BoxingDiscovery.CURRENT || url.startsWith(BoxingDiscovery.COMBAT)
        val name=key(url)
        val file=File(dir,name)
        val cache=AtomicFile(file)
        val disk=locks[(url.hashCode() and Int.MAX_VALUE)%locks.size]
        fun snapshot()=runCatching{synchronized(disk){cache.readFully()}.toString(Charsets.UTF_8)}.getOrNull()
        if(!network)return snapshot()
        return disk.withLock{
            val now=System.currentTimeMillis()
            val old=snapshot()
            if(!network || (refreshSince==0L || file.lastModified()>=refreshSince) && now-file.lastModified()<(if(posterSearch)21600000 else if(url==BoxingDiscovery.CHRONICLE)21600000 else if(calendar)3600000 else if(url==PromotionSchedules.feeds["ONE Championship"])60000 else 900000) || now<(retry[url]?:0))return@withLock old
            retry[url]=now+60000
            permits.withPermit{
                try{http.newCall(Request.Builder().url(url).build()).readCancellable{r->
                    check(r.isSuccessful);val input=r.body?.source()?:throw java.io.IOException("Empty event page");if(input.request((4L shl 20)+1))throw java.io.IOException("Event page too large");val body=input.readUtf8();check(if(calendar || url==BoxingCalendar.URL)body.trim().endsWith("END:VCALENDAR") else if(posterSearch)body.contains("</rss>",true) else body.contains("</html>",true))
                    check(!body.contains("Just a moment...</title>",true))
                    synchronized(disk){val output=cache.startWrite()
                        try{output.write(body.toByteArray());cache.finishWrite(output)}catch(e:Exception){cache.failWrite(output);throw e}}
                    retry.remove(url);body
                }}catch(e:java.io.IOException){unavailable();old}catch(e:IllegalStateException){unavailable();old}
            }
        }
    }
    suspend fun load(network:Boolean,publish:(List<Fight>)->Unit={}):List<Fight> =withContext(Dispatchers.IO){
        suspend fun independent(work:suspend ()->List<Fight>):List<Fight>{
            val rows=try{work()}catch(e:CancellationException){throw e}catch(_:Exception){emptyList()}
            publish(rows)
            return rows
        }
        val discovery=async{independent{BoxingDiscovery.load(System.currentTimeMillis()){page(it,network)}}}
        val calendar=async{independent{page(BoxingCalendar.URL,network)?.let(BoxingCalendar::parse).orEmpty()}}
        PromotionSchedules.feeds.map{(promotion,url)->async{independent{
            page(url,network)?.let{PromotionSchedules.parse(promotion,it){address->page(address,network)?.let{html->Jsoup.parse(html,address)}}}.orEmpty().map{GuardianPro.verified(it.copy(verifiedAt=File(dir,key(url)).lastModified()),System.currentTimeMillis())}
        }}}.awaitAll().flatten()+calendar.await()+discovery.await()
    }
    suspend fun detail(f:Fight,network:Boolean):Fight=withContext(Dispatchers.IO){
        if(f.sourceUrl.startsWith("https://thecompanychronicle.com/fights/boxing-"))return@withContext page(f.sourceUrl,network)?.let{PromotionSchedules.chronicleCard(f,Jsoup.parse(it,f.sourceUrl))}?:f
        if(f.promotion !in listOf("Matchroom Boxing","ONE Championship","BKFC","GLORY"))return@withContext f
        val body=page(f.sourceUrl,network)?:return@withContext f
        val doc=Jsoup.parse(body,f.sourceUrl)
        when(f.promotion){
            "Matchroom Boxing"->f.copy(card=PromotionSchedules.boxingCard(doc).ifEmpty{f.card})
            "GLORY"->PromotionSchedules.gloryCard(f,doc)
            "BKFC"->f.copy(card=PromotionSchedules.bkfcCard(doc).ifEmpty{f.card})
            else->f.copy(card=PromotionSchedules.oneCard(doc).ifEmpty{f.card})
        }
    }
}
