package com.niteowltv.ondemand

import com.niteowltv.player.CinemaTitle
import org.json.JSONArray
import org.json.JSONObject

/** Read the same public catalogs as Home, the new-release row and the episode calendar.
 * No Engine, network requests, credentials, background jobs or writes on this path. */
internal class EliteFeatureCache(private val db:Store,private val profile:String){
    private val now=System.currentTimeMillis()
    private val today=Store.day(now)
    private val oldestMovie=ReleaseDates.shift(today,-90)
    private val oldestEpisode=ReleaseDates.shift(today,-7)
    private val titles=linkedMapOf<String,MutableList<CinemaTitle>>()
    private val movies=db.read("settings","on:cinema")?.second!="false"
    private val episodes=JSONObject(db.read("provider","maze")?.second?:"{}").optBoolean("enabled",true)

    private fun body(bucket:String,key:String):String? {
        val (stamp,text)=db.read(bucket,key)?:return null
        return text.takeIf{it.length<=700000 && now-stamp in 0..2*86400000L}
    }
    private fun source(key:String)=body("cache:view",key.digest())
    private fun add(item:JSONObject,category:String,detail:String){
        val name=item.optString("name").trim()
        val id=item.optString("id")
        val type=item.optString("type")
        if(name.isEmpty() || id.isBlank() || item.isNull("name") || item.isNull("id"))return
        val entry=item.toString()
        if(entry.length>32000)return
        val identity="cinema:$type|$id"
        val group=titles.getOrPut(category){mutableListOf()}
        if(group.size>=6 || group.any{it.identity==identity})return
        val art=listOf("background","banner","poster").map{item.optString(it)}.firstOrNull{it.startsWith("https://")}.orEmpty()
        group+=CinemaTitle(name,category,detail,art,profile,entry,false,0f,identity)
    }

    private fun release(item:JSONObject,day:String,at:Long=0L){
        if(day !in oldestMovie..today || at>now || !ReleaseDates.valid(day))return
        when(item.optString("type")){
            "movie" -> if(movies && item.optString("owner")=="cinema")
                add(item,"New movie release","Movie   •   $day")
            "series" -> {
                if(!episodes || item.optString("owner")!="maze" || day<oldestEpisode)return
                val season=item.optInt("episodeSeason")
                val number=item.optInt("episodeNumber")
                if(season<1 || number<1)return
                item.put("episodeDate",day)
                add(item,if(number==1)"Season premiere" else "New episode","S$season E$number   •   $day")
            }
        }
    }

    private fun ranks(type:String){
        val data=body("rank:all:$type",today)?.let{JSONArray(it)}
            ?:source("ranks|"+obj("service" to "all","type" to type,"period" to "today"))
                ?.let{JSONObject(it).optJSONArray("items")}
        val label=if(type=="movie")"Trending movies" else "Trending TV series"
        for(item in arrayObjects(data).take(10)){
            if(item.optString("type")!=type || item.optString("owner")!="cinema")continue
            val date=item.optString("releaseDate").take(10)
            if(date>today && ReleaseDates.valid(date))continue
            val year=item.optString("releaseInfo").take(4).toIntOrNull()
            if(year!=null && year>today.take(4).toInt())continue
            val text=if(type=="movie")"Movie" else "TV Series"
            add(item,label,if(year==null)text else "$text   •   $year")
        }
    }

    private fun calendar(){
        // Bounded by the existing (bucket, ts) index. Read encrypted rows through Store.
        for(bucket in listOf("cache:featured","cache:release-days")){
            val limit=if(bucket=="cache:featured")1 else 3
            val keys=db.readableDatabase.rawQuery(
                "SELECT k FROM records WHERE bucket=? AND ts>=? AND length(v)<=700032 ORDER BY ts DESC LIMIT $limit",
                arrayOf(bucket,(now-2*86400000L).toString())
            ).use{c->buildList{while(c.moveToNext())add(c.getString(0))}}
            for(key in keys)runCatching{
                val page=JSONObject(body(bucket,key)?:return@runCatching)
                for(row in arrayObjects(page.optJSONArray("items"))){
                    val item=row.optJSONObject("item")?:continue
                    if(item.optString("owner")=="maze"){
                        if(row.optInt("number")>0)item.put("episodeNumber",row.getInt("number"))
                        if(row.optInt("season")>0)item.put("episodeSeason",row.getInt("season"))
                        val event=row.optString("eventId")
                        if(event.startsWith("maze:"))item.put("episodeId",event)
                    }
                    release(item,row.optString("day"),row.optLong("at"))
                }
            }
        }
    }

    fun read():List<CinemaTitle>{
        if(movies){
            for(type in listOf("movie","series"))runCatching{ranks(type)}
            runCatching{
                val key="catalog|"+obj("owner" to "cinema","id" to "year","type" to "movie",
                    "extra" to obj("genre" to today.take(4)))
                val page=source(key)?.let{JSONObject(it)}?:return@runCatching
                arrayObjects(page.optJSONArray("items")).sortedByDescending{it.optString("releaseDate")}.forEach{
                    val date=it.optString("releaseDate")
                    release(it,date.take(10),ReleaseDates.instant(date)?:0L)
                }
            }
        }
        if(episodes)for(offset in 0..2)runCatching{
            val day=ReleaseDates.shift(today,-offset)
            val data=source("airings|"+obj("day" to day))?:return@runCatching
            arrayObjects(JSONArray(data)).forEach{release(it,it.optString("episodeDate"))}
        }
        if(movies || episodes)runCatching{calendar()}
        return titles.values.flatten()
    }
}
