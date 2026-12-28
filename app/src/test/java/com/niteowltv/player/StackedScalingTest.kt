package com.niteowltv.player

import android.app.AlertDialog
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class StackedScalingTest {
    @Test fun defaultsAndOverridesAcrossLayouts() {
        for (size in MultiLayout.sizes) for (expanded in listOf(false, true)) {
            for (saved in listOf(null, "FIT", "FILL", "STRETCH", "invalid")) {
                val expected = if (size == 2 && !expanded && saved in listOf("FILL", "STRETCH")) saved else "FIT"
                assertEquals(expected, StackedScaling.effective(saved, size, expanded).name)
            }
        }
    }

    @Test fun fullHdSourceInOneStackedPane() {
        val frame = AspectRatioFrameLayout(org.robolectric.RuntimeEnvironment.getApplication())
        frame.setAspectRatio(16f / 9f)
        fun exact(value: Int) = android.view.View.MeasureSpec.makeMeasureSpec(value, android.view.View.MeasureSpec.EXACTLY)
        fun geometry(mode: Int): Pair<Int, Int> {
            frame.resizeMode = mode
            frame.measure(exact(1920), exact(540))
            return frame.measuredWidth to frame.measuredHeight
        }
        assertEquals(960 to 540, geometry(AspectRatioFrameLayout.RESIZE_MODE_FIT))
        assertEquals(1920 to 1080, geometry(AspectRatioFrameLayout.RESIZE_MODE_ZOOM))
        assertEquals(1920 to 540, geometry(AspectRatioFrameLayout.RESIZE_MODE_FILL))
    }

    private fun choose(prefix: String) {
        val dialog: AlertDialog = ShadowAlertDialog.getLatestAlertDialog()
        val list = dialog.listView
        val index = (0 until list.count).single { list.adapter.getItem(it).toString().startsWith(prefix) }
        list.performItemClick(null, index, list.adapter.getItemId(index))
    }

    @Test fun scalingMenuUpdatesBothExistingPlayersAndRestoresAfterFullscreen() {
        val controller = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val activity = controller.get()
        try {
            activity.multi()
            val players = List(2) { i ->
                ExoPlayer.Builder(activity).build().also { player ->
                    activity.tiles[i] = player
                    activity.assigned[i] = Station("Test $i", "Test", "id$i", "https://example.invalid/$i")
                    player.volume = if (i == 0) 1f else 0f
                    activity.displayTile(i)
                }
            }
            fun checkMode(expected: Int) {
                for ((i, player) in players.withIndex()) {
                    val view = activity.tileViews[i].getChildAt(0) as PlayerView
                    assertSame(player, view.player)
                    assertEquals(expected, view.resizeMode)
                    assertEquals(if (i == 0) 1f else 0f, player.volume, 0f)
                }
            }
            checkMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
            for ((label, mode) in listOf("Fill" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    "Stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL)) {
                val pane=activity.tileViews[0]
                pane.performLongClick()
                val board=pane.parent as MultiBoard
                val options= arrayListOf<android.view.View>()
                board.findViewsWithText(options,"Video scaling",android.view.View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
                options.single().performClick()
                board.showControls(false)
                choose(label)
                checkMode(mode)
                activity.tileMenu(0)
                val popup=ShadowAlertDialog.getLatestAlertDialog().listView
                assertEquals(listOf("Change Channel","Channels Broadcasting This Game","Fullscreen","Remove Screen","Audio tracks"),(0 until popup.count).map{popup.adapter.getItem(it)})
                choose("Fullscreen")
                checkMode(AspectRatioFrameLayout.RESIZE_MODE_FIT)
                fun press(key:Int)=activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,key))
                press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
                assertEquals(1,activity.tileExpanded)
                assertEquals(1f,players[1].volume,0f);assertEquals(0f,players[0].volume,0f)
                press(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
                assertEquals(0,activity.tileExpanded)
                activity.onBackPressed()
                assertNull(activity.tileExpanded)
                assertTrue(activity.tileViews[0].hasFocus())
                checkMode(mode)
            }
        } finally {
            controller.pause().stop().destroy()
        }
        val reopened = Robolectric.buildActivity(PlayerActivity::class.java).setup()
        try {
            assertEquals("STRETCH", reopened.get().pref.getString("stacked-scaling", null))
        } finally {
            reopened.pause().stop().destroy()
        }
    }
}
