package com.niteowltv.player
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.system.measureNanoTime
@RunWith(RobolectricTestRunner::class) @Config(sdk=[28])
class FinalClassicTest {
 @Test fun localTiming(){
  val ctx=RuntimeEnvironment.getApplication()
  val rows=(1..21000).map{ Station(if(it%100==0)"KLAS CBS" else "Channel $it",if(it%100==0)"Locals" else "Cable","id$it","https://example.invalid/$it") }
  fun time(f:()->Unit)=measureNanoTime(f)/1e6
  val market="Las Vegas, NV"
  val cold=time{assertEquals(210,LocalMarket.channels(ctx,rows,market).size)}
  val warm=time{assertEquals(210,LocalMarket.channels(ctx,rows.toList(),market).size)}
  val entries=LocalMarket.directoryRows(ctx,rows,market,emptyMap())
  LocalDirectory.save(ctx,"test",entries)
  val cached=time{val shown=LocalDirectory.display(LocalDirectory.ordered(LocalDirectory.read(ctx,"test"),market));assertEquals(210,shown.size);assertEquals(rows[99].key,shown.first().key)}
  println("LOCAL cold=$cold disk=$warm direct=$cached")
 }

 @Test fun defaultOrderingPreservesStations(){
     val names=listOf("24/7 Kids","Other","CNN","ESPN","TNT","ABC","KLAS CBS")
     val rows=names.map{Station(it,"","",it)}
     assertEquals(names.reversed(),GuideOrder.arrange(rows,setOf(rows.last().key)).map{it.name})
 }
 @Test fun raceTimeAndStatusAreSourcedFromRaceSession(){
     val raw="""{"events":[{"id":"x","name":"Grand Prix","date":"2026-12-04T09:30Z","competitions":[{"type":{"abbreviation":"Race"},"date":"2026-12-06T13:00Z","status":{"type":{"state":"post","shortDetail":"Final"}}}]}]}"""
     val race=Scoreboards.parse("F1",raw).single()
     assertEquals(GameCalendar.instant("2026-12-06T13:00Z"),race.start);assertEquals("post",race.state)
     assertEquals("Grand Prix",race.eventTitle);assertFalse(race.dateOnly);assertNull(race.listing)
 }
 @Test fun highlightVectorLoads(){assertNotNull(RuntimeEnvironment.getApplication().getDrawable(R.drawable.sports_highlights_icon))}
}
