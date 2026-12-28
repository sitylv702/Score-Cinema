package com.niteowltv.player

import android.view.View
import android.widget.ImageView
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class Sports214Test {
    private fun station(name: String, group: String, id: String) =
        Station(name, group, id, "https://example.invalid/live/$id", streamId=id)

    @Test fun mixedPpvRequiresIndependentEvidenceAndHotDirectoryTracksChangedOwners() {
        val movie=station("Alien vs Predator", "Boxing PPV", "ufc-east")
        val listed=station("PPV 09", "US PPV", "legacy-boxing-9")
        val bare=station("BKFC 83", "US PPV", "3")
        val rows=listOf(movie,listed,bare)
        val index=SportsIndex(rows)
        val saved=SportsDirectory.remember(rows,index)
        try {
            assertSame(saved,SportsDirectory.find(rows))
            assertNull(SportsDirectory.find(rows.reversed()))
            assertEquals(listOf(bare),saved.initial["PPV Events"])
            assertEquals(listOf(bare),saved.initial["Boxing"])
            assertEquals(listOf(bare),SportsCatalog.legacyGroups(rows)[SportsCatalog.ALL])
            val listings=mapOf(listed.key to listOf(Show(20,50,"Heavyweight Boxing","Sport")))
            val update=index.update(listings,25,owner=Any())
            assertEquals(listOf(listed,bare),update["PPV Events"])
            val next=index.update(emptyMap(),26,keys=emptySet(),owner=Any())
            assertEquals(listOf(bare),next["PPV Events"])
            assertEquals(listOf(bare),saved.initial["PPV Events"])
        } finally { SportsDirectory.trim() }
    }

    @Test fun bundledIconsResolveOnBothFreshAndRecycledRows() {
        val host=Robolectric.buildActivity(PlayerActivity::class.java).create()
        try {
            val ctx=host.get()
            val loader=LogoLoader(CoroutineScope(Dispatchers.Main.immediate))
            val row=ImageView(ctx)
            val names=Scoreboards.feeds.keys+listOf("UFC","BKFC","MMA","WWE","AEW","Boxing","MotoGP","Wrestling","Golf")
            var previousId=0
            for (name in names) {
                val id=SportsMarks.forLeague(name)
                assertNotEquals(name,R.drawable.sports_icon_0,id)
                val previousDrawable=row.drawable
                loader.bind(row,"",id)
                assertNotNull(name,row.drawable)
                if(id!=previousId)assertNotSame(name,previousDrawable,row.drawable)
                previousId=id
            }
            assertNotEquals(SportsMarks.forLeague("WNBA"),SportsMarks.forLeague("NBA"))
            assertNotEquals(SportsMarks.forLeague("BKFC"),SportsMarks.forLeague("UFC"))
        } finally { host.destroy() }
    }

    @Test fun cachedSportsBindsRowsBeforeMediaInflationAndExplicitFullscreenPlaysImmediately() {
        val server=okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(404))
        server.start()
        val host=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        try {
            val a=host.get()
            val rows=List(12){i->station("NFL $i","Sports",i.toString()).copy(url=server.url("/$i.ts").toString())}
            SportsDirectory.remember(rows,SportsIndex(rows))
            a.sources=listOf(Source(server.url("/list").toString()))
            a.lineup=Lineup(rows,"",12)
            a.sports()
            assertEquals(12,a.channels.adapter.count)
            assertNull(a.player)
            assertEquals(0,server.requestCount)
            a.expand(true)
            assertTrue(a.full)
            assertSame(rows.first(),a.playing)
            assertSame(a.player,a.screen.player)
            assertNotNull(a.player)
            a.expand(false)
            assertEquals(12,a.channels.adapter.count)
        } finally { host.pause().stop().destroy();SportsDirectory.trim();server.shutdown() }
    }

    @Test fun warmSportsOpensACompleteCachedLineupAndBindsVisibleRows() {
        val lineup=List(10000){i->station(if(i%4==0)"NFL Network $i" else "Weather $i",if(i%4==0)"Sports" else "Weather",i.toString())}
        val startBuild=System.nanoTime()
        val index=SportsIndex(lineup)
        SportsDirectory.remember(lineup,index)
        val buildMs=(System.nanoTime()-startBuild)/1e6
        val host=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val times=mutableListOf<Double>()
        val view=host.get()
        try {
            view.lineup=Lineup(lineup,"",12)
            repeat(6){i->
                val start=System.nanoTime()
                view.sports()
                val decor=view.window.decorView
                decor.measure(View.MeasureSpec.makeMeasureSpec(1536,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(864,View.MeasureSpec.EXACTLY))
                decor.layout(0,0,1536,864)
                val elapsed=(System.nanoTime()-start)/1e6
                assertEquals(2500,view.channels.adapter.count)
                assertTrue("Visible Sports rows",view.channels.childCount>0)
                if(i>0)times.add(elapsed)
            }
            println(String.format(Locale.US,"Sports214 10000 channels classification %.2f ms; Sports entry through visible row layout median %.2f ms, range %.2f–%.2f ms (5 warm host samples)",buildMs,times.sorted()[2],times.minOrNull(),times.maxOrNull()))
        } finally { host.pause().stop().destroy();SportsDirectory.trim() }
    }
}
