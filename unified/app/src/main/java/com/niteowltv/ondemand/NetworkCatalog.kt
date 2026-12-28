package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

class NetworkCatalog(private val e:Engine){
    val list=JSONArray(e.ctx.assets.open("networks.json").bufferedReader().use{it.readText()})
    private val byId=arrayObjects(list).associateBy{it.getString("id")}
    private fun network(id:String)=byId[id]?:error("Unknown television network.")
    fun page(a:JSONObject):JSONObject{
        val id=a.getString("id");val n=network(id);val page=a.optInt("page",1);require(page>=1)
        val mode=a.optString("mode","Popular");val source=a.optString("source","maze")
        if(mode=="First-run series")return firstRuns(n,page)
        if(source=="tmdb")return tmdb(n,page,mode)
        require(e.providers.enabled("maze")){"Enable TVmaze for network programming."}
        val sort=if(mode=="All TV Shows")3 else 1
        val filter=when(mode){"Currently airing"->"&Show%5BshowStatus_enum%5D=1";"Completed series"->"&Show%5BshowStatus_enum%5D=2";else->""}
        val path="https://www.tvmaze.com/shows?Show%5Bnetwork_id%5D="+n.getInt("maze")+"&Show%5Bsort%5D="+sort+filter+"&page="+page
        e.usedStale.set(false)
        val json=JSONObject(e.cached("tv-network-directory",path,a.optBoolean("force")){
            val doc=Jsoup.parse(e.getText(path),path);val rows=JSONArray()
            for(card in doc.select("[data-key] .card")){
                val link=card.selectFirst(".title a[href^=/shows/]")?:continue
                val show=link.attr("href").split('/').getOrNull(2)?.toIntOrNull()?:continue
                rows.put(obj("id" to ("maze:"+show),"owner" to "maze","type" to "series","networkId" to id,"name" to link.text(),"poster" to card.selectFirst("figure img")?.absUrl("src")))
            }
            obj("items" to rows,"more" to (doc.selectFirst("link[rel=next],li.next:not(.disabled) a")!=null),"next" to page+1).toString()
        })
        if(mode in listOf("Trending","Popular")&&e.usedStale.get()!=true){
            val today=Store.day();val key=id+"|"+page+"|"
            val items=arrayObjects(json.optJSONArray("items"))
            val ids=items.map{it.getString("id")};val current=JSONArray(ids)
            if(mode=="Trending"){
                val prior=(1..7).firstNotNullOfOrNull{offset->e.db.read("cache:network-ranks",key+ReleaseDates.shift(today,-offset))?.second}
                val old=if(prior==null)JSONArray() else JSONArray(prior)
                val positions=(0 until old.length()).associate{old.getString(it) to it}
                json.put("items",JSONArray(items.filterIndexed{index,it->(positions[it.getString("id")]?:-1)>index}))
                json.put("baseline",prior!=null)
            }
            if(ids.isNotEmpty())e.db.write("cache:network-ranks",key+today,current.toString())
        }
        if(mode=="Trending"&&e.usedStale.get()==true)json.put("items",JSONArray()).put("baseline",false)
        return json
    }
    private fun firstRuns(n:JSONObject,batch:Int):JSONObject {
        val directoryPage=(batch-1)/5+1
        val offset=((batch-1)%5)*5
        val directory=page(obj("id" to n.getString("id"),"page" to directoryPage,"mode" to "Popular"))
        val candidates=arrayObjects(directory.optJSONArray("items"))
        val slice=candidates.drop(offset).take(5)
        val rows=JSONArray()
        for(show in slice){
            val maze=show.getString("id").substringAfter(':')
            val seasons=runCatching{JSONArray(e.cached("season-boundaries",maze){e.providers.fetch("maze","shows/"+maze+"/seasons").toString()})}.getOrNull()?:continue
            val first=arrayObjects(seasons).firstOrNull{it.optInt("number")==1}
            if(first?.optJSONObject("network")?.optInt("id")==n.getInt("maze"))rows.put(show.put("episodeLabel","First season aired on "+n.getString("label")))
        }
        val more=offset+5<candidates.size||directory.optBoolean("more")
        return obj("items" to rows,"fingerprint" to slice.joinToString("|"){it.getString("id")},"more" to more,"next" to batch+1)
    }
    private fun tmdb(n:JSONObject,page:Int,mode:String):JSONObject{
        require(e.providers.enabled("tmdb")&&e.providers.enabled("maze"))
        // A country-matched network on an independently cross-identified series anchors the mapping.
        val net=e.cached("tmdb-network-map",n.getString("id")){
            val rows=this.page(obj("id" to n.getString("id"),"mode" to "Popular")).getJSONArray("items")
            val labels=listOf(n.getString("label"),n.getString("upstream")).map(::normalize)
            var matched:Int?=null
            for(sample in arrayObjects(rows).take(3)){
                val id=sample.getString("id").substringAfter(':')
                val show=JSONObject(e.cached("network-maze-show",id){e.providers.fetch("maze","shows/"+id).toString()})
                val imdb=Charts.clean(show.optJSONObject("externals")?.optString("imdb"));if(!imdb.matches(Regex("tt[0-9]+")))continue
                val found=e.providers.fetch("tmdb","find/"+imdb+"?external_source=imdb_id") as JSONObject
                val tv=found.optJSONArray("tv_results")?.optJSONObject(0)?.optInt("id")?:continue
                val series=e.providers.fetch("tmdb","tv/"+tv) as JSONObject
                val candidate=arrayObjects(series.optJSONArray("networks")).singleOrNull{it.optString("origin_country")=="US"&&normalize(it.optString("name")) in labels}
                if(candidate!=null){matched=candidate.getInt("id");break}
            }
            matched?.toString()?:error("TMDB network affiliation has not been verified.")
        }
        val status=when(mode){"Completed series"->"&with_status=3|4";"Currently airing"->"&with_status=0";else->""}
        val result=JSONObject(e.cached("tmdb-network-directory",net+"|"+page+"|"+mode){e.providers.fetch("tmdb","discover/tv?with_networks="+net+"&sort_by=popularity.desc"+status+"&page="+page).toString()})
        return obj("items" to JSONArray(arrayObjects(result.optJSONArray("results")).map{e.providers.tmdbRow(it,"series")}),"more" to (page<result.optInt("total_pages")&&page<500),"next" to page+1)
    }
    private fun normalize(s:String)=s.lowercase(java.util.Locale.US).replace(Regex("[^a-z0-9]"),"")
}
