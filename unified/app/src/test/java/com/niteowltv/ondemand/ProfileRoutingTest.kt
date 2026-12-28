package com.niteowltv.ondemand

import org.junit.Assert.*
import org.junit.Test

class ProfileRoutingTest{
    @Test fun personalAndSharedStateHaveDistinctStorage(){
        for(key in listOf("favorites","following","watchlist","progressIndex","progress:series|id","episode:series|id","watched:movie|id"))assertTrue(Profiles.personal("ui",key))
        for(bucket in listOf("release-reminders","episode-alert","trakt","trakt-data:owner","outbox:owner"))assertTrue(Profiles.personal(bucket,"session"))
        for(key in listOf("timeout","subtitleSize","english","preferredInstance","homeLayout"))assertFalse(Profiles.personal("ui",key))
        for(bucket in listOf("settings","provider","cache:view","cache:release-days","scheduler","rank:netflix:movie"))assertFalse(Profiles.personal(bucket,"test"))
    }
}
