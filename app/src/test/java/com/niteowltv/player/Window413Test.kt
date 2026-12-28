package com.niteowltv.player
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import android.view.View
import android.graphics.drawable.ColorDrawable

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class Window413Test{
    @Test fun providerIsolationInterruptedBatchesAndLaterReplacement(){
        val app=RuntimeEnvironment.getApplication()
        val t=System.currentTimeMillis()
        val index=GuideListingIndex(app,"windows-413-$t")
        val other=GuideListingIndex(app,"other-413-$t")
        val pages=GuidePages.Store(app.cacheDir)
        fun snapshot(offset:Int)=GuideCache.Snapshot(t+offset,(0 until 600).associate{i->
            "k$i" to pages.freeze(List(72){n->Show(t+n*3600000L,t+(n+1)*3600000L,"$offset/$i/$n","","")})
        })
        index.replace(snapshot(0))
        other.replace(snapshot(1))
        val keys=(200..210).map{"k$it"}
        fun checkRows(db:GuideListingIndex,version:Int){
            val rows=db.window(keys,t+100,t+3*3600000L,"k205")
            assertEquals(11,rows.size)
            assertEquals(6,rows.getValue("k205").size)
            assertEquals("$version/205/0",rows.getValue("k205").first().title)
            assertEquals(3,rows.getValue("k210").size)
        }
        var batch=0
        assertThrows(IOException::class.java){
            index.replace(snapshot(2)){
                if(++batch==3){checkRows(index,0);throw IOException("Simulated interrupted batch")}
            }
        }
        checkRows(index,0);checkRows(other,1)
        index.replace(snapshot(3))
        checkRows(index,3);checkRows(other,1)
    }
    @Test fun incompleteReplacementDoesNotPoisonLastGoodPlaylist(){
        MockWebServer().use{server->
            server.start()
            val s=Source(server.url("/feed").toString())
            val line="#EXTINF:-1 group-title=\"A\",Alpha\nx.ts\n"
            server.enqueue(MockResponse().setBody("#EXTM3U\n"+line+line+line.replace("\"A\"","\"B\"")))
            val initial=Feeds.openLineup(s,true)
            assertEquals(listOf("A","B"),initial.channels.map{it.group})
            server.enqueue(MockResponse().setBody("#EXTM3U\n"+line+"#EXTINF:-1,Incomplete"))
            assertThrows(Exception::class.java){Feeds.openLineup(s,true)}
            assertSame(initial,Feeds.lastKnown(s))
            server.enqueue(MockResponse().setBody("#EXTM3U\n"+line+"#EXTINF:-1,New\ny.ts"))
            assertEquals("New",Feeds.openLineup(s,true).channels.last().name)
        }
    }
    @Test fun dockIndicatorsClearOnFocusLossAndTouch(){
        val host=Robolectric.buildActivity(PlayerActivity::class.java).get()
        val dock=EliteDock.build(host){}
        val home=dock.findViewWithTag<View>("dock-home").background
        home.state=intArrayOf(android.R.attr.state_focused,android.R.attr.state_window_focused)
        if(!host.isHandheld())assertFalse(home.current is ColorDrawable)
        else assertEquals(0,(home.current as ColorDrawable).color)
        home.state=intArrayOf(android.R.attr.state_window_focused,android.R.attr.state_selected)
        assertEquals(0,(home.current as ColorDrawable).color)
        home.state=intArrayOf(android.R.attr.state_pressed)
        assertFalse(home.current is ColorDrawable)
        home.state=intArrayOf()
        assertEquals(0,(home.current as ColorDrawable).color)
    }
}
