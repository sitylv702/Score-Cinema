package com.niteowltv.player

import java.util.Locale

/** Conservative, source-local guide identity and schedule rules shared by every guide consumer. */
internal object GuideMatching {
    private val punctuation=Regex("[^\\p{L}\\p{N}+]+")
    private val spaces=Regex("\\s+")
    private val quality=Regex("\\b(?:1080[pi]?|720p|2160p|uhd|fhd|hd|sd|4k|raw|(?:30|50|60)\\s*fps|hevc|h265)\\b")
    private val countryPrefix=Regex("^(US|USA|UK|GB|CA|CAN|AU|AUS|NZ|DE|FR|ES|MX|BR|IN|IT|IE)\\s*[:|]\\s*",RegexOption.IGNORE_CASE)
    private val countrySuffix=Regex("(?:[. _]|[\\[(])(US|USA|UK|GB|CA|CAN|AU|AUS|NZ|DE|FR|ES|MX|BR|IN|IT|IE)[\\])]?$",RegexOption.IGNORE_CASE)
    private val countryTagSuffix=Regex("(?:[._]|[\\[(])(US|USA|UK|GB|CA|CAN|AU|AUS|NZ|DE|FR|ES|MX|BR|IN|IT|IE)[\\])]?$",RegexOption.IGNORE_CASE)
    private val region=Regex("\\b(east|eastern|west|pacific)\\b",RegexOption.IGNORE_CASE)
    private val stationCode=Regex("\\b[kw][a-z]{2,3}\\b")
    private val commonWords=setOf("west","kids","world","work","wide","with","will","wild","wars","week","walk","when","what","kingdom","know")
    private val delay=Regex("\\+\\s*(\\d{1,2})\\b")
    private val placeholders=setOf("no listing available","no listings available","no information available",
        "no program information","no programme information","no epg data","no epg available",
        "no program available","no programme available","to be announced","tba")

    fun name(raw:String):String {
        if(raw.isEmpty())return ""
        val untagged=countrySuffix.replace(countryPrefix.replace(raw.trim(),""),"")
        return quality.replace(punctuation.replace(untagged.lowercase(Locale.ROOT)," ")," ")
            .trim().replace(spaces," ")
    }

    fun callsigns(raw:String,verified:Set<String>?):Set<String> = codes(name(raw),verified)
    private fun codes(clean:String,verified:Set<String>?)=stationCode.findAll(clean)
        .map{it.value}.filter{it !in commonWords && (verified==null || it.uppercase(Locale.US) in verified)}.toSet()

    fun aliases(raw:String,verified:Set<String>?):List<String> {
        val clean=name(raw)
        if(clean.isBlank())return emptyList()
        val extra=codes(clean,verified)
        return if(extra.isEmpty() || (extra.size==1 && clean in extra))listOf(clean)
            else (listOf(clean)+extra).distinct()
    }

    private fun country(value:String,structuredOnly:Boolean=false):String? {
        val code=(countryPrefix.find(value.trim())?.groupValues?.get(1)
            ?:(if(structuredOnly)countryTagSuffix else countrySuffix).find(value.trim())?.groupValues?.get(1))?.uppercase(Locale.ROOT)?:return null
        return when(code){"USA"->"US";"GB"->"UK";"CAN"->"CA";"AUS"->"AU";else->code}
    }
    private fun countries(values:List<String>):Set<String> {
        // Explicit feed IDs and structured tags outrank bare place suffixes such as Los Angeles CA.
        val explicit=values.mapNotNull{country(it,true)}.toSet()
        return explicit.ifEmpty{values.mapNotNull{country(it)}.toSet()}
    }
    private fun regions(values:List<String>)=values.flatMap{region.findAll(punctuation.replace(it," ")).map{m->
        when(m.value.lowercase(Locale.ROOT)){"east","eastern"->"east";else->"west"}
    }.toList()}.toSet()

    /** Only reject explicit contradictions; unknown regions are never invented or inferred from IP. */
    fun compatible(station:Station,xmlId:String,labels:List<String>,verified:Set<String>?=null,includeStationId:Boolean=true):Boolean {
        val requested=listOf(station.name,station.guideName)+if(includeStationId)listOf(station.id) else emptyList()
        val supplied=listOf(xmlId)+labels
        val leftRegion=regions(requested);val rightRegion=regions(supplied)
        if(leftRegion.isNotEmpty() && rightRegion.isNotEmpty() && leftRegion!=rightRegion)return false
        // A playlist category describes organization, not the country of every feed it contains.
        val leftCountries=countries(requested)
        val rightCountries=countries(supplied)
        if(leftCountries.isNotEmpty() && rightCountries.isNotEmpty() && leftCountries!=rightCountries)return false
        val leftCalls=requested.flatMap{callsigns(it,verified)}.toSet()
        val rightCalls=supplied.flatMap{callsigns(it,verified)}.toSet()
        if(leftCalls.isNotEmpty() && rightCalls.isNotEmpty() && leftCalls.intersect(rightCalls).isEmpty())return false
        val leftDelays=requested.flatMap{delay.findAll(it).map{m->m.groupValues[1].toInt()}.toList()}.toSet()
        val rightDelays=supplied.flatMap{delay.findAll(it).map{m->m.groupValues[1].toInt()}.toList()}.toSet()
        if(leftDelays!=rightDelays && (leftDelays.isNotEmpty() || rightDelays.isNotEmpty()))return false
        return true
    }

    /** Keep broadcast times; combine exact duplicates and omit connected contradictory overlaps. */
    fun normalize(events:List<Show>):List<Show> {
        if(events.isEmpty())return emptyList()
        data class Key(val start:Long,val end:Long,val title:String)
        val unique=LinkedHashMap<Key,Show>()
        for(event in events){
            val title=event.title.trim().replace(spaces," ").lowercase(Locale.ROOT)
            if(event.start<=0 || event.end<=event.start || title.isEmpty() || title in placeholders)continue
            val key=Key(event.start,event.end,title)
            val previous=unique[key]
            unique[key]=if(previous==null)event else previous.copy(
                description=if(event.description.length>previous.description.length)event.description else previous.description,
                category=if(previous.category.isBlank())event.category else previous.category,
                art=previous.art.ifBlank{event.art})
        }
        val ordered=unique.values.sortedWith(compareBy<Show>{it.start}.thenBy{it.end})
        val result=ArrayList<Show>(ordered.size)
        var at=0
        while(at<ordered.size){
            var after=at+1;var end=ordered[at].end
            while(after<ordered.size && ordered[after].start<end){end=maxOf(end,ordered[after].end);after++}
            if(after==at+1)result.add(ordered[at])
            at=after
        }
        return result
    }
}
