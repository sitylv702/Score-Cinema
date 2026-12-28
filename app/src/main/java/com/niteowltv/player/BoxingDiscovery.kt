package com.niteowltv.player

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Read publisher-provided calendar subscriptions. Never derive live status from wall time. */
internal object BoxingDiscovery {
    const val CHRONICLE = "https://thecompanychronicle.com/feed/fights.ics"
    const val CURRENT = "https://www.combatcalendar.com/events/?ical=1"
    const val COMBAT = "https://www.combatcalendar.com/events/?ical=1&tribe-bar-date="
    private val matchup = Regex("""(?i)\s+vs\.?\s+""")
    private val broadcast = Regex("""(?i)live Boxing action (?:exclusively )?on ([^!\n]{2,70})!""")
    private val inactive = Regex("""(?i)\b(cancelled|canceled|postponed|replay|rerun|documentary|interview|weigh-in|press conference)\b""")
    internal data class Page(val events:List<Fight>, val last:Long?, val count:Int)

    fun parse(body:String, chronicle:Boolean):Page {
        val rows=mutableListOf<Fight>()
        val fields=mutableMapOf<String,String>()
        var last:Long?=null
        var count=0
        var inside=false
        var nested=false
        for(line in body.replace(Regex("\\r?\\n[ \\t]"),"").lineSequence()){
            when {
                line=="BEGIN:VEVENT"->{inside=true;nested=false;fields.clear()}
                line=="END:VEVENT"->{
                    inside=false;count++
                    val key=fields.keys.firstOrNull{it.substringBefore(';')=="DTSTART"}?:continue
                    val dateOnly=key.contains("VALUE=DATE")
                    val raw=fields.getValue(key)
                    val tz=when{dateOnly->GameCalendar.zone;raw.endsWith('Z')->TimeZone.getTimeZone("UTC")
                        else->TimeZone.getTimeZone(key.substringAfter("TZID=","")).takeIf{it.id!="GMT"}?:continue}
                    val start=runCatching{SimpleDateFormat(if(dateOnly)"yyyyMMdd" else if(raw.endsWith('Z'))"yyyyMMdd'T'HHmmss'Z'" else "yyyyMMdd'T'HHmmss",Locale.US).apply{isLenient=false;timeZone=tz}.parse(raw)!!.time}.getOrNull()?:continue
                    last=maxOf(last?:start,start)
                    val title=fields["SUMMARY"].orEmpty()
                    val desc=fields["DESCRIPTION"].orEmpty().replace("\\n","\n").replace("\\,",",")
                    val status=when{
                        fields["STATUS"]=="CANCELLED" || title.contains("cancelled",true) || title.contains("canceled",true)->"CANCELLED"
                        title.contains("postponed",true)->"POSTPONED"
                        else->"UPCOMING"}
                    if(fields["STATUS"]=="TENTATIVE" || status=="UPCOMING" && (inactive.containsMatchIn(title) || inactive.containsMatchIn(desc.substringBefore('\n').substringBefore(". "))))continue
                    if(if(chronicle)!title.startsWith("Boxing: ") else !desc.contains("live Boxing action",true))continue
                    val name=title.removePrefix("Boxing: ").substringAfter(" - ").trim()
                    val sides=name.split(matchup)
                    if(sides.size!=2 || sides.any{it.isBlank()})continue
                    val url=if(chronicle)desc.lines().lastOrNull{it.startsWith("https://thecompanychronicle.com/fights/boxing-")} else fields["URL"]?.takeIf{it.startsWith("https://www.combatcalendar.com/event/")}
                    if(url.isNullOrEmpty())continue
                    val venue=fields["LOCATION"]?.replace("\\,",",")?:desc.lines().getOrNull(1).orEmpty().takeUnless{it.startsWith("https:")}.orEmpty()
                    val weight=if(chronicle)desc.lineSequence().first().substringAfter(", ","") else ""
                    val bout=Bout(url,Side(sides[0],""),Side(sides[1],""),"Main event",weight,"","")
                    rows+=Fight(url,name,if(chronicle)"Boxing" else "Combat Calendar",start,status,venue,listOf(bout),dateOnly=dateOnly,sourceUrl=url,broadcaster=broadcast.find(desc)?.groupValues?.get(1).orEmpty(),payPerView=FightData.confirmedPpv(desc.lineSequence().firstOrNull().orEmpty()))
                }
                inside && line.startsWith("BEGIN:")->nested=true
                inside && line.startsWith("END:")->nested=false
                inside && !nested && ':' in line->fields[line.substringBefore(':')]=line.substringAfter(':')
            }
        }
        return Page(rows,last,count)
    }
    suspend fun load(now:Long,read:suspend (String)->String?):List<Fight>{
        val out=read(CHRONICLE)?.let{parse(it,true).events}.orEmpty().toMutableList()
        var cursor=GameCalendar.shift(now,0)
        val horizon=GameCalendar.shift(now,91)
        // A published calendar export contains up to 30 events across all sports.
        // Advance using the last returned date; overlap the boundary and deduplicate by URL.
        repeat(32){
            if(cursor>horizon)return out.distinctBy{it.id}
            val page=read(if(it==0)CURRENT else COMBAT+GameCalendar.format(cursor,"yyyy-MM-dd"))?.let{parse(it,false)}?:return out.distinctBy{it.id}
            out+=page.events
            val end=page.last?:return out.distinctBy{it.id}
            if(page.count<30 || end>=horizon)return out.distinctBy{it.id}
            cursor=if(GameCalendar.format(end,"yyyyMMdd")<=GameCalendar.format(cursor,"yyyyMMdd"))GameCalendar.shift(cursor,1) else GameCalendar.shift(end,0)
        }
        return out.distinctBy{it.id}
    }
}
