package com.niteowltv.player
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.*
import android.widget.*
import java.io.File
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlinx.coroutines.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeAndTuner{
 @Test fun collegePriorityAndSharedFallback()= runBlocking{
  val now=System.currentTimeMillis()
  val title="Oregon Ducks vs Washington Huskies"
  fun slot(k:String,g:String,n:String="Live Feed "+k)=Station(n,g,k,"https://example.invalid/"+k,streamId=k)
  val ordinary=slot("34","US | PPV Sports")
  val football=slot("35","US | NCAAF PPV")
  val basketball=slot("36","US - NCAA PPV")
  val pro=slot("37","US NBA League Pass")
  val network=slot("38","USA","ESPN HD")
  val names=mapOf("NCAA Football" to football,"NCAA Men" to basketball,"NCAA Women" to basketball,
      "NCAA Basketball" to basketball,"NBA" to pro,"NFL" to ordinary,"NHL" to ordinary)
  for((league,best) in names){
   val game=Match("test-"+league,league,now-600000,Side("Oregon Ducks","ORE"),Side("Washington Huskies","WASH"),"in","Live",listOf("ESPN"),verifiedAt=now)
   val stations=listOf(network,ordinary,best).distinct()
   val e=Show(game.start,now+600000,title,"Sports")
   val guide=stations.associate{it.key to listOf(e)}
   val tuner=EventTuner()
   val hits=tuner.feeds(game,tuner.gamePool(stations,guide),guide,now,true){if(it==ordinary.key)99 else 0}
   assertEquals(league,best,hits.first().station)
   assertEquals(best,EventPriority.day(hits.reversed(),league).first().station)
   assertTrue(EventPriority.firstTier(league,best))
   if(league.startsWith("NCAA")){
    assertFalse(EventPriority.firstTier(league,ordinary))
    assertEquals(ordinary,hits[1].station)
    val missing=guide-best.key
    assertEquals(listOf(best),tuner.lookups(game,stations,missing,now,ordinary))
    assertEquals(ordinary,tuner.feeds(game,stations,guide+(best.key to listOf(e.copy(title="Houston Cougars vs Kansas Jayhawks"))),now,true).first().station)
    assertEquals(ordinary,tuner.feeds(game,stations,missing,now,true).first().station)
    assertFalse(EventPriority.firstTier(league,best.copy(group="General",name=best.group)))
    assertFalse(EventPriority.firstTier(league,if(best==football)basketball else football))
    assertTrue(EventPriority.firstTier(league,best.copy(group=best.group.replace(" PPV","_P.P.V 01"))))
   }
   println(league+" matched "+hits.joinToString(" -> "){it.station.group})
  }
 }
 @Test fun masthead(){
  val phone=BuildConfig.FLAVOR=="mobile"
  val app=RuntimeEnvironment.getApplication()
  val configs=if(phone)listOf("w412dp-h892dp-port-xhdpi","w892dp-h412dp-land-xhdpi") else listOf("w960dp-h540dp-land-xhdpi","w960dp-h540dp-land-xxxhdpi")
  for(q in configs){
   RuntimeEnvironment.setQualifiers(q)
   DashboardArt.trim();Signature.init(app)
   val c=Robolectric.buildActivity(MainActivity::class.java).create().visible()
   val a=c.get()
   val home=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
   val m=a.resources.displayMetrics
   val w=m.widthPixels;val h=m.heightPixels
   val banner=home.findViewWithTag<HomeMasthead>("home-masthead")
   val strip=home.findViewWithTag<ViewGroup>("elite-branding")
   val rail=home.findViewWithTag<ScrollView>("elite-feed")
   val cards=listOf("live","sports","multi","demand","universe").map{home.findViewWithTag<View>("card-"+it)}
   assertTrue(home.mobile==phone)
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
   home.start(scope)
   val icons=listOf(R.drawable.zz_elite_stadium,R.drawable.zz_elite_tv_grid,R.drawable.zz_elite_broadcasts)
   fun artworkReady()=icons.map{DashboardArt.frame(banner,it)}.all{it!=null}
   home.weather.text="☀  Las Vegas, NV  61°F  Clear"
   fun draw(){
    home.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
    home.layout(0,0,w,h);home.viewTreeObserver.dispatchOnPreDraw()
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
   }
   draw()
   val portrait=w<h
   fun layer(word:Boolean)=DashboardArt.homeLayer(banner,word,portrait)
   for(pass in 0..800){Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    if(layer(true)!=null && layer(false)!=null && artworkReady() && pass>35)break
    Thread.sleep(12)}
   draw()
   assertTrue(artworkReady());assertEquals(w,banner.width);assertTrue(strip.top>=banner.bottom)
   assertTrue(rail.top>=strip.bottom);assertTrue(cards.all{it.width>0&&it.height==cards.first().height})
   assertTrue(cards.zipWithNext().all{(a,b)->a.right<=b.left})
   assertFalse(banner.isFocusable)
   assertTrue(listOf("notifications","settings","search").all{strip.findViewWithTag<View>(it).isFocusable})
   if(w==3840)assertEquals(3840,layer(false)!!.width)
   println("Home "+w+"x"+h+" layers "+layer(false)!!.width+" and "+layer(true)!!.width+" banner "+banner.height+" strip "+strip.height+" card "+cards.first().width+"x"+cards.first().height)
   val image=Bitmap.createBitmap(w,minOf(h,rail.top+home.px(if(phone)116 else 134)),Bitmap.Config.ARGB_8888)
   home.draw(Canvas(image))
   File(requireNotNull(System.getenv("D"))+"/render/Home-"+w+".png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
   image.recycle()
   home.stop();scope.cancel();c.destroy();DashboardArt.trim()
  }
 }
}
