package com.niteowltv.ondemand

import org.junit.Assert.assertEquals
import org.junit.Test

class NexusMasterPolicyTest {
    @Test fun allLifecycleAndProtectionCombinations() {
        for(master in listOf(false,true))
            for(onDemand in listOf(false,true))
                for(live in listOf(false,true))
                    for(playback in listOf(false,true)) {
                        val operational=master && onDemand && !live
                        assertEquals(operational,NexusMasterPolicy.mayOperate(master,onDemand,live))
                        assertEquals(operational && !playback,
                            NexusMasterPolicy.mayRun(master,onDemand,live,playback))
                    }
    }
}
