package com.niteowltv.ondemand

import com.niteowltv.player.CinemaTitle
import com.niteowltv.player.LiveVisibility
import org.json.JSONObject
import java.util.concurrent.CancellationException

/** Use dated releases from configured catalogs. Do not probe streams or wake the recommendation host. */
internal object EliteReleaseCatalog {
    // Select from popular catalogs by release month. Expand into earlier months
    // only for sparse rows. A season update is never a series premiere.
    private fun month(now:Long,back:Int):String{
        val time=java.util.Calendar.getInstance(Store.pacific).apply{
            timeInMillis=now
            set(java.util.Calendar.DAY_OF_MONTH,1)
            add(java.util.Calendar.MONTH,-back)
        }
        return Store.day(time.timeInMillis)
    }
    private val services=listOf("netflix","prime-video","disney-plus","hbo-max","apple-tv-plus","paramount-plus")
    private val backdrop=Regex("https://image[.]tmdb[.]org/t/p/(?:w[0-9]+|original)/[A-Za-z0-9_.-]+")
    private val imdb=Regex("tt[0-9]+")
    private fun active(e:Engine)=!Thread.currentThread().isInterrupted && !e.playing && LiveVisibility.eliteHomeOnly
    private const val shelfBucket="cache:home-release-v1"
    private val retry=java.util.Collections.synchronizedMap(object:LinkedHashMap<String,Long>(){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Long>)=size>12
    })
    private val feedsByName=Regex("popular|trending|premiere|new|release|top",RegexOption.IGNORE_CASE)
    private fun revision(db:Store)=db.catalogRevision()
    // This path uses only the local encrypted store. It does not initialize Engine,
    // player providers, the web bridge, the recommendation engine, or a streaming search.
    fun collect(db:Store,profile:String,type:String,engine:()->Engine,emit:(List<CinemaTitle>)->Unit){
        require(type=="movie" || type=="series")
        val stamp=revision(db)
        val key=(profile+"|"+type).digest()
        val now=System.currentTimeMillis()
        val saved=runCatching{db.read(shelfBucket,key)}.getOrNull()
        var previous=emptyList<CinemaTitle>()
        if(saved!=null && saved.second.length<=850000){
            val snapshot=runCatching{JSONObject(saved.second)}.getOrNull()
            if(snapshot!=null && snapshot.optString("revision")==stamp){
                previous=select(profile,type,arrayObjects(snapshot.optJSONArray("items")),now)
                if(previous.isNotEmpty()){
                    emit(previous)
                    if(now-saved.first in 0 until 30*60_000L && Store.day(saved.first)==Store.day(now))return
                }
            }
        }
        if(Thread.currentThread().isInterrupted || !LiveVisibility.eliteHomeOnly)return
        val retryKey=key+"|"+stamp
        if((retry.get(retryKey)?:0L)>android.os.SystemClock.elapsedRealtime())return
        val e=engine()
        var fresh=false
        var shown=previous
        fun publish(result:List<CinemaTitle>){
            if(result.isNotEmpty() && result!=shown && active(e)){
                emit(result)
                shown=result
            }
        }
        val result=read(e,profile,type,previous,{rows->publish(rows)},{fresh=true})
        if(!active(e) || revision(db)!=stamp)return
        if(!fresh || result.isEmpty()){
            retry.put(retryKey,android.os.SystemClock.elapsedRealtime()+25_000L)
            return
        }
        retry.remove(retryKey)
        publish(result)
        val items=org.json.JSONArray()
        for(v in result)items.put(JSONObject(v.entry))
        runCatching{db.write(shelfBucket,key,obj("revision" to stamp,"items" to items).toString())}
    }
    // Borrow only already-downloaded, eligible AIOMetadata catalog pages. Never
    // infer an endpoint or fetch an add-on manifest or stream from Home.
    private fun metadata(e:Engine,type:String):List<JSONObject>{
        val rows=ArrayList<JSONObject>()
        for(addon in arrayObjects(e.list()).filter{it.optBoolean("enabled") && !it.optBoolean("system")}){
            val id=addon.clean("id")
            if(e.db.read("addon-kind",id)?.second!="aiometa")continue
            val manifest=e.db.read("cache:"+id,"manifest".digest())?.second?:continue
            val catalogs=arrayObjects(JSONObject(manifest).optJSONArray("catalogs")).filter{
                it.clean("type")==type && feedsByName.containsMatchIn(it.clean("name")+" "+it.clean("id")) &&
                    arrayObjects(it.optJSONArray("extra")).none{p->p.optBoolean("isRequired")}
            }
            for(page in catalogs.take(6)){
                val saved=e.savedCatalog(id,type,page.clean("id"))?:continue
                rows+=saved.onEach{it.put("availability","AIOMetadata cached catalog")}
                if(rows.size>=40)return rows
            }
        }
        return rows
    }
    fun read(e:Engine,profile:String,type:String,previous:List<CinemaTitle> = emptyList(),
             preview:(List<CinemaTitle>)->Unit={},fresh:()->Unit={}):List<CinemaTitle> = e.readHomeCatalog{
        if(!active(e))return@readHomeCatalog emptyList()
        require(type=="movie" || type=="series")
        val now=System.currentTimeMillis()
        val today=Store.day(now)
        val deadline=android.os.SystemClock.elapsedRealtime()+11_000L
        val selection=mutableListOf<JSONObject>()
        val recent=month(now,5)
        var firstPage=previous.isEmpty()
        var ready=emptyList<CinemaTitle>()
        var incomplete=false
        fun add(local:Boolean=false,fetch:()->List<JSONObject>){
            if(!active(e) || android.os.SystemClock.elapsedRealtime()>=deadline)return
            e.usedStale.set(false)
            try{
                val items=fetch()
                // A cached response still has to pass the current date, rating and availability checks.
                if(e.usedStale.get()==true)incomplete=true
                if(items.isEmpty())return
                selection.addAll(items)
                ready=select(profile,type,selection,now)
                if(ready.isNotEmpty()){
                    if(firstPage){
                        firstPage=false
                        preview(ready)
                    }
                    if(!local && e.usedStale.get()!=true && select(profile,type,items,now).isNotEmpty())fresh()
                }
            }catch(ex:Exception){
                if(!local)incomplete=true
                if(ex is InterruptedException || ex is CancellationException || Thread.currentThread().isInterrupted)
                    throw CancellationException()
            }finally{e.usedStale.remove()}
        }
        // A shared local page can paint while the next request is still in flight.
        add(true){metadata(e,type)}
        val cinema=e.enabled("cinema")
        if(firstPage && cinema)add(true){
            e.savedCatalog("cinema",type,"top").orEmpty().onEach{it.put("availability","Cinemeta top")}
        }
        // Existing Cinemeta top catalog can also supply dated premieres when US feeds are sparse.
        if(cinema)add{
            val page=e.catalog("cinema",type,"top",JSONObject(),false)
            arrayObjects(page.optJSONArray("items")).map{it.put("availability","Cinemeta top")}
        }
        if(e.providers.enabled("tmdb"))add{
            val tv=type=="series"
            val date=if(tv)"first_air_date" else "primary_release_date"
            val path="discover/"+(if(tv)"tv" else "movie")+"?include_adult=false&language=en-US&watch_region=US"+
                "&with_watch_monetization_types=flatrate%7Cfree%7Cads&sort_by=popularity.desc&vote_count.gte=1&"+date+".lte="+today+
                "&"+date+".gte="+recent
            val bucket="elite-releases-"+e.providers.key("tmdb").digest()
            val result=e.cached(bucket,path){
                val page=e.providers.fetch("tmdb",path) as JSONObject
                require(page.has("results"));page.toString()
            }
            arrayObjects(JSONObject(result).optJSONArray("results")).filter{!it.optBoolean("adult") && it.optInt("id")>0}
                .map{raw->
                    e.providers.tmdbRow(raw,type).put("availability","TMDB US streaming")
                        .put("vote_count",raw.optInt("vote_count")).putOpt("vote_average",raw.opt("vote_average"))
                }
        }
        // Match the On Demand US service feed and its exact Engine cache keys.
        if(ready.size<12 && e.enabled("service")){
            for(slug in services){
                if(ready.size>=12 || !active(e) || android.os.SystemClock.elapsedRealtime()>=deadline)break
                add{
                    val feed=e.feeds.service(slug,type)
                    if(!feed.optBoolean("available"))emptyList()
                    else arrayObjects(feed.optJSONArray("items")).map{it.put("availability",slug)}
                }

            }
        }
        if(!active(e))return@readHomeCatalog emptyList()
        // Never replace a good shelf with a failed/partial response. Recheck
        // dates and ratings on retained titles and prefer fresh copies on a tie.
        if(ready.isEmpty())previous
        else if(incomplete && previous.isNotEmpty())select(profile,type,selection+previous.map{JSONObject(it.entry)},now)
        else ready
    }
    fun select(profile:String,type:String,items:List<JSONObject>,now:Long):List<CinemaTitle>{
        val today=Store.day(now)
        val first=month(now,5)
        val ids=hashSetOf<String>()
        val aliases=hashSetOf<String>()
        val result=mutableListOf<CinemaTitle>()
        val dates=mutableListOf<String>()
        val popularity=mutableListOf<Double>()
        for(item in items.sortedByDescending{it.optString("releaseDate").take(10)}){
            val name=item.clean("name").trim()
            val id=item.clean("id")
            val evidence=item.clean("availability")
            val tmdb=item.optInt("tmdb",0)
            val allowed=when(item.clean("owner")){
                "tmdb"->evidence=="TMDB US streaming" && tmdb>0 && id=="tmdb:$tmdb"
                "service"->evidence in services && imdb.matches(id)
                "cinema"->evidence=="Cinemeta top" && imdb.matches(id)
                else->evidence=="AIOMetadata cached catalog" && item.clean("owner").isNotBlank() && imdb.matches(id)
            }
            if(!allowed || name.isBlank() || item.clean("type")!=type || item.optBoolean("adult") ||
                item.optBoolean("unavailable") || item.has("available") && !item.optBoolean("available"))continue
            // Strict original movie release or series premiere. Never infer a date from catalog order,
            // an episode, season, update timestamp or an availability change.
            if(item.has("episodeNumber") || item.has("season_number") || item.has("episodeId"))continue
            val date=item.clean("releaseDate")
            val day=date.take(10)
            if(day !in first..today || !ReleaseDates.valid(day))continue
            if(date.length>10 && (ReleaseDates.instant(date)?:Long.MAX_VALUE)>now)continue
            val year=day.take(4)
            val reported=item.clean("releaseInfo").take(4)
            if(reported.toIntOrNull()!=null && reported!=year)continue
            val rating=if(item.clean("owner")=="tmdb"){
                if(item.optInt("vote_count")<=0)continue
                item.optDouble("vote_average")
            }else item.optDouble("imdbRating")
            if(rating !in 0.05..10.0)continue
            val caption=year+" · ★ "+String.format(java.util.Locale.US,"%.1f",rating)
            val art=item.clean("background").takeIf{backdrop.matches(it) && it!=item.clean("poster")}
                ?: if(imdb.matches(id))"https://images.metahub.space/background/medium/$id/img" else continue
            val key=if(tmdb>0)"tmdb:$tmdb" else id
            val alias=name.lowercase(java.util.Locale.US)+"|"+day
            val payload=JSONObject(item.toString()).apply{
                for(key in listOf("videos","cast","trailers","links","behaviorHints"))remove(key)
            }.toString()
            if(payload.length>32000 || key in ids || id in ids || alias in aliases)continue
            ids+=key;ids+=id;aliases+=alias;dates+=day
            popularity+=item.optDouble("providerPopularity",0.0).takeIf{it.isFinite()}?:0.0
            result+=CinemaTitle(name,if(type=="movie")"New Movies" else "New Shows",caption,
                art,profile,payload,false,0f,"cinema:$type|$key")
        }
        // Each input is already a popularity/trending feed. For a busy month take
        // its most popular titles first, then display the selected set newest first.
        val earliest=(1..5).map{month(now,it)}.firstOrNull{floor->dates.count{it>=floor}>=12}?:first
        return result.indices.filter{dates[it]>=earliest}.sortedWith(
            compareByDescending<Int>{dates[it].take(7)}.thenByDescending{popularity[it]}
        ).take(24).sorted().map{result[it]}
    }
}
