package com.niteowltv.player

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** Times on dedicated event channels describe the segment, not the billed main fight. */
internal object FightSlots {
    private const val HOUR=3600000L
    private val stamp=Regex("""(?i)(?<!\d)(\d{1,2})[./-](\d{1,2})(?:[./-](20\d\d))?\s*[-|@ ]*\s*(\d{1,2})(?::(\d\d))?\s*([AP]M)\s*(E[DS]?T|P[DS]?T|C[DS]?T|M[DS]?T|GMT|UTC)\b""")
    private val zone=mapOf('E' to "America/New_York",'P' to "America/Los_Angeles",'C' to "America/Chicago",'M' to "America/Denver")
    private val dedicated=Regex("""(?i)\b(?:ppv|pay[ -]per[ -]view|live events?|boxing|boxeo|fight pass|ufc|mma|bkfc|wwe|aew|dazn|fight night|pfl|bellator|rizin|glory)\s*\d*\b""")
    private val warning=Regex("""(?i)\b(?:end|replay)\b""")
    private val idle=Regex("""(?i)\b(?:ended|expired|inactive|offline|off air|standby|test pattern|unavailable|coming soon|no signal|starts soon)\b""")
    private val placeholder=Regex("""(?i)^(?:(?:no )?(?:epg|guide|data|info(?:rmation)?|program(?:me)?|listing|schedule|details)(?: (?:data|information|available|provided|found|listing|info|details))*|tba|tbd|live|sports?|boxing|ufc|mma|(?:live |ppv )?event(?:s)? ?\d*|ppv ?\d*|prelims?|early prelims|main card)$""")
    private val affiliate=Regex("""(?i)\b(?:ABC|CBS|NBC|FOX)\b.*\b(?:EAST|WEST|CENTRAL|PACIFIC)\b""")
    private val local=Regex("""(?i)^(?:US|CA|UK|AU|USA|CAN)[ \-:|]+\s*(?:ABC|CBS|NBC|FOX)\b""")
    private val liveTag=Regex("""(?i)\b(?:live now|on air|en vivo|live(?!\s+events?\b))\b""")
    fun generic(show:Show)=show.title.isBlank() || placeholder.matches(GameBroadcasts.normal(show.title).trim())
    fun dedicated(s:Station)=dedicated.containsMatchIn(s.name+" "+s.guideName+" "+s.group)
    fun offline(text:String)=idle.containsMatchIn(text)
    fun regional(s:Station)=affiliate.containsMatchIn(s.name) || local.containsMatchIn(s.name)
    fun labelledLive(text:String)=liveTag.containsMatchIn(text)

    // Choose an adjacent year only at the year boundary. Never infer a zone for an unqualified time.
    fun time(text:String,reference:Long):Long?{
        val fields=stamp.find(text)?.groupValues?:return null
        val tz=TimeZone.getTimeZone(zone[fields[7].uppercase(Locale.US).first()]?:"UTC")
        val year=Calendar.getInstance(tz).apply{timeInMillis=reference}.get(Calendar.YEAR)
        val hour=fields[4].toInt()
        if(hour !in 1..12)return Long.MIN_VALUE
        val years=fields[3].toIntOrNull()?.let{it..it}?:year-1..year+1
        return years.mapNotNull{y->runCatching{
            Calendar.getInstance(tz).apply{
                clear();isLenient=false
                set(y,fields[1].toInt()-1,fields[2].toInt(),hour%12+if(fields[6].equals("PM",true))12 else 0,fields[5].toIntOrNull()?:0)
            }.timeInMillis
        }.getOrNull()}.minByOrNull{abs(it-reference)}?:Long.MIN_VALUE
    }

    fun classify(f:Fight,items:List<Broadcast>,now:Long,all:Boolean):List<Broadcast>{
        val timed=items.filter{it.starts!=null}
        val firstPrelim=timed.filter{it.segment==EventCoverage.PRELIM || it.segment==EventCoverage.EARLY}.mapNotNull{it.starts}.minOrNull()
        fun part(row:Broadcast):String{
            if(row.segment==EventCoverage.GENERIC && firstPrelim!=null && row.starts!=null && row.starts>firstPrelim &&
                timed.none{it.starts==row.starts && it.segment==EventCoverage.PRELIM})return EventCoverage.MAIN
            return row.segment
        }
        fun order(segment:String)=when(segment){EventCoverage.EARLY->1;EventCoverage.PRELIM->2;EventCoverage.MAIN->3;else->0}
        val state=GuardianPro.verified(f,now).state
        val stage=when(state){
            "EARLY PRELIMS LIVE"->1
            "PRELIMS LIVE"->2
            "MAIN CARD LIVE"->3
            else->0
        }
        val result=items.map{row->
            val segment=part(row)
            val index=order(segment)
            val start=row.starts
            val next=if(start==null)null else timed.filter{index>0 && order(part(it))>index && it.starts!!>start}.mapNotNull{it.starts}.minOrNull()
            val named=row.station.name+" "+row.station.guideName
            val status=when{
                row.until?.let{it<=now}==true->AirStatus.PREVIOUS
                index>0 && stage>0 && index<stage->AirStatus.PREVIOUS
                index>stage && stage>0->AirStatus.UPCOMING
                start!=null && now<start->AirStatus.UPCOMING
                next!=null && now>=next && stage!=index->AirStatus.PREVIOUS
                !state.endsWith("LIVE") || warning.containsMatchIn(named)->AirStatus.CHECK
                index>0 && stage!=index->AirStatus.CHECK
                stage in 1..2 && segment==EventCoverage.GENERIC->AirStatus.CHECK
                else->AirStatus.CURRENT
            }
            row.copy(segment=segment,availability=status)
        }.filter{all || it.current}
        return EventCoverage.rank(result,f.promotion)
    }
}
