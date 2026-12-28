package com.niteowltv.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull

/**
 * A saved subscription belongs to the application. Leaving Home unsubscribes its
 * views but does not abort the import being joined by Live TV or Game Day.
 * No Activity, credential on disk outside Vault, or partial playlist is retained.
 */
internal object ChannelStartup {
    private val workers=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private class Import {
        val result=CompletableDeferred<Lineup>()
        val page=MutableStateFlow<Lineup?>(null)
        val count=MutableStateFlow(0)
    }
    private val imports=HashMap<Source,Import>()

    // A real change of default network is a new opportunity, not a polling timer.
    // The initial callback for an already connected device is not a change.
    fun listen(ctx:Context,scope:CoroutineScope,retry:()->Unit):Job {
        val app=ctx.applicationContext
        return scope.launch(Dispatchers.IO){
            val cm=app.getSystemService(ConnectivityManager::class.java)?:return@launch
            var previous=runCatching{cm.activeNetwork}.getOrNull()
            val cb=object:ConnectivityManager.NetworkCallback(){
                override fun onLost(network:Network){if(previous==network)previous=null}
                override fun onAvailable(network:Network){
                    if(previous==network)return
                    previous=network
                    synchronized(imports){imports.entries.removeAll{it.value.result.isCancelled}}
                    launch(Dispatchers.Main.immediate){retry()}
                }
            }
            if(runCatching{cm.registerDefaultNetworkCallback(cb)}.isFailure)return@launch
            try{awaitCancellation()}finally{runCatching{cm.unregisterNetworkCallback(cb)}}
        }
    }

    suspend fun saved(ctx:Context,src:Source):Lineup? {
        Feeds.lastKnown(src)?.let{return it}
        val app=ctx.applicationContext
        return withContext(Dispatchers.IO){
            Feeds.lastKnown(src)?:PlaylistCache.forBrowse(app,src)?.let{Feeds.restore(src,it)}
        }
    }
    private fun retryable(error:Exception):Boolean =
        error is java.io.IOException && error !is javax.net.ssl.SSLException ||
            error.message in setOf("HTTP 502","HTTP 503","HTTP 504","HTTP 408")

    private fun begin(app:Context,src:Source):Import = synchronized(imports){
        imports[src]?.let{return it}
        val work=Import()
        imports[src]=work
        workers.launch {
            try {
                fun load()=Feeds.openLineup(src,progress={work.count.value=it},firstPage={work.page.value=it})
                val feed=try{load()}catch(e:Exception){
                    if(!retryable(e) || work.page.value!=null)throw e
                    // A single backoff on transient failure only. Never postpone a cache hit.
                    delay(500)
                    if(src !in Vault(app).get())throw e
                    load()
                }
                work.result.complete(feed)
                if(src in Vault(app).get())PlaylistCache.write(app,src,feed)
            }catch(e:Exception){
                // A section entered just after Home exhausted its retry must not start
                // the same failed request again. Explicit Connect bypasses this path.
                val transient=retryable(e)
                work.result.completeExceptionally(if(transient && e !is java.io.IOException)
                    java.io.IOException(e.message,e) else e)
                if(transient){
                    work.page.value=null
                    delay(5000)
                }
            }finally{synchronized(imports){if(imports[src]===work)imports.remove(src)}}
        }
        work
    }

    suspend fun fresh(ctx:Context,src:Source,progress:((Int)->Unit)?=null,
                      firstPage:(suspend (Lineup)->Unit)?=null):Lineup {
        Feeds.warm(src)?.let{return it}
        val work=begin(ctx.applicationContext,src)
        return coroutineScope {
            val count=progress?.let{notify->launch{work.count.collect{if(it>0)notify(it)}}}
            val first=firstPage?.let{show->launch{work.page.filterNotNull().collect{if(!work.result.isCompleted)show(it)}}}
            try{work.result.await()}finally{first?.cancel();count?.cancel()}
        }
    }

    suspend fun observe(ctx:Context,src:Source,show:suspend (Lineup)->Unit){
        val old=saved(ctx,src)
        if(old!=null)show(old)
        val feed=try{fresh(ctx,src)}catch(e:CancellationException){throw e}catch(_:Exception){return}
        if(old==null || old.channels!==feed.channels || old.guide!=feed.guide || old.limit!=feed.limit ||
            old.reported!=feed.reported || old.providerActive!=feed.providerActive ||
            old.simultaneousStreams!=feed.simultaneousStreams)show(feed)
    }
}
