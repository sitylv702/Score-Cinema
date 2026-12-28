package com.niteowltv.player

import okhttp3.OkHttpClient
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.util.concurrent.TimeUnit

/** Public publisher links cannot point artwork requests at a local device or a private network. */
internal object FightPublicHttp {
    private fun publiclyRouted(a:InetAddress):Boolean{
        if(a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress)return false
        val bytes=a.address;val first=bytes[0].toInt() and 255
        if(bytes.size==16)return first and 0xe0==0x20
        val second=bytes[1].toInt() and 255
        return first in 1..223 && !(first==100 && second in 64..127) && !(first==198 && second in 18..19)
    }
    val client:OkHttpClient by lazy{
        fun routedThroughProxy(host:String):Boolean{
            val uri=java.net.URI("https",null,host,443,"/",null,null)
            val selector=ProxySelector.getDefault()?:return false
            return (selector.select(uri).orEmpty()+selector.select(java.net.URI("https://www.ufc.com/")).orEmpty()).any{proxy->
                val address=proxy.address() as? java.net.InetSocketAddress
                proxy.type()!=Proxy.Type.DIRECT && (address?.hostString.equals(host,true) || address?.address?.hostAddress==host)
            }
        }
        Feeds.http.newBuilder().followSslRedirects(false).callTimeout(8,TimeUnit.SECONDS)
            .dns(object:okhttp3.Dns{override fun lookup(hostname:String):List<InetAddress>{
                val addresses=okhttp3.Dns.SYSTEM.lookup(hostname)
                // OkHttp resolves an explicit proxy through the configured DNS too. Allow the
                // proxy's own transport endpoint; destination validation below still applies.
                if(addresses.isEmpty() || addresses.any{!publiclyRouted(it)} && !routedThroughProxy(hostname))
                    throw java.net.UnknownHostException("Publisher host is not public")
                return addresses
            }}).addNetworkInterceptor{chain->
                val url=chain.request().url
                val route=chain.connection()?.route()?:throw java.io.IOException("No publisher route")
                val host=url.host
                val literal=host.contains(':') || host.all{it.isDigit() || it=='.'}
                val privateName=!host.contains('.') && !host.contains(':') || host.endsWith(".local") || host.endsWith(".localhost") || host.endsWith(".internal")
                val direct=route.proxy.type()==Proxy.Type.DIRECT
                val wrongRoute=direct && route.socketAddress.address?.let{!publiclyRouted(it)}!=false
                if(!url.isHttps || url.port!=443 || url.username.isNotBlank() || url.password.isNotBlank() || privateName ||
                    wrongRoute || literal && !publiclyRouted(InetAddress.getByName(host)))throw java.io.IOException("Invalid publisher destination")
                chain.proceed(chain.request())
            }.build()
    }
}
