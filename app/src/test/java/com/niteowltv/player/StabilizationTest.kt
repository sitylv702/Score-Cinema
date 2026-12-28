package com.niteowltv.player

import android.content.pm.PackageInfo
import android.content.pm.Signature
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class StabilizationTest{
    @Test fun explicitPackageSignerAndMonotonicVersion(){
        fun pkg(name:String,version:Int,signer:String)=PackageInfo().apply{
            packageName=name;versionCode=version;signatures=arrayOf(Signature(signer.toByteArray()))
        }
        val installed=pkg("player",31,"a")
        assertTrue(ApplicationUpdates.validUpdate(installed,pkg("player",32,"a")))
        for(bad in listOf(null,pkg("player",31,"a"),pkg("player",30,"a"),pkg("player",32,"b"),pkg("other",32,"a")))
            assertFalse(ApplicationUpdates.validUpdate(installed,bad))
    }
    @Test fun recordingHistoryOnlyStoresKnownFailureMessages(){
        assertEquals("Provider connection limit",recordingFailureMessage(IllegalStateException("Provider connection limit")))
        assertEquals("Provider or storage unavailable",recordingFailureMessage(IllegalStateException("server denied /private/account/token")))
    }
    @Test fun settingsHostOmitsUserInfoPathAndQuery(){
        assertEquals("example.invalid",Source("https://tester:secret@example.invalid/stream/token?key=private").displayHost())
    }
    @Test fun candidatesRetainOverlapsAndPacificFallBackDay(){
        val endOfDay=GameCalendar.instant("2026-11-02T07:59:00Z")!!
        val s=Station("Sports","NFL","a","url");val missing=s.copy(url="other")
        val events=listOf(-24,-2,0,1).map{delta->
            val start=endOfDay+delta*3600000L
            Show(start,start+3*3600000,"NFL: Patriots vs Bills","NFL")
        }
        val time=endOfDay+1
        val day=GameBroadcasts.candidates(listOf(s,missing),mapOf(s.key to events),time)
        assertEquals(3,day.size)
        assertEquals(day.filter{time in it.show.start until it.show.end},GameBroadcasts.candidates(listOf(s,missing),mapOf(s.key to events),time,true))
        assertEquals(3,GameBroadcasts.guideEvents(day,time).size)
    }
}
