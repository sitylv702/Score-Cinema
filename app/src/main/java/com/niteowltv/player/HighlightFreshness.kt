package com.niteowltv.player

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** The end and, for multi-day packages, beginning of the actual sporting action. */
internal data class HighlightDate(val at:Long,val from:Long=at,val basis:String,val game:Match?=null,val participants:List<String> = emptyList())

internal object HighlightFreshness {
    const val DAY=86400000L
    const val WINDOW=7L*DAY
    private val pacific=ZoneId.of("America/Los_Angeles")
    private val archive=Regex("""(?i)\b(archive[ds]?|archival|replays?|throwbacks?|flashbacks?|repost(?:s|ed|ing)?|revisited|retrospectives?|re-?upload(?:s|ed|ing)?|vintage|free fight|from the vault|(?:kickouts|knockouts|submissions|finishes|goals|plays|dunks|saves|moments|highlights|best) of (?:the year|(?:19|20)\d{2})|season in review|year in review|on this day|years? ago|greatest ever|all[- ]time|career highlights|remember when|looking back|road to|preview|countdown|predictions?|weigh[- ]ins?)\b|\bclassics?\s*[:|–-]|\bclassic (?:game|fight|replay|footage)\b""")
    private val numberedFight=Regex("""(?i)\bUFC\s+(\d{2,3})\b""")
    private val fightId=Regex("""(?i)\b(UFC|BKFC)\s+(\d{1,3})\b""")
    private val timestamp=Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})""")
    private val publication=Regex("""(?i)\b(uploaded|published|posted|released|premiered|airs?|watch on)\b""")
    private val years=Regex("""\b(?:19|20)\d{2}\b""")
    private val numeric=Regex("""\b(\d{4})-(\d{2})-(\d{2})\b""")
    private val american=Regex("""\b(\d{1,2})/(\d{1,2})/(\d{4}|\d{2})\b""")
    private val months=listOf("jan","feb","mar","apr","may","jun","jul","aug","sep","oct","nov","dec")
    private val month="""Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?"""
    private val named=Regex("""(?i)\b($month)\.?\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})\b""")
    private val reversed=Regex("""(?i)\b(\d{1,2})(?:st|nd|rd|th)?\s+($month)\.?\s+(\d{4})\b""")
    private val labeled=Regex("""(?im)^\s*(?:game played|fight took place|match played|event date|date of (?:the )?(?:game|fight|match))\s*[:\-]?\s*(.{1,85})$""")
    private val descriptionDate=Regex("""(?i)\b(on (?:Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)|fought|took place|met on|played on|action from|highlights from|aired on)\b""")
    private val compilation=Regex("""(?i)\b(every|all|best|top|nightly|roundup|round.up|matchday|matchweek|week \d+ recap)\b""")
    private val nflWeek=Regex("""(?i)\bweek\s+(\d{1,2})\b""")
    private val boilerplate=Regex("""(?i)^\s*(subscribe|follow us|download (?:the|our) app|watch more|sign up|shop|visit us|social media|for more highlights|copyright|all rights reserved|how to watch)\b""")
    private val channelDirectory=Regex("""(?i)^check out our other channels\s*:?\s*$""")
    private val socialLink=Regex("""(?i)^.{0,46}https?://(?:www\.)?(?:youtube\.com/(?:@|c/|channel/|user/|[a-z0-9._-]+/?$)|(?:instagram|twitter|facebook)\.com/)""")
    private fun eventDetail(text:String)=text.lineSequence().map(String::trim).takeWhile{!channelDirectory.matches(it)}
        .filter{it.isNotBlank() && !it.startsWith("http",true) && !socialLink.containsMatchIn(it) && !boilerplate.containsMatchIn(it)}
        .take(24).joinToString("\n").take(3600)

    fun instant(value:String):Long?=runCatching{Instant.parse(value.trim()).toEpochMilli()}.getOrNull()
        ?:runCatching{OffsetDateTime.parse(value.trim()).toInstant().toEpochMilli()}.getOrNull()
    private fun local(ms:Long)=Instant.ofEpochMilli(ms).atZone(pacific).toLocalDate()
    fun nextPacificMidnight(now:Long)=local(now).plusDays(1).atStartOfDay(pacific).toInstant().toEpochMilli()
    fun eligible(event:Long,now:Long)=event>now-WINDOW && event<=now
    fun mayNeedSchedule(title:String,description:String,recorded:String)=title.isNotBlank() && !archive.containsMatchIn(title)
    private fun dates(text:String)=buildSet<LocalDate>{
        fun put(y:Int,m:Int,d:Int){runCatching{LocalDate.of(y,m,d)}.getOrNull()?.let(::add)}
        fun m(v:String)=1+months.indexOf(v.take(3).lowercase(Locale.US))
        for(x in numeric.findAll(text))put(x.groupValues[1].toInt(),x.groupValues[2].toInt(),x.groupValues[3].toInt())
        for(x in american.findAll(text)){val y=x.groupValues[3].toInt();put(if(y<100)2000+y else y,x.groupValues[1].toInt(),x.groupValues[2].toInt())}
        for(x in named.findAll(text))put(x.groupValues[3].toInt(),m(x.groupValues[1]),x.groupValues[2].toInt())
        for(x in reversed.findAll(text))put(x.groupValues[3].toInt(),m(x.groupValues[2]),x.groupValues[1].toInt())
    }
    fun verify(title:String,description:String,recorded:String,uploaded:Long,now:Long,league:String,games:List<Match>,requireExplicit:Boolean=false,complete:Boolean=false,matched:((Match)->Unit)?=null):Long? {
        val date=evidence(title,description,recorded,if(requireExplicit)null else uploaded,now,league,games,complete)?:return null
        date.game?.let{matched?.invoke(it)}
        return date.at
    }
    fun evidence(title:String,description:String,recorded:String,uploaded:Long?,now:Long,league:String,games:List<Match>,complete:Boolean):HighlightDate?{
        val detail=eventDetail(description)
        if(archive.containsMatchIn(title) || detail.lineSequence().take(2).any{archive.containsMatchIn(it)})return null
        val titleEvidence=title.split('|','•').filterNot(publication::containsMatchIn).joinToString(" ")
        val labels=labeled.findAll(detail+"\n"+title.replace('|','\n')).map{it.groupValues[1]}.toList()
        val eventLines=detail.lineSequence().filter{descriptionDate.containsMatchIn(it) && !publication.containsMatchIn(it)}.joinToString(" ")
        val calendar=dates(timestamp.replace(titleEvidence+" "+labels.joinToString(" ")+" "+eventLines+" "+recorded,""))
        if(calendar.size>1)return null
        val day=calendar.singleOrNull()
        val stamps=(labels.mapNotNull{timestamp.find(it)?.value}+listOfNotNull(recorded.takeIf(timestamp::matches))).mapNotNull(::instant).distinct()
        if(stamps.size>1)return null
        val time=stamps.singleOrNull()
        val until=minOf(now,uploaded?:now)
        val possibleYears=setOf(local(now).year.toString(),local(now-WINDOW).year.toString())
        if(years.findAll(titleEvidence).any{it.value !in possibleYears})return null
        if(time!=null && (!eligible(time,now)||time>until || day!=null && local(time)!=day))return null
        if(day!=null && (day>local(until)||day<local(now-WINDOW)))return null

        if(league in setOf("Motorsports","Golf","Tennis")){
            val line=GameBroadcasts.normal(title)
            val tournament=games.filter{g->
                if(g.highlightLeague!=league || g.state!="post" || g.eventTitle.isBlank())return@filter false
                val name=GameBroadcasts.normal(g.eventTitle.substringBefore('·')).trim()
                // Promoters add sponsor prefixes to race names. Match meaningful location words and race type.
                val tail=name.substringBefore(" grand prix").split(' ').takeLast(2).joinToString(" ")
                line.contains(" $name ") || league=="Motorsports" && name.endsWith(" grand prix") &&
                    line.contains(" grand prix ") && tail.split(' ').all{line.contains(" $it ")}
            }.distinctBy{it.id}.singleOrNull()
            if(tournament!=null){
                if(league=="Motorsports" && !tournament.dateOnly && eligible(tournament.start,now) && tournament.start<=until &&
                    (day==null || local(tournament.start)==day) && !Regex("(?i)practice|qualifying|sprint").containsMatchIn(title))
                    return HighlightDate(tournament.start,basis="scheduled race")
                if(league!="Motorsports" && tournament.dateOnly && tournament.end>0){
                    // The scoreboard publishes tournament calendar dates, without individual round times.
                    val utc=java.time.ZoneOffset.UTC
                    val from=Instant.ofEpochMilli(tournament.start).atZone(utc).toLocalDate()
                    val to=Instant.ofEpochMilli(tournament.end).atZone(utc).toLocalDate()
                    val upper=minOf(to,local(until))
                    if(from<=upper && (day==null || day in from..upper)){
                        val at=(day?:upper).atStartOfDay(pacific).toInstant().toEpochMilli()
                        if(eligible(at,now))return HighlightDate(at,(day?:from).atStartOfDay(pacific).toInstant().toEpochMilli(),"tournament dates")
                    }
                }
            }
        }
        val pool=games.asSequence().filter{!it.dateOnly && (it.state=="in" || it.state=="post") &&
            (league=="Broadcasters" || league==it.highlightLeague) && eligible(it.start,now) && it.start<=until}.distinctBy{it.id}.toList()
        val firstLine=GameBroadcasts.normal(title)
        val lines=detail.lineSequence().take(24).map(GameBroadcasts::normal).toList()
        val titleGames=pool.filter{it.teams().bothNormalized(firstLine)}
        val candidateGames=titleGames.ifEmpty { pool.filter{g->lines.any(g.teams()::bothNormalized)} }
        val number=numberedFight.find(title)?.groupValues?.get(1)
        val relevant=candidateGames.filter{(day==null || local(it.start)==day) && (number==null ||
            league!="UFC" || numberedFight.find(it.eventTitle)?.groupValues?.get(1)==number)}
        val finished=relevant.filter{!complete || it.state=="post"}
        if(complete && finished.isEmpty() && relevant.any{it.state=="in"})return null
        val single=finished.singleOrNull()
        if(time!=null){
            if(finished.isNotEmpty() && finished.none{local(it.start)==local(time)})return null
            return HighlightDate(time,basis="recorded",game=single)
        }
        if(single!=null)return HighlightDate(single.start,basis="schedule",game=single)
        val multi=compilation.containsMatchIn(title)
        if(finished.size>1 && !multi)return null
        if(multi && finished.size>1 && titleGames.isEmpty()){
            return HighlightDate(finished.maxOf{it.start},finished.minOf{it.start},"scheduled compilation",participants=finished.flatMap{listOf(it.first.name,it.second.name)}.distinct())
        }
        if(day!=null){
            val at=day.atStartOfDay(pacific).toInstant().toEpochMilli()
            if(!eligible(at,now)||at>until)return null
            return HighlightDate(at,basis="publisher event date")
        }
        // Match an entire promotion card without assigning its compilation to one bout.
        if(league in HighlightCoverage.combat){
            val normalized=GameBroadcasts.normal(title).trim().replace(" ","")
            val promotionCard=pool.filter{g->
                if(g.state!="post" || g.eventTitle.isBlank())return@filter false
                val numberInTitle=fightId.find(title)?.value
                if(numberInTitle!=null)return@filter fightId.find(g.eventTitle)?.value.equals(numberInTitle,true)
                val parts=g.eventTitle.split('·','|',';').drop(1).map{GameBroadcasts.normal(it).trim().replace(" ","")}
                parts.any{it.length>=4 && normalized.contains(league.lowercase(Locale.US)+it)}
            }
            if(promotionCard.isNotEmpty() && promotionCard.map{it.eventTitle}.distinct().size==1 && HighlightCatalog.matchup(title)==null)
                return HighlightDate(promotionCard.minOf{it.start},basis="promotion card")
        }
        // NFL's "Best Plays From Sunday | 2026 NFL Season Week 13" is an identifiable
        // edition. Match the season week and weekday to the actual NFL scoreboard.
        val week=nflWeek.find(title)?.groupValues?.get(1)
        if(league=="NFL" && multi && week!=null && uploaded!=null){
            val scoped=pool.filter{it.state=="post" && nflWeek.find(it.eventTitle)?.groupValues?.get(1)==week}
            val weekdays=java.time.DayOfWeek.values().filter{title.contains(it.getDisplayName(TextStyle.FULL,Locale.US),true)}
            val dated=if(weekdays.isEmpty())scoped else scoped.filter{local(it.start).dayOfWeek in weekdays}
            if(dated.isNotEmpty())return HighlightDate(dated.maxOf{it.start},dated.minOf{it.start},"scheduled week")
        }
        return null
    }
}
