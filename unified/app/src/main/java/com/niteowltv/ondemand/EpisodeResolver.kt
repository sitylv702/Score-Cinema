package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject

internal fun JSONObject.clean(key:String)=if(isNull(key))"" else optString(key).trim()
internal fun JSONObject.intOrNull(key:String)=if(isNull(key))null else optInt(key,-1).takeIf{it>=0}
internal fun identity(v:JSONObject)=EpisodeIdentity(v.clean("title"),v.clean("released").take(10).takeIf(ReleaseDates::valid).orEmpty(),v.intOrNull("season"),v.intOrNull("episode"),v.intOrNull("absolute"),listOf("mazeEpisode","tvdbEpisode","tmdbEpisode","imdbEpisode").mapNotNull{k->v.clean(k).takeIf{it.isNotBlank()}?.let{k+":"+it}}.toSet())
internal data class Variant(val id:String,val evidence:EpisodeIdentity,val authority:String="",val titles:Set<String> = emptySet())

class EpisodeResolver(private val e:Engine){
    internal fun primary(show:JSONObject,ep:JSONObject):Variant{
        val native=ep.clean("mazeEpisode")
        return Variant(if(native.isNotEmpty())"tvmaze:episode:"+native else ep.getString("id"),identity(ep),if(native.isNotEmpty())"maze" else show.clean("owner"))
    }
    /** Stremio-compatible providers commonly require ttSERIES:season:episode. */
    internal fun standardVideo(show:JSONObject,ep:JSONObject):Variant? {
        val id=SourceIdentity.imdbVideoId(listOf(show.clean("playId"),show.clean("imdbId"),show.clean("id")),ep.intOrNull("season"),ep.intOrNull("episode"))?:return null
        return Variant(id,identity(ep),"imdb-coordinate",setOf(show.clean("name")).filter(String::isNotBlank).toSet())
    }
    internal fun expand(show:JSONObject,ep:JSONObject):List<Variant>{
        var request=identity(ep);val matches=mutableListOf<Variant>();val native=primary(show,ep)
        val once=ep.optBoolean("uniqueDay",false);val provider=e.providers
        var imdb=listOf(show.clean("playId"),show.clean("imdbId"),show.clean("id")).firstOrNull{it.matches(Regex("tt[0-9]+"))}.orEmpty()
        var tvdb=show.intOrNull("tvdb")?:show.clean("id").takeIf{it.startsWith("tvdb:")}?.substringAfter(':')?.toIntOrNull()
        var tmdb=show.intOrNull("tmdb")?:show.clean("id").takeIf{it.startsWith("tmdb:")}?.substringAfter(':')?.toIntOrNull()
        var maze=show.clean("id").takeIf{it.startsWith("maze:")}?.substringAfter(':')?.toIntOrNull()?:show.intOrNull("maze")
        val titles=mutableSetOf(show.clean("name"))
        fun fetch(id:String,path:String):Any=org.json.JSONTokener(e.cached("episode-reference-"+id+"-"+provider.key(id).digest(),path){provider.fetch(id,path).toString()}).nextValue()
        if(provider.enabled("maze"))runCatching{
            if(maze==null&&imdb.isNotEmpty())maze=(fetch("maze","lookup/shows?imdb="+imdb) as JSONObject).getInt("id")
            val m=maze?:return@runCatching
            val series=fetch("maze","shows/"+m) as JSONObject
            if(imdb.isNotEmpty()&&series.optJSONObject("externals")?.clean("imdb")?.takeIf{it.isNotEmpty()}?.let{it!=imdb}==true)return@runCatching
            val external=series.optJSONObject("externals");if(imdb.isEmpty())imdb=external?.clean("imdb").orEmpty()
            tvdb=tvdb?:external?.intOrNull("thetvdb");titles.add(series.clean("name"))
            if(request.date.isNotEmpty()){
                val rows=arrayObjects(fetch("maze","shows/"+m+"/episodesbydate?date="+request.date) as JSONArray).map{v->obj("id" to ("tvmaze:episode:"+v.getInt("id")),"mazeEpisode" to v.getInt("id"),"title" to v.optString("name"),"season" to v.opt("season"),"episode" to v.opt("number"),"released" to v.optString("airdate"))}
                request.select(rows,::identity,once)?.let{matches.add(Variant(it.getString("id"),identity(it),"maze"))}
            }
            if(imdb.isBlank())arrayObjects(fetch("maze","shows/"+m+"/akas") as JSONArray).forEach{titles.add(it.clean("name"))}
        }
        if(imdb.isBlank()&&tmdb!=null&&provider.enabled("tmdb"))runCatching{
            val ext=fetch("tmdb","tv/"+tmdb+"/external_ids") as JSONObject
            ext.clean("imdb_id").takeIf{it.matches(Regex("tt[0-9]+"))}?.let{imdb=it}
            if(tvdb==null)tvdb=ext.intOrNull("tvdb_id")
        }
        // Cross-ID lookup is preferred. Fall back to unique normalized title + premiere date/year.
        val premiereYear=listOf(show.clean("releaseDate"),show.clean("releaseInfo")).firstNotNullOfOrNull{Regex("^(19|20)[0-9]{2}").find(it)?.value}.orEmpty()
        if(imdb.isBlank()&&e.enabled("cinema")&&premiereYear.isNotEmpty())runCatching{
            val day=show.clean("releaseDate").take(10).takeIf(ReleaseDates::valid).orEmpty()
            for(name in titles.filter{it.isNotBlank()}.take(3)){
                val raw=e.catalog("cinema","series","top",obj("search" to name),false)
                val items=arrayObjects(raw.optJSONArray("items")).filter{EpisodeIdentity.normalize(it.clean("name"))==EpisodeIdentity.normalize(name)}
                val unique=(if(day.isNotEmpty())items.filter{it.clean("releaseDate").take(10)==day}.singleOrNull() else null)
                    ?:items.filter{it.clean("releaseDate").startsWith(premiereYear)||it.clean("releaseInfo").startsWith(premiereYear)}.singleOrNull()
                if(unique!=null&&unique.clean("id").matches(Regex("tt[0-9]+"))){imdb=unique.getString("id");break}
            }
        }
        if(tmdb==null&&imdb.isNotBlank()&&provider.enabled("tmdb"))runCatching{tmdb=arrayObjects((fetch("tmdb","find/"+imdb+"?external_source=imdb_id") as JSONObject).optJSONArray("tv_results")).singleOrNull()?.intOrNull("id")}
        if(tmdb!=null&&provider.enabled("tmdb")&&request.season!=null)runCatching{
            val season=fetch("tmdb","tv/"+tmdb+"/season/"+request.season) as JSONObject
            val rows=arrayObjects(season.optJSONArray("episodes")).map{v->obj("title" to v.clean("name"),"released" to v.clean("air_date"),"season" to v.opt("season_number"),"episode" to v.opt("episode_number"),"tmdbEpisode" to v.getInt("id"))}
            request.select(rows,::identity,once)?.let{v->
                val external=fetch("tmdb","tv/"+tmdb+"/season/"+v.getInt("season")+"/episode/"+v.getInt("episode")+"/external_ids") as JSONObject
                request=request.copy(ids=request.ids+identity(v).ids+listOf("imdb_id" to "imdbEpisode","tvdb_id" to "tvdbEpisode").mapNotNull{(k,ns)->external.clean(k).takeIf{it.isNotBlank()}?.let{ns+":"+it}})
                if(external.clean("imdb_id").matches(Regex("tt[0-9]+")))matches.add(Variant("imdb:episode:"+external.getString("imdb_id"),identity(v),"episode-imdb"))
                external.intOrNull("tvdb_id")?.let{matches.add(Variant("tvdb:episode:"+it,identity(v),"episode-tvdb"))}
            }
        }
        if(tvdb!=null&&provider.enabled("tvdb")&&request.date.isNotEmpty())runCatching{
            val data=(fetch("tvdb","series/"+tvdb+"/episodes/official?airDate="+request.date+"&page=0") as JSONObject).getJSONObject("data")
            val rows=arrayObjects(data.optJSONArray("episodes")).filter{it.intOrNull("seriesId")==tvdb}.map{v->obj("title" to v.clean("name"),"released" to v.clean("aired"),"season" to v.opt("seasonNumber"),"episode" to v.opt("number"),"absolute" to v.opt("absoluteNumber"),"tvdbEpisode" to v.getInt("id"))}
            request.select(rows,::identity,once)?.let{v->request=request.copy(ids=request.ids+identity(v).ids,absolute=request.absolute?:identity(v).absolute);matches.add(Variant("tvdb:episode:"+v.getInt("tvdbEpisode"),identity(v),"episode-tvdb"))}
        }
        val addons=arrayObjects(e.list()).filter{it.optBoolean("enabled")&&it.getString("id")!=show.clean("owner")}
        for(addon in addons){val owner=addon.getString("id")
            if(owner in listOf("watch","service"))continue
            if(owner!="cinema"&&!e.isMetadataAddon(owner))continue
            for(parent in listOf(imdb,show.clean("id")).filter{it.isNotBlank()}.distinct()){
                if(!runCatching{e.eligible(owner,"meta","series",parent)}.getOrDefault(false))continue
                val m=runCatching{JSONObject(e.resource(owner,"meta","series",parent)).getJSONObject("meta")}.getOrNull()?:continue
                if(m.clean("id")!=parent||m.clean("type")!="series")continue
                val rows=arrayObjects(m.optJSONArray("videos")).map{v->JSONObject(v.toString()).apply{if(clean("title").isEmpty())put("title",v.clean("name"));if(isNull("absolute"))put("absolute",v.opt("absoluteNumber"))}}
                request.select(rows,::identity,once)?.let{v->if(v.clean("id").isNotEmpty())matches.add(Variant(v.getString("id"),identity(v),owner))};break
            }
        }
        if(imdb.isNotBlank()){
            SourceIdentity.imdbVideoId(listOf(imdb),request.season,request.number)?.let{vid->
                matches.add(Variant(vid,request,"imdb-coordinate",titles.toSet()))
            }
        }
        return ((if(ep.optBoolean("coordinateDerived"))emptyList() else listOf(native))+matches).distinctBy{it.id}.map{it.copy(titles=titles.toSet())}
    }
}
