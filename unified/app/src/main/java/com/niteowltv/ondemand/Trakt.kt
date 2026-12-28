package com.niteowltv.ondemand

import org.json.*
import java.util.UUID
import java.util.concurrent.Executors
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.CancellationException

/** Tokens, account-scoped mutations and imported records remain in the encrypted store. */
class Trakt(private val e:Engine,private val profile:String){
    fun close(){synchronized(calendarLock){calendarGeneration++;calendarClosed=true};io.shutdownNow()}
    private val auth="https://auth.trakt.tv"
    private val api="https://api.trakt.tv"
    private val io=Executors.newSingleThreadExecutor()
    private val tokenLock=Any()
    private val calendarLock=Any()
    private val calendarIdentityLock=Any()
    private var calendarGeneration=0L
    private var calendarClosed=false
    private var calendarDisconnecting=false
    private var calendarIdentityRetry=0L
    private var calendarIdentityAttempts=0
    private var calendarIdentityMessage=""
    private val personalCalendar by lazy { TraktCalendar(e,::calendarSession,
        {s,path->apiCall(path,calendar=s)},
        {s,write->synchronized(calendarLock){requireCalendarSession(s);write()}},
        {show->toRow(show,true)}) }
    private var device:JSONObject?=null
    private var nextPoll=0L
    private fun conf()=JSONObject(e.db.read("trakt","session")?.second?:"{}")
    private fun save(c:JSONObject)=e.db.write("trakt","session",c.toString())
    private fun calendarSession():TraktCalendarSession=synchronized(calendarLock){
        val c=conf();val account=c.optString("account")
        val connected=!calendarClosed&&!calendarDisconnecting&&e.db.profiles.contains(profile)&&c.has("access_token")
        TraktCalendarSession(calendarGeneration,if(connected)account else "",if(connected)c.optString("username")else "",connected)
    }
    private fun requireCalendarSession(s:TraktCalendarSession,checkThread:Boolean=true){
        if((checkThread&&Thread.currentThread().isInterrupted)||!s.connected||calendarSession()!=s)
            throw CancellationException("Trakt account changed or calendar request canceled.")
    }
    fun calendarRead(a:JSONObject):JSONObject=e.db.asProfile(profile){
        val result=personalCalendar.read(a)
        synchronized(calendarLock){
            if(result.optBoolean("connected")&&result.optString("account").isBlank()&&calendarIdentityRetry>System.currentTimeMillis())
                result.put("retryAt",calendarIdentityRetry).put("message",calendarIdentityMessage)
        }
        result
    }
    fun calendarRefresh(a:JSONObject):JSONObject=e.db.asProfile(profile){
        val before=calendarRead(a)
        if(before.optBoolean("connected")&&before.optString("account").isBlank()){
            if(before.optLong("retryAt")>System.currentTimeMillis())return@asProfile before
            if(e.playing)return@asProfile before.put("message","Calendar refresh paused during playback.")
            // Device pairing can finish token storage before /users/settings finishes.
            // Recover that identity here without putting local reads behind network work.
            synchronized(calendarIdentityLock){
                val s=calendarSession()
                if(s.connected&&s.account.isBlank()){
                    if(calendarRead(a).optLong("retryAt")>System.currentTimeMillis())return@asProfile calendarRead(a)
                    try{
                        val user=(apiCall("/users/settings",calendar=s).first as JSONObject).getJSONObject("user")
                        val ids=user.getJSONObject("ids")
                        val account=ids.optString("uuid").takeIf{it.isNotBlank()&&it!="null"}
                            ?:ids.optString("slug").takeIf{it.isNotBlank()&&it!="null"}?:error("Trakt account identity is unavailable.")
                        synchronized(calendarLock){
                            requireCalendarSession(s)
                            val c=conf();c.put("account",account).put("username",user.optString("username"));save(c)
                            calendarIdentityRetry=0;calendarIdentityAttempts=0;calendarIdentityMessage=""
                        }
                    }catch(ex:Exception){
                        if(ex is CancellationException||ex is InterruptedException||Thread.currentThread().isInterrupted)throw ex
                        synchronized(calendarLock){if(calendarSession()==s){
                            calendarIdentityAttempts=(calendarIdentityAttempts+1).coerceAtMost(6)
                            val delay=traktCalendarRetry(ex,calendarIdentityAttempts);val now=System.currentTimeMillis()
                            calendarIdentityRetry=if(delay>Long.MAX_VALUE-now)Long.MAX_VALUE else now+delay
                            calendarIdentityMessage=when((ex as? ApiStatus)?.status){
                                401->"Reconnect Trakt to refresh your account details."
                                403->"Trakt has not granted access. Check your account or app permissions."
                                429->"Trakt asked us to wait before refreshing again."
                                else->"Trakt account details are temporarily unavailable. Try again later."
                            }
                        }}
                        return@asProfile calendarRead(a)
                    }
                }
            }
        }
        personalCalendar.refresh(a)
    }
    fun publicGet(path:String)=e.providers.response("trakt",api+path,mapOf("trakt-api-key" to BuildConfig.TRAKT_CLIENT_ID,"trakt-api-version" to "2")).first
    fun calendarGet(path:String):Any {
        require(path.startsWith("/calendars/all/"))
        return if(status().optBoolean("connected"))apiCall(path).first else publicGet(path)
    }
    fun status():JSONObject{val c=conf();return obj("mode" to BuildConfig.TRAKT_MODE,"connected" to c.has("access_token"),"account" to c.optString("username"),"last" to c.optLong("lastSync"),"pending" to e.db.keys("outbox:"+c.optString("account")).size)}
    @Synchronized fun start():JSONObject{
        val j=e.providers.response("trakt-auth",auth+"/oauth/device/code",body=obj("client_id" to BuildConfig.TRAKT_CLIENT_ID)).first as JSONObject
        val link=j.getString("verification_url")
        require(android.net.Uri.parse(link).host in listOf("trakt.tv","auth.trakt.tv","app.trakt.tv")&&link.startsWith("https://"))
        j.put("expires",System.currentTimeMillis()+j.getLong("expires_in")*1000)
        nextPoll=System.currentTimeMillis()+j.optLong("interval",6)*1000;device=j
        return obj("code" to j.getString("user_code"),"url" to link,"expires" to j.getLong("expires"),"interval" to j.optInt("interval",6),"qr" to Pairing.qr(link))
    }
    @Synchronized fun cancel(){device=null}
    @Synchronized fun poll():JSONObject{
        val d=device?:error("Start a new device authorization.")
        if(System.currentTimeMillis()>=d.getLong("expires")){device=null;error("Device code expired.")}
        fun pending()=obj("pending" to true,"interval" to d.optInt("interval",6))
        if(System.currentTimeMillis()<nextPoll)return pending()
        nextPoll=System.currentTimeMillis()+d.optLong("interval",6)*1000
        val token=try{e.providers.response("trakt-auth",auth+"/oauth/device/token",body=obj("client_id" to BuildConfig.TRAKT_CLIENT_ID,"code" to d.getString("device_code"))).first as JSONObject}catch(ex:ApiStatus){if(ex.status==400)return pending();if(ex.status==429){d.put("interval",maxOf(60,d.optInt("interval",6)+5));nextPoll=System.currentTimeMillis()+d.getLong("interval")*1000;return pending()};device=null;throw ex}
        device=null
        synchronized(tokenLock){synchronized(calendarLock){calendarGeneration++;calendarIdentityRetry=0;calendarIdentityAttempts=0;token.put("expires",System.currentTimeMillis()+token.getLong("expires_in")*1000);save(token)}}
        identify();return status()
    }
    private fun apiCall(path:String,body:JSONObject?=null,calendar:TraktCalendarSession?=null):Pair<Any,Map<String,String>>{
        val token=synchronized(tokenLock){calendar?.let{requireCalendarSession(it)};val c=conf();require(c.has("access_token")){"Connect your Trakt account."}
            if(c.optLong("expires")<System.currentTimeMillis()+60000){
                val r=e.providers.response("trakt-auth",auth+"/oauth/token",body=obj("client_id" to BuildConfig.TRAKT_CLIENT_ID,"grant_type" to "refresh_token","refresh_token" to c.getString("refresh_token"))).first as JSONObject
                for(k in listOf("access_token","refresh_token"))c.put(k,r.getString(k));c.put("expires",System.currentTimeMillis()+r.getLong("expires_in")*1000)
                if(calendar==null)save(c)else synchronized(calendarLock){requireCalendarSession(calendar,false);save(c)}
            };c.getString("access_token")}
        calendar?.let{requireCalendarSession(it)}
        val response=e.providers.response("trakt",api+path,mapOf("Authorization" to "Bearer "+token,"trakt-api-key" to BuildConfig.TRAKT_CLIENT_ID,"trakt-api-version" to "2"),body)
        calendar?.let{requireCalendarSession(it)}
        return response
    }
    private fun identify():String{
        val c=conf();if(c.optString("account").isNotBlank())return c.getString("account")
        val user=(apiCall("/users/settings").first as JSONObject).getJSONObject("user")
        val account=user.getJSONObject("ids").optString("uuid").takeIf{it.isNotBlank()&&it!="null"}?:user.getJSONObject("ids").getString("slug")
        c.put("username",user.optString("username"));c.put("account",account);save(c);return account
    }
    @Synchronized fun disconnect(){val c=conf();device=null
        synchronized(calendarLock){calendarGeneration++;calendarDisconnecting=true}
        try{if(c.has("access_token"))e.providers.response("trakt-auth",auth+"/oauth/revoke",body=obj("client_id" to BuildConfig.TRAKT_CLIENT_ID,"token" to c.getString("access_token")))}finally{synchronized(calendarLock){e.db.del("trakt","session");calendarDisconnecting=false}}
    }
    fun toRow(j:JSONObject,tv:Boolean):JSONObject{
        val ids=j.getJSONObject("ids");val imdb=Charts.clean(ids.optString("imdb"));return obj("id" to (imdb.ifEmpty{"trakt:"+ids.optInt("trakt")}),"playId" to imdb,"name" to j.optString("title"),"type" to if(tv)"series" else "movie","releaseInfo" to j.optString("year"),"owner" to "trakt","poster" to imdb.takeIf{it.startsWith("tt")}?.let{"https://images.metahub.space/poster/medium/"+it+"/img"},"traktIds" to ids)
    }
    fun anticipated(tv:Boolean,page:Int):JSONObject{val kind=if(tv)"shows" else "movies";val j=publicGet("/"+kind+"/anticipated?page="+page+"&limit=50") as JSONArray;return obj("items" to JSONArray(arrayObjects(j).mapNotNull{it.optJSONObject(if(tv)"show" else "movie")?.let{m->toRow(m,tv)}}),"more" to (j.length()==50))}
    private fun item(v:JSONObject):JSONObject?{
        val show=v.optJSONObject("show");val main=show?:v.optJSONObject("movie")?:return null
        val row=toRow(main,show!=null);val ep=v.optJSONObject("episode")
        if(ep!=null){row.put("episodeSeason",ep.optInt("season"));row.put("episodeNumber",ep.optInt("number"));row.put("episodeLabel","S"+ep.optInt("season")+" · E"+ep.optInt("number")+"  "+ep.optString("title"))}
        if(v.has("progress"))row.put("remotePercent",v.optDouble("progress"))
        row.put("remoteTime",v.optString("paused_at",v.optString("watched_at",v.optString("listed_at"))));return row
    }
    private fun pull(path:String):List<JSONObject>{
        val all=mutableListOf<JSONObject>();var page=1
        do{val r=apiCall(path+(if(path.contains('?'))"&" else "?")+"limit=100&page="+page)
            val arr=r.first as JSONArray;all+=arrayObjects(arr)
            val maximum=r.second["x-pagination-page-count"]?.toIntOrNull()?:1
            if(page>=maximum||arr.length()==0)break
            page++
        }while(true)
        return all
    }
    fun records(kind:String):JSONArray{val account=conf().optString("account");if(account.isBlank())return JSONArray();return JSONArray(e.db.read("trakt-data:"+account,kind)?.second?:"[]")}
    @Synchronized fun sync():JSONObject{
        val account=identify();flush(account);val bucket="trakt-data:"+account
        val failed=mutableListOf<String>()
        val endpoints=mapOf("Watchlist" to "/sync/watchlist","History" to "/sync/history","Progress" to "/sync/playback","Watched movies" to "/sync/watched/movies","Watched shows" to "/sync/watched/shows","Lists" to "/users/me/lists")
        for((kind,path) in endpoints){try{
            val raw=pull(path)
            val rows=JSONArray()
            for(j in raw){if(kind=="Lists"){
                val id=j.getJSONObject("ids").getInt("trakt");rows.put(obj("name" to j.getString("name"),"listId" to id))
                val items=pull("/users/me/lists/"+id+"/items").mapNotNull{item(it)};e.db.write(bucket,"list:"+id,JSONArray(items).toString())
            }else{val r=item(j)?:continue;if(kind=="Watched shows")r.put("seasons",j.optJSONArray("seasons"));rows.put(r)}}
            e.db.write(bucket,kind,rows.toString())
        }catch(_:Exception){failed+=kind}}
        if(failed.isEmpty()){val c=conf();c.put("lastSync",System.currentTimeMillis());save(c)}
        return status().put("failed",JSONArray(failed))
    }
    fun record(action:String,m:JSONObject,progress:Double=0.0){
        val session=conf();val account=session.optString("account");if(account.isBlank()||!session.has("access_token"))return
        val id=sequenceOf(m.optString("playId"),m.optString("id")).map{it.substringBefore(':')}.firstOrNull{it.matches(Regex("tt[0-9]+"))}?:return
        val entity=obj("ids" to obj("imdb" to id));val tv=m.optString("type")=="series";val season=m.optInt("episodeSeason",-1);val episode=m.optInt("episodeNumber",-1)
        val path:String;val body:JSONObject
        if(action in listOf("start","pause","stop")){
            if(tv&&(season<0||episode<0))return
            path="/scrobble/"+action;body=obj((if(tv)"show" else "movie") to entity,"progress" to progress.coerceIn(0.0,100.0));if(tv)body.put("episode",obj("season" to season,"number" to episode))
        }else{
            require(action in listOf("list-add","list-remove","watched","unwatched"))
            path=when(action){"list-add"->"/sync/watchlist";"list-remove"->"/sync/watchlist/remove";"watched"->"/sync/history";else->"/sync/history/remove"}
            if(action in listOf("watched","unwatched")&&tv){if(season<0||episode<0)return;entity.put("seasons",JSONArray().put(obj("number" to season,"episodes" to JSONArray().put(obj("number" to episode)))))}
            body=obj((if(tv)"shows" else "movies") to JSONArray().put(entity))
        }
        val job=obj("path" to path,"body" to body,"at" to System.currentTimeMillis());val key=if(action in listOf("start","pause","stop"))"play-"+id+"-"+season+"-"+episode else UUID.randomUUID().toString()
        io.execute{e.db.asProfile(profile){runCatching{synchronized(this){if(!e.db.profiles.contains(profile))return@synchronized;e.db.write("outbox:"+account,key,job.toString());if(conf().optString("account")==account)flush(account)}}}}
    }
    private fun flush(account:String){
        val bucket="outbox:"+account
        for(key in e.db.keys(bucket).asReversed()){
            if(conf().optString("account")!=account)return
            val job=JSONObject(e.db.read(bucket,key)?.second?:continue)
            if(job.optString("path")=="/scrobble/start"&&System.currentTimeMillis()-job.optLong("at")>600000){e.db.del(bucket,key);continue}
            try{apiCall(job.getString("path"),job.getJSONObject("body"));e.db.del(bucket,key)}catch(ex:ApiStatus){if(ex.status==409&&job.getString("path").startsWith("/scrobble/"))e.db.del(bucket,key)else break}catch(_:Exception){break}
        }
    }
}
