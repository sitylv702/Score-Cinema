package com.niteowltv.ondemand

import com.niteowltv.player.LinkMedia
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/** Loopback wire contract only. No renderer or media playback is asserted here. */
class LinkProtocolTest {
    @Test fun urlsAndFormats(){
        listOf("file:///sdcard/file","content://com.test/demo","https://user:password@example.org/movie",
            "http://127.0.0.1/stream","javascript:alert(1)").forEach{assertFalse(internetUrl(it))}
        assertTrue(internetUrl("https://example.org/live.m3u8?token=x"))
        assertEquals("application/x-mpegURL",mediaType(LinkMedia("https://example.org/f.m3u8?x=a.ts","Game",true)))
        assertEquals("video/mp2t",mediaType(LinkMedia("https://example.org/f.ts","Game",true)))
        assertEquals("video/mp4",mediaType(LinkMedia("https://example.org/f.mp4","Show",false)))
        assertEquals(3705000L,DlnaLink.millis(DlnaLink.time(3705900L)))
        assertTrue(DlnaLink.compatible("http-get:*:application/vnd.apple.mpegurl:*","application/x-mpegURL"))
        assertTrue(DlnaLink.compatible("http-get:*:video/mpeg:*","video/mp2t"))
        assertFalse(DlnaLink.compatible("http-get:*:audio/mpeg:*","video/mp4"))
        assertEquals(0L,DlnaLink.millis("NOT_IMPLEMENTED"))
    }
    @Test fun rejectsForeignControlsAndEntities(){
        assertTrue(runCatching{DlnaLink.checked("192.168.1.2","http://192.168.1.3/transport".toHttpUrl())}.isFailure)
        assertTrue(runCatching{DlnaLink.parse("<!DOCTYPE tv><tv/>".toByteArray())}.isFailure)
        assertEquals("12345678",LinkNetwork.code("000000bc614e"))
    }
    @Test fun transportOwnershipAndEscaping()=runBlocking{
        val server=ServerSocket().apply{bind(InetSocketAddress("127.0.0.1",0))}
        val current=AtomicReference("")
        val mode=AtomicReference("PLAYING")
        val commands=CopyOnWriteArrayList<String>()
        val address="https://example.invalid/channel.m3u8?id=27&channel=42"
        val sent=AtomicReference("")
        val worker=thread(isDaemon=true){
          while(!server.isClosed){
            val s=runCatching{server.accept()}.getOrNull()?:break
            s.use{x->
            x.soTimeout=5000
            val inputStream=x.getInputStream().buffered()
            fun line():String=buildString{
                while(length<8000){
                    val b=inputStream.read()
                    if(b<0 || b==10)break
                    if(b!=13)append(b.toChar())
                }
            }
            line()
            val headers=generateSequence{line().takeIf{it.isNotBlank()}}.associate{
                it.substringBefore(':').lowercase() to it.substringAfter(':').trim()
            }
            val op=headers["soapaction"]?.substringAfter('#')?.trim('"')
            val response=if(op==null){
                "<root xmlns='urn:schemas-upnp-org:device-1-0'><device><friendlyName>Contract</friendlyName><serviceList>"+
                    listOf("AVTransport","RenderingControl").joinToString(""){"<service><serviceType>urn:schemas-upnp-org:service:"+it+":1</serviceType><controlURL>/control</controlURL></service>"}+
                    "</serviceList></device></root>"
            }else{
                commands.add(op)
                val body=ByteArray(headers.getValue("content-length").toInt());java.io.DataInputStream(inputStream).readFully(body)
                val input=DlnaLink.parse(body)
                fun param(key:String)=input.getElementsByTagName(key).item(0).textContent
                val args=when(op){
                    "GetTransportInfo"->"<CurrentTransportState>"+mode.get()+"</CurrentTransportState>"
                    "GetPositionInfo"->"<RelTime>00:01:20</RelTime><TrackDuration>00:04:00</TrackDuration>"
                    "GetMediaInfo"->"<CurrentURI>"+DlnaLink.escape(current.get())+"</CurrentURI>"
                    "GetVolume"->"<CurrentVolume>27</CurrentVolume>"
                    "SetAVTransportURI"->{current.set(param("CurrentURI"));sent.set(param("CurrentURIMetaData"));""}
                    "Play"->{mode.set("PLAYING");""}
                    "Pause"->{mode.set("PAUSED_PLAYBACK");""}
                    "Stop"->{mode.set("STOPPED");""}
                    else->""
                }
                "<s:Envelope xmlns:s='http://schemas.xmlsoap.org/soap/envelope/'><s:Body><u:"+op+"Response xmlns:u='urn:test'>"+args+"</u:"+op+"Response></s:Body></s:Envelope>"
            }
            val bytes=response.toByteArray()
            x.getOutputStream().use{
                it.write(("HTTP/1.1 200 OK\r\nContent-Length: "+bytes.size+"\r\nConnection: close\r\n\r\n").toByteArray())
                it.write(bytes)
            }
           }
          }
        }
        try{
            val api=DlnaLink.read("127.0.0.1","http://127.0.0.1:"+server.localPort+"/device.xml")
            assertTrue(runCatching{api.idle()}.exceptionOrNull() is LinkBusy)
            assertFalse(commands.contains("Stop"))
            mode.set("NO_MEDIA_PRESENT")
            api.idle()
            api.load(LinkMedia(address,"Team 1 & Team 2",false,60000L),true)
            assertEquals(address,current.get())
            assertEquals("Team 1 & Team 2",DlnaLink.parse(sent.get().toByteArray()).getElementsByTagNameNS("*","title").item(0).textContent)
            assertEquals(80000L,api.status().pos)
            api.command("pause");api.command("play");api.command("volume",30)
            assertTrue(commands.containsAll(listOf("SetAVTransportURI","Play","Seek","SetVolume","Pause")))
            current.set("https://example.invalid/another")
            assertTrue(runCatching{api.command("stop")}.exceptionOrNull() is LinkChanged)
            assertFalse(commands.contains("Stop"))
            current.set(address);api.command("stop")
            assertEquals(1,commands.count{it=="Stop"})
        }finally{server.close();worker.join(2500)}
    }
}
