package com.niteowltv.player

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.*
import android.webkit.*
import android.widget.*
import org.json.JSONArray

internal class HighlightPlayerActivity:Activity(){
    private val handler=Handler(Looper.getMainLooper())
    private var web:WebView?=null
    private var fullView:View?=null
    private var fullCallback:WebChromeClient.CustomViewCallback?=null
    private lateinit var status:TextView
    private lateinit var controls:LinearLayout
    private lateinit var toggle:Button
    private var dispatched=false
    private var playing=false
    private var active=false
    private lateinit var chrome:View
    private var tickCount=0
    private var position=0
    private var duration=0
    private lateinit var id:String
    private val prefs by lazy{getSharedPreferences("highlight-progress",0)}
    private fun js(code:String){web?.evaluateJavascript(code,null)}
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    private fun button(label:String,click:()->Unit)=Button(this).apply{
        text=label;isAllCaps=false;textSize=14f;setTextColor(Color.WHITE)
        background=liveShape(Signature.surface,Signature.edge);foreground=liveFocus()
        setPadding(dp(7),0,dp(7),0);minWidth=0;minimumWidth=0
        setOnClickListener{click()};controls.addView(this,-2,-1)
    }
    private fun fallback(){
        if(dispatched || isFinishing)return
        dispatched=true
        window.decorView.alpha=0f
        handler.removeCallbacks(poll)
        setResult(RESULT_FIRST_USER,Intent().putExtra("unavailableVideo",id))
        finish()
        overridePendingTransition(0,0)
    }
    internal fun playerError(code:Int){
        if(code==0 || dispatched || isFinishing)return
        if(code==101 || code==150)
            prefs.edit().putLong("restricted-"+id,System.currentTimeMillis()+RECHECK_MS).apply()
        fallback()
    }
    override fun onSaveInstanceState(out:Bundle){
        super.onSaveInstanceState(out)
        out.putBoolean("dispatched",dispatched)
    }
    override fun onCreate(saved:Bundle?){
        super.onCreate(saved);MobileNavigation.safeArea(this)
        id=intent.getStringExtra("id").orEmpty()
        if(!HighlightCatalog.videoId.matches(id)){finish();return}
        if(saved?.getBoolean("dispatched")==true){finish();return}
        if(prefs.getLong("restricted-"+id,0)>System.currentTimeMillis()){fallback();return}
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val root=LinearLayout(this).apply{orientation=1;setBackgroundColor(Color.BLACK)};setContentView(root);LinkButton.attach(this,window.decorView as? android.widget.FrameLayout)
        val frame=FrameLayout(this);root.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
        status=TextView(this).apply{setTextColor(Color.WHITE);gravity=Gravity.CENTER;text="" ;visibility=View.GONE}
        root.addView(status,-1,-2)
        controls=LinearLayout(this);val bar=HorizontalScrollView(this).apply{addView(controls);isHorizontalScrollBarEnabled=false}
        chrome=bar;bar.visibility=View.GONE
        root.addView(bar,-1,dp(45))
        toggle=button("Play / pause"){js("toggleVideo()")}
        button("−10 s"){seek(-10)};button("+10 s"){seek(10)}
        button("Back"){finish()}
        val w=try{WebView(this)}catch(_:RuntimeException){fallback();return}
        web=w
        w.setBackgroundColor(Color.BLACK)
        PictureOutput.guard(w)
        w.alpha=0f
        w.isFocusable=false
        w.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        w.setOnTouchListener{_,_->!playing}
        frame.addView(w,-1,-1)
        w.settings.apply{javaScriptEnabled=true;domStorageEnabled=true;allowFileAccess=false;allowContentAccess=false;mediaPlaybackRequiresUserGesture=false;javaScriptCanOpenWindowsAutomatically=false;setSupportMultipleWindows(true);mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW}
        w.webChromeClient=object:WebChromeClient(){
            override fun onShowCustomView(view:View,callback:CustomViewCallback){
                if(!playing || dispatched || fullView!=null){callback.onCustomViewHidden();return}
                PictureOutput.guard(view)
                fullView=view;fullCallback=callback
                (window.decorView as ViewGroup).addView(view,ViewGroup.LayoutParams(-1,-1))
                root.visibility=View.INVISIBLE;view.requestFocus()
            }
            override fun onHideCustomView(){leavePlayerFullscreen()}
        }
        w.webViewClient=object:WebViewClient(){
            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{
                if(web===view){
                    web=null;handler.removeCallbacksAndMessages(null)
                    (view.parent as? ViewGroup)?.removeView(view);view.destroy()
                    if(!isFinishing && !isDestroyed)fallback()
                }
                return true
            }
            // Keep navigation in the embedded player. Never hand links or custom schemes to Android.
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean =
                request.isForMainFrame || request.url.scheme!="https"
            @Deprecated("Legacy WebView callback")
            override fun shouldOverrideUrlLoading(view:WebView,url:String)=true
            override fun onReceivedError(view:WebView,request:WebResourceRequest,err:WebResourceError){
                if(request.isForMainFrame)fallback()
            }
        }
        val origin="https://"+packageName
        val start=prefs.getInt("position-"+id,0).coerceAtLeast(0)
        w.loadDataWithBaseURL(origin+"/",html(id,origin,start),"text/html","utf-8",null)
    }
    private fun leavePlayerFullscreen(){
        val view=fullView?:return
        fullView=null;(view.parent as? ViewGroup)?.removeView(view)
        findViewById<ViewGroup>(android.R.id.content).getChildAt(0)?.visibility=View.VISIBLE
        val cb=fullCallback;fullCallback=null;cb?.onCustomViewHidden();toggle.requestFocus()
    }
    override fun onBackPressed(){if(fullView!=null)leavePlayerFullscreen() else super.onBackPressed()}
    private fun seek(n:Int){js("moveVideo($n)")}
    internal fun playbackState(state:Int){
        if(state!=1 || playing || dispatched || isFinishing)return
        playing=true
        web?.apply{alpha=1f;isFocusable=true;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_AUTO}
        chrome.visibility=View.VISIBLE
        status.visibility=View.VISIBLE
        toggle.requestFocus()
    }
    private val poll=object:Runnable{
        override fun run(){
            if(!active || web==null)return
            tickCount++
            web?.evaluateJavascript("typeof snapshot==='function'?snapshot():null"){raw->
                if(!active || isFinishing)return@evaluateJavascript
                val v=runCatching{JSONArray(raw)}.getOrNull()
                val code=v?.optInt(4)?:0
                if(code!=0){playerError(code);return@evaluateJavascript}
                if(v?.optBoolean(0)==true && code==0){
                    val t=v.optInt(1);val d=v.optInt(2);val state=v.optInt(3)
                    playbackState(state)
                    if(d>0){
                        position=if(state==0)0 else t.coerceIn(0,d);duration=d
                        if(tickCount%5==0 || state==0)save()
                        status.text=intent.getStringExtra("title").orEmpty()+"   "+HighlightCatalog.duration(t)+" / "+HighlightCatalog.duration(d)
                    }else status.text=intent.getStringExtra("title")
                    toggle.text=if(state==1)"Pause" else "Play"
                }
                if(!playing && tickCount>=15)fallback()
            }
            handler.postDelayed(this,1000)
        }
    }
    private fun save(){
        if(duration<=0)return
        prefs.edit().putInt("position-"+id,position).putInt("duration-"+id,duration).putLong("seen-"+id,System.currentTimeMillis()).apply()
    }
    override fun onStart(){super.onStart();active=true;web?.onResume();handler.post(poll)}
    override fun onStop(){active=false;handler.removeCallbacks(poll);js("if(window.player&&player.pauseVideo)player.pauseVideo()");web?.onPause();save();super.onStop()}
    override fun onDestroy(){handler.removeCallbacksAndMessages(null);web?.let{(it.parent as? ViewGroup)?.removeView(it);it.stopLoading();it.destroy()};web=null;super.onDestroy()}
    override fun onKeyDown(code:Int,event:KeyEvent):Boolean=when(code){
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE->{js("toggleVideo()");true}
        KeyEvent.KEYCODE_MEDIA_PAUSE->{js("if(window.player)player.pauseVideo()");true}
        KeyEvent.KEYCODE_MEDIA_PLAY->{js("if(window.player)player.playVideo()");true}
        KeyEvent.KEYCODE_MEDIA_REWIND->{seek(-10);true}
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD->{seek(10);true}
        else->super.onKeyDown(code,event)
    }
    companion object{
        private const val RECHECK_MS=7L*24*60*60*1000
        internal fun html(id:String,origin:String,start:Int):String{
            require(HighlightCatalog.videoId.matches(id))
            return """<!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <style>html,body,#player{width:100%;height:100%;margin:0;background:#000}</style></head><body>
            <div id="player"></div><script>
            var player,ready=false,err=0;
            function onYouTubeIframeAPIReady(){player=new YT.Player('player',{width:'100%',height:'100%',videoId:'$id',
            playerVars:{controls:1,playsinline:1,fs:1,start:$start,origin:'$origin'},
            events:{onReady:function(e){ready=true;e.target.playVideo()},onError:function(e){document.body.style.opacity="0";err=e.data||1}}})}
            function snapshot(){if(err)return [false,0,0,-1,err];return [ready,ready?Math.floor(player.getCurrentTime()||0):0,ready?Math.floor(player.getDuration()||0):0,ready?player.getPlayerState():-1,err]}
            function toggleVideo(){if(ready){if(player.getPlayerState()==1)player.pauseVideo();else player.playVideo()}}
            function moveVideo(n){if(ready && player.getDuration()>0)player.seekTo(Math.max(0,Math.min(player.getDuration(),player.getCurrentTime()+n)),true)}
            </script><script src="https://www.youtube.com/iframe_api"></script></body></html>"""
        }
    }
}
