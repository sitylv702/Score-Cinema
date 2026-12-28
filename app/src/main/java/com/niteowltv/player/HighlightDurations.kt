package com.niteowltv.player

import android.content.Context
import kotlinx.coroutines.*
import okhttp3.Request
import org.jsoup.Jsoup
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Bounded public metadata lookup during the section refresh. */
internal class HighlightDurations(context:Context){
    private val prefs=context.getSharedPreferences("highlight-progress",0)
    companion object {
        private val http=Feeds.http.newBuilder().callTimeout(6,TimeUnit.SECONDS).build()
        fun parse(html:String,id:String):Int?{
            val doc=Jsoup.parse(html)
            val canonical=doc.selectFirst("link[rel=canonical]")?.attr("href").orEmpty()
            if(canonical!="https://www.youtube.com/watch?v=$id")return null
            val value=doc.selectFirst("meta[itemprop=duration]")?.attr("content")?:return null
            return runCatching{Duration.parse(value).seconds.toInt()}.getOrNull()?.takeIf{it in 1..86400}
        }
    }
    suspend fun fetch(h:Highlight){
        if(!HighlightCatalog.videoId.matches(h.id) || prefs.getInt("duration-"+h.id,0)>0)return
        val seconds=try{
            http.newCall(Request.Builder().url(h.watchUrl).build()).readCancellable{r->
                val src=r.body?.source()
                if(!r.isSuccessful || src==null)null else{
                    val cap=2L shl 20
                    src.request(cap)
                    parse(src.readUtf8(minOf(cap,src.buffer.size)),h.id)
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
        if(seconds!=null)prefs.edit().putInt("duration-"+h.id,seconds).apply()
    }
}
