package com.niteowltv.player

import kotlin.math.abs

/** A network alone is never proof that a channel carries a particular event. */
internal object EventCoverage {
    const val EARLY="Early prelims"
    const val PRELIM="Preliminary card"
    const val MAIN="Main card"
    const val FULL="Full event"
    const val GENERIC="Event broadcast"
    private const val HOUR=3600000L
    private val skip=Regex("""(?i)\b(?:delayed|tape delay|time[- ]?shift|encore|repeat|archive[d]?|replay[s]?|rerun|rebroadcast|classic|preview|countdown|weigh[- ]?ins?|recap|highlights?|pre[- ]?game|post[- ]?game|press conference|studio show|best of|road to|documentary|trailer|interviews?|analysis|discussion)\b|\+\s*\d+\b""")
    private val code=Regex("""\b(?:ufc(?: fight night)?|bkfc|glory|rizin|one(?: fight night| friday fights)?|bellator|pfl|wrestlemania)\s*\d{1,4}\b""")
    private val generic=Regex("""(?:ufc |mma |boxing |wwe |aew |bkfc |one |pfl )?(?:fight night|boxing|ppv|wrestling|main card|prelims?|championship|live|match|event|sports|fight card|mma)""")
    private val combat=Regex("""(?i)\b(ufc\d*|pfl|mma|bellator|boxing|boxeo|wwe|aew|wrestling|bkfc|bare knuckle|glory|rizin|one|prelims?|fight|ppv|wrestlemania|royal rumble)\b""")
    private val duel=Regex("""(?i)\s(?:vs\.?|v\.?|@|at|versus)\s""")
    private val network=Regex("""(?i)\b(?:ESPN(?:\+|[2U]| Deportes)?|FS[12]|FOX Sports(?: [12])?|TNT Sports(?: \d)?|Sky Sports|beIN Sports|DAZN|UFC Fight Pass|Paramount\+|Peacock|Prime Video|ABC|CBS|NBC|FOX|TNT|TBS|TSN\d?|Sportsnet|NFL Network|NBA TV|USA Network)(?!\w)""")
    private fun labels(vararg items:Pair<String,String>)=items.map{it.first to Regex("(?i)\\b(?:"+it.second+")\\b")}
    private val resolutions=labels("4K" to "4k|uhd|2160p","FHD" to "fhd|full hd|1080[pi]","HD" to "hd|720p","SD" to "sd|480[pi]")
    private val segments=labels(FULL to "(?:full|entire) (?:card|event|broadcast)",EARLY to "early pre\\w+",
        PRELIM to "prelim\\w*|under[ -]?card",MAIN to "main (?:card|event)")
    fun segment(text:String)=segments.firstOrNull{it.second.containsMatchIn(text)}?.first?:GENERIC
    fun option(s:Station,show:Show?,part:String):Broadcast {
        val label=s.name+" "+s.guideName
        return Broadcast(s,part,network.find(label)?.value.orEmpty(),
            resolutions.firstOrNull{it.second.containsMatchIn(label)}?.first.orEmpty(),show?.end)
    }
    fun rank(rows:List<Broadcast>,league:String,quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0})=
        EventPriority.rank(rows,league,quality)
    private fun permitted(s:Station)=s.url.isNotBlank() && !SportsEvidence.blockedEventStation(s) && !skip.containsMatchIn(s.name+" "+s.guideName+" "+s.group)
    private fun usable(p:Show)=!SportsEvidence.blockedShow(p) && GameBroadcasts.titleAllowed(p) &&
        !skip.containsMatchIn(p.title+" "+p.category+" "+p.description)
    private val league=Regex("""\b(nfl|nba|wnba|mlb|nhl|ncaa|ufc|mls)\b""")
    private val fullDate=Regex("""\b(20\d\d)[/-](\d\d?)[/-](\d\d?)\b""")
    private val usDate=Regex("""(?<![\d/.-])(\d{1,2})/(\d{1,2})(?:/(20\d\d))?(?![\d/])""")
    private val zoned=Regex("""(?i)\b(\d{1,2})(?::(\d\d))?\s*([ap]m)\s*([epcm][ds]?t|utc|gmt)\b""")
    private fun plausible(label:String,g:Match):Boolean{
        if(!label.any{it.isDigit()})return true
        val stamp=FightSlots.time(label,g.start)
        if(stamp!=null)return stamp!=Long.MIN_VALUE && abs(stamp-g.start)<=90*60000L
        val time=zoned.find(label)?.groupValues
        val zone=when(time?.get(4)?.uppercase()?.first()){
            'E'->"America/New_York";'C'->"America/Chicago";'M'->"America/Denver";'P'->"America/Los_Angeles"
            'U','G'->"UTC";else->null
        }
        val iso=fullDate.find(label)?.groupValues
        val us=if(iso==null)usDate.find(label)?.groupValues else null
        if(time==null && iso==null && us==null)return true
        val regions=if(zone!=null)listOf(zone) else listOf("America/New_York","America/Los_Angeles","UTC")
        return regions.any{z->
            val t=java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone(z)).apply{timeInMillis=g.start}
            if(iso!=null && (iso[1].toInt()!=t.get(1) || iso[2].toInt()!=t.get(2)+1 || iso[3].toInt()!=t.get(5)))return@any false
            if(us!=null && (us[1].toInt()!=t.get(2)+1 || us[2].toInt()!=t.get(5) ||
                    us[3].isNotEmpty() && us[3].toInt()!=t.get(1)))return@any false
            if(time==null)return@any true
            val minute=(time[1].toInt()%12+if(time[3].equals("pm",true))12 else 0)*60+(time[2].toIntOrNull()?:0)
            val delta=abs(t.get(11)*60+t.get(12)-minute)
            time[1].toInt() in 1..12 && (time[2].toIntOrNull()?:0)<60 && minOf(delta,1440-delta)<=90
        }
    }
    internal fun leagueConflict(g:Match,s:Station):Boolean{
        val expected=g.league.lowercase(java.util.Locale.US).substringBefore(' ')
        if(!league.matches(expected))return false
        for(value in listOf(s.name,s.guideName,s.group)){
            val leagues=league.findAll(value.lowercase(java.util.Locale.US).replace('_',' ')).map{it.value}.toSet()
            if(leagues.isNotEmpty() && expected !in leagues)return true
        }
        return false
    }
    private val edition=Regex("""\b(?:game|match|night|day|part) [0-9]+\b""")
    fun games(g:Match,stations:List<Station>,guide:Map<String,List<Show>>,now:Long,live:Boolean,quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0}):List<Broadcast>{
        return matching(g,stations,guide,now,live,false,quality)
    }
    // A viewer already watching this event may recover past the scoreboard cutoff.
    // Station identity, program conflicts, team and edition checks still apply.
    fun matching(g:Match,stations:List<Station>,guide:Map<String,List<Show>>,now:Long,live:Boolean,
                 active:Boolean,quality:(String)->Int={ChannelHistory.get(it)?.rank()?:0}):List<Broadcast>{
        val rows=evidence(g,stations,guide,now,live,active){}
        return rank(rows,g.league,quality).let{if(live)it else it.map{row->row.copy(availability=AirStatus.CHECK)}}
    }
    // Only neutral evidence can be shared. Health, memory and access remain session decisions.
    fun evidence(g:Match,stations:List<Station>,guide:Map<String,List<Show>>,now:Long,live:Boolean,
                 active:Boolean,check:()->Unit):List<Broadcast>{
        if(live && !active && !GameFinish.selectable(g,now))return emptyList()
        if(!live && g.state=="post" || g.state=="epg" && now>=g.end)return emptyList()
        val teams=g.teams()
        val sport=league.find(GameBroadcasts.normal(g.league))?.value
        val title=teams.event?.takeUnless{generic.matches(it.trim())}
        val number=edition.find(title.orEmpty()+" "+GameBroadcasts.normal(g.detail))?.value
        val canName=live && !g.dateOnly && now>=g.start && (now-g.start<8*HOUR || active || GameFinish.recent(g,now)) && number==null
        fun exact(t:String):Boolean{
            val value=GameBroadcasts.normal(t)
            if(sport!=null && league.find(value)?.value?.let{it!=sport}==true)return false
            if(number!=null && number !in value)return false
            return if(g.second.name.isNotBlank())teams.bothNormalized(value) else title!=null && value.contains(title)
        }
        val rows=ArrayList<Broadcast>()
        for((index,s) in stations.withIndex()){
            if(index and 31==0)check()
            val p=GuideWindow.program(guide[s.key].orEmpty(),now)
            if(p==null && (!canName || !GameBroadcasts.hasMatchup(s)))continue
            if(p==null || GameBroadcasts.hasMatchup(s) && FightSlots.generic(p) && !duel.containsMatchIn(p.description) && usable(p)){
                if(canName && GameBroadcasts.hasMatchup(s) && permitted(s) && teams.feed(s) &&
                    !FightSlots.offline(s.name+" "+s.guideName) && listOf(s.name,s.guideName).any(::exact) &&
                    teams.opposed(s.name) && teams.opposed(s.guideName) && !leagueConflict(g,s) &&
                    plausible(s.name+" "+s.guideName,g))
                    rows+=option(s,null,"Live game")
                continue
            }
            if(!g.dateOnly && (p.end<=g.start || abs(p.start-g.start)>90*60000L))continue
            if(!exact(p.title) && !(GameBroadcasts.descriptionAllowed(p) && !duel.containsMatchIn(p.title) && exact(p.description)))continue
            // Don't promote a rotating event slot that explicitly names a different matchup.
            if(g.second.name.isNotBlank() && (!teams.opposed(p.title) ||
                GameBroadcasts.hasMatchup(s) && (!teams.opposed(s.name) || !teams.opposed(s.guideName))))continue
            if(leagueConflict(g,s) || !plausible(s.name+" "+s.guideName,g) || !plausible(p.title,g))continue
            if(usable(p) && !FightSlots.offline(p.title) && permitted(s) && !FightSlots.offline(s.name+" "+s.guideName))rows+=option(s,p,"Live game")
        }
        return rows
    }
    // A partial EPG update can omit an already matched broadcast. Only keep the
    // same playlist entry while its evidence is valid. New listings take precedence.
    fun retained(old:List<Broadcast>,channels:List<Station>,guide:Map<String,List<Show>>,now:Long):List<Broadcast>{
        if(old.isEmpty())return emptyList()
        val remaining=old.filter{it.current && it.until!=null && it.until>now &&
            GuideWindow.program(guide[it.station.key].orEmpty(),now)==null}
        if(remaining.isEmpty())return emptyList()
        val keys=remaining.mapTo(hashSetOf()){it.station.key}
        val present=channels.filterTo(hashSetOf()){it.key in keys}
        return remaining.filter{it.station in present}
    }
    private val closed=setOf("REPLAY","FINAL","CANCELLED","POSTPONED","LISTING ENDED")
    fun near(f:Fight,now:Long)=f.state !in closed && (if(f.dateOnly)abs(f.start-now)<=36*HOUR
        else now>=(f.prelimStart?:f.start)-8*HOUR && (now<=f.start+18*HOUR || f.state.endsWith("LIVE")))
    private class Card(val f:Fight){
        private val name=GameBroadcasts.normal(f.title)
        private val id=code.find(name)?.value?.replace(" ","")
        private val named=name.trim().length>=8 && !generic.matches(name.trim())
        private val names=(f.card.filterNot{it.state=="CANCELLED" || it.state=="POSTPONED"}.map{listOf(it.a.name,it.b.name) to segment(it.section)}+
            listOf(duel.split(f.title) to GENERIC)).mapNotNull{(sides,part)->
            val pair=sides.map{GameBroadcasts.normal(it).trim().split(" ").lastOrNull{w->w !in setOf("jr","sr","ii","iii","iv")}.orEmpty()}
            if(pair.size==2 && pair.distinct().size==2 && pair.all{it.length>=3 && it !in setOf("tba","tbd","unknown")})pair to part else null}
        fun identify(text:String):String?{
            val line=GameBroadcasts.normal(text)
            val other=code.find(line)?.value?.replace(" ","")
            if(id!=null && other!=null && id!=other)return null
            val byId=id!=null && id==other
            val bout=names.firstOrNull{(pair,_)->pair.all{" $it " in line}}
            if(!byId && !(named && name in line) && bout==null)return null
            if(byId && duel.containsMatchIn(text) && names.isNotEmpty() && bout==null && name !in line)return null
            val part=segment(text)
            return if(part==GENERIC && !byId && name !in line)bout?.second?.takeUnless{it==MAIN}?:GENERIC else part
        }
        private fun conflicts(text:String):Boolean {
            val other=code.find(GameBroadcasts.normal(text))?.value?.replace(" ","")
            return id!=null && other!=null && id!=other
        }
        fun match(s:Station,p:Show?,now:Long):Broadcast?{
            val label=s.name+" "+s.guideName
            val namedPart=identify(s.name)?:identify(s.guideName)
            if(conflicts(label) || FightSlots.offline(label))return null
            if(p!=null){
                if(FightSlots.offline(p.title) || conflicts(p.title))return null
                val title=identify(p.title)
                val regional=FightSlots.regional(s)
                if(regional && namedPart==null){
                    val brand=network.find(s.name)?.value?:return null
                    if(title==null || !f.broadcaster.contains(brand,true))return null
                }
                val description=if(title==null && !duel.containsMatchIn(p.title) &&
                    (FightSlots.dedicated(s) || combat.containsMatchIn(p.title)) && !conflicts(p.description))
                    identify(p.description) else null
                val proof=title?:description
                if(proof!=null){
                    val explicit=segment(p.title)
                    val part=when{
                        explicit!=GENERIC->explicit
                        namedPart!=null && namedPart!=GENERIC->namedPart
                        else->proof
                    }
                    return option(s,p,part)
                }
                // Only a blank/generic guide can defer to the event name on a dedicated feed.
                if(!FightSlots.generic(p) || duel.containsMatchIn(p.description) || conflicts(p.description))return null
            }
            if(namedPart==null || !FightSlots.dedicated(s) && !duel.containsMatchIn(label))return null
            val stamp=FightSlots.time(label,f.start)
            if(stamp!=null && (stamp==Long.MIN_VALUE || abs(stamp-f.start)>36*HOUR || abs(stamp-now)>24*HOUR))return null
            if(stamp==null && f.dateOnly && !f.state.endsWith("LIVE") && GameCalendar.format(f.start,"yyyyMMdd")!=GameCalendar.format(now,"yyyyMMdd"))return null
            val part=segment(label).takeUnless{it==GENERIC}?:namedPart
            return option(s,null,part).copy(starts=stamp)
        }
    }
    fun fights(events:List<Fight>,stations:List<Station>,guide:Map<String,List<Show>>,now:Long,
               includeListings:Boolean=false):Map<String,List<Broadcast>>{
        val cards=events.filter{near(it,now)}.distinctBy{it.id}.map(::Card)
        if(cards.isEmpty())return emptyMap()
        val rows=mutableMapOf<String,MutableList<Broadcast>>()
        for(s in stations){
            val p=GuideWindow.program(guide[s.key].orEmpty(),now)
            val title=p?.title.orEmpty()
            val label=s.name+" "+s.guideName
            if(!combat.containsMatchIn(title) && !duel.containsMatchIn(title) && !combat.containsMatchIn(p?.category.orEmpty()) &&
               !combat.containsMatchIn(label) && !duel.containsMatchIn(label) &&
               cards.none{it.f.title.length>=8 && (title.contains(it.f.title,true) || label.contains(it.f.title,true))})continue
            if(!permitted(s) || p!=null && !usable(p)){if(cards.any{it.identify(label)!=null})GuardianActivity.note(GuardianActivity.Signal.REJECT);continue}
            for(c in cards)c.match(s,p,now)?.let{rows.getOrPut(c.f.id){mutableListOf()}.add(it)}
        }
        val result=mutableMapOf<String,List<Broadcast>>()
        for(c in cards){
            val candidates=rows[c.f.id]?:continue
            val sorted=FightSlots.classify(c.f,candidates,now,includeListings)
            if(sorted.isNotEmpty())result[c.f.id]=sorted
        }
        return result
    }
    fun status(f:Fight,options:List<Broadcast>,now:Long=System.currentTimeMillis())=GuardianPro.verified(f,now)
    fun compatible(part:String,other:String)=part==other || other==FULL || part==FULL && other==GENERIC
}
