package com.niteowltv.player

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureNanoTime

/** The same synthetic input runs against both revisions. No credentials or external requests. */
class Performance344Test {
    private fun measure(label:String,work:()->Unit){
        repeat(2){work()}
        val times=List(7){measureNanoTime(work)/1_000_000.0}
        println("BENCH344 "+label+" "+times.joinToString(","))
    }
    @Test fun fixedWorkload(){
        val rows=List(20000){i->Station("Channel "+(i*599%20000),"Group "+i%100,"id"+i,"fixture"+i,number=i.toString())}
        val selected=rows.first()
        val hd=selected.copy(name=selected.name+" FHD",url="second")
        val playlist=rows+hd
        measure("route20k"){
            assertEquals(hd,GuardianPro.routes(selected,selected.url,playlist,emptyMap(),1L).single().station)
        }
        val lineup=Lineup(rows,"",0)
        measure("sort20k"){
            CatalogIndexes.trim()
            assertEquals(20000,CatalogIndexes.get(lineup,order=1).first.channels.size)
        }
        val guide=List(2500){i->Show(i*5000L,(i+1)*5000L,"Program "+i,"")}
        measure("guide10k"){
            var matched=0
            for(i in 0 until 10000)if(GuideWindow.program(guide,i*1199L)!=null)matched++
            assertEquals(10000,matched)
        }
        val slate=rows.take(400).associate{it.key to guide.take(1)}
        measure("sportsCandidates"){GameBroadcasts.candidates(rows,slate,1L)}
        val dir=Files.createTempDirectory("niteowl-perf").toFile()
        try{
            val counter=AtomicInteger()
            val reader=ScheduleStore(dir){counter.incrementAndGet();delay(35);"""{"events":[]}"""}
            val now=System.currentTimeMillis()
            runBlocking{
                List(4){async{reader.load(now,setOf("NFL"),"NFL"){}}}.awaitAll()
            }
            println("BENCH344 scoreboardRequests "+counter.get())
        }finally{dir.deleteRecursively()}
        measure("tile12x3600"){
            val watches=List(12){WindowRecovery()}
            repeat(3600){i->for(w in watches)assertNull(w.sample(i*1000L,false,i,i*1000L,GuardianPro.STALL_MS))}
        }
    }
}
