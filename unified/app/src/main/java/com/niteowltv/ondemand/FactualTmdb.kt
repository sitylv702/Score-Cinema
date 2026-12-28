package com.niteowltv.ondemand

import com.niteowltv.nexus.FactualIdentity
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CancellationException

/** Optional, foreground-only TMDB extension. Reuse provider configuration, rate
 * limits and encrypted cache. Only hydrate a small slice of a discovery page. */
internal class FactualTmdb(private val engine: Engine) {
    fun page(args: JSONObject): JSONObject {
        val provider=engine.providers
        require(provider.enabled("tmdb")) { "Enable and configure TMDB in Metadata Providers." }
        val bucket="factual-tmdb-"+provider.key("tmdb").digest()
        var partial=false
        engine.usedStale.set(false)
        fun get(path:String):JSONObject {
            if(Thread.currentThread().isInterrupted)throw CancellationException()
            return JSONObject(engine.cached(bucket,path){ provider.fetch("tmdb",path).toString() })
        }
        val crime=args.optBoolean("crime")
        val page=args.optInt("page",1)
        val offset=args.optInt("offset",0)
        require(page in 1..500 && offset in 0..19)
        val query=args.optString("query").trim().take(100)
        val mode=args.optString("sort")
        val path=if(query.length>=2)"search/tv?query="+enc(query)+"&include_adult=false&page="+page
            else FactualIdentity.query(crime,args.optBoolean("reality"),mode,args.optBoolean("english"),
                args.optInt("year"),Store.day(),page,args.optInt("network"))
        val data=get(path)
        val candidates=arrayObjects(data.optJSONArray("results"))
        val result=JSONArray()
        var next=offset
        var budget=4
        while(next<candidates.size && budget>0) {
            val row=candidates[next++]
            val id=row.optInt("id")
            if(id<=0||row.optBoolean("adult"))continue
            val genres=row.optJSONArray("genre_ids")?:JSONArray()
            val ids=(0 until genres.length()).map{genres.optInt(it)}.toSet()
            if(ids.isNotEmpty()&&!FactualIdentity.accepts(crime,ids,""))continue
            budget--
            val detail=try { get("tv/$id?append_to_response=external_ids,keywords") }
            catch(ex:Exception){
                if(ex is CancellationException||ex is InterruptedException)throw ex
                partial=true
                if(ex is ApiStatus&&ex.status in setOf(401,403,429))break
                continue
            }
            val tags=arrayObjects(detail.optJSONArray("genres"))
            if(detail.optInt("id")!=id||detail.optBoolean("adult")||
                !FactualIdentity.accepts(crime,tags.map{it.optInt("id")}.toSet(),detail.clean("type")))continue
            val extra=detail.optJSONObject("external_ids")
            val item=provider.tmdbRow(detail,"series")
            item.put("genres",JSONArray(tags.map{it.clean("name")}))
            item.put("networks",JSONArray(arrayObjects(detail.optJSONArray("networks")).map {
                obj("id" to it.optInt("id"),"name" to it.clean("name"))
            }))
            item.put("keywords",JSONArray(arrayObjects(detail.optJSONObject("keywords")?.optJSONArray("results")).map{it.clean("name")}))
            if(detail.optInt("vote_count")>0)item.putOpt("tmdbScore",detail.opt("vote_average"))
            extra?.intOrNull("tvdb_id")?.takeIf{it>0}?.let{item.put("tvdb",it)}
            extra?.clean("imdb_id")?.takeIf{it.matches(Regex("tt[0-9]+"))}?.let{item.put("playId",it)}
            result.put(item)
        }
        val again=next<candidates.size&&next<20
        return obj("candidates" to result,"page" to (if(again)page else page+1),
            "offset" to (if(again)next else 0),"more" to (again||page<minOf(data.optInt("total_pages"),500)),
            "stale" to (partial||engine.usedStale.get()==true))
    }
}
