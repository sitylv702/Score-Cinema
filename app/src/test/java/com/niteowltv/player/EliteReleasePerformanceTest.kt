package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import android.view.*
import android.widget.TextView
import android.text.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.util.concurrent.TimeUnit

/** Fixed provider replay, no network timing or hardware performance thresholds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
class EliteReleasePerformanceTest {
    private fun benchmark(name:String, operation:()->Int) {
        val expected=operation()
        repeat(6){assertEquals(expected,operation())}
        val samples=List(21){
            val t=System.nanoTime()
            val actual=operation()
            val ns=System.nanoTime()-t
            assertEquals(expected,actual)
            ns/1000
        }.sorted()
        println("ELITE415 $name median_us=${samples[10]} p90_us=${samples[18]} result=$expected")
    }
    @Test fun recordedReplay(){
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val owner=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=owner.get()
        try{
            val data=NightReplay(a)
            val docs=listOf("u-sched","pfl-sched","dec").map{data.doc(it) to if(it.startsWith("pfl"))"PFL" else "UFC"}
            val now=data.now()
            benchmark("fightBoards"){
                val rows=docs.flatMap{(doc,l)->NightRules.board(doc,l,now,now)}
                assertEquals(data.rows,rows)
                rows.sumOf{it.card.size}
            }
            val games=DayReplay.games()
            val events=games.map{it.asEvent(DayReplay.at)}
            val batch=List(240){events[it%events.size]}
            val team=games.first()
            val key=DirectorRules.teamKey(team.league,team.first)
            for(pins in listOf(SportsFollows.Selections(emptySet(),emptySet(),emptySet()),SportsFollows.Selections(setOf(key),emptySet(),setOf(team.league)))){
                val control=batch.sortedWith(compareBy<HomeEvent>{if(it.live)0 else if(it.phase==2)2 else 1}
                    .thenByDescending{e->e.game?.let{DirectorRules.teamKey(e.league,it.first) in pins.keys || DirectorRules.teamKey(e.league,it.second) in pins.keys}==true}
                    .thenByDescending{it.league in pins.leagues}.thenBy{it.start})
                benchmark("rank240_${pins.count}"){
                    val ranked=pins.rank(batch)
                    assertEquals(control,ranked)
                    ranked.size
                }
            }
            val strip=DayStrip(SportsSkin(a)){_,_->}
            val up=View(a);val down=View(a)
            val clean=games.map{it.copy(first=it.first.copy(logo=""),second=it.second.copy(logo=""))}
            fun bind(delta:Long)=strip.bind(clean.map{it.copy(verifiedAt=DayReplay.at+delta).asEvent(DayReplay.at)},up,down)
            bind(0)
            var writes=0
            fun observe(v:View){
                if(v is TextView)v.addTextChangedListener(object:TextWatcher{
                    override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                    override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){writes++}
                    override fun afterTextChanged(s:Editable?){}
                })
                if(v is ViewGroup)repeat(v.childCount){observe(v.getChildAt(it))}
            }
            observe(strip)
            repeat(5){bind(it+1L)}
            assertEquals(0,writes)
            println("ELITE415 rail_updates=5 cards=${clean.size} text_writes=$writes")
            val night=EliteFightNight(a,data)
            a.setContentView(night)
            var frames=0
            night.setOnHierarchyChangeListener(object:ViewGroup.OnHierarchyChangeListener{
                override fun onChildViewAdded(p:View?,child:View?){frames++}
                override fun onChildViewRemoved(p:View?,child:View?){}
            })
            night.resume()
            val main=Shadows.shadowOf(Looper.getMainLooper())
            main.idleFor(50,TimeUnit.MILLISECONDS)
            assertTrue(night.feed.schedule.isNotEmpty())
            assertTrue(night.feed.results.isNotEmpty())
            assertNull(a.player)
            assertTrue("repeated synchronous redraws: $frames",frames in 1..2)
            println("ELITE415 dashboard_builds=$frames")
            night.pause()
            main.idleFor(100,TimeUnit.MILLISECONDS)
            assertNull(night.work)
        }finally{owner.destroy()}
    }
}
