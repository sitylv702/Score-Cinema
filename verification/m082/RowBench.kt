package com.niteowltv.player
import android.graphics.*
import android.view.*
import android.widget.*
import android.os.Looper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import kotlinx.coroutines.*
import java.util.concurrent.TimeUnit
import java.io.File
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
class RowBench {
 @Test fun exercise(){
   val main=Shadows.shadowOf(Looper.getMainLooper())
   fun now()=System.nanoTime()/1000L
   fun heap():Long{System.gc();Thread.sleep(70);val r=Runtime.getRuntime();return (r.totalMemory()-r.freeMemory())/1024}
   val t=now()
   val ac=Robolectric.buildActivity(MainActivity::class.java).create().visible()
   val home=ac.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
   fun layout(){
    home.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
    home.layout(0,0,1920,1080)
   }
   layout();main.idle()
   println("METRIC first_create_layout_us="+(now()-t))
   val times=ArrayList<Long>()
   val buttons=home.buttons.values.toList()
   repeat(64){val b=buttons[it%buttons.size];val begin=now();if(b.requestFocus()&&it>=8)times.add(now()-begin)}
   if(times.isNotEmpty())println("METRIC focus_us="+times.sorted()[times.size/2])
   val feed=File(requireNotNull(System.getenv("D")),"feeds")
   val decoded=mapOf("movie" to BitmapFactory.decodeFile(File(feed,"films-medium").path)!!,"series" to BitmapFactory.decodeFile(File(feed,"shows-medium").path)!!)
   val catalogs=mapOf("movie" to "films","series" to "shows").mapValues{(kind,file)->
     val rows=JSONObject(File(feed,file).readText()).getJSONArray("metas")
     (0 until 8).map{
       val row=rows.getJSONObject(it)
       CinemaTitle(row.getString("name"),if(kind=="movie")"New Movies" else "New Shows","", "https://fixture.invalid/$kind/$it","local","{}",false,0f,"$kind-$it")
     }
   }
   home.viewer="local"
   val releases=home.findViewWithTag<EliteReleases>("elite-releases")
   val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
   val memory=heap()
   repeat(8){pass->
    val cached=pass%2==1
    val source=object:EliteReleaseSource{
       override fun releases(profile:String,type:String):List<CinemaTitle>{
         if(!cached)Thread.sleep(if(type=="movie")80L else 120L)
         return catalogs.getValue(type)
       }
    }
    if(!cached)DashboardArt.trim()
    val rows=listOf("movie","series").map{home.findViewWithTag<LinearLayout>("releases-"+it).getChildAt(1) as HorizontalScrollView}
    val elapsed=LongArray(4)
    var begin=0L
    rows.forEachIndexed{i,r->
     (r.getChildAt(0) as ViewGroup).setOnHierarchyChangeListener(object:ViewGroup.OnHierarchyChangeListener{
      override fun onChildViewRemoved(parent:View,child:View){}
      override fun onChildViewAdded(parent:View,child:View){
       when((parent as ViewGroup).childCount){
        1->elapsed[i]=now()-begin
        5->elapsed[i+2]=now()-begin
       }
      }
     })
    }
    begin=now()
    releases.start(scope,"local",source){url->
     if(!cached)withContext(Dispatchers.IO){Thread.sleep(32)}
     decoded.getValue(url.substringAfter(".invalid/").substringBefore('/'))
    }
    while(now()-begin<12_000_000 && elapsed.any{it==0L}){
       val before=now()
       Thread.sleep(3)
       main.idleFor((now()-before).coerceAtLeast(1000L),TimeUnit.MICROSECONDS)
    }
    layout()
    println("METRIC rows_"+(if(cached)"cache" else "cold")+"_us "+elapsed.joinToString(","))
    check(elapsed.all{it>0})
    if(pass==7)println("METRIC heapKiB start=$memory active="+heap())
    releases.stop();main.idle();layout()
   }
   scope.cancel();ac.destroy();main.idle()
   println("METRIC heapKiB end="+heap())
   DashboardArt.trim()
   println("METRIC heapKiB trimmed="+heap())
 }
}
