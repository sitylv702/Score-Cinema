package com.niteowltv.player

import android.app.ActivityManager
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real activity dispatch, in-app fight alert, AlertPair and Media3 sessions. The
 * loopback playlist has no segments. This checks handoff and original-player
 * continuity and makes no claims about device decoding or the provider. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AlertPairTest {
    private enum class Case { WATCH, DISMISS, PAUSED, LIMIT }
    @Test fun watchThenBack() = exercise(Case.WATCH)
    @Test fun dismissKeepsPlayback() = exercise(Case.DISMISS)
    @Test fun pausedDoesNotRetune() = exercise(Case.PAUSED)
    @Test fun singleStreamDoesNotRetune() = exercise(Case.LIMIT)

    private fun exercise(action: Case) {
        val phone = BuildConfig.FLAVOR == "mobile"
        if (phone) RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app = RuntimeEnvironment.getApplication()
        Signature.init(app)
        val main = Shadows.shadowOf(Looper.getMainLooper())
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/second.m3u8") { exchange ->
            requests.incrementAndGet()
            val body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:30\n#EXT-X-MEDIA-SEQUENCE:10\n".toByteArray()
            exchange.responseHeaders.set("Content-Type", "application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val origin = "http://127.0.0.1:" + server.address.port
            val limit = if (action == Case.LIMIT) 1 else 2
            val account = Source(origin + "/list", limit=limit)
            val key = account.reservationKey()
            val one = Station("Original", "Sports", "A", origin + "/original.m3u8")
            val two = Station("Guest", "Sports", "B", origin + "/second.m3u8")
            val ctrl = Robolectric.buildActivity(PlayerActivity::class.java,
                Intent(app, PlayerActivity::class.java).putExtra("mode", "settings")).create().visible()
            val a = ctrl.get()
            ctrl.windowFocusChanged(true)
            Shadows.shadowOf(a.getSystemService(ActivityManager::class.java)).setMemoryClass(256)
            val alerts = PlayerActivity::class.java.getDeclaredMethod("getFightAlerts")
                .apply { isAccessible = true }.invoke(a) as FightAlertView
            try {
                val original = a.newTilePlayer()
                a.sources = listOf(account)
                a.lineup = Lineup(listOf(one,two), "", limit)
                a.mode = "live"
                a.full = true
                a.playing = one
                a.player = original
                a.screen = PlayerView(a).apply {
                    useController = false
                    player = original
                    isFocusableInTouchMode = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    setPadding(2, 3, 4, 5)
                }
                a.setContentView(a.screen)
                // Robolectric 4.14 shadows Activity.currentFocus independently from its window.
                // Mirror actual focus changes for production callers. Verify the view tree directly.
                a.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, next ->
                    Shadows.shadowOf(a).setCurrentFocus(next)
                }
                // The original item is installed once without starting a provider request.
                original.setMediaItem(MediaItem.fromUri(one.url))
                val item = requireNotNull(original.currentMediaItem)
                original.volume = 0.65f
                original.playWhenReady = action != Case.PAUSED
                val transitions = AtomicInteger()
                original.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        transitions.incrementAndGet()
                    }
                })
                assertTrue(Connections.take(a, key, limit))
                val root = a.findViewById<FrameLayout>(android.R.id.content)
                val w = if (phone) 824 else 1920
                val h = if (phone) 1784 else 1080
                fun layout() {
                    repeat(2) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                        root.layout(0,0,w,h)
                    }
                }
                fun keyEvent(actionCode: Int, code: Int, repeats: Int = 0) {
                    val t = SystemClock.uptimeMillis()
                    assertTrue("key " + code + " / " + actionCode,
                        a.dispatchKeyEvent(KeyEvent(t, t, actionCode, code, repeats)))
                }
                fun press(code: Int) {
                    keyEvent(KeyEvent.ACTION_DOWN, code)
                    keyEvent(KeyEvent.ACTION_UP, code)
                }
                fun unchanged(leases: Int = 1) {
                    assertSame(original, a.player)
                    assertSame(original, a.screen.player)
                    assertSame(one, a.playing)
                    assertEquals(item, original.currentMediaItem)
                    assertEquals(0, transitions.get())
                    assertEquals(leases, Connections.count(key))
                    assertEquals(0.65f, original.volume, 0f)
                    assertEquals(action != Case.PAUSED, original.playWhenReady)
                    assertFalse(a.isFinishing)
                    assertNull("A second activity would replace playback", Shadows.shadowOf(a).peekNextStartedActivity())
                }
                layout()
                assertTrue(a.screen.requestFocus())
                val focus = a.window.decorView.findFocus()
                assertSame(a.screen,focus)
                alerts.start()
                val now = System.currentTimeMillis()
                val route = GameSwitch.Route(two, null, null, Broadcast(two, "Main"))
                FightAlert.current.value = FightAlert.Notice("pair", "Local pairing", now, now, true, "MMA", route)
                main.idleFor(260, TimeUnit.MILLISECONDS)
                layout()
                assertTrue("Fight alert absent", alerts.visible)
                assertSame(focus, a.window.decorView.findFocus())
                unchanged()
                val card = requireNotNull(root.findViewWithTag<View>("director-top-bar"))
                fun button(label: String): Button {
                    val views = arrayListOf<View>()
                    card.findViewsWithText(views, label, View.FIND_VIEWS_WITH_TEXT)
                    return views.filterIsInstance<Button>().single()
                }
                assertFalse(card.hasFocus())
                press(KeyEvent.KEYCODE_MENU)
                assertTrue("Menu should select Dismiss", button("Dismiss").hasFocus())
                press(KeyEvent.KEYCODE_DPAD_LEFT)
                assertTrue(button("Watch Now").hasFocus())
                if (action == Case.DISMISS) {
                    press(KeyEvent.KEYCODE_DPAD_RIGHT)
                    assertTrue(button("Dismiss").hasFocus())
                }
                val ok = KeyEvent.KEYCODE_DPAD_CENTER
                keyEvent(KeyEvent.ACTION_DOWN, ok)
                assertTrue(alerts.visible)
                assertNull(a.alertPair)
                assertEquals(0, requests.get())
                unchanged()
                keyEvent(KeyEvent.ACTION_UP, ok)
                assertFalse(alerts.visible)
                if (action == Case.WATCH) {
                    val pair = requireNotNull(a.alertPair)
                    val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
                    while (root.findViewWithTag<MultiBoard>("alert-pair") == null && System.nanoTime() < end) {
                        assertSame(pair, a.alertPair)
                        main.idleFor(10, TimeUnit.MILLISECONDS)
                        Thread.sleep(5)
                    }
                    layout()
                    val board = requireNotNull(root.findViewWithTag<MultiBoard>("alert-pair"))
                    assertEquals(2, board.panes.size)
                    assertEquals(if (phone) 0 else w/2, board.panes[1].left)
                    assertEquals(if (phone) h/2 else 0, board.panes[1].top)
                    val secondary = (board.panes[1].getChildAt(0) as PlayerView).player!!
                    assertNotSame(original, secondary)
                    assertEquals(two.url, secondary.currentMediaItem?.localConfiguration?.uri?.toString())
                    assertTrue(secondary.playWhenReady)
                    assertEquals(0f, secondary.volume, 0f)
                    unchanged(2)
                    // A spurious repeat and release from the opening key must not close the pair.
                    keyEvent(KeyEvent.ACTION_DOWN, ok, 1)
                    keyEvent(KeyEvent.ACTION_UP, ok)
                    assertSame(pair, a.alertPair)
                    press(KeyEvent.KEYCODE_DPAD_RIGHT)
                    assertTrue(board.panes[1].hasFocus())
                    unchanged(2)
                    press(KeyEvent.KEYCODE_BACK)
                    assertNull(root.findViewWithTag<View>("alert-pair"))
                    assertNull(board.parent)
                } else {
                    assertEquals(0, requests.get())
                }
                main.idleFor(200, TimeUnit.MILLISECONDS)
                assertNull(a.alertPair)
                assertNull(root.findViewWithTag<View>("alert-pair"))
                assertSame(focus, a.window.decorView.findFocus())
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, a.screen.resizeMode)
                assertArrayEquals(intArrayOf(2,3,4,5), intArrayOf(a.screen.paddingLeft, a.screen.paddingTop,
                    a.screen.paddingRight, a.screen.paddingBottom))
                unchanged()
                println("PAIR " + BuildConfig.FLAVOR + " " + action +
                    " original item, player, focus, volume, resize and one lease intact")
            } finally {
                alerts.stop()
                a.alertPair?.close()
                a.release()
                ctrl.destroy()
            }
            assertEquals(0, Connections.count(key))
        } finally {
            server.stop(0)
        }
    }
}
