package com.niteowltv.player

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Parse and close the response on OkHttp's worker. Obsolete screen jobs close their sockets. */
internal suspend fun <T> Call.readCancellable(parse:(Response)->T):T=suspendCancellableCoroutine{result->
    result.invokeOnCancellation{cancel()}
    enqueue(object:Callback{
        override fun onFailure(call:Call,e:IOException){if(result.isActive)result.resumeWithException(e)}
        override fun onResponse(call:Call,response:Response){
            try{val value=response.use(parse);if(result.isActive)result.resume(value)}
            catch(e:Exception){if(result.isActive)result.resumeWithException(e)}
        }
    })
}
