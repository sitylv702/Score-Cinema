package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.file.Files
import java.time.Instant
import org.json.JSONObject

class Import413Test{
    private val epoch=Instant.parse("2026-12-15T00:00:00Z").toEpochMilli()
    @Test fun validateAthleteIdentityOriginalResolutionAndTeam(){
        val full="https://a.espncdn.com/i/headshots/nfl/players/full/4360310.png"
        val snapshot=JSONObject(File("src/test/resources/discovery/snapshot.json").readText())
        val person=snapshot.getJSONObject("nflboard").optJSONArray("events").deskObjects()
            .flatMap{it.optJSONArray("competitions").deskObjects()}.flatMap{it.optJSONArray("competitors").deskObjects()}
            .flatMap{it.optJSONArray("leaders").deskObjects()}.flatMap{it.optJSONArray("leaders").deskObjects()}
            .mapNotNull{it.optJSONObject("athlete")}.first{it.optString("id")=="4360310"}
        assertEquals(full,AthleteArt.portrait(person,"30"))
        assertEquals("",AthleteArt.portrait(person,"31"))
        assertEquals("",AthleteArt.portrait(person.put("active",false),"30"))
        assertEquals("",AthleteArt.original(full,"4360311"))
        assertEquals("",AthleteArt.original(full.replace("espncdn.com","espncdn.com.invalid")))
        assertEquals(full,AthleteArt.original(full.replace("/full/","/small/")))
        assertEquals(full,AthleteArt.original("https://a.espncdn.com/combiner/i?img=/i/headshots/nfl/players/full/4360310.png&w=80"))
        assertEquals(1,AthleteArt.sample(600,320))
        assertEquals(2,AthleteArt.sample(600,160))
        assertEquals(8,AthleteArt.sample(8000,960))
    }
    @Test fun xtreamIsIncrementalAndRejectsTruncatedResponses(){
        val input="""[{"name":"Test","flags":[{},true],"stream_id":123},{"name":"Two","stream_id":"234"}]"""
        val ids=mutableListOf<String>()
        Feeds.records(input.byteInputStream()){ids.add(it.getString("stream_id"))}
        assertEquals(listOf("123","234"),ids)
        assertThrows(Exception::class.java){Feeds.records(input.dropLast(1).byteInputStream()){}}
        assertThrows(Exception::class.java){Feeds.records((input+" {}").byteInputStream()){}}
        Thread.currentThread().interrupt()
        try{assertThrows(InterruptedIOException::class.java){Feeds.records(input.byteInputStream()){}}}
        finally{Thread.interrupted()}
    }
    @Test fun interleavedOutOfOrderListingsSurviveRoundTripOrCancellation(){
        val dir=Files.createTempDirectory("channels").toFile()
        try{
            val channels=(0 until 500).map{Station("Station $it","Region","feed$it","https://test.invalid/$it")}
            val xml=buildString{
                append("<tv>")
                for(h in 19 downTo 0)for(i in channels.indices){
                    val time=h.toString().padStart(2,'0')
                    val end=(h+1).toString().padStart(2,'0')
                    val stop=if(h==7)"" else "stop='20261215${end}0000 +0000'"
                    val item="<programme channel='feed$i' start='20261215${time}0000 +0000' $stop><title>Feed $i hour $h</title><desc>${"abc".repeat(40)}</desc></programme>"
                    append(item)
                    if(h==3)append(item)
                }
                append("</tv>")
            }
            val report=GuideReader.Report().apply{directory=dir}
            fun parse()=GuideReader.parse(xml.byteInputStream(),channels,epoch,KXmlParser(),report=report)
            val entries=parse()
            assertEquals(10000,report.usablePrograms)
            assertEquals(10500,report.programsSeen)
            val cache=GuideCache(dir,"fixture-one")
            val at=System.currentTimeMillis()
            val snapshot=GuideCache.Snapshot(at,entries)
            cache.write(snapshot)
            val second=GuideCache(dir,"fixture-two")
            second.write(snapshot.copy(saved=at+1))
            var batches=0
            assertThrows(IOException::class.java){
                cache.write(snapshot.copy(saved=at+2)){if(++batches==3)throw IOException("Interrupted")}
            }
            assertEquals(at,cache.revision())
            assertEquals(at+1,second.revision())
            val restored=GuideCache(dir,"fixture-one").read(System.currentTimeMillis()+10)!!
            for(i in listOf(499,0,199,5)){
                val key=channels[i].key
                val rows=restored.entries.getValue(key)
                assertTrue(rows is GuidePages.Page)
                assertEquals(entries.getValue(key),rows)
                assertEquals("Feed $i hour 7",GuideWindow.program(rows,epoch+7*3600000L+1)?.title)
                assertEquals(epoch+8*3600000L,rows[7].end)
            }
            report.active={false}
            assertThrows(InterruptedIOException::class.java){parse()}
            assertEquals(at,cache.revision())
            assertFalse(dir.walk().any{it.extension=="tmp"})
        }finally{dir.deleteRecursively()}
    }
}
