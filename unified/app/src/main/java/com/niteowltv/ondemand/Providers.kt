package com.niteowltv.ondemand

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

fun enc(v:String)=URLEncoder.encode(v,"UTF-8").replace("+","%20")
class ApiStatus(val status:Int,val retryAfterMs:Long=0L):Exception("Provider returned HTTP "+status+"."){
    companion object {
        fun retryAfter(value:String?,now:Long=System.currentTimeMillis()):Long{
            val raw=value?.trim().orEmpty()
            raw.toLongOrNull()?.let{seconds->return seconds.coerceAtLeast(0).coerceAtMost(Long.MAX_VALUE/1000)*1000}
            return runCatching{(java.time.ZonedDateTime.parse(raw,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()-now).coerceAtLeast(0)}.getOrDefault(0)
        }
    }
}
class Providers(val e:Engine){
    val definitions=JSONArray(arrayObjects(JSONArray(e.ctx.assets.open("providers.json").bufferedReader().use{it.readText()})).filter { it.optString("id")!="mdb" || BuildConfig.PERSONAL_METADATA })
    private val cooldown=ConcurrentHashMap<String,Long>()
    private val client=e.http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    fun def(id:String)=arrayObjects(definitions).firstOrNull{it.optString("id")==id}?:error("Unknown provider.")
    fun cfg(id:String)=JSONObject(e.db.read("provider",id)?.second?:"{}")
    fun key(id:String)=cfg(id).optString("key")
    fun enabled(id:String):Boolean{
        val d=def(id)
        return when(id){
            "cinema"->e.enabled("cinema")
            "aiometa"->arrayObjects(e.list()).any{it.optBoolean("enabled")&&!it.optBoolean("system")&&(it.optString("label").contains("aiometadata",true)||e.db.read("addon-kind",it.optString("id"))?.second=="aiometa")}
            else->cfg(id).optBoolean("enabled",d.optBoolean("public") && id!="trakt") && (d.optBoolean("public")||key(id).isNotBlank()) && !d.optBoolean("restricted")
        }
    }
    fun list()=JSONArray(arrayObjects(definitions).map{d->
        val id=d.getString("id");val c=cfg(id)
        JSONObject(d.toString()).put("enabled",enabled(id)).put("hasKey",key(id).isNotEmpty()).put("priority",c.optInt("priority",d.getInt("priority"))).put("last",c.optLong("last")).put("status",when{
            id=="aiometa"&&!enabled(id)->"Unconfigured";!d.optBoolean("public")&&key(id).isEmpty()->"Unconfigured";!enabled(id)->"Disabled";c.optString("status") in listOf("Connected","Working")->"Connected";c.has("status")->"Connection Failed";else->"Enabled"})
    }.sortedBy{it.optInt("priority")})
    @Synchronized fun update(id:String,a:JSONObject){
        val d=def(id);require(!d.optBoolean("restricted")&&id!="aiometa")
        val c=cfg(id)
        if(a.has("key")){val v=a.getString("key").trim();require(v.length in 1..8192&&!d.optBoolean("public"));c.put("key",v);c.remove("last");c.remove("status");c.remove("bearer");c.put("enabled",true)}
        if(a.has("pin"))c.put("pin",a.getString("pin").take(256))
        if(a.has("enabled")){if(id=="cinema"&&e.enabled(id)!=a.getBoolean("enabled"))e.change(id,"toggle","");c.put("enabled",a.getBoolean("enabled"))}
        if(a.has("priority"))c.put("priority",a.getInt("priority").coerceIn(1,100))
        if(a.optBoolean("forget")){c.remove("key");c.remove("pin");c.remove("bearer");c.remove("last");c.remove("status");c.put("enabled",false)}
        e.db.write("provider",id,c.toString())
    }
    fun response(id:String,url:String,headers:Map<String,String> = emptyMap(),body:JSONObject?=null):Pair<Any,Map<String,String>>{
        require(url.startsWith("https://"));val now=System.currentTimeMillis();val until=cooldown[id]?:0L
        if(until>now){if(id=="trakt")throw ApiStatus(429,until-now);error("Provider rate limit reached. Try later.")}
        val req=Request.Builder().url(url).header("User-Agent","NITEOWL-On-Demand/1.1").header("Accept","application/json")
        headers.forEach{(k,v)->req.header(k,v)};if(body!=null)req.post(body.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(req.build()).execute().use{r->
            val retryAfter=if(id=="trakt")ApiStatus.retryAfter(r.header("Retry-After"))else 0L
            if(r.code==429){
                val delay=if(id=="trakt")maxOf(60_000L,retryAfter)else 1000L*(r.header("Retry-After")?.toLongOrNull()?:60).coerceIn(1,86400)
                val at=System.currentTimeMillis();cooldown[id]=if(delay>Long.MAX_VALUE-at)Long.MAX_VALUE else at+delay
            }
            if(!r.isSuccessful)throw ApiStatus(r.code,retryAfter)
            val src=r.body?.source();require(src==null||!src.request(8_000_001)){"Response too large."}
            val raw=src?.readUtf8().orEmpty()
            return (if(raw.isBlank())JSONObject() else JSONTokener(raw).nextValue()) to r.headers.names().associate{it.lowercase() to r.header(it).orEmpty()}
        }
    }
    fun fetch(id:String,path:String):Any{
        require(enabled(id)){"Enable and configure this provider in Settings."}
        val credential=key(id);val q=if(path.contains("?"))"&" else "?"
        return when(id){
            "maze"->response(id,"https://api.tvmaze.com/"+path).first
            "tmdb"->if(credential.matches(Regex("[a-fA-F0-9]{32}")))response(id,"https://api.themoviedb.org/3/"+path+q+"api_key="+enc(credential)).first else response(id,"https://api.themoviedb.org/3/"+path,mapOf("Authorization" to "Bearer "+credential)).first
            "mdb"->response(id,"https://api.mdblist.com/"+path+q+"apikey="+enc(credential)).first
            "omdb"->response(id,"https://www.omdbapi.com/?apikey="+enc(credential)+"&"+path).first
            "watchmode"->response(id,"https://api.watchmode.com/v1/"+path+q+"apiKey="+enc(credential)).first
            "justwatch"->response(id,"https://apis.justwatch.com/contentpartner/v2/content/"+path+q+"token="+enc(credential)).first
            "tvdb"->{val c=cfg(id);var token=c.optString("bearer");if(token.isEmpty()||c.optLong("tokenUntil")<System.currentTimeMillis()){val body=obj("apikey" to credential);if(c.optString("pin").isNotEmpty())body.put("pin",c.getString("pin"));token=(response(id,"https://api4.thetvdb.com/v4/login",body=body).first as JSONObject).getJSONObject("data").getString("token");c.put("bearer",token);c.put("tokenUntil",System.currentTimeMillis()+86400000);e.db.write("provider",id,c.toString())};response(id,"https://api4.thetvdb.com/v4/"+path,mapOf("Authorization" to "Bearer "+token)).first}
            else->error("This provider uses its own connection flow.")
        }
    }
    @Synchronized fun test(id:String):String{
        if(!enabled(id))return if(!def(id).optBoolean("public")&&key(id).isBlank())"Unconfigured" else "Enable this provider before testing."
        val c=cfg(id)
        val status=try{when(id){
            "cinema"->e.manifest(id,true).getString("id")
            "aiometa"->{val matches=arrayObjects(e.list()).filter{!it.optBoolean("system")&&it.optBoolean("enabled")}.mapNotNull{runCatching{e.manifest(it.getString("id"),true)}.getOrNull()};require(matches.any{it.optString("name").contains("aiometadata",true)||it.optString("id").contains("aiometadata",true)})}
            "mdb"->require((fetch(id,"user") as JSONObject).optInt("user_id")>0)
            "maze"->(fetch(id,"shows/1") as JSONObject).getInt("id")
            "tmdb"->(fetch(id,"configuration") as JSONObject).getJSONObject("images")
            "watchmode"->(fetch(id,"status/") as JSONObject).get("quota")
            "omdb"->require((fetch(id,"i=tt0133093") as JSONObject).optString("Response")=="True")
            "tvdb"->(fetch(id,"series/81189") as JSONObject).getJSONObject("data")
            "justwatch"->fetch(id,"countries")
            "trakt"->e.trakt.publicGet("/movies/trending?limit=1")
            else->error("Partner approval required.")
        };c.put("last",System.currentTimeMillis());"Connected"}catch(ex:Exception){if(ex is ApiStatus)"HTTP "+ex.status else "Connection unavailable"}
        c.put("status",status);e.db.write("provider",id,c.toString());return status
    }
    fun search(id:String,type:String,query:String,page:Int):JSONObject{
        require(page>=1&&query.isNotBlank()&&query.length<=400)
        val tv=type=="series";val q=enc(query);val rows=JSONArray();var more=false
        val cached=e.cached("lookup-"+id+"-"+key(id).digest(),type+"|"+query+"|"+page){
            fun row(ref:String?,name:String?,poster:String?,year:String?,imdb:String?=null,summary:String?=null,lang:String?=null){
                if(ref.isNullOrBlank()||name.isNullOrBlank())return
                val canonical=imdb?.takeIf{it.matches(Regex("tt[0-9]+"))}?:ref
                rows.put(obj("id" to canonical,"type" to type,"name" to name,"poster" to Charts.clean(poster),"releaseInfo" to Charts.clean(year).take(4),"description" to Charts.clean(summary),"language" to Charts.clean(lang),"owner" to id,"providerId" to ref,"playId" to imdb))
            }
            when(id){
                "maze"->if(tv&&page==1)for(hit in arrayObjects(fetch(id,"search/shows?q="+q) as JSONArray)){val j=hit.getJSONObject("show");row("maze:"+j.getInt("id"),j.optString("name"),j.optJSONObject("image")?.optString("original"),j.optString("premiered"),j.optJSONObject("externals")?.optString("imdb"),org.jsoup.Jsoup.parse(j.optString("summary")).text(),j.optString("language"))}
                "tmdb"->{val j=fetch(id,"search/"+(if(tv)"tv" else "movie")+"?query="+q+"&page="+page+"&include_adult=false") as JSONObject;more=page<j.optInt("total_pages")&&page<500;for(v in arrayObjects(j.optJSONArray("results")))rows.put(tmdbRow(v,type))}
                "omdb"->{val j=fetch(id,"s="+q+"&type="+(if(tv)"series" else "movie")+"&page="+page) as JSONObject;more=page*10<j.optInt("totalResults")&&page<100;for(v in arrayObjects(j.optJSONArray("Search")))row(v.optString("imdbID"),v.optString("Title"),v.optString("Poster"),v.optString("Year"),v.optString("imdbID"))}
                "mdb"->if(page==1){
                    val result=fetch("mdb","search/"+(if(tv)"show" else "movie")+"?query="+q) as JSONObject
                    for(v in arrayObjects(result.optJSONArray("search"))){
                        val ids=v.optJSONObject("ids")?:JSONObject()
                        val imdb=listOf(v.optString("imdb_id"),v.optString("imdb"),ids.optString("imdb")).find{it.matches(Regex("tt[0-9]+"))}
                        val tmdb=ids.optInt("tmdb",v.optInt("tmdbid",v.optInt("tmdb_id")))
                        val ref=imdb?:tmdb.takeIf{it>0}?.let{"tmdb:"+it}?:continue
                        row(ref,v.optString("title",v.optString("name")),v.optString("poster"),v.optString("year"),imdb)
                    }
                }
                "watchmode"->if(page==1){val j=fetch(id,"search/?search_field=name&search_value="+q) as JSONObject;for(v in arrayObjects(j.optJSONArray("title_results")))if((v.optString("type")=="movie")==!tv)row("watchmode:"+v.optInt("id"),v.optString("name"),null,v.optString("year"),v.optString("imdb_id"))}
                "tvdb"->{val j=fetch(id,"search?query="+q+"&type="+(if(tv)"series" else "movie")+"&limit=50&offset="+((page-1)*50)) as JSONObject;val hits=arrayObjects(j.optJSONArray("data"));more=hits.size==50;for(v in hits)row("tvdb:"+v.optString("tvdb_id"),v.optString("name"),v.optString("image_url"),v.optString("year"),arrayObjects(v.optJSONArray("remote_ids")).firstOrNull{it.optString("id").startsWith("tt")}?.optString("id"),v.optString("overview"))}
                "trakt"->{val arr=e.trakt.publicGet("/search/"+(if(tv)"show" else "movie")+"?query="+q+"&page="+page+"&limit=50") as JSONArray;more=arr.length()==50;for(v in arrayObjects(arr)){val item=v.optJSONObject(if(tv)"show" else "movie")?:continue;rows.put(e.trakt.toRow(item,tv))}}
            };obj("items" to rows,"more" to more).toString()
        };return JSONObject(cached)
    }
    fun tmdbRow(v:JSONObject,type:String):JSONObject{
        val tv=type=="series"
        fun art(key:String,size:String)=v.optString(key).takeIf{it.startsWith("/")}?.let{"https://image.tmdb.org/t/p/"+size+it}
        return obj("id" to ("tmdb:"+v.getInt("id")),"type" to type,"owner" to "tmdb","name" to v.optString(if(tv)"name" else "title"),"poster" to art("poster_path","w500"),"background" to art("backdrop_path","w1280"),"description" to v.optString("overview"),"releaseInfo" to v.optString(if(tv)"first_air_date" else "release_date").take(4),"releaseDate" to v.optString(if(tv)"first_air_date" else "release_date"),"language" to v.optString("original_language"),"tmdb" to v.getInt("id"),"providerPopularity" to v.optDouble("popularity").takeIf{it.isFinite()})
    }
    private fun watchRow(j:JSONObject,type:String):JSONObject {
        val imdb=Charts.clean(j.optString("imdb_id"));val id=j.getInt("id")
        return obj("id" to imdb.ifEmpty{"watchmode:"+id},"providerId" to ("watchmode:"+id),"playId" to imdb,"type" to type,"owner" to "watchmode","tmdb" to j.optInt("tmdb_id").takeIf{it>0},"name" to j.optString("title"),"releaseInfo" to Charts.clean(j.optString("year")),"poster" to imdb.takeIf{it.startsWith("tt")}?.let{"https://images.metahub.space/poster/medium/"+it+"/img"})
    }
    fun watchBrowse(a:JSONObject):JSONObject{
        val type=a.getString("type");val tv=type=="series";val page=a.optInt("page",1);val mode=a.optString("mode");val rows=JSONArray()
        val raw=e.cached("watch-browse-"+key("watchmode").digest(),a.toString()){
            val j=if(mode=="Leaving soon"){
                fetch("watchmode","title-leaving-dates/?regions=US&limit=10"+if(page>1)"&page="+page else "") as JSONObject
            }else{
                var path="list-titles/?regions=US&types="+(if(tv)"tv_series,tv_miniseries" else "movie,tv_movie")+"&page="+page+"&limit=50&sort_by=popularity_desc"
                if(a.has("watchSource"))path+="&source_types=sub&source_ids="+a.getInt("watchSource")
                if(mode=="Award winners"){
                    val awards=JSONArray(e.cached("watch-awards","directory"){fetch("watchmode","awards/").toString()})
                    val ids=arrayObjects(awards).map{it.getInt("id")};if(ids.isEmpty())error("No awards directory returned.")
                    path+="&award_result=winner&award_ids="+ids.joinToString(",")
                }
                fetch("watchmode",path) as JSONObject
            }
            for(v in arrayObjects(j.optJSONArray(if(mode=="Leaving soon")"leaving_dates" else "titles"))){
                if(mode=="Leaving soon"&&((v.optString("title_type") in listOf("movie","tv_movie"))==tv||v.optString("region")!="US"))continue
                val row=watchRow(v,type)
                if(mode=="Leaving soon"&&!ReleaseDates.valid(v.optString("leaving_date")))continue
                if(mode=="Leaving soon")row.put("episodeLabel","Leaves "+v.optString("leaving_date")+v.optInt("season").takeIf{it>0}?.let{" · Season "+it}.orEmpty())
                rows.put(row)
            }
            obj("items" to rows,"more" to (page<j.optInt("total_pages")),"access" to j.opt("access")).toString()
        };return JSONObject(raw)
    }
    fun tmdbBrowse(a:JSONObject):JSONObject{
        if(a.optString("mode")=="Factual")return FactualTmdb(e).page(a)
        if(a.optString("mode") in listOf("Leaving soon","Award winners")||a.has("watchSource"))return watchBrowse(a)
        val tv=a.optString("type")=="series";val type=if(tv)"tv" else "movie";val page=a.optInt("page",1);val mode=a.optString("mode")
        val date=if(tv)"first_air_date" else "primary_release_date";val day=Store.day()
        val options=when(mode){
            "Trending"->"trending/"+type+"/week?"
            "Most anticipated"->"discover/"+type+"?"+date+".gte="+Store.day(System.currentTimeMillis()+86400000)+"&sort_by=popularity.desc"
            "Release year"->"discover/"+type+"?"+(if(tv)"first_air_date_year" else "primary_release_year")+"="+a.getInt("year")
            "A–Z"->"discover/"+type+"?sort_by="+(if(tv)"name.asc" else "title.asc")
            "Genres"->{val genres=mapOf("Action" to 28,"Adventure" to 12,"Animation" to 16,"Comedy" to 35,"Crime" to 80,"Documentary" to 99,"Drama" to 18,"Family" to 10751,"Fantasy" to 14,"Horror" to 27,"Music" to 10402,"Mystery" to 9648,"Romance" to 10749,"Science Fiction" to 878,"Thriller" to 53)
                val genre=when {tv&&a.optString("genre") in listOf("Action","Adventure")->10759;tv&&a.optString("genre") in listOf("Fantasy","Science Fiction")->10765;else->genres[a.optString("genre")]?:error("Unknown genre")}
                "discover/"+type+"?with_genres="+genre}
            "Coming soon"->"discover/"+type+"?"+date+".gte="+Store.day(System.currentTimeMillis()+86400000)+"&sort_by="+date+".asc"
            "Top rated"->"discover/"+type+"?vote_count.gte=100&sort_by=vote_average.desc"
            "Hidden gems"->"discover/"+type+"?vote_count.gte=20&vote_count.lte=500&vote_average.gte=7&"+date+".lte="+day+"&sort_by=vote_average.desc"
            "Decade"->{val year=a.getInt("year");require(year in 1880..2100);"discover/"+type+"?"+date+".gte="+year+"-01-01&"+date+".lte="+(year+9)+"-12-31"}
            "Person"->{require(!tv);val person=a.getInt("person");"discover/movie?with_people="+person}
            else->"discover/"+type+"?sort_by=popularity.desc"+when(mode){"Documentaries"->"&with_genres=99";"Reality TV"->"&with_genres=10764";else->""}
        }
        val params=StringBuilder(options);if(a.optBoolean("english")&&mode!="Trending")params.append("&with_original_language=en")
        if(a.has("provider")){require(mode !in listOf("Most anticipated","Trending","Person"));params.append("&watch_region=US&with_watch_monetization_types=flatrate&with_watch_providers=").append(a.getInt("provider"))}
        val j=fetch("tmdb",params.toString()+"&page="+page+"&include_adult=false") as JSONObject
        return obj("items" to JSONArray(arrayObjects(j.optJSONArray("results")).map{tmdbRow(it,if(tv)"series" else "movie")}),"more" to (page<j.optInt("total_pages")&&page<500))
    }
    fun enrich(type:String,ref:String):JSONObject{
        val tv=type=="series";val out=JSONObject();var imdb=ref.takeIf{it.matches(Regex("tt[0-9]+"))}
        if(enabled("tmdb"))runCatching{
            val t=if(tv)"tv" else "movie";val id=if(ref.startsWith("tmdb:"))ref.substringAfter(':').toInt() else (fetch("tmdb","find/"+imdb+"?external_source=imdb_id") as JSONObject).optJSONArray(t+"_results")?.optJSONObject(0)?.getInt("id")?:return@runCatching
            val j=fetch("tmdb",t+"/"+id+"?append_to_response=external_ids,credits,videos,watch/providers") as JSONObject;val row=tmdbRow(j,type);for(k in row.keys())out.put(k,row.get(k))
            imdb=Charts.clean(j.optJSONObject("external_ids")?.optString("imdb_id")).takeIf{it.startsWith("tt")}?:imdb
            if(j.clean("homepage").startsWith("https://"))out.put("officialSite",j.getString("homepage"))
            if(tv&&arrayObjects(j.optJSONArray("networks")).any{it.clean("name")=="ESPN"&&it.clean("origin_country")=="US"})out.put("originalNetwork",39)
            j.optJSONObject("external_ids")?.intOrNull("tvdb_id")?.let{out.put("tvdb",it)}
            out.put("cast",JSONArray(arrayObjects(j.optJSONObject("credits")?.optJSONArray("cast")).map{obj("name" to it.optString("name"),"personId" to it.optInt("id"))}));out.put("director",JSONArray(arrayObjects(j.optJSONObject("credits")?.optJSONArray("crew")).filter{it.optString("job")=="Director"}.map{it.optString("name")}))
            out.put("genres",JSONArray(arrayObjects(j.optJSONArray("genres")).map{it.optString("name")}));out.put("imdbRating",j.optDouble("vote_average").takeIf{it.isFinite()});out.putOpt("runtime",j.opt("runtime")?:j.optJSONArray("episode_run_time")?.opt(0));if(j.optInt("vote_count")>0)out.putOpt("tmdbScore",j.opt("vote_average"));out.put("ratingLabel","TMDB");out.put("trailers",j.optJSONObject("videos")?.optJSONArray("results"));out.put("offers",j.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject("US"))
        }
        if(enabled("watchmode")&&(imdb!=null||ref.startsWith("watchmode:")))runCatching{
            val remote=imdb?:ref.substringAfter(':');val prefix="title/"+enc(remote)+"/"
            fun json(path:String)=JSONTokener(e.cached("watch-detail-"+key("watchmode").digest(),prefix+path){fetch("watchmode",prefix+path).toString()}).nextValue()
            val v=json("details/") as JSONObject
            imdb=Charts.clean(v.optString("imdb_id")).takeIf{it.startsWith("tt")}?:imdb
            val core=watchRow(v,type);for(k in core.keys())if(out.isNull(k)||Charts.clean(out.optString(k)).isBlank())out.put(k,core.get(k))
            for((src,dst) in mapOf("posterLarge" to "poster","backdrop" to "background","plot_overview" to "description","genre_names" to "genres","runtime_minutes" to "runtime","release_date" to "releaseDate"))if(!v.isNull(src)&&(out.isNull(dst)||dst=="poster"))out.put(dst,v.get(src))
            out.put("watchOffers",json("sources/?regions=US"))
            if(tv && imdb!=null){val episodes=json("episodes/") as JSONArray;out.put("videos",JSONArray(arrayObjects(episodes).filter{it.has("season_number")&&it.has("episode_number")}.map{ep->val sn=ep.optInt("season_number");val num=ep.optInt("episode_number");obj("coordinateDerived" to true,"id" to (imdb+":"+sn+":"+num),"season" to sn,"episode" to num,"title" to ep.optString("name"),"released" to ep.optString("release_date"),"overview" to ep.optString("overview"),"thumbnail" to ep.optString("thumbnail_url")).apply { putOpt("runtime",ep.opt("runtime_minutes")?:ep.opt("runtime")) }}))}
        }
        if(tv&&imdb!=null&&enabled("maze")&&(out.isNull("cast")||out.isNull("videos")))runCatching{
            val id=JSONObject(e.cached("maze-crosswalk",imdb!!){fetch("maze","lookup/shows?imdb="+imdb).toString()}).getInt("id")
            val other=e.feeds.mazeMeta("maze:"+id)
            for(k in listOf("cast","videos","poster","description","genres","language","originalNetwork","officialSite","maze","tvdb"))if(out.isNull(k)||Charts.clean(out.optString(k)).isBlank())out.put(k,other.opt(k))
        }
        if(imdb!=null&&BuildConfig.PERSONAL_METADATA&&enabled("mdb"))runCatching{
            val path="imdb/"+(if(tv)"show" else "movie")+"/"+imdb+"/"
            val m=JSONObject(e.cached("mdb-enrich-"+key("mdb").digest(),path){fetch("mdb",path).toString()})
            val ids=m.optJSONObject("ids")?:JSONObject(); if(m.optString("imdb_id")==imdb||ids.optString("imdb")==imdb){
                for(field in listOf("tmdb","tvdb"))if(!ids.isNull(field))out.put(field,ids.get(field))
                for((from,to) in mapOf("poster" to "poster","backdrop" to "background","description" to "description"))if(out.isNull(to)&&!m.isNull(from))out.put(to,m.get(from))
                out.putOpt("mdbRatings",m.optJSONArray("ratings"))
                val rating=arrayObjects(m.optJSONArray("ratings")).find{it.optString("source")=="imdb"}
                if(rating!=null&&!rating.isNull("value")&&out.isNull("imdbRating")){out.put("imdbRating",rating.get("value"));out.put("ratingLabel","IMDb via MDBList")}
            }
        }
        if(imdb!=null&&enabled("omdb"))runCatching{val j=fetch("omdb","i="+imdb+"&plot=full") as JSONObject;if(j.optString("Response")=="True"){
                if(j.optString("imdbID")==imdb){
                    out.putOpt("omdbRatings",j.optJSONArray("Ratings"))
                    out.putOpt("omdbImdb",j.opt("imdbRating"))
                    out.putOpt("omdbMeta",j.opt("Metascore"))
                }
                mapOf("Poster" to "poster","Plot" to "description","imdbRating" to "imdbRating","Runtime" to "runtime","Rated" to "ageRating","Language" to "language","Awards" to "awards").forEach{(src,dst)->val v=Charts.clean(j.optString(src));if(v.isNotBlank()&&out.optString(dst).isBlank())out.put(dst,v)}}}
        if(imdb!=null&&enabled("justwatch"))runCatching{val r=fetch("justwatch","offers/object_type/"+(if(tv)"show" else "movie")+"/id_type/imdb/id/"+imdb+"/locale/en_US") as JSONObject;out.put("justwatchPath",r.optString("full_path"));out.put("justwatchOffers",r.optJSONArray("offers"))}
        if(imdb!=null)out.put("playId",imdb)
        return out
    }
}
