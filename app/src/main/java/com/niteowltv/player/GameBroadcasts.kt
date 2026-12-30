package com.niteowltv.player

import java.util.Locale
import kotlin.math.abs

internal data class Airing(val station:Station,val show:Show){
    val normalizedTitle by lazy(LazyThreadSafetyMode.PUBLICATION){GameBroadcasts.normal(show.title)}
    val titleAllowed by lazy(LazyThreadSafetyMode.PUBLICATION){GameBroadcasts.titleAllowed(show)}
    val descriptionAllowed by lazy(LazyThreadSafetyMode.PUBLICATION){GameBroadcasts.descriptionAllowed(show)}
    val normalizedDescription by lazy(LazyThreadSafetyMode.PUBLICATION){GameBroadcasts.normal(show.description)}
}
internal object GameBroadcasts {
    private val reject=Regex("""(?i)\b(movie|movies|cinema|film|documentary|fiction|drama|comedy|trailer|classic film|series premiere|replays?|highlights?|pre[- ]?game|post[- ]?game|preview|recap|sportscenter|rerun)\b""")
    private val sports=Regex("""(?i)\b(sports?|football|basketball|hockey|baseball|soccer|tennis|rugby|boxing|boxeo|mma|ufc|nfl|nba|nhl|mlb|ncaa\w*|espn\w*|fs[12]|uefa|mls|wnba|motogp|swimming|cycling|volleyball|softball|lacrosse|track and field|wrestling|wwe|aew|cricket|f1|nascar)\b""")
    private val duel=Regex("""(?i)^(.{2,70}?)\s+(?:vs\.?|versus|at|@)\s+(.{2,70})$""")
    private fun dayRange(day:Long):LongRange {
        val c=java.util.Calendar.getInstance(GameCalendar.zone).apply{
            timeInMillis=day
            set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0)
            set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)
        }
        val start=c.timeInMillis
        c.add(java.util.Calendar.DATE,1)
        return start until c.timeInMillis
    }
    private class CandidateCache(val channels:List<Station>,val guide:Map<String,List<Show>>,val days:LongRange,val rows:List<Airing>)
    @Volatile private var cache:CandidateCache?=null
    // Current-only queries run on each Director pass. Bound reuse to the same
    // immutable lineup/guide snapshots and the first actual EPG boundary.
    private class Current(val channels:List<Station>,val guide:Map<String,List<Show>>,
                          val from:Long,val until:Long,val rows:List<Airing>)
    @Volatile private var current:Current?=null
    internal fun trim(){cache=null;current=null}
    @JvmOverloads
    fun candidates(channels:List<Station>,guide:Map<String,List<Show>>,day:Long,currentOnly:Boolean=false):List<Airing>{
        if(guide.isEmpty())return emptyList()
        // The cached local-day bounds already account for daylight-saving transitions.
        if(!currentOnly)cache?.let{if(it.channels===channels && it.guide===guide && day in it.days)return it.rows}
        if(currentOnly){
            current?.let{if(it.channels===channels && it.guide===guide && day>=it.from && day<it.until)return it.rows}
            cache?.let{if(it.channels===channels && it.guide===guide && day in it.days)
                return it.rows.filter{row->day>=row.show.start && day<row.show.end}}
        }
        val range=dayRange(day)
        var expires=minOf(day+60_000L,range.last+1)
        val result=ArrayList<Airing>()
        for(s in channels){
            val entries=guide[s.key]?:continue
            if(entries.isEmpty() || SportsEvidence.blockedEventStation(s))continue
            for(show in entries){
                if(show.end<=range.first || show.start>range.last)continue
                if(currentOnly){
                    if(show.end<=day)continue
                    if(show.start>day){expires=minOf(expires,show.start);continue}
                    expires=minOf(expires,show.end)
                }
                val text=s.name+" "+show.title+" "+show.category
                if(!SportsEvidence.blockedShow(show) && !reject.containsMatchIn(text) &&
                    (sports.containsMatchIn(text) || sports.containsMatchIn(s.group) || duel.containsMatchIn(show.title)))result.add(Airing(s,show))
            }
        }
        if(!currentOnly)cache=CandidateCache(channels,guide,range,result)
        else if(channels.size>1)current=Current(channels,guide,day,expires,result)
        return result
    }
    private val separators=Regex("[^\\p{L}\\p{N}]+")
    private val marks=Regex("\\p{M}+")
    internal fun titleAllowed(show:Show)=!reject.containsMatchIn(show.title+" "+show.category)
    internal fun descriptionAllowed(show:Show)=show.description.isNotBlank() && sports.containsMatchIn(show.category+" "+show.title) && !reject.containsMatchIn(show.description)
    internal fun normal(s:String):String{
        val n=s.length
        var ascii=true
        for(i in 0 until n){if(s[i].code>=0x80){ascii=false;break}}
        if(!ascii){
            return " "+java.text.Normalizer.normalize(s.lowercase(Locale.US),java.text.Normalizer.Form.NFD)
                .replace(marks,"").replace(separators," ").trim()+" "
        }
        val sb=StringBuilder(n+2)
        sb.append(' ')
        var pendingSpace=false
        for(i in 0 until n){
            val c=s[i]
            val isAlnum=(c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9')
            if(isAlnum){
                if(pendingSpace && sb.length>1)sb.append(' ')
                pendingSpace=false
                sb.append(if(c in 'A'..'Z')(c.code+32).toChar() else c)
            }else if(sb.length>1){
                pendingSpace=true
            }
        }
        if(sb.length==1)return "  "
        sb.append(' ')
        return sb.toString()
    }
    private val aliases=mapOf("new england patriots" to "Pats","new york yankees" to "NY Yankees",
        "los angeles dodgers" to "LA Dodgers","manchester united" to "Man Utd","paris saint germain" to "PSG")
    private val teamCodes=mapOf(
        "golden state warriors" to listOf("GSW","GS","Dubs"),"new york knicks" to listOf("NYK","NY"),
        "los angeles lakers" to listOf("LAL","LA Lakers"),"la clippers" to listOf("LAC","Los Angeles Clippers"),
        "new orleans pelicans" to listOf("NOP","NO","Pels"),"san antonio spurs" to listOf("SAS","SA"),
        "philadelphia 76ers" to listOf("Sixers","Philly"),"brooklyn nets" to listOf("BKN","BRK"),
        "phoenix suns" to listOf("PHX","PHO"),"dallas mavericks" to listOf("Mavs"),
        "cleveland cavaliers" to listOf("Cavs"),"utah jazz" to listOf("UTAH","UTA"),
        "washington wizards" to listOf("WAS","WSH"),"oklahoma city thunder" to listOf("OKC"),
        "minnesota timberwolves" to listOf("Wolves","T Wolves"),
        "vegas golden knights" to listOf("VGK","Golden Knights","Vegas Knights"),
        "new york rangers" to listOf("NYR","NY Rangers"),"new york islanders" to listOf("NYI","NY Islanders"),
        "tampa bay lightning" to listOf("TBL","TB Lightning"),"los angeles kings" to listOf("LA Kings","LAK"),
        "new england patriots" to listOf("NEP","NE Patriots"),"san francisco 49ers" to listOf("SF 49ers","Niners"),
        "kansas city chiefs" to listOf("KCC","KC Chiefs"),"tampa bay buccaneers" to listOf("Bucs","TBB"))
    private fun tokens(t:Side)=(t.aliases+teamCodes[t.name.lowercase(Locale.US)].orEmpty()+listOf(t.name,t.short,t.name.substringAfterLast(' '),aliases[t.name.lowercase(Locale.US)].orEmpty()))
        .map(::normal).filter{it.trim().length>=2}.toSet()
    // Exclude provider prefixes ("US - NBA", "NBA-LP") and @ before a time.
    private val versus=Regex("""(?i)(?:\s+(?:vs\.?|v\.?|at|versus)\s+|(?<=[a-z0-9])\s*@\s*(?=[a-z]))""")
    private val codePair=Regex("""(?i)\b(?!(?:us|usa|ca|uk|nba|nfl|nhl|mlb|ppv|hd|fhd|uhd|live|feed|game|sports|event|pass|channel|sport|lp)\b)[a-z]{2,18}\s*([-–—/])\s*(?!(?:hd|fhd|uhd|live|feed|nba|nfl|nhl|mlb|ppv|lp|am|pm)\b)[a-z]{2,18}\b""")
    private fun separator(value:String):IntRange?{
        versus.find(value)?.let{return it.range}
        if(value.none{it=='-' || it=='–' || it=='—' || it=='/'})return null
        return codePair.find(value)?.groups?.get(1)?.range
    }
    private fun named(value:String):Boolean{
        // No delimiter means neither of the two event-name formats can match.
        if(value.none{it.isWhitespace() || it=='@' || it=='-' || it=='–' || it=='—' || it=='/'})return false
        return separator(value)!=null
    }
    private fun split(value:String):List<String>{
        val marker=separator(value)?:return listOf(value)
        return listOf(value.substring(0,marker.first),value.substring(marker.last+1))
    }
    fun hasMatchup(s:Station)=named(s.name) || (s.guideName.isNotBlank() && s.name!=s.guideName && named(s.guideName))
    // Ignore words that double as common region, quality or channel labels when looking
    // for a single participant. Full paired checks retain their original semantics.
    private val ambiguous=setOf(" us "," usa "," ca "," uk "," on "," at "," to "," go "," in "," no ",
        " hd "," sd "," tv "," live "," home "," away "," fc "," sc "," ac "," united "," city "," game "," tba "," tbd ")
    class Teams(game:Match){
        private val left=tokens(game.first)
        private val right=tokens(game.second)
        private val first=left-right
        private val second=right-left
        val event=game.eventTitle.takeIf{it.length>=8}?.let(::normal)
        fun both(text:String)=bothNormalized(normal(text))
        fun bothNormalized(line:String):Boolean {
            return first.any{line.contains(it)} && second.any{line.contains(it)}
        }
        fun sidesNormalized(line:String):Int =
            (if(first.any{it !in ambiguous && line.contains(it)})1 else 0)+
            (if(second.any{it !in ambiguous && line.contains(it)})1 else 0)
        fun opposed(title:String):Boolean{
            val sides=split(title)
            return sides.size<2 || paired(normal(sides[0]),normal(sides[1]))
        }
        private fun paired(left:String,right:String)=first.any{left.contains(it)} && second.any{right.contains(it)} ||
            second.any{left.contains(it)} && first.any{right.contains(it)}
        fun feed(s:Station):Boolean = namedFeed(s)?.let{feed(it)}?:false
        fun feed(entry:NamedFeed):Boolean = entry.parts.any{(left,right)->paired(left,right)}
    }
    data class NamedFeed(val station:Station,val parts:List<Pair<String,String>>)
    private fun namedFeed(s:Station):NamedFeed? {
        if(SportsEvidence.blockedEventStation(s) || reject.containsMatchIn(s.name+" "+s.guideName))return null
        val parts=listOf(s.name,s.guideName).distinct().mapNotNull{value->
            val pair=split(value)
            if(pair.size!=2)null else normal(pair[0]) to normal(pair[1])
        }
        return if(parts.isEmpty())null else NamedFeed(s,parts)
    }
    fun namedFeeds(channels:List<Station>)=channels.asSequence().filter(::hasMatchup).mapNotNull(::namedFeed).toList()

    private val brands=listOf(listOf("NESN","New England Sports Network"),listOf("MSG","Madison Square Garden Network"),
        listOf("NBCSBA","NBC Sports Bay Area"),listOf("NBCSB","NBC Sports Boston"),listOf("SNLA","SportsNet LA"),
        listOf("FDSN","FanDuel Sports Network"))
    internal fun networkNames(networks:List<String>):List<String>{
        val names=networks.map(::normal)
        return (names+brands.filter{group->group.any{alias->names.any{it.contains(normal(alias))}}}.flatten().map(::normal)).filter{it.trim().length>=2}
    }
    fun networkCandidates(networks:List<String>,channels:List<Station>):List<Station>{
        val expanded=networkNames(networks)
        if(expanded.isEmpty())return emptyList()
        return channels.filter{s->
            !SportsEvidence.blockedStation(s) && !reject.containsMatchIn(s.name+" "+s.group) &&
                normal(s.name+" "+s.guideName).let{station->expanded.any{station.contains(it)}}
        }
    }
    fun matches(game:Match,list:List<Airing>,teams:Teams=Teams(game)):List<Airing> = list.filter {
        val item=it.show
        val plausible=abs(item.start-game.start)<=90*60000L && item.end>game.start
        plausible && it.titleAllowed && (game.listing?.key==it.station.key && game.start==item.start ||
            teams.event?.let{title->it.normalizedTitle.contains(title)}==true || teams.bothNormalized(it.normalizedTitle) ||
            it.descriptionAllowed && teams.bothNormalized(it.normalizedDescription))
    }
    private val namedTournament=Regex("""(?i)\b(grand prix|championships?|finals?|qualifying|wrestlemania|royal rumble|double or nothing|tour de france|world cup|olympic trials)\b""")
    private val leaguePatterns=(listOf("Boxing" to "(boxing|boxeo)","UFC" to "(ufc|mma)","Soccer" to "(soccer|uefa|mls)")+
        listOf("NFL","NBA","MLB","NHL","NCAA","WNBA","Tennis","Rugby","WWE","AEW","PFL","BKFC","MotoGP","Cricket","Swimming","Cycling","Softball","Lacrosse","Volleyball","Track and Field").map{it to it}).map{(name,pattern)->
            name to Regex("(?i)\\b"+pattern+"\\b")
        }
    fun guideEvents(list:List<Airing>,day:Long):List<Match> {
        val range=dayRange(day)
        return list.mapNotNull{(s,p)->
            if(p.start !in range)return@mapNotNull null
            val m=duel.matchEntire(p.title.substringAfter(':').trim())
            val evidence=p.category+" "+p.title.substringBefore(':',"")
            val league=leaguePatterns.firstOrNull{it.second.containsMatchIn(evidence)}?.first?:return@mapNotNull null
            if(m==null){
                if(p.title.length<8 || !namedTournament.containsMatchIn(p.title))return@mapNotNull null
                return@mapNotNull Match("epg/$league/${p.start}/${normal(p.title)}",league,p.start,Side(p.title,p.title),Side("",""),"epg","Provider listing",emptyList(),s,p.end,p.title)
            }
            val (a,b)=m.destructured
            Match("epg/$league/${p.start}/${normal(a+b)}",league,p.start,Side(a,a),Side(b,b),"epg","Provider listing",emptyList(),s,p.end)
        }.distinctBy{it.id}
    }
}
