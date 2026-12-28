package com.niteowltv.player

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

/** Sweep the actual popup's input boundary. A false return means the original
 * player or Android still owns the event. This simulation includes key codes
 * that hardware and the OS may never deliver to an application. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteSweepTest {
    @Test fun allAndroidKeyCodes() {
        val flavor = BuildConfig.FLAVOR
        val phone = flavor == "mobile"
        if (phone) RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app = RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl = Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app, PlayerActivity::class.java).putExtra("mode", "settings")).create().visible()
        val a = ctrl.get()
        ctrl.windowFocusChanged(true)
        val popup = SportsDirector::class.java.getDeclaredField("popup")
            .apply { isAccessible = true }.get(a.director) as DirectorPopup
        try {
            a.mode = "live"
            a.full = true
            val original = PlayerView(a).apply {
                useController = false
                isFocusableInTouchMode = true
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            a.screen = original
            a.setContentView(original)
            // Robolectric 4.14 shadows Activity.currentFocus independently from its window.
            // Mirror actual focus changes for production callers. Verify the view tree directly.
            a.window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, next ->
                Shadows.shadowOf(a).setCurrentFocus(next)
            }
            val root = requireNotNull(a.findViewById<FrameLayout>(android.R.id.content))
            val w = if (phone) 824 else 1920
            val h = if (phone) 1784 else 1080
            val main = Shadows.shadowOf(Looper.getMainLooper())
            fun layout() {
                repeat(2) {
                    root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                    root.layout(0, 0, w, h)
                }
            }
            layout()
            assertTrue(original.requestFocus())
            assertTrue(a.window.decorView.hasWindowFocus())
            var watches = 0
            var dismissals = 0
            lateinit var panel: View
            lateinit var watch: Button
            lateinit var dismiss: Button
            fun action(label: String): Button {
                val views = arrayListOf<View>()
                panel.findViewsWithText(views, label, View.FIND_VIEWS_WITH_TEXT)
                return views.filterIsInstance<Button>().single()
            }
            fun show() {
                assertFalse(popup.visible)
                assertSame(original, a.window.decorView.findFocus())
                val now = System.currentTimeMillis()
                val game = Match("NFL/test", "NFL", now - 900000L,
                    Side("New England Patriots", "NE", score="24"),
                    Side("Buffalo Bills", "BUF", score="21"),
                    "in", "Q4  02:18", emptyList(), verifiedAt=now)
                popup.show("Close game", game.detail, game, listOf(
                    "WATCH NOW" to { watches++; popup.dismiss() },
                    "DISMISS" to { dismissals++; popup.dismiss() }
                ), alsoBrowsing=true)
                layout()
                main.idleFor(250, TimeUnit.MILLISECONDS)
                layout()
                panel = requireNotNull(root.findViewWithTag<View>("director-top-bar"))
                watch = action("Watch Now")
                dismiss = action("Dismiss")
                assertSame(original, a.window.decorView.findFocus())
                assertFalse(panel.hasFocus())
                assertFalse(watch.isFocusable)
                assertFalse(dismiss.isFocusable)
            }
            val expected = EliteMetal.notice(w, h, a.isHandheld())
            fun render(name: String) {
                layout()
                val actual = panel.layoutParams as FrameLayout.LayoutParams
                assertEquals(Gravity.BOTTOM or Gravity.LEFT, actual.gravity)
                assertEquals(expected.width, panel.width)
                assertEquals(expected.height, panel.height)
                assertEquals(root.paddingLeft + expected.leftMargin, panel.left)
                assertEquals(h - root.paddingBottom - expected.bottomMargin, panel.bottom)
                assertTrue(panel.isShown && watch.isShown && dismiss.isShown)
                println("BOUNDS $flavor $name ${w}x$h left=${panel.left} bottom=${h-panel.bottom} panel=${panel.width}x${panel.height}")
                val path = System.getenv("D")?.let { File(it, "render") } ?: return
                path.mkdirs()
                val image = Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)
                try {
                    panel.draw(Canvas(image))
                    File(path, "$flavor-$name.png").outputStream().use {
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally { image.recycle() }
            }
            val down = KeyEvent.ACTION_DOWN
            val up = KeyEvent.ACTION_UP
            val menu = KeyEvent.KEYCODE_MENU
            val ok = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
            val named = KeyEvent::class.java.fields.filter { it.name.startsWith("KEYCODE_") &&
                it.type == Int::class.javaPrimitiveType }.map { it.getInt(null) }.toSet()
            val codes = ((0..KeyEvent.getMaxKeyCode()).toSet() + named).sorted()
            assertTrue(codes.size > 300)
            fun send(code: Int, action: Int, repeat: Int = 0): Boolean {
                val t = SystemClock.uptimeMillis()
                return popup.key(KeyEvent(t, t, action, code, repeat))
            }
            fun press(code: Int, held: Boolean = false) {
                send(code, down)
                if (held) {
                    send(code, down, 1)
                    send(code, down, 2)
                }
                send(code, up)
            }
            fun enter() {
                assertTrue(send(menu, down))
                assertTrue(send(menu, up))
                assertSame("Menu must default to Dismiss", dismiss, a.window.decorView.findFocus())
            }
            fun selectWatch() {
                if (!popup.visible) show()
                if (!panel.hasFocus()) enter()
                if (!watch.hasFocus()) press(KeyEvent.KEYCODE_DPAD_LEFT)
                assertSame(watch, a.window.decorView.findFocus())
            }
            show()
            render("passive")
            for (code in codes) {
                val label = "Passive code $code"
                send(code, up)
                assertSame(label, original, a.window.decorView.findFocus())
                if (code != menu) {
                    for (sequence in listOf(listOf(0), listOf(0, 1, 2))) {
                        for (r in sequence) assertFalse(label, send(code, down, r))
                        assertFalse(label, send(code, up))
                    }
                }
                assertSame(label, original, a.window.decorView.findFocus())
                assertTrue(label, popup.visible)
                assertEquals(label, 0, watches + dismissals)
            }
            enter()
            render("dismiss")
            selectWatch()
            render("watch")
            for (code in codes) {
                val label = "Focused code $code"
                selectWatch()
                send(code, up)
                assertEquals("Orphan release $code", 0, watches + dismissals)
                if (code !in ok) {
                    selectWatch()
                    press(code)
                    assertEquals(label, 0, watches + dismissals)
                }
                selectWatch()
                press(code, held=true)
                assertEquals("Held code $code", 0, watches + dismissals)
            }
            selectWatch()
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertSame(dismiss, a.window.decorView.findFocus())
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertSame(watch, a.window.decorView.findFocus())
            press(KeyEvent.KEYCODE_BACK)
            assertSame(original, a.window.decorView.findFocus())
            assertEquals(0, watches + dismissals)
            for ((i, code) in ok.withIndex()) {
                for (chooseWatch in listOf(true, false)) {
                    if (!popup.visible) show()
                    if (!panel.hasFocus()) enter()
                    if (chooseWatch) selectWatch()
                    assertSame(if (chooseWatch) watch else dismiss, a.window.decorView.findFocus())
                    val count = watches + dismissals
                    assertTrue(send(code, down))
                    assertEquals("Down alone $code", count, watches + dismissals)
                    assertTrue(send(code, up))
                    assertFalse(popup.visible)
                    send(code, up)
                    assertEquals("Matched release $code", count + 1, watches + dismissals)
                    assertEquals(i + 1, watches)
                    assertEquals(i + if (chooseWatch) 0 else 1, dismissals)
                    assertSame(original, a.window.decorView.findFocus())
                }
            }
            println("SWEEP $flavor API35 codes=${codes.size} named=${named.size} range=${codes.first()}..${codes.last()} " +
                "passiveFallthrough=${codes.size-1} focusedNonConfirm=${codes.size-ok.size} heldOrOrphanActions=0 " +
                "explicitWatch=$watches explicitDismiss=$dismissals")
        } finally {
            popup.dismiss()
            ctrl.destroy()
        }
    }
}
