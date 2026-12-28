package com.niteowltv.player

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class GuidePriorityTest {
    private val source=Source("https://example.invalid/list")
    private fun row(name:String,group:String)=Station(name,group,"","https://example.invalid/"+name.hashCode())
    private val kids=row("Toon Marathon","US | 24/7 Kids")
    private val kids2=row("Kids247 Stories","Children")
    private val local=row("KLAS","Las Vegas Locals")
    private val national=row("ABC","National Networks")
    private val drama=row("TNT","Entertainment")
    private val sports=row("ESPN","Sports")
    private val news=row("CNN","News")
    private val other=row("Mystery station","General")
    private val rows=listOf(kids,kids2,other,news,sports,drama,national,local)
    @Test fun markersInNameCategoryOrGuideIdentityOverrideEveryTier(){
        val variants=listOf("24/7","24-7","24x7","247","Kids 24/7","KIDS_24X7_US","Kids247","24／7","24×7","24–7","24 / 7Kids")
        for(label in variants){
            val group=local.copy(group=label)
            val title=national.copy(name="ABC "+label)
            val metadata=news.copy(guideName=label)
            val result=GuideOrder.index(listOf(group,title,metadata,other),setOf(group.key))
            assertEquals(label,listOf(other,group,title,metadata),result.rows)
            assertEquals(label,listOf(group,title,metadata),result.buckets.last())
        }
        assertFalse(GuideOrder.nonstop(other.copy(name="Channel 12470")))
    }
    @Test fun diskLocalRowsKeepImportedNonstopFlagsAfterRestart(){
        val ctx=org.robolectric.RuntimeEnvironment.getApplication()
        val stations=listOf(local.copy(name="KLAS Extra",group="KIDS_24x7",url="a"),
            local.copy(name="WABC",group="New York Locals",url="b"),local)
        val market="Las Vegas, NV"
        val directory=LocalMarket.directoryRows(ctx,stations,market,emptyMap())
        LocalDirectory.save(ctx,"ordering-test",directory)
        val reopened=LocalDirectory.ordered(LocalDirectory.read(ctx,"ordering-test"),market)
        assertEquals(listOf("KLAS","WABC","KLAS Extra"),reopened.map{it.name})
        val epgOnly=GuideOrder.index(stations,setOf(local.key),mapOf(local.key to "Kids_247West"))
        assertTrue(local in epgOnly.buckets.last())
    }
    private fun waitFor(check:()->Boolean){
        val until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12)
        while(!check() && System.nanoTime()<until){
            shadowOf(Looper.getMainLooper()).idleFor(1,TimeUnit.MILLISECONDS)
            Thread.sleep(4)
        }
        assertTrue(check())
    }
    private fun current(host:PlayerActivity):OfficialGuide=
        PlayerActivity::class.java.getDeclaredField("officialGuide").apply{isAccessible=true}.get(host) as OfficialGuide
    private fun labels(guide:OfficialGuide)=with(guide.grid){(0 until adapter.count).map{adapter.getView(it,null,this).contentDescription.toString()}}
    private fun descendants(v:View):Sequence<View> = sequence{
        yield(v)
        if(v is ViewGroup)for(i in 0 until v.childCount)yieldAll(descendants(v.getChildAt(i)))
    }
    private fun drawer(host:PlayerActivity)=run{
        descendants(host.window.decorView).first{it.contentDescription=="Open channel categories"}.performClick()
        ShadowAlertDialog.getLatestAlertDialog()
    }
    @Test fun actualRowsAndSelectorAfterColdEntryEpgPlaylistAndRestart(){
        val target=sourceKey(source)
        val expected=listOf(local,national,drama,sports,news,other,kids,kids2).map{it.name}
        repeat(2){pass->
            val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
            val host=c.get()
            try{
                host.sources=listOf(source);host.lineup=Lineup(rows,"",1)
                host.pref.edit().putString("market-zip","89108").putString("market-name","Las Vegas, NV").apply()
                if(pass==0)host.pref.edit().putString("guide-category-"+target,"› US | 24/7 Kids")
                    .putString("guide-place-"+target+"-All Channels","7,7,0").commit()
                host.timeline()
                var g=current(host)
                waitFor{g.grid.adapter.count==rows.size}
                assertEquals(expected,labels(g));assertEquals(local,g.selected)
                val select=drawer(host);val adapter=select.listView.adapter
                val options=(0 until adapter.count).map{adapter.getItem(it).toString()}
                val provider=options.filter{it.startsWith("› ")}
                assertEquals(rows.map{"› "+it.group}.toSet(),provider.toSet())
                assertEquals(listOf("› Las Vegas Locals","› National Networks","› Entertainment","› Sports","› News","› General"),provider.take(6))
                assertEquals(setOf("› US | 24/7 Kids","› Children"),provider.takeLast(2).toSet())
                val i=options.indexOf("› US | 24/7 Kids")
                select.listView.performItemClick(null,i,i.toLong())
                assertEquals(listOf(kids.name),labels(g))
                host.guideNames=mapOf(kids.key to "Kids_24x7")
                g.updateLocals()
                waitFor{OfficialGuide::class.java.getDeclaredField("classifiedNames").apply{isAccessible=true}.get(g)==host.guideNames}
                assertEquals(kids,g.selected)
                host.lineup=Lineup(rows.reversed(),"",1);host.timeline();g=current(host)
                waitFor{g.grid.adapter.count==1}
                assertEquals(kids,g.selected)
                val choose=drawer(host);choose.listView.performItemClick(null,0,0)
                val refreshed=labels(g)
                assertEquals(expected.take(6),refreshed.take(6));assertEquals(setOf(kids.name,kids2.name),refreshed.takeLast(2).toSet())
                val again=drawer(host);val ix=(0 until again.listView.count).first{again.listView.adapter.getItem(it)=="› US | 24/7 Kids"}
                again.listView.performItemClick(null,ix,ix.toLong())
                assertEquals(kids,g.selected)
            }finally{c.pause().stop().destroy()}
        }
    }
}
