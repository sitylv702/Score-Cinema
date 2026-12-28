package com.niteowltv.ondemand
import com.nuvio.app.features.home.HomeCatalogParser
import java.io.File
import org.json.JSONObject
import com.google.gson.Gson
import org.junit.Test
import org.junit.Assert.*

class Releases{
 @Test fun parsedProducts(){
  val gson=Gson()
  for((type,key) in listOf("movie" to "films","series" to "shows")){
    val raw=File(System.getenv("D")+"/feeds/$key").readText()
    val extra=arrayObjects(JSONObject(raw).getJSONArray("metas")).associateBy{it.getString("id")}
    val items=HomeCatalogParser.parseCatalogResponse(raw).items.map{
      val e=extra.getValue(it.id)
      JSONObject(gson.toJson(it)).put("availability","Cinemeta top").put("owner","cinema")
         .put("tmdb",e.optInt("moviedb_id")).put("releaseDate",e.optString("released",""))
    }
    val results=EliteReleaseCatalog.select("primary",type,items,System.currentTimeMillis())
    println("Catalog $type items="+items.size+" selected="+results.size+" first="+results.firstOrNull()?.meta)
    assertTrue(results.isNotEmpty())
    assertTrue(results.all{it.artwork.startsWith("https://") && it.meta.contains("★")})
    assertEquals(results.size,results.distinctBy{it.identity}.size)
  }
 }
}
