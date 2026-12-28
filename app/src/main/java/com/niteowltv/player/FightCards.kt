package com.niteowltv.player

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** The scoreboards omit card segments, athlete names and several result fields. */
internal class FightCards(private val context:Context){
    companion object {
        private const val API="https://sports.core.api.espn.com/v2/sports/mma/"
        private val http by lazy{Feeds.http.newBuilder().callTimeout(6,TimeUnit.SECONDS).build()}
        private val limit=Semaphore(3)
        private val retries=ConcurrentHashMap<String,Long>()
        private val locks=Array(16){Mutex()}
    }
    private val dir=File(context.cacheDir,"fight-cards").apply{mkdirs()}
    internal suspend fun record(path:String,fileName:String,ttl:Long,network:Boolean):JSONObject?{
        val file=File(dir,fileName)
        return locks[(fileName.hashCode() and Int.MAX_VALUE)%locks.size].withLock{
            val old=runCatching{JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8))}.getOrNull()
            val now=System.currentTimeMillis()
            if(!network || (old!=null && now-file.lastModified()<ttl) || now<(retries[fileName]?:0))return@withLock old
            limit.withPermit{
                try{http.newCall(Request.Builder().url(API+path).build()).readCancellable{r->
                    if(!r.isSuccessful){retries[fileName]=now+maxOf(60L,r.header("Retry-After")?.toLongOrNull()?:120)*1000;old}
                    else{val body=r.body!!.bytes();val j=JSONObject(body.toString(Charsets.UTF_8));val cache=AtomicFile(file);val out=cache.startWrite()
                        try{out.write(body);cache.finishWrite(out)}catch(e:Exception){cache.failWrite(out);throw e}
                        retries.remove(fileName);j}
                }}catch(e:java.io.IOException){retries[fileName]=now+120000;old}catch(e:JSONException){retries[fileName]=now+120000;old}
            }
        }
    }
    suspend fun detail(f:Fight,network:Boolean):Fight=withContext(Dispatchers.IO){
        if(f.sourceUrl.isNotBlank())return@withContext OfficialFightStore(context).detail(f,network)
        if(!f.id.matches(Regex("(UFC|PFL|RIZIN)/[0-9]+")))return@withContext f
        val id=f.id.substringAfter('/');val league=f.promotion.lowercase()
        val now=System.currentTimeMillis()
        val seed=runCatching{context.assets.open("fight_event_$id.json").bufferedReader().use{JSONObject(it.readText()).getJSONArray("events").getJSONObject(0)}}.getOrNull()
        val path="leagues/$league/events/$id"
        val near=kotlin.math.abs(now-f.start)<12*3600000L
        val core=record(path,"event-$id",if(near)60000 else 1800000,network)?.takeIf{it.optString("id")==id}?:seed?:return@withContext f
        if(core.optString("id")!=id)return@withContext f
        val raw=core.optJSONArray("competitions")?:return@withContext f
        val seeded=mutableMapOf<String,JSONObject>()
        val cards=seed?.optJSONArray("competitions")
        for(i in 0 until (cards?.length()?:0)){
            val sides=cards!!.getJSONObject(i).optJSONArray("competitors")?:continue
            for(k in 0 until sides.length()){val s=sides.getJSONObject(k);seeded[s.optString("id")]=s.optJSONObject("athlete")?:continue}
        }
        val indices=(0 until raw.length()).take(60)
        coroutineScope{indices.map{index->async{
            val c=raw.getJSONObject(index);val cid=c.optString("id");if(!cid.matches(Regex("[0-9]+")))return@async
            val sides=c.optJSONArray("competitors")?:return@async
            val existing=f.card.firstOrNull{it.id==cid}
            for(i in 0 until sides.length()){
                val s=sides.getJSONObject(i);val aid=s.optString("id");if(!aid.matches(Regex("[0-9]+")))continue
                val athlete=s.optJSONObject("athlete");val fallback=seeded[aid]
                fun fullName(p:JSONObject?)=p?.optString("displayName").orEmpty().ifBlank{p?.optString("fullName").orEmpty()}
                val profile=listOfNotNull(athlete,fallback).firstOrNull{fullName(it).isNotBlank()}
                    ?:record("athletes/$aid","athlete-$aid",86400000L,network)?.takeIf{it.optString("id")==aid && fullName(it).isNotBlank()}
                if(profile!=null)s.put("athlete",profile)
            }
            if((near || f.state=="FINAL" || existing?.state=="FINAL") && network){
                val st=record("$path/competitions/$cid/status","status-$cid",if(existing?.state=="FINAL")86400000L else 60000L,true)
                if(st!=null)c.put("status",st)
            }
        }}.awaitAll()}
        val merged=runCatching{FightData.parse(JSONObject().put("events",JSONArray().put(core)).toString(),f.promotion,now,File(dir,"event-$id").lastModified()).firstOrNull()}.getOrNull()?:return@withContext f
        val fresh=GuardianPro.fresh(File(dir,"event-$id").lastModified(),now)
        val state=if(!fresh && (f.state !in listOf("UPCOMING","AWAITING UPDATE") || merged.state.endsWith("LIVE")))f.state else merged.state
        val bouts=merged.card.map{b->val old=f.card.firstOrNull{it.id==b.id}
            if(old!=null && b.state in listOf("UPCOMING","AWAITING UPDATE") && old.state !in listOf("UPCOMING","AWAITING UPDATE"))b.copy(state=old.state,result=old.result) else b}
        merged.copy(verifiedAt=if(fresh)merged.verifiedAt else f.verifiedAt,state=if(state=="LIVE" && bouts.any{it.section.contains("prelim",true) && it.state.endsWith("LIVE")})"PRELIMS LIVE" else state,
            art=merged.art.ifBlank{f.art},card=(bouts+f.card.filter{b->(0 until raw.length()).any{raw.getJSONObject(it).optString("id")==b.id} && bouts.none{it.id==b.id}}))
    }
    fun prune(now:Long){dir.listFiles()?.filter{now-it.lastModified()>35*86400000L}?.forEach{it.delete()}}
}
