package com.niteowltv.player

import org.json.JSONObject

/** Standings are scoped to the feed's competition and played season. A playoff seed
 * is never an overall rank or, in college sports, evidence of tournament selection. */
internal data class Standing(
    val team:Side, val group:String, val division:String, val numbers:Map<String,String>,
    val pct:Double?, val conferencePct:Double?, val note:String
){
    val seed=numbers["Seed"]?.toIntOrNull()?.takeIf{it>0}
    val rank=numbers["#"]?.toIntOrNull()?.takeIf{it>0}
    val points=numbers["PTS"]?.toDoubleOrNull()
    val played=numbers["GP"]?.toIntOrNull() ?: listOf("W","L","T","OT").sumOf{numbers[it]?.toIntOrNull()?:0}
}
internal data class RankRow(val place:String,val entry:Standing)
internal data class RankTable(val title:String,val rows:List<RankRow>)
internal data class RankBook(
    val league:String,val year:String,val season:String,val seasons:List<String>,val teams:List<Standing>
){
    val columns=RankingFeed.columns(league,teams)
    val conferences=teams.map{it.group}.filter{it.isNotBlank()}.distinct()
    val divisions=teams.filter{it.division.isNotBlank()}.map{it.group to it.division}.distinct()
    val overall=RankingFeed.ordered(league,teams,false)
    val sections=teams.groupBy{it.group to it.division}.mapValues{RankingFeed.ordered(league,it.value,true)}
    val playoffs=RankingFeed.qualification(this)
    val needsField get()=league=="WNBA" || league.startsWith("NCAA")
    fun title(group:String,div:String):String{
        if(div.isBlank())return group.ifBlank{league}
        if(group.isBlank() || div.startsWith("$group ",true))return div
        val shorter=when(group){"American League"->"AL";"National League"->"NL";else->group}
        return shorter+"  /  "+div.removeSuffix(" Division")
    }
}
internal object RankingFeed {
    private val fields=mapOf(
        "wins" to "W","losses" to "L","ties" to "T","tiegames" to "T","draws" to "D","otlosses" to "OT","overtimelosses" to "OT",
        "winpercent" to "PCT","winpercentage" to "PCT","points" to "PTS","gamesplayed" to "GP",
        "regwins" to "RW","rotwins" to "ROW","pointsfor" to "PF","pointsagainst" to "PA",
        "avgpointsfor" to "PPG","avgpointsagainst" to "OPP","pointdifferential" to "DIFF","pointsdiff" to "DIFF",
        "differential" to "AVG","goalstotal" to "GF","goalsfor" to "GF","goalsagainst" to "GA","goaldifference" to "GD",
        "gamesbehind" to "GB","divisiongamesbehind" to "DGB","streak" to "STRK","vsdivision" to "DIV",
        "vsdiv" to "DIV","intradivision" to "DIV","divisionrecord" to "DIV","division" to "DIV",
        "vsconf" to "CONF","conference" to "CONF","vsconference" to "CONF","leaguewinpercent" to "CPCT",
        "playoffseed" to "Seed","rank" to "#","overall" to "REC","total" to "REC","lastten" to "L10",
        "lasttengames" to "L10","home" to "HOME","road" to "AWAY","away" to "AWAY"
    )
    private val level3=setOf("NBA","NFL","MLB","NHL")
    fun path(l:String,year:String):String {
        val params=listOfNotNull("level=3".takeIf{l in level3},
            year.takeIf{it.length==4 && it.all(Char::isDigit)}?.let{"season=$it"})
        return "standings"+if(params.isEmpty())"" else params.joinToString("&","?")
    }
    private fun JSONObject.clean(k:String)=optString(k).trim().takeUnless{it.equals("null",true)}.orEmpty()
    private fun JSONObject.year()=optInt("year").takeIf{it in 1850..2200}?.toString().orEmpty()
    private fun JSONObject.label()=clean("name").ifBlank{clean("displayName")}.ifBlank{clean("abbreviation")}
    private fun name(l:String,g:JSONObject):String {
        val n=g.label()
        return if(l=="NFL")when(n){
            "American Football Conference"->"AFC"
            "National Football Conference"->"NFC"
            else->n
        }else n
    }
    fun parse(l:String,doc:JSONObject,requested:String=""):RankBook?{
        val rows=linkedMapOf<String,Standing>()
        val years=linkedSetOf<String>()
        var display=""
        fun read(node:JSONObject,group:String,division:String,depth:Int){
            if(depth>5)return
            // A parent rollup must not hide a more specific row for the same team.
            for(child in node.optJSONArray("children").deskObjects()){
                val n=name(l,child)
                val div=child.optBoolean("isDivision") || (depth>0 && !child.optBoolean("isConference"))
                read(child,if(div)group else n,if(div)n else "",depth+1)
            }
            val table=node.optJSONObject("standings")?:node
            val entries=table.optJSONArray("entries").deskObjects()
            if(entries.isEmpty())return
            table.optInt("season").takeIf{it in 1850..2200}?.let{years+=it.toString()}
            if(display=="")display=table.clean("seasonDisplayName")
            for(e in entries){
                val t=SportsDesk.side(e.optJSONObject("team")?:continue)?:continue
                if(t.teamId in rows)continue
                val stats=linkedMapOf<String,String>()
                var pct:Double?=null
                var cpct:Double?=null
                for(s in e.optJSONArray("stats").deskObjects()){
                    // NCAA includes home, away and ranked-opponent splits with the same stat names.
                    if('_' in s.clean("type"))continue
                    val k=listOf("name","type","displayName").firstNotNullOfOrNull{
                        fields[s.clean(it).lowercase().filter(Char::isLetter)]
                    }?:continue
                    val value=s.clean("displayValue").ifEmpty{s.clean("value")}
                    if(value.isEmpty() || k in stats)continue
                    stats[k]=value.substringBefore(", ")
                    val raw=s.clean("value").toDoubleOrNull()?:value.toDoubleOrNull()
                    if(k=="PCT")pct=raw
                    if(k=="CPCT")cpct=raw
                }
                val record=stats["REC"]?.split("-")?.mapNotNull{it.toIntOrNull()}.orEmpty()
                if(record.size==2){
                    stats.putIfAbsent("W",record[0].toString());stats.putIfAbsent("L",record[1].toString())
                    if(pct==null && record.sum()>0)pct=record[0].toDouble()/record.sum()
                }
                val gr=e.optJSONObject("conference")?.label().orEmpty().ifBlank{group}
                val div=e.optJSONObject("division")?.label().orEmpty().ifBlank{division}
                rows[t.teamId]=Standing(t,gr,div,stats,pct,cpct,e.optJSONObject("note")?.clean("description").orEmpty())
            }
        }
        read(doc,"","",0)
        if(years.size>1 || rows.isEmpty())return null
        // Off-season root metadata can already refer to next year.
        val season=years.singleOrNull()?:doc.optJSONObject("season")?.year().orEmpty().ifBlank{requested}
        if(requested.isNotBlank() && season!=requested)return null
        val choices=(doc.optJSONArray("seasons").deskObjects().map{it.year()}+season).filter{it.isNotBlank()}.distinct()
        return RankBook(l,season,display.ifBlank{season},choices,rows.values.toList())
    }
    fun columns(l:String,rows:List<Standing>):List<String>{
        val order=when{
            l=="NCAA Football"->"CONF CPCT REC PF PA DIFF HOME AWAY STRK"
            l.startsWith("NCAA") && Scoreboards.sport(l)=="Basketball"->"CONF CPCT W L PCT PPG OPP HOME AWAY STRK"
            l.startsWith("NCAA")->"CONF CPCT REC W L T PTS PCT PF PA STRK"
            else->when(Scoreboards.sport(l)){
                "Football"->"W L T PCT PF PA DIFF DIV CONF STRK"
                "Basketball"->"W L PCT GB PPG OPP AVG HOME AWAY L10 STRK"
                "Baseball"->"GP W L PCT DGB PF PA DIFF L10 STRK"
                "Hockey"->"GP W L OT PTS RW ROW PF PA DIFF STRK"
                "Soccer"->"GP W D T L PF PA DIFF GF GA GD PTS"
                else->"GP W L T D OT PTS PCT PF PA DIFF STRK"
            }
        }
        return order.split(' ').filter{k->rows.any{k in it.numbers}}.take(11).ifEmpty{listOf("REC")}
    }
    fun caption(l:String,k:String)=when(k){
        "CPCT"->"C.PCT";"AVG"->"+/−";"DGB"->"DIV GB"
        "PF","PA"->when(Scoreboards.sport(l)){
            "Soccer","Hockey"->if(k=="PF")"GF" else "GA"
            "Baseball"->if(k=="PF")"RS" else "RA"
            else->k
        }
        "T"->if(Scoreboards.sport(l)=="Soccer")"D" else "T"
        "DIFF"->if(Scoreboards.sport(l)=="Soccer")"GD" else k
        else->k
    }
    // Within a table, use explicit ranks first. Never use alphabetical order as a tiebreak.
    fun ordered(l:String,src:List<Standing>,section:Boolean):List<RankRow>{
        val sport=Scoreboards.sport(l)
        val ranked=(section || src.map{it.group}.distinct().size==1) && src.all{it.rank!=null} && src.distinctBy{it.rank}.size==src.size
        if(ranked)return src.sortedBy{it.rank}.map{RankRow(it.rank.toString(),it)}
        val college=section && l.startsWith("NCAA") && src.any{it.conferencePct!=null}
        val allowSeed=section && (l in level3 || l=="WNBA" || college)
        val seeds=allowSeed && src.all{it.seed!=null} && src.distinctBy{it.seed}.size==src.size
        fun score(t:Standing):Double?=when{
            college->t.conferencePct
            sport=="Hockey" || sport=="Soccer"->t.points
            else->t.pct?:t.numbers["W"]?.toDoubleOrNull()?:t.points
        }
        val cmp=compareByDescending<Standing>{score(it)}.thenBy{if(seeds)it.seed else null}
        val sorted=src.sortedWith(cmp)
        var pos=0
        return sorted.mapIndexed{i,t->
            if(i==0 || cmp.compare(sorted[i-1],t)!=0)pos=i+1
            RankRow(if(score(t)==null)"–" else pos.toString(),t)
        }
    }
    private fun seeded(rows:List<Standing>,count:Int,rank:(Standing)->Int?):List<RankRow>{
        val by=rows.filter{rank(it)!=null}.groupBy(rank)
        return (1..count).map{i->
            val team=by[i]?.singleOrNull()?.takeIf{it.played>0}?:return emptyList()
            RankRow(i.toString(),team)
        }
    }
    /** Qualification bands, not a prediction or a claim that teams have clinched. */
    fun qualification(b:RankBook):List<RankTable>{
        val result=mutableListOf<RankTable>()
        val year=b.year.toIntOrNull()?:return emptyList()
        fun add(title:String,rows:List<RankRow>){if(rows.isNotEmpty())result+=RankTable(title,rows)}
        for((name,group) in b.teams.groupBy{it.group}){
            if(name.isBlank())continue
            when{
                b.league=="NFL" && year>=2020 || b.league=="MLB" && year>=2022->{
                    val winners=if(b.league=="NFL")4 else 3
                    val field=seeded(group,winners+3){it.seed}
                    if(field.take(winners).map{it.entry.division}.filter{it!=""}.distinct().size!=winners)continue
                    add("$name  /  Division leaders",field.take(winners))
                    add("$name  /  Wild cards",field.drop(winners))
                }
                b.league=="NBA" && year>=2021->{
                    val field=seeded(group,10){it.seed}
                    add("$name  /  Top six",field.take(6));add("$name  /  Play-in",field.drop(6))
                }
                b.league=="NHL" && year>=2022->{
                    val divs=group.groupBy{it.division}
                    val order=seeded(group,group.size){it.seed}
                    if(order.isEmpty() || divs.size!=2 || divs.keys.contains("") || divs.values.any{it.size<3})continue
                    val auto=divs.mapValues{(_,div)->order.filter{it.entry in div}.take(3)}
                    val top=auto.values.flatten().toSet()
                    for((div,teams) in auto)add(b.title(name,div)+"  /  Top 3",teams.mapIndexed{i,r->r.copy(place=(i+1).toString())})
                    add("$name  /  Wild cards",order.filterNot{it in top}.take(2).mapIndexed{i,r->r.copy(place="W"+(i+1))})
                }
                b.league=="MLS" && year in 2023..2026->{
                    val field=seeded(group,9){it.rank}
                    add("$name  /  Round one",field.take(7));add("$name  /  Wild card",field.drop(7))
                }
                b.league!="WNBA" && !b.league.startsWith("NCAA")->{
                    for((note,teams) in group.filter{it.note.isNotBlank() && !it.note.contains("relegat",true)}.groupBy{it.note})
                        add(note,teams.sortedBy{it.rank}.map{RankRow(it.rank?.toString()?:"–",it)})
                }
            }
        }
        return result
    }
    fun officialField(b:RankBook,doc:JSONObject):List<RankTable>{
        val byId=b.teams.associateBy{it.team.teamId}
        if(b.league=="WNBA"){
            val league=parse("WNBA",doc,b.year)?:return emptyList()
            if(league.conferences.isNotEmpty() || league.teams.map{it.team.teamId}.toSet()!=byId.keys || (b.year.toIntOrNull()?:0)<2016)return emptyList()
            val seeds=league.teams.associateBy{it.team.teamId}
            if(b.teams.any{t->listOf("W","L").any{seeds[t.team.teamId]?.numbers?.get(it)!=t.numbers[it]}})return emptyList()
            val field=seeded(b.teams,8){seeds[it.team.teamId]?.seed}
            return if(field.size==8)listOf(RankTable("WNBA  /  League top eight",field)) else emptyList()
        }
        // Do not treat AP, coaches or committee polls as a confirmed bracket.
        return doc.optJSONArray("rankings").deskObjects().mapNotNull{ranking->
            if(ranking.clean("type")!="tournament" || ranking.optJSONObject("season")?.year()!=b.year)return@mapNotNull null
            val name=ranking.label().takeIf{it.isNotEmpty()}?:return@mapNotNull null
            val teams=ranking.optJSONArray("ranks").deskObjects().mapNotNull{r->
                val team=byId[r.optJSONObject("team")?.clean("id")]?:return@mapNotNull null
                val pos=r.optInt("current").takeIf{it>0}?:return@mapNotNull null
                RankRow(pos.toString(),team)
            }.sortedBy{it.place.toInt()}
            if(teams.isEmpty() || teams.distinctBy{it.entry.team.teamId}.size!=teams.size || teams.distinctBy{it.place}.size!=teams.size)null else RankTable(name,teams)
        }
    }
}
