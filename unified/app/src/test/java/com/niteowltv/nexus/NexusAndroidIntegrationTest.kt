package com.niteowltv.nexus

import org.junit.Assert.*
import org.junit.Test

/** JVM boundaries shared by both Android variants, no external accounts needed. */
class NexusAndroidIntegrationTest {
    @Test fun verifiedIdentityAndEntitlementRequiredForAutomaticSelection(){
        val request=ContentIdentity(MediaKind.MOVIE,"Example",mapOf("imdb" to "tt1111111"),2026)
        val bad=AuthorizedSource("one",request,PlaybackMethod.INTERNAL,false,true,true,true,2160)
        val good=AuthorizedSource("two",request,PlaybackMethod.INTERNAL,true,true,true,true,1080)
        assertEquals("two",SourceSelector(LocalLearner()).choose(request,listOf(bad,good))?.source?.sourceId)
        assertNull(SourceSelector(LocalLearner()).choose(request,listOf(bad)))
        assertFalse(RecoveryPolicy.decide(FailureKind.DRM,0,true,true).retrySame)
    }
    @Test fun separateProfilesCannotShareViewingSignals(){
        val intel=NexusWatchIntelligence()
        val movie=CatalogTitle(WatchKey(WatchedKind.MOVIE,"imdb","tt2222222"),"A Movie")
        val event=WatchSignal("primary","session-1",movie,WatchSignalKind.COMPLETED,10_000,progressPercent=100)
        assertTrue(intel.observe(event))
        assertTrue(intel.snapshot("second").stats.isEmpty())
        assertEquals(1,intel.snapshot("primary").stats[movie.key]?.completions)
    }
}
