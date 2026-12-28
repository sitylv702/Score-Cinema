package com.niteowltv.ondemand

import org.json.*
import org.jsoup.Jsoup
import okhttp3.Request
import java.util.concurrent.TimeUnit

class Feeds(private val e:Engine) {
    fun service(slug:String,type:String,page:Int=1,force:Boolean=false):JSONObject {
        require(page>=1 && type in listOf("movie","series"))
        val code=requireNotNull(e.codes[slug]){"Unknown streaming service."}
        if(slug=="discovery-plus" && type=="movie")return obj("items" to JSONArray(),"available" to false)
        val m=e.manifest("service");val c=arrayObjects(m.optJSONArray("catalogs")).firstOrNull{it.optString("id")==code && it.optString("type")==type}
            ?:return obj("items" to JSONArray(),"available" to false)
        val extras=arrayObjects(c.optJSONArray("extra")).map{it.optString("name")}
        if(page>1&&"skip" !in extras)return obj("items" to JSONArray(),"available" to true,"more" to false)
        val params=JSONObject();if(page>1)params.put("skip",page-1)
        val result=e.catalog("service",type,code,params,force)
        return result.put("available",true).put("more","skip" in extras && result.optInt("rawCount")>0).put("next",page+result.optInt("rawCount")).put("collection","US trending catalog")
    }
    fun mazeShow(j:JSONObject):JSONObject {
        val year=j.optString("premiered","");val image=j.optJSONObject("image")
        return obj("id" to ("maze:"+j.getInt("id")),"playId" to j.optJSONObject("externals")?.optString("imdb"),"maze" to j.getInt("id"),"tvdb" to j.optJSONObject("externals")?.intOrNull("thetvdb"),"originalNetwork" to j.optJSONObject("network")?.intOrNull("id"),"officialSite" to j.clean("officialSite"),"owner" to "maze","type" to "series","name" to j.optString("name"),
            "poster" to image?.optString("original",image.optString("medium")),"description" to Jsoup.parse(j.optString("summary","")).text(),"releaseDate" to year,"releaseInfo" to year.take(4),"language" to j.optString("language",""),"genres" to j.optJSONArray("genres"),"imdbRating" to j.optJSONObject("rating")?.opt("average"),"runtime" to j.opt("averageRuntime"))
    }
    fun mazeMeta(id:String):JSONObject {
        val n=id.removePrefix("maze:").toInt();val base="https://api.tvmaze.com/shows/"+n
        val data=JSONObject(e.cached("maze",base){e.getText(base+"?embed[]=cast&embed[]=episodeswithspecials")})
        val j=mazeShow(data);val em=data.optJSONObject("_embedded");val episodes=em?.optJSONArray("episodeswithspecials")?:JSONArray(e.cached("maze",base+"/episodes"){e.getText(base+"/episodes?specials=1")})
        val imdb=j.optString("playId").takeIf{it.startsWith("tt")}
        val videos=JSONArray()
        arrayObjects(episodes).forEach{ep->
            val season=ep.optInt("season",0);val number=ep.optInt("number",-1);val key=if(imdb!=null&&number>=0) imdb+":"+season+":"+number else "tvmaze:"+ep.getInt("id")
            videos.put(obj("mazeEpisode" to ep.getInt("id"),"id" to key,"season" to season,"episode" to number,"title" to ep.optString("name"),"released" to ep.optString("airdate"),"thumbnail" to ep.optJSONObject("image")?.optString("medium"),"episodeType" to ep.optString("type"),"overview" to Jsoup.parse(ep.optString("summary")).text()).apply { putOpt("runtime",ep.opt("runtime")) })
        }
        val cast=JSONArray(arrayObjects(em?.optJSONArray("cast")).mapNotNull{it.optJSONObject("person")?.let{p->obj("name" to p.optString("name"))}})
        return j.put("videos",videos).put("cast",cast)
    }
    fun airings(day:String):JSONArray {
        require(day.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        val url="https://api.tvmaze.com/schedule?country=US&date="+day
        return JSONArray(e.cached("airings",url){val ls=JSONArray()
            for(ep in arrayObjects(JSONArray(e.getText(url)))){
                val show=ep.optJSONObject("show")?:continue
                val s=mazeShow(show);val ss=ep.optInt("season",0);val nn=ep.optInt("number",-1)
                s.put("episodeDate",ep.clean("airdate"));s.put("episodeTitle",ep.clean("name"));s.put("episodeId","maze:"+ep.getInt("id"));s.put("episodeLabel","S"+ss+" · E"+nn+"  "+ep.optString("name"));s.put("episodeSeason",ss);s.put("episodeNumber",nn);s.put("releaseDate",ep.optString("airdate"));ls.put(s)
            };ls.toString()})
    }
    fun ranks(service:String,type:String,period:String,force:Boolean=false):JSONObject {
        val group="rank:"+service+":"+type
        val today=Store.day()
        e.usedStale.set(false)
        val candidate=if(service=="all")e.catalog("cinema",type,"top",JSONObject(),force) else service(service,type,1,force)
        val rows=candidate.optJSONArray("items")?:JSONArray()
        if(rows.length()>0 && e.usedStale.get()!=true)e.db.write(group,today,rows.toString())
        val week=period=="week";val keys=(0 until if(week)7 else 1).map{Store.day(java.util.Calendar.getInstance(Store.pacific).apply{add(java.util.Calendar.DAY_OF_MONTH,-it)}.timeInMillis)}.distinct()
        val scores=linkedMapOf<String,Double>();val records=linkedMapOf<String,JSONObject>();var days=0
        for(day in keys){
            val sample=e.db.read(group,day)?:continue;days++
            arrayObjects(JSONArray(sample.second)).forEachIndexed{i,o->
                val id=o.optString("id");scores[id]=(scores[id]?:0.0)+1.0/(i+1);if(!records.containsKey(id))records[id]=o
            }
        }
        e.db.keys(group).filter{it < Store.day(System.currentTimeMillis()-8*86400000L)}.forEach{e.db.del(group,it)}
        val result=JSONArray(scores.entries.sortedByDescending{it.value}.take(10).map{records[it.key]})
        return obj("items" to result,"label" to ("Score Cinema popularity · "+if(week)"last 7 days · "+days+" observed day"+(if(days==1)"" else "s") else "today · "+today),"available" to candidate.optBoolean("available",true))
    }
    fun netflix():JSONObject {
        val raw=e.cached("ranks-official","netflix-us-weekly-110"){
            val request=Request.Builder().url("https://www.netflix.com/tudum/top10/data/all-weeks-countries.tsv").header("User-Agent","NITEOWL-On-Demand/1.0").build()
            var week="";val groups=JSONObject()
            e.http.newBuilder().callTimeout(90,TimeUnit.SECONDS).build().newCall(request).execute().use{r->
                require(r.isSuccessful);r.body!!.charStream().buffered().use{reader->
                    val head=reader.readLine().trimStart('\uFEFF').split('\t');val region=head.indexOf("country_iso2");val date=head.indexOf("week");val cat=head.indexOf("category");val num=head.indexOf("weekly_rank");val name=head.indexOf("show_title");val season=head.indexOf("season_title")
                    require(listOf(region,date,cat,num,name).all{it>=0})
                    reader.forEachLine{line->val a=line.split('\t');if(a.getOrNull(region)=="US"&&a[date]>=week){
                        if(a[date]>week){week=a[date];groups.put("movie",JSONArray());groups.put("series",JSONArray())}
                        val type=if(a[cat]=="Films")"movie" else "series";val rank=a[num].toIntOrNull()
                        if(rank!=null&&rank in 1..10)groups.getJSONArray(type).put(rank-1,obj("name" to a[name],"edition" to Charts.clean(a.getOrNull(season)),"type" to type,"chartRank" to rank))
                    }}
                }
            };require(week.isNotBlank());for(type in listOf("movie","series")){
                val url="https://www.netflix.com/tudum/top10/united-states"+if(type=="series")"/tv" else ""
                runCatching{Charts.decorate(groups.getJSONArray(type),week,type,e.getText(url))}
            };groups.put("week",week).toString()
        };return JSONObject(raw)
    }
}
