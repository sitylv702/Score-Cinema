package com.niteowltv.player

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Supplies the independent schedule used for matching the local test broadcast. */
internal class ScheduledFightFixture(ctx:Context,title:String,start:Long,live:Boolean):java.io.Closeable {
    private val file=File(ctx.cacheDir,"fight-ufc.json")
    private val previous=if(file.exists())file.readBytes() else null
    private val savedAt=file.lastModified()
    val id="UFC/900100"
    init{
        val timestamp=java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",java.util.Locale.US).apply{
            timeZone=java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date(start))
        val row=JSONObject().put("name",title).put("id","900100").put("date",timestamp)
            .put("status",JSONObject().put("type",JSONObject().put("state",if(live)"in" else "pre")))
        file.writeText(JSONObject().put("events",JSONArray().put(row)).toString())
    }
    override fun close(){if(previous==null)file.delete() else{file.writeBytes(previous);file.setLastModified(savedAt)}}
}
