package com.niteowltv.ondemand

import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.details.MetaDetailsParser
import org.junit.*
import java.io.File
import com.google.gson.Gson
import org.json.JSONObject

class ProviderM05Test {
    @Test fun parseCapturedPublicResponses(){
        val root=System.getenv("NITEOWL_CATALOG_CAPTURE")
        Assume.assumeTrue(!root.isNullOrEmpty())
        fun items(key:String)=HomeCatalogParser.parseCatalogResponse(File(root,"catalog-"+key+".json").readText()).also{
            Assert.assertTrue(it.items.isNotEmpty())
            println(key+" received="+it.rawItemCount+" parsed="+it.items.size)
        }.items
        val a=items("movie-top")
        val b=items("movie-top-skip=50")
        Assert.assertTrue(b.any{y->a.none{it.id==y.id}})
        Assert.assertTrue(items("series-top").all{it.type=="series"})
        Assert.assertTrue(items("movie-top-search=Heat").any{it.id=="tt0113277"})
        val raw=File(root,"meta-movie-tt0113277.json").readText()
        val meta=JSONObject(Gson().toJson(MetaDetailsParser.parse(raw)))
        Assert.assertEquals("Heat",meta.getString("name"))
    }
}
