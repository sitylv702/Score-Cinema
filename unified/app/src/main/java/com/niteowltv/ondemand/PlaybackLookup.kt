package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask

/** Coalesces equal requests without storing signed media URLs on disk. */
class PlaybackLookup(private val e:Engine){
    private val pool=Executors.newFixedThreadPool(4){r->Thread(r,"niteowl-lookup").apply{isDaemon=true}}
    private val pending=ConcurrentHashMap<String,FutureTask<JSONObject>>()
    private val recent=android.util.LruCache<String,Pair<Long,JSONObject>>(96)
    // A short-lived, profile-and-title-scoped snapshot of the already matched result.
    // No new provider requests, disk writes, URL probes or background playback.
    private data class MatchKey(val profile:String,val type:String,val title:String,val media:String)
    private val matched=android.util.LruCache<MatchKey,Pair<Long,List<JSONObject>>>(12)
    private fun matchKey(show:JSONObject,id:String)=MatchKey(e.db.profileId(),show.clean("type"),show.clean("id"),id)
    internal fun retainedCandidates(show:JSONObject,id:String,selectedToken:String):List<JSONObject>{
        if(selectedToken.isBlank() || !NexusMasterGate.isOperational(e.ctx))return emptyList()
        val snapshot=matched.get(matchKey(show,id))?:return emptyList()
        if(android.os.SystemClock.elapsedRealtime()-snapshot.first>60_000L)return emptyList()
        // Never reuse candidates unless the selected source belongs to this exact result.
        return if(snapshot.second.any{it.clean("token")==selectedToken})snapshot.second else emptyList()
    }
    private val episodeResolver=EpisodeResolver(e)
    private val server get()=e.mediaProviders
    private fun stable(key:String,force:Boolean,request:()->JSONObject):JSONObject{
        val now=android.os.SystemClock.elapsedRealtime()
        if(!force)recent.get(key)?.takeIf{now-it.first<45_000&&arrayObjects(it.second.optJSONArray("items")).all{r->e.sources.containsKey(r.clean("token"))}}?.let{return JSONObject(it.second.toString())}
        val task=FutureTask(Callable{request().also{recent.put(key,android.os.SystemClock.elapsedRealtime() to it)}})
        val job=pending.putIfAbsent(key,task)?:task
        try{if(job===task)task.run();return JSONObject(job.get().toString())}catch(x:java.util.concurrent.ExecutionException){throw (x.cause as? Exception?:x)}finally{if(job.isDone)pending.remove(key,job)}
    }
    fun addon(owner:String,type:String,id:String,force:Boolean=false):JSONObject{
        val source=runCatching{e.addon(owner)}.getOrNull()
        if(source==null || !source.optBoolean("enabled",true))return obj("compatible" to false,"items" to JSONArray())
        val key=source.getString("url").digest()+"|"+owner+"|"+type+"|"+id
        return stable(key,force){e.discover(owner,type,id)}
    }
    private fun issue(x:Exception):String{
        val code=(x as? ApiStatus)?.status
        return when{code in listOf(401,403)||authHttpPattern.containsMatchIn(x.message.orEmpty())->"authentication";code==429||x.message.orEmpty().contains("429")->"rate limit";else->"unavailable"}
    }
    fun find(show:JSONObject,episode:JSONObject?,id:String,force:Boolean=false):JSONObject{
        val type=show.getString("type");require(type in listOf("movie","series"))
        if(type=="series")require(episode!=null&&episode.clean("id")==id){"Select a verified episode."}
        val primary=if(episode==null)Variant(id,EpisodeIdentity("","",null,null)) else episodeResolver.primary(show,episode)
        val standard=episode?.let{episodeResolver.standardVideo(show,it)}
        val addons=arrayObjects(e.list()).filter{it.optBoolean("enabled")&&it.clean("id") !in listOf("cinema","service")}
        val result=mutableListOf<JSONObject>();val issues=mutableListOf<String>();val diagnostics=mutableListOf<JSONObject>();val visited=mutableSetOf<String>();val answered=mutableSetOf<String>()
        fun tryIds(variants:List<Variant>,owners:List<JSONObject>){
            for(v in variants){
                val jobs=owners.filter{a->val owner=a.getString("id")
                    if(owner in answered||!visited.add(owner+"|"+v.id))false
                    else if(v.authority in listOf("episode-imdb","episode-tvdb","maze"))e.explicitVideoPrefix(owner,type,v.id)
                    else true
                }.map{a->val owner=a.getString("id");a to pool.submit(Callable{addon(owner,type,v.id,force)})}
                for((a,job) in jobs){val owner=a.getString("id");try{val r=job.get()
                    if(r.optBoolean("authError"))issues.add(a.clean("label")+" · authentication")
                    val rows=arrayObjects(r.optJSONArray("items"))
                    val verifiedImdbVideoId=(standard!=null&&v.id==standard.id)||v.authority=="imdb-coordinate"
                    val hits=if(episode==null)rows else {
                        val evidence=v.evidence.copy(date=v.evidence.date.ifBlank{identity(episode).date})
                        val titles=(v.titles+show.clean("name")).filter{it.isNotBlank()}
                        rows.filter{row->
                            val text=listOf(row.clean("name"),row.clean("description"),row.clean("fileLabel")).joinToString(" ")
                            agrees(text,evidence) && titles.any{filenameMatchesSeries(row.clean("fileLabel"),it,verifiedImdbVideoId)}
                        }
                    }
                    if(r.optBoolean("compatible"))diagnostics.add(obj("provider" to a.clean("label"),"request" to (if(verifiedImdbVideoId)"IMDb episode" else "metadata episode"),"returned" to r.optInt("returned"),"parsed" to rows.size,"matched" to hits.size,"needsResolution" to r.optInt("resolutionRequired")))
                    result.addAll(hits)
                    if(hits.any{!it.optBoolean("external")&&it.optBoolean("full",true)})answered.add(owner)
                }catch(interrupted:InterruptedException){
                    jobs.forEach{it.second.cancel(true)}
                    Thread.currentThread().interrupt()
                    throw interrupted
                }catch(x:Exception){issues.add(a.clean("label")+" · "+issue(x.cause as? Exception?:x))}}
            }
        }
        // Even coordinate-derived episodes must try a known series IMDb ID + verified S/E.
        // Metadata-owner IDs may be nonstandard and are never the sole source lookup.
        val movieImdb=if(episode==null&&!id.matches(Regex("tt[0-9]+"))){
            var found=listOf(show.clean("playId"),show.clean("imdbId"),show.clean("id")).firstOrNull{it.matches(Regex("tt[0-9]+"))}.orEmpty()
            if(found.isEmpty()&&e.providers.enabled("tmdb")){
                val tmdb=show.intOrNull("tmdb")?:id.takeIf{it.startsWith("tmdb:")}?.substringAfter(':')?.toIntOrNull()
                if(tmdb!=null)found=runCatching{
                    val raw=e.cached("movie-imdb-"+e.providers.key("tmdb").digest(),"movie/$tmdb/external_ids"){e.providers.fetch("tmdb","movie/$tmdb/external_ids").toString()}
                    JSONObject(raw).clean("imdb_id").takeIf{it.matches(Regex("tt[0-9]+"))}.orEmpty()
                }.getOrDefault("")
            }
            found.takeIf{it.isNotEmpty()}?.let{Variant(it,EpisodeIdentity("","",null,null),"imdb-movie")}
        } else null
        val first=if(episode?.optBoolean("coordinateDerived")==true)listOfNotNull(standard) else listOfNotNull(movieImdb)+listOf(primary)+listOfNotNull(standard)
        tryIds(first.distinctBy{it.id},addons)
        // Alternate episode identifiers only apply to series. A movie result
        // used to wait for unused add-on manifest probes after discovery.
        if(episode!=null){
            val missing=addons.filter{it.getString("id") !in answered&&it.getString("id")!="watch"&&e.hasStream(it.getString("id"),type)}
            if(missing.isNotEmpty()){
                val alternatives=episodeResolver.expand(show,episode).filter{it.id!=primary.id||episode.optBoolean("coordinateDerived")&&it.authority!=show.clean("owner")}
                tryIds(alternatives,missing)
            }
        }
        for(c in arrayObjects(server.list()).filter{it.optBoolean("enabled")&&it.clean("id")!="youtube"}.sortedBy{it.optInt("priority")}){
            try{result+=server.library(c.getString("id"),show,episode)}catch(x:Exception){issues.add(c.clean("label")+" · "+issue(x))}
        }
        if(episode!=null){
            val website=show.clean("officialSite");val uri=runCatching{java.net.URI(website)}.getOrNull()
            val link=if(uri?.scheme=="https"&&uri.userInfo==null&&uri.host!=null)website else if(show.intOrNull("originalNetwork")==39)"https://www.espn.com/watch/" else ""
            if(link.isNotEmpty())result.add(server.option("publisher",link,if(show.intOrNull("originalNetwork")==39)"ESPN · official programming" else "Official series website","Program guide"))
        }
        val dedup=result.distinctBy{val src=e.sources[it.clean("token")];listOf(it.clean("instance"),src?.url,src?.headers,it.clean("kind"))}
        if(NexusMasterGate.isOperational(e.ctx)){
            val rows=dedup.filter{!it.optBoolean("external")&&it.optBoolean("full",true)}.take(256)
            matched.put(matchKey(show,id),android.os.SystemClock.elapsedRealtime() to rows)
        }
        return obj("items" to JSONArray(dedup),"issues" to JSONArray(issues.distinct()),"diagnostics" to JSONArray(diagnostics))
    }
    companion object{
        private val authHttpPattern=Regex("HTTP (401|403)")
        private val datePattern=Regex("(?<![0-9])(20[0-9]{2}|19[0-9]{2})[.-]([01][0-9])[.-]([0-3][0-9])(?![0-9])")
        private val coordinatePattern=Regex("(?i)(?<![a-z0-9])S([0-9]{1,4})[ ._-]*E([0-9]{1,4})(?![0-9])")
        internal fun filenameMatchesSeries(filename:String,title:String,verifiedImdbVideoId:Boolean=false)=
            SourceIdentity.filenameMatchesSeries(filename,title,verifiedImdbVideoId)
        private val rangePattern=Regex("(?i)(?<![a-z0-9])S([0-9]{1,4})[ ._-]*E([0-9]{1,4})(?:\\s*[-~]\\s*E?|E)([0-9]{1,4})(?![0-9])")
        internal fun agrees(label:String,episode:EpisodeIdentity):Boolean{
            val coords=coordinatePattern.findAll(label).toList()
            if(coords.isNotEmpty()){
                val matched=coords.any{(episode.season==null||it.groupValues[1].toInt()==episode.season)&&(episode.number==null||it.groupValues[2].toInt()==episode.number)}
                if(matched)return true
                val range=rangePattern.find(label)
                if(range!=null&&episode.season!=null&&episode.number!=null){
                    val s=range.groupValues[1].toInt()
                    val e1=range.groupValues[2].toInt()
                    val e2=range.groupValues[3].toInt()
                    if(s==episode.season&&episode.number in minOf(e1,e2)..maxOf(e1,e2))return true
                }
                return false
            }
            val date=datePattern.find(label)
            if(date!=null&&episode.date.isNotEmpty()&&date.groupValues.drop(1).joinToString("-")!=episode.date)return false
            return true
        }
    }
}
