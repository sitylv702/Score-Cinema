package com.niteowltv.player

import java.time.Instant
import java.time.ZoneId
import org.json.JSONArray

/** Immutable key art may warm the image cache only for a separately retrieved, currently scheduled event. */
internal class FightPosterSeed(raw:String){
    private val zone=ZoneId.of("America/Los_Angeles")
    private data class Identity(val title:String,val promotion:String,val group:String,val day:java.time.LocalDate)
    private val entries:Map<Identity,String> = buildMap{
        val rows=JSONArray(raw)
        val collisions=hashSetOf<Identity>()
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            val time=Instant.parse(row.getString("start")).atZone(zone).toLocalDate()
            val key=Identity(FightArtworkPolicy.name(row.getString("title")),FightArtworkPolicy.name(row.getString("promotion")),row.getString("group"),time)
            val file=row.getString("asset")
            if(!file.matches(Regex("[a-f0-9]{32}\\.webp")))continue
            if(containsKey(key) && this[key]!=file)collisions.add(key) else put(key,file)
        }
        collisions.forEach(::remove)
    }
    fun file(f:Fight,now:Long):String?{
        val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day=Instant.ofEpochMilli(f.start).atZone(zone).toLocalDate()
        if(f.state!="UPCOMING" && !f.state.endsWith("LIVE"))return null
        if(day<today.minusDays(if(f.state.endsWith("LIVE"))1 else 0) || day>today.plusDays(91))return null
        val title=FightArtworkPolicy.name(f.title)
        val main=f.card.firstOrNull{it.section.equals("Main event",true)}
        if(main!=null && title.contains(" vs ")){
            val tokens=title.split(' ').toSet()
            val names=listOf(main.a.name,main.b.name).map{FightArtworkPolicy.name(it).split(' ').filterNot{part->part in setOf("jr","sr","ii","iii")}}
            if(names.any{side->side.lastOrNull() !in tokens})return null
        }
        return entries[Identity(title,FightArtworkPolicy.name(f.promotion),FightPosters.group(f),day)]
    }
}
