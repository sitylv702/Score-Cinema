package com.niteowltv.player

/** Only rank candidates already matched to an event. This never changes the provider lineup. */
internal object EventPriority {
    // The event owns its order. Playlist categories are hints, never proof of coverage.
    private enum class Tier { PPV_8K_CATEGORY, CHANNEL_8K, COLLEGE_CATEGORY, PASS, PPV_CATEGORY, PPV, PASS_LABEL, GAME, EVENT, LEAGUE_NETWORK, NATIONAL, REGIONAL, INTERNATIONAL, LOCAL }
    // A provider category, never a channel resolution or evidence of this event.
    private val ppv8k=Regex("""\b(?:p[ /]*p[ /]*v|pay[ /]*per[ /]*view)[ /]*8[ /]*k\b""")
    fun ppv8kCategory(normalizedGroup:String)='8' in normalizedGroup && ppv8k.containsMatchIn(normalizedGroup)
    // This is the actual channel name. EPG titles, aliases and decoder measurements do not qualify.
    fun has8kName(s:Station)=s.name.contains("8K",ignoreCase=true)
    // Use the provider group for college priority. A channel name alone does not earn it.
    private val footballGroup=Regex("""\b(?:(?:ncaaf|ncaa football|college football|cfb) *p *p *v|p *p *v *(?:ncaaf|ncaa football|college football|cfb))\d*\b""")
    private val basketballGroup=Regex("""\b(?:(?:ncaa(?:b|m|w| basketball)?|college basketball) *p *p *v|p *p *v *(?:ncaa(?:b|m|w| basketball)?|college basketball))\d*\b""")
    private val collegeBall=setOf("ncaa men","ncaa women","ncaa basketball","ncaam","ncaaw","ncaab","college basketball",
        "men s college basketball","women s college basketball","ncaa men s basketball","ncaa women s basketball")
    private val ppv=Regex("""\b(?:(?:nhl|nba|nfl|mlb|ncaa|ufc|mma|boxing|sports?)?p\s*p\s*v(?:sports?|nhl|nba|nfl|mlb|ncaa|ufc|mma|boxing)?\d*|pay\s*per\s*view)\b""")
    private val pass=Regex("""\b(?:n ?b ?a ?l ?p|(?:n ?b ?a ?)?league ?pass)\d*\b""")
    private val nfl=Regex("""\b(?:nfl|(?:nfl )?(?:sunday ticket|game pass))\d*\b""")
    private val nba=Regex("""\b(?:nba|nbalp|nba lp|league ?pass)\d*\b""")
    private val mlb=Regex("""\b(?:mlb(?: ?tv)?|extra innings)\d*\b""")
    private val nhl=Regex("""\b(?:nhl(?: ?tv)?|cent(?:er|re) ice)\d*\b""")
    private val combat=Regex("""\b(?:ufc\d*|mma|boxing|boxeo|bkfc|pfl|rizin|bellator|one championship|fight pass|fight night|glory)\b""")
    private val leagueNetwork=mapOf(
        "nba" to Regex("""\bnba ?tv\b"""), "nfl" to Regex("""\bnfl ?network\b"""),
        "nhl" to Regex("""\bnhl ?network\b"""), "mlb" to Regex("""\bmlb ?network\b"""))
    private val national=Regex("""\b(?:espn(?:[0-9u]+| plus| deportes)?|fs[12]|fox sports|nbc sports|cbs sports|tnt|tbs|tru ?tv|prime video|peacock|golf channel|tennis channel|nfl network|nba tv|nbatv|mlb network|nhl network|espnews|sec network|big ten network|btn|national sports?|amazon prime video)\b""")
    private val regional=Regex("""\b(?:rsns?|regional sports?|fan ?duel sports(?: network)?|fdsn[a-z]*|bally sports|yes(?: network)?|msg(?:sn|\d+)?|madison square garden network|nesn|sny|altitude(?: sports)?|monumental sports|gotham sports|marquee sports|spectrum sportsnet|sportsnet (?:la|pittsburgh)|snla|nbcs(?:ba|b|ca|ph|nw)|nbc sports (?:bay area|boston|california|philadelphia|chicago|northwest|washington)|root sports|space city home network|schn|cbs sports regional|chsn|jazz plus|rip city television network|victory plus|arizona s family sports|sportsnet rocky mountain)\b""")
    private val abroad=Regex("""\b(?:sky sports|bein|dazn|eurosport\d*|tsn\d*|rds\d*|sportsnet|bt sport|tnt sports|premier sports|supersport\d*|international|canada|australia|uk|gb|mexico|latam)\b""")
    private val local=Regex("""\b(?:local(?:s| channels?)?|affiliates?|[kw][a-z]{3}|abc|cbs|nbc|fox|cw)\b""")
    private val localGroup=Regex("""\b(?:locals?|affiliates?)\b""")
    private val nationalLabel=Regex("""^(?:(?:us|usa) )?(?:abc|cbs|fox|nbc|amazon prime)(?: (?:east|west|hd|fhd|uhd|4k|sports|national))*$""")
    private val slot=Regex("""^(?:us |usa )?(?:(?:game|event|feed|live|channel|sports?) )?\d+(?: |$)""")
    private val fps=Regex("""\b(24|25|30|50|59|60|120)(?:[.]9[0-9]*)?\s*(?:fps|hz)\b|\b(?:720|1080|2160)p(24|25|30|50|60)\b""",RegexOption.IGNORE_CASE)
    private val aliases=mapOf("premier league" to "epl","champions league" to "ucl",
        "la liga" to "laliga","nascar cup" to "nascar","f1" to "formula 1",
        "ncaa football" to "cfb","ncaa men" to "ncaam","ncaa women" to "ncaaw")
    private class Profile(league:String){
        private val name=SportsEvidence.text(league)
        private val sport=SportsEvidence.text(Scoreboards.sport(league))
        private val alias=aliases[name]
        private val collegeGroup=when(name){
            "ncaa football","ncaaf","college football","cfb"->footballGroup
            in collegeBall->basketballGroup
            else->null
        }
        val first=if(name=="nba")Tier.PASS else Tier.PPV_8K_CATEGORY
        private val dedicated=when(name){
            "nfl"->nfl
            "nba"->nba
            "mlb"->mlb
            "nhl"->nhl
            else->if(sport=="combat sports" || combat.containsMatchIn(name))combat else null
        }
        private fun matches(text:String):Boolean{
            dedicated?.let{return it.containsMatchIn(text)}
            val words=" $text "
            return name.isNotBlank() && (words.contains(" $name ") || alias!=null && words.contains(" $alias ") ||
                sport.isNotBlank() && words.contains(" $sport "))
        }
        private fun leaguePass(text:String)=pass.containsMatchIn(text) && !text.contains("wnba")
        fun priority(s:Station):Int{
            val label=SportsEvidence.text(if(s.guideName==s.name)s.name else s.name+" "+s.guideName)
            val group=SportsEvidence.text(s.group)
            // Only a verified event inherits its playlist priority. The guide can name
            // a national broadcaster even when the actual feed is in a PPV category.
            val tier=when{
                name!="nba" && ppv8kCategory(group)->Tier.PPV_8K_CATEGORY
                name!="nba" && has8kName(s)->Tier.CHANNEL_8K
                collegeGroup?.containsMatchIn(group.replace('/',' '))==true->Tier.COLLEGE_CATEGORY
                name=="nba" && leaguePass(group)->Tier.PASS
                ppv.containsMatchIn(group)->Tier.PPV_CATEGORY
                ppv.containsMatchIn(label)->Tier.PPV
                name=="nba" && leaguePass(label)->Tier.PASS_LABEL
                localGroup.containsMatchIn(group)->Tier.LOCAL
                regional.containsMatchIn(label)->Tier.REGIONAL
                abroad.containsMatchIn(label)->Tier.INTERNATIONAL
                // Still require network coverage evidence before raising a league broadcaster.
                leagueNetwork[name]?.containsMatchIn(label)==true->Tier.LEAGUE_NETWORK
                national.containsMatchIn(label) || nationalLabel.matches(label)->Tier.NATIONAL
                matches(label)->Tier.GAME
                local.containsMatchIn(label)->Tier.LOCAL
                regional.containsMatchIn(group)->Tier.REGIONAL
                matches(group)->Tier.GAME
                GameBroadcasts.hasMatchup(s) || slot.containsMatchIn(label)->Tier.EVENT
                else->Tier.INTERNATIONAL
            }
            return tier.ordinal
        }
    }
    private data class Sample(val time:Long,val height:Int,val rate:Int,val pressure:Boolean)
    private val observations=linkedMapOf<String,Sample>()
    @Synchronized fun observe(key:String,height:Int,rate:Float,pressure:Boolean){
        if(height<=0 && rate<=0 && !pressure)return
        observations.remove(key)
        observations[key]=Sample(System.currentTimeMillis(),height,if(rate in 1f..240f)Math.round(rate) else 0,pressure)
        if(observations.size>256)observations.remove(observations.keys.first())
    }
    @Synchronized fun clear(){observations.clear();proven.clear()}
    @Synchronized private fun sample(key:String,now:Long)=observations[key]?.takeIf{now-it.time in 0..1800000L}
    private data class Rated(val feed:Broadcast,val tier:Int,val stability:Int,val provenHd:Boolean,val height:Int,val rate:Int)
    private val order=compareBy<Rated>{it.feed.availability.ordinal}.thenBy{it.tier}
        .thenByDescending{it.stability}.thenByDescending{it.provenHd}.thenByDescending{it.height}.thenByDescending{it.rate}
        .thenByDescending{it.feed.until!=null}
    fun rank(feeds:List<Broadcast>,league:String,quality:(String)->Int):List<Broadcast>{
        if(feeds.size<2)return feeds
        val profile=Profile(league)
        val now=System.currentTimeMillis()
        return feeds.map{feed->
            val s=feed.station
            val info=sample(s.key,now)
            val height=info?.height?.takeIf{it>0}?:when(feed.resolution){
                "4K"->2160;"FHD"->1080;"HD"->720;"SD"->480;else->0
            }
            val rate=info?.rate?.takeIf{it>0}?:fps.find(s.name)?.groupValues?.drop(1)?.firstNotNullOfOrNull{it.toIntOrNull()}?:0
            Rated(feed,profile.priority(s),quality(s.key)-(if(info?.pressure==true)4 else 0),
                info!=null && info.height>=1080 && !info.pressure,height,rate)
        }.sortedWith(order).distinctBy{it.feed.station.url}.map{it.feed}
    }
    // Never promote a cached hit across categories or bypass fresh event evidence.
    private data class Success(val start:Long,val key:String,val at:Long)
    private val proven=linkedMapOf<String,Success>()
    @Synchronized fun confirmed(game:Match,key:String,at:Long){
        proven.remove(game.id)
        if(proven.size>=32)proven.remove(proven.keys.first())
        proven[game.id]=Success(game.start,key,at)
    }
    @Synchronized fun preferred(game:Match,at:Long)=proven[game.id]?.takeIf{
        it.start==game.start && at-it.at in 0..1800000L
    }?.key
    // Keep the established quality ordering inside each tier across both tuners.
    fun day(feeds:List<Broadcast>,league:String):List<Broadcast>{
        val profile=Profile(league)
        return feeds.sortedWith(compareBy<Broadcast>{it.availability.ordinal}.thenBy{profile.priority(it.station)})
            .distinctBy{it.station.url}
    }
    fun firstTier(league:String,station:Station):Boolean{
        val profile=Profile(league)
        return profile.priority(station)==profile.first.ordinal
    }
    // A missing listing can justify a short-guide lookup, never an extra playback lease.
    fun dayLookups(g:Match,channels:List<Station>,fallback:Station?=null):List<Station>{
        val profile=Profile(g.league)
        val before=fallback?.let{profile.priority(it)}?:Int.MAX_VALUE
        if(before<=profile.first.ordinal)return emptyList()
        val candidates=channels.filter{it.streamId.isNotBlank() && it.url.isNotBlank() &&
            !GameBroadcasts.hasMatchup(it) && !SportsEvidence.blockedEventStation(it) && !EventCoverage.leagueConflict(g,it) &&
            !FightSlots.offline(it.name+" "+it.guideName)}
        val networks=if(before>Tier.EVENT.ordinal)GameBroadcasts.networkCandidates(g.networks,candidates).toHashSet() else emptySet()
        val best=preferred(g,System.currentTimeMillis())
        return candidates.mapNotNull{s->
            val tier=profile.priority(s)
            if(tier<before && (tier<=Tier.EVENT.ordinal || s in networks))s to tier else null
        }.sortedWith(compareBy<Pair<Station,Int>>{it.second}.thenByDescending{it.first.key==best}
            .thenByDescending{ChannelHistory.get(it.first.key)?.rank()?:0}).map{it.first}.distinctBy{it.key}
    }
    fun stations(rows:List<Station>,league:String):List<Station> =
        EventCoverage.rank(rows.map{EventCoverage.option(it,null,"Live game")},league).map{it.station}
}
