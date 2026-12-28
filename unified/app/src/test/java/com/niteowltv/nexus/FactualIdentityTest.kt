package com.niteowltv.nexus

import org.junit.Assert.*
import org.junit.Test

class FactualIdentityTest {
    @Test fun requireFactualFormatAndCrimeTogether() {
        assertTrue(FactualIdentity.accepts(true,setOf(80,99),"Documentary"))
        assertTrue(FactualIdentity.accepts(true,setOf(80,10764),"Reality"))
        assertFalse(FactualIdentity.accepts(true,setOf(80),"Miniseries"))
        assertFalse(FactualIdentity.accepts(true,setOf(99),"Documentary"))
        assertFalse(FactualIdentity.accepts(true,setOf(80,99),"Scripted"))
        assertFalse(FactualIdentity.accepts(true,setOf(80,99,18),"Miniseries"))
        assertFalse(FactualIdentity.accepts(true,setOf(80,99,16),"Animation"))
        assertTrue(FactualIdentity.accepts(false,setOf(10764),"Reality"))
        assertFalse(FactualIdentity.accepts(false,setOf(99),"Documentary"))
    }
    @Test fun paginationScopedToFilteredSeries() {
        val path=FactualIdentity.query(true,false,"Top Rated",true,1998,"2026-12-14",4,5)
        for(token in listOf("discover/tv?","with_genres=80,99","vote_average.desc","page=4","with_original_language=en",
            "first_air_date_year=1998","with_networks=5","include_adult=false"))assertTrue(token,path.contains(token))
        val police=FactualIdentity.query(true,true,"New Shows",false,0,"2026-12-14",1,0)
        assertTrue(police.contains("with_genres=80,10764"))
        assertTrue(police.contains("first_air_date.lte=2026-12-14"))
        assertFalse(police.contains("with_original_language"))
        val upcoming=FactualIdentity.query(false,false,"Coming Soon",false,0,"2026-12-14",2,0)
        assertTrue(upcoming.contains("first_air_date.gte=2026-12-14"))
        assertTrue(upcoming.contains("with_genres=10764"))
    }
    @Test(expected=IllegalArgumentException::class)
    fun rejectInvalidPage() { FactualIdentity.query(false,false,"Popular",false,0,"2026-12-14",501,0) }
}
