package com.niteowltv.player

import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.concurrent.TimeUnit
import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun JSONArray?.deskObjects()=List(this?.length()?:0){this?.optJSONObject(it)}.filterNotNull()
internal data class TeamPage(val team:Side,val standing:String,val records:List<String>,val next:List<Match>,val totals:List<String>,val color:String="",val alternate:String="",val location:String="",val nickname:String="")
internal object SportsDesk{
    private val numeric=Regex("[0-9]{1,15}")
    private fun String.safe()=trim().takeUnless{it.equals("null",true)}.orEmpty().take(160)
    private val client by lazy{Feeds.http.newBuilder().callTimeout(8,TimeUnit.SECONDS).build()}
    private val gate=Mutex()
    private var limited=0L
    private val errors=linkedMapOf<String,Long>()
    private val cache=linkedMapOf<String,Pair<Long,JSONObject>>()
    // Read only when requested. No external user identifiers or playlist metadata.
    internal suspend fun get(league:String,path:String,ttl:Long,table:Boolean=false):JSONObject?=withContext(Dispatchers.IO){
        val sport=Scoreboards.feeds[league]?:return@withContext null
        val key=sport+"/"+path
        gate.withLock{
            val now=System.currentTimeMillis()
            cache.entries.removeAll{now-it.value.first !in 0..1800000L}
            cache[key]?.takeIf{now-it.first in 0 until ttl}?.let{return@withLock it.second}
            errors.entries.removeAll{it.value<=now}
            val prior=if(path.endsWith("/schedule"))cache[key]?.second else null
            if(now<limited || key in errors)return@withLock prior
            try{
                val url="https://site.api.espn.com/apis/"+(if(table)"v2" else "site/v2")+"/sports/"+key
                // NCAA basketball tables include hundreds of teams and many statistical splits.
                // Keep that larger response out of the shared JSON cache. NetworkData retains compact rows.
                val collegeTable=table && league.startsWith("NCAA") && path.substringBefore('?')=="standings"
                val limit=if(collegeTable)10_000_000L else 4_000_000L
                val doc=client.newCall(okhttp3.Request.Builder().url(url).build()).readCancellable{r->
                    if(r.code in listOf(429,503)){
                        limited=now+(r.header("Retry-After")?.toLongOrNull()?.coerceIn(60,3600)?:120)*1000L
                    }
                    val body=r.body?:throw IOException()
                    if(!r.isSuccessful || body.contentLength()>limit || body.source().request(limit+1))throw IOException()
                    JSONObject(body.string())
                }
                if(path.endsWith("/schedule")){
                    val id=path.substringAfter("teams/").substringBefore('/')
                    val matches=doc.optJSONArray("events")
                    if(doc.optJSONObject("team")?.optString("id")!=id || matches==null || matches.length()==0 ||
                        !doc.isNull("error") || (doc.optJSONArray("errors")?.length()?:0)>0)throw IOException()
                }
                if(collegeTable)return@withLock doc
                if(cache.size>=5)cache.remove(cache.keys.first())
                cache[key]=now to doc
                doc
            }catch(e:CancellationException){throw e}catch(_:Exception){
                GuardianActivity.note(GuardianActivity.Signal.API)
                errors[key]=now+120000L;prior
            }
        }
    }
    internal fun side(t:JSONObject):Side?{
        val id=t.optString("id");val name=t.optString("displayName").safe()
        if(!numeric.matches(id) || name.isEmpty())return null
        val record=t.optJSONObject("record")?.optJSONArray("items").deskObjects().firstOrNull{it.optString("type")=="total"}?.optString("summary").orEmpty()
        val logo=(listOf(t.optString("logo"))+t.optJSONArray("logos").deskObjects().map{it.optString("href")})
            .firstOrNull{it.startsWith("https://") && it.length<=1024}.orEmpty()
        return Side(name,t.optString("abbreviation").safe().ifEmpty{name},logo,teamId=id,record=record)
    }
    fun teams(doc:JSONObject):List<Side> = doc.optJSONArray("sports").deskObjects().flatMap{it.optJSONArray("leagues").deskObjects()}
        .flatMap{it.optJSONArray("teams").deskObjects()}.mapNotNull{it.optJSONObject("team")?.let(::side)}
        .distinctBy{it.teamId}.sortedBy{it.name}
    suspend fun teams(league:String):List<Side>{
        val all=linkedMapOf<String,Side>()
        for(page in 1..40){
            val doc=get(league,"teams?limit=500&page=$page",1800000L)?:return emptyList()
            val rows=teams(doc)
            val before=all.size
            rows.forEach{all[it.teamId]=it}
            val count=doc.optInt("count",0)
            val pages=doc.optInt("pageCount",0)
            if(pages>0 && page>=pages || count>0 && all.size>=count || pages==0 && count==0 && rows.size<500)
                return LeagueDirectory.sorted(all.values.toList())
            if(before==all.size)return emptyList()
        }
        return emptyList()
    }
    fun standings(doc:JSONObject):List<Side>{
        val rows=mutableListOf<Side>()
        fun read(group:JSONObject,depth:Int){
            if(depth>4)return
            val name=group.optString("name").safe()
            val table=group.optJSONObject("standings")?:group
            for(entry in table.optJSONArray("entries").deskObjects()){
                val t=side(entry.optJSONObject("team")?:continue)?:continue
                val stats=entry.optJSONArray("stats").deskObjects().associate{stat->
                    stat.optString("name") to stat.optString("displayValue").safe()
                }
                val record=listOfNotNull(stats["wins"],stats["losses"],stats["ties"]).filter(String::isNotBlank)
                val fields=listOf(name,stats["playoffSeed"]?.takeIf{it.isNotBlank()}?.let{"Seed $it"}.orEmpty(),
                    if(record.size>=2)record.joinToString("–") else stats["overall"].orEmpty(),
                    stats["points"]?.takeIf{it.isNotBlank()}?.let{"$it pts"}.orEmpty())
                rows+=t.copy(record=fields.filter(String::isNotBlank).joinToString(" · "))
            }
            group.optJSONArray("children").deskObjects().forEach{read(it,depth+1)}
        }
        read(doc,0)
        return rows.distinctBy{it.teamId}
    }
    suspend fun standings(league:String)=get(league,"standings",600000L,true)?.let{standings(it)}.orEmpty()
    fun teamPage(league:String,wanted:Side,doc:JSONObject):TeamPage?{
        val t=doc.optJSONObject("team")?:return null
        val team=side(t)?.takeIf{it.teamId==wanted.teamId && it.name.equals(wanted.name,true)}?:return null
        val sections=t.optJSONObject("record")?.optJSONArray("items").deskObjects()
        val records=sections.mapNotNull{row->
            val name=row.optString("description").safe().ifEmpty{row.optString("type").safe()}
            val summary=row.optString("summary").safe()
            if(name.isBlank() || summary.isBlank())null else "$name  •  $summary"
        }.distinct()
        val totals=stats(sections.firstOrNull{it.optString("type")=="total"}?.optJSONArray("stats"))
        val next=schedule(league,team,JSONObject().put("events",t.optJSONArray("nextEvent")?:JSONArray()))
        return TeamPage(team,t.optString("standingSummary").safe(),records,next,totals,t.optString("color"),t.optString("alternateColor"),t.optString("location").safe(),t.optString("name").safe())
    }
    suspend fun detail(league:String,t:Side):TeamPage?{
        if(!numeric.matches(t.teamId))return null
        return get(league,"teams/"+t.teamId,300000L)?.let{teamPage(league,t,it)}
    }
    fun schedule(league:String,t:Side,root:JSONObject):List<Match>{
        if(!numeric.matches(t.teamId))return emptyList()
        val id=root.optJSONObject("team")?.optString("id")
        if(!id.isNullOrBlank() && id!=t.teamId)return emptyList()
        return runCatching{Scoreboards.parse(league,root.toString()).filter{g->
            listOf(g.first,g.second).any{it.teamId==t.teamId && (id==t.teamId || it.name.equals(t.name,true))}
        }.sortedBy{it.start}}.getOrDefault(emptyList())
    }
    suspend fun schedule(league:String,t:Side):List<Match>{
        if(!numeric.matches(t.teamId))return emptyList()
        val root=get(league,"teams/"+t.teamId+"/schedule",120000L)?:return emptyList()
        return withContext(Dispatchers.Default){schedule(league,t,root)}
    }
    private fun stats(array:JSONArray?):List<String> = array.deskObjects().mapNotNull{stat->
        val label=listOf("displayName","shortDisplayName","name","abbreviation").firstNotNullOfOrNull{
            stat.optString(it).safe().takeIf(String::isNotEmpty)
        }?:return@mapNotNull null
        val value=stat.optString("displayValue").safe().ifEmpty{stat.optString("value").safe()}
        if(value.isEmpty() || value=="--" || value=="NaN")null else "$label  •  $value"
    }.distinct()
    fun statistics(doc:JSONObject,t:Side):List<String>{
        if(!numeric.matches(t.teamId))return emptyList()
        val team=doc.optJSONObject("team")
        val id=team?.optString("id").orEmpty().ifEmpty{doc.optString("teamId")}
        val name=team?.optString("displayName").orEmpty()
        if(id.isNotEmpty() && id!=t.teamId || name.isNotEmpty() && !name.equals(t.name,true))return emptyList()
        val results=doc.optJSONObject("results")?:doc
        val split=results.optJSONObject("splits")?:results
        return split.optJSONArray("categories").deskObjects().mapNotNull{group->
            val rows=stats(group.optJSONArray("stats"))
            if(rows.isEmpty())return@mapNotNull null
            val label=group.optString("displayName").safe().ifEmpty{group.optString("name").safe()}
            (listOf(label).filter{it.isNotEmpty()}+rows).joinToString("\n")
        }
    }
    suspend fun statistics(league:String,t:Side):List<String>{
        if(!numeric.matches(t.teamId))return emptyList()
        val doc=get(league,"teams/"+t.teamId+"/statistics",300000L)?:return emptyList()
        return withContext(Dispatchers.Default){statistics(doc,t)}
    }

    data class Headline(val title:String,val at:Long,val credit:String,val summary:String,val text:String,val source:String?,val picture:String="")
    private fun plain(html:String):String{
        if(html.isBlank() || html=="null")return ""
        val body=Jsoup.parseBodyFragment(html.take(80000)).body()
        body.select("script,style,nav,aside,iframe,form,button").remove()
        val paragraphs=body.select("p").map{it.text()}.filter{it.isNotBlank()}
        return (if(paragraphs.isEmpty())body.text() else paragraphs.joinToString("\n\n")).take(40000)
    }
    // Permit only article reads on the publisher's HTTPS hosts. No WebView, scripts or URL handoffs.
    private fun articleUrl(raw:String):String?{
        val url=raw.toHttpUrlOrNull()?:return null
        if(!url.isHttps || url.port!=443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.host !in setOf("www.espn.com","espn.com") || !url.encodedPath.contains("/story/"))return null
        return url.newBuilder().fragment(null).query(null).build().toString()
    }
    fun news(doc:JSONObject,t:Side,now:Long):List<Headline>{
        if(!numeric.matches(t.teamId))return emptyList()
        return headlines(doc,now,t)
    }
    fun headlines(doc:JSONObject,now:Long,t:Side?=null):List<Headline>{
        return doc.optJSONArray("articles").deskObjects().mapNotNull{article->
            val tags=article.optJSONArray("categories").deskObjects()
            if(t!=null && tags.none{it.optJSONObject("team")?.optString("id")==t.teamId &&
                it.optJSONObject("team")?.optString("displayName").orEmpty().let{n->n.isEmpty() || n.equals(t.name,true)}})return@mapNotNull null
            val at=GameCalendar.instant(article.optString("published"))?:return@mapNotNull null
            val title=article.optString("headline").safe()
            if(now-at !in 0..604800000L || title.isBlank())return@mapNotNull null
            val link=article.optJSONObject("links")?.optJSONObject("web")?.optString("href").orEmpty()
            val source=if(article.optBoolean("premium"))null else articleUrl(link)
            val summary=plain(article.optString("description"))
            val text=plain(article.optString("story"))
            Headline(title,at,article.optString("byline").safe(),summary,text,source,article.optJSONArray("images").deskObjects().firstOrNull()?.optString("url").orEmpty().takeIf{it.startsWith("https://")}.orEmpty())
        }.distinctBy{it.title to it.at}.sortedByDescending{it.at}
    }
    suspend fun news(l:String,t:Side):List<Headline>{
        val data=get(l,"news?limit=50",300000L)?:return emptyList()
        return withContext(Dispatchers.Default){news(data,t,System.currentTimeMillis())}
    }
    private val reader by lazy{client.newBuilder().followRedirects(false).followSslRedirects(false).build()}
    fun articleText(html:String):String{
        val doc=Jsoup.parse(html)
        val body=doc.selectFirst("article .article-body, article [itemprop=articleBody], article .Story__Body, .article-body, [itemprop=articleBody]")?:return ""
        body.select("aside,nav,figure,footer,iframe,form,script,style,button,.ad-slot,.inline,.related").remove()
        return body.select("p").map{it.text()}.filter{it.isNotBlank()}.joinToString("\n\n").take(40000)
    }
    suspend fun story(h:Headline):String=withContext(Dispatchers.IO){
        if(h.text.isNotEmpty())return@withContext h.text
        val url=h.source?.let(::articleUrl)?:return@withContext ""
        try{
            reader.newCall(okhttp3.Request.Builder().url(url).build()).readCancellable{response->
                val b=response.body?:return@readCancellable ""
                if(!response.isSuccessful || b.contentType()?.subtype!="html" ||
                    b.contentLength()>2000000L || b.source().request(2000001L))return@readCancellable ""
                articleText(b.string())
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){""}
    }
    data class Person(val name:String,val position:String,val injuries:List<String>,val image:String="",val number:String="")
    fun roster(doc:JSONObject,t:Side):List<Person>{
        val team=doc.optJSONObject("team")?:return emptyList()
        if(!numeric.matches(t.teamId) || team.optString("id")!=t.teamId || !team.optString("displayName").equals(t.name,true))return emptyList()
        return doc.optJSONArray("athletes").deskObjects().flatMap{row->
            if(row.has("items"))row.optJSONArray("items").deskObjects() else listOf(row)
        }.mapNotNull{athlete->
            val name=athlete.optString("displayName").safe()
            if(name.isBlank())return@mapNotNull null
            val issues=athlete.optJSONArray("injuries").deskObjects().mapNotNull{i->
                val detail=i.optJSONObject("details")
                val text=listOf(i.optString("status").safe(),detail?.optString("type").orEmpty().safe(),i.optString("shortComment").safe())
                    .filter{it.isNotBlank()}.joinToString(" • ")
                if(text.isBlank())null else text
            }
            Person(name,athlete.optJSONObject("position")?.optString("abbreviation").orEmpty().safe(),issues,AthleteArt.portrait(athlete,t.teamId),athlete.optString("jersey").safe())
        }.distinctBy{it.name to it.position}.sortedByDescending{it.injuries.isNotEmpty()}
    }
    suspend fun roster(league:String,t:Side):List<Person>{
        if(!numeric.matches(t.teamId))return emptyList()
        return get(league,"teams/"+t.teamId+"/roster",600000L)?.let{roster(it,t)}.orEmpty()
    }
}
