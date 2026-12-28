package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.nio.file.Files
import org.kxml2.io.KXmlParser

class LiveGuideTest {
    @Test fun offsetDescriptionAndUpcomingArePreserved(){
        val now=Instant.parse("2026-11-30T19:30:00Z").toEpochMilli()
        val xml="""<tv><programme channel="west" start="20261130110000 -0800" stop="20261130120000 -0800"><title>Current</title><desc>Provider description</desc></programme><programme channel="west" start="20261130200000 Z" stop="20261130210000 Z"><title>Next</title></programme></tv>"""
        val station=Station("Station","News","west","https://example.org/w")
        val shows=GuideReader.parse(xml.byteInputStream(),listOf(station),now,KXmlParser()).getValue(station.key)
        assertEquals(2,shows.size);assertEquals("Provider description",shows.first().description)
        assertTrue(now in shows.first().start until shows.first().end)
        assertEquals(shows.first().end,shows.last().start);assertEquals("",shows.last().description)
    }
    @Test fun cachedGuideIsIsolatedExpiresAndSurvivesReplacement(){
        val folder=Files.createTempDirectory("guide-test").toFile()
        try{
            val now=System.currentTimeMillis();val cache=GuideCache(folder,"source-one")
            val snapshot=GuideCache.Snapshot(now,mapOf("a" to listOf(Show(now,now+1000,"Live","Sport","Details"))))
            cache.write(snapshot);assertEquals(snapshot,cache.read(now+1000))
            assertNull(GuideCache(folder,"source-two").read(now+1000));assertNull(cache.read(now+GuideCache.DAY+2000))
            val replacement=GuideCache.Snapshot(now,emptyMap());cache.write(replacement);assertEquals(replacement,cache.read(now+1000))
            folder.walk().first{it.isFile}.writeText("truncated");assertNull(cache.read(now+1000))
        }finally{folder.deleteRecursively()}
    }
    @Test fun installedBuild12GuideRemainsReadableAfterHomeRestoration(){
        val folder=Files.createTempDirectory("guide-upgrade").toFile()
        try{
            val cache=GuideCache(folder,"same-account")
            val now=System.currentTimeMillis()
            cache.write(GuideCache.Snapshot(now,emptyMap()))
            val file=folder.walk().single{it.isFile}
            for(header in listOf(-2L,-3L)){
                java.io.DataOutputStream(java.util.zip.GZIPOutputStream(file.outputStream())).use{out->
                    out.writeLong(header);out.writeLong(now);out.writeInt(1);out.writeUTF("channel");out.writeInt(2)
                    repeat(2){i->
                        out.writeLong(now+i*1000);out.writeLong(now+(i+1)*1000)
                        listOf("Program $i","News","Summary","Episode","S1 E1","").forEach(out::writeUTF)
                        out.writeBoolean(false);if(header==-3L)out.writeBoolean(false)
                    }
                }
                val shows=cache.read(now+1000)?.entries?.get("channel").orEmpty()
                assertEquals(listOf("Program 0","Program 1"),shows.map{it.title})
                assertEquals("Summary",shows.last().description)
            }
        }finally{folder.deleteRecursively()}
    }
}
