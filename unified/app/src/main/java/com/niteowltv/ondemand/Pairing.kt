package com.niteowltv.ondemand

import android.graphics.Bitmap
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import okhttp3.tls.HeldCertificate
import java.io.*
import java.net.*
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.net.ssl.*

class Pairing(private val received:(String)->Unit) {
    @Volatile private var listener:SSLServerSocket?=null
    fun stop(){val s=listener;listener=null;runCatching{s?.close()}}
    @Synchronized fun start():org.json.JSONObject {
        stop()
        val ip=NetworkInterface.getNetworkInterfaces().toList().filter{it.isUp&&!it.isLoopback}.flatMap{it.inetAddresses.toList()}.filterIsInstance<Inet4Address>().firstOrNull{it.isSiteLocalAddress}?:error("Connect the television and phone to the same private network.")
        val host=ip.hostAddress!!
        val secret=ByteArray(32).also(SecureRandom()::nextBytes)
        val token=Base64.encodeToString(secret,Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val cert=HeldCertificate.Builder().commonName("Score Cinema On Demand").addSubjectAlternativeName(host).duration(1,TimeUnit.DAYS).build()
        val key=KeyStore.getInstance(KeyStore.getDefaultType()).apply{load(null);setKeyEntry("pair",cert.keyPair.private,CharArray(0),arrayOf(cert.certificate))}
        val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply{init(key,CharArray(0))}
        val tls=SSLContext.getInstance("TLS").apply{init(km.keyManagers,null,SecureRandom())}
        val socket=tls.serverSocketFactory.createServerSocket(0,3,ip) as SSLServerSocket
        socket.enabledProtocols=socket.supportedProtocols.filter{it=="TLSv1.2"||it=="TLSv1.3"}.toTypedArray()
        listener=socket;socket.soTimeout=1500
        val origin="https://"+host+":"+socket.localPort
        val exp=System.currentTimeMillis()+300000
        Thread({
            try { while(listener===socket && System.currentTimeMillis()<exp){
                val peer=try{socket.accept()}catch(_:SocketTimeoutException){continue}
                try {peer.use{ client->
                    if(!client.inetAddress.isSiteLocalAddress)return@use
                    client.soTimeout=4000
                    val input=BufferedInputStream(client.getInputStream())
                    fun line():String {val out=ByteArrayOutputStream();while(out.size()<8192){val n=input.read();if(n==-1||n==10)break;if(n!=13)out.write(n)};return out.toString("US-ASCII")}
                    val req=line().split(" ");val headers=mutableMapOf<String,String>()
                    for(i in 0..40){val s=line();if(s.isEmpty())break;headers[s.substringBefore(":").lowercase()]=s.substringAfter(":").trim()}
                    fun reply(code:Int,body:String,mime:String="text/html; charset=utf-8"){
                        val bytes=body.toByteArray();val out=client.getOutputStream()
                        val head="HTTP/1.1 "+code+" "+(if(code==200)"OK" else "Rejected")+"\r\nContent-Type: "+mime+"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; frame-ancestors 'none'\r\nConnection: close\r\nContent-Length: "+bytes.size+"\r\n\r\n"
                        out.write(head.toByteArray());out.write(bytes);out.flush()
                    }
                    if(headers["host"]!=host+":"+socket.localPort){reply(403,"Invalid host");return@use}
                    when {
                        req.take(2)==listOf("GET","/")->reply(200,if(BuildConfig.PERSONAL_METADATA)PAGE else PAGE.replace("<option value=\"mdb\">MDBList · personal use</option>",""))
                        req.take(2)==listOf("POST","/send")->{
                            val size=headers["content-length"]?.toIntOrNull()?:0
                            if(size !in 1..32768){reply(400,"Invalid request size");return@use}
                            val bytes=ByteArray(size);DataInputStream(input).readFully(bytes)
                            if(headers["origin"]!=origin || !MessageDigest.isEqual(headers["x-pair"].orEmpty().toByteArray(),token.toByteArray()) || System.currentTimeMillis()>=exp){reply(403,"Expired or invalid session");return@use}
                            val url=bytes.toString(Charsets.UTF_8).trim()
                            val config=runCatching{val v=org.json.JSONObject(url);v.getString("kind")=="provider"&&v.getString("provider") in setOf("tmdb","omdb","tvdb","watchmode","justwatch","mdb","plex","jellyfin","youtube")&&(v.getString("provider")!="mdb"||BuildConfig.PERSONAL_METADATA)&&v.getJSONObject("fields").getString("key").length in 1..8192}.getOrDefault(false)
                            if(!config&&!url.startsWith("https://")&&!url.startsWith("stremio://")){reply(400,"Enter a configured HTTPS manifest URL");return@use}
                            reply(200,"Sent. Confirm on your television.","text/plain");if(listener===socket){stop();received(url)}
                        }
                        else->reply(404,"Page unavailable")
                    }
                }}catch(_:Exception){}
            }}catch(_:IOException){}finally{runCatching{socket.close()};if(listener===socket)listener=null}
        },"Niteowl phone pairing").apply{isDaemon=true;start()}
        val finger=MessageDigest.getInstance("SHA-256").digest(cert.certificate.encoded).joinToString(":"){"%02X".format(it)}
        return obj("qr" to qr(origin+"/#"+token),"expires" to exp,"fingerprint" to finger)
    }
    companion object {
        fun qr(url:String):String {
        val grid=QRCodeWriter().encode(url,BarcodeFormat.QR_CODE,360,360);val pixels=IntArray(360*360){n->if(grid.get(n%360,n/360))0xff100e17.toInt() else -1}
        val bitmap=Bitmap.createBitmap(pixels,360,360,Bitmap.Config.ARGB_8888);val bytes=ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes);bitmap.recycle()
            return "data:image/png;base64,"+Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP)
        }
        const val PAGE="""<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Add to Score Cinema</title><style>*{box-sizing:border-box}body{color:#f3eff7;background:#100c17;font:17px system-ui;padding:10vh 7vw;margin:auto;max-width:640px}h1{font-size:32px}label{display:block;margin:25px 0 10px}select,input,button{width:100%;border-radius:12px;padding:16px;font:inherit}select,input{background:#20172c;color:white;border:1px solid #645671}button{background:#edc77d;color:#1e1626;border:0;margin-top:16px;font-weight:700}small{color:#c7bad1}</style></head><body><small>SCORE CINEMA ON DEMAND</small><h1>Add to your television</h1><label for="kind">Configuration</label><select id="kind"><option value="addon">Add-on manifest URL</option><option value="tmdb">TMDB</option><option value="omdb">OMDb</option><option value="tvdb">TheTVDB</option><option value="watchmode">Watchmode</option><option value="mdb">MDBList · personal use</option><option value="justwatch">JustWatch partner token</option><option value="plex">Plex</option><option value="jellyfin">Jellyfin</option><option value="youtube">Official YouTube</option></select><input id="server" type="url" hidden placeholder="HTTPS server address"><label for="manifest">Manifest URL, API key or access token</label><input id="manifest" type="password"  autocapitalize="off" spellcheck="false" autocomplete="off" placeholder="Enter private value"><input type="password" id="pin" hidden placeholder="Optional subscriber PIN"><button id="send">Send to TV</button><p role="status" id="status"></p><script>const t=location.hash.slice(1);history.replaceState(null,'','/');const kind=document.getElementById('kind'),pin=document.getElementById('pin');const server=document.getElementById('server');kind.onchange=()=>{pin.hidden=kind.value!=='tvdb';server.hidden=!['plex','jellyfin'].includes(kind.value)};document.getElementById('send').onclick=async function(){let p=document.getElementById('status'),v=document.getElementById('manifest');this.disabled=true;try{let r=await fetch('/send',{method:'POST',headers:{'X-Pair':t,'Content-Type':'text/plain'},body:kind.value==='addon'?v.value.trim():JSON.stringify({kind:'provider',provider:kind.value,fields:{key:v.value.trim(),pin:pin.value,server:server.hidden?undefined:server.value.trim()}})});p.textContent=await r.text();if(r.ok){v.value='';pin.value='';v.disabled=true}else this.disabled=false}catch(e){p.textContent='Session closed. Scan a new code on your TV.'}};</script></body></html>"""
    }
}
