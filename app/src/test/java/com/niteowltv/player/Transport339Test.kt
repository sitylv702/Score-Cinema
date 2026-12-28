package com.niteowltv.player

import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.SeekBar
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Transport339Test {
    private fun View.all():Sequence<View> = sequence{
        yield(this@all)
        if(this@all is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).all())
    }
    @Test fun mediaKeysAndTouchPreserveOneLeaseAndNoFalseRestart(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        val station=Station("Test","Sport","1","https://fixture.invalid/one")
        val account=Source("https://fixture.invalid/playlist",limit=1)
        try{
            a.sources=listOf(account);a.lineup=Lineup(listOf(station),"",1)
            a.guide(true);a.tune(station);a.expand(true)
            val ex=requireNotNull(a.player)
            a.screen.performClick()
            val root=a.window.decorView
            fun find(label:String)=root.all().filterIsInstance<Button>().first{it.text==label}
            assertFalse(root.all().filterIsInstance<Button>().any{it.text.toString() in listOf("Floating Window","RESTART SHOW")})
            assertTrue(find("Recent Channels").isEnabled);assertTrue(find("Player").isEnabled)
            assertFalse(root.all().filterIsInstance<SeekBar>().any{it.contentDescription=="Seek in available buffer"})
            ex.pause()
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MEDIA_PLAY));assertTrue(ex.playWhenReady)
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_MEDIA_PAUSE));assertFalse(ex.playWhenReady)
            assertSame(ex,a.player);assertEquals(1,Connections.count(account.reservationKey()))
            a.release();assertEquals(0,Connections.count(account.reservationKey()))
        }finally{c.pause().stop().destroy()}
    }
}
