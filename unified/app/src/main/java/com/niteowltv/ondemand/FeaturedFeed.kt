package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** A device-wide editorial selection made only from dated provider records. */
class FeaturedFeed(private val e:Engine){
    private fun config():String{
        val prefs=arrayObjects(e.providers.list()).filter{it.optBoolean("enabled")}.joinToString(","){it.optString("id")+":"+it.optInt("priority")}
        val addons=arrayObjects(e.list()).filter{it.optBoolean("enabled")&&!it.optBoolean("system")}.joinToString(","){it.optString("id")}
        return ("r9|"+prefs+"|"+addons).digest()
    }
    fun snapshot():JSONObject{
        val data=e.db.read("cache:featured",config().digest())?:return obj("items" to JSONArray(),"fresh" to false)
        return JSONObject(data.second).put("fresh",Store.day(data.first)==Store.day())
    }
    fun refresh():JSONObject{
        if(e.playing)return snapshot()
        val result=e.cached("featured",config()){collect().toString()}
        return JSONObject(result)
    }
    private fun collect():JSONObject{
        val today=Store.day();val from=ReleaseDates.shift(today,-65);val until=ReleaseDates.shift(today,240)
        val items=mutableListOf<JSONObject>()
        fun add(event:JSONObject){
            val day=event.optString("day");val item=event.optJSONObject("item")?:return
            if(!ReleaseDates.valid(day)||day<from||day>until||item.optString("name").isBlank())return
            items.add(event)
        }
        fun title(item:JSONObject,source:String,original:Boolean=false,service:String=""){
            val day=Charts.clean(item.optString("releaseDate")).take(10)
            val isMovie=item.optString("type")=="movie"
            val id=if(isMovie&&item.optString("owner")=="cinema")"film:"+item.optString("id") else "feature:"+item.optString("type")+":"+item.optString("id")
            add(obj("eventId" to id,"item" to item,"day" to day,"source" to source,"original" to original,"service" to service,"kinds" to JSONArray().put(if(isMovie)"Movie release" else "Series premiere")))
        }
        if(e.providers.enabled("cinema"))for(type in listOf("movie","series")){
            if(e.playing)break
            runCatching{
                val data=e.catalog("cinema",type,"year",obj("genre" to today.take(4)),false)
                for(item in arrayObjects(data.optJSONArray("items")))title(item,"Cinemeta · general release date")
            }
        }
        if(e.providers.enabled("maze")&&!e.playing)runCatching{
            for(event in e.calendar.featuredPremieres(today))add(event)
        }
        if(e.providers.enabled("tmdb")&&!e.playing)for(type in listOf("movie","series"))runCatching{
            val response=e.providers.tmdbBrowse(obj("type" to type,"mode" to "Most anticipated","page" to 1))
            arrayObjects(response.optJSONArray("items")).forEach{title(it,"TMDB · upcoming by popularity")}
        }
        if(e.providers.enabled("watchmode")&&!e.playing)runCatching{
            val j=e.providers.fetch("watchmode","releases/?start_date="+today+"&end_date="+ReleaseDates.shift(today,30)+"&limit=60") as JSONObject
            for(v in arrayObjects(j.optJSONArray("releases"))){
                if(v.optInt("is_original")!=1&&!v.optBoolean("is_original"))continue
                val name=v.optString("source_name");val service=ReleaseDates.service(name);if(service.isEmpty())continue
                val imdb=Charts.clean(v.optString("imdb_id")).takeIf{it.matches(Regex("tt[0-9]+"))};val tv=v.optString("type").startsWith("tv_")&&v.optString("type")!="tv_movie"
                val item=obj("id" to (imdb?:"watchmode:"+v.getInt("id")),"playId" to imdb,"owner" to "watchmode","type" to if(tv)"series" else "movie","name" to v.optString("title"),"tmdb" to v.optInt("tmdb_id"),"poster" to imdb?.let{"https://images.metahub.space/poster/medium/"+it+"/img"},"background" to imdb?.let{"https://images.metahub.space/background/medium/"+it+"/img"})
                val season=v.optInt("season_number");if(tv&&season>0)item.put("episodeSeason",season).put("episodeNumber",1)
                add(obj("eventId" to ("watch-original:"+v.getInt("id")+":"+service+":"+season),"item" to item,"day" to v.optString("source_release_date"),"service" to service,"channel" to name,"original" to true,"kinds" to JSONArray().put(if(tv&&season>0)"Season premiere" else "Streaming premiere"),"source" to "Watchmode · scheduled original"))
            }
        }
        if(!e.playing)runCatching{
            val addon=arrayObjects(e.list()).firstOrNull{!it.optBoolean("system")&&it.optBoolean("enabled")&&e.db.read("addon-kind",it.optString("id"))?.second=="aiometa"}?:return@runCatching
            val owner=addon.getString("id")
            val catalog=arrayObjects(e.manifest(owner).optJSONArray("catalogs")).firstOrNull{v->
                v.optString("type") in listOf("movie","series")&&Regex("upcoming|anticipated|new releases|coming soon",RegexOption.IGNORE_CASE).containsMatchIn(v.optString("name"))&&arrayObjects(v.optJSONArray("extra")).none{it.optBoolean("isRequired")}
            }?:return@runCatching
            val data=e.catalog(owner,catalog.getString("type"),catalog.getString("id"),JSONObject(),false)
            arrayObjects(data.optJSONArray("items")).forEach{title(it,addon.optString("label")+" · "+catalog.optString("name"))}
        }
        require(items.isNotEmpty()){"No verified featured release dates are available."}
        val now=ReleaseDates.dayAt(today)
        val ranked=items.sortedWith(compareBy<JSONObject>{v->if(v.getString("day")>=today)0 else 1}.thenBy{
            abs(ReleaseDates.dayAt(it.getString("day"))-now)/604800000L
        }.thenByDescending{it.optJSONObject("item")?.optDouble("providerPopularity",0.0)?:0.0})
        fun group(v:JSONObject):String{
            val item=v.getJSONObject("item");return when{
                v.optBoolean("original")->"original";v.optJSONArray("kinds")?.toString()?.contains("Season premiere")==true->"season"
                v.getString("day")<today->"recent-"+item.optString("type");else->item.optString("type")
            }
        }
        val buckets=ranked.groupBy(::group).mapValues{it.value.toMutableList()}
        val selected=mutableListOf<JSONObject>() ;val ids=mutableSetOf<String>()
        while(selected.size<12){
            var visited=false
            for(g in listOf("movie","series","season","original","recent-movie","recent-series")){
                val bucket=buckets[g]?:continue
                while(bucket.isNotEmpty()&&selected.size<12){
                    val candidate=bucket.removeAt(0);visited=true
                    val item=candidate.getJSONObject("item");val prefix=item.getString("type")+"|"
                    val keys=listOf(item.optString("id"),Charts.clean(item.optString("playId")),item.optInt("tmdb").takeIf{it>0}?.let{"tmdb:"+it}.orEmpty()).filter{it.isNotBlank()}.map{prefix+it}
                    if(keys.any{it in ids})continue
                    ids.addAll(keys);selected.add(candidate);break
                }
            }
            if(!visited)break
        }
        return obj("day" to today,"items" to JSONArray(selected))
    }
}
