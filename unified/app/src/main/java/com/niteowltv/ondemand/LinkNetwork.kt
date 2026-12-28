package com.niteowltv.ondemand

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import java.net.*
import java.security.MessageDigest
import java.security.cert.X509Certificate

internal object LinkNetwork {
    const val SERVICE="urn:niteowltv:device:Link:1"
    const val SSDP="239.255.255.250"
    fun lan(c:Context):Pair<NetworkInterface,InetAddress>{
        val cm=c.getSystemService(ConnectivityManager::class.java)
        val info=requireNotNull(cm.getLinkProperties(cm.activeNetwork))
        val ip=info.linkAddresses.map{it.address}.first{it is Inet4Address && it.isSiteLocalAddress}
        return requireNotNull(NetworkInterface.getByInetAddress(ip)) to ip
    }
    fun lock(c:Context)=(c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createMulticastLock("NITEOWL LINK").apply{setReferenceCounted(false);acquire()}
    fun fingerprint(c:X509Certificate)=MessageDigest.getInstance("SHA-256").digest(c.encoded)
        .joinToString(""){"%02x".format(it.toInt() and 255)}
    fun code(hash:String)=(hash.take(12).toLong(16)%100000000L).toString().padStart(8,'0')
    fun headers(packet:DatagramPacket)=String(packet.data,packet.offset,packet.length,Charsets.UTF_8)
        .lineSequence().drop(1).filter{':' in it}.associate{it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()}
}
