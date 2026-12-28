package com.niteowltv.player

import java.net.URI
import java.net.URLEncoder
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal data class PosterListing(val url:String,val bouts:List<Bout>,val alternates:List<String> = emptyList(),val page:String=""){
    val images:List<String> get()=(listOf(url)+alternates).filter{it.isNotBlank()}.distinct()
}
internal data class PosterCard(val name:String,val date:List<String>,val page:String,val images:List<String>,val zone:ZoneId)
internal data class PosterIndex(val cards:List<PosterCard>,val links:List<Pair<String,String>>)

internal object FightPosters {
    private val boxing=listOf("https://www.boxingscene.com/schedule","https://www.matchroomboxing.com/events/","https://toprank.com/events/upcoming","https://www.premierboxingchampions.com/events/schedule","https://queensberry.co.uk/pages/events","https://www.goldenboy.com/events/","https://www.dazn.com/en-US/sport/Sport:2x2oqzx60orpoeugkd754ga17","https://www.ifltv.com/new-events-1")
    private val wrestling=listOf("https://www.thesmackdownhotel.com/events-results/","https://www.wwe.com/events","https://www.wwe.com/shows","https://www.allelitewrestling.com/aew-on-ppv","https://tnawrestling.com/events/","https://www.njpw1972.com/schedule/")
    private val mma=listOf("https://www.mmafighting.com/schedule","https://www.mmafighting.com/")
    private val year=Regex("""\b(?:19|20)\d{2}\b""")
    private val number=Regex("""\bufc (\d{2,4})\b""")
    private val reject=Regex("""(?i)(?:headshot|portrait|profile|no[_-]text|background[_-]?default|/athletes?/|/wrestlers/|/interview|/replay|/weigh-in)""")
    private val art=Regex("""(?i)(?:poster|event[-_ ]?art|key[-_ ]?art|official[-_ ]?graphic|match[-_ ]?card)""")
    private val ignored=setOf("fight","night","card","ufc","mma","wwe","aew","boxing","championship","championships","vs","versus","main","event","the","and","bkfc","tna","njpw","live","ppv","at","in")
    private val eventPromotions=Regex("""\b(?:UFC|BKFC|PFL|WWE|AEW|TNA|NJPW)\b""")
    private val datePatterns=listOf("MMMM d, uuuu","MMM d, uuuu","EEEE d MMMM uuuu","EEEE, d MMMM uuuu","d MMMM uuuu","uuuu-MM-dd").map{DateTimeFormatter.ofPattern(it,Locale.US)}
    private val pacific=ZoneId.of("America/Los_Angeles")
    fun group(f:Fight):String {
        val p=(f.promotion+" "+f.title).uppercase(Locale.US)
        return when {
            Regex("""\b(?:WWE|AEW|TNA|NJPW|WRESTLING)\b""").containsMatchIn(p)->"WRESTLING"
            "BKFC" in p || "BARE KNUCKLE" in p->"BKFC"
            Regex("""\bUFC\b""").containsMatchIn(p)->"UFC"
            f.promotion=="Combat Calendar" || ScheduleSports.group(f.promotion)=="Boxing" || "BOXING" in p || "KICKBOXING" in p || f.promotion=="GLORY"->"BOXING"
            else->"MMA"
        }
    }
    fun indexes(f:Fight):List<String> {
        val extra=when(f.promotion.uppercase(Locale.US)){
            "ONE","ONE CHAMPIONSHIP"->listOf("https://www.onefc.com/events/")
            "GLORY"->listOf("https://glorykickboxing.com/watch","https://glorykickboxing.com/news")
            "PFL"->listOf("https://pflmma.com/events")
            "RIZIN"->listOf("https://jp.rizinff.com/")
            else->emptyList()
        }
        return (extra+when(group(f)){
        "UFC"->listOf("https://www.ufc.com/events")+mma
        "BKFC"->listOf("https://www.bkfc.com/events")+mma
        "BOXING"->boxing+RegionalFightPosters.indexes
        "WRESTLING"->wrestling
        else->mma
        }+listOf(search(f))).distinct()
    }
    private fun search(f:Fight):String {
        val main=f.card.firstOrNull{it.section.equals("Main event",true)}?:f.card.singleOrNull()
        val names=main?.let{listOf(it.a.name,it.b.name)}?:f.title.split(Regex("""(?i)\s+vs\.?\s+"""))
        val query=if(names.size==2)names.joinToString(" "){surname(it)} else f.title.take(85)
        return "https://www.bing.com/news/search?format=rss&mkt=en-US&q="+URLEncoder.encode(query+" "+group(f).lowercase(Locale.US),"UTF-8")
    }
    fun document(html:String,url:String)=if(host(url)=="bing.com")Jsoup.parse(html,url,org.jsoup.parser.Parser.xmlParser()) else Jsoup.parse(html,url)
    fun host(url:String)=runCatching{URI(url).takeIf{it.scheme=="https" && it.userInfo==null && it.port in listOf(-1,443)}?.host?.lowercase(Locale.US)?.removePrefix("www.")}.getOrNull()
    private val boutsSplit=Regex("""(?i)\s+(?:vs\.?|versus|v\.)\s+""")
    private val suffixes=setOf("jr","sr","ii","iii","iv")
    private fun surname(name:String)=FightArtworkPolicy.name(name).split(' ').lastOrNull{it !in suffixes}.orEmpty()
    private fun named(f:Fight,s:String):Boolean {
        val text=" "+FightArtworkPolicy.name(s)+" "
        val branded=f.title.substringBefore(':').takeIf{it!=f.title && (f.promotion.equals("PFL",true) || group(f)=="WRESTLING")}
        if(branded!=null){
            val key=FightArtworkPolicy.name(branded)
            if(key.split(' ').any{it !in ignored && it !in setOf("pfl","world","championship","show","series","fight") && it.length>=3} && " $key " in text)return true
        }
        val title=FightArtworkPolicy.name(f.title)
        val ufc=number.find(title)?.value
        if(ufc!=null)return " $ufc " in text && number.find(text)?.value==ufc
        val name=title.split(' ').filter{it.length>=2 && it !in ignored && !year.matches(it)}
        if(name.size>=1 && name.any{it.any(Char::isLetter)} && name.all{" $it " in text})return true
        val main=f.card.firstOrNull{it.section.equals("Main event",true)}?:f.card.singleOrNull()
        val sides=main?.let{listOf(it.a.name,it.b.name)}?:f.title.split(boutsSplit)
        return sides.size==2 && sides.all{side->surname(side).let{it.length>=2 && " $it " in text}}
    }
    private fun objects(x:Any?,depth:Int=0):Sequence<JSONObject> = sequence {
        if(depth>12)return@sequence
        when(x){is JSONObject->{yield(x);for(key in listOf("@graph","mainEntity","itemListElement","item","subEvent"))yieldAll(objects(x.opt(key),depth+1))}
            is JSONArray->for(i in 0 until x.length())yieldAll(objects(x.opt(i),depth+1))}
    }
    private fun structured(doc:Document)=doc.select("script[type=application/ld+json]").asSequence()
        .flatMap{objects(runCatching{JSONTokener(it.data()).nextValue()}.getOrNull())}
        .filter{Regex("""(?:^|\W)(?:SportsEvent|Event)(?:$|\W)""").containsMatchIn(it.optString("@type"))}
    private val isoDay=Regex("""\d{4}-\d{2}-\d{2}""")
    private fun dateMatches(f:Fight,value:String,zone:ZoneId):Boolean {
        val expected=Instant.ofEpochMilli(f.start).atZone(if(f.dateOnly)pacific else zone).toLocalDate()
        val trimmed=value.trim().substringBefore(" | ").trim()
        if(isoDay.matches(trimmed))return trimmed==expected.toString()
        val instant=runCatching{Instant.parse(trimmed)}.getOrNull()?:runCatching{java.time.OffsetDateTime.parse(trimmed).toInstant()}.getOrNull()
        if(instant!=null)return instant.atZone(zone).toLocalDate()==expected
        // Publisher dates are venue-local. An offset-free date is never parsed as midnight UTC.
        val local=Regex("""^([0-9]{4}-[0-9]{2}-[0-9]{2})T""").find(trimmed)?.groupValues?.get(1)
        if(local!=null)return local==expected.toString()
        val label=trimmed.replace(Regex("""(?i)\s+\d{1,2}:\d{2}\s*[AP]M.*$"""),"").trim()
        return datePatterns.any{runCatching{LocalDate.parse(label,it)}.getOrNull()==expected}
    }
    private fun siteZone(site:String?)=when(site){
        "bkfc.com","boxingscene.com","premierboxingchampions.com","allelitewrestling.com"->ZoneId.of("America/New_York")
        "onefc.com"->ZoneId.of("Asia/Bangkok")
        "njpw1972.com","jp.rizinff.com"->ZoneId.of("Asia/Tokyo")
        else->pacific
    }
    private val unsuitable=Regex("""(?i)(?:/fighters?/|/boxers?/|/portraits?/|headshot|avatar|sprite|_head_|-head-|/icons?/|/logos?/|placeholder|[-_]no[-_]text|/belts?/|/flags?/|1x1\.|128x72\.|30x17\.|\.svg(?:[?#]|$))""")
    fun eligibleImage(raw:String):Boolean=FightArtworkPolicy.usable(raw) && host(raw)!=null && !unsuitable.containsMatchIn(raw)
    private fun absolute(base:String,value:String)=runCatching{URI(base).resolve(value.trim().replace(" ","%20")).toASCIIString()}.getOrDefault("")
    private fun imageValues(obj:Any?):List<String> = when(obj){
        is String->listOf(obj)
        is JSONObject->listOf(obj.optString("contentUrl"),obj.optString("url"))
        is JSONArray->(0 until obj.length()).flatMap{imageValues(obj.opt(it))}.sortedBy{link->
            val width=Regex("""[-_](\d{2,4})x\d{2,4}\.""").find(link)?.groupValues?.get(1)?.toIntOrNull()
            when{width==null->100; width in 700..2000->kotlin.math.abs(1400-width);else->4000+kotlin.math.abs(1400-width)}
        }
        else->emptyList()
    }
    private fun imageUrls(node:Element):List<String>{
        val srcset=node.attr("data-srcset").ifBlank{node.attr("srcset")}
        val sizes=srcset.split(',').mapNotNull{value->
            val url=value.trim().substringBefore(' ')
            if(url.isBlank())null else absolute(node.baseUri(),url) to value.trim().substringAfterLast(' ').removeSuffix("w").toIntOrNull()
        }.sortedBy{it.second?.let{w->if(w in 700..2000) 2000-w else 10000+kotlin.math.abs(1280-w)}?:12000}
        return (listOf("data-src","data-lazy-src","data-original").map(node::absUrl)+sizes.map{it.first}+node.absUrl("src")).filter(::eligibleImage).distinct()
    }
    /** The normalized index is small enough to share across visible events. No full DOM is retained. */
    fun index(doc:Document):PosterIndex{
        val base=doc.location();val site=host(base);val zone=siteZone(site)
        val cards=mutableListOf<PosterCard>()
        if(site=="ifltv.com")cards+=IflEventPosters.cards(doc)
        cards+=RegionalFightPosters.cards(doc)
        if(site=="bing.com"){
            val linked=doc.select("item").mapNotNull{item->
                val title=item.selectFirst("title")?.text().orEmpty()
                val raw=item.selectFirst("link")?.text().orEmpty()
                val link=runCatching{
                    val uri=URI(raw)
                    if(uri.host?.removePrefix("www.")=="bing.com" && uri.path.endsWith("/apiclick.aspx"))
                        uri.rawQuery.split('&').firstOrNull{it.startsWith("url=")}?.substringAfter('=')?.let{URLDecoder.decode(it,"UTF-8")}
                    else raw
                }.getOrNull().orEmpty()
                if(host(link)!=null && !reject.containsMatchIn(link) && title.isNotBlank())title to link else null
            }
            return PosterIndex(emptyList(),linked)
        }
        for(obj in structured(doc)){
            val title=obj.optString("name");val date=obj.optString("startDate")
            if(title.isBlank() || date.isBlank())continue
            val page=absolute(base,obj.optString("url").ifBlank{base})
            if(host(page)!=site)continue
            val images=imageValues(obj.opt("image")).map{absolute(base,it)}.filter(::eligibleImage)
            cards+=PosterCard(title,listOf(date),page,images,zone)
        }
        val selector=when(site){
            "boxingscene.com"->".card:has(a[href*=/events/])"
            "queensberry.co.uk"->".upcoming-events-blocks"
            "onefc.com"->".simple-post-card, .box-post-event"
            "ufc.com"->".c-card-event--result"
            "allelitewrestling.com"->"article.event-card"
            "bkfc.com"->".hero-slider_slide,.event-slide_link"
            "thesmackdownhotel.com"->".items-row"
            "glorykickboxing.com"->".events .card"
            else->""
        }
        if(selector.isNotEmpty())for(row in doc.select(selector)){
            val a=row.selectFirst(".upcoming-first-btn a, a[href*=/events/], a[href*=/event/], a[href*=/events-results/], a.title, a[href*=/pages/]")?:continue
            val page=a.absUrl("href");if(host(page)!=site)continue
            val dates=mutableListOf<String>()
            row.select("time[datetime]").forEach{dates+=it.attr("datetime")}
            row.select("[data-main-card-timestamp],[data-timestamp]").forEach{n->
                n.attr("data-main-card-timestamp").ifBlank{n.attr("data-timestamp")}.toLongOrNull()?.let{if(it in 1000000000..5000000000L)dates+=Instant.ofEpochSecond(it).toString()}
            }
            // Extract a complete date from this event's row only.
            dates+=Regex("""(?i)\b(?:[A-Za-z]{3,9},? )?(?:[A-Za-z]{3,9} \d{1,2}, \d{4}|\d{1,2} [A-Za-z]{3,9} \d{4})\b""").findAll(row.text()).map{it.value.substringAfter(", ").takeIf{_->it.value.substringBefore(", ").length in 3..9 && !it.value.substringBefore(", ").contains(' ')}?:it.value}.toList()
            val media=row.selectFirst(".upcoming-events-image img, .event-card__image, img[alt*=poster], img:not([src$=.svg])")?:continue
            val title=listOf(a.attr("title"),row.select("h2,h3,.hero_heading,.item-title").text(),media.attr("alt"),page.substringAfterLast('/')).joinToString(" ")
            val images=imageUrls(media)
            cards+=PosterCard(title,dates,page,images,zone)
        }
        val links=doc.select("a[href]").mapNotNull{a->
            val url=a.absUrl("href").substringBefore('#')
            if(url.isBlank() || host(url)!=site || url==base || reject.containsMatchIn(url))null else{
                val name=listOf(a.text(),a.attr("title"),a.selectFirst("img")?.attr("alt").orEmpty(),url.trimEnd('/').substringAfterLast('/')).joinToString(" ")
                name to url
            }
        }.distinct()
        return PosterIndex(cards,links)
    }
    fun directory(f:Fight,data:PosterIndex)=data.cards.filter{named(f,it.name) && it.date.any{d->dateMatches(f,d,it.zone)} && it.images.isNotEmpty()}
        .map{PosterListing(it.images.first(),emptyList(),it.images.drop(1),it.page)}
    fun directory(f:Fight,doc:Document)=directory(f,index(doc))
    fun links(f:Fight,data:PosterIndex)=data.links.asSequence().filter{named(f,it.first)}.map{it.second}.distinct().take(4).toList()
    fun links(f:Fight,doc:Document)=links(f,index(doc))
    private val englishDate=Regex("""(?i)\b(?:January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\.?\s+\d{1,2}(?:st|nd|rd|th)?(?:,?\s+20\d{2})?\b""")
    private fun publishedDates(text:String,f:Fight):List<String>{
        val today=Instant.now().atZone(pacific).toLocalDate()
        return englishDate.findAll(text).mapNotNull{hit->
            var value=hit.value.replace(Regex("""(?i)(?<=\d)(st|nd|rd|th)\b"""),"").replace(".","")
            if(!year.containsMatchIn(value)){
                val day=Instant.ofEpochMilli(f.start).atZone(pacific).toLocalDate()
                // A yearless announcement can identify only an imminent calendar date.
                if(day<today || day>today.plusDays(90))return@mapNotNull null
                value+=", "+day.year
            }else value=value.replace(Regex("""(\d) (20\d{2})$"""),"$1, $2")
            value
        }.toList()
    }
    private fun sides(names:List<String>,section:String,weight:String=""):Bout? {
        if(names.size!=2 || names.any{it.isBlank() || it.equals("TBA",true)})return null
        return Bout(names.joinToString("|"),Side(names[0],""),Side(names[1],""),section,weight,"","")
    }
    fun merge(existing:List<Bout>,extra:List<Bout>):List<Bout> =(existing+extra).distinctBy{b->
        listOf(FightArtworkPolicy.name(b.a.name),FightArtworkPolicy.name(b.b.name)).sorted()
    }
    fun parse(f:Fight,url:String,html:String):PosterListing? =parse(f,url,html,false)
    fun parse(f:Fight,url:String,html:String,discovered:Boolean):PosterListing? {
        val site=host(url)?:return null
        if((!discovered && indexes(f).none{host(it)==site}) || reject.containsMatchIn(url))return null
        val doc=Jsoup.parse(html,url)
        val h=doc.selectFirst("h1")?.text().orEmpty()
        val boxingBouts=if(site=="matchroomboxing.com")PromotionSchedules.boxingCard(doc) else emptyList()
        val billed=boxingBouts.any{named(f,it.a.name+" vs "+it.b.name)}
        val structured=structured(doc).firstOrNull{named(f,it.optString("name"))}
        val headline=listOf(h,doc.title(),doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty(),structured?.optString("name").orEmpty(),doc.selectFirst(".c-hero__headline.is-large-text")?.text().orEmpty()).joinToString(" ")
        if(!named(f,headline) && !billed)return null
        val promoted=eventPromotions.find(f.promotion.uppercase())?.value
        val observed=eventPromotions.findAll(headline.uppercase()).map{it.value}.toSet()
        if(promoted!=null && observed.isNotEmpty() && promoted !in observed)return null
        if(number.containsMatchIn(FightArtworkPolicy.name(f.title))){
            val main=f.card.firstOrNull{it.section.equals("Main event",true)}
            val opponents=main?.let{listOf(it.a,it.b)}.orEmpty()
            val names=FightArtworkPolicy.name(headline+" "+doc.selectFirst(".c-hero__headline.is-large-text")?.text().orEmpty())
            if(opponents.isNotEmpty() && opponents.any{FightArtworkPolicy.name(it.name).substringAfterLast(' ') !in names})return null
        }
        if(group(f)=="WRESTLING"){
            val promo=Regex("""\b(?:WWE|AEW|TNA|NJPW)\b""").find(f.promotion.uppercase())?.value
            if(promo!=null && promo !in headline.uppercase() && site!=mapOf("WWE" to "wwe.com","AEW" to "allelitewrestling.com","TNA" to "tnawrestling.com","NJPW" to "njpw1972.com")[promo])return null
        }
        val location=doc.selectFirst(".page-header .date-location")?.text().orEmpty()
        val zone=when{location.contains("Perth",true)->ZoneId.of("Australia/Perth");location.contains("Japan",true)->ZoneId.of("Asia/Tokyo");else->siteZone(site)}
        val stamp=doc.selectFirst(".c-hero [data-timestamp], .c-hero__headline-suffix [data-timestamp], .c-hero__headline-suffix[data-timestamp]")?.attr("data-timestamp")?.toLongOrNull()
        val values=listOfNotNull(structured?.optString("startDate"),stamp?.let{Instant.ofEpochSecond(it).toString()},location,
            doc.selectFirst(".single-event-hero .date, header [data-event-date-est], .event-date, [itemprop=startDate], .event-detail time[datetime], .event-card time[datetime], time[datetime]")?.let{it.attr("datetime").ifBlank{it.attr("content")}.ifBlank{it.text()}})
        // News publication timestamps alone cannot establish the event date.
        val official=indexes(f).any{host(it)==site} && site!="bing.com"
        val path=URI(url).path.orEmpty()
        val eventPage=path.startsWith("/events/") || path.startsWith("/event/") || path.startsWith("/events-results/") || path.startsWith("/fight-card/")
        val article=!official || "/news/" in path || !eventPage && doc.selectFirst("meta[property=og:type]")?.attr("content").equals("article",true)
        val eventContext=doc.select("article p,main p,.entry-content p,figure figcaption").asSequence().map{it.text()}.filter{
            named(f,it) || art.containsMatchIn(it) || Regex("""(?i)\b(?:takes place|held on|scheduled for|set for|fight card|bout on|face off|square off)\b""").containsMatchIn(it)
        }.joinToString(" ")
        val articleDates=publishedDates(eventContext,f)
        if((if(article) listOfNotNull(structured?.optString("startDate"))+articleDates else values+articleDates).none{dateMatches(f,it,zone)})return null
        val bouts=mutableListOf<Bout>()
        for(item in objects(structured?.opt("subEvent"))){
            val names=item.optString("name").split(Regex("""(?i)\s+(?:vs\.?|versus)\s+"""))
            sides(names,"Fight card")?.let(bouts::add)
        }
        if(site=="ufc.com")doc.select(".c-listing-fight__names-row").forEach{row->sides(row.select(".c-listing-fight__corner-name").eachText(),"Fight card")?.let(bouts::add)}
        if(site=="bkfc.com")bouts+=PromotionSchedules.bkfcCard(doc)
        if(site=="matchroomboxing.com")bouts+=PromotionSchedules.boxingCard(doc)
        if(site=="onefc.com")bouts+=PromotionSchedules.oneCard(doc)
        for(row in doc.select(".match-wrestlers")){
            val names=row.select(".winning-side,.losing-side").map{it.select(".wrestler-name").eachText().joinToString(" & ")}
            sides(names,"Match card",row.parent()?.selectFirst(".match-header h3")?.text().orEmpty())?.let(bouts::add)
        }
        for(row in doc.select(".fight-card tr,.fight-card__bout,.bout-card,.fightcard-bout,.fighter-result-info-flex")){
            val names=row.select(".fighter-name,.boxer-name,[itemprop=competitor],.fighter-result-info-image-content h3").map{it.ownText().ifBlank{it.text()}}
            sides(names,"Fight card")?.let(bouts::add)
        }
        val candidates=sequence {
            for(node in doc.select("source[srcset],img[src],img[data-src]")){
                val link=if(node.tagName()=="source")node.attr("srcset").substringBefore(" ") else node.absUrl("data-src").ifBlank{node.absUrl("src")}
                val caption=node.attr("alt")+" "+node.className()
                val primary=node.parents().any{it.tagName()=="header" || it.classNames().any{c->c.contains("hero")}}
                if(art.containsMatchIn(link+" "+caption) && (named(f,link+" "+caption) || primary))yield(link)
            }
            val og=doc.selectFirst("meta[property=og:image]")?.absUrl("content").orEmpty()
            if(art.containsMatchIn(og) || site=="thesmackdownhotel.com" && "/images/wrestling/events/" in og && named(f,og.substringAfterLast('/')))yield(og)
            if(site=="matchroomboxing.com" && billed){
                // Matchroom displays the same jointly billed promotional composition both in
                // its event listing and behind the two separately marked-up participant portraits.
                for(el in doc.select(".single-event-hero .background-image img"))for(link in imageUrls(el))yield(link)
            }
            if(site=="allelitewrestling.com" && "/events/" in url && doc.selectFirst("time[datetime]")!=null){
                for(node in doc.select("img.event__image"))if(named(f,node.attr("alt")))for(link in imageUrls(node))yield(link)
                yield(og)
            }
            if(site=="wwe.com" && url.contains("/event/") && named(f,headline)){
                for(node in doc.select(".event-promo-hero img"))for(link in imageUrls(node))yield(link)
            }
            if(site=="wwe.com" && url.contains("/event/") && named(f,og+" "+doc.selectFirst("meta[property=og:image:alt]")?.attr("content").orEmpty()))yield(og)
            if(article && art.containsMatchIn(headline) && named(f,headline) && articleDates.isNotEmpty()){
                for(node in doc.select("article figure img,main figure img")){
                    val caption=node.attr("alt")+" "+node.parent()?.parent()?.selectFirst("figcaption")?.text().orEmpty()
                    if(art.containsMatchIn(caption))for(link in imageUrls(node))yield(link)
                }
                if(art.containsMatchIn(og))yield(og)
            }
            for(link in imageValues(structured?.opt("image")))yield(absolute(url,link))
            // A hero background alone may be an empty arena or two separate portraits.
            // Accept dedicated event-poster assets on the verified detail page.
            for(node in doc.select("img[alt*=poster],img[class*=poster],.event-poster img,.event-artwork img"))
                if(named(f,node.attr("alt")) || node.parents().any{it.className().contains("event-poster") || it.className().contains("event-artwork")})for(link in imageUrls(node))yield(link)
            if(!article && (site=="bkfc.com" && named(f,og) || (site=="boxingscene.com" || site=="onefc.com" || site=="queensberry.co.uk") && (named(f,og) || art.containsMatchIn(og))))yield(og)
        }
        val posters=candidates.map{absolute(url,it)}.filter(::eligibleImage).distinct().toList()
        return PosterListing(posters.firstOrNull().orEmpty(),merge(emptyList(),bouts),posters.drop(1),url)
    }
}
