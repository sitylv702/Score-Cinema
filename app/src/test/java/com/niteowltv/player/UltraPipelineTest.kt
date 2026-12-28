package com.niteowltv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class UltraPipelineTest {
    @Test fun repeatedBroadcastChecks(){
        val games=(0 until 20).map { Match(it.toString(),"NBA",10000000L,Side("Home Club $it","H$it"),Side("Away Club $it","A$it"),"pre","",emptyList()) }
        val listings=(0 until 300).map { i ->
            val team=i%20
            Airing(Station("Sports $i","Sports","id$i","fixture/$i"),Show(10000000L,15000000L,"H$team vs A$team","Basketball","Scheduled basketball coverage"))
        }
        repeat(10){ pass ->
            val start=System.nanoTime()
            val count=games.sumOf{GameBroadcasts.matches(it,listings).size}
            val ms=(System.nanoTime()-start)/1e6
            assertEquals(300,count)
            if(pass>=3)println("broadcast_ms="+ms)
        }
    }
}
