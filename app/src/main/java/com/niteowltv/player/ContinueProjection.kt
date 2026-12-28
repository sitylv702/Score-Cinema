package com.niteowltv.player

import org.json.JSONObject

/** Mirrors libraryItems("Continue Watching"). The caller supplies only the active viewer's records. */
object ContinueProjection {
    fun read(profile:String,rows:List<JSONObject>):List<CinemaTitle>{
        val seen=hashSetOf<String>()
        val out=mutableListOf<CinemaTitle>()
        for(record in rows.sortedByDescending{it.optLong("at")}){
            val source=record.optString("type")+"|"+record.optString("id")
            if(!seen.add(source) || record.optBoolean("hidden"))continue
            val next=record.optBoolean("finished")
            val item=if(next)record.optJSONObject("nextItem")?:continue else record
            val pos=if(next)0 else item.optLong("position")
            val duration=item.optLong("duration")
            if(!next && (pos<=0L || duration>0L && pos>=duration))continue
            val name=item.optString("name").trim()
            val type=item.optString("type")
            if(name.isBlank() || type !in setOf("series","movie") || item.optString("id").isBlank())continue
            val entry=JSONObject(item.toString())
            if(type=="series" && entry.optString("episodeId").isBlank() && !next){
                val ref=item.optString("entryKey").removePrefix("$source|")
                if(item.optString("entryKey").startsWith("$source|") && ref.isNotBlank())entry.put("episodeId",ref)
            }
            val episode=item.optString("episodeLabel").ifBlank{
                if(item.has("episodeSeason") && item.has("episodeNumber"))
                    "S"+item.optInt("episodeSeason")+" E"+item.optInt("episodeNumber") else ""
            }
            val remaining=if(next)"Next episode" else if(duration>pos)"${1+(duration-pos-1)/60000} min left" else ""
            val detail=listOf(episode,remaining).filter(String::isNotBlank).joinToString(" · ")
            // A queued episode can omit its parent series artwork. Copy only matching display data.
            val display=listOf("background","backdrop","banner","backdrop_path","landscapePoster","imdb","imdb_id","imdbId")
            if(next && type==record.optString("type") && item.optString("id")==record.optString("id")){
                for(k in display)if(entry.optString(k).isBlank() && record.opt(k) is String)entry.put(k,record.getString(k))
            }
            val art=listOf("background","backdrop","banner","poster").map{entry.optString(it)}.firstOrNull{it.startsWith("https://")}.orEmpty()
            val pct=if(duration>0)(pos.toFloat()/duration).coerceIn(0f,1f) else 0f
            // Avoid carrying catalog lists and source data through Android IPC.
            val payload=JSONObject()
            for(k in listOf("type","id","owner","name","poster","background","banner","genres","ageRating","releaseInfo",
                    "playId","episodeLabel","episodeSeason","episodeNumber","episodeId","episodeTitle","episodeDate","tmdb",
                    "providerId","maze","tvdb","imdbId","entryKey","position","duration","at","releaseDate","remotePercent")){
                if(!entry.isNull(k))payload.put(k,entry.get(k))
            }
            if(payload.toString().length>32000)continue
            for(k in display+listOf("episodeThumbnail","thumbnail","still","still_path")){
                val value=entry.opt(k) as? String ?:continue
                if(!payload.has(k) && value.length in 1..2048){
                    payload.put(k,value)
                    if(payload.toString().length>32000)payload.remove(k)
                }
            }
            val exact=type=="movie" || payload.optString("episodeId").isNotBlank() || payload.has("episodeNumber")
            out+=CinemaTitle(name,"Continue Watching",detail,art,profile,payload.toString(),!next && exact,pct,"cinema:"+source)
        }
        return out
    }
}
