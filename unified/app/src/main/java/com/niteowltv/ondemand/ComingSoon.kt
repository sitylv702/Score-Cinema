package com.niteowltv.ondemand

import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.FilterReader
import java.io.Reader
import java.util.concurrent.CancellationException

/** Regional evidence is required; a production country or a global service name is not evidence. */
object ComingSoonRules {
    fun movieDate(releases:JSONObject,today:String):String? {
        val countries=arrayObjects(releases.optJSONArray("results"))
        val commercial=countries.flatMap{arrayObjects(it.optJSONArray("release_dates"))}
            .filter{it.optInt("type") in 2..6}.map{it.clean("release_date").take(10)}.filter(ReleaseDates::valid)
        // A later re-release must not turn an already released film into a new upcoming film.
        if(commercial.any{it<=today})return null
        return countries.filter{it.clean("iso_3166_1")=="US"}
            .flatMap{arrayObjects(it.optJSONArray("release_dates"))}.filter{it.optInt("type") in listOf(2,3)}
            .map{it.clean("release_date").take(10)}.filter{ReleaseDates.valid(it)&&it>today}.minOrNull()
    }
    fun usChannel(show:JSONObject):JSONObject? = listOfNotNull(show.optJSONObject("webChannel"),show.optJSONObject("network"))
        .firstOrNull{it.optJSONObject("country")?.clean("code")=="US"}
    fun seriesDate(show:JSONObject,episode:JSONObject,today:String):String? {
        if(episode.optInt("season")!=1||episode.optInt("number")!=1||usChannel(show)==null)return null
        if(show.clean("type") in listOf("News","Talk Show"))return null
        val premiered=show.clean("premiered");val day=episode.clean("airdate")
        if(!ReleaseDates.valid(premiered)||premiered<=today||!ReleaseDates.valid(day)||day!=premiered)return null
        val at=ReleaseDates.instant(episode.clean("airstamp"))
        val pacific=at?.let{Store.day(it)}?:day
        return pacific.takeIf{it>today}
    }
}

/** Independently paged discovery. No day-by-day calendar scan and no personal Trakt login required. */
class ComingSoon(private val e:Engine) {
    private val p get()=e.providers
    private fun enabled(id:String)=runCatching{p.enabled(id)}.getOrDefault(false)
    private fun configuredTrakt()=enabled("trakt")&&BuildConfig.TRAKT_CLIENT_ID.isNotBlank()
    private fun config():String=("cs320-1|"+listOf("tmdb","maze","trakt").joinToString("|"){it+":"+enabled(it)+":"+p.key(it).digest()}+"|"+e.list()).digest()
    private fun key(a:JSONObject)=config()+"|"+a.clean("source")+"|"+a.optInt("page",1)+"|"+a.optInt("offset")+"|"+a.optInt("catalog")+"|"+a.clean("sort")
    private fun paused(){if(e.playing||Thread.currentThread().isInterrupted)throw CancellationException("Discovery paused")}
    fun sources():JSONArray {
        val sources=JSONArray()
        if(enabled("tmdb")) {
            sources.put(obj("source" to "tmdb-movies","kind" to "movie","label" to "TMDB U.S. theatrical dates"))
            if(enabled("maze"))sources.put(obj("source" to "tmdb-series","kind" to "series","label" to "TMDB + TVmaze verified premieres"))
        }
        if(enabled("maze"))sources.put(obj("source" to "maze-series","kind" to "series","label" to "TVmaze U.S. premieres"))
        if(configuredTrakt()&&enabled("maze"))sources.put(obj("source" to "trakt-series","kind" to "series","label" to "Trakt anticipation + TVmaze"))
        // Only add-on catalogs explicitly describing upcoming titles are consulted; their dates are verified below.
        if(arrayObjects(e.list()).any{it.optBoolean("enabled")&&!it.optBoolean("system")}){
            if(enabled("tmdb"))sources.put(obj("source" to "addon-movies","kind" to "movie","label" to "Installed upcoming movie catalogs"))
            if(enabled("maze"))sources.put(obj("source" to "addon-series","kind" to "series","label" to "Installed upcoming series catalogs"))
        }
        return sources
    }
    private fun prune(v:JSONObject):JSONObject {
        v.put("items",JSONArray(arrayObjects(v.optJSONArray("items")).filter{it.clean("day")>Store.day()}))
        return v
    }
    fun read(a:JSONObject):JSONObject {
        val row=e.db.read("cache:coming-soon",key(a).digest())?:return obj("items" to JSONArray(),"fresh" to false)
        return prune(JSONObject(row.second)).put("fresh",Store.day(row.first)==Store.day()&&!JSONObject(row.second).optBoolean("partial"))
    }
    fun page(a:JSONObject):JSONObject {
        require(a.optInt("page",1)>0&&a.optInt("offset")>=0&&a.optInt("catalog")>=0)
        // Bridge worker threads are reused; stale state belongs to this page request only.
        e.usedStale.set(false)
        if(e.playing)return read(a).put("deferred",true)
        val old=read(a);val force=a.optBoolean("force")||old.optBoolean("partial")
        val raw=e.cached("coming-soon",key(a),force){
            paused()
            val value=when(a.clean("source")){
                "tmdb-movies"->movies(a)
                "tmdb-series"->tmdbSeries(a)
                "maze-series"->mazePage(a)
                "trakt-series"->traktSeries(a)
                "addon-movies","addon-series"->addons(a)
                else->error("Unknown Coming Soon source.")
            }
            value.put("day",Store.day()).put("source",a.clean("source"))
            ReleaseReminders.observePage(e,arrayObjects(value.optJSONArray("items")))
            value.toString()
        }
        return prune(JSONObject(raw)).put("fresh",e.usedStale.get()!=true).put("stale",e.usedStale.get()==true)
    }
    fun recheck(event:JSONObject):JSONObject? {
        val item=event.optJSONObject("item")?:return null
        return if(item.clean("type")=="movie"){
            val id=item.optInt("tmdb").takeIf{it>0}?:item.clean("id").removePrefix("tmdb:").toIntOrNull()?:return null
            movie(id,Store.day())
        }else verifyShow(item,Store.day(),event.optDouble("anticipation",0.0),event.clean("rankSource"))
    }
    private fun json(scope:String,path:String,force:Boolean=false):JSONObject {
        paused()
        return JSONObject(e.cached("coming-"+scope+"-"+p.key("tmdb").digest(),path,force){p.fetch("tmdb",path).toString()})
    }
    private fun event(item:JSONObject,day:String,kind:String,origin:String,channel:String=""):JSONObject {
        item.put("upcomingRelease",obj("day" to day,"region" to "US","kind" to kind))
        return obj("eventId" to ("coming:"+item.clean("type")+":"+item.clean("id")),"item" to item,"day" to day,
            "region" to "US","verifiedUs" to true,"kinds" to JSONArray().put(kind),"channel" to channel,
            "service" to ReleaseDates.service(channel),"source" to origin,"origin" to origin)
    }
    private fun movie(id:Int,today:String,force:Boolean=false):JSONObject? {
        if(!enabled("tmdb")||id<=0)return null
        val detail=json("movie","movie/$id?append_to_response=release_dates,external_ids,videos",force)
        val day=ComingSoonRules.movieDate(detail.optJSONObject("release_dates")?:JSONObject(),today)?:return null
        val item=p.tmdbRow(detail,"movie");val imdb=detail.clean("imdb_id")
        if(imdb.matches(Regex("tt[0-9]+")))item.put("playId",imdb)
        val trailer=arrayObjects(detail.optJSONObject("videos")?.optJSONArray("results"))
            .firstOrNull{it.clean("site")=="YouTube"&&it.clean("type")=="Trailer"&&it.clean("key").matches(Regex("[A-Za-z0-9_-]{11}"))}
        if(trailer!=null)item.put("trailerId",trailer.clean("key"))
        return event(item,day,"Theatrical release","https://www.themoviedb.org/movie/$id")
            .put("firstUsRelease",true).put("popularity",detail.optDouble("popularity",0.0).takeIf{it.isFinite()}?:0.0)
    }
    private fun sliced(a:JSONObject,raw:List<JSONObject>,upstreamMore:Boolean,convert:(JSONObject)->JSONObject?):JSONObject {
        val start=a.optInt("offset");val end=minOf(start+4,raw.size);var failed=0
        val result=mutableListOf<JSONObject>()
        for(i in start until end){paused();try{convert(raw[i])?.let(result::add)}catch(ex:Exception){
            if(ex is CancellationException||Thread.currentThread().isInterrupted)throw ex
            failed++
        }}
        val more=end<raw.size||upstreamMore
        val next=obj("page" to (a.optInt("page",1)+if(end<raw.size)0 else 1),"offset" to if(end<raw.size)end else 0,"catalog" to a.optInt("catalog"))
        return obj("items" to JSONArray(result),"more" to more,"next" to next,"partial" to (failed>0),"checked" to (end-start).coerceAtLeast(0),
            "fingerprint" to raw.drop(start).take(4).joinToString("|"){it.clean("id").ifBlank{it.toString().digest()}})
    }
    private fun movies(a:JSONObject):JSONObject {
        require(enabled("tmdb")){"Enable TMDB in Metadata Providers to verify U.S. theater dates."}
        val today=Store.day();val page=a.optInt("page",1)
        // Date ascending discovery, verified against release_dates: film festivals and reissues cannot supply the US date.
        val sort=if(a.clean("sort")=="popular")"popularity.desc" else "primary_release_date.asc"
        val path="discover/movie?region=US&with_release_type=2%7C3&release_date.gte="+ReleaseDates.shift(today,1)+"&sort_by="+sort+"&include_adult=false&include_video=false&page="+page
        val data=json("movies",path,a.optBoolean("force")&&a.optInt("offset")==0)
        return sliced(a,arrayObjects(data.optJSONArray("results")),page<data.optInt("total_pages")&&page<500){movie(it.optInt("id"),today,a.optBoolean("force"))}
    }
    private fun showEvent(show:JSONObject,ep:JSONObject,today:String,rank:Double=0.0,rankSource:String=""):JSONObject? {
        val day=ComingSoonRules.seriesDate(show,ep,today)?:return null
        val channel=ComingSoonRules.usChannel(show)?:return null
        val item=e.feeds.mazeShow(show)
        val value=event(item,day,"Series premiere",show.clean("url"),channel.clean("name"))
            .put("season",1).put("number",1).put("at",ReleaseDates.instant(ep.clean("airstamp")))
            .put("anticipation",rank.takeIf{it.isFinite()&&it>0}?:0.0).put("rankSource",rankSource)
        return value
    }
    private fun mazeShow(item:JSONObject):JSONObject? {
        val imdb=listOf(item.clean("playId"),item.clean("imdb_id"),item.clean("id"),item.optJSONObject("ids")?.clean("imdb").orEmpty()).firstOrNull{it.matches(Regex("tt[0-9]+"))}
        val tvdb=item.optInt("tvdb",item.optJSONObject("ids")?.optInt("tvdb")?:0)
        val existing=item.optInt("maze").takeIf{it>0}?:item.clean("id").removePrefix("maze:").toIntOrNull()
        val path=when{existing!=null&&item.clean("id").startsWith("maze:")->"shows/$existing"
            imdb!=null->"lookup/shows?imdb=$imdb";tvdb>0->"lookup/shows?thetvdb=$tvdb";else->return null}
        paused()
        // Lookup uses a same-host HTTPS 301; Engine follows that redirect, unlike partner API responses.
        return JSONObject(e.cached("coming-maze",path){e.getText("https://api.tvmaze.com/"+path)})
    }
    private fun verifyShow(item:JSONObject,today:String,rank:Double=0.0,rankSource:String=""):JSONObject? {
        if(!enabled("maze"))return null
        val show=mazeShow(item)?:return null
        if(ComingSoonRules.usChannel(show)==null||!ReleaseDates.valid(show.clean("premiered"))||show.clean("premiered")<=today)return null
        val path="shows/"+show.getInt("id")+"/episodebynumber?season=1&number=1"
        paused();val ep=JSONObject(e.cached("coming-maze",path){e.getText("https://api.tvmaze.com/"+path)})
        return showEvent(show,ep,today,rank,rankSource)
    }
    private fun tmdbSeries(a:JSONObject):JSONObject {
        val today=Store.day();val page=a.optInt("page",1)
        val path="discover/tv?first_air_date.gte="+ReleaseDates.shift(today,1)+"&sort_by=popularity.desc&include_null_first_air_dates=false&page="+page
        val data=json("series",path,a.optBoolean("force")&&a.optInt("offset")==0)
        return sliced(a,arrayObjects(data.optJSONArray("results")),page<data.optInt("total_pages")&&page<500){candidate->
            val id=candidate.getInt("id");val detail=json("series-detail","tv/$id?append_to_response=external_ids,videos",a.optBoolean("force"))
            val ext=detail.optJSONObject("external_ids")?:JSONObject();val row=p.tmdbRow(detail,"series").put("imdb_id",ext.clean("imdb_id")).put("tvdb",ext.optInt("tvdb_id"))
            val v=verifyShow(row,today,candidate.optDouble("popularity",0.0),"TMDB popularity")
            v?.getJSONObject("item")?.put("tmdb",id)?.put("background",row.opt("background"))
            val trailer=arrayObjects(detail.optJSONObject("videos")?.optJSONArray("results")).firstOrNull{it.clean("site")=="YouTube"&&it.clean("type")=="Trailer"&&it.clean("key").matches(Regex("[A-Za-z0-9_-]{11}"))}
            if(trailer!=null)v?.getJSONObject("item")?.put("trailerId",trailer.clean("key"))
            v
        }
    }
    private fun traktSeries(a:JSONObject):JSONObject {
        require(configuredTrakt()){"Trakt anticipation data is not configured."}
        val page=a.optInt("page",1);val path="/shows/anticipated?page=$page&limit=20&extended=full"
        val data=JSONArray(e.cached("coming-trakt",path,a.optBoolean("force")&&a.optInt("offset")==0){e.trakt.publicGet(path).toString()})
        return sliced(a,arrayObjects(data),data.length()==20){hit->
            val show=hit.optJSONObject("show")?:return@sliced null
            val first=ReleaseDates.instant(show.clean("first_aired"))?:return@sliced null
            if(Store.day(first)<=Store.day()||show.optInt("aired_episodes")>0)return@sliced null
            verifyShow(show,Store.day(),hit.optDouble("list_count",0.0),"Trakt anticipation")
        }
    }
    /** Filter the large upstream schedule while streaming; retain only confirmed new US premieres. */
    private fun mazeUpcoming(force:Boolean):JSONObject {
        require(enabled("maze")){"TVmaze is disabled in Metadata Providers."}
        return JSONObject(e.cached("coming-maze-premieres","full-v1",force){
            val request=Request.Builder().url("https://api.tvmaze.com/schedule/full").header("Accept","application/json").build()
            e.http.newCall(request).execute().use{response->
                if(!response.isSuccessful)throw ApiStatus(response.code)
                val body=response.body?:error("TVmaze did not return a schedule.")
                val items=mutableListOf<JSONObject>();val today=Store.day()
                // Defensive byte/character budget is a response safety limit, not a title-count truncation.
                val reader=JsonReader(LimitedReader(body.charStream(),64L*1024*1024))
                reader.use{r->r.beginArray();while(r.hasNext()){
                    paused();val ep=JSONObject(JsonParser.parseReader(r).toString())
                    if(ep.optInt("season")==1&&ep.optInt("number")==1){
                        val show=ep.optJSONObject("_embedded")?.optJSONObject("show")?:ep.optJSONObject("show")
                        if(show!=null)showEvent(show,ep,today)?.let(items::add)
                    }
                };r.endArray()}
                obj("items" to JSONArray(items.sortedBy{it.clean("day")})).toString()
            }
        })
    }
    private fun mazePage(a:JSONObject):JSONObject {
        val all=arrayObjects(mazeUpcoming(a.optBoolean("force")&&a.optInt("page",1)==1).optJSONArray("items")).filter{it.clean("day")>Store.day()}
        val start=(a.optInt("page",1)-1)*24;val batch=all.drop(start).take(24)
        return obj("items" to JSONArray(batch),"more" to (start+batch.size<all.size),"next" to obj("page" to a.optInt("page",1)+1,"offset" to 0),
            "fingerprint" to batch.joinToString("|"){it.clean("eventId")},"checked" to batch.size)
    }
    private fun addons(a:JSONObject):JSONObject {
        val type=if(a.clean("source")=="addon-movies")"movie" else "series"
        val catalogs=mutableListOf<Pair<String,JSONObject>>();var unavailable=0
        for(addon in arrayObjects(e.list()).filter{it.optBoolean("enabled")&&!it.optBoolean("system")}){
            paused();val owner=addon.getString("id")
            val manifest=try{e.manifest(owner)}catch(ex:Exception){if(ex is CancellationException||Thread.currentThread().isInterrupted)throw ex;unavailable++;continue}
            for(c in arrayObjects(manifest.optJSONArray("catalogs"))){
                if(c.clean("type")!=type||!Regex("coming soon|upcoming|anticipated",RegexOption.IGNORE_CASE).containsMatchIn(c.clean("name")))continue
                if(arrayObjects(c.optJSONArray("extra")).any{it.optBoolean("isRequired")})continue
                catalogs.add(owner to c)
            }
        }
        val index=a.optInt("catalog");if(index>=catalogs.size)return obj("items" to JSONArray(),"more" to false,"partial" to (unavailable>0),"reason" to if(unavailable>0)"Some installed catalogs are unavailable." else "No compatible upcoming catalog is installed.")
        val(owner,c)=catalogs[index];val skip=(a.optInt("page",1)-1).coerceAtLeast(0)
        val extra=if(skip>0)obj("skip" to skip.toString())else JSONObject()
        val data=e.catalog(owner,type,c.getString("id"),extra,a.optBoolean("force")&&a.optInt("offset")==0)
        val rows=arrayObjects(data.optJSONArray("items"));val hasSkip=arrayObjects(c.optJSONArray("extra")).any{it.clean("name")=="skip"}
        val result=sliced(a,rows,false){item->
            if(type=="movie"){
                var id=item.optInt("tmdb").takeIf{it>0}?:item.clean("id").takeIf{it.startsWith("tmdb:")}?.removePrefix("tmdb:")?.toIntOrNull()
                if(id==null&&enabled("tmdb")){
                    val imdb=listOf(item.clean("id"),item.clean("playId")).firstOrNull{it.matches(Regex("tt[0-9]+"))}
                    if(imdb!=null){val found=json("external-id","find/$imdb?external_source=imdb_id");id=arrayObjects(found.optJSONArray("movie_results")).singleOrNull()?.optInt("id")?.takeIf{it>0}}
                }
                if(id==null)null else movie(id,Store.day(),a.optBoolean("force"))
            }else verifyShow(item,Store.day(),item.optDouble("providerPopularity",0.0),"Metadata popularity")
        }
        if(a.optInt("offset")+4>=rows.size){
            val more=hasSkip&&data.optInt("rawCount")>0
            result.put("more",more||index+1<catalogs.size).put("next",obj("catalog" to if(more)index else index+1,"page" to if(more)skip+data.optInt("rawCount")+1 else 1,"offset" to 0))
        }
        if(unavailable>0)result.put("partial",true)
        return result
    }
    private class LimitedReader(reader:Reader,private var remaining:Long):FilterReader(reader) {
        override fun read():Int {val v=super.read();if(v>=0&&--remaining<0)error("TVmaze schedule exceeds the supported response size.");return v}
        override fun read(buffer:CharArray,offset:Int,count:Int):Int {val n=super.read(buffer,offset,count);if(n>0){remaining-=n;if(remaining<0)error("TVmaze schedule exceeds the supported response size.")};return n}
    }
}
