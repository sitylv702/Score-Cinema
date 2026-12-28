package com.niteowltv.player

import org.json.JSONException
import org.json.JSONObject

/** Independent, dated pregame markets. Never save a live price, even during a feed outage. */
internal object DayPregame {
    private val fields=listOf("spread","money","total")
    private val stages=listOf("Pregame open","Pregame","Pregame close")

    fun key(g:Match):String?{
        if(g.id.substringBefore('/')!=g.league || g.league.isBlank() || g.id.substringAfter('/').isBlank() ||
            g.dateOnly || g.start<=0L || g.first.teamId.isBlank() || g.second.teamId.isBlank() ||
            g.first.teamId==g.second.teamId)return null
        return listOf(g.league,g.id,g.first.teamId,g.second.teamId,g.start).joinToString("|")
    }

    fun resolve(g:Match,at:Long,known:String?,details:DayInsights?):Pair<String?,DayLines?>{
        val identity=key(g)?:return null to null
        if(at>g.start+48*3600000L)return null to null
        val cached=try{known?.let{JSONObject(it)}}catch(_:JSONException){null}
        val saved=cached?.takeIf{it.optString("event")==identity}?:JSONObject().put("event",identity)
        val fresh=details?.takeIf{it.belongsTo(g) && it.checked in 1..at}
        val quote=(fresh?.pregameLines?:fresh?.lines)?.takeIf{
            it.timestamp==null && it.label in stages && it.provider.isNotBlank() &&
                (it.label!="Pregame" || fresh?.pregame==true && fresh.checked<g.start)
        }
        val values=listOf(quote?.spread,quote?.money,quote?.total)
        val labels=mutableSetOf<String>()
        val providers=mutableSetOf<String>()
        val results=fields.mapIndexed{index,field->
            val previous=saved.optJSONObject(field)?.takeIf{
                it.optString("stage") in stages && it.optLong("seen") in 1..at &&
                    it.optString("provider").isNotBlank() && it.optString("value").isNotBlank()
            }
            val value=values[index]
            // Closing prices supersede current prices. An opening price may fill a hole
            // but cannot overwrite a later market. During play cached closing prices are final.
            val oldRank=previous?.let{stages.indexOf(it.optString("stage"))}?:-1
            val rank=quote?.let{stages.indexOf(it.label)}?:-1
            val seen=quote?.published?:fresh?.checked?:0L
            val replace=previous==null || rank>oldRank ||
                rank==oldRank && seen>previous.optLong("seen") && fresh?.pregame==true
            val selected=if(quote!=null && !value.isNullOrBlank() && replace && seen in 1..at){
                JSONObject().put("stage",quote.label).put("seen",seen).put("provider",quote.provider)
                    .put("value",value).also{saved.put(field,it)}
            }else previous
            selected?.let{
                labels+=it.getString("stage")
                providers+=it.getString("provider")
                it.getString("value")
            }
        }
        if(results.all{it==null})return null to null
        return saved.toString() to DayLines(labels.singleOrNull()?:"Pregame",
            providers.singleOrNull()?:"Multiple sources",results[0],results[1],results[2],null)
    }
}
