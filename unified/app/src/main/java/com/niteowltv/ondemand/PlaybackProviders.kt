package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.UUID

class PlaybackProviders(private val e:Engine){
    companion object{val names=mapOf("plex" to "Plex","jellyfin" to "Jellyfin","youtube" to "Official YouTube")}
    private fun enc(s:String)=URLEncoder.encode(s,"UTF-8")
    private fun config(id:String):JSONObject{require(id in names);return JSONObject(e.db.read("playback-provider",id)?.second?:"{}")}
    fun active(id:String)=config(id).let{it.optBoolean("enabled")&&it.clean("key").isNotEmpty()}
    fun list()=JSONArray(names.keys.map{id->val c=config(id);obj("id" to id,"label" to names[id],"server" to c.clean("server"),"hasKey" to c.clean("key").isNotBlank(),"enabled" to active(id),"priority" to c.optInt("priority",50),"status" to when{c.clean("key").isBlank()->"Unconfigured";!active(id)->"Disabled";else->c.optString("status","Enabled")})})
    @Synchronized fun update(id:String,fields:JSONObject){
        val c=config(id)
        if(fields.optBoolean("disconnect")){e.db.write("playback-provider",id,"{}");return}
        val server=fields.clean("server").trimEnd('/')
        if(server.isNotEmpty()){val u=URI(server);require(u.scheme=="https"&&!u.host.isNullOrBlank()&&u.rawUserInfo==null&&u.rawQuery==null&&u.rawFragment==null){"Enter an HTTPS server address without credentials."}
            if(server!=c.clean("server")){require(fields.clean("key").isNotEmpty()){"Enter the token for this server."};c.put("server",server);c.remove("identity");c.remove("machine")}}
        if(fields.clean("key").isNotEmpty()){val token=fields.getString("key").trim();require(token.length in 1..8192&&token.none{it<' '||it=='"'||it=='\\'}){"Invalid credential."};require(id=="youtube"||c.clean("server").isNotEmpty()){"Enter your HTTPS server address."};c.put("key",token).put("enabled",true).put("status","Enabled");c.remove("identity");c.remove("machine")}
        if(fields.has("enabled"))c.put("enabled",fields.getBoolean("enabled"));if(fields.has("priority"))c.put("priority",fields.getInt("priority").coerceIn(1,100))
        e.db.write("playback-provider",id,c.toString())
    }
    private fun query(id:String,c:JSONObject,path:String):JSONObject{
        val url=if(id=="youtube")"https://www.googleapis.com/youtube/v3/"+path else c.getString("server")+path
        val key=c.getString("key")
        val headers=when(id){"jellyfin"->mapOf("Authorization" to "MediaBrowser Client=\"NITEOWL On Demand\", Device=\"Android\", DeviceId=\"niteowl-ondemand\", Version=\"1.1.2\", Token=\""+key+"\"");"plex"->mapOf("X-Plex-Token" to key,"X-Plex-Client-Identifier" to "niteowl-ondemand","X-Plex-Product" to "NITEOWL On Demand","X-Plex-Version" to "1.1.2");else->mapOf("X-Goog-Api-Key" to key)}
        return e.providers.response(id,url,headers).first as JSONObject
    }
    private fun connect(id:String,c:JSONObject):String=when(id){
        "jellyfin"->query(id,c,"/Users/Me").getString("Id")
        "plex"->query(id,c,"/").getJSONObject("MediaContainer").getString("machineIdentifier")
        else->{require(query(id,c,"channels?part=id&id=UCiWLfSweyRNmLpgEHekhoAg").getJSONArray("items").length()==1); "YouTube"}
    }
    fun test(id:String):String{
        val c=config(id);require(active(id)){"Add credentials and enable this provider first."}
        val status=try{c.put("identity",connect(id,c));"Connected"}catch(x:Exception){when((x as? ApiStatus)?.status){401,403->"Access denied · check credentials or permissions";429->"Rate limited";else->"Connection failed"}}
        synchronized(this){val current=config(id);if(current.clean("key")==c.clean("key")&&current.clean("server")==c.clean("server")){current.put("status",status);if(status=="Connected")current.put("identity",c.getString("identity")) else current.remove("identity");e.db.write("playback-provider",id,current.toString())}}
        return status
    }
    internal fun option(id:String,url:String,title:String,kind:String):JSONObject{
        val token=UUID.randomUUID().toString();e.sources[token]=Source(url,true,emptyMap(),emptyList(),id)
        return obj("token" to token,"instance" to id,"provider" to (names[id]?:"Publisher"),"name" to title,"kind" to kind,"description" to "Opens the provider with your own account","external" to true)
    }
    private fun refs(show:JSONObject):Set<String>{
        val r=mutableSetOf<String>();for(key in listOf("id","playId","imdbId")){val s=show.clean(key);if(s.matches(Regex("tt[0-9]+")))r.add("imdb://"+s);if(s.matches(Regex("(tmdb|tvdb):[0-9]+")))r.add(s.replace(":","://"))}
        for(id in listOf("tmdb","tvdb"))show.intOrNull(id)?.takeIf{it>0}?.let{r.add(id+"://"+it)};return r
    }
    private fun verifyParent(ids:Set<String>,show:JSONObject,remote:Set<String>,name:String,premiere:String):Boolean{
        if(ids.any{x->remote.any{it.substringBefore("://")==x.substringBefore("://")&&it!=x}})return false
        if(ids.any{it in remote})return true
        val day=show.clean("releaseDate").take(10);return ReleaseDates.valid(day)&&day==premiere.take(10)&&EpisodeIdentity.normalize(show.clean("name"))==EpisodeIdentity.normalize(name)
    }
    fun library(id:String,show:JSONObject,ep:JSONObject?):List<JSONObject>{
        if(!active(id))return emptyList();val c=config(id);val sid=c.clean("identity").ifBlank{connect(id,c)};val refs=refs(show);val film=show.clean("type")=="movie"
        val name=show.clean("name");if(name.isBlank())return emptyList()
        val rid: String
        if(id=="jellyfin"){
            val params="UserId="+enc(sid)+"&Recursive=true&IncludeItemTypes="+(if(film)"Movie" else "Series")+"&Fields=ProviderIds,OriginalTitle"
            val filter=if(refs.isEmpty())"SearchTerm="+enc(name) else "AnyProviderIdEquals="+enc(refs.joinToString(","){it.replace("://",".")})
            val items=arrayObjects(query(id,c,"/Items?"+params+"&"+filter).optJSONArray("Items"))
            val series=items.filter{v->val ids=v.optJSONObject("ProviderIds")?:JSONObject();verifyParent(refs,show,ids.keys().asSequence().map{it.lowercase()+"://"+ids.clean(it)}.toSet(),v.clean("Name"),v.clean("PremiereDate"))}.singleOrNull()?:return emptyList()
            val key=series.getString("Id");require(key.matches(Regex("[A-Fa-f0-9-]+")))
            if(film)rid=key else{
                val request=ep?:return emptyList();val page=query(id,c,"/Shows/"+key+"/Episodes?UserId="+enc(sid)+"&Fields=ProviderIds")
                val rows=arrayObjects(page.optJSONArray("Items"));val unique=request.optBoolean("uniqueDay")&&rows.size==page.optInt("TotalRecordCount",rows.size)
                val match=identity(request).select(rows.filter{it.clean("SeriesId")==key&&it.clean("Type")=="Episode"},{v->val ids=v.optJSONObject("ProviderIds");EpisodeIdentity(v.clean("Name"),v.clean("PremiereDate").take(10),v.intOrNull("ParentIndexNumber"),v.intOrNull("IndexNumber"),ids=setOfNotNull(ids?.clean("Tvdb")?.takeIf(String::isNotBlank)?.let{"tvdbEpisode:"+it},ids?.clean("Tmdb")?.takeIf(String::isNotBlank)?.let{"tmdbEpisode:"+it}))},unique)?:return emptyList();rid=match.getString("Id")
            }
            require(rid.matches(Regex("[A-Fa-f0-9-]+")));return listOf(option(id,c.getString("server")+"/web/index.html#!/details?id="+enc(rid),if(film)name else ep!!.clean("title"),"Library item"))
        }
        val search=query(id,c,"/hubs/search?type="+(if(film)"1" else "2")+"&query="+enc(name)+"&includeGuids=1").getJSONObject("MediaContainer")
        val hits=arrayObjects(search.optJSONArray("Hub")).flatMap{arrayObjects(it.optJSONArray("Metadata"))}.filter{it.clean("type")==(if(film)"movie" else "show")}
        val matched=hits.mapNotNull{hit->val rk=hit.clean("ratingKey");if(!rk.matches(Regex("[0-9]+")))return@mapNotNull null;val v=if(hit.has("Guid"))hit else arrayObjects(query(id,c,"/library/metadata/"+rk+"?includeGuids=1").getJSONObject("MediaContainer").optJSONArray("Metadata")).singleOrNull()?:return@mapNotNull null
            if(verifyParent(refs,show,arrayObjects(v.optJSONArray("Guid")).map{it.clean("id")}.toSet(),v.clean("title"),v.clean("originallyAvailableAt")))rk else null}.distinct().singleOrNull()?:return emptyList()
        if(film)rid=matched else{val request=ep?:return emptyList();val page=query(id,c,"/library/metadata/"+matched+"/allLeaves?includeGuids=1").getJSONObject("MediaContainer")
            val rows=arrayObjects(page.optJSONArray("Metadata")).filter{it.clean("grandparentRatingKey")==matched&&it.clean("type")=="episode"}
            val choice=identity(request).select(rows,{v->EpisodeIdentity(v.clean("title"),v.clean("originallyAvailableAt"),v.intOrNull("parentIndex"),v.intOrNull("index"))},request.optBoolean("uniqueDay")&&rows.size==page.optInt("totalSize",page.optInt("size",-1)))?:return emptyList();rid=choice.clean("ratingKey")}
        require(rid.matches(Regex("[0-9]+")));return listOf(option(id,c.getString("server")+"/web/index.html#!/server/"+enc(sid)+"/details?key="+enc("/library/metadata/"+rid),if(film)name else ep!!.clean("title"),"Library item"))
    }
    fun youtube(show:JSONObject,ep:JSONObject):JSONArray{
        require(active("youtube")){"Configure YouTube Data API access in Playback Providers."}
        require(show.intOrNull("originalNetwork")==39){"No verified official YouTube channel mapping for this network."}
        val date=identity(ep).date;require(date.isNotBlank()){"An original broadcast date is required."}
        val c=config("youtube");val channel="UCiWLfSweyRNmLpgEHekhoAg";val q=show.clean("name")+" "+date
        val result=JSONObject(e.cached("official-yt-"+c.getString("key").digest(),q){query("youtube",c,"search?type=video&part=snippet&channelId="+channel+"&maxResults=15&q="+enc(q)).toString()})
        val out=JSONArray();val normalized=EpisodeIdentity.normalize(show.clean("name"))
        for(v in arrayObjects(result.optJSONArray("items"))){val s=v.optJSONObject("snippet")?:continue;val video=v.optJSONObject("id")?.clean("videoId").orEmpty()
            if(s.clean("channelId")!=channel||!video.matches(Regex("[A-Za-z0-9_-]{11}")))continue
            val title=org.jsoup.parser.Parser.unescapeEntities(s.clean("title"),false);val norm=EpisodeIdentity.normalize(title);if(!(" "+norm+" ").contains(" "+normalized+" "))continue
            val kind=when{Regex("\\bhighlights?\\b").containsMatchIn(norm)->"Highlights";Regex("\\btrailer\\b").containsMatchIn(norm)->"Trailer";Regex("\\b(clip|segment)\\b").containsMatchIn(norm)->"Clip";norm.contains("full episode")->if(title.contains(date)&&ep.optBoolean("uniqueDay")&&!Regex("\\b(part|reunion|special)\\b").containsMatchIn(EpisodeIdentity.normalize(ep.clean("title"))))"Full episode" else continue;else->"Related official video"}
            out.put(option("youtube","https://www.youtube.com/watch?v="+video,title,kind))
        };return out
    }
}
