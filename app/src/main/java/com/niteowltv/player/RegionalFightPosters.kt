package com.niteowltv.player

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Original promoter artwork and, where a promoter omits individual bout names, an independently dated fight bill. */
internal object RegionalFightPosters {
    private const val misfits="https://misfitsinc.shop/blogs/misfits-boxing"
    private const val brazil="https://boxepelavida.com.br/"
    private const val bills="https://schedule.fightnews.com/"
    val indexes=listOf(misfits)
    private val pacific=ZoneId.of("America/Los_Angeles")
    private val saoPaulo=ZoneId.of("America/Sao_Paulo")
    private val fullYear=Regex("""\b20\d{2}\b""")
    private val brDate=DateTimeFormatter.ofPattern("dd/MM/uuuu",Locale.ROOT)
    private val usDate=DateTimeFormatter.ofPattern("MMM d uuuu",Locale.US)

    fun cards(doc:Document):List<PosterCard>{
        if(doc.location().trimEnd('/')!=misfits)return emptyList()
        return doc.select("main .t4s-image-text").mapNotNull { row->
            val title=row.selectFirst(".t4s-image-text-heading")?.text().orEmpty()
            if(!title.contains(Regex("""(?i)\bvs\.?\s""")))return@mapNotNull null
            val year=fullYear.findAll(row.text()).map{it.value}.distinct().singleOrNull()?:return@mapNotNull null
            val dateText=row.selectFirst(".t4s-image-text-subheading")?.text()?.lowercase(Locale.US)?.replaceFirstChar{it.uppercase()}?:return@mapNotNull null
            val day=runCatching{LocalDate.parse("$dateText $year",usDate)}.getOrNull()?:return@mapNotNull null
            val image=row.selectFirst("img[data-src]")?.absUrl("data-src").orEmpty()
            if(!image.startsWith("https://misfitsinc.shop/cdn/shop/"))return@mapNotNull null
            // Shopify publishes width=1 for its own lazy loader; removing that transform retrieves the original photograph.
            val url=image.replace(Regex("""([?&])width=1(?:&|$)""")){if(it.value.endsWith("&"))it.groupValues[1] else ""}.trimEnd('?','&')
            val zone=when {
                row.text().contains("Nashville",true)->ZoneId.of("America/Chicago")
                row.text().contains("London",true) || row.text().contains("Manchester",true)->ZoneId.of("Europe/London")
                else->pacific
            }
            PosterCard(title,listOf(day.toString()),misfits,listOf(url),zone)
        }
    }
    private fun words(s:String)=Normalizer.normalize(s,Normalizer.Form.NFD).replace(Regex("""\p{M}+"""),"")
        .lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+")," ").trim()
    private fun name(s:String)=words(s).replace(Regex("""\b(?:jr|sr)\b"""),"").trim()
    private fun fightNames(f:Fight):List<String>{
        val main=f.card.firstOrNull{it.section.equals("Main event",true)}?:f.card.singleOrNull()
        return if(main!=null)listOf(name(main.a.name),name(main.b.name)) else f.title.split(Regex("""(?i)\s+vs\.?\s+""")).map(::name)
    }
    private fun listed(h:Element,names:List<String>):Boolean{
        val separated=h.clone().apply{select("span.fight-vs").forEach{it.text(" vs ")}}.text()
        val title=" "+name(separated.replace(Regex("""\([^)]*\)""")," "))+" "
        return names.size==2 && names.distinct().size==2 && names.all{it.length>=5 && " $it " in title}
    }
    suspend fun cross(f:Fight,document:suspend(String)->Document?):List<PosterListing>{
        if(words(f.venue).split(' ').none{it in setOf("paulo","pablo","sorocaba","brazil","brasil")})return emptyList()
        val key=fightNames(f)
        val expected=Instant.ofEpochMilli(f.start).atZone(if(f.dateOnly)pacific else saoPaulo).toLocalDate()
        val listings=document(bills)?:return emptyList()
        val venues=listings.select("section.fight-card-row").mapNotNull{ card->
            val matching=card.select("article.schedule-card[data-start]").any{bout->
                val actual=runCatching{Instant.parse(bout.attr("data-start")).atZone(saoPaulo).toLocalDate()}.getOrNull()
                actual==expected && bout.selectFirst("h3")?.let{listed(it,key)}==true
            }
            if(!matching)return@mapNotNull null
            val parts=card.selectFirst(".fight-card-row__header small")?.text()?.split(',')?.map(::words).orEmpty()
            // Country, a state or a city alone cannot prove that two sources refer to the same arena and event.
            if(parts.size<3 || parts[0].length<12 || parts[1].length<4)return@mapNotNull null
            parts[0] to parts[1]
        }
        if(venues.isEmpty())return emptyList()
        val doc=document(brazil)?:return emptyList()
        return doc.select("a.event-card").mapNotNull{ card->
            val day=card.select("span").firstNotNullOfOrNull{span->runCatching{LocalDate.parse(span.ownText(),brDate)}.getOrNull()}
            if(day!=expected)return@mapNotNull null
            val text=" "+words(card.text())+" "
            if(venues.none{(arena,city)->" $arena " in text && " $city " in text})return@mapNotNull null
            val url=card.selectFirst(".event-card-cover img")?.absUrl("src").orEmpty()
            val detail=card.absUrl("href")
            if(!url.startsWith(brazil+"uploads/event-covers/") || !detail.startsWith(brazil+"evento/"))return@mapNotNull null
            PosterListing(url,emptyList(),page=detail)
        }.distinctBy{it.page}.takeIf{it.size==1}.orEmpty()
    }
}
