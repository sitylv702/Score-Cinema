package com.niteowltv.player

import java.util.Locale
import java.util.TreeMap

/** Session-scoped to one provider playlist. Construct and update on the classification worker. */
internal object SportsEvidence {
    private fun words(pattern:String)=Regex("(?<![a-z0-9])(?:$pattern)(?![a-z0-9])")
    private val separators=Regex("[^a-z0-9/]+")
    fun text(raw:String)=separators.replace(raw.lowercase(Locale.ROOT).replace("18+","adult").replace("18 +","adult")," ").trim()
    private val excluded=words("movies?|cinema|films?|vod|drama|comedy|documentary|series|entertainment|lifestyle|shopping|cartoons?|kids|weather|music|adult|xxx|porn[a-z]*|18 plus|playboy|hustler|cnn|msnbc|newsmax|cnbc|fox news|bbc news|sky news|hbo|starz|cinemax|hallmark|disney|netflix|amc")
    private val adult=words("adult|xxx|porn[a-z]*|playboy|hustler")
    private val news=words("news")
    private val sportsNews=words("sky sports news|espn news|sports news|fox sports news")
    private val networks=words("espn(?:news|deportes|[0-9u]+)?|fs[12]|fox sports|sky sports|tnt sports|bein(?: sports)?|eurosport[0-9]*|dazn|sportsnet|nesn|msg(?:sn)?|sny|yes network|monumental sports|fanduel sports network|bally sports|nbc sports|nbcs[a-z]+|altitude sports|marquee sports|tsn[0-9]?|rds[0-9]?|nfl network|nba tv|mlb network|nhl network|golf channel|tennis channel|motortrend|knighttime|vegas 34|space city home network|gotham sports|new england sports network")
    private val discipline=words("sports?|deportes|nfl|nba|wnba|nhl|mlb|ncaa[a-z]*|football|basketball|baseball|hockey|soccer|cricket|rugby|golf|tennis|volleyball|cycling|athletics|lacrosse|softball|motorsports?|formula (?:one|1)|f1|nascar|indycar|motogp|racing|wwe|aew|wrestling|wrestlemania|bkfc|bare knuckle|rizin|one championship|ufc|mma|bellator|pfl|boxing|boxeo|kickboxing|ufc[0-9]+")
    private val ppv=words("ppv[0-9]*|pay per view")

    private val soccer=words("epl|ucl|soccer|futbol|laliga|uefa|fifa|premier league|champions league|bundesliga|la liga|mls")
    private val combat=words("ufc[0-9]+|bellator|pfl|rizin|one championship")
    private val bareKnuckle=words("bkfc|bare knuckle")
    private val generic=Regex("(?:us |uk |ca )?(?:(?:sports? |ppv |live |event |events |channel |feed |main |hd |sd |fhd |uhd |one |two |three |[0-9]+ )+)")
    fun blocked(value:String):Boolean{
        val cleaned=value.replace("world wrestling entertainment","wwe").replace("world series","world baseball championship")
            .replace("cup series","cup championship").replace("college world baseball championship","college baseball")
            .replace("wwe survivor series","wwe survivor").replace("ufc contender series","ufc contender")
        return excluded.containsMatchIn(cleaned) || news.containsMatchIn(cleaned) && !sportsNews.containsMatchIn(cleaned)
    }
    fun blockedStation(s:Station):Boolean {
        s.sportsEvidence?.let{return it.banned}
        return blockedStation(text(s.name+" "+s.guideName),text(s.group))
    }
    private fun blockedStation(name:String,group:String)=
        blocked(name) || adult.containsMatchIn(group) || blocked(group) && !networks.containsMatchIn(name)
    // A bad category is not a reason to drop an exact event feed. Never relax
    // exclusions on the station itself, adult restrictions or account access.
    fun blockedEventStation(s:Station):Boolean{
        if(!blockedStation(s))return false
        val group=text(s.group)
        val name=text(s.name+" "+s.guideName)
        return adult.containsMatchIn(group) || name.isBlank() || blocked(name) ||
            !(ppv.containsMatchIn(name) || discipline.containsMatchIn(name) || GameBroadcasts.hasMatchup(s))
    }
    fun blockedShow(s:Show)=blocked(text(s.category+" "+s.title))
    fun ppvStation(s:Station)=ppv.containsMatchIn(text(s.name+" "+s.group+" "+s.guideName))
    private fun sporting(t:String)=discipline.containsMatchIn(t)||networks.containsMatchIn(t)||soccer.containsMatchIn(t)||
        SportsCatalog.categories.any{(name,re)->name!="PPV Events" && re.containsMatchIn(t)}
    data class Base(val station:Station,val tags:String,val banned:Boolean,val known:Boolean,val groupOnly:Boolean,val pay:Boolean)
    fun base(s:Station):Base {
        s.sportsEvidence?.let{return it}
        val display=text(s.name+" "+s.guideName)
        val group=text(s.group)
        if(blockedStation(display,group))
            return Base(s,"",true,false,false,false).also{s.sportsEvidence=it}
        val name=display+" "+text(s.id)
        val pay=ppv.containsMatchIn(name)||ppv.containsMatchIn(group)
        val strong=if(pay)sporting(display.replace("sports","").replace("sport "," ")) else sporting(name)
        // A mixed PPV group needs evidence from the actual feed, event, or current listing.
        val groupOnly=!strong && (generic.matches(text(s.name)+" ") || !pay && GameBroadcasts.hasMatchup(s)) &&
            sporting(group) && (!pay || sporting(group.replace("sports","").replace("sport","")))
        return Base(s,"$name $group",false,strong,groupOnly,pay).also{s.sportsEvidence=it}
    }
    fun buckets(base:Base,show:Show?,event:String?=null):Set<String>{
        if(base.banned)return emptySet()
        val epg=show?.let{text(it.title+" "+it.category)}.orEmpty()
        val programSports=show!=null && !blockedShow(show) && sporting(epg)
        if(!base.known && !base.groupOnly && !programSports && event==null)return emptySet()
        if(show!=null && blockedShow(show) && (base.pay || !networks.containsMatchIn(text(base.station.name+" "+base.station.guideName))))return emptySet()
        val evidence=base.tags+" "+event.orEmpty().lowercase(Locale.ROOT)+if(programSports)" "+epg else ""
        val buckets=linkedSetOf(SportsCatalog.ALL)
        SportsCatalog.categories.forEach{(name,re)->if(name!="PPV Events" && re.containsMatchIn(evidence))buckets+=name}
        if(base.pay)buckets+="PPV Events"
        if(bareKnuckle.containsMatchIn(evidence))buckets+="Boxing"
        if(combat.containsMatchIn(evidence))buckets+="UFC / MMA"
        if(soccer.containsMatchIn(evidence))buckets+="Soccer"
        if(base.station.group.isNotBlank())buckets+="› "+base.station.group
        return buckets
    }
}

/** Ordered membership is maintained per bucket. Only affected buckets are copied for publication. */
internal class SportsIndex(channels:List<Station>) {
    private val byKey=HashMap<String,Int>()
    private val bases=ArrayList<SportsEvidence.Base>()
    private val groups=linkedMapOf<String,TreeMap<Int,Station>>()
    private val membership=HashMap<Int,Set<String>>()
    private val dirty=linkedSetOf<String>()
    private var published=emptyMap<String,List<Station>>()
    private val eventStations=mutableMapOf<String,String>()
    private var previousOwner:Any?=null
    private var previousGuide=emptyMap<String,List<Show>>()
    private val boundaries=TreeMap<Long,MutableSet<String>>()
    private val next=mutableMapOf<String,Long>()
    private val streams=HashSet<String>()
    private val guideIds=HashSet<Pair<String,String>>()
    init{
        SportsCatalog.labels.forEach{groups[it]=TreeMap();dirty.add(it)}
        append(channels)
    }
    internal fun append(channels:List<Station>){
        for(s in channels){
            if(s.streamId.isNotBlank() && s.streamId in streams)continue
            val b=SportsEvidence.base(s)
            if(b.banned || s.key in byKey)continue
            if(s.id.isNotBlank() && !guideIds.add(s.id.lowercase(Locale.ROOT) to SportsEvidence.text(s.name)))continue
            val i=bases.size;bases.add(b);byKey[s.key]=i
            if(s.streamId.isNotBlank())streams.add(s.streamId)
            apply(i,null)
        }
    }
    private fun apply(i:Int,show:Show?){
        val b=bases[i];val old=membership[i].orEmpty();val updated=SportsEvidence.buckets(b,show,eventStations[b.station.key])
        if(old==updated)return
        membership[i]=updated
        for(k in old-updated){groups[k]?.remove(i);dirty.add(k)}
        for(k in updated-old){groups.getOrPut(k){TreeMap()}[i]=b.station;dirty.add(k)}
    }
    @Synchronized fun update(guide:Map<String,List<Show>>,now:Long,keys:Set<String>?=null,events:Map<String,String> = emptyMap(),owner:Any?=null):Map<String,List<Station>>{
        val changed=linkedSetOf<String>()
        if(eventStations!=events){
            for(k in eventStations.keys+events.keys)if(eventStations[k]!=events[k])changed+=k
            eventStations.clear();eventStations.putAll(events)
        }
        while(boundaries.isNotEmpty() && boundaries.firstKey()<=now)changed+=boundaries.pollFirstEntry()!!.value
        if(previousGuide!==guide){
            if(keys!=null && previousOwner===owner)changed+=keys else for(k in previousGuide.keys+guide.keys)if(previousGuide[k]!==guide[k])changed+=k
            previousGuide=guide
        }
        previousOwner=owner
        for(k in changed){
            val i=byKey[k]?:continue
            next.remove(k)?.let{t->boundaries[t]?.let{it.remove(k);if(it.isEmpty())boundaries.remove(t)}}
            val listings=guide[k].orEmpty()
            val active=GuideWindow.program(listings,now)
            apply(i,active)
            val edge=active?.end?:listings.asSequence().map{it.start}.filter{it>now}.minOrNull()
            if(edge!=null){next[k]=edge;boundaries.getOrPut(edge){mutableSetOf()}.add(k)}
        }
        return snapshot()
    }
    @Synchronized fun snapshot():Map<String,List<Station>>{
        if(dirty.isEmpty())return published
        val out=LinkedHashMap(published)
        for(k in dirty){val values=groups.getValue(k).values;if(values.isEmpty() && k !in SportsCatalog.labels)out.remove(k) else out[k]=values.toList()}
        dirty.clear();published=out;return published
    }
}
