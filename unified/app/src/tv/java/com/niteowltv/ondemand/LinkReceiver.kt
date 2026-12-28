package com.niteowltv.ondemand

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.media3.common.Player
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.niteowltv.player.LinkClient
import com.niteowltv.player.LinkPicture
import kotlinx.coroutines.*
import java.io.*
import java.net.*
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLServerSocket
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONObject
import kotlin.coroutines.resume

internal class LinkPlatform(c:Context):LinkClient {
    override fun open(host:Activity,slot:Int){
        host.startActivity(Intent(host,LinkReceiver::class.java))
    }
}

/** Opt-in receiving window. Neither a background server nor a remotely launchable activity. */
class LinkReceiver:Activity(){
    private val scope=CoroutineScope(Dispatchers.Main.immediate+SupervisorJob())
    private lateinit var view:PlayerView
    private lateinit var label:TextView
    private var player:ExoPlayer?=null
    private var owner=""
    private var pin=""
    private var active=false
    private var stopped=false
    private var approval:AlertDialog?=null
    private val health=LinkPicture()
    private var lastHealth=0L
    @Volatile private var server:ServerSocket?=null
    @Volatile private var discovery:MulticastSocket?=null
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root=FrameLayout(this)
        view=PlayerView(this);root.addView(view,-1,-1)
        label=TextView(this).apply{gravity=Gravity.CENTER;textSize=22f;setTextColor(0xffe2e6ed.toInt());setBackgroundColor(0xff0e1014.toInt());text="SCORE CINEMA LINK\nPreparing private connection…"}
        root.addView(label,-1,-1);setContentView(root)
        scope.launch{
            try{withContext(Dispatchers.IO){listen()}}catch(e:CancellationException){throw e}
            catch(_:Exception){label.text="SCORE CINEMA LINK\nConnect to Wi-Fi or Ethernet and reopen this screen."}
        }
    }
    private suspend fun listen()=coroutineScope{
        val (net,addr)=LinkNetwork.lan(applicationContext)
        val key=HeldCertificate.Builder().commonName("SCORE CINEMA LINK").ecdsa256().duration(1,TimeUnit.DAYS).build()
        val hash=LinkNetwork.fingerprint(key.certificate)
        val ssl=HandshakeCertificates.Builder().heldCertificate(key).build().sslContext()
        val ss=ssl.serverSocketFactory.createServerSocket(0,3,addr) as SSLServerSocket
        ss.soTimeout=1200;server=ss
        try{
            withContext(Dispatchers.Main){
                pin=LinkNetwork.code(hash)
                label.text="SCORE CINEMA LINK\n\n"+Build.MODEL+"   •   "+pin+"\n\nOpen Cast in Score Cinema on your phone.\nApprove only if the codes match. Back closes the receiver."
            }
            val broadcast=launch{advertise(net,ss.localPort,hash)}
            while(isActive && !stopped){
                val s=try{ss.accept()}catch(_:SocketTimeoutException){continue}
                s.use{
                    if(!it.inetAddress.isSiteLocalAddress)return@use
                    it.soTimeout=4000
                    runCatching{
                        val q=JSONObject(DataInputStream(it.getInputStream()).readUTF())
                        val r=withContext(Dispatchers.Main){handle(q)}
                        DataOutputStream(it.getOutputStream()).apply{writeUTF(r.toString());flush()}
                    }
                }
            }
            broadcast.cancel()
        }finally{ss.close()}
    }
    private suspend fun advertise(net:NetworkInterface,port:Int,hash:String){
        val lock=LinkNetwork.lock(this)
        try{MulticastSocket(null).use{sock->
            discovery=sock;sock.reuseAddress=true;sock.bind(InetSocketAddress(1900));sock.soTimeout=1200
            sock.joinGroup(InetSocketAddress(LinkNetwork.SSDP,1900),net)
            val bytes=("HTTP/1.1 200 OK\r\nST: "+LinkNetwork.SERVICE+"\r\nLINK-CERT: "+hash+"\r\nLINK-PORT: "+port+"\r\nLINK-NAME: "+Build.MODEL.take(44)+"\r\n\r\n").toByteArray()
            val data=ByteArray(2048)
            while(currentCoroutineContext().isActive && !stopped){
                val p=DatagramPacket(data,data.size)
                try{sock.receive(p)}catch(_:SocketTimeoutException){continue}
                if(!p.address.isSiteLocalAddress || !String(data,0,p.length).startsWith("M-SEARCH ") || LinkNetwork.headers(p)["st"]!=LinkNetwork.SERVICE)continue
                sock.send(DatagramPacket(bytes,bytes.size,p.address,p.port))
            }
        }}finally{lock.release()}
    }
    private suspend fun approve()=withTimeoutOrNull(20000){
        suspendCancellableCoroutine<Boolean>{r->
            fun decide(v:Boolean){if(r.isActive)r.resume(v)}
            approval=AlertDialog.Builder(this@LinkReceiver).setTitle("SCORE CINEMA LINK   •   "+pin)
                .setMessage("Allow this phone to play here? Confirm the code matches your phone.")
                .setNegativeButton("Decline"){_,_->decide(false)}.setPositiveButton("Allow"){_,_->decide(true)}
                .setOnCancelListener{decide(false)}.show()
        }
    }==true
    private suspend fun handle(q:JSONObject):JSONObject{
        fun result(v:String)=JSONObject().put("state",v)
        val cmd=q.getString("cmd")
        val token=q.getString("session")
        if(isFinishing || stopped || token.length!=36)return result("changed")
        if(cmd=="pair"){
            if(owner.isNotEmpty() || !approve()){approval?.dismiss();return result("busy")}
            owner=token
            scope.launch{delay(20000);if(!active && owner==token)owner=""}
            return result("ready")
        }
        if(owner!=token)return result("changed")
        if(cmd=="stop"){
            owner="";active=false;view.player=null;player?.release();player=null
            label.visibility=View.VISIBLE
            return result("stopped")
        }
        if(cmd=="load"){
            val url=q.getString("url")
            if(URI(url).scheme !in setOf("http","https") || URI(url).host==null)return result("error")
            val p=player?:ExoPlayer.Builder(this).build().also{player=it;view.player=it}
            active=true;label.visibility=View.GONE
            health.reset();lastHealth=0L
            p.stop();p.setMediaItem(MediaItem.fromUri(url),q.optLong("pos").coerceAtLeast(0));p.prepare();p.play()
        }
        val p=player?:return result("changed")
        when(cmd){
            "play"->p.play()
            "pause"->p.pause()
            "volume"->p.volume=q.optLong("value").coerceIn(0,100)/100f
            "seek"->if(p.isCurrentMediaItemSeekable)p.seekTo(q.optLong("value").coerceAtLeast(0))
        }
        val frames=p.videoDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}
        val time=SystemClock.elapsedRealtime()
        var state=when{
            p.playerError!=null->"error"
            p.playbackState==Player.STATE_ENDED->"ended"
            !p.playWhenReady->"paused"
            p.isPlaying && (frames?:0)>1->"playing"
            else->"buffering"
        }
        if(state=="playing" && time-lastHealth>=550){
            lastHealth=time
            val audio=p.audioDecoderCounters?.let{it.ensureUpdated();it.renderedOutputBufferCount}
            if(health.black(view.videoSurfaceView,time) || health.frozen(time,false,frames,p.currentPosition)!=null ||
                health.audio(time,audio,p.volume>0,p.currentTracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_AUDIO)))state="error"
        }else if(state=="paused")health.reset()
        return result(state).put("pos",p.currentPosition).put("duration",if(p.isCurrentMediaItemSeekable)p.duration.coerceAtLeast(0) else 0)
            .put("volume",(p.volume*100).toInt())
    }
    override fun onStop(){
        stopped=true;scope.cancel();approval?.dismiss();discovery?.close();server?.close()
        view.player=null;player?.release();player=null;owner=""
        super.onStop();finish()
    }
}
