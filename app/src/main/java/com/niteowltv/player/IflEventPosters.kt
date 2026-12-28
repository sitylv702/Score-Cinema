package com.niteowltv.player

import org.jsoup.nodes.Document
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.util.Locale

/** The monthly fight schedule puts a dated bout list and its own card art in the same element. */
internal object IflEventPosters {
    private val monthNames=Month.values().joinToString("|"){it.name}
    private val monthHeading=Regex("""(?i)\b($monthNames)\s+(20\d{2})\b""")
    private val dayLine=Regex("""(?i)\b(\d{1,2})(?:st|nd|rd|th)?\s+($monthNames)\b""")
    private val records=Regex("""\s*\(\d+[\d\s,-]*\)""")
    private val versus=Regex("""(?i)\s+(?:vs\.?|versus|v\.)\s+""")
    private val venueZones=mapOf(
        "Perth" to "Australia/Perth","Gold Coast" to "Australia/Brisbane","Sydney" to "Australia/Sydney",
        "Ekaterinburg" to "Asia/Yekaterinburg","Monaco" to "Europe/Monaco","Ghana" to "Africa/Accra",
        "Las Vegas" to "America/Los_Angeles","San Francisco" to "America/Los_Angeles",
        "Atlanta" to "America/New_York","New York" to "America/New_York","Orlando" to "America/New_York"
    )
    fun cards(doc:Document):List<PosterCard>{
        val result=mutableListOf<PosterCard>()
        var month=""
        var year=0
        for(node in doc.select("h1,li.list-item")){
            if(node.tagName()=="h1"){
                val match=monthHeading.find(node.text())?:continue
                month=match.groupValues[1].uppercase(Locale.US);year=match.groupValues[2].toInt()
                continue
            }
            val lines=node.select(".list-item-content__description p").map{it.text().trim()}.filter{it.isNotBlank()}
            val dateline=lines.firstOrNull()?:continue
            val day=dayLine.find(dateline)?:continue
            if(!day.groupValues[2].equals(month,true))continue
            val date=runCatching{LocalDate.of(year,Month.valueOf(month),day.groupValues[1].toInt())}.getOrNull()?:continue
            val headline=node.selectFirst(".list-item-content__title")?.text()?.trim().orEmpty()
            val art=node.selectFirst(".list-item-media img")?:continue
            if(headline.isEmpty() || !art.attr("alt").trim().equals(headline,true))continue
            val url=art.absUrl("data-src").ifBlank{art.absUrl("src")}
            if(!url.startsWith("https://images.squarespace-cdn.com/") || !FightArtworkPolicy.usable(url))continue
            val zone=ZoneId.of(venueZones.entries.firstOrNull{dateline.contains(it.key,true)}?.value?:"Europe/London")
            for(line in lines.drop(1)){
                val matchup=records.replace(line,"").substringBefore(" - ").trim()
                val pair=matchup.split(versus)
                if(pair.size!=2 || pair.any{it.isBlank() || it.equals("TBA",true) || it.equals("TBD",true)})continue
                result+=PosterCard(matchup,listOf(date.toString()),doc.location(),listOf(url),zone)
            }
        }
        return result
    }
}
