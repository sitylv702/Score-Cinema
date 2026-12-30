package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class ScoreCinemaOptimizationTest {
    @Test fun eventRequestSupportsConcurrentLaunchesAndBoundsHistory() {
        val created = (1..8).map { EventRequest(title = "Game $it") }
        try {
            created.forEach { EventRequest.register(it) }
            // Max 6 active requests retained; oldest 2 evicted
            assertNull(EventRequest.find(created[0].key))
            assertNull(EventRequest.find(created[1].key))
            for (i in 2..7) {
                assertSame(created[i], EventRequest.find(created[i].key))
            }
            // Removing one key preserves the others
            EventRequest.remove(created[5].key)
            assertNull(EventRequest.find(created[5].key))
            assertSame(created[7], EventRequest.find(created[7].key))
            assertSame(created[2], EventRequest.find(created[2].key))
        } finally {
            created.forEach { EventRequest.remove(it.key) }
        }
    }

    @Test fun windowRecoveryResetBlackClearsSustainedTimer() {
        val recovery = WindowRecovery()
        assertTrue(recovery.visibleOutput())
        recovery.blackSample(1000L, true)
        assertFalse(recovery.visibleOutput())
        recovery.resetBlack()
        assertTrue(recovery.visibleOutput())
    }

    @Test fun gameBroadcastsNormalAsciiMatchesUnicodePath() {
        assertEquals(" futbol espn hd ", GameBroadcasts.normal("Fútbol — ESPN+ (HD)!"))
        assertEquals(" nba lakers vs celtics ", GameBroadcasts.normal("NBA: Lakers vs. Celtics"))
        assertEquals(" espn2 ", GameBroadcasts.normal("  ESPN2  "))
        assertEquals("  ", GameBroadcasts.normal("   ---   "))
    }

    @Test fun dayDiscoveryRetainsLiveBestMatchesAndScalesFast() {
        val now = 1_767_000_000_000L
        val game = Match(
            "NBA/9001", "NBA", now - 15 * 60_000L,
            Side("Los Angeles Lakers", "LAL"),
            Side("Boston Celtics", "BOS"),
            "in", "Q2 05:12", listOf("ESPN"),
            verifiedAt = now
        )
        val directStation = Station(
            "Court 7 HD", "Sports Backup", "court7", "https://test.invalid/court7"
        )
        val filler = List(5_000) { idx ->
            Station(
                "Entertainment Channel $idx",
                "General ${idx % 12}",
                "ch$idx",
                "https://test.invalid/ch$idx"
            )
        }
        val channels = filler + directStation
        val best = listOf(EventCoverage.option(directStation, null, "Verified live matchup"))
        // Warm index once, then verify both correctness and lookup latency
        val warmed = DayDiscovery.find(game, channels, emptyMap(), now, best, null)
        assertTrue(
            "Expected live DayTier.BEST direct match to be retained",
            warmed.any { it.station.url == directStation.url && it.tier == DayTier.BEST }
        )
        val startedNs = System.nanoTime()
        val repeated = DayDiscovery.find(game, channels, emptyMap(), now, best, null)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNs)
        assertTrue(repeated.any { it.station.url == directStation.url && it.tier == DayTier.BEST })
        assertTrue("Expected 5000-channel DayDiscovery.find under 1500ms, got ${elapsedMs}ms", elapsedMs < 1500L)
    }

    @Test fun guardianProRoutesAndMultiBroadcastsFindAccurateMatchesAcross5000Channels() {
        val now = 1_767_000_000_000L
        val primary = Station("ESPN HD", "USA Sports", "espn", "https://test.invalid/espn-1")
        val mirror = Station("ESPN HD", "USA Sports", "espn", "https://test.invalid/espn-2")
        val otherFeed = Station("NBC Sports", "USA Sports", "nbcsn", "https://test.invalid/nbcsn")
        val noise = List(5_000) { idx ->
            Station("Movie $idx", "Movies ${idx % 10}", "m$idx", "https://test.invalid/m$idx")
        }
        val channels = noise + listOf(primary, mirror, otherFeed)
        val show = Show(now - 600_000L, now + 3_600_000L, "Los Angeles Lakers vs Boston Celtics", "Sports")
        val guide = mapOf(
            primary.key to listOf(show),
            mirror.key to listOf(show),
            otherFeed.key to listOf(show)
        )
        val routes = GuardianPro.routes(primary, primary.url, channels, guide, now)
        val routeUrls = routes.mapTo(HashSet()) { it.station.url }
        assertTrue("Expected same-name mirror route", mirror.url in routeUrls)
        assertTrue("Expected cross-channel live matchup route", otherFeed.url in routeUrls)

        val secondRoutes = GuardianPro.routes(primary, primary.url, channels, guide, now)
        assertEquals(routes.map { it.station.url }, secondRoutes.map { it.station.url })

        val game = Match(
            "NBA/9002", "NBA", now - 600_000L,
            Side("Los Angeles Lakers", "LAL"),
            Side("Boston Celtics", "BOS"),
            "in", "Q1 08:00", listOf("ESPN"),
            verifiedAt = now
        )
        val multi = MultiBroadcasts.find(primary, channels, guide, listOf(game), emptyList(), now)
        val multiUrls = multi.mapTo(HashSet()) { it.url }
        assertTrue("Expected MultiBroadcasts to return matching mirror/cross-channel feeds", otherFeed.url in multiUrls || mirror.url in multiUrls)
        assertFalse("Must exclude currently selected station URL", primary.url in multiUrls)
    }
}
