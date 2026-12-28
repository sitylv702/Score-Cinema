package com.niteowltv.player

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Only promote known ESPN headshot paths. Never guess an ID from a name or team. */
internal object AthleteArt {
    private val head=Regex("""/i/headshots/([a-zA-Z0-9_-]+)/players/(?:(?:full|small|medium|large|thumb|thumbnail|[0-9]+(?:x[0-9]+)?)/)?([0-9]+)\.(png|jpg|webp)""")
    private val teamPath=Regex("""/teams/([0-9]+)/?$""")
    private const val cdn="https://a.espncdn.com"
    fun original(url:String,id:String=""):String{
        val source=url.toHttpUrlOrNull()?:return ""
        if(!source.isHttps || source.host!="a.espncdn.com" || source.port!=443 ||
            source.username.isNotEmpty() || source.password.isNotEmpty())return ""
        val path=if(source.encodedPath=="/combiner/i")source.queryParameter("img")?.removePrefix(cdn)?:return "" else source.encodedPath
        val (sport,number,ext)=head.matchEntire(path)?.destructured?:return ""
        if(id.isNotBlank() && number!=id)return ""
        return "$cdn/i/headshots/$sport/players/full/$number.$ext"
    }
    fun affiliation(o:JSONObject):String{
        val team=o.optJSONObject("team")?:return ""
        val direct=team.optString("id").takeIf{it.toLongOrNull()!=null}
        val ref=teamPath.find(team.optString("\$ref").substringBefore('?'))?.groupValues?.get(1)
        return if(direct!=null && ref!=null && direct!=ref)"conflict" else direct?:ref.orEmpty()
    }
    fun portrait(o:JSONObject,team:String=""):String{
        val id=o.optString("id")
        if(id.toLongOrNull()?.let{it>0}!=true || !o.optBoolean("active",true))return ""
        if(team.isNotEmpty() && affiliation(o).let{it.isNotEmpty() && it!=team})return ""
        val image=o.optJSONObject("headshot")
        val alt=image?.optString("alt").orEmpty()
        val name=o.optString("displayName")
        if(alt.isNotBlank() && name.isNotBlank() && !alt.trim().equals(name.trim(),true))return ""
        return original(image?.optString("href")?:o.optString("headshot"),id)
    }
    fun fighter(url:String,id:String):String{
        if(!FightArtworkPolicy.usable(url))return ""
        if(url.toHttpUrlOrNull()?.host!="a.espncdn.com")return url
        return original(url,id)
    }
    fun tier(edge:Int)=when{edge<=160->160;edge<=320->320;edge<=640->640;else->960}
    fun sample(longest:Int,target:Int):Int{
        var sample=1
        while(longest/sample>1024 || longest/(sample*2)>=target)sample*=2
        return sample
    }
}
