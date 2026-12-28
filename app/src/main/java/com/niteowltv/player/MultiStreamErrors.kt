package com.niteowltv.player

import androidx.media3.common.C
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

internal class MultiStreamErrors: DefaultLoadErrorHandlingPolicy() {
    companion object {
        fun response(error:Throwable)=generateSequence(error){it.cause}.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        fun status(error:Throwable)=response(error)?.responseCode
        // Media3 forwards the load exception as the cause of the eventual player error.
        // A weak key keeps the resource type available without retaining stream addresses.
        private val loadTypes=java.util.Collections.synchronizedMap(java.util.WeakHashMap<HttpDataSource.InvalidResponseCodeException,Int>())
        fun hlsSegment(failure:HttpDataSource.InvalidResponseCodeException,stream:String,hls:Boolean):Boolean {
            val uri=failure.dataSpec.uri
            if(!hls || uri.toString()==stream)return false
            return when(loadTypes[failure]){
                C.DATA_TYPE_MEDIA,C.DATA_TYPE_MEDIA_INITIALIZATION->true
                null->!uri.lastPathSegment.orEmpty().endsWith(".m3u8",true)
                else->false
            }
        }
        fun retryAfterMs(headers:Map<String,List<String>>,now:Long):Long {
            val raw=headers.entries.firstOrNull{it.key.equals("Retry-After",true)}?.value?.firstOrNull()?.trim()?:return 0
            raw.toLongOrNull()?.let{return it.coerceIn(0,Long.MAX_VALUE/1000)*1000}
            return runCatching{
                java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",java.util.Locale.US).apply{
                    timeZone=java.util.TimeZone.getTimeZone("GMT");isLenient=false
                }.parse(raw)?.time?.minus(now)?.coerceAtLeast(0)?:0
            }.getOrDefault(0)
        }
        fun describe(error:androidx.media3.common.PlaybackException):String{
            status(error)?.let{return "Provider HTTP $it"}
            return when(error.errorCode){
                in 2000..2999->"Network or input failure"
                in 4000..4999->"Decoder failure"
                else->"Playback failure"
            }+" ("+error.errorCode+")"
        }
        fun terminal(status:Int) = status in 400..499 && status!=408 || status==509
    }
    override fun getMinimumLoadableRetryCount(dataType:Int):Int = 2
    override fun getRetryDelayMsFor(info:LoadErrorHandlingPolicy.LoadErrorInfo):Long {
        val failure=response(info.exception)
        if(failure?.responseCode==404)loadTypes[failure]=info.mediaLoadData.dataType
        val status=failure?.responseCode
        return if(status!=null && (status==503 || terminal(status))) C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }
}
