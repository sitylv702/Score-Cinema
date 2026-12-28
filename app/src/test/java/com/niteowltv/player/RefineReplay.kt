package com.niteowltv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import org.json.JSONObject

/** Captured public provider facts only. Additional images are in the release replay directory. */
internal object RefineReplay {
    val at=GameCalendar.instant("2026-12-14T22:46:00Z")!!
    fun raw(k:String)=File("src/test/resources/refine",k).readText()
    val games by lazy{listOf("NBA","NFL").flatMap{league->
        Scoreboards.parse(league,raw(league.lowercase()+".json")).map{it.copy(verifiedAt=at)}
    }}
    fun doc(g:Match)=JSONObject(raw(g.league.lowercase()+"sum.json"))
    private val dir=File("build/refine-replay")
    val files by lazy{File(dir,"urls.tsv").takeIf{it.exists()}?.readLines()?.associate{
        it.substringBefore('\t') to File(dir,it.substringAfter('\t'))
    }.orEmpty()}
    @Suppress("UNCHECKED_CAST")
    fun logos():()->Unit{
        val logos=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(null) as LruCache<String,Bitmap>
        val prior=logos.snapshot()
        for((url,file) in files)if(file.extension=="png" && url.contains("teamlogos"))logos.put(url,BitmapFactory.decodeFile(file.path,
            BitmapFactory.Options().apply{inSampleSize=4}))
        return {logos.evictAll();prior.forEach{(key,b)->logos.put(key,b)}}
    }
}
