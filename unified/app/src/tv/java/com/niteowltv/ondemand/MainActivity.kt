package com.niteowltv.ondemand

import com.niteowltv.player.Signature

import android.app.Activity
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.view.*
import android.webkit.*
import org.json.*
import java.io.*
import java.net.URI
import java.util.UUID
import java.util.concurrent.*

class MainActivity:Activity() {
    lateinit var web:WebView;lateinit var engine:Engine
    companion object { @Volatile private var receiversEnabled=false }
    private val pool=Executors.newFixedThreadPool(6){r->Thread(r,"niteowl-web").apply{isDaemon=true}}
    // Keep local navigation and source selection clear of long catalog requests.
    private val controls=Executors.newFixedThreadPool(4){r->Thread(r,"niteowl-ctrl").apply{isDaemon=true}}
    private data class ReadTask(val task:FutureTask<Unit>,val op:String,val token:String,val number:Int)
    private val reads=ConcurrentHashMap<String,ReadTask>()
    private val cancellableReads=setOf("catalogSnapshot","lineup","networks","profileState","addons","providers","playbackProviders","manifest","catalog","service","ranks","netflix","meta","airings","language","lookup","indexSearch","discovery","networkCatalog","providerIds","watchIds","enrich","watchExplore","mazeExplore","publicAnticipated","featuredSnapshot","featured","calendarSources","calendarRead","calendarPage","comingSources","comingRead","comingPage","traktCalendarRead","traktCalendarRefresh","traktStatus","traktRows","matchedSources","sources","officialVideos","nexusStatus","nexusNotices")
    private val localReads=setOf("catalogSnapshot","lineup","networks","profileState","addons","providers","playbackProviders","calendarSources","calendarRead","comingSources","comingRead","featuredSnapshot","indexSearch","traktCalendarRead","traktStatus","nexusStatus","nexusNotices")
    private val playbackReads=setOf("matchedSources","sources","officialVideos","meta")
    private val viewCacheOps=setOf("providerIds","mazeExplore","catalog","service","ranks","netflix","meta","airings","manifest","discovery","networkCatalog","lookup")
    private fun cancelReads(all:Boolean=false){
        for((id,read) in reads.entries)if(all||read.op !in playbackReads){
            if(reads.remove(id,read)){
                engine.cancelRequest(id);read.task.cancel(true)
                runOnUiThread{if(webAlive&&!isDestroyed&&!isFinishing&&pageSession.token==read.token)web.evaluateJavascript("window.onReply && window.onReply("+read.number+",{\"ok\":false,\"paused\":true,\"error\":\"Browsing paused; return to retry.\"})",null)}
            }
        }
    }
    private val pending=ConcurrentHashMap<String,JSONObject>()
    @Volatile private var pairInput:String?=null
    private data class PageSession(val token:String,val profile:String)
    @Volatile private lateinit var pageSession:PageSession
    @Volatile private var chosen=false
    private fun newSession()=PageSession(UUID.randomUUID().toString(),engine.db.profiles.active())
    @Synchronized private fun switchTo(id:String){
        require(!engine.playing){"Return from playback before switching profiles."}
        cancelReads(true);engine.db.profiles.select(id);chosen=true;pageSession=newSession();unlocked=false;pair.stop();pairInput=null;pending.clear()
        runOnUiThread{resumeId=0;resumeButton=-1;if(webAlive&&!isFinishing&&!isDestroyed)web.loadUrl("https://niteowl.invalid/index.html")}
    }
    private var unlocked=false
    @Volatile private var webAlive=false
    private var rendererRecovered=false
    @Volatile private var resumed=false
    private var recoveryPending=false
    private fun recoverRenderer(){
        if(webAlive||!resumed||isFinishing||isDestroyed||recoveryPending)return
        recoveryPending=true
        if(rendererRecovered)returnToTvHome()
        else {rendererRecovered=true;recreate()}
    }
    private var leavingForHome=false
    private fun returnToTvHome(){
        if(isFinishing||isDestroyed||leavingForHome)return
        leavingForHome=true
        startActivity(Intent().setClassName(this,"com.niteowltv.player.MainActivity").addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
    override fun onSaveInstanceState(outState:Bundle){
        super.onSaveInstanceState(outState);outState.putBoolean("niteowlRendererRecovered",rendererRecovered)
    }
    private val pin by lazy { PlaybackPin(engine.db) }
    private val pair=Pairing{url->pairInput=url;event("pairReceived",JSONObject())}
    override fun onCreate(state:Bundle?){Signature.init(this);setTheme(Signature.theme);super.onCreate(state)
        rendererRecovered=state?.getBoolean("niteowlRendererRecovered")?:false
        // The two receivers first become eligible after the owner opens this module.
        if (!receiversEnabled) {
            for (type in listOf(RefreshReceiver::class.java, ReleaseReminderReceiver::class.java)) {
                val component = ComponentName(this, type)
                if (packageManager.getComponentEnabledSetting(component) != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                    packageManager.setComponentEnabledSetting(component, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
            }
            receiversEnabled = true
        }
        engine=Engine.get(this);pageSession=newSession();window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if(BuildConfig.TELEVISION)window.decorView.systemUiVisibility=5894
        if(BuildConfig.DEBUG)WebView.setWebContentsDebuggingEnabled(true)
        starting=true
            setContentView(android.widget.TextView(this).apply{
                gravity=Gravity.CENTER;text="Opening On Demand…";textSize=18f
                setTextColor(Signature.white);setBackgroundColor(Signature.black)
            })
    }
    private var starting=false
    override fun onWindowFocusChanged(focused:Boolean){
        super.onWindowFocusChanged(focused)
        if(focused && starting)window.decorView.postOnAnimation{startWhenFocused()}
        if(!focused)resumeButton=-1 else if(resumeId!=0)focusResume()
    }
    private fun startWhenFocused(){
        if(!starting || !resumed || isDestroyed || isFinishing || leavingForHome || !hasWindowFocus())return
        starting=false
        openCinema()
        if(webAlive)resumeCinema()
    }
    private fun openCinema(){
        web=try{WebView(this)}catch(_:RuntimeException){
            // The native launcher stays usable if the system WebView provider is unavailable.
            android.widget.Toast.makeText(this,"Android WebView unavailable. Check its system update.",android.widget.Toast.LENGTH_LONG).show()
            finish();return
        };webAlive=true;web.setBackgroundColor(Signature.black)
        web.settings.apply{javaScriptEnabled=true;domStorageEnabled=true;allowFileAccess=false;allowContentAccess=false;setSupportMultipleWindows(false);mediaPlaybackRequiresUserGesture=true}
        if(Build.VERSION.SDK_INT>=26)web.settings.safeBrowsingEnabled=true
        web.webViewClient=object:WebViewClient(){
            override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean {
                // Never reuse a dead renderer or retry indefinitely. No credentials/URLs in logs.
                if(view!==web||!webAlive)return true
                webAlive=false;resumeId=0;resumeButton=-1
                android.util.Log.w("NiteOwlWebRenderer","On Demand renderer ended; crashed="+detail.didCrash()+"; retryUsed="+rendererRecovered)
                pageSession=pageSession.copy(token=UUID.randomUUID().toString())
                cancelReads(true);pending.clear();pair.stop();pairInput=null
                (view.parent as? ViewGroup)?.removeView(view)
                view.removeJavascriptInterface("Niteowl");view.destroy()
                // A background renderer loss must not interrupt a native movie player.
                window.decorView.post { recoverRenderer() }
                return true
            }
            override fun shouldOverrideUrlLoading(view:WebView,r:WebResourceRequest)=true
            private val imagePath=Regex("/(background|poster|logo)/(small|medium|large)/tt[0-9]+/img")
            override fun shouldInterceptRequest(view:WebView,r:WebResourceRequest):WebResourceResponse? {
                val u=r.url
                if (u.scheme=="http" || com.niteowltv.player.LiveVisibility.active && u.host!="niteowl.invalid")
                    return WebResourceResponse("text/plain","UTF-8",403,"Unavailable",emptyMap(),ByteArrayInputStream(ByteArray(0)))
                if(u.scheme=="https" && u.host=="images.metahub.space" && u.query==null &&
                    u.path.orEmpty().matches(imagePath)) {
                    var response:okhttp3.Response?=null
                    return try {
                        val request=okhttp3.Request.Builder().url(u.toString()).header("User-Agent","Mozilla/5.0").header("Accept","image/webp,image/jpeg,image/png,*/*").build()
                        response=engine.artClient.newCall(request).execute()
                        val body=response.body
                        if(!response.isSuccessful||body==null){
                            val code=response.code
                            response.close()
                            // Returning null sends a duplicate browser request for the same missing image.
                            if(code in 400..599)WebResourceResponse("text/plain","UTF-8",code,
                                "Artwork unavailable",emptyMap(),ByteArrayInputStream(ByteArray(0))) else null
                        }
                        else WebResourceResponse(body.contentType()?.toString()?.substringBefore(";")?:"image/jpeg",null,body.byteStream())
                    } catch(_:Exception){
                        runCatching{response?.close()}
                        // Do not issue a second browser GET when the first fetch was cancelled.
                        WebResourceResponse("text/plain","UTF-8",503,"Artwork unavailable",emptyMap(),ByteArrayInputStream(ByteArray(0)))
                    }
                }
                if(u.scheme!="https"||u.host!="niteowl.invalid")return null
                val path=u.path.orEmpty().trimStart('/');if(path.contains(".."))return null
                return try {
                    val mime=when(path.substringAfterLast('.')){"js"->"application/javascript";"css"->"text/css";"html"->"text/html";"json"->"application/json";"webp"->"image/webp";"png"->"image/png";"woff2"->"font/woff2";else->"application/octet-stream"}
                    val encoding=if(mime.startsWith("text")||mime.contains("javascript")||mime.contains("json"))"UTF-8" else null
                    WebResourceResponse(mime,encoding,200,"OK",mapOf("Cache-Control" to "public, max-age=3600"),assets.open(path))
                }catch(_:Exception){WebResourceResponse("text/plain","UTF-8",404,"Missing",emptyMap(),ByteArrayInputStream(ByteArray(0)))}
            }
        }
        web.addJavascriptInterface(Bridge(),"Niteowl")
        if(BuildConfig.TELEVISION){
            var ime=false
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(web){v,insets->
                val open=insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())
                if(ime && !open && webAlive)web.evaluateJavascript("window.onSearchDismissed && window.onSearchDismissed()",null)
                ime=open
                androidx.core.view.ViewCompat.onApplyWindowInsets(v,insets)
            }
            setContentView(web)
        } else {
            val frame=android.widget.FrameLayout(this)
            frame.setBackgroundColor(Signature.black)
            if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false)
            else window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            frame.addView(web)
            frame.setOnApplyWindowInsetsListener { view, i ->
                if(Build.VERSION.SDK_INT>=30){
                    val safe=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    view.setPadding(safe.left,safe.top,safe.right,safe.bottom)
                    WindowInsets.CONSUMED
                }else{
                    val cut=if(Build.VERSION.SDK_INT>=28)i.displayCutout else null
                    view.setPadding(maxOf(i.systemWindowInsetLeft,cut?.safeInsetLeft?:0),maxOf(i.systemWindowInsetTop,cut?.safeInsetTop?:0),maxOf(i.systemWindowInsetRight,cut?.safeInsetRight?:0),maxOf(i.systemWindowInsetBottom,cut?.safeInsetBottom?:0))
                    i.consumeSystemWindowInsets()
                }
            }
            setContentView(frame);frame.requestApplyInsets()
        }
        web.loadUrl("https://niteowl.invalid/index.html")
    }
    fun event(name:String,data:JSONObject){runOnUiThread{if(webAlive&&!isFinishing&&!isDestroyed)web.evaluateJavascript("window.onNativeEvent && window.onNativeEvent("+JSONObject.quote(name)+","+data.toString()+")",null)}}
    inner class Bridge {
        // Only the active profile's document may claim or release the TV remote.
        @JavascriptInterface fun resumeDialog(token:String,id:Int,open:Boolean){
            if(!BuildConfig.TELEVISION || token!=pageSession.token || id<=0)return
            runOnUiThread {
                if(!webAlive || isFinishing || isDestroyed || token!=pageSession.token)return@runOnUiThread
                if(open){
                    resumeId=id
                    resumeButton=-1
                    focusResume()
                }else if(resumeId==id){
                    resumeId=0
                    resumeButton=-1
                }
            }
        }
        @JavascriptInterface fun searchKeyboard(token:String,show:Boolean){
            if(!BuildConfig.TELEVISION || token!=pageSession.token)return
            runOnUiThread{
                if(!webAlive || !resumed || token!=pageSession.token)return@runOnUiThread
                val manager=getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                if(show)manager.showSoftInput(web,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                else manager.hideSoftInputFromWindow(web.windowToken,0)
            }
        }
        @JavascriptInterface fun tv()=BuildConfig.TELEVISION
        @JavascriptInterface fun homeEntry(token:String):String {
            val session=pageSession
            if(token!=session.token)return ""
            if(intent.hasExtra("elite-page")){
                val route=intent.getStringExtra("elite-page").orEmpty()
                intent.removeExtra("elite-page")
                if(engine.db.profiles.active()!=session.profile)return ""
                if(route in setOf("Continue Watching","Watchlist","Favorites","Viewing History","Episodes","Seasons","Profiles","Release Calendar"))
                    return obj("page" to route).toString()
                return ""
            }
            val requested=intent.getStringExtra("signature-profile")
            if(session.profile!=requested && !(requested=="local" && session.profile==Profiles.PRIMARY))return ""
            val item=intent.getStringExtra("signature-item")?:return ""
            intent.removeExtra("signature-item")
            return runCatching{
                if(engine.db.read("settings","pin")!=null || engine.db.profiles.active()!=session.profile)return ""
                obj("item" to JSONObject(item),"autoplay" to intent.getBooleanExtra("signature-resume",false)).toString()
            }.getOrDefault("")
        }
        @JavascriptInterface fun session()=pageSession.token
        @JavascriptInterface fun get(token:String,key:String):String{val bound=pageSession;if(token!=bound.token)return "";return engine.db.asProfile(bound.profile){runCatching{engine.db.read("ui",key)?.second?:""}.getOrDefault("")}}
        @JavascriptInterface fun set(token:String,key:String,value:String){val bound=pageSession;if(token==bound.token&&key.length<=160&&value.length<=4_000_000)engine.db.asProfile(bound.profile){engine.db.write("ui",key,value)}}
        @JavascriptInterface fun cached(key:String):String=runCatching{engine.db.read("cache:view",key.digest())?.let{obj("time" to it.first,"data" to JSONTokener(it.second).nextValue()).toString()}?:""}.getOrDefault("")
        @JavascriptInterface fun cancel(token:String,n:Int){
            if(token!=pageSession.token)return
            val id=token+":"+n
            reads.remove(id)?.let{engine.cancelRequest(id);it.task.cancel(true)}
        }
        @JavascriptInterface fun call(token:String,n:Int,op:String,args:String){
            val bound=pageSession;if(token!=bound.token)return
            val requestId=token+":"+n;val cancellable=op in cancellableReads
            if(!webAlive || cancellable && !resumed){
                reply(token,n,obj("ok" to false,"paused" to true,"error" to "Browsing paused"))
                return
            }
            val task=FutureTask<Unit> {
                try { engine.db.asProfile(bound.profile){
                    if(pageSession.token!=token||Thread.currentThread().isInterrupted)return@asProfile
                    if(cancellable && (!resumed || !webAlive))throw CancellationException()
                    val a=JSONObject(args)
                    val value=if(cancellable)engine.request(requestId,op !in localReads && op !in playbackReads){dispatch(op,a)}else dispatch(op,a)
                    if(Thread.currentThread().isInterrupted||pageSession.token!=token)return@asProfile
                    // Deliver the response before optional FTS indexing. Keep cache work
                    // on this same bounded worker so a slow write cannot block the UI.
                    if(cancellable && reads.remove(requestId)==null)return@asProfile
                    reply(bound.token,n,JSONObject().put("ok",true).put("value",value?:JSONObject.NULL))
                    if(pageSession.token==token && !Thread.currentThread().isInterrupted)runCatching{
                        if(op in viewCacheOps)a.optString("viewKey").takeIf{it.isNotBlank()}?.let{engine.db.write("cache:view",it.digest(),(value?:JSONObject.NULL).toString())}
                        if(op in setOf("catalog","service","lookup","discovery","networkCatalog") && value is JSONObject)engine.db.indexTitles(value.optJSONArray("items"))
                    }
                }}catch(t:Exception){
                    val ex=(t as? ExecutionException)?.cause?:t
                    val message=when {
                        ex is InterruptedException||ex is CancellationException->"Request canceled."
                        ex is java.net.UnknownHostException->"Network unavailable. Check your connection and try again."
                        ex is java.io.InterruptedIOException->"The provider took too long to respond."
                        ex.stackTrace.firstOrNull()?.className?.startsWith("com.niteowltv.ondemand")==true && ex.message?.contains("://")!=true && ex.message.orEmpty().length<150 -> ex.message
                        else->"The provider could not complete this request."
                    }
                    if(!cancellable||reads.remove(requestId)!=null)reply(bound.token,n,obj("ok" to false,"error" to (message?:"Request unavailable.")))
                }finally{reads.remove(requestId)}
            }
            if(cancellable)reads[requestId]=ReadTask(task,op,token,n)
            try { (if(!cancellable||op in localReads||op in playbackReads)controls else pool).execute(task) }
            catch(_:RejectedExecutionException){reads.remove(requestId);reply(token,n,obj("ok" to false,"error" to "Screen closed."))}
        }
        private fun reply(token:String,n:Int,result:JSONObject){
            val script="window.onReply("+n+","+result.toString()+")"
            runOnUiThread{if(webAlive&&!isDestroyed&&!isFinishing&&pageSession.token==token)web.evaluateJavascript(script,null)}
        }
    }
    private fun dispatch(op:String,a:JSONObject):Any? {
        val id=a.optString("id");val type=a.optString("type","movie");val force=a.optBoolean("force")
        return when(op){
            "notificationRoute"->{val open=intent.action=="com.niteowltv.ondemand.EPISODES"&&(intent.getStringExtra("profile")?:engine.db.profileId())==engine.db.profileId();if(open)intent.action=null;open}
            "episodeAlerts"->{val on=a.getBoolean("enabled");if(on&&!EpisodeAlerts.allowed(this)){runOnUiThread{requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),331)};"Permission requested"}else{engine.db.write("ui","episodeNotifications",if(on)"on" else "off");if(on)"Enabled" else "Disabled"}}
            "profileState"->engine.db.profiles.info().put("choose",!chosen&&(!engine.db.profiles.info().optBoolean("remember",true)||intent.getStringExtra("profile")?.let{it!=engine.db.profiles.active()}==true))
            "profileSwitch"->{switchTo(id);true}
            "profileAdd","profileEdit"->engine.db.profiles.edit(a,op=="profileAdd")
            "profileRemember"->{engine.db.profiles.remember(a.getBoolean("remember"));true}
            "profileDelete"->{require(a.optString("confirm")==id&&id.isNotBlank()&&!engine.playing);val active=id==engine.db.profiles.active()
                val reminders=engine.db.asProfile(id){ReleaseReminders.list(engine)}
                engine.db.profiles.delete(id);engine.retireProfile(id);ReleaseReminders.deleted(engine,id,reminders)
                if(active)switchTo(engine.db.profiles.active());true}
            "releaseNotification"->{val owner=intent.getStringExtra("profile");val day=if(intent.action==ReleaseReminders.OPEN&&(owner==null||owner==engine.db.profileId()))intent.getStringExtra("day") else null;if(day!=null)intent.action=null;day}
            "networks"->engine.networks.list
            // Use the existing profile-scoped local executor, never the WebView's sync bridge.
            "catalogSnapshot"->engine.db.read("cache:view",a.getString("key").digest())?.let{
                obj("time" to it.first,"data" to JSONTokener(it.second).nextValue())
            }
            "networkCatalog"->engine.networks.page(a)
            "featuredSnapshot"->engine.featured.snapshot()
            "featured"->engine.featured.refresh()
            "comingSources"->engine.comingSoon.sources()
            "comingRead"->engine.comingSoon.read(a)
            "comingPage"->engine.comingSoon.page(a)
            "calendarSources"->engine.calendar.sources()
            "calendarRead"->engine.calendar.read(a)
            "calendarPage"->engine.calendar.page(a)
            "releaseReminders"->ReleaseReminders.list(engine)
            "reminderSave"->{val result=ReleaseReminders.save(engine,a);if(Build.VERSION.SDK_INT>=33&&!EpisodeAlerts.allowed(this))runOnUiThread{requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),332)};result}
            "reminderRemove"->{ReleaseReminders.remove(engine,id);true}
            "watchExplore"->engine.providers.watchBrowse(a)
            "mazeExplore"->engine.calendar.explore(a)
            "publicAnticipated"->engine.trakt.anticipated(type=="series",a.optInt("page",1))
            "providers"->engine.providers.list()
            "providerSave"->{engine.providers.update(id,a);true}
            "providerTest"->engine.providers.test(id)
            "lookup"->engine.providers.search(a.getString("provider"),type,a.getString("query"),a.optInt("page",1))
            "indexSearch"->engine.db.findTitles(a.getString("query"),a.optInt("page",1))
            "discovery"->engine.providers.tmdbBrowse(a)
            "enrich"->engine.providers.enrich(type,id)
            "watchIds"->JSONArray(engine.cached("watch-sources-"+engine.providers.key("watchmode").digest(),"us-sub"){engine.providers.fetch("watchmode","sources/?regions=US&types=sub").toString()})
            "providerIds"->{val path="watch/providers/"+(if(type=="series")"tv" else "movie")+"?watch_region=US";JSONObject(engine.cached("tmdb-directory",path){engine.providers.fetch("tmdb",path).toString()}).getJSONArray("results")}
            "nexusToggle"->{
                if(a.optString("name")=="NATIVE_NOTIFICATIONS"&&a.optBoolean("enabled")&&Build.VERSION.SDK_INT>=33&&!EpisodeAlerts.allowed(this))
                    runOnUiThread{requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"),333)}
                engine.nexus.execute(engine.db.profileId(),op,a)
            }
            "nexusMaster","nexusStatus","nexusNotices","nexusQuiet","nexusFrequency",
            "nexusMonitored","nexusMarkRead","nexusMarkAll","nexusDismiss",
            "nexusClear","nexusReset","nexusNoticeRoute"->engine.nexus.execute(engine.db.profileId(),op,a)
            "nexusIncoming"->{val owner=intent.getStringExtra("nexus_profile")
                val note=if(owner==engine.db.profileId())engine.nexus.takeIntentNotice(owner,intent.getStringExtra("nexus_notice_id")) else null
                if(note!=null){intent.removeExtra("nexus_notice_id");intent.removeExtra("nexus_profile")};note?:JSONObject()}
            "traktCalendarRead"->engine.trakt.calendarRead(a)
            "traktCalendarRefresh"->engine.trakt.calendarRefresh(a)
            "traktStatus"->engine.trakt.status()
            "traktStart"->engine.trakt.start()
            "traktPoll"->engine.trakt.poll()
            "traktCancel"->{engine.trakt.cancel();true}
            "traktDisconnect"->{engine.trakt.disconnect();true}
            "traktSync"->engine.trakt.sync()
            "traktRows"->engine.trakt.records(a.getString("kind"))
            "traktRecord"->{engine.trakt.record(a.getString("action"),a.getJSONObject("item"));true}
            "pairKind"->synchronized(this){val v=pairInput.orEmpty();if(v.startsWith("{")){val p=JSONObject(v);obj("kind" to "provider","id" to p.getString("provider"),"label" to (PlaybackProviders.names[p.getString("provider")]?:engine.providers.def(p.getString("provider")).getString("label")))}else obj("kind" to "addon")}
            "pairSave"->synchronized(this){val v=JSONObject(pairInput?:error("Pairing expired."));pairInput=null;require(v.getString("provider")==id);if(id in PlaybackProviders.names)engine.mediaProviders.update(id,v.getJSONObject("fields"))else engine.providers.update(id,v.getJSONObject("fields"));true}
            "pairDiscard"->{pairInput=null;true}
            "pinSet"->{pin.set(a.getString("pin"));unlocked=false;true}
            "pinVerify"->pin.verify(a.getString("pin")).also{unlocked=it}
            "pinClear"->{pin.clear(a.getString("pin"));unlocked=false;true}
            "notices"->assets.open("notices/NOTICES.txt").bufferedReader().use{it.readText()}
            "license"->assets.open("notices/GPL-3.0.txt").bufferedReader().use{it.readText()}
            "lineup"->JSONObject(assets.open("services.json").bufferedReader().use{it.readText()})
            "addons"->engine.list()
            "manifest"->{val m=engine.manifest(id,force);obj("name" to m.optString("name"),"catalogs" to m.optJSONArray("catalogs"),"resources" to m.optJSONArray("resources"))}
            "catalog"->engine.catalog(a.optString("owner","cinema"),type,id,a.optJSONObject("extra")?:JSONObject(),force)
            "service"->{require(id in engine.codes){"Unknown streaming service."};engine.db.write("settings","lastService",id);engine.feeds.service(id,type,a.optInt("page",1),force)}
            "ranks"->engine.feeds.ranks(a.optString("service","all"),type,a.optString("period","today"),force)
            "netflix"->engine.feeds.netflix()
            "airings"->engine.feeds.airings(a.getString("day"))
            "meta"->when {id.startsWith("maze:")->{val m=engine.feeds.mazeMeta(id);val canonical=m.optString("playId").ifBlank{a.optString("playId")};if(canonical.matches(Regex("tt[0-9]+"))&&engine.providers.enabled("cinema"))runCatching{engine.meta("cinema",type,canonical)}.getOrNull()?.let{extra->for(k in listOf("background","logo","director","trailers","description"))if(!m.has(k)||m.optString(k).isBlank())extra.opt(k)?.let{m.put(k,it)}};m}; id.startsWith("watchmode:")||id.startsWith("tmdb:")->{val hint=a.optString("playId");if(hint.matches(Regex("tt[0-9]+"))&&engine.enabled("cinema"))runCatching{engine.meta("cinema",type,hint).put("playId",hint)}.getOrNull()?:run{val m=engine.providers.enrich(type,id);val canonical=m.optString("playId");if(canonical.startsWith("tt"))runCatching{engine.meta("cinema",type,canonical)}.getOrNull()?.let{v->for(k in v.keys())if(!m.has(k)||k=="videos")m.put(k,v.get(k))};m} else {val m=engine.providers.enrich(type,id);val canonical=m.optString("playId");if(canonical.startsWith("tt"))runCatching{engine.meta("cinema",type,canonical)}.getOrNull()?.let{v->for(k in v.keys())if(!m.has(k)||k=="videos")m.put(k,v.get(k))};m}};else->engine.meta(a.optString("owner"),type,id)}
            "language"->engine.language(a.optString("owner"),type,id)
            "testSourceTransport"->{val installed=arrayObjects(engine.list()).filter{!it.optBoolean("system")&&it.optBoolean("enabled")};val count=installed.count{a->runCatching{val m=engine.manifest(a.getString("id"),true);(m.clean("id")+" "+m.clean("name")).contains("aiostreams",true)&&engine.hasStream(a.getString("id"),"series")}.getOrDefault(false)};if(count>0)"Responding AIOStreams configurations: "+count+". Account entitlement is checked by the add-on." else "No enabled AIOStreams configuration returned a stream manifest."}
            "matchedSources"->engine.playback.find(a.getJSONObject("show"),a.optJSONObject("episode"),id,force)
            "playbackProviders"->engine.mediaProviders.list()
            "playbackSave"->{engine.mediaProviders.update(id,a);true}
            "playbackTest"->engine.mediaProviders.test(id)
            "officialVideos"->engine.mediaProviders.youtube(a.getJSONObject("show"),a.getJSONObject("episode"))
            "sources"->engine.playback.addon(a.getString("owner"),type,id,force)
            "check"->{val url=if(a.optBoolean("paired"))synchronized(this){val v=pairInput;pairInput=null;v?:error("Pairing session expired.")}else a.getString("url")
                val checked=engine.check(url);pending.clear();val key=UUID.randomUUID().toString();pending[key]=checked
                obj("ticket" to key,"label" to checked.optString("label"),"catalogs" to checked.optInt("catalogs"),"resources" to checked.optJSONArray("resources"))}
            "install"->engine.install(pending.remove(a.getString("ticket"))?:error("Confirm this manifest again."),a.optString("label"),a.optString("replace"))
            "addonChange"->{engine.change(id,a.getString("action"),a.optString("value"));true}
            "pair"->pair.start()
            "cancelPair"->{pair.stop();true}
            "clear"->{engine.clearCache();runOnUiThread{if(webAlive&&!isDestroyed)web.clearCache(true)};true}
            "refresh"->{engine.db.expire();true}
            "external"->{val link=a.getString("url");require(link.startsWith("https://"));runOnUiThread{openExternal(link)};true}
            "play"->{require(engine.db.read("settings","pin")==null||unlocked){"Unlock playback with your PIN."};val token=a.getString("token");val src=engine.sources[token]?:error("Refresh sources and try again.")
                if(src.external){runOnUiThread{openExternal(src.url)}}else{
                    engine.episodeQueue=a.optJSONArray("episodes")?:JSONArray();val ref=a.getString("entry");val item=a.getString("item");val start=a.optLong("start",0)
                    val profile=engine.db.profileId();runOnUiThread{if(profile==engine.db.profiles.active())startActivityForResult(Intent(this,CinemaPlayer::class.java).putExtra("profile",profile).putExtra("token",token).putExtra("entry",ref).putExtra("item",item).putExtra("position",start).putExtra("type",type).putExtra("media",id).putExtra("hasNext",a.optBoolean("hasNext")).putExtra("hasPrev",a.optBoolean("hasPrev")),71)}
                };true}
            "exit"->{runOnUiThread{if(BuildConfig.TELEVISION)returnToTvHome() else finish()};true}
            else->error("Unknown operation.")
        }
    }
    private fun openExternal(url:String){try{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}catch(_:Exception){event("notice",obj("message" to "No installed app can open this official link."))}}
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){super.onRequestPermissionsResult(requestCode,permissions,grantResults);if(requestCode==332){ReleaseReminders.worker.execute{ReleaseReminders.deliver(engine)};event("notice",obj("message" to if(EpisodeAlerts.allowed(this))"Release reminders enabled" else "Release reminders saved · notifications disabled"))};if(requestCode==331){val enabled=EpisodeAlerts.allowed(this);engine.db.write("ui","episodeNotifications",if(enabled)"on" else "off");event("notice",obj("message" to if(enabled)"Episode notifications enabled." else "Episode notifications disabled."))}}
    override fun onNewIntent(next:Intent){super.onNewIntent(next);setIntent(next)
        if(::web.isInitialized&&webAlive)web.evaluateJavascript("window.dispatchEvent(new Event('niteowl:nexus-notification'))",null)
    }
    override fun onStart(){super.onStart();NexusMasterGate.onDemandOpened(this)}
    override fun onResume(){super.onResume();NexusMasterGate.onDemandOpened(this);resumed=true
        if(starting){if(hasWindowFocus())window.decorView.postOnAnimation{startWhenFocused()};return}
        if(!webAlive){recoverRenderer();return}
        resumeCinema()
    }
    private fun resumeCinema(){
        if(NexusMasterGate.isOperational(this))controls.execute{if(resumed && NexusMasterGate.isOperational(this))runCatching{engine.nexus.ensureSchedule()}};web.onResume();if(resumeId!=0)focusResume();web.evaluateJavascript("window.dispatchEvent(new Event('niteowl:foreground'))",null);ReleaseReminders.worker.execute{ReleaseReminders.deliver(engine)};RefreshReceiver.foreground(this)}
    override fun onPause(){resumeButton=-1;resumed=false;NexusMasterGate.onDemandClosed(this,this);cancelReads(true);if(webAlive){web.evaluateJavascript("window.dispatchEvent(new Event('niteowl:background'))",null);web.onPause()};super.onPause()}
    // Android focus belongs to the WebView. While the resume choice is visible,
    // deliver D-pad actions to its buttons even if Chromium restored a page anchor.
    private var resumeId=0
    private var resumeButton=-1
    private var resumeDevice=-1
    private fun resumeCommand(command:String){
        if(!webAlive || resumeId==0 || !resumed || !hasWindowFocus())return
        web.evaluateJavascript("window.onResumeRemote && window.onResumeRemote("+resumeId+","+JSONObject.quote(command)+")",null)
    }
    private fun focusResume(){
        if(!webAlive || resumeId==0 || !resumed || !hasWindowFocus())return
        if(!web.hasFocus() && !web.requestFocus())web.requestFocusFromTouch()
        resumeCommand("focus")
    }
    private fun resumeKey(event:KeyEvent):Boolean{
        val code=event.keyCode
        val command=when(code){
            KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_UP->"ArrowLeft"
            KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_DOWN->"ArrowRight"
            KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_SPACE,KeyEvent.KEYCODE_BUTTON_A->"Enter"
            KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ESCAPE,KeyEvent.KEYCODE_BUTTON_B->"Escape"
            else->return false
        }
        val accept=resumeButton==code && resumeDevice==event.deviceId
        resumeButton=-1
        if(event.isCanceled || event.repeatCount!=0 || !hasWindowFocus() || !resumed)return true
        if(event.action==KeyEvent.ACTION_DOWN){
            if(command=="ArrowLeft" || command=="ArrowRight")resumeCommand(command)
            else{resumeButton=code;resumeDevice=event.deviceId}
        }else if(event.action==KeyEvent.ACTION_UP && accept)resumeCommand(command)
        return true
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if(resumeId!=0 && resumeKey(event))return true
        if(BuildConfig.TELEVISION && event.keyCode==KeyEvent.KEYCODE_BACK){
            if(event.action==KeyEvent.ACTION_UP && !event.isCanceled)onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onBackPressed(){
        if(!webAlive){returnToTvHome();return}
        if(BuildConfig.TELEVISION){
            web.evaluateJavascript("typeof window.goBack === 'function' ? window.goBack() : true"){v->if(webAlive&&v=="false")returnToTvHome()}
        }else web.evaluateJavascript("window.goBack ? window.goBack() : false"){v->if(v!="true")finish()}
    }
    override fun onActivityResult(request:Int,result:Int,data:Intent?){super.onActivityResult(request,result,data);if(request==71) event("player",obj("action" to data?.getStringExtra("action"),"entry" to data?.getStringExtra("entry")))}
    override fun onStop(){NexusMasterGate.onDemandClosed(this,this);super.onStop();cancelReads();pair.stop();pairInput=null}
    override fun onDestroy(){pair.stop();cancelReads(true);pool.shutdownNow();controls.shutdownNow();if(webAlive){webAlive=false;(web.parent as? ViewGroup)?.removeView(web);web.stopLoading();web.removeJavascriptInterface("Niteowl");web.destroy()};super.onDestroy()}
}
