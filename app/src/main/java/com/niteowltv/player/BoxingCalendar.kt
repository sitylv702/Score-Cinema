package com.niteowltv.player

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Device-side subscription to the publisher's personal planning calendar. */
internal object BoxingCalendar {
    const val URL="https://www.boxingschedule.info/calendar/boxing.ics"
    fun parse(body:String):List<Fight>{
        val lines=body.replace(Regex("\\r?\\n[ \\t]"),"").lineSequence()
        val result=mutableListOf<Fight>()
        val fields=mutableMapOf<String,String>()
        var inside=false
        for(raw in lines){
            val line=raw.trimEnd()
            when(line){
                "BEGIN:VEVENT"->{fields.clear();inside=true}
                "END:VEVENT"->{if(inside)event(fields)?.let(result::add);inside=false}
                else->if(inside && ':' in line)fields[line.substringBefore(':')]=line.substringAfter(':')
            }
        }
        return result.distinctBy{it.id}
    }
    private fun event(fields:Map<String,String>):Fight?{
        if(fields["STATUS"]!="CONFIRMED")return null
        val notes=fields["DESCRIPTION"].orEmpty()
        if(!Regex("""(?i)\bStatus:\s*(scheduled|upcoming|confirmed)\b""").containsMatchIn(notes))return null
        val day=fields["DTSTART;VALUE=DATE"]
        val raw=day?:fields["DTSTART"]?:return null
        val pattern=if(day!=null)"yyyyMMdd" else "yyyyMMdd'T'HHmmss'Z'"
        if(!raw.matches(if(day!=null)Regex("[0-9]{8}") else Regex("[0-9]{8}T[0-9]{6}Z")))return null
        val start=runCatching{SimpleDateFormat(pattern,Locale.US).apply{
            isLenient=false;timeZone=if(day!=null)GameCalendar.zone else TimeZone.getTimeZone("UTC")
        }.parse(raw)?.time}.getOrNull()?:return null
        val url=fields["URL"]?.takeIf{it.startsWith("https://www.boxingschedule.info/fights/")}?:return null
        val title=fields["SUMMARY"].orEmpty().removeSuffix(" (time TBA)").trim()
        val names=title.split(Regex("""(?i)\s+vs\.?\s+"""))
        if(names.size!=2 || names.any{it.isBlank()})return null
        val bout=Bout(url,Side(names[0],""),Side(names[1],""),"Main event","","","")
        return Fight(url,title,"Boxing Schedule",start,"UPCOMING",fields["LOCATION"].orEmpty().replace("\\,",","),
            listOf(bout),dateOnly=day!=null,sourceUrl=url)
    }
}
