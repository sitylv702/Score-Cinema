package com.niteowltv.ondemand

import com.niteowltv.player.LinkMedia
import java.net.URI
import android.content.Context
import kotlinx.coroutines.*
import java.net.*
import java.io.*
import java.security.cert.*
import javax.net.ssl.*
import org.json.JSONObject

internal class LinkChanged:Exception()
internal class LinkBusy:Exception()
internal class LinkUnsupported:Exception()
internal data class LinkStatus(val state:String,val pos:Long=0,val duration:Long=0,val volume:Int?=null)
internal interface LinkTransport {
    val name:String
    val id:String
    val protocol:String
    val note:String get()=""
    suspend fun idle()
    suspend fun load(item:LinkMedia,first:Boolean)
    suspend fun status():LinkStatus
    suspend fun command(action:String,value:Long=0)
    fun close(){}
}
internal fun internetUrl(value:String)=runCatching{
    val u=URI(value)
    u.scheme?.lowercase() in setOf("http","https") && !u.host.isNullOrEmpty() && u.userInfo==null &&
        u.host.lowercase() !in setOf("localhost","[::1]","0.0.0.0") && !u.host.startsWith("127.") &&
        !u.host.startsWith("169.254.") && value.length<16000
}.getOrDefault(false)
internal fun mediaType(item:LinkMedia):String{
    val path=item.url.substringBefore('?').lowercase()
    return when{
        path.endsWith(".m3u8")->"application/x-mpegURL"
        path.endsWith(".mpd")->"application/dash+xml"
        path.endsWith(".mkv")->"video/x-matroska"
        path.endsWith(".webm")->"video/webm"
        path.endsWith(".mp4") || path.endsWith(".m4v")->"video/mp4"
        path.endsWith(".ts") || item.live->"video/mp2t"
        else->"video/mp4"
    }
}
internal suspend fun discoverLink(c:Context,found:(LinkTransport)->Unit)=withContext(Dispatchers.IO){
    val (net,addr)=LinkNetwork.lan(c)
    val lock=LinkNetwork.lock(c)
    try{
        MulticastSocket(null).use{socket->
            socket.bind(InetSocketAddress(addr,0));socket.networkInterface=net;socket.timeToLive=2;socket.soTimeout=400
            val dest=InetAddress.getByName(LinkNetwork.SSDP)
            val seen=hashSetOf<String>()
            val readers=Dispatchers.IO.limitedParallelism(2)
            val start=System.nanoTime()
            for(kind in listOf("urn:schemas-upnp-org:device:MediaRenderer:1","urn:schemas-upnp-org:service:AVTransport:1",LinkNetwork.SERVICE)){
                val q=("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: "+kind+"\r\n\r\n").toByteArray()
                socket.send(DatagramPacket(q,q.size,dest,1900))
            }
            val bytes=ByteArray(8192)
            while(isActive && System.nanoTime()-start<5_500_000_000L && seen.size<20){
                val p=DatagramPacket(bytes,bytes.size)
                try{socket.receive(p)}catch(_:SocketTimeoutException){continue}
                if(!p.address.isSiteLocalAddress || !String(bytes,0,p.length).startsWith("HTTP/1.1 200"))continue
                val h=LinkNetwork.headers(p)
                val ip=p.address.hostAddress?:continue
                if(h["st"]==LinkNetwork.SERVICE){
                    val key=h["link-cert"]?:continue
                    val port=h["link-port"]?.toIntOrNull()?:continue
                    if(port !in 1024..65535 || !key.matches(Regex("[a-f0-9]{64}")) || !seen.add(ip+key))continue
                    withContext(Dispatchers.Main){found(NativeLink(ip,port,key,h["link-name"]?.take(44)?:"Android TV"))}
                }else{
                    val url=h["location"]?:continue
                    if(!seen.add(url))continue
                    launch(readers){
                        val tv=runCatching{DlnaLink.read(ip,url)}.getOrNull()?:return@launch
                        withContext(Dispatchers.Main){found(tv)}
                    }
                }
            }
        }
    }finally{lock.release()}
}
internal class NativeLink(private val ip:String,private val port:Int,private val hash:String,override val name:String):LinkTransport {
    override val protocol="Score Cinema LINK"
    override val id="link:"+ip
    override val note="Match code "+LinkNetwork.code(hash)+" on the TV, then approve there."
    private val session=java.util.UUID.randomUUID().toString()
    private val tls by lazy{
        val pin=object:X509TrustManager {
            override fun getAcceptedIssuers()=emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain:Array<X509Certificate>,authType:String){throw CertificateException()}
            override fun checkServerTrusted(chain:Array<X509Certificate>,authType:String){
                val cert=chain.firstOrNull()?:throw CertificateException()
                cert.checkValidity()
                if(LinkNetwork.fingerprint(cert)!=hash)throw CertificateException()
            }
        }
        SSLContext.getInstance("TLS").apply{init(null,arrayOf<TrustManager>(pin),null)}.socketFactory
    }
    private suspend fun send(q:JSONObject):LinkStatus=withContext(Dispatchers.IO){
        val r=Socket().use{s->
            s.connect(InetSocketAddress(ip,port),3000)
            tls.createSocket(s,ip,port,true).use{t->
                t.soTimeout=if(q.optString("cmd")=="pair")26000 else 4000
                DataOutputStream(t.getOutputStream()).apply{writeUTF(q.put("session",session).toString());flush()}
                JSONObject(DataInputStream(t.getInputStream()).readUTF())
            }
        }
        when(r.optString("state")){
            "busy"-> throw LinkBusy()
            "changed"->throw LinkChanged()
            else->LinkStatus(r.getString("state"),r.optLong("pos"),r.optLong("duration"),r.optInt("volume",100))
        }
    }
    override suspend fun idle(){if(send(JSONObject().put("cmd","pair")).state!="ready")throw LinkBusy()}
    override suspend fun load(item:LinkMedia,first:Boolean){
        val result=send(JSONObject().put("cmd","load").put("url",item.url).put("title",item.title.take(140)).put("pos",if(item.live)0 else item.position))
        if(result.state=="error")throw LinkUnsupported()
    }
    override suspend fun status()=send(JSONObject().put("cmd","status"))
    override suspend fun command(action:String,value:Long){send(JSONObject().put("cmd",action).put("value",value))}
}
