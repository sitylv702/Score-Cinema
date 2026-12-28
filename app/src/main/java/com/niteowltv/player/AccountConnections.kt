package com.niteowltv.player

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal data class AccountCounters(val maximum:Int?, val active:Int?, val simultaneousStreams:Int?=null) {
    companion object {
        fun parse(info:JSONObject):AccountCounters{
            fun number(key:String)=info.optString(key).trim().toIntOrNull()?.takeIf{it>=0}
            val streams=listOf("max_simultaneous_streams","max_concurrent_streams","max_streams")
                .mapNotNull(::number).filter{it>0}.minOrNull()
            return AccountCounters(number("max_connections")?.takeIf{it>0},number("active_cons"),streams)
        }
    }
}

/** Only derive a credentialed account request from the same provider's standard playlist endpoint. */
internal fun Source.accountSource():Source? {
    if(xtream)return this
    val address=url.toHttpUrlOrNull()?:return null
    if(address.pathSegments.lastOrNull()!="get.php")return null
    val account=address.queryParameter("username")?.takeIf{it.isNotBlank()}?:return null
    val secret=address.queryParameter("password")?.takeIf{it.isNotBlank()}?:return null
    val base=address.newBuilder().query(null).fragment(null).removePathSegment(address.pathSegments.lastIndex).build()
    return Source(base.toString(),account,secret)
}

internal fun Source.reservationKey():String{
    val account=accountSource()?:return sourceKey(this)
    val base=account.url.toHttpUrlOrNull()?.toString()?.trimEnd('/')?:account.url
    return sourceKey(Source(base,account.user))
}

// A local reservation represents an open stream, not a registered device.
internal val Source.multiWindowCap:Int get()=limit.takeIf{it>0}?:Int.MAX_VALUE

// Device counts and an ambiguous account-wide maximum are advisory. An explicit
// concurrent-stream limit or the owner's configured cap can be enforced locally.
// The provider always makes the final admission decision for every connection.
internal fun Source.playbackLimit(streams:Int?):Int=Feeds.connectionLimit(limit,streams?:0)
