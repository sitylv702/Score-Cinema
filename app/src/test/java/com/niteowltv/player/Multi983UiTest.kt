package com.niteowltv.player

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.exoplayer.ExoPlayer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Multi983UiTest{
    @Test fun independentReplacementPreservesOtherPlayerAndAudio(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=c.get()
        try{
            host.sources=listOf(Source("https://example.invalid/list"))
            host.multi()
            val a=Station("Domestic","NFL","a","https://example.invalid/a")
            val b=a.copy(name="Second",id="b",url="https://example.invalid/b")
            val alt=a.copy(name="International",id="c",url="https://example.invalid/c")
            val first=ExoPlayer.Builder(host).build();val second=ExoPlayer.Builder(host).build()
            host.tiles[0]=first;host.tiles[1]=second;host.assigned[0]=a;host.assigned[1]=b
            first.volume=0f;second.volume=1f;host.primary=1
            host.attach(0,alt,followFocus=false)
            assertSame(first,host.tiles[0]);assertSame(second,host.tiles[1])
            assertEquals(listOf(alt.key,b.key),host.currentSlots())
            assertEquals(1,host.primary);assertEquals(1f,second.volume,0f)
            assertEquals(0,second.mediaItemCount)
        }finally{c.pause().stop().destroy()}
    }
    @Test fun gameDayRowIsNativeAndOnlyFocusDrawsBorder(){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val host=c.get()
        val day=GameDay(host,{emptyMap()},{},{},{},{})
        try{
            day.open();day.close()
            val board=host.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as GameBoard
            val views=(0 until board.childCount).map(board::getChildAt)
            val list=views.filterIsInstance<SportsPanel>().single().list
            val row=list.adapter.getView(1,null,list) as ViewGroup
            assertEquals("Game Day",row.contentDescription)
            assertEquals("Game Day",(row.getChildAt(1) as TextView).text)
            val bg=list.selector as android.graphics.drawable.StateListDrawable
            bg.state=intArrayOf(android.R.attr.state_selected)
            val idle=bg.current
            bg.state=intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused)
            assertNotSame(idle,bg.current)
        }finally{day.close();c.pause().stop().destroy()}
    }
}
