package com.niteowltv.ondemand

import com.nuvio.app.features.home.HomeCatalogParser
import com.google.gson.Gson
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EliteReleaseCatalogTest {
    private val now=ReleaseDates.dayAt("2026-12-20",10)
    @Test fun filtersAndDedupe(){
        fun item(i:Int)=obj("name" to "Example $i","id" to "tt0000$i","type" to "movie","owner" to "service",
            "availability" to "prime-video","poster" to "https://images.justwatch.com/poster/123/s332/img",
            "releaseDate" to "2026-12-10","tmdb" to i)
        val data=listOf(item(1),item(2).put("releaseDate","2026-12-25"),item(3).put("available",false),
            item(4).put("poster",""),item(5).put("releaseDate","2026-11-31"),item(6).put("availability",""),
            item(7).put("owner","cinema"),item(8).put("adult",true),item(9).put("type","series"),
            item(10).put("releaseDate","2026-12-20T23:59:00Z"),item(11).put("releaseDate","2026-12-19"),
            item(12).put("tmdb",1),item(13).put("poster","https://other.invalid/1"),
            item(14).put("owner","tmdb").put("id","tmdb:14").put("availability","TMDB US streaming"))
        val result=EliteReleaseCatalog.select("p","movie",data,now)
        assertEquals(listOf("Example 11","Example 1","Example 14"),result.map{it.name})
        assertTrue(result.all{it.profile=="p" && !it.resume})
        assertEquals(24,EliteReleaseCatalog.select("p","movie",(1..80).map{item(it)},now).size)
    }
    @Test fun productParserWithServiceResponses(){
        val path=System.getenv("NITEOWL_M06_CAPTURE")
        org.junit.Assume.assumeTrue(!path.isNullOrEmpty())
        for(type in listOf("movie","series")){
            val all=listOf("" to "netflix","-amp" to "prime-video","-dnp" to "disney-plus").flatMap{(suffix,slug)->
                val raw=File(path,type+suffix+".json").readText()
                val map=arrayObjects(JSONObject(raw).getJSONArray("metas")).associateBy{it.optString("id")}
                HomeCatalogParser.parseCatalogResponse(raw).items.map{
                    val original=map.getValue(it.id)
                    JSONObject(Gson().toJson(it)).put("owner","service").put("availability",slug)
                        .put("releaseDate",original.optString("released","")).put("tmdb",original.optInt("moviedb_id"))
                }
            }
            val result=EliteReleaseCatalog.select("primary",type,all,now)
            println("M06-catalog type=$type parsed="+all.size+" selected="+result.size+" newest="+result.firstOrNull()?.meta)
            assertTrue(result.size>=8);assertEquals(result.size,result.distinctBy{it.identity}.size)
            assertTrue(result.zipWithNext().all{it.first.meta>=it.second.meta})
            assertTrue(result.all{it.meta<="2026-12-20" && it.artwork.startsWith("https://")})
        }
    }
}
