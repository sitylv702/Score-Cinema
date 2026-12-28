package com.niteowltv.ondemand

import com.niteowltv.player.LinkMedia
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.*
import java.util.Locale

/** Accept only responses and control URLs on the address that sent the LAN advertisement. */
internal class DlnaLink private constructor(private val ip:String,override val name:String,private val services:Map<String,Pair<String,HttpUrl>>):LinkTransport{
    override val protocol="DLNA"
    override val id="upnp:"+ip
    private var uri=""
    private var volume:Int?=null
    private var playAt=0L
    private var pending=0L
    private var sink=""
    private var canSeek=true
    override val note get()=if("RenderingControl" in services)"AVTransport • TV volume" else "AVTransport"
    companion object {
        private val net by lazy{OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(3500,TimeUnit.MILLISECONDS).connectTimeout(1800,TimeUnit.MILLISECONDS).build()}
        internal fun checked(ip:String,url:HttpUrl):HttpUrl{
            require(url.host==ip && url.username.isEmpty() && url.password.isEmpty())
            return url
        }
        internal fun parse(data:ByteArray):Document{
            require(data.size<=384*1024)
            val s=data.toString(Charsets.UTF_8)
            require(!s.contains("<!DOCTYPE",true) && !s.contains("<!ENTITY",true) && 0.toChar() !in s)
            val builder=DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true;isExpandEntityReferences=false}.newDocumentBuilder()
            builder.setEntityResolver{_,_->throw IllegalArgumentException()}
            return builder.parse(org.xml.sax.InputSource(s.reader()))
        }
        private fun fetch(r:Request)=net.newCall(r).execute().use{response->
            if(!response.isSuccessful)throw LinkUnsupported()
            val source=requireNotNull(response.body).source()
            require(!source.request(384*1024L+1));parse(source.readByteArray())
        }
        private fun Element.text(key:String)=getElementsByTagNameNS("*",key).item(0)?.textContent?.trim().orEmpty()
        fun read(ip:String,location:String):DlnaLink{
            val url=checked(ip,location.toHttpUrl())
            val doc=fetch(Request.Builder().url(url).build()).documentElement
            val base=doc.text("URLBase").takeIf(String::isNotEmpty)?.let{checked(ip,it.toHttpUrl())}?:url
            val nodes=doc.getElementsByTagNameNS("*","service")
            val services=mutableMapOf<String,Pair<String,HttpUrl>>()
            for(i in 0 until nodes.length){
                val e=nodes.item(i) as Element
                val type=e.text("serviceType")
                if(!type.matches(Regex("urn:schemas-upnp-org:service:(AVTransport|RenderingControl|ConnectionManager):[0-9]+")))continue
                val path=e.text("controlURL");if(path.isBlank())continue
                services[type.split(':')[3]]=type to checked(ip,base.resolve(path)?:continue)
            }
            require("AVTransport" in services)
            return DlnaLink(ip,doc.text("friendlyName").take(52).ifBlank{ip},services)
        }
        internal fun compatible(sink:String,mime:String):Boolean{
            if(sink.isBlank())return true
            val entries=sink.split(',').map{it.trim().split(':',limit=4)}.filter{it.size>=3 && it[0].equals("http-get",true)}
            return entries.any{
                val offered=it[2].lowercase()
                offered=="*" || offered=="video/*" || offered==mime.lowercase() ||
                    mime.endsWith("mpegURL") && "mpegurl" in offered ||
                    mime=="video/mp2t" && offered in listOf("video/mpeg","video/vnd.dlna.mpeg-tts")
            }
        }
        internal fun escape(v:String)=v.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;")
        internal fun time(ms:Long)=String.format(Locale.ROOT,"%02d:%02d:%02d",ms/3600000,ms/60000%60,ms/1000%60)
        internal fun millis(t:String):Long{
            val v=t.substringBefore('.').split(':').map{it.toLongOrNull()?:return 0L}
            return if(v.size==3)(v[0]*3600+v[1]*60+v[2])*1000 else 0L
        }
    }
    private fun soap(action:String,args:String="",service:String="AVTransport"):Element{
        val (type,url)=services[service]?:throw LinkUnsupported()
        val body="""<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:ACTION xmlns:u="TYPE">""".replace("ACTION",action).replace("TYPE",type)+
            (if(service=="ConnectionManager")"" else "<InstanceID>0</InstanceID>")+args+"</u:"+action+"></s:Body></s:Envelope>"
        val reply=fetch(Request.Builder().url(url).header("SOAPACTION","\""+type+"#"+action+"\"")
            .post(body.toRequestBody("text/xml; charset=utf-8".toMediaType())).build()).documentElement
        if(reply.getElementsByTagNameNS("*",action+"Response").length==0)throw LinkUnsupported()
        return reply
    }
    private fun state()=soap("GetTransportInfo").text("CurrentTransportState")
    private fun onlyOurs(){
        if(uri.isEmpty() || soap("GetMediaInfo").text("CurrentURI")!=uri)throw LinkChanged()
    }
    private fun idleNow(){if(state() !in setOf("STOPPED","NO_MEDIA_PRESENT"))throw LinkBusy()}
    override suspend fun idle()=withContext(Dispatchers.IO){
        idleNow()
        sink=runCatching{soap("GetProtocolInfo",service="ConnectionManager").text("Sink")}.getOrDefault("")
        volume=runCatching{soap("GetVolume","<Channel>Master</Channel>","RenderingControl").text("CurrentVolume").toIntOrNull()}.getOrNull()
        Unit
    }
    override suspend fun load(item:LinkMedia,first:Boolean)=withContext(Dispatchers.IO){
        val mime=mediaType(item)
        if(!compatible(sink,mime))throw LinkUnsupported()
        if(first)idleNow() else{
            onlyOurs()
            if(state()!="STOPPED"){onlyOurs();soap("Stop")}
            idleNow()
        }
        val path=escape(item.url)
        val didl="""<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="1" parentID="0" restricted="1"><dc:title>"""+
            escape(item.title.take(150))+"</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo=\"http-get:*:"+mime+":*\">"+path+"</res></item></DIDL-Lite>"
        soap("SetAVTransportURI","<CurrentURI>"+path+"</CurrentURI><CurrentURIMetaData>"+escape(didl)+"</CurrentURIMetaData>")
        uri=item.url;onlyOurs()
        soap("Play","<Speed>1</Speed>")
        pending=if(item.live)0L else item.position;playAt=System.nanoTime()
    }
    override suspend fun status():LinkStatus=withContext(Dispatchers.IO){
        onlyOurs()
        val s=state()
        val position=if(s=="PLAYING" || s=="PAUSED_PLAYBACK")runCatching{soap("GetPositionInfo")}.getOrNull() else null
        if(pending>0L && s=="PLAYING" && position!=null){
            onlyOurs()
            runCatching{seek(pending)}.onFailure{canSeek=false};pending=0
        }
        val label=when(s){
            "PLAYING"->"playing"
            "PAUSED_PLAYBACK"->"paused"
            "TRANSITIONING"->"buffering"
            "STOPPED","NO_MEDIA_PRESENT"->if(System.nanoTime()-playAt<6000000000L)"buffering" else "ended"
            else->"error"
        }
        LinkStatus(label,millis(position?.text("RelTime").orEmpty()),if(canSeek)millis(position?.text("TrackDuration").orEmpty()) else 0,volume)
    }
    private fun seek(value:Long){soap("Seek","<Unit>REL_TIME</Unit><Target>"+time(value)+"</Target>")}
    override suspend fun command(action:String,value:Long)=withContext(Dispatchers.IO){
        onlyOurs()
        when(action){
            "stop"->{if(state()!="STOPPED"){onlyOurs();soap("Stop")};idleNow()}
            "play"->soap("Play","<Speed>1</Speed>")
            "pause"->soap("Pause")
            "seek"->seek(value)
            "volume"->{val v=value.coerceIn(0,100);soap("SetVolume","<Channel>Master</Channel><DesiredVolume>"+v+"</DesiredVolume>","RenderingControl");volume=v.toInt()}
            else->throw LinkUnsupported()
        }
        Unit
    }
}
