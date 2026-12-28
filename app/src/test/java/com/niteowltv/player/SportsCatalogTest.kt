package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class SportsCatalogTest {
    private fun station(name:String, group:String, id:String=name) =
        Station(name,group,id,"https://example.invalid/$name")

    @Test fun preservesProviderNamesAndOrderWithoutCountingGameDayAsAChannel() {
        val regional=station("Main feed","West | Regional Sports")
        val network=station("ESPN2","US Cable")
        val news=station("FOX News","US Cable")
        val index=SportsCatalog.index(listOf(regional,network,news,regional))
        assertEquals(listOf("All Sports","Game Day"),index.keys.take(2))
        assertEquals(listOf(regional,network),index["All Sports"])
        assertEquals(listOf(network),index["› US Cable"])
        assertTrue(index.getValue("Game Day").isEmpty())
    }

    @Test fun usesGuideMetadataAndKeepsDistinctLeagueFilters() {
        val hockey=station("Feed 7","Canada","NHL.ca")
        val college=station("ESPNU","Cable")
        val film=station("Boxing Day Movie","Cinema")
        val index=SportsCatalog.index(listOf(hockey,college,film))
        assertEquals(listOf(hockey),index["NHL"])
        assertEquals(listOf(college),index["College Sports"])
        assertFalse(film in index.getValue("All Sports"))
    }

    @Test fun largeCatalogKeepsProviderChannelOrder() {
        val lineup=(1..20000).map{station("Channel $it",if(it%2==0)"NFL" else "Weather")}
        val index=SportsCatalog.index(lineup)
        assertEquals(10000,index.getValue("NFL").size)
        assertEquals(lineup.last(),index.getValue("All Sports").last())
    }
}
