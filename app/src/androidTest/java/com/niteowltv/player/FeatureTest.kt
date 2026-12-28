package com.niteowltv.player

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeatureTest {
    @Test fun portableBackupRequiresCorrectPassphrase() {
        val sample = """{"subscriptions":[{"user":"fixture","pass":"example"}]}"""
        val password = "private fixture passphrase".toCharArray()
        try {
            val encrypted = String(Backup.encrypt(sample, password), Charsets.UTF_8)
            assertFalse(encrypted.contains("example"))
            assertEquals(sample, Backup.decrypt(encrypted, password))
            assertThrows(java.security.GeneralSecurityException::class.java) {
                Backup.decrypt(encrypted, "unrelated passphrase".toCharArray())
            }
        } finally {
            password.fill(' ')
        }
    }

    @Test fun sportsFilterAndAllEightTileLayouts() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val vault = Vault(ctx)
        val saved = vault.get()
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:-1 group-title=\"NFL\",Sunday football\nfixture.ts\n#EXTINF:-1 group-title=\"Weather\",Forecast\nforecast.ts\n"))
            vault.put(listOf(Source(server.url("/list").toString(), limit = 1)))
            val launch = Intent(ctx, PlayerActivity::class.java)
                .putExtra("mode", "sports")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ActivityScenario.launch<PlayerActivity>(launch).use { scenario ->
                val deadline = android.os.SystemClock.elapsedRealtime() + 45000
                var ready = false
                while (!ready && android.os.SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity { ready = it.sportsResult.isNotEmpty() }
                    if (!ready) Thread.sleep(200)
                }
                assertTrue("Sports list must use the supplied provider metadata", ready)
                scenario.onActivity { screen ->
                    assertEquals(listOf("Sunday football"), screen.sportsResult.map { it.name })
                    for (count in listOf(2, 3, 4, 6, 8, 9, 12)) {
                        screen.layoutCount = count
                        screen.multi()
                        assertEquals(count, screen.tileViews.size)
                        assertTrue(screen.decoderBudget() <= 1)
                    }
                }
            }
        } finally {
            vault.put(saved)
            server.shutdown()
        }
    }
}
