package com.niteowltv.player

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.InterruptedIOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal object GuideReader {
    val vegas get() = TimeZone.getTimeZone("America/Los_Angeles")
    private val timestamp = Regex("(\\d{12}(?:\\d{2})?)\\s*(Z|UTC|GMT|[PMCE][DS]T|[+-]\\d{2}(?::?\\d{2})?)?",RegexOption.IGNORE_CASE)
    private val namedZones=mapOf("PST" to "-0800","PDT" to "-0700","MST" to "-0700","MDT" to "-0600",
        "CST" to "-0600","CDT" to "-0500","EST" to "-0500","EDT" to "-0400","UTC" to "+0000","GMT" to "+0000")

    data class Options(
        val manualIds:Map<String,String> = emptyMap(),
        val offsetsMinutes:Map<String,Int> = emptyMap(),
        val globalOffsetMinutes:Int = 0,
        val matchNames:Boolean = true,
        val trustIds:Boolean = true
    )
    class Report {
        val channels:MutableMap<String,List<String>> = LinkedHashMap()
        val matches:MutableMap<String,String> = LinkedHashMap()
        val methods:MutableMap<String,String> = LinkedHashMap()
        val issues:MutableMap<String,String> = LinkedHashMap()
        /** All programme elements in a complete response, including unrelated channels. */
        var programsSeen:Int=0
        /** Programme elements considered for requested IDs/names, before date/title validation. */
        var relevantPrograms:Int=0
        /** Normalized emitted rows, once per matched XMLTV ID/time correction, not per stream. */
        var usablePrograms:Int=0
        var directory:java.io.File?=null
        var active:()->Boolean={true}
        var progress:(Int)->Unit={}
    }


    fun parse(input:InputStream,channels:List<Station>,now:Long=System.currentTimeMillis(),
        parser:XmlPullParser=Xml.newPullParser(),identities:MutableMap<String,String>?=null,
        verified:Set<String>?=null,options:Options=Options(),report:Report?=null):Map<String,List<Show>> {
        val formatter=SimpleDateFormat("yyyyMMddHHmmss Z",Locale.US).apply{isLenient=false}
        val parsedTimes=object:LinkedHashMap<String,Long>(1024,.75f,true){
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Long>?)=size>4096
        }
        fun instant(raw:String?):Long {
            if(raw==null)return 0L
            parsedTimes[raw]?.let{return it}
            val match=timestamp.matchEntire(raw.trim())?:return 0
            val digits=match.groupValues[1].padEnd(14,'0')
            val zone=match.groupValues[2].replace(":","").let{
                // XMLTV defines absent timezone as UTC. Pacific conversion is display-only.
                if(it.isEmpty()||it.equals("Z",true)) "+0000"
                else namedZones[it.uppercase(Locale.US)]?:if(it.length==3)it+"00" else it
            }
            if(zone.length!=5 || zone.substring(1,3).toIntOrNull() !in 0..23 || zone.substring(3).toIntOrNull() !in 0..59)return 0
            return runCatching{formatter.parse("$digits $zone")!!.time}.getOrDefault(0).also{parsedTimes[raw]=it}
        }
        fun stationNames(station:Station)=listOf(station.name,station.guideName)+if(options.trustIds)listOf(station.id) else emptyList()
        val explicitIds=(options.manualIds.values+if(options.trustIds)channels.map{it.id} else emptyList())
            .map{it.trim()}.filter{it.isNotEmpty()}.toSet()
        val requestedFolded=explicitIds.map{it.lowercase(Locale.ROOT)}.toSet()
        // The two matching passes use identical names and verified codes for this import.
        // Keep the memo local so a new provider or verification set always starts fresh.
        val names=HashMap<String,List<String>>()
        fun namesFor(raw:String):List<String>{
            if(raw.isEmpty())return emptyList()
            names[raw]?.let{return it}
            val result=GuideMatching.aliases(raw,verified)
            if(names.size<32768 && raw.length<=256)names[raw]=result
            return result
        }
        val knownNames=if(options.matchNames)buildSet<String>{for(st in channels)for(n in stationNames(st))addAll(namesFor(n))} else emptySet()
        val aliases=HashMap<String,MutableSet<String>>()
        val relevant=explicitIds.toMutableSet()
        val relevantFolded=requestedFolded.toMutableSet()
        val displayNames=LinkedHashMap<String,MutableList<String>>()
        val declaredIds=LinkedHashSet<String>()
        val observedIds=LinkedHashSet<String>()
        fun markRelevant(xmlId:String){relevant.add(xmlId);relevantFolded.add(xmlId.lowercase(Locale.ROOT))}
        fun alias(value:String,xmlId:String){
            if(options.matchNames)for(normalized in namesFor(value))if(normalized in knownNames){
                aliases.getOrPut(normalized){LinkedHashSet()}.add(xmlId);markRelevant(xmlId)
            }
        }
        fun record(xmlId:String,declared:Boolean=false){
            if(xmlId.isEmpty())return
            if(declared)declaredIds.add(xmlId)
            if(!observedIds.add(xmlId))return
            if(xmlId.lowercase(Locale.ROOT) in requestedFolded)markRelevant(xmlId)
            if(options.trustIds)alias(xmlId,xmlId)
        }
        parser.setInput(input,null)
        var channel="";var program="";var title="";var category="";var artwork="";var description=""
        var start=0L;var stop=0L;var missingStop=false;var count=0;var rootSeen=false
        var rootClosed=false
        var programsSeen=0;var relevantPrograms=0;var usablePrograms=0
        GuidePages.Stage(report?.directory).use{stage->
        fun ensureActive(){
            if(Thread.currentThread().isInterrupted || report?.active?.invoke()==false)
                throw InterruptedIOException("Guide read interrupted")
        }
        while(parser.eventType!=XmlPullParser.END_DOCUMENT){
            if(++count%1024==0)ensureActive()
            require(!(rootClosed && parser.eventType==XmlPullParser.START_TAG)){"Unexpected content after XMLTV guide"}
            if(parser.eventType==XmlPullParser.START_TAG && !rootSeen){
                require(parser.name=="tv"){"Expected an XMLTV guide"};rootSeen=true
            }
            if(parser.eventType==XmlPullParser.START_TAG)when(parser.name){
                "channel"->{channel=parser.getAttributeValue(null,"id").orEmpty().trim();record(channel,true)}
                "display-name"->if(channel.isNotEmpty()){
                    val value=parser.nextText().take(256);alias(value,channel)
                    displayNames.getOrPut(channel){ArrayList()}.let{if(it.size<8 && value !in it)it.add(value)}
                }
                "programme"->{
                    programsSeen++
                    if(programsSeen%8192==0)report?.progress?.invoke(programsSeen)
                    program=parser.getAttributeValue(null,"channel").orEmpty().trim()
                    // Some providers omit <channel> records but use valid exact IDs on programmes.
                    record(program)
                    title="";category="";description="";artwork="";start=0;stop=0;missingStop=false
                    if(program in relevant || (program.lowercase(Locale.ROOT) in relevantFolded && relevant.add(program))){
                        relevantPrograms++
                        start=instant(parser.getAttributeValue(null,"start"))
                        val rawStop=parser.getAttributeValue(null,"stop")
                        missingStop=rawStop==null || rawStop.isBlank()
                        stop=instant(rawStop)
                        // An explicit invalid stop is not an invitation to invent a duration.
                        if(!missingStop && stop<=start)start=0
                    }
                }
                "title"->if(start>0 && title.isEmpty())title=parser.nextText().take(16000)
                "icon"->if(start>0 && artwork.isEmpty())artwork=parser.getAttributeValue(null,"src").orEmpty().takeIf{it.startsWith("https://")}.orEmpty().take(16000)
                "desc"->if(start>0 && description.isEmpty())description=parser.nextText().take(16000)
                "category"->if(start>0)category=(category+" "+parser.nextText()).take(16000)
            }
            if(parser.eventType==XmlPullParser.END_TAG)when(parser.name){
                "tv"->if(parser.depth==1)rootClosed=true
                "channel"->channel=""
                "programme"->{
                    // Include the largest supported manual shift before applying it once below.
                    if(start>0 && start<now+6*86400000L && title.isNotBlank() && (missingStop || stop>now-9*86400000L))
                        stage.accept(program,Show(start,if(missingStop)0 else stop,title,category.trim(),description,artwork))
                    start=0;program=""
                }
            }
            parser.next()
        }
        require(rootSeen){"Expected an XMLTV guide"}
        // Some pull parsers report END_DOCUMENT even when the download ends inside an open element.
        require(rootClosed){"Incomplete XMLTV guide"}
        val declarationsByCase=declaredIds.groupBy{it.lowercase(Locale.ROOT)}
        fun canonical(xmlId:String):String? {
            if(xmlId in declaredIds)return xmlId
            val candidates=declarationsByCase[xmlId.lowercase(Locale.ROOT)]?:return xmlId
            return candidates.singleOrNull()
        }
        // Resolve only after every declaration is known. A programme reference is not a second
        // declared feed; genuinely case-distinct declarations and program-only feeds stay separate.
        val availableIds=observedIds.mapNotNull(::canonical).toCollection(LinkedHashSet())
        val resolvedAliases=aliases.mapValues{(_,ids)->ids.mapNotNull(::canonical).distinct()}
        val sources=stage.keys().groupBy(::canonical)
        for(xmlId in availableIds)report?.channels?.put(xmlId,displayNames[xmlId].orEmpty())
        val folded=availableIds.groupBy{it.lowercase(Locale.ROOT)}
        val schedules=HashMap<String,List<Show>>()
        fun scheduleFor(xmlId:String):List<Show> = schedules.getOrPut(xmlId){
            val rows=ArrayList<Show>()
            for(id in sources[xmlId].orEmpty())stage.collect(id,rows)
            rows.sortBy{it.start}
            var next=Long.MAX_VALUE
            for(i in rows.indices.reversed()){
                val row=rows[i]
                if(i<rows.lastIndex && rows[i+1].start>row.start)next=rows[i+1].start
                if(row.end==0L && next-row.start in 1..6*3600000L)rows[i]=row.copy(end=next)
            }
            val normalized=GuideMatching.normalize(rows.filter{it.end>it.start})
            if(stage.paged)stage.pages.freeze(normalized) else normalized
        }
        val shifted=HashMap<Pair<String,Long>,List<Show>>()
        return buildMap{
            for(station in channels){
                ensureActive()
                val key=station.key
                val manual=options.manualIds[key]?.trim()?.takeIf{it.isNotEmpty()}
                var match:String?=null;var method="";var issue="unmatched"
                fun compatible(id:String)=GuideMatching.compatible(station,id,displayNames[id].orEmpty(),verified,options.trustIds)
                if(manual!=null){
                    if(manual in availableIds){match=manual;method="manual"}else issue="invalid_manual_id"
                }else{
                    val requested=station.id.trim()
                    if(options.trustIds && requested.isNotEmpty()){
                        val byId=if(requested in availableIds)requested else folded[requested.lowercase(Locale.ROOT)]?.singleOrNull()
                        if(byId!=null){
                            if(compatible(byId)){match=byId;method=if(byId==requested)"id" else "unique_id"}
                            else issue="conflicting_feed"
                        }else if(folded[requested.lowercase(Locale.ROOT)].orEmpty().size>1)issue="ambiguous_id"
                    }
                    if(match==null && options.matchNames){
                        val exact=listOf(station.name,station.guideName).flatMap{resolvedAliases[namesFor(it).firstOrNull().orEmpty()].orEmpty()}.distinct()
                        val candidates=if(exact.isNotEmpty())exact else stationNames(station)
                            .flatMap{namesFor(it)}.flatMap{resolvedAliases[it].orEmpty()}.distinct()
                        val accepted=candidates.filter(::compatible)
                        if(accepted.size==1){match=accepted.single();method=if(exact.isNotEmpty())"name" else "callsign"}
                        else if(accepted.size>1)issue="ambiguous_name"
                        else if(candidates.isNotEmpty())issue="conflicting_feed"
                    }
                }
                if(match==null){report?.issues?.put(key,issue);continue}
                val xmlId=match
                report?.matches?.put(key,xmlId);report?.methods?.put(key,method)
                displayNames[xmlId]?.let{identities?.put(key,it.joinToString(" "))}
                val shift=(options.globalOffsetMinutes.coerceIn(-1440,1440)+(options.offsetsMinutes[key]?:0).coerceIn(-1440,1440))*60000L
                val schedule=shifted.getOrPut(xmlId to shift){
                    val list=scheduleFor(xmlId)
                    val valid=if(shift==0L && list is GuidePages.Page && list.firstStart>=now-7*86400000L && list.lastEnd<=now+4*86400000L)list
                        else (if(shift==0L)list else list.map{it.copy(start=it.start+shift,end=it.end+shift)})
                            .filter{it.start<now+4*86400000L && it.end>now-7*86400000L}
                    usablePrograms+=valid.size
                    if(stage.paged)stage.pages.freeze(valid) else valid
                }
                if(schedule.isNotEmpty())put(key,schedule) else report?.issues?.put(key,"missing_listing")
            }
        }.also{
            report?.programsSeen=programsSeen
            report?.relevantPrograms=relevantPrograms
            report?.usablePrograms=usablePrograms
        }
        }
    }
}
