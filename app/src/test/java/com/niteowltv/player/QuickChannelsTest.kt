package com.niteowltv.player
import org.junit.Assert.*
import org.junit.Test
class QuickChannelsTest {
    private val one=Station("One","News","1","https://example.invalid/1")
    private val two=one.copy(name="Two",url="https://example.invalid/2")
    @Test fun recentOrderFiltersMissingAndDuplicateStreams(){
        val index=mapOf("one" to one,"two" to two,"alias" to one.copy(name="Alias"))
        assertEquals(listOf(two,one),PlaybackChannels.resolve(listOf("two","gone","one","alias","two"),index))
    }
    @Test fun emptyFavoritesRemainEmpty(){assertTrue(PlaybackChannels.resolve(emptyList(),mapOf(one.key to one)).isEmpty())}
    @Test fun onlyUpwardSwipesOpen(){
        assertTrue(PlaybackChannels.swipe(4f,-60f,42));assertFalse(PlaybackChannels.swipe(0f,-20f,42))
        assertFalse(PlaybackChannels.swipe(-90f,-50f,42));assertFalse(PlaybackChannels.swipe(0f,80f,42))
    }
}
