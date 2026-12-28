@file:Suppress("DEPRECATION")
package com.niteowltv.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.ConnectivityManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.IOException
import java.net.*
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Offline screen captures with the release drawables and real Android views.
 * Run on TV twice (-Duhd=false, -Duhd=true) and once with the mobile flavor.
 * Header captures follow normal local bitmap decoding. First-frame timing
 * is checked separately by HomeLaunch. Native software rendering does not test
 * hardware compositing, physical launcher caches or device display characteristics.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrandSurfaces {
    private val app get()=RuntimeEnvironment.getApplication()
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val density get()=if(phone)3 else if(java.lang.Boolean.getBoolean("uhd"))4 else 2
    private val w get()=(if(phone)432 else 960)*density
    private val h get()=(if(phone)936 else 540)*density
    private val dir get()=File(System.getenv("D")?:"build","render/sports/"+BuildConfig.FLAVOR+"-"+w+"x"+h)
    private val main get()=Shadows.shadowOf(Looper.getMainLooper())
    private val prior=ProxySelector.getDefault()
    private val now=java.time.Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
    private val match=Match("NFL/1","NFL",now+3600000L,Side("Seattle Seahawks","SEA"),
        Side("Buffalo Bills","BUF"),"pre","Scheduled",emptyList())
    private val slate get()=listOf(match.asEvent(now))

    @Before fun offline(){
        ProxySelector.setDefault(object:ProxySelector(){
            override fun select(uri:URI):MutableList<Proxy> = throw UnknownHostException("Offline branding test")
            override fun connectFailed(uri:URI,sa:SocketAddress,ioe:IOException){}
        })
        if(phone)RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        else if(density==4)RuntimeEnvironment.setQualifiers("w960dp-h540dp-land-television-xxxhdpi")
        val network=requireNotNull(app.getSystemService(ConnectivityManager::class.java))
        Shadows.shadowOf(network).apply{
            setActiveNetworkInfo(null)
            clearAllNetworks()
            setDefaultNetworkActive(false)
        }
        check(network.activeNetwork==null && network.activeNetworkInfo==null)
        check(app.isHandheld()==phone)
        Signature.init(app)
        dir.mkdirs()
    }
    @After fun restore(){ ProxySelector.setDefault(prior) }

    private fun withHost(block:(PlayerActivity,SportsFollows)->Unit){
        val host=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        try{
            val a=host.get()
            val pins=SportsFollows(a,"brand-test")
            pins.saveLeagues(setOf("NFL"))
            pins.team("NFL",match.first,true)
            block(a,pins)
            check(a.player==null && a.tiles.isEmpty())
        }finally{host.destroy()}
    }
    private fun View.walk():Sequence<View> = sequence{
        yield(this@walk)
        if(this@walk is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).walk())
    }

    // Read the final composited pixels inside the logo slots, excluding surrounding text.
    private fun checkMetal(b:Bitmap,r:Rect,label:String){
        check(r.width()>0 && r.height()>0 && Rect(0,0,b.width,b.height).contains(r)){"$label outside capture $r"}
        var silver=0
        var purple=0
        val line=IntArray(r.width())
        for(y in r.top until r.bottom){
            b.getPixels(line,0,line.size,r.left,y,line.size,1)
            for(pixel in line){
                val red=(pixel shr 16) and 255
                val green=(pixel shr 8) and 255
                val blue=pixel and 255
                val low=minOf(red,green,blue)
                if(low>=135 && maxOf(red,green,blue)-low<38)silver++
                if(blue>105 && blue-green>40 && red-green>14)purple++
            }
        }
        println("BRAND $label $r silver=$silver purple=$purple")
        check(silver>=maxOf(4,r.width()*r.height()/1200)){"$label is blank or lacks silver detail"}
        check(purple<=maxOf(8,silver/6)){"$label contains purple artwork"}
    }
    private fun capture(v:ViewGroup,name:String,width:Int=w,height:Int=h,clip:Int=99*density){
        fun exact(n:Int)=View.MeasureSpec.makeMeasureSpec(n,View.MeasureSpec.EXACTLY)
        val image=Bitmap.createBitmap(width,minOf(height,clip),Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        // Drain the production single-thread decoder after drawing, without injecting art into the cache.
        val worker=DashboardArt.javaClass.getDeclaredField("worker").apply{isAccessible=true}
            .get(DashboardArt) as ThreadPoolExecutor
        try{
            repeat(3){pass->
                main.idle()
                v.measure(exact(width),exact(height))
                v.layout(0,0,width,height)
                v.viewTreeObserver.dispatchOnPreDraw()
                image.eraseColor(0)
                v.draw(canvas)
                if(pass<2)worker.submit(Runnable{}).get(12,TimeUnit.SECONDS)
            }
            File(dir,"$name.png").outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))}
            fun bounds(child:View)=Rect(0,0,child.width,child.height).also{v.offsetDescendantRectToMyCoords(child,it)}
            val visible=v.walk().filter{it.isShown && it.width>0 && it.height>0}.toList()
            if(name=="CommandCenter"){
                val director=v.findViewWithTag<View>("sports-card-5")
                check(director.contentDescription.toString().startsWith("SCORE CINEMA DIRECTOR"))
                val heading=director.walk().filterIsInstance<android.widget.TextView>()
                    .first{it.text.toString()=="SCORE CINEMA DIRECTOR"}
                val room=heading.width-heading.paddingLeft-heading.paddingRight
                check(heading.paint.measureText(heading.text.toString())<=room+1){"Director heading clipped on $name"}
            }
            for(view in visible){
                val labels=listOfNotNull(view.contentDescription,(view as? android.widget.TextView)?.text)
                check(labels.none{it.contains("niteowl",ignoreCase=true)}){"Stale visible branding on $name"}
            }
            when(name){
                "SportsCenter","LiveTV","SportsHighlights"->{
                    // Sports Center draws one full-width background and a narrow front masthead.
                    val slot=visible.filterIsInstance<EliteStadium>().minByOrNull{it.width}?:error("$name masthead missing")
                    check(slot.contentDescription=="Score Cinema"){"Unexpected header label on $name"}
                    val rect=bounds(slot)
                    val scale=minOf(slot.height/316f,slot.width/1060f)
                    fun x(source:Int)=rect.left+(source*scale).roundToInt()
                    checkMetal(image,Rect(x(24),rect.top,x(410),rect.bottom),"$name SC")
                    checkMetal(image,Rect(x(416),rect.top,x(1040),rect.bottom),"$name wordmark")
                }
                "Guide"->checkMetal(image,Rect(0,0,w/5,if(phone)h*74/1400 else h*106/865),name)
                "GameDay"->{
                    check(visible.any{it.contentDescription=="Score Cinema"}){"Unexpected Game Day brand"}
                    val rect=bounds(visible.filterIsInstance<DaySkyline>().single())
                    val split=rect.left+density*(if(phone)54 else 63)
                    val right=split+density*(if(phone)94 else 151)
                    val bottom=rect.top+38*density
                    checkMetal(image,Rect(rect.left,rect.top,split,bottom),"$name SC")
                    checkMetal(image,Rect(split,rect.top,right,bottom),"$name wordmark")
                }
                "MultiView","Settings","Menu"->{
                    val marks=visible.filter{it.tag=="platinum-mark"}
                    check(marks.isNotEmpty()){"$name has no visible platinum-mark"}
                    if(name=="MultiView")check(marks.size==visible.filterIsInstance<MultiBoard>().single().panes.size)
                    marks.forEachIndexed{i,mark->checkMetal(image,bounds(mark),"$name $i")}
                }
                else->{
                    val mark=visible.filterIsInstance<DashboardPicture>().minByOrNull{bounds(it).top}
                        ?:error("$name compact logo missing")
                    checkMetal(image,bounds(mark),name)
                }
            }
        }finally{image.recycle()}
    }

    private inner class Offline(a:PlayerActivity):DiscoveryData(a){
        override suspend fun board(l:String):JSONObject?=null
        override suspend fun rankings(l:String,year:String):RankBook?=null
        override suspend fun month(l:String,first:Long,last:Long)=listOf(match).filter{it.league==l && it.start in first..last}
        override suspend fun accepted(first:Long,last:Long,leagues:Set<String>)=emptyList<Match>()
        override suspend fun weeks(year:Int?)=emptyList<NflWeek>()
        override suspend fun results(week:NflWeek)=emptyList<Match>()
        override suspend fun teams(l:String)=if(l=="NFL")listOf(match.first,match.second) else emptyList()
        override suspend fun directory(l:String,accept:(List<Side>)->Unit)=accept(teams(l))
        override suspend fun team(c:Club):TeamPage?=null
        override suspend fun results(c:Club)=emptyList<Match>()
        override suspend fun stats(c:Club)=emptyList<String>()
        override suspend fun press(c:Club)=emptyList<SportsDesk.Headline>()
        override suspend fun headlines(l:String,now:Long)=emptyList<SportsDesk.Headline>()
        override suspend fun roster(c:Club)=emptyList<SportsDesk.Person>()
        override suspend fun videos(preferred:List<String>,now:Long,show:(List<Highlight>)->Unit)=show(emptyList())
    }

    @Test fun sportsCenter()=withHost{a,pins->
        val screen=EliteSportsDashboard(a,SportsCenter(a,0){},Offline(a)){now}
        a.setContentView(screen)
        try{
            screen.bind(slate,pins,false)
            capture(screen,"SportsCenter")
        }finally{screen.pause()}
    }

    @Test fun networkHeaders()=withHost{a,pins->
        val screen=NetworkScreen(a,SportsCenter(a,0){},Offline(a)){now}
        a.setContentView(screen)
        screen.bind(slate,pins,false)
        try{
            for((route,name) in listOf(NetworkScreen.HUB to "CommandCenter",0 to "MyTeams",
                    1 to "Standings",2 to "Scoreboard",3 to "SportsAlerts")){
                screen.open(route)
                capture(screen,name)
            }
        }finally{screen.clear()}
    }

    @Test fun gameDay()=withHost{a,pins->
        val data=object:DayData(a){
            override suspend fun insights(g:Match):DayInsights?=null
            override suspend fun art(url:String):Bitmap?=null
        }
        val playback=object:DayPlayback{
            override suspend fun resolve(g:Match):Broadcast?=null
            override fun open(b:Broadcast):Boolean=error("Unexpected playback")
            override fun volume(level:Float){}
            override fun stop(){}
        }
        val screen=EliteGameDay(a,SportsCenter(a,1){},data,playback){now}
        a.setContentView(screen)
        try{
            screen.bind(slate,pins,false,now)
            capture(screen,"GameDay")
        }finally{screen.pause()}
    }

    @Test fun fightNight()=withHost{a,_->
        val data=object:NightData(a){
            override fun now()=this@BrandSurfaces.now
            override suspend fun viewer()="brand-test"
            override suspend fun observe(send:(List<Fight>)->Unit)=send(emptyList())
            override suspend fun publishers(send:(String,List<Fight>)->Unit){}
            override suspend fun schedule()=emptyList<Fight>()
            override suspend fun stories()=emptyList<NightStory>()
            override suspend fun videos()=emptyList<Highlight>()
        }
        val screen=EliteFightNight(a,data)
        a.setContentView(screen)
        try{
            screen.resume()
            capture(screen,"FightNight")
            screen.destination(2)
            capture(screen,"PayPerView")
        }finally{screen.pause()}
    }

    @Test fun highlights(){
        // onCreate installs the complete gallery. Its online publisher refresh lives in onStart.
        val host=Robolectric.buildActivity(HighlightsActivity::class.java).create().visible()
        try{
            val root=host.get().window.decorView.findViewWithTag<ViewGroup>("elite-highlights")
            capture(requireNotNull(root),"SportsHighlights")
        }finally{host.destroy()}
    }

    @Test fun liveTV()=withHost{a,_->
        a.lineup=Lineup(listOf(Station("Local Sports","Sports","1","https://example.invalid/1")),"",1)
        a.guide()
        capture(a.page,"LiveTV",clip=65*density)
    }

    @Test fun settings()=withHost{a,_->
        a.settings()
        check(a.page.getChildAt(0) is SignatureSettings)
        capture(a.page,"Settings")
    }

    @Test fun menu()=withHost{a,_->
        Signature.menu(a){}
        main.idle()
        val dialog=requireNotNull(ShadowDialog.getLatestDialog())
        try{
            val content=requireNotNull(dialog.findViewById<ViewGroup>(android.R.id.content))
            val dock=content.getChildAt(0) as ViewGroup
            val spec=if(phone)View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST
            dock.measure(View.MeasureSpec.makeMeasureSpec(w,spec),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.AT_MOST))
            capture(dock,"Menu",dock.measuredWidth,dock.measuredHeight)
        }finally{dialog.dismiss()}
    }

    @Test fun multiView()=withHost{a,_->
        a.multi()
        capture(a.page,"MultiView",clip=h)
    }

    @Test fun guide()=withHost{a,_->
        val frame=GuideFrame(a)
        a.setContentView(frame)
        capture(frame,"Guide")
    }
    @Test fun launcherAndNotification(){
        val theme=app.resources.newTheme().apply{applyStyle(R.style.OwlLaunch,true)}
        val splash=android.util.TypedValue()
        check(theme.resolveAttribute(android.R.attr.windowSplashScreenAnimatedIcon,splash,true))
        check(splash.resourceId!=0)
        println("SYSTEM SPLASH "+app.resources.getResourceName(splash.resourceId))
        val size=108*density
        fun render(id:Int,label:String,x:Int=size,y:Int=size){
            val icon=requireNotNull(app.getDrawable(id))
            val pixels=Bitmap.createBitmap(x,y,Bitmap.Config.ARGB_8888)
            try{
                icon.setBounds(0,0,x,y)
                icon.draw(Canvas(pixels))
                checkMetal(pixels,Rect(0,0,x,y),label)
                File(dir,"$label.png").outputStream().use{check(pixels.compress(Bitmap.CompressFormat.PNG,100,it))}
            }finally{pixels.recycle()}
        }
        render(R.mipmap.platinum_owl,"Launcher")
        render(R.mipmap.platinum_round,"Round")
        render(R.drawable.platinum_tv,"TVBanner",320*density,180*density)
        render(splash.resourceId,"Splash",288*density,288*density)
        render(R.drawable.owl,"Notification",24*density,24*density)
    }
}
