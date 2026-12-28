package com.niteowltv.ondemand
import org.json.*
import java.util.TimeZone
import java.text.SimpleDateFormat
fun arrayObjects(a:JSONArray?)=(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
fun obj(vararg pairs:Pair<String,Any?>)=JSONObject().also{j->pairs.forEach{(k,v)->j.put(k,v)}}
fun String.digest()=java.security.MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString(""){"%02x".format(it)}
class ApiStatus(val status:Int):Exception()
class Engine {
 val db=Store();val providers=Providers();val feeds=Feeds();val trakt=Trakt();val usedStale=ThreadLocal<Boolean>();var playing=false;val comingSoon=ComingSoon();val forcedReads=mutableListOf<String>()
 val requests=mutableListOf<String>();fun enabled(id:String)=id=="fixture"
 fun addon(id:String)=obj("url" to "https://fixture.invalid/manifest.json")
 fun list()=JSONArray().put(obj("id" to "fixture","enabled" to true))
 fun manifest(id:String,force:Boolean=false)=JSONObject("""{"name":"Independent distributor","catalogs":[{"id":"indie","type":"movie","extra":[{"name":"skip"}]}]}""")
 fun cached(scope:String,key:String,force:Boolean=false,loader:()->String):String {if(force)forcedReads.add(scope);return loader()}
 fun catalog(id:String,type:String,code:String,extra:JSONObject,force:Boolean):JSONObject{
   requests.add(extra.toString())
   val rows=if(extra.optInt("skip")==0)JSONArray().put(obj("id" to "f1","name" to "Independent title","releaseDate" to day,"type" to type)).put(obj("id" to "f2","name" to "Undated","releaseInfo" to "2027","type" to type)) else JSONArray()
   return obj("rawCount" to rows.length(),"items" to rows)
 }
 fun meta(owner:String,type:String,key:String)=JSONObject()
}
class Store{
 companion object {val pacific=TimeZone.getTimeZone("America/Los_Angeles");fun day(time:Long=System.currentTimeMillis())=SimpleDateFormat("yyyy-MM-dd").apply{timeZone=pacific}.format(time)}
 val values=mutableMapOf<Pair<String,String>,Pair<Long,String>>();fun read(b:String,k:String)=values[b to k];fun write(b:String,k:String,v:String){values[b to k]=System.currentTimeMillis() to v}
}
const val day="2027-02-18"
class ComingSoon {fun recheck(v:JSONObject):JSONObject?=JSONObject(v.toString()).put("checkedComingSoon",true)}
class Providers {
 fun enabled(id:String)=true;fun cfg(id:String)=obj("enabled" to true);fun key(id:String)="test"
 fun tmdbRow(v:JSONObject,type:String)=obj("id" to ("tmdb:"+v.getInt("id")),"type" to type,"name" to "Festival title","releaseDate" to v.optString(if(type=="series")"first_air_date" else "release_date"))
 fun fetch(id:String,path:String):Any=when{
  path.startsWith("schedule")->JSONArray().also{listOf("US","GB","").forEachIndexed{index,region->
   val channel=obj("name" to if(region.isEmpty())"Netflix" else "Network "+region,"country" to if(region.isEmpty())JSONObject.NULL else obj("code" to region),"id" to index+1)
   val show=obj("id" to index+20,"name" to "Regional "+region,"type" to if(index==0)"News" else "Scripted","genres" to JSONArray().put(if(index==0)"News" else "Drama"),"schedule" to obj("days" to JSONArray(listOf("Monday","Tuesday","Wednesday","Thursday","Friday"))))
   show.put(if(path.startsWith("schedule/web"))"webChannel" else "network",channel)
   if(path.startsWith("schedule/web")||region=="US")it.put(obj("id" to index+1,"airdate" to day,"airtime" to "12:00","airstamp" to day+"T20:00:00Z","name" to "Episode","season" to 1,"number" to 1,"show" to show))
  }}

  path.startsWith("discover/")->obj("results" to JSONArray().put(obj("id" to 11,"release_date" to day,"first_air_date" to day)).put(obj("id" to 12,"release_date" to "2027","first_air_date" to "2027")),"total_pages" to 1)
  path.endsWith("/release_dates")->obj("results" to JSONArray().put(obj("iso_3166_1" to "US","release_dates" to JSONArray().put(obj("type" to (if(path.startsWith("movie/11/"))4 else 3),"release_date" to day+"T00:00:00Z")))))
  id=="tvdb"->obj("data" to JSONArray().put(obj("tvdb_id" to "23","name" to "First air","first_air_time" to day)).put(obj("tvdb_id" to "24","name" to "Year only","first_air_time" to "2027")))
  path.startsWith("sources/")->JSONArray().put(obj("id" to 74,"name" to "Unlisted Service"))
  id=="watchmode"->JSONArray().put(obj("type" to "streaming_tv_season_release","id" to 91,"region" to "US","release_date" to day,"title" to "Independent show","provider_id" to 74,"season" to 1,"verification_status" to "scheduled")).put(obj("type" to "streaming_movie_release","id" to 92,"region" to "US","release_date" to day,"verification_status" to "unverified"))
  else->error("Unexpected path "+path)
 }
}
class Trakt{
 fun status()=obj("connected" to false)
 fun calendarGet(path:String)=if(path.contains("/shows/")) JSONArray().put(obj("show" to obj("id" to "show"),"episode" to obj("season" to 3,"number" to 7,"episode_type" to "series_finale"),"first_aired" to "2027-02-19T03:00:00Z")) else JSONArray().put(obj("movie" to obj("id" to "movie"),"released" to day))
 fun toRow(j:JSONObject,tv:Boolean)=obj("type" to if(tv)"series" else "movie","id" to j.getString("id"),"name" to "Trakt title")
}
class Feeds{fun mazeShow(j:JSONObject)=JSONObject(j.toString()).put("type","series").put("id","maze:"+j.getInt("id"))}
object Charts {fun clean(v:String?)=v.orEmpty()}
object ReleaseReminders{fun observePage(e:Engine,events:List<JSONObject>){}}
fun main(){
 val engine=Engine();val calendar=ReleaseCalendar(engine)
 val regional=calendar.page(obj("source" to "maze","day" to day))
 val releaseRows=arrayObjects(regional.getJSONArray("items"))
 check(releaseRows.size==3)
 val us=releaseRows.first{it.optString("releaseRegion")=="US"}
 check(us.optBoolean("regionVerified")&&us.getString("showType")=="News"&&us.getJSONArray("scheduleDays").length()==5)
 check(releaseRows.first{it.optString("channel")=="Netflix"}.optBoolean("regionVerified")==false)
 check(releaseRows.first{it.optString("releaseRegion")=="GB"}.optBoolean("regionVerified"))
 check(calendar.read(obj("source" to "maze","day" to day)).optBoolean("fresh"))
 calendar.page(obj("source" to "maze","day" to day,"force" to true));check(engine.forcedReads.count{it=="schedule-raw"}==6)
 engine.playing=true
 check(runCatching{calendar.page(obj("source" to "maze","day" to day,"force" to true))}.isFailure)
 engine.playing=false
 check(calendar.read(obj("source" to "maze","day" to day)).getJSONArray("items").length()==3)
 check(calendar.recheck(obj("eventId" to "coming:movie:tmdb:11","day" to day))!!.optBoolean("checkedComingSoon"))
 println("PASS structured US/GB/global classification, show classification, persisted day cache, forced raw refresh, playback cancellation retains cache, Coming Soon reminder routing")
 fun page(src:String)=calendar.page(obj("source" to src,"day" to day))
 for(src in listOf("tmdb-movies","tmdb-series","tvdb-movies","tvdb-series","trakt-movies","trakt-episodes","watchmode","digital","theatrical","addon-movie:fixture")){
  val result=page(src);val rows=result.getJSONArray("items");check(rows.length()==1){src+" "+result}
  val row=rows.getJSONObject(0)
  when(src){
   "digital","theatrical"->check(row.getJSONObject("item").getString("id")==if(src=="digital")"tmdb:11" else "tmdb:12")
   "watchmode"->check(row.getString("channel")=="Unlisted Service"&&row.getJSONArray("kinds").toString().contains("Series premiere"))
   "trakt-episodes"->check(row.getString("day")==day&&row.getJSONArray("kinds").toString().contains("Series finale"))
   "addon-movie:fixture"->{check(result.getBoolean("more")&&result.getInt("offset")==2);val tail=calendar.page(obj("source" to src,"day" to day,"catalog" to result.getInt("catalog"),"offset" to result.getInt("offset"),"page" to result.getInt("next"),"last" to result.getString("fingerprint")));check(!tail.getBoolean("more")&&tail.getJSONArray("items").length()==0)}
  }
  println("PASS "+src+" with fixture provider response")
 }
}
