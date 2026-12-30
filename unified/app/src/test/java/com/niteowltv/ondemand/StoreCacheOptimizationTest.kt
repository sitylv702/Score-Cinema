package com.niteowltv.ondemand

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreCacheOptimizationTest {
    private lateinit var store: Store

    @Before fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("ondemand-niteowl.db")
        store = Store(ctx)
        val testKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        Store::class.java.getDeclaredField("secret\$delegate").apply {
            isAccessible = true
            set(store, lazyOf(testKey))
        }
    }

    @After fun tearDown() {
        store.close()
    }

    @Test fun writeReadPageAndMutationsStayCoherent() {
        store.write("settings", "theme", "elite")
        store.write("cache:view", "k1", "v1")
        store.write("cache:view", "k2", "v2")
        store.write("cache:other", "k3", "v3")
        store.write("temp", "t1", "tv1")

        // Cached read and page read
        assertEquals("v1", store.read("cache:view", "k1")?.second)
        val page = store.page("cache:view", listOf("k1", "k2", "missing"))
        assertEquals(mapOf("k1" to "v1", "k2" to "v2"), page)

        // del removes from cache and DB
        store.del("cache:view", "k1")
        assertNull(store.read("cache:view", "k1"))
        assertEquals(mapOf("k2" to "v2"), store.page("cache:view", listOf("k1", "k2")))

        // expire must evict cache and expose ts == 0L from SQLite
        store.expire()
        val expired = store.read("cache:view", "k2")
        assertNotNull(expired)
        assertEquals(0L, expired!!.first)
        assertEquals("v2", expired.second)

        // purge removes only the targeted bucket
        store.purge("temp")
        assertNull(store.read("temp", "t1"))
        assertEquals("elite", store.read("settings", "theme")?.second)

        // clearCache clears cache:* while keeping settings
        store.clearCache()
        assertNull(store.read("cache:view", "k2"))
        assertNull(store.read("cache:other", "k3"))
        assertEquals("elite", store.read("settings", "theme")?.second)
    }

    @Test fun oversizedOverwriteEvictsPreviousCachedValue() {
        store.write("settings", "blob", "small")
        assertEquals("small", store.read("settings", "blob")?.second)

        val large = "x".repeat(70_000)
        store.write("settings", "blob", large)
        assertEquals(large, store.read("settings", "blob")?.second)

        val page = store.page("settings", listOf("blob"))
        assertEquals(large, page["blob"])
    }

    @Test fun multiProfileIsolationAndDeleteProfileRecordsInvalidation() {
        val second = store.profiles.edit(
            JSONObject().put("name", "Guest").put("avatar", "moon"),
            create = true
        )
        store.asProfile(Profiles.PRIMARY) {
            store.write("ui", "favorites", "[\"primary-fav\"]")
            assertEquals("[\"primary-fav\"]", store.read("ui", "favorites")?.second)
        }
        store.asProfile(second) {
            assertNull(store.read("ui", "favorites"))
            store.write("ui", "favorites", "[\"guest-fav\"]")
            assertEquals("[\"guest-fav\"]", store.read("ui", "favorites")?.second)
        }
        // Delete second profile records and verify cache is invalidated
        store.deleteProfileRecords(second)
        store.asProfile(second) {
            assertNull(store.read("ui", "favorites"))
        }
        store.asProfile(Profiles.PRIMARY) {
            assertEquals("[\"primary-fav\"]", store.read("ui", "favorites")?.second)
        }
    }

    @Test fun corruptCacheRowIsDeletedAndReturnsNull() {
        val garbage = ByteArray(48) { it.toByte() }
        store.writableDatabase.execSQL(
            "INSERT OR REPLACE INTO records(bucket,k,v,ts) VALUES(?,?,?,?)",
            arrayOf("cache:corrupt", "bad", garbage, System.currentTimeMillis())
        )
        assertNull(store.read("cache:corrupt", "bad"))
        store.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM records WHERE bucket='cache:corrupt' AND k='bad'",
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(0, cursor.getInt(0))
        }
    }
}
