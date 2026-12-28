package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test

class MultiLayoutTest {
    @Test fun twoScreensStackAcrossFullLandscapeDisplay(){
        assertEquals(listOf(MultiLayout.Cell(0,0,1920,540),MultiLayout.Cell(0,540,1920,1080)),MultiLayout.cells(2,1920,0,1080,false))
    }
    @Test fun allSevenLayoutsFillTheRequestedWindows(){
        assertEquals(listOf(2,3,4,6,8,9,12),MultiLayout.sizes)
        for(n in MultiLayout.sizes)for(portrait in listOf(true,false)){
            val rows=MultiLayout.rows(n,portrait)
            assertEquals(n,rows.sum());assertTrue(rows.all{it in 1..4})
        }
    }
    @Test fun immersiveAndToolbarBoundsTileExactlyInEitherOrientation(){
        for((w,h) in listOf(1920 to 1080,3840 to 2160,2401 to 1081,1081 to 2401)){
            for(n in MultiLayout.sizes)for((top,bottom) in listOf(0 to h,90 to h-70)){
                val cells=MultiLayout.cells(n,w,top,bottom,w<h)
                assertEquals(n,cells.size)
                assertEquals(w*(bottom-top),cells.sumOf{(it.right-it.left)*(it.bottom-it.top)})
                for((i,a) in cells.withIndex()){
                    assertTrue(a.left in 0 until a.right && a.right<=w && a.top in top until a.bottom && a.bottom<=bottom)
                    for(b in cells.drop(i+1))assertTrue(a.right<=b.left || b.right<=a.left || a.bottom<=b.top || b.bottom<=a.top)
                }
            }
        }
    }
    @Test fun adaptiveCeilingsFallWithDensityAndExpandForFullscreen(){
        assertTrue(MultiLayout.cap(12,false).first<MultiLayout.cap(2,false).first)
        assertTrue(MultiLayout.cap(12,true).first>MultiLayout.cap(2,false).first)
    }
    @Test fun accountSharesPermitsWithRecordingAndAllowsReuse(){
        val a=Any();val b=Any();val recording=Any();val source="multi-fixture"
        try{
            assertTrue(Connections.take(a,source,2));assertTrue(Connections.take(a,source,2))
            assertTrue(Connections.take(recording,source,2));assertFalse(Connections.take(b,source,2))
            Connections.drop(recording);assertTrue(Connections.take(b,source,2))
        }finally{listOf(a,b,recording).forEach{Connections.drop(it)}}
    }
}
