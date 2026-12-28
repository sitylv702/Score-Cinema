package com.niteowltv.player

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Only league-wide regular season tables qualify. Never rank a day's slate or a team's roster. */
internal object SeasonLeaders {
    val leagues=listOf("NFL","NBA","MLB","NHL","WNBA","NCAA Football","NCAA Men","NCAA Women")
    data class Top(val category:String,val number:String,val athlete:String,val team:String)
    data class Card(val top:Top,val name:String,val picture:String,val badge:String,val club:String)
    data class Table(val season:String,val cards:List<Card>)
    fun season(doc:JSONObject,now:Long):Pair<Int,String>? {
        val season=doc.optJSONArray("leagues").deskObjects().firstOrNull()?.optJSONObject("season")?:return null
        val year=season.optInt("year")
        if(year !in 2000..2100)return null
        // Some feeds flip to next spring before the current calendar year is over.
        val future=GameCalendar.instant(season.optString("startDate"))?.let{it>now}==true
        return if(future)year-1 to (year-1).toString() else year to season.optString("displayName").ifBlank{year.toString()}
    }
    private fun fields(l:String)=when(Scoreboards.feeds[l]?.substringBefore('/')){
        "football"->listOf("passingYards" to "PASSING YDS","rushingYards" to "RUSHING YDS","receivingYards" to "RECEIVING YDS","sacks" to "SACKS")
        "basketball"->listOf("pointsPerGame" to "POINTS / G","reboundsPerGame" to "REBOUNDS / G","assistsPerGame" to "ASSISTS / G","stealsPerGame" to "STEALS / G","blocksPerGame" to "BLOCKS / G")
        "baseball"->listOf("homeRuns" to "HOME RUNS","avg" to "BATTING AVG","RBIs" to "RBI","strikeouts" to "STRIKEOUTS")
        "hockey"->listOf("goals" to "GOALS","assists" to "ASSISTS","points" to "POINTS","savePct" to "SAVE PCT","shutouts" to "SHUTOUTS")
        else->emptyList()
    }
    fun root(l:String,year:Int)="https://sports.core.api.espn.com/v2/sports/"+Scoreboards.feeds.getValue(l).replace("/","/leagues/")+"/seasons/"+year
    fun parse(l:String,year:Int,doc:JSONObject):List<Top>{
        val base=root(l,year)
        fun ref(o:JSONObject?)=o?.optString("\$ref")?.substringBefore('?')?.replaceFirst("http://","https://").orEmpty()
        if(ref(doc)!="$base/types/2/leaders")return emptyList()
        fun id(item:JSONObject,key:String):String?{
            val path=ref(item.optJSONObject(key))
            val value=path.substringAfterLast('/')
            return value.takeIf{it.toLongOrNull()?.let{n->n>0}==true && path=="$base/${key}s/$it"}
        }
        val categories=doc.optJSONArray("categories").deskObjects().associateBy{it.optString("name").lowercase(Locale.US)}
        return fields(l).mapNotNull{(key,caption)->
            val first=categories[key.lowercase(Locale.US)]?.optJSONArray("leaders").deskObjects().firstOrNull()?:return@mapNotNull null
            val value=first.optDouble("value")
            if(!value.isFinite() || value<0 || value>1e7)return@mapNotNull null
            val number=when{
                key=="avg" || key=="savePct"->if(value<=1)String.format(Locale.US,"%.3f",value).removePrefix("0") else return@mapNotNull null
                key.endsWith("PerGame") || value%1!=0.0->String.format(Locale.US,"%.1f",value)
                else->String.format(Locale.US,"%,d",value.toInt())
            }
            Top(caption,number,id(first,"athlete")?:return@mapNotNull null,id(first,"team").orEmpty())
        }.take(4)
    }
    fun portrait(o:JSONObject)=AthleteArt.portrait(o)
    fun artwork(g:Match,board:JSONObject):Pair<String,String>{
        val contest=board.optJSONArray("events").deskObjects().flatMap{it.optJSONArray("competitions").deskObjects()}
            .find{g.id==g.league+"/"+it.optString("id")}?:return "" to ""
        fun photo(t:Side):String{
            if(t.teamId.isBlank())return ""
            val side=contest.optJSONArray("competitors").deskObjects().find{it.optJSONObject("team")?.optString("id")==t.teamId}?:return ""
            return side.optJSONArray("leaders").deskObjects().asSequence().flatMap{it.optJSONArray("leaders").deskObjects()}
                .mapNotNull{it.optJSONObject("athlete")}.filter{it.optBoolean("active",true) && it.optJSONObject("team")?.optString("id")==t.teamId}
                .map(::portrait).firstOrNull{it.isNotEmpty()}.orEmpty()
        }
        return photo(g.first) to photo(g.second)
    }
}

internal fun gameOfWeek(events:List<HomeEvent>,pins:SportsFollows.Selections,now:Long):HomeEvent?{
    val end=now+7*86400000L
    return events.asSequence().filter{e->
        val g=e.game
        g!=null && !e.fight && !e.boxing && !g.dateOnly && weekEligible(g,now) &&
            g.start<=end && g.first.name.isNotBlank() && g.second.name.isNotBlank() &&
            g.first.name!=g.second.name && g.league in Scoreboards.feeds && !g.league.startsWith("UFC")
    }.sortedWith(compareByDescending<HomeEvent>{pins.team(it)}.thenByDescending{it.league in pins.leagues}
        .thenByDescending{it.game?.context?.postseason==true}.thenByDescending{it.network.isNotBlank()}
        .thenBy{it.leaguePriority}.thenBy{it.start}.thenBy{it.id}).firstOrNull()
}

/** Reuse Director's canonical league choices, including its grouped NCAA and soccer follows.
 * A team favorite can affect ordering, never admission to the selected league set. */
internal object WeekFilter{
    const val FOLLOWING="Following Leagues"
    const val ALL="All Leagues"
    fun options(pins:SportsFollows.Selections)=
        (listOf(FOLLOWING,ALL)+pins.leagues.filter{it.isNotBlank()}.sorted()).distinct()
    fun restore(saved:String?,pins:SportsFollows.Selections)=
        saved?.takeIf{it==ALL || it in pins.leagues}?:FOLLOWING
    fun accepts(choice:String,pins:SportsFollows.Selections,league:String)=when(choice){
        ALL->true
        FOLLOWING->pins.favoriteLeague(league)
        else->choice in pins.leagues && pins.favoriteLeague(league) && ScheduleSports.includes(choice,league)
    }
}

// The look-ahead horizon limits future discovery. Only status ends an admitted game.
private fun weekEligible(g:Match,now:Long)=when(g.state){
    "post"->GameFinish.recent(g,now)
    "in","pre","delayed","unconfirmed"->g.start<=now+7*86400000L
    else->false
}

/** Preserve the league spotlights. For a single league the arrows step through its ranked games. */
internal fun weeklyGames(events:List<HomeEvent>,pins:SportsFollows.Selections,now:Long,
                         choice:String=WeekFilter.FOLLOWING,table:(String)->RankBook?={null}):List<HomeEvent>{
    val live=DirectorRules.rank(events.mapNotNull{it.game},pins.keys,now).associate{(it.game.league to it.game.id) to it.weight}
    val groups=events.filter{e->
        val g=e.game
        g!=null && e.id==g.id && e.league==g.league && !e.fight && !e.boxing && !g.dateOnly &&
            WeekFilter.accepts(choice,pins,e.league) && weekEligible(g,now) &&
            g.first.name.isNotBlank() && g.second.name.isNotBlank() && g.first.name!=g.second.name &&
            g.league in Scoreboards.feeds && Scoreboards.sport(g.league)!="Combat sports"
    }.distinctBy{it.league to it.id}.groupBy{it.league}
    val ranked=groups.flatMap{(league,items)->
        val order=table(league)?.overall.orEmpty().mapIndexedNotNull{i,r->
            r.entry.team.teamId.takeIf{it.isNotBlank() && r.entry.played>0}?.let{it to i}
        }.toMap()
        items.map{e->
            val g=e.game!!
            val a=order[g.first.teamId];val b=order[g.second.teamId]
            val ranks=if(a!=null && b!=null)maxOf(0,50-a-b-kotlin.math.abs(a-b)) else 0
            val rivalry=g.context?.headline?.contains("rival",true)==true
            val priority=(if(pins.team(e))2000 else 0)+(live[league to e.id]?:0)+(if(e.live)200 else 0)+
                (if(g.context?.postseason==true)110 else 0)+(if(rivalry)55 else 0)+ranks+
                (if(e.network.isNotBlank())2 else 0)
            e to priority
        }
    }.sortedWith(compareByDescending<Pair<HomeEvent,Int>>{it.second}.thenBy{it.first.start}
        .thenBy{it.first.league}.thenBy{it.first.id}).map{it.first}
    return if(groups.size>1 && (choice==WeekFilter.FOLLOWING || choice==WeekFilter.ALL))
        ranked.distinctBy{it.league} else ranked
}

/** Activity-scoped consumer of the existing desk, profile and verified publisher caches. */
internal open class DiscoveryData(a:PlayerActivity):NetworkData(a){
    private val clips by lazy{HighlightStore(a.applicationContext)}
    private val slots=Semaphore(3)
    private val client by lazy{Feeds.http.newBuilder().callTimeout(8,TimeUnit.SECONDS).build()}
    private val recent=mutableMapOf<String,Pair<Long,SeasonLeaders.Table>>()
    fun cached(l:String,now:Long)=recent[l]?.takeIf{now-it.first in 0..899999L}?.second
    open suspend fun board(l:String)=SportsDesk.get(l,"scoreboard",300000L)
    open suspend fun teams(l:String)=SportsDesk.get(l,"teams?limit=500&page=1",1800000L)?.let(SportsDesk::teams).orEmpty()
    // Construct URLs from known leagues and numeric IDs. Never follow arbitrary provider refs.
    open suspend fun core(url:String):JSONObject?=withContext(Dispatchers.IO){
        slots.withPermit{
            safe(null as JSONObject?){
                client.newCall(Request.Builder().url(url+"?lang=en&region=us").build()).readCancellable{r->
                    val body=r.body?:return@readCancellable null
                    if(!r.isSuccessful || body.source().request(1500001L))null else JSONObject(body.string())
                }
            }
        }
    }
    suspend fun leaders(l:String,now:Long):SeasonLeaders.Table?{
        cached(l,now)?.let{return it}
        if(l !in SeasonLeaders.leagues)return null
        val (year,label)=SeasonLeaders.season(board(l)?:return null,now)?:return null
        val base=SeasonLeaders.root(l,year)
        val doc=core("$base/types/2/leaders")?:return null
        val top=SeasonLeaders.parse(l,year,doc)
        if(top.isEmpty())return null
        val cards=coroutineScope{
            val marks=async{teams(l).associateBy{it.teamId}}
            val people=top.map{it.athlete}.distinct().associateWith{id->async{core("$base/athletes/$id")}}
            top.mapNotNull{stat->
                val person=people.getValue(stat.athlete).await()?:return@mapNotNull null
                if(person.optString("id")!=stat.athlete)return@mapNotNull null
                val name=person.optString("displayName").trim()
                if(name.isEmpty() || name=="null")return@mapNotNull null
                val current=AthleteArt.affiliation(person)
                val teamId=current.ifBlank{stat.team}
                val team=marks.await()[teamId]?.takeIf{it.teamId==teamId && teamId.isNotBlank()}
                SeasonLeaders.Card(stat,name,if(current=="conflict")"" else AthleteArt.portrait(person,teamId),team?.logo.orEmpty(),team?.short.orEmpty())
            }
        }
        if(cards.isEmpty())return null
        return SeasonLeaders.Table(label,cards).also{recent[l]=now to it}
    }
    open suspend fun videos(preferred:List<String>,now:Long,show:(List<Highlight>)->Unit)=coroutineScope{
        val store=withContext(Dispatchers.IO){clips}
        val families=(preferred.map(HighlightCoverage::family)+listOf("NFL","NBA","NHL","MLB","UFC")).distinct()
        val sources=families.mapNotNull{l->HighlightCatalog.sources.firstOrNull{it.league==l && it.team==null && it.playlist==null}}.take(4)
        val groups=linkedMapOf<String,List<Highlight>>()
        fun publish(){
            val rows=sources.flatMap{groups[it.channel].orEmpty()}.filter{HighlightFreshness.eligible(it.eventAt,now)}
            val sorted=rows.distinctBy{it.id}.sortedWith(compareBy<Highlight>{it.priority}.thenByDescending{it.eventAt})
            show((sorted.distinctBy{it.league}+sorted).distinctBy{it.game?.id?:it.id}.take(9))
        }
        for(s in sources)groups[s.channel]=store.cached(s)
        publish()
        // Bounded publisher refresh. A slow publisher never holds up the other cards.
        sources.map{s->launch{
            val update=safe(emptyList<Highlight>()){store.refresh(s).clips}
            if(update.isNotEmpty()){groups[s.channel]=update;publish()}
        }}.joinAll()
    }
}
