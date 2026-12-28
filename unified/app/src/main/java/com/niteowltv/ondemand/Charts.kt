package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject

/** Read only the public, server-rendered Tudum chart. Never execute publisher JavaScript. */
object Charts {
    fun clean(value:String?) = value.orEmpty().trim().takeUnless { it.lowercase() in setOf("n/a","na","null","-","—") }.orEmpty()
    private fun graph(html:String):JSONObject {
        val marker="netflix.reactContext.models.graphql = JSON.parse('"
        val start=html.indexOf(marker)
        require(start>=0)
        var at=start+marker.length
        val result=StringBuilder()
        while(at<html.length){
            val c=html[at++]
            if(c=='\'')break
            if(c!='\\'){result.append(c);continue}
            val esc=html[at++]
            result.append(when(esc){
                'u','x'->{val end=at+if(esc=='u')4 else 2;html.substring(at,end).toInt(16).toChar().also{at=end}}
                'n'->'\n';'r'->'\r';'t'->'\t';'b'->'\b';'f'->'\u000c';else->esc
            })
        }
        return JSONObject(result.toString()).getJSONObject("data")
    }
    private fun art(j:JSONObject?):String? {
        if(j==null)return null
        for(k in j.keys()) {
            val child=j.optJSONArray(k)
            if(child!=null)for(i in 0 until child.length()){
                val url=child.optJSONObject(i)?.optString("url").orEmpty()
                if(url.startsWith("https://") && android.net.Uri.parse(url).host?.endsWith(".nflximg.net")==true)return url
            }
        }
        return null
    }
    fun decorate(rows:JSONArray,week:String,kind:String,html:String){
        val data=graph(html)
        fun visit(v:Any?){
            if(v is JSONArray){for(i in 0 until v.length())visit(v.opt(i));return}
            if(v !is JSONObject)return
            val stats=v.optJSONObject("top10");val video=v.optJSONObject("top10Video")
            if(stats==null||video==null){for(k in v.keys())visit(v.opt(k));return}
            if(stats.optString("weekEndDate")!=week||stats.optString("category")!=(if(kind=="movie")"MOVIES" else "SERIES"))return
            val rank=arrayObjects(v.optJSONArray("countryRanks")).firstOrNull{it.optString("countryId")=="US"}?.optInt("rank")?:return
            val row=rows.optJSONObject(rank-1)?:return
            val title=clean(video.optString("title"));val parent=clean(video.optJSONObject("parentShow")?.optString("title"))
            val wanted=listOf(clean(row.optString("edition")),clean(row.optString("name"))).filter{it.isNotBlank()}
            // Some dated episodes repeat the calendar year before the date on the title page.
            val year=video.optInt("releaseYear",-1)
            val dateTitle=if(year>0)title.replace(": "+year+" - ",": ") else title
            if(wanted.none{it.equals(title,true)||it.equals(dateTitle,true)} && !(parent.equals(row.optString("name"),true)&&row.optString("edition").isBlank()))return
            val images=v.optJSONObject("artwork")
            row.put("poster",art(images?.optJSONObject("sdpArt"))?:art(images?.optJSONObject("storyArt")))
            row.put("background",art(images?.optJSONObject("storyArt")))
            row.put("description",clean(video.optString("shortSynopsis")))
            row.put("releaseInfo",clean(video.optString("releaseYear")))
            row.put("netflixId",video.optLong("videoId"));row.put("episodeSeason",video.optInt("number",-1))
        }
        visit(data)
    }
}
