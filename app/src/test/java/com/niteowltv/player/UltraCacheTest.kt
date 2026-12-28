package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class UltraCacheTest{
    @Test fun customProjectionReusesAndInvalidates(){
        val a=Station("A","Sports","a","test/A",number="2")
        val b=Station("B","Local","b","test/B",number="1")
        val feed=Lineup(listOf(b,a),"fixture",0)
        val hidden=mutableSetOf(b.key)
        val one=CatalogIndexes.get(feed,hidden,1)
        assertSame(one,CatalogIndexes.peek(feed,hidden,1))
        assertNull(CatalogIndexes.peek(feed,hidden,2))
        assertSame(one,CatalogIndexes.get(feed,hidden.toSet(),1))
        assertEquals(listOf(a),one.first.channels)
        hidden.clear()
        assertNull(CatalogIndexes.peek(feed,hidden,1))
        assertEquals(listOf(a,b),CatalogIndexes.get(feed,hidden,1).first.channels)
        assertEquals(listOf(b,a),CatalogIndexes.get(feed,hidden,2).first.channels)
        assertSame(feed,CatalogIndexes.get(feed).first)
        assertEquals(a,CatalogIndexes.get(feed).third.byKey[a.key])
    }
    @Test fun providerMetadataRefreshRetainsStationIndexesAndUsesNewLimits(){
        val a=Station("A","Sports","a","test/A")
        val b=Station("B","Local","b","test/B")
        val feed=Lineup(listOf(a,b),"guide-a",4,providerActive=1,simultaneousStreams=4)
        val original=CatalogIndexes.get(feed,setOf(a.key))
        val renewed=feed.copy(guide="guide-b",providerActive=2,simultaneousStreams=3)
        assertNull(CatalogIndexes.peek(renewed,setOf(a.key),0))
        val updated=CatalogIndexes.get(renewed,setOf(a.key))
        assertSame(updated,CatalogIndexes.peek(renewed,setOf(a.key),0))
        assertSame(original.second,updated.second)
        assertSame(original.third,updated.third)
        assertEquals(renewed.copy(channels=listOf(b)),updated.first)
        val visible=CatalogIndexes.get(renewed)
        assertEquals(listOf(a,b),visible.first.channels)
        assertNotSame(updated.second,visible.second)
    }
    @Test fun indexedUpcomingAtBoundaries(){
        val rows=listOf(Show(50,59,"A",""),Show(60,64,"B",""),Show(60,69,"C",""),Show(70,80,"D",""))
        assertEquals(rows.take(2),GuideWindow.upcoming(rows,41,2))
        assertEquals(listOf(rows.last()),GuideWindow.upcoming(rows,60,3))
        assertTrue(GuideWindow.upcoming(rows,90,3).isEmpty())
        assertTrue(GuideWindow.upcoming(emptyList(),10,3).isEmpty())
    }
}
