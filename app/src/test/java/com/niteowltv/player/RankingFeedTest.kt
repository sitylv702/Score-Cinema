package com.niteowltv.player

import java.util.zip.GZIPInputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

// Reduced copies of ESPN standings, fetched 2026-12-14 Pacific. Test resources only.
internal fun rankFixture(key:String)=JSONObject(GZIPInputStream(requireNotNull(
    RankingFeed::class.java.getResourceAsStream("/standings/$key.json.gz"))).bufferedReader().use{it.readText()})

class RankingFeedTest{
    private fun read(l:String,key:String=l)=requireNotNull(RankingFeed.parse(l,rankFixture(key)))
    private fun verify(b:RankBook,meet:String){
        val expected=meet.trimIndent().lines().associate{line->
            val (g,d,teams)=line.split('|')
            (g to d) to teams.split(" ").toSet()
        }
        assertEquals(expected,b.sections.mapValues{it.value.map{r->r.entry.team.short}.toSet()})
        assertEquals(expected.values.sumOf{it.size},b.overall.size)
        assertEquals(b.overall.size,b.overall.distinctBy{it.entry.team.teamId}.size)
        for((_,table) in b.sections){
            assertEquals("1",table.first().place)
            for((higher,lower) in table.zipWithNext()){
                val x=higher.entry;val y=lower.entry
                if(b.league=="NHL")assertTrue(x.points!!>=y.points!!) else assertTrue(x.pct!!>=y.pct!!)
            }
        }
        assertTrue(b.playoffs.flatMap{it.rows}.groupBy{it.entry.team.teamId}.values.all{it.size==1})
        assertTrue(RankingFeed.path(b.league,"").endsWith("?level=3"))
    }
    @Test fun nfl(){
        val b=read("NFL")
        verify(b,"""
            AFC|AFC East|BUF MIA NE NYJ
            AFC|AFC North|BAL CIN CLE PIT
            AFC|AFC South|HOU IND JAX TEN
            AFC|AFC West|DEN KC LAC LV
            NFC|NFC East|DAL NYG PHI WSH
            NFC|NFC North|CHI DET GB MIN
            NFC|NFC South|ATL CAR NO TB
            NFC|NFC West|ARI LAR SEA SF
        """)
        assertEquals(listOf(4,3,4,3),b.playoffs.map{it.rows.size})
        assertEquals("BUF",b.sections.getValue("AFC" to "AFC East").first().entry.team.short)
        assertTrue("CONF" in b.columns && "DIV" in b.columns)
        assertEquals("standings?level=3&season=2025",RankingFeed.path("NFL","2025"))
        assertNull(RankingFeed.parse("NFL",rankFixture("nfl25"),"2026"))
        assertEquals(32,RankingFeed.parse("NFL",rankFixture("nfl25"),"2025")?.teams?.size)
    }
    @Test fun nba(){
        val b=read("NBA")
        verify(b,"""
            Eastern Conference|Atlantic|BKN BOS NY PHI TOR
            Eastern Conference|Central|CHI CLE DET IND MIL
            Eastern Conference|Southeast|ATL CHA MIA ORL WSH
            Western Conference|Northwest|DEN MIN OKC POR UTAH
            Western Conference|Pacific|GS LAC LAL PHX SAC
            Western Conference|Southwest|DAL HOU MEM NO SA
        """)
        assertEquals(listOf(6,4,6,4),b.playoffs.map{it.rows.size})
        assertTrue("PTS" !in b.columns && "PPG" in b.columns)
        assertEquals("SA",b.overall.first().entry.team.short)
        assertEquals("2026-27",b.season)
    }
    @Test fun mlb(){
        val b=read("MLB")
        verify(b,"""
            American League|American League East|BAL BOS NYY TB TOR
            American League|American League Central|CHW CLE DET KC MIN
            American League|American League West|ATH HOU LAA SEA TEX
            National League|National League East|ATL MIA NYM PHI WSH
            National League|National League Central|CHC CIN MIL PIT STL
            National League|National League West|ARI COL LAD SD SF
        """)
        assertEquals(listOf(3,3,3,3),b.playoffs.map{it.rows.size})
        assertEquals("2026",b.year)
        assertEquals("TB",b.sections.values.first().first().entry.team.short)
        assertTrue("PTS" !in b.columns && "OT" !in b.columns)
    }
    @Test fun nhl(){
        val b=read("NHL")
        verify(b,"""
            Eastern Conference|Atlantic Division|BOS BUF DET FLA MTL OTT TB TOR
            Eastern Conference|Metropolitan Division|CAR CBJ NJ NYI NYR PHI PIT WSH
            Western Conference|Central Division|CHI COL DAL MIN NSH STL UTA WPG
            Western Conference|Pacific Division|ANA CGY EDM LA SEA SJ VAN VGK
        """)
        assertEquals(listOf(3,3,2,3,3,2),b.playoffs.map{it.rows.size})
        assertEquals(listOf("MTL","BOS","NSH","UTA"),b.playoffs.filter{it.title.contains("Wild")}.flatMap{it.rows}.map{it.entry.team.short})
        assertTrue(b.columns.containsAll(listOf("GP","OT","PTS","RW","ROW")))
        assertEquals("CAR",b.overall.first().entry.team.short)
    }
    @Test fun college(){
        val b=read("NCAA Football","CFB")
        assertEquals(138,b.teams.size)
        assertEquals(11,b.conferences.size)
        assertEquals(listOf("Sun Belt - East","Sun Belt - West"),b.divisions.map{it.second})
        assertEquals(8,b.teams.count{it.group=="Pac-12 Conference"})
        val record=b.teams.first{it.team.short=="UTSA"}.numbers
        assertEquals("11",record["W"]);assertEquals("2",record["L"]);assertEquals("7-1",record["CONF"])
        assertTrue(b.playoffs.isEmpty())
        val doc=rankFixture("CFP")
        assertEquals(12,RankingFeed.officialField(b,doc).single().rows.size)
        assertTrue(RankingFeed.officialField(b.copy(year="2025"),doc).isEmpty())
        doc.getJSONArray("rankings").remove(1)
        assertTrue(RankingFeed.officialField(b,doc).isEmpty())
    }
    @Test fun collegeBasketball(){
        for((l,key,size) in listOf(Triple("NCAA Men","CBB",365),Triple("NCAA Women","wcbb",363))){
            val b=read(l,key)
            assertEquals(size,b.teams.size);assertEquals(32,b.conferences.size)
            assertTrue(b.divisions.isEmpty() && b.playoffs.isEmpty())
            assertTrue(b.teams.all{t->t.numbers["REC"]==listOf(t.numbers["W"],t.numbers["L"]).joinToString("-")})
        }
    }
    @Test fun wnbaRequiresLeagueSeeds(){
        val b=read("WNBA")
        assertEquals(15,b.teams.size)
        assertTrue(b.divisions.isEmpty() && b.playoffs.isEmpty())
        assertTrue(RankingFeed.officialField(b,rankFixture("WNBA")).isEmpty())
        val field=RankingFeed.officialField(b,rankFixture("WNBA-global")).single()
        assertEquals(listOf("MIN","GS","LV","ATL","WSH","IND","DAL","NY"),field.rows.map{it.entry.team.short})
    }
    @Test fun providerQualificationAndNoFalseDivisions(){
        val b=read("MLS")
        assertTrue(b.divisions.isEmpty());assertEquals(listOf(7,2,7,2),b.playoffs.map{it.rows.size})
        val e=read("Premier League","EPL")
        assertTrue(e.divisions.isEmpty());assertEquals((1..20).map{it.toString()},e.overall.map{it.place})
        assertTrue(e.playoffs.none{it.title.contains("relegation",true)})
    }
}
