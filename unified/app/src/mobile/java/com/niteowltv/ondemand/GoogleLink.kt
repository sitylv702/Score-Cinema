package com.niteowltv.ondemand

import android.content.Context
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.*
import com.google.android.gms.cast.framework.*
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.api.PendingResult
import com.niteowltv.player.LinkMedia
import kotlinx.coroutines.*
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import org.json.JSONObject

class LinkCastOptions:OptionsProvider {
    override fun getCastOptions(context:Context)=CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setStopReceiverApplicationWhenEndingSession(false)
        .setResumeSavedSession(false).setEnableReconnectionService(true).build()
    override fun getAdditionalSessionProviders(context:Context):List<SessionProvider> = emptyList()
}
internal suspend fun googleScan(c:Context,found:(LinkTransport)->Unit){
    val ctx=withTimeout(10000){suspendCancellableCoroutine<CastContext>{r->
        CastContext.getSharedInstance(c,Dispatchers.IO.asExecutor())
            .addOnSuccessListener{if(r.isActive)r.resume(it)}
            .addOnFailureListener{if(r.isActive)r.resumeWithException(it)}
    }}
    val router=MediaRouter.getInstance(c)
    val selector=ctx.mergedSelector?:return
    fun add(route:MediaRouter.RouteInfo){
        val d=CastDevice.getFromBundle(route.extras)?:return
        if(route.isEnabled && route.matchesSelector(selector) && d.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT))
            found(GoogleLink(ctx,route,d))
    }
    val cb=object:MediaRouter.Callback(){
        override fun onRouteAdded(router:MediaRouter,r:MediaRouter.RouteInfo){add(r)}
        override fun onRouteChanged(router:MediaRouter,r:MediaRouter.RouteInfo){add(r)}
    }
    router.addCallback(selector,cb,MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
    try{router.routes.forEach(::add);delay(14000)}finally{router.removeCallback(cb)}
}
internal class GoogleLink(private val ctx:CastContext,private val route:MediaRouter.RouteInfo,
                          private val device:CastDevice):LinkTransport{
    override val name=route.name.toString()
    override val protocol="Google Cast"
    override val id="cast:"+device.deviceId
    private val token=UUID.randomUUID().toString()
    private var session:String?=null
    private var url=""
    private val manager get()=ctx.sessionManager
    private fun active():CastSession{
        val current=manager.currentCastSession?:throw java.io.IOException()
        if(current.sessionId!=session || current.castDevice?.deviceId!=device.deviceId)throw LinkChanged()
        if(!current.isConnected)throw java.io.IOException()
        return current
    }
    private fun client()=active().remoteMediaClient?:throw java.io.IOException()
    private suspend fun await(task:PendingResult<RemoteMediaClient.MediaChannelResult>){
        withTimeout(13000){
            suspendCancellableCoroutine<Unit>{r->
                task.setResultCallback{result->if(r.isActive){
                    if(result.status.isSuccess)r.resume(Unit) else r.resumeWithException(LinkUnsupported())
                }}
            }
        }
    }
    private fun requireOwn(r:RemoteMediaClient){
        val info=r.mediaInfo?:throw LinkChanged()
        if(url.isEmpty() || info.contentId!=url || info.customData?.optString("niteowl")!=token)throw LinkChanged()
    }
    override suspend fun idle(){
        if(manager.currentCastSession!=null || route.isSelected || !route.isEnabled ||
            route.connectionState!=MediaRouter.RouteInfo.CONNECTION_STATE_DISCONNECTED || !device.isOnLocalNetwork)throw LinkBusy()
        route.select()
        withTimeout(22000){
            while(true){
                delay(250)
                val s=manager.currentCastSession?:continue
                if(s.castDevice?.deviceId!=device.deviceId)throw LinkBusy()
                if(s.isConnected && s.sessionId!=null){session=s.sessionId;break}
            }
        }
        val r=client();await(r.requestStatus())
        if(r.mediaInfo!=null || r.isPlaying || r.isPaused || r.isBuffering)throw LinkBusy()
    }
    override suspend fun load(item:LinkMedia,first:Boolean){
        val r=client()
        if(!first)requireOwn(r) else if(r.mediaInfo!=null)throw LinkBusy()
        val info=MediaInfo.Builder(item.url).setContentType(mediaType(item))
            .setStreamType(if(item.live)MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setCustomData(JSONObject().put("niteowl",token))
            .setMetadata(MediaMetadata(MediaMetadata.MEDIA_TYPE_GENERIC).apply{putString(MediaMetadata.KEY_TITLE,item.title.take(150))}).build()
        val request=MediaLoadRequestData.Builder().setAutoplay(true).setMediaInfo(info)
        if(!item.live)request.setCurrentTime(item.position)
        await(r.load(request.build()));url=item.url
    }
    override suspend fun status():LinkStatus{
        val r=client();requireOwn(r)
        val state=when{
            r.isPlaying->"playing"
            r.isPaused->"paused"
            r.isBuffering->"buffering"
            r.idleReason==MediaStatus.IDLE_REASON_FINISHED->"ended"
            r.idleReason==MediaStatus.IDLE_REASON_ERROR->"error"
            else->"connecting"
        }
        return LinkStatus(state,r.approximateStreamPosition.coerceAtLeast(0),r.streamDuration.coerceAtLeast(0),
            active().volume.takeIf{it.isFinite() && it>=0}?.let{(it*100).toInt()})
    }
    override suspend fun command(action:String,value:Long){
        val r=client();requireOwn(r)
        when(action){
            "play"->await(r.play())
            "pause"->await(r.pause())
            "stop"->await(r.stop())
            "volume"->active().volume=value.coerceIn(0,100)/100.0
            "seek"->await(r.seek(MediaSeekOptions.Builder().setPosition(value).build()))
            else->throw LinkUnsupported()
        }
    }
    override fun close(){
        val s=manager.currentCastSession?:return
        if(session!=null && s?.sessionId==session && s.castDevice?.deviceId==device.deviceId && s.remoteMediaClient?.mediaInfo==null)
            manager.endCurrentSession(false)
    }
}
