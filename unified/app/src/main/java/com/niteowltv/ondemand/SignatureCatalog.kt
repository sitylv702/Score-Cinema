package com.niteowltv.ondemand

import com.niteowltv.player.CinemaSource
import com.niteowltv.player.CinemaTitle
import com.niteowltv.player.NiteOwlApplication
import org.json.JSONArray
import org.json.JSONObject

/** Home history uses only the active profile and local artwork metadata. */
class SignatureApplication:NiteOwlApplication(),CinemaSource,com.niteowltv.player.EliteFeatureSource,com.niteowltv.player.LinkHost,com.niteowltv.player.ProgressiveReleases {
    override val link:com.niteowltv.player.LinkClient by lazy {LinkPlatform(this)}
    override fun featuredTitles(profile:String):List<CinemaTitle>{
        if(homeViewer()!=profile)return emptyList()
        return EliteFeatureCache(store,profile).read()
    }
    override fun collectReleases(profile:String,type:String,emit:(List<CinemaTitle>)->Unit){
        if(homeViewer()!=profile)return
        EliteReleaseCatalog.collect(store,profile,type,{Engine.get(this)}){page->
            if(!Thread.currentThread().isInterrupted && homeViewer()==profile)emit(page)
        }
    }
    override fun releases(profile:String,type:String):List<CinemaTitle>{
        if(homeViewer()!=profile)return emptyList()
        val engine=Engine.get(this)
        val result=EliteReleaseCatalog.read(engine,profile,type)
        return if(homeViewer()==profile)result else emptyList()
    }
    private val imdbKey=Regex("tt[0-9]+")
    val store by lazy { Store(this) }
    override fun homeViewer():String?{
        if(store.read("settings","pin")!=null)return null
        val state=store.read("profile-control","registry")?.second?.let{JSONObject(it)}?:return "local"
        if(!state.optBoolean("remember",true))return null
        return state.optString("active").takeIf{it.isNotBlank() && store.profiles.contains(it) && store.profiles.active()==it}
    }
    override fun homeTitles():List<CinemaTitle>{
        val db=store
        if(db.read("settings","pin")!=null)return emptyList()
        val registry=db.read("profile-control","registry")?.second?.let{JSONObject(it)}?:return emptyList()
        if(!registry.optBoolean("remember",true))return emptyList()
        val active=registry.getString("active")
        if(!db.profiles.contains(active) || active!=db.profiles.active())return emptyList()
        return db.asProfile(active){
            fun read(key:String)=db.read("ui",key)?.second
            val index=JSONArray(read("progressIndex")?:"[]")

            // The player prepends entries in most-recent order. Skip older episodes of
            // a title already read, including hidden and finished records, just as library.js does.
            val visited=hashSetOf<String>()
            val history=ArrayList<JSONObject>()
            for(batch in (0 until index.length()).asSequence().map{index.optString(it)}.chunked(32)){
                val keys=batch.filterNot{it.startsWith("series|") && "series|"+it.substringAfter('|').substringBefore('|') in visited}
                val page=db.page("ui",keys.map{"progress:"+it})
                for(key in keys){
                    val series=if(key.startsWith("series|"))"series|"+key.substringAfter('|').substringBefore('|') else ""
                    if(series.isNotEmpty() && series in visited)continue
                    val item=runCatching{page["progress:"+key]?.let{JSONObject(it)}}.getOrNull()?:continue
                    if(series=="series|"+item.optString("id"))visited.add(series)
                    history.add(item)
                }
            }
            val favorites=arrayObjects(JSONArray(read("favorites")?:"[]")).take(32)
            fun id(o:JSONObject)=o.optString("type")+"|"+o.optString("id")
            run {
                // Read only the active viewer's matching artwork. Never write to playback records.
                val savedArt=favorites.associateBy(::id)
                fun target(record:JSONObject):JSONObject?{
                    if(record.optBoolean("hidden"))return null
                    val o=if(record.optBoolean("finished"))record.optJSONObject("nextItem")?:return null else record
                    if(o.clean("background").startsWith("https://") && o.clean("background")!=o.clean("poster") &&
                        o.clean("name").isNotEmpty() && o.clean("releaseInfo").isNotEmpty())return null
                    return o.takeIf{it.clean("id").isNotBlank() && it.clean("type") in setOf("movie","series")}
                }
                // Limit the lifetime of decrypted artwork metadata to one short batch.
                for(group in history.asSequence().mapNotNull{r->target(r)?.let{r to it}}.chunked(8)){
                    val indexes=group.associate{(_,t)->t to (id(t)+"|"+t.clean("owner")).digest()}
                    val titles=db.page("cache:title-index",indexes.values)
                    val urls=group.mapNotNull{(_,t)->
                        val imdb=sequenceOf("id","playId","imdbId","imdb_id","episodeId").map{t.clean(it).substringBefore(':')}
                            .firstOrNull{imdbKey.matches(it)}?:return@mapNotNull null
                        val url=com.nuvio.app.features.addons.buildAddonResourceUrl("https://v3-cinemeta.strem.io/manifest.json","meta",t.clean("type"),imdb)
                        t to (imdb to url.digest())
                    }.toMap()
                    val cachedPages=db.page("cache:cinema",urls.values.map{it.second})
                    for((record,target) in group){
                        val indexed=runCatching{
                            titles[indexes[target]]?.let{JSONObject(it)}?.takeIf{id(it)==id(target)}
                        }.getOrNull()
                        val cached=runCatching{
                            urls[target]?.let{(imdb,k)->cachedPages[k]?.takeIf{it.length<=700000}
                                ?.let{JSONObject(it).optJSONObject("meta")}?.takeIf{it.clean("id")==imdb && it.clean("type")==target.clean("type")}}
                        }.getOrNull()
                        for(meta in listOfNotNull(cached,indexed,savedArt[id(target)],record.takeIf{id(it)==id(target)})){
                            if(target.clean("name").isBlank())target.putOpt("name",meta.opt("name"))
                            if(target.clean("releaseInfo").isBlank())target.putOpt("releaseInfo",meta.opt("releaseInfo")?:meta.opt("year"))
                            if(target.clean("poster").isBlank())target.putOpt("poster",meta.opt("poster"))
                            for(field in listOf("background","backdrop","banner","landscapePoster","imdb_id","backdrop_path","imdbId")){
                                if(field=="background" && target.clean(field).startsWith("https://") &&
                                    target.clean(field)!=meta.clean(field) && target.clean("backdrop").isBlank())
                                    target.putOpt("backdrop",meta.opt(field))
                                if(target.clean(field).isEmpty() || target.clean(field)==target.clean("poster"))
                                    target.putOpt(field,meta.opt(field))
                            }
                            val episode=target.clean("episodeId")
                            if(episode.isNotBlank() && target.clean("episodeThumbnail").isBlank()){
                                val still=arrayObjects(meta.optJSONArray("videos")).firstOrNull{it.clean("id")==episode}
                                target.putOpt("episodeThumbnail",still?.opt("thumbnail"))
                            }
                        }
                    }
                }
                com.niteowltv.player.ContinueProjection.read(active,history)
            }
        }
    }
}
