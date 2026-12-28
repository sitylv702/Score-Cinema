package com.niteowltv.ondemand

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.security.MessageDigest

fun arrayObjects(a:JSONArray?):List<JSONObject> =(0 until (a?.length()?:0)).mapNotNull{a?.optJSONObject(it)}
fun obj(vararg pairs:Pair<String,Any?>)=JSONObject().also{j->pairs.forEach{(k,v)->j.put(k,v?:JSONObject.NULL)}}
fun JSONObject.clean(k:String)=optString(k).takeUnless{it=="null"}.orEmpty()
fun String.digest()=MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString(""){"%02x".format(it)}
class ApiStatus(val status:Int):Exception()
object BuildConfig {const val TRAKT_CLIENT_ID="fixture-public-app-id"}
class Store {
 companion object{var today="2026-12-08";fun day(time:Long)=Instant.ofEpochMilli(time).atZone(ZoneId.of("America/Los_Angeles")).toLocalDate().toString();fun day()=today}
 val values=mutableMapOf<String,Pair<Long,String>>()
 fun read(bucket:String,key:String)=values[bucket+key]
 fun write(bucket:String,key:String,value:String){values[bucket+key]=Instant.parse(today+"T20:00:00Z").toEpochMilli() to value}
}
object ReleaseDates {
 fun valid(day:String)=day.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))&&runCatching{LocalDate.parse(day);true}.getOrDefault(false)
 fun shift(day:String,n:Int)=LocalDate.parse(day).plusDays(n.toLong()).toString()
 fun instant(s:String)=runCatching{Instant.parse(s).toEpochMilli()}.getOrNull()
 fun service(name:String)=if(name=="Paramount+")"paramount-plus" else ""
}
class Providers {
 val flags=mutableSetOf("tmdb","maze","trakt");val calls=mutableListOf<String>();val payloads=mutableMapOf<String,Any>()
 fun enabled(id:String)=id in flags
 fun key(id:String)="fixture-key"
 fun fetch(id:String,path:String):Any{calls+=path;return payloads[path]?:error("No fixture for $path")}
 fun tmdbRow(v:JSONObject,type:String)=obj("id" to "tmdb:${v.getInt("id")}","tmdb" to v.getInt("id"),"owner" to "tmdb","type" to type,"name" to v.clean("title"),"poster" to "https://fixture/poster")
}
class Feeds {fun mazeShow(v:JSONObject)=obj("id" to "maze:${v.getInt("id")}","playId" to v.optJSONObject("externals")?.clean("imdb"),"owner" to "maze","name" to v.clean("name"),"type" to "series")}
class Trakt {fun publicGet(path:String):Any=JSONArray()}
object ReleaseReminders {fun observePage(e:Engine,items:List<JSONObject>) {}}
class Engine {
 val db=Store();val providers=Providers();val feeds=Feeds();val trakt=Trakt();var playing=false
 val usedStale=ThreadLocal<Boolean>();val network=mutableMapOf<String,String>()
 val http=OkHttpClient.Builder().addInterceptor{chain->val path=chain.request().url.toString();val body=network[path]?:error("No network fixture: $path");Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()}.build()
 val addonRows=JSONArray();val manifests=mutableMapOf<String,JSONObject>();val catalogs=mutableMapOf<String,JSONObject>()
 fun list()=addonRows
 fun cached(scope:String,key:String,force:Boolean=false,loader:()->String):String{val old=db.read("cache:"+scope,key.digest());if(!force&&old!=null&&Store.day(old.first)==Store.day())return old.second;val value=loader();db.write("cache:"+scope,key.digest(),value);return value}
 fun getText(url:String)=network[url]?:error("No network fixture: $url")
 fun manifest(owner:String)=manifests[owner]?:JSONObject()
 fun catalog(owner:String,type:String,id:String,extra:JSONObject,force:Boolean)=catalogs[owner]?:obj("items" to JSONArray(),"rawCount" to 0)
}

private fun release(region:String,date:String,type:Int=3)=obj("iso_3166_1" to region,"release_dates" to JSONArray().put(obj("release_date" to (date+"T00:00:00.000Z"),"type" to type)))
private fun dates(vararg v:JSONObject)=obj("results" to JSONArray(v.toList()))
private fun show(id:Int=1,region:String="US",day:String="2026-12-15",type:String="Scripted")=obj("id" to id,"name" to "New series $id","premiered" to day,"type" to type,"network" to obj("id" to 1,"name" to "A Network","country" to obj("code" to region)),"externals" to obj("imdb" to "tt$id"))
private fun episode(season:Int=1,number:Int=1,day:String="2026-12-15")=obj("season" to season,"number" to number,"airdate" to day,"airstamp" to (day+"T20:00:00Z"))
fun main(){
 var checks=0
 fun expect(v:Boolean,label:String){check(v){label};checks++}
 val today=Store.day()
 expect(ComingSoonRules.movieDate(dates(release("US","2026-12-15")),today)=="2026-12-15","US theater date qualifies")
 expect(ComingSoonRules.movieDate(dates(release("US","2026-12-15",2),release("US","2026-12-22",3)),today)=="2026-12-15","Earliest confirmed theater date")
 expect(ComingSoonRules.movieDate(dates(release("US","2026-12-15",4)),today)==null,"Digital is not theater")
 expect(ComingSoonRules.movieDate(dates(release("GB","2026-12-15")),today)==null,"Foreign release is not US")
 expect(ComingSoonRules.movieDate(dates(release("US","2026-12-08")),today)==null,"Today is not upcoming")
 expect(ComingSoonRules.movieDate(dates(release("US","2026-12-01"),release("US","2026-12-15")),today)==null,"No theatrical reissues")
 expect(ComingSoonRules.movieDate(dates(release("GB","2026-11-01"),release("US","2026-12-15")),today)==null,"No previously released imported film")
 expect(ComingSoonRules.movieDate(dates(release("US","2026-12-01",1),release("US","2026-12-15")),today)=="2026-12-15","Festival premiere does not replace commercial release")
 expect(ComingSoonRules.movieDate(dates(release("US","2026-02-31")),today)==null,"Invalid dates rejected")
 expect(ComingSoonRules.seriesDate(show(),episode(),today)=="2026-12-15","Future US S1E1 qualifies")
 expect(ComingSoonRules.seriesDate(show(region="GB"),episode(),today)==null,"Foreign premiere excluded")
 val global=show().apply{remove("network");put("webChannel",obj("name" to "Netflix","country" to JSONObject.NULL))}
 expect(ComingSoonRules.seriesDate(global,episode(),today)==null,"Global web channel does not prove US premiere")
 expect(ComingSoonRules.seriesDate(show(),episode(2,1),today)==null,"Returning seasons excluded")
 expect(ComingSoonRules.seriesDate(show(),episode(1,2),today)==null,"Later episodes excluded")
 expect(ComingSoonRules.seriesDate(show(day="2025-12-15"),episode(),today)==null,"Existing series excluded")
 expect(ComingSoonRules.seriesDate(show(type="News"),episode(),today)==null,"Daily news excluded")
 expect(ComingSoonRules.seriesDate(show(type="Talk Show"),episode(),today)==null,"Daily talk excluded")
 expect(ComingSoonRules.seriesDate(show(),episode(day="2026-12-16"),today)==null,"Conflicting premiere dates excluded")
 val e=Engine();val cs=ComingSoon(e)
 val discovery="discover/movie?region=US&with_release_type=2%7C3&release_date.gte=2026-12-09&sort_by=primary_release_date.asc&include_adult=false&include_video=false&page=1"
 e.providers.payloads[discovery]=obj("results" to JSONArray((1..6).map{obj("id" to it)}),"total_pages" to 1)
 for(id in 1..8)e.providers.payloads["movie/$id?append_to_response=release_dates,external_ids,videos"]=obj("id" to id,"title" to "Movie $id","popularity" to id,"imdb_id" to "tt$id","release_dates" to dates(release("US","2026-12-15")))
 e.usedStale.set(true)
 val first=cs.page(obj("source" to "tmdb-movies","page" to 1))
 expect(first.getBoolean("fresh")&&!first.getBoolean("stale"),"Prior worker stale flag cannot mark fresh page stale or stop pagination")
 expect(first.getJSONArray("items").length()==4&&first.getBoolean("more"),"Incremental candidate verification yields a bounded batch")
 expect(first.getJSONObject("next").getInt("offset")==4,"Continue within source page")
 expect(first.getJSONArray("items").getJSONObject(0).getJSONObject("item").getJSONObject("upcomingRelease").getString("day")=="2026-12-15","Upcoming details metadata supplied")
 val next=cs.page(obj("source" to "tmdb-movies","page" to 1,"offset" to 4))
 expect(next.getJSONArray("items").length()==2&&!next.getBoolean("more"),"Final page terminates")
 val calls=e.providers.calls.size;val snap=cs.read(obj("source" to "tmdb-movies","page" to 1))
 expect(snap.getBoolean("fresh")&&e.providers.calls.size==calls,"Read returns immediate cache without network")
 val good=episode().put("_embedded",obj("show" to show()))
 val returning=episode(2,1).put("_embedded",obj("show" to show(2)))
 val wrongRegion=episode().put("_embedded",obj("show" to show(3,"GB")))
 e.network["https://api.tvmaze.com/schedule/full"]=JSONArray(listOf(good,returning,wrongRegion)).toString()
 val series=cs.page(obj("source" to "maze-series","page" to 1))
 expect(series.getJSONArray("items").length()==1,"Streaming full schedule retains only verified US premieres")
 expect(series.getJSONArray("items").getJSONObject(0).getJSONObject("item").getString("id")=="maze:1","Streaming parser keeps title identity")
 for((owner,id) in listOf("aio-one" to 7,"aio-two" to 8)){
  e.addonRows.put(obj("id" to owner,"enabled" to true,"system" to false))
  e.manifests[owner]=obj("catalogs" to JSONArray().put(obj("id" to "future","type" to "movie","name" to "Upcoming Movies")))
  e.catalogs[owner]=obj("items" to JSONArray().put(obj("id" to "tt$id","type" to "movie","name" to "Movie $id")),"rawCount" to 1)
  e.providers.payloads["find/tt$id?external_source=imdb_id"]=obj("movie_results" to JSONArray().put(obj("id" to id)))
 }
 val addonOne=cs.page(obj("source" to "addon-movies","page" to 1))
 expect(addonOne.getJSONArray("items").getJSONObject(0).getJSONObject("item").getInt("tmdb")==7,"IMDb-only addon movies are resolved and region-verified")
 val addonTwo=cs.page(obj("source" to "addon-movies","page" to 1,"catalog" to 1))
 expect(addonTwo.getJSONArray("items").getJSONObject(0).getJSONObject("item").getInt("tmdb")==8&&!addonTwo.getBoolean("more"),"Distinct metadata instances contribute independently")
 Store.today="2026-12-16"
 expect(cs.read(obj("source" to "tmdb-movies","page" to 1)).getJSONArray("items").length()==0,"Pacific day rollover removes expired cache entries")
 expect(!cs.read(obj("source" to "tmdb-movies","page" to 1)).getBoolean("fresh"),"Pacific day rollover refreshes stale data")
 e.providers.flags.remove("maze")
 expect(arrayObjects(cs.sources()).none{it.clean("kind")=="series"},"Disabled verifier prevents hidden provider requests")
 println("PASS $checks Coming Soon production backend checks: US evidence, dates, reissues, new series, pagination, cache, streaming parser, expiry, disabled providers")
}
