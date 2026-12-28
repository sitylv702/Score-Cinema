package com.niteowltv.player

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class FightPosterSeedTest {
    private val start=Instant.parse("2026-12-12T22:00:00Z").toEpochMilli()
    private val file="1234567890abcdef1234567890abcdef.webp"
    private val seed=FightPosterSeed("""[{"title":"Diaz vs Chaves","promotion":"Matchroom Boxing","group":"BOXING","start":"2026-12-12T22:00:00Z","asset":"$file"}]""")
    private val scheduled=Fight("separate-source","Diaz vs Chaves","Matchroom Boxing",start,"UPCOMING")
    @Test fun requiresSeparatelyRetrievedMatchingDatePromotionAndOpponents(){
        assertEquals(file,seed.file(scheduled.copy(id="provider-id-changed",start=start+1800000),start-86400000))
        assertNull(seed.file(scheduled.copy(title="Diaz vs Brown"),start))
        assertNull(seed.file(scheduled.copy(promotion="UFC"),start))
        assertNull(seed.file(scheduled.copy(start=start+86400000),start))
        assertNull(seed.file(scheduled,start+3*86400000))
        assertNull(seed.file(scheduled.copy(state="FINAL"),start))
        val replacement=Bout("replacement",Side("Chris Diaz",""),Side("Mike Brown",""),"Main event","","","")
        assertNull(seed.file(scheduled.copy(card=listOf(replacement)),start))
    }
}
