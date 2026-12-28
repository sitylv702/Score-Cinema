package com.niteowltv.player

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A compact snapshot avoids reparsing publisher HTML when opening Fight Night. */
internal class FightFeedCache(dir:File){
    private val file=AtomicFile(File(dir,"curated-fight-events-v1.json"))
    companion object { private val guard=Any() }
    private fun side(s:Side)=JSONArray(listOf(s.name,s.short,s.logo,s.score,JSONArray(s.aliases)))
    private fun side(v:JSONArray)=Side(v.getString(0),v.getString(1),v.getString(2),v.getString(3),
        v.getJSONArray(4).let{a->List(a.length()){a.getString(it)}})
    private fun bout(b:Bout)=JSONArray(listOf(b.id,side(b.a),side(b.b),b.section,b.weight,b.state,b.result))
    private fun bout(v:JSONArray)=Bout(v.getString(0),side(v.getJSONArray(1)),side(v.getJSONArray(2)),v.getString(3),v.getString(4),v.getString(5),v.getString(6))
    fun save(rows:List<Fight>,now:Long){
        val fights=JSONArray()
        for(f in rows)fights.put(JSONArray(listOf(f.id,f.title,f.promotion,f.start,f.state,f.venue,JSONArray(f.card.map(::bout)),
            f.art,f.dateOnly,f.sourceUrl,f.prelimStart?:0L,f.broadcaster,f.payPerView,f.verifiedAt)))
        val bytes=JSONObject().put("at",now).put("events",fights).toString().toByteArray()
        synchronized(guard){
            val out=file.startWrite()
            try{out.write(bytes);file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}
        }
    }
    fun read(now:Long):List<Fight>?=runCatching{
        val doc=JSONObject(synchronized(guard){file.readFully()}.toString(Charsets.UTF_8))
        val rows=doc.getJSONArray("events")
        val stale=!GuardianPro.fresh(doc.getLong("at"),now)
        List(rows.length()){index->
            val v=rows.getJSONArray(index)
            val raw=v.getString(4)
            val state=if(stale && raw.endsWith("LIVE"))"AWAITING UPDATE" else raw
            GuardianPro.verified(Fight(v.getString(0),v.getString(1),v.getString(2),v.getLong(3),state,v.getString(5),
                v.getJSONArray(6).let{a->List(a.length()){bout(a.getJSONArray(it))}},v.getString(7),v.getBoolean(8),
                v.getString(9),v.getLong(10).takeIf{it>0},v.getString(11),v.getBoolean(12),v.optLong(13,0)),now)
        }.filter{it.start>=now-2*86400000L}
    }.getOrNull()
}
