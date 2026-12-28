package com.niteowltv.player
import org.junit.Test
import java.io.File
class GuideBench {
 @Test fun exercise() {
  val time=1781726400000L
  val channels=List(6800){i->Station(if(i%100==0)"BOS vs NYK $i" else "Channel $i",if(i%100==0)"NBA League Pass" else "General","c$i","https://fixture.invalid/$i")}
  val guide=channels.associate{ s->s.key to List(8){index->
    val offset=(index-3)*1800000L
    Show(time+offset,time+offset+1800000L,if(s.group=="General")"Current program" else "Boston Celtics vs New York Knicks",if(s.group=="General")"General" else "Sports")}}
  fun timed(title:String,task:()->Int){
   val data=ArrayList<Long>()
   var check=0
   repeat(10){
    val start=System.nanoTime();check=task();val elapsed=System.nanoTime()-start
    if(it>=3)data.add(elapsed)
   }
   println("M08Audit $title n=$check median_ns="+data.sorted()[3]+" range="+data.minOrNull()+".."+data.maxOrNull())
  }
  val stored=GuidePages.Store(File(System.getenv("D"),"temp"))
  val pages=channels.take(256).map{stored.freeze(guide.getValue(it.key))}
  timed("switchNowNext256"){
     pages.sumOf{events->(GuideWindow.program(events,time)?.title?.length?:0)+GuideWindow.upcoming(events,time,1).first().title.length}
  }
  for((n,page) in pages.withIndex())for(at in listOf(time-6*1800000L,time,time+1,time+1800000,time+9*1800000L)){
    val original=guide.getValue(channels[n].key)
    check(GuideWindow.program(original,at)==GuideWindow.program(page,at))
    check(GuideWindow.upcoming(original,at,1)==GuideWindow.upcoming(page,at,1))
  }
  timed("fresh"){GameBroadcasts.trim();GameBroadcasts.candidates(channels,guide,time,true).size}
  timed("repeat"){GameBroadcasts.candidates(channels,guide,time+1000L,true).size}
  timed("labels"){channels.count(GameBroadcasts::hasMatchup)}
  timed("epg"){guide.values.count{GuideWindow.program(it,time)!=null}}
 }
}
