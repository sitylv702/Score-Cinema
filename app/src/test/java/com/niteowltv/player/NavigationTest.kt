package com.niteowltv.player

import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "land")
class NavigationTest {
    @Test fun dashboardCardsOpenCorrectDestination() {
        val screen = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        for ((name, mode) in mapOf("live" to "live", "sports" to SportsCenter.MODE, "multi" to "multi")) {
            val card = requireNotNull(screen.window.decorView.findViewWithTag<View>("card-$name"))
            assertTrue(card.isFocusable)
            assertTrue(card.performClick())
            assertEquals(mode, shadowOf(screen).nextStartedActivity.getStringExtra("mode"))
        }
    }

    @Test fun selectingChannelExpandsAndBackRestoresGuide() {
        val screen = Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        val station = Station("Fixture", "Local", "id", "https://example.invalid/live")
        screen.lineup = Lineup(listOf(station), "", 1)
        // Isolate the navigation path from the independent on-device decoder test.
        screen.stopped = true
        screen.playing = station
        screen.guide()
        screen.channels.performItemClick(null, 0, 0)
        assertTrue(screen.full)
        screen.onBackPressed()
        assertFalse(screen.full)
        assertEquals(0, screen.position)
        assertEquals(station, screen.playing)
        assertEquals(View.VISIBLE, screen.middle.visibility)
    }

    @Test fun sportsMetadataFiltersAndLayoutsRespectSingleConnection() {
        val screen = Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        val sport = Station("One", "NFL", "one", "https://example.invalid/one")
        screen.lineup = Lineup(listOf(sport, Station("Two", "News", "two", "https://example.invalid/two")), "", 1)
        screen.sources=listOf(Source("https://example.invalid/list",limit=1))
        screen.stopped=true
        screen.sports()
        awaitSports(screen)
        assertEquals(listOf(sport), screen.sportsResult)
        for (count in screen.layouts) {
            screen.layoutCount = count
            screen.multi()
            assertEquals(count, screen.tileViews.size)
            assertTrue(screen.decoderBudget() <= 1)
        }
    }

    private fun awaitSports(screen:PlayerActivity){
        val deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while(screen.sportsResult.isEmpty() && System.nanoTime()<deadline){
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test fun sportsSearchHidesMovieWhileLiveAndFavoritesRetainIt(){
        val screen=Robolectric.buildActivity(PlayerActivity::class.java).setup().get()
        val fight=Station("PPV Boxing","PPV","fight","https://fixture.invalid/fight")
        val movie=Station("PPV Movie","PPV","film","https://fixture.invalid/film")
        screen.lineup=Lineup(listOf(fight,movie),"",1)
        screen.sources=listOf(Source("https://fixture.invalid/channels"));screen.stopped=true
        screen.toggle(movie);screen.sports();awaitSports(screen)
        screen.query="PPV";screen.renderLists()
        assertEquals(listOf(fight),screen.filtered)
        assertEquals(listOf(fight,movie),screen.groupsMap()["All channels"])
        assertEquals(listOf(movie),screen.groupsMap()["Favorites"])
    }
}
