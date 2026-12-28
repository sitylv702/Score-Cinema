package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.Date
import java.util.TimeZone

object ReleaseDates {
    private val dayRx=Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    private val instantRx=Regex(".+[Tt].+(Z|[+-][0-9]{2}:[0-9]{2})")
    private val fracRx=Regex("[.][0-9]+")
    private val slugRx=Regex("[^a-z0-9]")
    private val fmtDay=object:ThreadLocal<SimpleDateFormat>(){override fun initialValue()=SimpleDateFormat("yyyy-MM-dd",Locale.US).apply{timeZone=Store.pacific;isLenient=false}}
    private val fmtDayHour=object:ThreadLocal<SimpleDateFormat>(){override fun initialValue()=SimpleDateFormat("yyyy-MM-dd HH",Locale.US).apply{timeZone=Store.pacific;isLenient=false}}
    private val fmtIso=object:ThreadLocal<SimpleDateFormat>(){override fun initialValue()=SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX",Locale.US).apply{timeZone=Store.pacific;isLenient=false}}
    fun valid(day:String)=day.matches(dayRx)&&runCatching { fmtDay.get()!!.parse(day)!=null }.getOrDefault(false)
    fun dayAt(day:String,hour:Int=12):Long {require(valid(day));return fmtDayHour.get()!!.parse(day+" "+hour.toString().padStart(2,'0'))!!.time}
    fun shift(day:String,n:Int)=Store.day(Calendar.getInstance(Store.pacific).apply{timeInMillis=dayAt(day);add(Calendar.DATE,n)}.timeInMillis)
    fun instant(value:String):Long? {
        if(!value.matches(instantRx))return null
        return runCatching{fmtIso.get()!!.parse(value.replace(fracRx,""))!!.time}.getOrNull()
    }
    fun excluded(name:String)=name.trim().lowercase(Locale.US) in setOf("zeus","the zeus network","zeus network")
    fun service(name:String):String {
        val key=name.lowercase(Locale.US).replace("+","plus").replace(slugRx,"")
        return when(key){
            "netflix"->"netflix";"amazonprimevideo","primevideo","amazon"->"prime-video";"disneyplus"->"disney-plus";"hbomax","max"->"hbo-max"
            "appletv","appletvplus"->"apple-tv-plus";"paramountplus"->"paramount-plus";"peacock","peacockpremium"->"peacock"
            "starz"->"starz"
            "discoveryplus"->"discovery-plus";else->""
        }
    }
}

class ReleaseCalendar(private val e:Engine){
    private val providers get()=e.providers
    fun sources()=JSONArray(buildList<String>{
        if(providers.enabled("maze"))add("maze")
        if(providers.enabled("cinema")){add("cinema");add("cinema-series")}
        if(providers.enabled("tmdb")){add("theatrical");add("digital");add("tmdb-movies");add("tmdb-series")}
        if(providers.enabled("watchmode"))add("watchmode")
        if(providers.enabled("tvdb")){add("tvdb-movies");add("tvdb-series")}
        if(available("trakt-movies")){add("trakt-movies");add("trakt-episodes")}
        for(addon in arrayObjects(e.list()))if(addon.optBoolean("enabled")&&!addon.optBoolean("system")){
            val id=addon.getString("id");add("addon-movie:"+id);add("addon-series:"+id)
        }
    })
    private fun owner(source:String)=if(source in listOf("theatrical","digital"))"tmdb" else source.substringBefore('-')
    private fun cacheKey(args:JSONObject):String{
        val source=args.getString("source")
        val identity=if(isAddon(source))e.addon(source.substringAfter(':')).getString("url") else providers.key(owner(source))
        return listOf("r20",source,args.getString("day"),args.optInt("page",1),args.optBoolean("boundaries"),
            args.optString("network"),args.optInt("catalog"),args.optInt("offset"),args.optString("last"),identity.digest()).joinToString("|")
    }
    fun read(a:JSONObject):JSONObject{
        val day=a.getString("day");val source=a.getString("source");val page=a.optInt("page",1)
        require(ReleaseDates.valid(day)&&available(source)&&page>0)
        return e.db.read("cache:release-days",cacheKey(a))?.let{JSONObject(it.second).put("fresh",Store.day(it.first)==Store.day())}?:JSONObject()
    }
    fun page(a:JSONObject):JSONObject{
        val day=a.getString("day");val source=a.getString("source");val page=a.optInt("page",1);val boundaries=a.optBoolean("boundaries")
        require(ReleaseDates.valid(day)&&page>0&&available(source))
        e.usedStale.set(false);val key=cacheKey(a);val previous=e.db.read("cache:release-days",key)
        if(!a.optBoolean("force")&&previous!=null&&Store.day(previous.first)==Store.day())return JSONObject(previous.second)
        val result=when(source){
            "maze"->television(day,boundaries,a.optString("network"),a.optBoolean("force"))
            "cinema","cinema-series"->cinemeta(day,page-1,source=="cinema-series",a.optBoolean("force"))
            "tmdb-series","tmdb-movies"->tmdbPremieres(day,page,source=="tmdb-series")
            "trakt-episodes","trakt-movies"->traktCalendar(day,source=="trakt-episodes")
            "tvdb-series","tvdb-movies"->tvdbTitles(day,page,source=="tvdb-series",a.optBoolean("force"))
            "digital","theatrical"->tmdb(day,page,source,a.optBoolean("force"))
            "watchmode"->watchmode(day)
            else->if(isAddon(source))addonTitles(day,source,page,a) else error("Unknown calendar source.")
        }
        if(!result.optBoolean("partial")&&e.usedStale.get()!=true)e.db.write("cache:release-days",key,result.toString())
        ReleaseReminders.observePage(e,arrayObjects(result.optJSONArray("items")))
        return result
    }

    private fun television(day:String,boundaries:Boolean,network:String,force:Boolean=false):JSONObject{
        val events=linkedMapOf<String,JSONObject>();var failures=0
        // US eastern broadcasts and globally timed streams can fall on an adjacent Pacific date.
        for(delta in listOf(0,1,-1))for(web in listOf(false,true)){
            check(!e.playing&&!Thread.currentThread().isInterrupted){"Calendar refresh paused during playback."}
            val date=ReleaseDates.shift(day,delta);val path=(if(web)"schedule/web?date=" else "schedule?country=US&date=")+date
            val raw=try{JSONArray(e.cached("schedule-raw",path,force){providers.fetch("maze",path).toString()})}catch(ex:Exception){failures++;continue}
            for(ep in arrayObjects(raw)){
                val show=ep.optJSONObject("show")?:ep.optJSONObject("_embedded")?.optJSONObject("show")?:continue
                val event=episode(ep,show,web,true)?:continue
                if(event.optString("day")!=day)continue
                val id=event.getString("eventId");if(events.containsKey(id))continue
                if(boundaries&&(network.isEmpty()||event.optString("network")==network))runCatching{seasonFlags(event,ep,show)}
                events[id]=event
            }
        }
        if(failures==6)error("TVmaze schedules are temporarily unavailable.")
        return obj("items" to JSONArray(events.values.toList()),"partial" to (failures>0),"more" to false)
    }
    fun featuredPremieres(today:String):List<JSONObject>{
        val events=mutableListOf<JSONObject>()
        for(delta in listOf(1,0,3)){
            if(e.playing)break
            val date=ReleaseDates.shift(today,delta)
            for(web in listOf(true,false)){
                val path=(if(web)"schedule/web?country=" else "schedule?country=US")+"&date="+date
                val raw=runCatching{JSONArray(e.cached("schedule-raw",path){providers.fetch("maze",path).toString()})}.getOrNull()?:continue
                for(ep in arrayObjects(raw)){
                    if(ep.optInt("number")!=1)continue
                    val show=ep.optJSONObject("show")?:ep.optJSONObject("_embedded")?.optJSONObject("show")?:continue
                    if(web&&ReleaseDates.service(show.optJSONObject("webChannel")?.optString("name").orEmpty()).isEmpty())continue
                    episode(ep,show,web)?.let{events.add(it)}
                }
            }
            if(events.size>=3)break
        }
        return events
    }
    private fun episode(ep:JSONObject,show:JSONObject,global:Boolean,allChannels:Boolean=false):JSONObject?{
        val air=ep.optString("airdate");if(!ReleaseDates.valid(air))return null
        val timed=ep.optString("airtime").matches(Regex("[0-9]{2}:[0-9]{2}"))
        val instant=if(timed)ReleaseDates.instant(ep.optString("airstamp")) else null
        val day=instant?.let{Store.day(it)}?:air
        val season=ep.optInt("season",0);val number=ep.optInt("number",-1)
        val channel=show.optJSONObject("webChannel")?:show.optJSONObject("network");val name=channel?.optString("name").orEmpty()
        // A global web channel is not evidence of a specific US release. Local US
        // schedules and a channel's explicit country are regional evidence.
        val region=channel?.optJSONObject("country")?.optString("code").orEmpty().ifEmpty{if(!global)"US" else ""}
        if(!allChannels&&ReleaseDates.excluded(name))return null
        val item=e.feeds.mazeShow(show).put("episodeSeason",season).put("episodeNumber",number)
        val flags=JSONArray().put("Episode")
        if(number==1&&season>0){if(show.optJSONObject("webChannel")!=null)flags.put("Streaming premiere");flags.put("Season premiere");if(season==1)flags.put("Series premiere")}
        when(ep.optString("type").lowercase(Locale.US)){
            "season_finale","season finale"->flags.put("Season finale")
            "series_finale","series finale","season_finale_and_series_finale"->{flags.put("Season finale");flags.put("Series finale")}
        }
        if(show.optString("status")=="Ended"&&show.optString("ended")==air&&show.optJSONObject("_links")?.optJSONObject("previousepisode")?.optString("href")?.endsWith("/"+ep.getInt("id"))==true){flags.put("Series finale");flags.put("Season finale")}
        return obj("eventId" to ("maze:"+ep.getInt("id")),"item" to item,"day" to day,"sourceDay" to air,"network" to show.optJSONObject("network")?.optInt("id")?.takeIf{it>0}?.let{"network-"+it},"at" to instant,"title" to ep.optString("name"),"season" to season,"number" to number,"kinds" to flags,"service" to ReleaseDates.service(name),"channel" to name,"source" to (if(global)"TVmaze · web schedule" else "TVmaze · US schedule"),"releaseRegion" to region,"regionVerified" to region.isNotEmpty(),"showType" to show.optString("type"),"genres" to (show.optJSONArray("genres")?:JSONArray()),"scheduleDays" to (show.optJSONObject("schedule")?.optJSONArray("days")?:JSONArray()),"picture" to ep.optJSONObject("image")?.optString("medium").orEmpty().ifEmpty{ep.optJSONObject("image")?.optString("original").orEmpty()},"summary" to Jsoup.parse(Charts.clean(ep.optString("summary"))).text(),"origin" to ep.optString("url"))
    }
    private fun seasonFlags(event:JSONObject,ep:JSONObject,show:JSONObject){
        val id=show.getInt("id");val seasons=JSONArray(e.cached("season-boundaries",id.toString()){providers.fetch("maze","shows/"+id+"/seasons").toString()})
        val season=arrayObjects(seasons).find{it.optInt("number")==ep.optInt("season")}?:return
        val day=ep.getString("airdate");val flags=event.getJSONArray("kinds");val count=season.optInt("episodeOrder",-1)
        if(season.optString("endDate")==day&&count>0&&count==ep.optInt("number",-2)&&!flags.toString().contains("Season finale"))flags.put("Season finale")
        if(count>1&&season.optString("premiereDate")==day&&season.optString("endDate")==day&&ep.optInt("number")==1)flags.put("Full-season release")
    }
    private fun cinemeta(day:String,offset:Int,series:Boolean,force:Boolean):JSONObject{
        val extra=obj("genre" to day.take(4));if(offset>0)extra.put("skip",offset.toString())
        val result=e.catalog("cinema",if(series)"series" else "movie","year",extra,force)
        val items=arrayObjects(result.optJSONArray("items")).mapNotNull{
            titleEvent(it,day,"Cinemeta · release territory and format unspecified",(if(series)"cinema-series:" else "film:")+it.optString("id"))
        }
        val count=result.optInt("rawCount");val raw=arrayObjects(result.optJSONArray("items"))
        return obj("items" to JSONArray(items),"more" to (count>0),"next" to (offset+count+1),"fingerprint" to raw.joinToString(","){it.optString("id")}.digest())
    }
    private fun tmdb(day:String,page:Int,source:String,force:Boolean=false):JSONObject{
        val mode=if(source=="digital")"4" else "2%7C3"
        val raw=providers.fetch("tmdb","discover/movie?region=US&release_date.gte="+day+"&release_date.lte="+day+"&with_release_type="+mode+"&include_adult=false&page="+page) as JSONObject
        val rows=arrayObjects(raw.optJSONArray("results")).mapNotNull{v->
            val id=v.getInt("id")
            val regional=JSONObject(e.cached("calendar-tmdb-dates-"+providers.key("tmdb").digest(),id.toString(),force){
                providers.fetch("tmdb","movie/"+id+"/release_dates").toString()
            })
            val types=if(source=="digital")setOf(4) else setOf(2,3)
            val us=arrayObjects(regional.optJSONArray("results")).find{it.optString("iso_3166_1")=="US"}
            if(arrayObjects(us?.optJSONArray("release_dates")).none{it.optInt("type") in types&&it.optString("release_date").take(10)==day})return@mapNotNull null
            val item=providers.tmdbRow(v,"movie")
            val firstUs= arrayObjects(us?.optJSONArray("release_dates")).filter{it.optInt("type") in setOf(2,3,4,5,6)}.map{it.optString("release_date").take(10)}.filter{ReleaseDates.valid(it)}.minOrNull()
            obj("firstUsRelease" to (firstUs==day),"eventId" to ("tmdb:"+v.getInt("id")+":"+source),"day" to day,"item" to item,"kinds" to JSONArray().put(if(source=="digital")"Digital release" else "Theatrical release"),"source" to "TMDB · US regional release","releaseRegion" to "US","regionVerified" to true)
        }
        return obj("items" to JSONArray(rows),"more" to (page<raw.optInt("total_pages")&&page<500),"next" to page+1)
    }
    private fun watchmode(day:String):JSONObject{
        val prefix="title-release-dates/?regions=US&start_date="+ReleaseDates.shift(day,-1)+"&end_date="+ReleaseDates.shift(day,1)
        val rows=providers.fetch("watchmode",prefix) as JSONArray
        val names=JSONArray(e.cached("release-watch-sources","US"){providers.fetch("watchmode","sources/?regions=US").toString()})
        val directory=arrayObjects(names).associate{it.optInt("id") to it.optString("name")}
        val events=arrayObjects(rows).filter{it.optString("region")=="US"}.mapNotNull{v->
            val kind=v.optString("type");val theater=kind=="theatrical_release"
            if(!theater&&kind !in listOf("streaming_movie_release","streaming_tv_season_release"))return@mapNotNull null
            if(v.optString("verification_status")=="unverified")return@mapNotNull null
            if(!theater&&v.has("is_verified")&&!v.optBoolean("is_verified")&&v.optInt("is_verified")!=1)return@mapNotNull null
            val instant=if(v.optString("time_precision")=="time")ReleaseDates.instant(v.optString("release_at")) else null
            if((instant?.let { Store.day(it) }?:v.optString("release_date"))!=day)return@mapNotNull null
            val series=kind=="streaming_tv_season_release";val id=v.getInt("id");val name=directory[v.optInt("provider_id")].orEmpty()
            
            val flags=JSONArray().put(if(theater)"Theatrical release" else "Streaming premiere");if(series){flags.put("Season premiere");if(v.optInt("season")==1)flags.put("Series premiere")}
            val item=obj("id" to ("watchmode:"+id),"owner" to "watchmode","type" to if(series)"series" else "movie","name" to v.optString("title"),"language" to Charts.clean(v.optString("original_language")))
            obj("eventId" to listOf("watchmode",id,kind,v.optInt("provider_id"),v.optInt("season")).joinToString(":"),"item" to item,"day" to day,"at" to instant,"season" to v.optInt("season"),"kinds" to flags,"service" to ReleaseDates.service(name),"channel" to name,"source" to "Watchmode · US regional release","releaseRegion" to "US","regionVerified" to true)
        }
        return obj("items" to JSONArray(events),"more" to false)
    }
    private fun isAddon(source:String)=source.startsWith("addon-movie:")||source.startsWith("addon-series:")
    private fun available(source:String):Boolean = when {
        isAddon(source)->e.enabled(source.substringAfter(':'))
        owner(source)=="trakt"->providers.cfg("trakt").optBoolean("enabled",e.trakt.status().optBoolean("connected"))
        else->providers.enabled(owner(source))
    }

    // A date must come from the provider's release field, never the year or the catalog name.
    private fun titleEvent(item:JSONObject,day:String,label:String,eventId:String):JSONObject? {
        val raw=item.optString("releaseDate")
        if(!raw.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}(?:[T ].+)?"))||raw.take(10)!=day||
            item.optString("id").isBlank()||item.optString("name").isBlank())return null
        val kind=if(item.optString("type")=="series")"Series premiere" else "Movie release"
        return obj("eventId" to eventId,"item" to item,"day" to day,"kinds" to JSONArray().put(kind),"source" to label)
    }

    private fun tmdbPremieres(day:String,page:Int,series:Boolean):JSONObject {
        val type=if(series)"series" else "movie"
        val field=if(series)"first_air_date" else "primary_release_date"
        val endpoint=if(series)"tv" else "movie"
        val raw=providers.fetch("tmdb","discover/"+endpoint+"?"+field+".gte="+day+"&"+field+".lte="+day+"&include_adult=false&page="+page) as JSONObject
        val items=arrayObjects(raw.optJSONArray("results")).mapNotNull {
            val item=providers.tmdbRow(it,type)
            titleEvent(item,day,"TMDB · first release","first:"+type+":"+item.getString("id"))
        }
        return obj("items" to JSONArray(items),"more" to (page<minOf(500,raw.optInt("total_pages"))),"next" to page+1)
    }

    private fun traktCalendar(day:String,shows:Boolean):JSONObject{
        // A Pacific broadcast day extends into the next UTC date.
        val path=if(shows)"/calendars/all/shows/"+day+"/2?extended=full" else "/calendars/all/movies/"+day+"/1"
        val rows=e.trakt.calendarGet(path) as JSONArray
        val events=arrayObjects(rows).mapNotNull { row->
            val raw=row.optJSONObject(if(shows)"show" else "movie")?:return@mapNotNull null
            val item=e.trakt.toRow(raw,shows)
            if(!shows){
                item.put("releaseDate",row.optString("released"))
                return@mapNotNull titleEvent(item,day,"Trakt · movie release","trakt-film:"+item.getString("id"))
            }
            val ep=row.optJSONObject("episode")?:return@mapNotNull null
            val at=ReleaseDates.instant(row.optString("first_aired"))?:return@mapNotNull null
            if(Store.day(at)!=day)return@mapNotNull null
            val season=ep.optInt("season",-1);val number=ep.optInt("number",-1)
            if(season<0||number<0)return@mapNotNull null
            val flags=linkedSetOf("Episode")
            when(ep.optString("episode_type")){
                "season_finale"->flags.add("Season finale")
                "series_finale"->{flags.add("Season finale");flags.add("Series finale")}
                "series_premiere"->{flags.add("Series premiere");flags.add("Season premiere")}
                "season_premiere"->flags.add("Season premiere")
            }
            if(season>0&&number==1){flags.add("Season premiere");if(season==1)flags.add("Series premiere")}
            obj("eventId" to ("trakt-episode:"+item.getString("id")+":"+season+":"+number),"item" to item,
                "day" to day,"at" to at,"title" to ep.optString("title"),"season" to season,"number" to number,
                "summary" to ep.optString("overview"),"kinds" to JSONArray(flags.toList()),"source" to "Trakt · first broadcast")
        }
        return obj("items" to JSONArray(events),"more" to false)
    }

    private fun tvdbTitles(day:String,page:Int,series:Boolean,force:Boolean):JSONObject{
        val type=if(series)"series" else "movie"
        val offset=(page-1)*100
        val path="search?type="+type+"&year="+day.take(4)+"&offset="+offset+"&limit=100"
        val response=JSONObject(e.cached("calendar-tvdb-"+providers.key("tvdb").digest(),path,force){providers.fetch("tvdb",path).toString()})
        val rows=arrayObjects(response.optJSONArray("data"))
        val items=rows.mapNotNull { row->
            val id=row.optString("tvdb_id").toIntOrNull()?:return@mapNotNull null
            val imdb=arrayObjects(row.optJSONArray("remote_ids")).map{it.optString("id")}.firstOrNull{it.matches(Regex("tt[0-9]+"))}
            val item=obj("id" to (imdb?:"tvdb:"+id),"type" to type,"owner" to "tvdb","tvdb" to id,
                "name" to row.optString("name"),"poster" to row.optString("image_url"),"releaseDate" to row.optString("first_air_time"),"releaseInfo" to row.optString("year"))
            titleEvent(item,day,"TheTVDB · first release","tvdb:"+type+":"+id)
        }
        return obj("items" to JSONArray(items),"more" to (rows.size==100&&offset+100<5000),"next" to page+1,
            "fingerprint" to rows.joinToString(","){it.optString("tvdb_id")}.digest())
    }

    private fun addonTitles(day:String,source:String,page:Int,args:JSONObject):JSONObject{
        val owner=source.substringAfter(':');val type=if(source.startsWith("addon-movie:"))"movie" else "series"
        val manifest=e.manifest(owner)
        val catalogs=arrayObjects(manifest.optJSONArray("catalogs")).filter { c->
            c.optString("type")==type && c.optString("id").isNotBlank() && arrayObjects(c.optJSONArray("extra")).none {
                it.optBoolean("isRequired") && it.optString("name")!="skip" &&
                    !(it.optString("name")=="genre"&&it.optJSONArray("options")?.toString()?.contains(JSONObject.quote(day.take(4)))==true)
            }
        }
        val index=args.optInt("catalog",0);val offset=args.optInt("offset",0);require(index>=0&&offset>=0)
        val catalog=catalogs.getOrNull(index)?:return obj("items" to JSONArray(),"more" to false)
        val supported=arrayObjects(catalog.optJSONArray("extra"));val extra=JSONObject()
        if(supported.any{it.optString("name")=="genre"&&it.optJSONArray("options")?.toString()?.contains(JSONObject.quote(day.take(4)))==true})extra.put("genre",day.take(4))
        val skip=supported.any{it.optString("name")=="skip"}
        if(offset>0||supported.any{it.optString("name")=="skip"&&it.optBoolean("isRequired")})extra.put("skip",offset.toString())
        val result=e.catalog(owner,type,catalog.getString("id"),extra,args.optBoolean("force"))
        val raw=arrayObjects(result.optJSONArray("items"))
        val items=raw.mapNotNull { title->titleEvent(title,day,manifest.optString("name")+" · catalog release date",
            "addon:"+listOf(owner,type,title.optString("id")).joinToString("|").digest()) }
        val count=result.optInt("rawCount")
        val token=(catalog.getString("id")+"|"+raw.joinToString(","){it.optString("id")}).digest()
        val again=skip&&count>0&&token!=args.optString("last")
        return obj("items" to JSONArray(items),"more" to (again||index+1<catalogs.size),"next" to page+1,
            "catalog" to (if(again)index else index+1),"offset" to (if(again)offset+count else 0),
            "fingerprint" to (if(again)token else "advance:"+index))
    }

    fun recheck(event:JSONObject):JSONObject?{
        if(event.optString("eventId").startsWith("coming:"))return e.comingSoon.recheck(event)
        val key=event.getString("eventId");val old=event.getString("day")
        if(key.startsWith("maze:")&&providers.enabled("maze")){
            val ep=providers.fetch("maze","episodes/"+key.substringAfter(':')+"?embed=show") as JSONObject
            val show=ep.optJSONObject("_embedded")?.optJSONObject("show")?:return null
            return episode(ep,show,event.optString("source").contains("web"),true)
        }
        if(key.startsWith("film:")&&providers.enabled("cinema")){
            val item=event.getJSONObject("item")
            val meta=e.meta("cinema","movie",item.getString("id"))
            val day=meta.optString("releaseDate").take(10).ifEmpty{meta.optString("released").take(10)}
            if(ReleaseDates.valid(day))return JSONObject(event.toString()).put("day",day)
        }
        if(key.matches(Regex("tmdb:[0-9]+:(digital|theatrical)"))&&providers.enabled("tmdb")){
            val kind=if(key.endsWith(":digital"))listOf(4) else listOf(2,3)
            val v=providers.fetch("tmdb","movie/"+key.split(':')[1]+"/release_dates") as JSONObject
            val us=arrayObjects(v.optJSONArray("results")).find{it.optString("iso_3166_1")=="US"}?:return null
            val dates=arrayObjects(us.optJSONArray("release_dates")).filter{it.optInt("type") in kind}.map{it.optString("release_date").take(10)}.filter{ReleaseDates.valid(it)}.distinct()
            if(old in dates)return event
            if(dates.size==1)return JSONObject(event.toString()).put("day",dates.single())
        }
        return null
    }
    fun explore(a:JSONObject):JSONObject{
        if(a.optString("mode")=="Factual")return FactualCatalog(e).page(a)
        val page=a.optInt("page",1);require(page>0);val mode=a.getString("mode");val year=a.optInt("year")
        val rows=try{JSONArray(e.cached("maze-index",(page-1).toString()){providers.fetch("maze","shows?page="+(page-1)).toString()})}catch(s:ApiStatus){if(s.status==404)JSONArray() else throw s}
        val items=arrayObjects(rows).filter{v->
            val date=Charts.clean(v.optString("premiered"));val y=date.take(4).toIntOrNull()?:0
            when(mode){
                "Coming soon"->date>Store.day();"Decade"->y in year until year+10;"Release year"->y==year
                "Documentaries"->v.optString("type")=="Documentary";"Reality TV"->v.optString("type")=="Reality"
                "Genres"->v.optJSONArray("genres")?.toString()?.contains(JSONObject.quote(a.getString("genre")),true)==true
                else->true
            }
        }.map{e.feeds.mazeShow(it)}
        return obj("items" to JSONArray(items),"more" to (rows.length()>0))
    }
}
