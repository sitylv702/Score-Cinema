package com.niteowltv.player

import android.content.Intent
import android.graphics.*
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RankTransitionTest{
    private val mobile get()=BuildConfig.FLAVOR=="mobile"
    private val source=File("build/standings-replay")
    private val output=File("build/rank-frames/"+BuildConfig.FLAVOR)
    private val w get()=if(mobile)824 else 1920
    private val h get()=if(mobile)1784 else 1080
    private fun View.desc():Sequence<View> = sequence{
        yield(this@desc)
        if(this@desc is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).desc())
    }
    private fun View.get(k:String)=requireNotNull(findViewWithTag<View>(k)){k}
    private fun layout(v:NetworkScreen){
        repeat(2){
            v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
            v.layout(0,0,w,h)
            v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun settle(v:NetworkScreen){Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();layout(v)}
    private fun frame(v:NetworkScreen,name:String){
        val dock=v.get("dock-sports")
        val body=v.get("destination-1")
        val rect=Rect(0,0,body.width,body.height)
        v.offsetDescendantRectToMyCoords(body,rect)
        val base=Rect(0,0,dock.width,dock.height)
        v.offsetDescendantRectToMyCoords(dock,base)
        assertTrue("dock covers $rect at $base",rect.bottom<=base.top && base.bottom<=v.height)
        val clipped=body.desc().filterIsInstance<TextView>().filter{t->t.isShown && t.layout!=null &&
            (0 until t.lineCount).any{t.layout.getEllipsisCount(it)>0}}.map{it.text}.toList()
        println("RankFit $name ellipses=$clipped")
        val rows=body.desc().filterIsInstance<RecyclerView>().first{it.tag.toString().startsWith("rank-rows")}
        val key=(rows.parent as LinearLayout).getChildAt(0) as LinearLayout
        for(i in 0 until rows.childCount){
            val cells=rows.getChildAt(i) as LinearLayout
            if(cells.childCount<4)continue
            assertEquals("row width $name",key.width,cells.width)
            for(j in 3 until cells.childCount){
                val hdr=key.getChildAt(j-1)
                val cell=cells.getChildAt(j)
                assertEquals("stat left $name $i/$j",hdr.left,cell.left)
                assertEquals("stat right $name $i/$j",hdr.right,cell.right)
            }
        }
        val bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        output.mkdirs();File(output,name+".png").outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))};bmp.recycle()
        val teams=v.desc().count{it.tag?.toString()?.startsWith("rank-team-")==true}
        val rail=v.findViewWithTag<HorizontalScrollView>("rank-modes")?.scrollX?:0
        println("RankFrame $name teams=$teams modesOffset=$rail focus="+v.findFocus()?.tag)
    }
    @Suppress("UNCHECKED_CAST")
    private fun pictures(v:NetworkScreen,doc:JSONObject,league:String){
        val cache=DashboardArt.javaClass.getDeclaredField("cache").apply{isAccessible=true}.get(DashboardArt) as android.util.LruCache<Int,Bitmap>
        for(id in listOf(R.drawable.sc_vegas,R.drawable.owl_brand_small))cache.put(id,BitmapFactory.decodeResource(v.resources,id))
        val logos=LogoLoader::class.java.getDeclaredField("cache").apply{isAccessible=true}.get(null) as android.util.LruCache<String,Bitmap>
        fun visit(o:JSONObject){
            for(e in o.optJSONObject("standings")?.optJSONArray("entries").deskObjects()){
                val t=SportsDesk.side(e.getJSONObject("team"))?:continue
                val file=File(source,"$league-"+t.teamId+".png")
                if(file.isFile) logos.put(t.logo,BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=8}))
            }
            o.optJSONArray("children").deskObjects().forEach(::visit)
        }
        visit(doc)
    }
    private val pending=CompletableDeferred<Unit>()
    @Test fun transition(){
        val app=RuntimeEnvironment.getApplication()
        if(mobile)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=controller.get()
        val docs=listOf("NFL","NBA","MLB","NHL").associateWith{
            val original=File(source,"$it.json")
            if(original.isFile)JSONObject(original.readText()) else rankFixture(it)
        }
        val repo=object:NetworkData(a){
            override suspend fun rankings(l:String,year:String):RankBook?{
                if(l=="NBA")pending.await()
                return docs[l]?.let{RankingFeed.parse(l,it,year)}
            }
        }
        val v=NetworkScreen(a,SportsCenter(a,0){},repo){java.time.Instant.parse("2026-12-15T02:09:00Z").toEpochMilli()}
        a.setContentView(v)
        v.bind(emptyList(),SportsFollows(a,"rank-review"),false)
        pictures(v,docs.getValue("NFL"),"NFL")
        v.open(1);settle(v)
        if(!mobile){assertTrue(v.get("panel-1").requestFocusFromTouch());v.get("panel-1").performClick();settle(v)}
        val mode=v.get("rank-Conference")
        if(!mobile)mode.requestFocusFromTouch()
        v.findViewWithTag<HorizontalScrollView>("rank-modes")?.fullScroll(View.FOCUS_RIGHT)
        frame(v,"01-before")
        mode.performClick();layout(v)
        frame(v,"02-first")
        settle(v);frame(v,"03-settled")
        println("RankFrame retainedMode="+(v.get("rank-Conference")===mode))
        assertSame(mode,v.get("rank-Conference"))
        if(!mobile)assertSame(mode,v.findFocus())
        val first=v.get("rank-team-BUF")
        v.chooseLeague("NBA");settle(v);frame(v,"04-waiting")
        assertSame(first,v.get("rank-team-BUF"))
        pictures(v,docs.getValue("NBA"),"NBA")
        pending.complete(Unit);settle(v);frame(v,"05-loaded")
        val header=v.get("dock-sports")
        val art=v.getChildAt(0)
        fun list()=v.desc().filterIsInstance<RecyclerView>().first{it.tag.toString().startsWith("rank-rows")}
        fun inspect(l:String){
            pictures(v,docs.getValue(l),l)
            v.chooseLeague(l);settle(v)
            val b=requireNotNull(RankingFeed.parse(l,docs.getValue(l)))
            val tab=v.get("rank-Conference")
            val n=list()
            v.get("rank-Overall").performClick();settle(v)
            assertEquals(b.teams.size,n.adapter!!.itemCount)
            val lm=n.layoutManager as androidx.recyclerview.widget.LinearLayoutManager
            fun reset(){
                lm.scrollToPositionWithOffset(0,0)
                v.findViewWithTag<HorizontalScrollView>("rank-columns")?.scrollTo(0,0)
                v.findViewWithTag<HorizontalScrollView>("quick-leagues")?.scrollTo(0,0)
                settle(v)
            }
            reset()
            if(!mobile)assertTrue(tab.requestFocusFromTouch())
            tab.performClick();settle(v)
            assertEquals(b.teams.size+b.divisions.size,n.adapter!!.itemCount)
            assertSame(n,list());assertSame(tab,v.get("rank-Conference"))
            frame(v,"$l-Conference")
            val seen=mutableSetOf<String>()
            var pos=0
            for((key,teams) in b.sections){
                lm.scrollToPositionWithOffset(pos,0);settle(v)
                val tag="rank-section-"+b.title(key.first,key.second)
                assertNotNull(v.get(tag))
                for((i,t) in teams.withIndex()){
                    val cell=lm.findViewByPosition(pos+i+1)
                    if(cell!=null)assertNotNull(cell.get("rank-team-"+t.entry.team.short))
                    assertTrue(seen.add(t.entry.team.teamId))
                }
                pos+=teams.size+1
            }
            assertEquals(b.teams.size,seen.size)
            // A section header and all eight NHL teams exceed one phone viewport.
            lm.scrollToPositionWithOffset(pos-1,0);settle(v)
            val bottom=requireNotNull(lm.findViewByPosition(pos-1))
            assertTrue("last team clipped",bottom.top>=0 && bottom.bottom<=n.height)
            assertFalse("more rows below final team",n.canScrollVertically(1))
            frame(v,"$l-End")
            val anchor=lm.findFirstVisibleItemPosition()
            v.get("rank-Playoff Picture").performClick();settle(v)
            assertEquals(b.playoffs.sumOf{it.rows.size+1},n.adapter!!.itemCount)
            frame(v,"$l-Playoffs")
            tab.performClick();settle(v)
            assertEquals(anchor,lm.findFirstVisibleItemPosition())
            reset()
            val times=mutableListOf<Long>()
            repeat(18){i->
                val name=listOf("Overall","Playoff Picture","Conference")[i%3]
                val ctrl=v.get("rank-$name")
                if(!mobile)ctrl.requestFocusFromTouch()
                val start=System.nanoTime()
                ctrl.performClick();layout(v)
                times+=System.nanoTime()-start
                assertSame(n,list());assertSame(tab,v.get("rank-Conference"))
                assertSame(header,v.get("dock-sports"));assertSame(art,v.getChildAt(0))
                assertTrue(n.childCount>0);assertEquals(1,v.desc().count{it.tag=="destination-1"})
                if(!mobile)assertSame(ctrl,v.findFocus())
            }
            println("RankRapid $l 18 first-layout host samples (microseconds) "+times.map{it/1000})
        }
        listOf("NBA","MLB","NHL","NFL").forEach{inspect(it)}
        val requested=v.get("rank-team-BUF")
        if(!mobile){assertTrue(requested.requestFocusFromTouch());assertSame(requested,v.findFocus())}
        v.open(3);settle(v)
        assertSame(header,v.get("dock-sports"));assertSame(art,v.getChildAt(0))
        if(mobile){
            val bar=v.get("alert-tabs") as HorizontalScrollView
            bar.scrollTo(580,0)
            assertEquals(580,bar.scrollX)
            v.get("alert-tab-3").performClick();layout(v)
            val fresh=v.get("alert-tabs") as HorizontalScrollView
            assertEquals(580,fresh.scrollX)
            settle(v);assertEquals(580,fresh.scrollX)
            println("Alert tabs 580px retained on first and settled traversals")
            assertTrue(v.back());settle(v)
        }
        assertTrue(v.back());settle(v);settle(v)
        assertSame(header,v.get("dock-sports"));assertSame(art,v.getChildAt(0))
        assertNotNull(v.get("rank-team-BUF"))
        println("RankBack "+v.findFocus()?.tag)
        if(!mobile)assertSame(v.get("rank-team-BUF"),v.findFocus())
        assertNull(a.player)
        v.clear();controller.destroy()
    }
}
