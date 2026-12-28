package com.niteowltv.player
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserPositionTest {
    private val channels=(0..600).map{Station("Channel $it","News","$it","https://example.invalid/$it")}
    @Test fun deepListAnchor(){assertEquals(580,BrowserPosition.resolve(channels,channels[580].key,580))}
    @Test fun reorderedFavorites(){assertEquals(20,BrowserPosition.resolve(channels.reversed(),channels[580].key,580))}
    @Test fun removedAndEmpty(){assertEquals(49,BrowserPosition.resolve(channels.take(50),channels[580].key,580));assertEquals(0,BrowserPosition.resolve(emptyList(),"gone",580))}
}
