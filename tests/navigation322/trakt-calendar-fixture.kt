package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.*

fun obj(vararg values:Pair<String,Any?>)=JSONObject().also{j->values.forEach{(k,v)->j.put(k,v?:JSONObject.NULL)}}
fun arrayObjects(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
object BuildConfig {const val TRAKT_CLIENT_ID="fixture-public-client-id";const val TRAKT_MODE="Development"}
object Charts {fun clean(v:String)=if(v=="null")""else v}
object Pairing {fun qr(value:String)=value}
class Profiles {val ids=ConcurrentHashMap.newKeySet<String>().apply{add("primary");add("second")};fun contains(id:String)=id in ids}
class Store {
    val profiles=Profiles()
    private val bound=ThreadLocal<String>()
    private val values=ConcurrentHashMap<Triple<String,String,String>,Pair<Long,String>>()
    fun <T> asProfile(id:String,block:()->T):T{val before=bound.get();bound.set(id);try{return block()}finally{if(before==null)bound.remove()else bound.set(before)}}
    private fun profile()=bound.get()?:"primary"
    fun read(b:String,k:String)=values[Triple(profile(),b,k)]
    fun write(b:String,k:String,v:String){if(profiles.contains(profile()))values[Triple(profile(),b,k)]=System.currentTimeMillis() to v}
    fun del(b:String,k:String){values.remove(Triple(profile(),b,k))}
    fun keys(b:String)=values.entries.filter{it.key.first==profile()&&it.key.second==b}.sortedByDescending{it.value.first}.map{it.key.third}
}
data class Http(val id:String,val url:String,val headers:Map<String,String>,val body:JSONObject?)
class Providers {
    val calls=CopyOnWriteArrayList<Http>()
    @Volatile var reply:(Http)->Pair<Any,Map<String,String>> = {r->when{
        r.url.contains("/calendars/my/shows/")->JSONArray().put(event()) to emptyMap()
        r.url.contains("/sync/watched/shows")->JSONArray() to emptyMap()
        r.url.endsWith("/oauth/revoke")->JSONObject() to emptyMap()
        else->error("Unexpected fixture path: "+r.url)
    }}
    fun response(id:String,url:String,headers:Map<String,String> = emptyMap(),body:JSONObject?=null):Pair<Any,Map<String,String>>{
        val r=Http(id,url,headers,body);calls.add(r);return reply(r)
    }
}
class Engine {val db=Store();val providers=Providers();@Volatile var playing=false}
private val args=obj("day" to "2026-12-10","days" to 1)
private fun force()=JSONObject(args.toString()).put("force",true)
private fun show(id:Int=17)=obj("title" to "Fixture Series","year" to 2026,"network" to "Fixture Network","ids" to obj("trakt" to id,"imdb" to "tt1234567"))
private fun event(at:String="2026-12-10T20:00:00Z",number:Int=3,id:Int=17)=obj("first_aired" to at,"show" to show(id),"episode" to obj("title" to "The Episode","season" to 2,"number" to number,"overview" to "Controlled synopsis","ids" to obj("trakt" to (100+number))))
private fun progress(number:Int=3,id:Int=17)=obj("show" to show(id),"seasons" to JSONArray().put(obj("number" to 2,"episodes" to JSONArray().put(obj("number" to number,"plays" to 1)))))
private class Fixture(val profile:String="primary",val e:Engine=Engine()):AutoCloseable{
    val t=Trakt(e,profile)
    init{connect()}
    fun connect(account:String="account-a",expires:Long=System.currentTimeMillis()+3_600_000)=e.db.asProfile(profile){e.db.write("trakt","session",obj("access_token" to "fixture-access-token","refresh_token" to "fixture-refresh-token","expires" to expires,"account" to account,"username" to account.uppercase()).toString())}
    fun data(key:String)=e.db.asProfile(profile){e.db.read("trakt-data:account-a",key)}
    fun put(key:String,value:JSONObject)=e.db.asProfile(profile){e.db.write("trakt-data:account-a",key,value.toString())}
    fun load()=t.calendarRefresh(args)
    fun rows(result:JSONObject)=arrayObjects(result.getJSONArray("items"))
    override fun close(){t.close()}
}
private var checks=0
private fun test(name:String,body:()->Unit){body();checks++;println("PASS "+name)}
private fun await(latch:CountDownLatch){check(latch.await(3,TimeUnit.SECONDS)){"Fixture timed out"}}
private fun success(value:Any)=value to emptyMap<String,String>()

fun main(){
    test("disconnected reads and refresh do not request personal data"){
        Fixture().use{f->f.e.db.del("trakt","session");check(!f.t.calendarRead(args).getBoolean("connected"));check(f.rows(f.load()).isEmpty());check(f.e.providers.calls.isEmpty())}
    }
    test("personal endpoint, UTC coverage, IDs and episode hints"){
        Fixture().use{f->val r=f.load();val row=f.rows(r).single();val item=row.getJSONObject("item")
            check(r.getString("account")=="account-a"&&r.getString("accountName")=="ACCOUNT-A")
            check(item.getString("type")=="series"&&item.getString("id")=="tt1234567"&&item.getInt("episodeSeason")==2&&item.getInt("episodeNumber")==3)
            check(item.getString("poster")=="https://images.metahub.space/poster/medium/tt1234567/img")
            check(row.getString("watchedState")=="unwatched"&&r.getBoolean("watchedComplete"))
            check(f.e.providers.calls.size==2&&f.e.providers.calls[0].url.endsWith("/calendars/my/shows/2026-12-10/2?extended=full"))
            check(f.e.providers.calls.all{it.headers["Authorization"]=="Bearer fixture-access-token"&&it.headers["trakt-api-version"]=="2"})
            check(!r.toString().contains("fixture-access-token")&&!r.toString().contains("fixture-refresh-token"))
        }
    }
    test("spring DST window keeps 23-hour Pacific day"){
        Fixture().use{f->f.e.providers.reply={r->success(if(r.url.contains("/calendars/"))JSONArray().put(event("2026-03-08T07:59:59Z",1)).put(event("2026-03-08T08:00:00Z",2)).put(event("2026-03-09T06:59:59Z",3)).put(event("2026-03-09T07:00:00Z",4))else JSONArray())}
            val r=f.t.calendarRefresh(obj("day" to "2026-03-08","days" to 1));check(f.rows(r).map{it.getInt("number")}==listOf(2,3));check(f.rows(r).all{it.getString("day")=="2026-03-08"})}
    }
    test("fall DST window keeps both repeated hours and 25-hour day"){
        Fixture().use{f->f.e.providers.reply={r->success(if(r.url.contains("/calendars/"))JSONArray().put(event("2026-11-01T07:00:00Z",1)).put(event("2026-11-01T08:30:00Z",2)).put(event("2026-11-01T09:30:00Z",3)).put(event("2026-11-02T07:59:59Z",4)).put(event("2026-11-02T08:00:00Z",5))else JSONArray())}
            check(f.rows(f.t.calendarRefresh(obj("day" to "2026-11-01","days" to 1))).map{it.getInt("number")}==listOf(1,2,3,4))}
    }
    test("invalid dates and out-of-contract windows do not request"){
        Fixture().use{f->for(a in listOf(obj("day" to "2026-02-30"),obj("day" to "2026-12-10","days" to 0),obj("day" to "2026-12-10","days" to 32)))check(runCatching{f.t.calendarRefresh(a)}.isFailure);check(f.e.providers.calls.isEmpty())}
    }
    test("events deduplicate and sort by real airing time"){
        Fixture().use{f->f.e.providers.reply={r->success(if(r.url.contains("/calendars/"))JSONArray().put(event("2026-12-10T22:00:00Z",5)).put(event("2026-12-10T20:00:00Z",3)).put(event("2026-12-10T20:00:00Z",3))else JSONArray())};check(f.rows(f.load()).map{it.getInt("number")}==listOf(3,5))}
    }
    test("fresh reads and ordinary revisits use cache without network"){
        Fixture().use{f->f.load();f.e.providers.calls.clear();check(f.t.calendarRead(args).getBoolean("fresh"));check(f.rows(f.load()).size==1);check(f.e.providers.calls.isEmpty());f.t.calendarRefresh(force());check(f.e.providers.calls.size==2)}
    }
    test("stale saved schedule remains immediately readable"){
        Fixture().use{f->f.load();val old=JSONObject(f.data("personal-calendar:v1:2026-12-10:1")!!.second).put("savedAt",System.currentTimeMillis()-3_600_000);f.put("personal-calendar:v1:2026-12-10:1",old)
            f.e.providers.calls.clear();val r=f.t.calendarRead(args);check(r.getBoolean("stale")&&!r.getBoolean("fresh")&&f.rows(r).size==1&&f.e.providers.calls.isEmpty())}
    }
    test("valid empty calendar replaces older entries"){
        Fixture().use{f->f.load();f.e.providers.reply={success(JSONArray())};val r=f.t.calendarRefresh(force());check(f.rows(r).isEmpty()&&r.getBoolean("fresh")&&r.getLong("savedAt")>0)}
    }
    test("malformed calendar does not replace saved schedule"){
        Fixture().use{f->f.load();val old=f.data("personal-calendar:v1:2026-12-10:1");f.e.providers.reply={success(JSONArray().put(event().apply{remove("first_aired")}))}
            val r=f.t.calendarRefresh(force());check(f.rows(r).size==1&&r.has("message")&&f.data("personal-calendar:v1:2026-12-10:1")==old)}
    }
    test("authentication failure preserves rows and asks reconnection"){
        Fixture().use{f->f.load();f.e.providers.reply={throw ApiStatus(401)};val r=f.t.calendarRefresh(force());check(f.rows(r).size==1&&r.getString("message").contains("Reconnect"))}
    }
    test("Retry-After keeps full multi-day delay and prevents retry loop"){
        Fixture().use{f->f.load();f.e.providers.calls.clear();f.e.providers.reply={throw ApiStatus(429,172_800_000)};val start=System.currentTimeMillis();val r=f.t.calendarRefresh(force());check(r.getLong("retryAt")>=start+172_800_000);check(f.rows(r).size==1);f.t.calendarRefresh(force());check(f.e.providers.calls.size==1)}
    }
    test("production Retry-After parses seconds, HTTP date and invalid inputs"){
        check(ApiStatus.retryAfter("172800",0)==172_800_000L)
        val now=java.time.Instant.parse("2026-12-10T00:00:00Z").toEpochMilli()
        check(ApiStatus.retryAfter("Sat, 12 Dec 2026 00:00:00 GMT",now)==172_800_000L)
        check(ApiStatus.retryAfter("bad",now)==0L&&ApiStatus.retryAfter("-1",now)==0L)
        check(ApiStatus.retryAfter(Long.MAX_VALUE.toString(),0)>172_800_000L)
    }
    test("progress failure still publishes successful schedule with unknown markers"){
        Fixture().use{f->f.e.providers.reply={r->if(r.url.contains("/sync/"))throw ApiStatus(503)else success(JSONArray().put(event()))}
            val r=f.load();check(f.rows(r).single().getString("watchedState")=="unknown"&&!r.getBoolean("watchedComplete")&&r.getBoolean("fresh")&&r.getString("message").contains("Watched"))}
    }
    test("complete progress pagination marks matching episode only"){
        Fixture().use{f->f.e.providers.reply={r->when{
                r.url.contains("/calendars/")->success(JSONArray().put(event()).put(event(number=4)))
                r.url.endsWith("page=1")->JSONArray().put(progress(8,18)) to mapOf("x-pagination-page-count" to "2","x-pagination-page" to "1")
                else->JSONArray().put(progress()) to mapOf("x-pagination-page-count" to "2","x-pagination-page" to "2")}}
            val r=f.load();check(f.rows(r).map{it.getString("watchedState")}==listOf("watched","unwatched")&&r.getBoolean("watchedComplete"));check(f.e.providers.calls.size==3)}
    }
    test("partial progress pages never claim absent episodes are unwatched"){
        Fixture().use{f->f.e.providers.reply={r->when{
                r.url.contains("/calendars/")->success(JSONArray().put(event()))
                r.url.endsWith("page=1")->JSONArray().put(progress(8,18)) to mapOf("x-pagination-page-count" to "2")
                else->throw ApiStatus(503)}}
            val r=f.load();check(!r.getBoolean("watchedComplete")&&f.rows(r).single().getString("watchedState")=="unknown"&&f.data("personal-calendar-watched:v1")==null)}
    }
    test("missing episode progress never becomes an unwatched claim"){
        Fixture().use{f->f.e.providers.reply={r->success(if(r.url.contains("/calendars/"))JSONArray().put(event())else JSONArray().put(obj("show" to show())))};check(f.rows(f.load()).single().getString("watchedState")=="unknown")}
    }
    test("headerless progress follows every page to terminal empty page"){
        Fixture().use{f->f.e.providers.reply={r->when{
            r.url.contains("/calendars/")->success(JSONArray().put(event()).put(event(number=4)))
            r.url.endsWith("page=1")->success(JSONArray().put(progress(4)))
            r.url.endsWith("page=2")->success(JSONArray().put(progress(3)))
            else->success(JSONArray())}}
            val r=f.load();check(r.getBoolean("watchedComplete")&&f.rows(r).all{it.getString("watchedState")=="watched"});check(f.e.providers.calls.size==4)}
    }
    test("headerless repeated page fails closed instead of false unwatched"){
        Fixture().use{f->f.e.providers.reply={r->success(if(r.url.contains("/calendars/"))JSONArray().put(event())else JSONArray().put(progress(8,18)))}
            val r=f.load();check(!r.getBoolean("watchedComplete")&&f.rows(r).single().getString("watchedState")=="unknown");check(f.e.providers.calls.size==3)}
    }
    test("zero-page empty progress is complete"){
        Fixture().use{f->f.e.providers.reply={r->if(r.url.contains("/calendars/"))success(JSONArray().put(event()))else JSONArray() to mapOf("x-pagination-page-count" to "0","x-pagination-page" to "1")}
            val r=f.load();check(r.getBoolean("watchedComplete")&&f.rows(r).single().getString("watchedState")=="unwatched")}
    }
    test("valid unidentified token resolves account during refresh without reconnect"){
        Fixture().use{f->f.connect("");val base=f.e.providers.reply;f.e.providers.reply={r->if(r.url.endsWith("/users/settings"))success(obj("user" to obj("username" to "ACCOUNT-A","ids" to obj("uuid" to "account-a"))))else base(r)}
            check(f.t.calendarRead(args).getBoolean("connected")&&f.e.providers.calls.isEmpty())
            val r=f.load();check(r.getString("account")=="account-a"&&f.rows(r).size==1);check(f.e.providers.calls.count{it.url.endsWith("/users/settings")}==1)}
    }
    test("unidentified account rate limit is retained without repeated requests"){
        Fixture().use{f->f.connect("");f.e.providers.reply={throw ApiStatus(429,172_800_000)}
            val now=System.currentTimeMillis();val r=f.load();check(r.getBoolean("connected")&&r.getLong("retryAt")>=now+172_800_000);f.load();check(f.e.providers.calls.size==1)}
    }
    test("403 reports permission issue and retains session"){
        Fixture().use{f->f.load();f.e.providers.reply={throw ApiStatus(403)};val r=f.t.calendarRefresh(force())
            check(r.getString("message").contains("permissions")&&!r.getString("message").contains("Reconnect")&&r.getBoolean("connected")&&f.rows(r).size==1)}
    }
    test("missing Retry-After uses increasing bounded jittered backoff"){
        val first=traktCalendarRetry(ApiStatus(429),1);val second=traktCalendarRetry(ApiStatus(429),2);val last=traktCalendarRetry(ApiStatus(429),99)
        check(first in 60_000..72_000&&second in 120_000..144_000&&second>first&&last==900_000L)
        Fixture().use{f->f.load();f.e.providers.reply={throw ApiStatus(429)};f.t.calendarRefresh(force());val retry=JSONObject(f.data("personal-calendar-retry:v1")!!.second).put("until",0);f.put("personal-calendar-retry:v1",retry)
            f.t.calendarRefresh(force());check(JSONObject(f.data("personal-calendar-retry:v1")!!.second).getInt("attempts")==2)}
    }
    test("window cache bound always preserves newly written window"){
        Fixture().use{f->for(i in 0..29)f.put("personal-calendar:v1:old-"+i,obj("savedAt" to System.currentTimeMillis(),"items" to JSONArray()))
            f.load();check(f.data("personal-calendar:v1:2026-12-10:1")!=null);check(f.e.db.keys("trakt-data:account-a").count{it.startsWith("personal-calendar:v1:")}==24)}
    }
    test("older full sync proves watched hits without implying completeness"){
        Fixture().use{f->f.e.db.write("trakt-data:account-a","Watched shows",JSONArray().put(obj("traktIds" to show().getJSONObject("ids"),"seasons" to progress().getJSONArray("seasons"))).toString())
            f.e.providers.reply={r->if(r.url.contains("/sync/"))throw ApiStatus(503)else success(JSONArray().put(event()).put(event(number=4)))}
            val r=f.load();check(f.rows(r).map{it.getString("watchedState")}==listOf("watched","unknown")&&!r.getBoolean("watchedComplete"))}
    }
    test("cached reads are independent of the full sync monitor"){
        Fixture().use{f->f.load();val held=CountDownLatch(1);val release=CountDownLatch(1);val pool=Executors.newFixedThreadPool(2)
            try{val blocker=pool.submit{synchronized(f.t){held.countDown();await(release)}};await(held);val read=pool.submit<JSONObject>{f.t.calendarRead(args)};check(f.rows(read.get(500,TimeUnit.MILLISECONDS)).size==1);release.countDown();blocker.get(3,TimeUnit.SECONDS)}finally{release.countDown();pool.shutdownNow()}}
    }
    test("same-window concurrent refreshes share one network operation"){
        Fixture().use{f->val entered=CountDownLatch(1);val release=CountDownLatch(1);val pool=Executors.newFixedThreadPool(2)
            f.e.providers.reply={r->if(r.url.contains("/calendars/")){entered.countDown();await(release);success(JSONArray().put(event()))}else success(JSONArray())}
            try{val one=pool.submit<JSONObject>{f.load()};await(entered);check(f.t.calendarRead(args).getBoolean("refreshing"));val two=pool.submit<JSONObject>{f.load()};check(runCatching{two.get(100,TimeUnit.MILLISECONDS)}.exceptionOrNull() is TimeoutException);release.countDown();check(f.rows(one.get(3,TimeUnit.SECONDS)).size==1&&f.rows(two.get(3,TimeUnit.SECONDS)).size==1);check(f.e.providers.calls.size==2)}finally{release.countDown();pool.shutdownNow()}}
    }
    test("disconnect prevents publication of a late schedule"){
        Fixture().use{f->val entered=CountDownLatch(1);val release=CountDownLatch(1);val pool=Executors.newSingleThreadExecutor()
            f.e.providers.reply={r->if(r.url.contains("/calendars/")){entered.countDown();await(release);success(JSONArray().put(event()))}else success(JSONObject())}
            try{val running=pool.submit<JSONObject>{f.load()};await(entered);f.t.disconnect();release.countDown();runCatching{running.get(3,TimeUnit.SECONDS)};check(f.data("personal-calendar:v1:2026-12-10:1")==null);check(!f.t.calendarRead(args).getBoolean("connected"))}finally{release.countDown();pool.shutdownNow()}}
    }
    test("expired token refresh cannot resurrect a disconnected session"){
        Fixture().use{f->f.connect(expires=0);val entered=CountDownLatch(1);val release=CountDownLatch(1);val pool=Executors.newSingleThreadExecutor()
            f.e.providers.reply={r->if(r.url.endsWith("/oauth/token")){entered.countDown();await(release);success(obj("access_token" to "late-token","refresh_token" to "late-refresh","expires_in" to 3600))}else success(JSONObject())}
            try{val running=pool.submit<JSONObject>{f.load()};await(entered);f.t.disconnect();release.countDown();runCatching{running.get(3,TimeUnit.SECONDS)};check(f.e.db.read("trakt","session")==null);check(f.data("personal-calendar:v1:2026-12-10:1")==null)}finally{release.countDown();pool.shutdownNow()}}
    }
    test("login generation rejects older in-flight data even for same account"){
        Fixture().use{f->val entered=CountDownLatch(1);val release=CountDownLatch(1);val pool=Executors.newSingleThreadExecutor()
            f.e.providers.reply={r->when{
                r.url.contains("/calendars/")->{entered.countDown();await(release);success(JSONArray().put(event()))}
                r.url.endsWith("/oauth/device/code")->success(obj("verification_url" to "https://trakt.tv/activate","expires_in" to 600,"interval" to 0,"device_code" to "fixture-device","user_code" to "CODE"))
                r.url.endsWith("/oauth/device/token")->success(obj("access_token" to "new-fixture-token","refresh_token" to "new-fixture-refresh","expires_in" to 3600))
                r.url.endsWith("/users/settings")->success(obj("user" to obj("username" to "ACCOUNT-A","ids" to obj("uuid" to "account-a"))))
                else->success(JSONArray())}}
            try{val running=pool.submit<JSONObject>{f.load()};await(entered);f.t.start();f.t.poll();release.countDown();runCatching{running.get(3,TimeUnit.SECONDS)};check(f.data("personal-calendar:v1:2026-12-10:1")==null)}finally{release.countDown();pool.shutdownNow()}}
    }
    test("profile and account caches cannot cross into another identity"){
        val e=Engine();Fixture("primary",e).use{a->a.load();Fixture("second",e).use{b->check(b.rows(b.t.calendarRead(args)).isEmpty());b.connect("account-b");check(b.t.calendarRead(args).getString("account")=="account-b");check(b.rows(b.t.calendarRead(args)).isEmpty());check(a.rows(a.t.calendarRead(args)).size==1)}}
    }
    test("playback defers refresh while cache remains available"){
        Fixture().use{f->f.load();f.e.providers.calls.clear();f.e.playing=true;val r=f.t.calendarRefresh(force());check(f.rows(r).size==1&&r.getString("message").contains("playback")&&f.e.providers.calls.isEmpty())}
    }
    println("PASS "+checks+" native personal-calendar fixture cases; no live account or network used")
}
