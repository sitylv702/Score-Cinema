package com.niteowltv.ondemand

import org.junit.Assert.*
import org.junit.Test

class CinemaAutoFailoverPolicyTest {
    @Test fun signedUrlsWithSamePathShareIdentity(){
        assertEquals(CinemaAutoFailoverPolicy.sourceKey("https://video.example/movie/1?token=a"),
                     CinemaAutoFailoverPolicy.sourceKey("https://video.example/movie/1?token=b"))
    }
    @Test fun cleartextAndCredentialedUrlsRejected(){
        assertEquals("",CinemaAutoFailoverPolicy.sourceKey("http://video.example/m"))
        assertEquals("",CinemaAutoFailoverPolicy.sourceKey("https://user:pass@video.example/m"))
    }
    @Test fun differentSourcesRemainDistinct(){
        assertNotEquals(CinemaAutoFailoverPolicy.sourceKey("https://video.example/one"),
                        CinemaAutoFailoverPolicy.sourceKey("https://video.example/two"))
    }
    @Test fun distinctQueryFileIdsRemainDistinct(){
        assertNotEquals(CinemaAutoFailoverPolicy.sourceKey("https://video.example/stream?file=1&token=x"),
                        CinemaAutoFailoverPolicy.sourceKey("https://video.example/stream?file=2&token=y"))
    }
    @Test fun avcRanksAboveHdrWhenNoHistory(){
        assertTrue(CinemaAutoFailoverPolicy.candidateScore("1080p AVC SDR","WEB-DL") >
                   CinemaAutoFailoverPolicy.candidateScore("2160p HEVC DV 10bit","BluRay"))
    }
    @Test fun reputationMatters(){
        assertTrue(CinemaAutoFailoverPolicy.candidateScore("1080p AVC","",20) >
                   CinemaAutoFailoverPolicy.candidateScore("1080p AVC","",-20))
    }
    @Test fun firstFrameAloneDoesNotPass(){
        assertFalse(CinemaAutoFailoverPolicy.videoConfirmed(true,0,1400,true,true))
        assertFalse(CinemaAutoFailoverPolicy.videoConfirmed(true,3,600,true,true))
        assertTrue(CinemaAutoFailoverPolicy.videoConfirmed(true,3,1400,true,true))
    }
    @Test fun boundedFailover(){
        assertTrue(CinemaAutoFailoverPolicy.canSwitch(true,3,false))
        assertFalse(CinemaAutoFailoverPolicy.canSwitch(true,4,false))
        assertFalse(CinemaAutoFailoverPolicy.canLookUp(2))
        assertFalse(CinemaAutoFailoverPolicy.canSwitch(false,0,false))
    }
    @Test fun englishHintRanksAboveOtherwiseEqualSource(){
        assertTrue(CinemaAutoFailoverPolicy.candidateScore("1080p AVC English", "") > CinemaAutoFailoverPolicy.candidateScore("1080p AVC", ""))
    }
    @Test fun historyAndCompatibilityStillMatter(){
        assertTrue(CinemaAutoFailoverPolicy.candidateScore("1080p AVC SDR", "", 100) > CinemaAutoFailoverPolicy.candidateScore("2160p HEVC DV English", "", 0))
    }
}
