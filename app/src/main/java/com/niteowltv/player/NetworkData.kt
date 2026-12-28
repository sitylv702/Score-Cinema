package com.niteowltv.player

import kotlinx.coroutines.*

/** Narrow adapter over the existing validated, cached sports endpoints. */
internal open class NetworkData(val a:PlayerActivity){
    open suspend fun team(c:Club)=SportsDesk.detail(c.league,c.side)
    open suspend fun results(c:Club):List<Match>{
        val rows=SportsDesk.schedule(c.league,c.side)
        if(rows.isNotEmpty() || c.league !in Scoreboards.feeds)return rows
        // Older Director selections can lack a provider ID. Only use matching
        // games in the same league. Never guess an ID or change the saved pin.
        val now=ScheduleDates.today()
        val first=GameCalendar.shift(now,-14);val last=GameCalendar.shift(now,14)
        val matches=month(c.league,first,last).orEmpty()+accepted(first,last,setOf(c.league))
        return matches.filter{it.hasTeam(c)}.distinctBy{it.id}.sortedBy{it.start}
    }
    fun capped(l:String,date:String)=windows.capped(l,date)
    open suspend fun stats(c:Club)=SportsDesk.statistics(c.league,c.side)
    open suspend fun press(c:Club)=SportsDesk.news(c.league,c.side)
    open suspend fun roster(c:Club)=SportsDesk.roster(c.league,c.side)
    open suspend fun headlines(l:String,now:Long):List<SportsDesk.Headline> = withContext(Dispatchers.Default){
        val doc=SportsDesk.get(l,"news?limit=50",300000L)?:return@withContext emptyList()
        SportsDesk.headlines(doc,now).take(3)
    }
    private val store by lazy{ScheduleStore(a.cacheDir)}
    private val windows get()=store.windows
    // A range response can be partial even on HTTP 200. Read already accepted
    // single-day games in the same window without starting a second provider job.
    open suspend fun accepted(first:Long,last:Long,leagues:Set<String>):List<Match> = withContext(Dispatchers.Default){
        val end=ScheduleDates.key(last)
        val found=linkedMapOf<Pair<String,String>,Match>()
        for(g in windows.overlapping(first,last,leagues))found[g.league to g.id]=g
        var cursor=first
        while(ScheduleDates.key(cursor)<=end){
            ensureActive()
            for(g in store.available(cursor,leagues)){
                val key=g.league to g.id
                found[key]=ScoreVerification.reconcile(found[key],g)
            }
            cursor=GameCalendar.shift(cursor,1)
        }
        found.values.toList()
    }
    fun cached(l:String,first:Long,last:Long)=windows.peek(l,first,last)
    open suspend fun month(l:String,first:Long,last:Long)=windows.month(l,first,last)
    open suspend fun weeks(year:Int?)=windows.calendar(year)
    open suspend fun results(week:NflWeek)=windows.week(week)
    fun saved(week:NflWeek)=windows.savedWeek(week)
    // Only the bounded, parsed results survive the visit. No work is done outside Standings.
    private val books=linkedMapOf<Pair<String,String>,Pair<Long,RankBook>>()
    private fun valid(t:Long)=android.os.SystemClock.elapsedRealtime()-t in 0 until 600000L
    fun recent(l:String,y:String)=books[l to y]?.takeIf{valid(it.first)}?.second
    open suspend fun rankings(l:String,year:String):RankBook?{
        recent(l,year)?.let{return it}
        val result=withContext(Dispatchers.Default){
            val path=RankingFeed.path(l,year)
            val doc=SportsDesk.get(l,path,600000L,true)
                ?:if("level=3" in path)SportsDesk.get(l,RankingFeed.path("",year),600000L,true) else null
            doc?.let{RankingFeed.parse(l,it,year)}
        }?:return null
        if(books.size>=6)books.remove(books.keys.first())
        books[l to year]=android.os.SystemClock.elapsedRealtime() to result
        return result
    }
    open suspend fun tournament(b:RankBook):List<RankTable> = withContext(Dispatchers.Default){
        if(!b.needsField || b.year.length!=4)return@withContext emptyList()
        val national=b.league=="WNBA"
        val path=if(national)"standings?level=1&season="+b.year else "rankings?season="+b.year
        val doc=SportsDesk.get(b.league,path,600000L,national)?:return@withContext emptyList()
        RankingFeed.officialField(b,doc)
    }
    open suspend fun directory(l:String,accept:(List<Side>)->Unit)=LeagueDirectory.read(a,l){teams,_->accept(teams)}
    suspend fun <T> safe(default:T,read:suspend ()->T):T=try{read()}
        catch(e:CancellationException){throw e}catch(_:Exception){default}
}

internal fun Match.hasTeam(c:Club)=league==c.league && listOf(first,second).any{
    if(it.teamId.isNotBlank() && c.side.teamId.isNotBlank())it.teamId==c.side.teamId else it.name.equals(c.side.name,true)
}
internal fun Match.asEvent(now:Long):HomeEvent{
    val live=GuardianPro.live(this,now)
    val final=state=="post"
    val names=eventTitle.ifBlank{listOf(first.name,second.name).filter{it.isNotBlank()}.joinToString(" vs ")}
    val result=if((live||final) && first.score.isNotBlank() && second.score.isNotBlank())first.score+" – "+second.score else ""
    val at=when{final->GameFinish.label(this);live->detail.ifBlank{"Live"}
        state=="delayed"->detail.takeIf{it.contains("delay",true) || it.contains("suspend",true)}?:"Delayed"
        state=="unconfirmed" || state=="in"->GuardianPro.last(this)
        dateOnly->"Time TBA";else->GameCalendar.format(start,"h:mm a")}
    return HomeEvent(id,names,start,listOf(at,result).filter{it.isNotBlank()}.joinToString("  ·  "),live,false,
        listOf(first.logo,second.logo),league=league,phase=if(live)0 else if(final)2 else 1,
        score=result,network=networks.firstOrNull().orEmpty(),timeLabel=at,game=this)
}
