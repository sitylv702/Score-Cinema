package com.niteowltv.player

import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class ClassicNavigationTest {
    private val station=Station("KLAS","Local","cbs","https://example.invalid/fixture")
    private fun walk(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(walk(v.getChildAt(i)))
    }

    @Test fun playerMenuLaunchesSeparateGridAndRetainsGameDay(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get()
        try {
            host.mode="gameday"
            host.screen=PlayerView(host)
            host.playing=station
            val dashboard=host.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            host.providerPlayback.standalone()
            val choices=ShadowAlertDialog.getLatestAlertDialog().listView
            assertEquals("MultiView Pro",choices.adapter.getItem(3))
            choices.performItemClick(null,3,3)
            val next=shadowOf(host as Activity).nextStartedActivity
            assertEquals("multi",next.getStringExtra("mode"))
            assertEquals(station.key,next.getStringExtra("initial-multi-station"))
            assertEquals("gameday",host.mode);assertFalse(host.isFinishing)
            assertSame(dashboard,host.findViewById<ViewGroup>(android.R.id.content).getChildAt(0))
            val child=Robolectric.buildActivity(PlayerActivity::class.java,next).setup()
            try{child.get().multi();child.get().onBackPressed();assertTrue(child.get().isFinishing)}
            finally{child.pause().stop().destroy()}
        }finally{controller.pause().stop().destroy()}
    }

    @Test fun favoriteMenuPersistsWithoutReplacingPlayer(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get()
        try{
            host.sources=listOf(Source("https://example.invalid/list"));host.lineup=Lineup(listOf(station),"",1)
            host.playing=station;host.mode="gameday"
            val original=ExoPlayer.Builder(host).build();host.player=original
            for(label in listOf("Add to Favorites","Remove from Favorites")){
                host.playbackMenu()
                val dialog=ShadowAlertDialog.getLatestAlertDialog()
                assertEquals(label,dialog.listView.adapter.getItem(0))
                dialog.listView.performItemClick(null,0,0)
                assertEquals(label.startsWith("Add"),station.key in host.favorites())
                assertSame(original,host.player);assertEquals(station,host.playing)
            }
        }finally{controller.pause().stop().destroy()}
    }

    @Test fun heldDownStaysInGuideAndFooterHasIntentionalEntry(){
        val controller=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=controller.get()
        val stations=(1..12).map{station.copy(name="Local $it",url=station.url+it)}
        val guide=OfficialGuide(host,{}, {},stations)
        try{
            guide.open()
            val grid=guide.grid
            val method=View::class.java.getDeclaredMethod("getListenerInfo").apply{isAccessible=true}
            val info=method.invoke(grid)
            val field=info.javaClass.getDeclaredField("mOnKeyListener").apply{isAccessible=true}
            val handler=field.get(info) as View.OnKeyListener
            val down=KeyEvent.KEYCODE_DPAD_DOWN
            val held=KeyEvent(0,500,KeyEvent.ACTION_DOWN,down,5,0,0,0,KeyEvent.FLAG_LONG_PRESS)
            assertFalse("The list handles repeated Down while more rows remain",handler.onKey(grid,down,held))
            val index=OfficialGuide::class.java.getDeclaredField("index").apply{isAccessible=true}
            index.setInt(guide,stations.lastIndex)
            assertTrue("Last row consumes Down",handler.onKey(grid,down,held))
            val menu=KeyEvent.KEYCODE_MENU
            handler.onKey(grid,menu,KeyEvent(KeyEvent.ACTION_DOWN,menu))
            val dialog=ShadowAlertDialog.getLatestAlertDialog()
            assertTrue((0 until dialog.listView.count).any{dialog.listView.adapter.getItem(it)=="Guide actions…"})
        }finally{guide.close();controller.pause().stop().destroy()}
    }
}
