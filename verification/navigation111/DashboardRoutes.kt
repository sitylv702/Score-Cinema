package com.niteowltv.player

import android.content.Intent
import android.view.View
import kotlinx.coroutines.cancel
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

/** This suite isolates navigation with data jobs stopped. SportsRouteTest runs with data jobs active. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardRoutes{
    @Test fun globalShortcuts(){
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java)
            .putExtra("mode","settings")).create().visible()
        val a=ctrl.get()
        a.scope.cancel()
        a.mode=SportsCenter.MODE
        a.root()
        a.openSportsCenter(0)
        try{
            val content=a.findViewById<View>(android.R.id.content)
            fun layout(){
                content.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
                content.layout(0,0,1920,1080)
            }
            fun item(tag:String)=requireNotNull(content.findViewWithTag<View>(tag)){tag}
            fun click(tag:String){
                val v=item(tag)
                check(v.isShown){"Hidden: $tag"}
                check(v.performClick());layout()
            }
            layout()
            val original=item("elite-sports")
            val tab=item("All Sports")
            fun landing(){
                check(item("elite-sports")===original && tab.isShown)
                check(!a.isFinishing && Shadows.shadowOf(a).peekNextStartedActivity()==null)
            }
            click("Command Center")
            click("dock-sports")
            landing()
            click("Game Day")
            check(item("elite-game-day").isShown)
            val center=PlayerActivity::class.java.getDeclaredField("sportsCenter").apply{isAccessible=true}.get(a) as SportsCenter
            center.goToLanding();layout();landing()
            click("All Sports")
            click("All Listings")
            check(!tab.isShown)
            click("Sports Channels")
            val channels=requireNotNull(Shadows.shadowOf(a).nextStartedActivity)
            check(channels.getStringExtra("mode")=="sports" && !channels.hasExtra("initial-sport"))
            center.goToLanding();layout();landing()
            click("Fight Night & PPV")
            val night=requireNotNull(Shadows.shadowOf(a).nextStartedActivity)
            check(night.getStringExtra("mode")=="fight" && night.getBooleanExtra("night-from-center",false))
            landing()
            for(fromCenter in listOf(true,false)){
                val page=Robolectric.buildActivity(PlayerActivity::class.java,
                    Intent(app,PlayerActivity::class.java).putExtra("mode","settings")
                        .putExtra("night-from-center",fromCenter)).create().visible()
                val host=page.get()
                host.scope.cancel()
                host.mode="fight"
                val view=EliteFightNight(host)
                host.setContentView(view)
                try{
                    view.resume()
                    check(view.findViewWithTag<View>("dock-sports").performClick())
                    check(host.isFinishing)
                    val target=Shadows.shadowOf(host).nextStartedActivity
                    if(fromCenter)check(target==null)
                    else check(target?.getStringExtra("mode")==SportsCenter.MODE)
                }finally{view.pause();page.destroy()}
            }
            println("ROUTE ${BuildConfig.FLAVOR} command dock, Game Day, listings browser and both Fight Night routes passed")
        }finally{ctrl.destroy()}
    }
}
