package com.niteowltv.player

import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Host CPU / API 35 only. Wall-clock timings exclude fixture generation, Activity
 * and player view construction. No network, media source, decoding or GPU timing.
 * Never infer a physical-device pass from these samples. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SportsTimingTest {
    private val stats=linkedMapOf<String,MutableList<Long>>()
    private fun record(key:String,nanos:Long){stats.getOrPut(key){mutableListOf()}.add(nanos)}
    private inline fun <T> timed(key:String,block:()->T):T{
        val begin=System.nanoTime()
        val result=block()
        record(key,System.nanoTime()-begin)
        return result
    }
    private fun report(){
        for((key,data) in stats){
            val s=data.sorted()
            fun us(n:Long)=n/1000
            val median=(s[(s.size-1)/2]+s[s.size/2])/2
            val p95=s[(s.size*95+99)/100-1]
            println("SPORTS host_us ${BuildConfig.FLAVOR} $key n=${s.size} median=${us(median)} p95=${us(p95)} max=${us(s.last())} samples=${data.joinToString(","){us(it).toString()}}")
        }
    }
    private fun activity(run:(PlayerActivity)->Unit){
        if(BuildConfig.FLAVOR=="mobile")RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,
            Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
        val a=ctrl.get()
        try{
            ctrl.windowFocusChanged(true)
            a.sources=listOf(Source("https://fixture.invalid/timing",limit=2))
            a.active=0
            run(a)
        }finally{a.release();ctrl.destroy()}
    }

    private fun station(id:String,group:String,label:String)=
        Station(label,group,id,"https://fixture.invalid/stream/$id",streamId=id)
    private fun events(at:Long):List<Match>{
        fun game(league:String,a:String,aa:String,b:String,bb:String)=
            Match("perf-$aa-$bb",league,at-600000L,Side(a,aa),Side(b,bb),"in","In progress",
                listOf("ESPN"),verifiedAt=at)
        return listOf(
            game("NFL","New England Patriots","NE","Buffalo Bills","BUF"),
            game("NBA","Boston Celtics","BOS","New York Knicks","NYK"),
            game("NHL","Vancouver Canucks","VAN","Edmonton Oilers","EDM"),
            game("NCAA Football","Alabama Crimson Tide","ALA","Georgia Bulldogs","UGA"),
            game("NCAA Men","Duke Blue Devils","DUKE","North Carolina Tar Heels","UNC"),
            game("MLB","Los Angeles Dodgers","LAD","San Diego Padres","SD"))
    }
    private class Fixture(val rows:List<Station>,val guide:Map<String,List<Show>>,val top:Station)
    private fun fixture(g:Match,size:Int):Fixture{
        val filler=List(size-2){i->station("item$i",if(i%10==0)"Sports" else "General","Channel $i")}
        val top=when(g.league){
            "NBA"->station("primary","NBA League Pass","Basketball East")
            "NCAA Football"->station("primary","NCAAF PPV","College East")
            "NCAA Men"->station("primary","NCAA PPV","College East")
            "NHL"->station("primary","Sports","Arena 8K")
            else->station("primary","PPV 8K","Arena East")
        }
        // Deliberately list the lower-priority exact match first.
        val alt=when(g.league){
            "NBA"->station("alt","PPV 8K","Arena West 8K")
            "NFL","MLB"->station("alt","Sports","Arena West 8K")
            else->station("alt","Sports","ESPN")
        }
        val guide=linkedMapOf<String,List<Show>>()
        filler.forEachIndexed{i,s->if(i%8==0)guide[s.key]=listOf(
            Show(g.start,g.start+7200000L,"Daily news","News"))}
        val live=listOf(Show(g.start,g.start+7200000L,g.first.name+" vs "+g.second.name,"Sports"))
        guide[alt.key]=live
        guide[top.key]=live
        return Fixture(filler+alt+top,guide,top)
    }

    @Test fun identicalHomeDay()=activity{a->
        val now=System.currentTimeMillis()
        val games=events(now)
        val count=4000
        val previous="https://fixture.invalid/stream/previous"
        runBlocking {
            for(i in -1 until games.size){
                // Tiny unmeasured dry run initializes dispatchers and regex classes.
                val g=games[maxOf(i,0)]
                val f=fixture(g,if(i<0)10 else count)
                fun install():Match{
                    // Separate immutable lineups and uncached station evidence per entry point.
                    // Materialize all keys before measurement just as after guide ingestion.
                    val stations=f.rows.map{it.copy().also{s->s.key}}
                    a.lineup=Lineup(stations,"",2)
                    a.shows=LinkedHashMap(f.guide)
                    return g.copy(verifiedAt=System.currentTimeMillis())
                }
                val expected=listOf(f.top.id,"alt")
                val order=if(i%2==0)listOf(false,true) else listOf(true,false)
                for(day in order){
                    val match=install()
                    a.mode=if(day)SportsCenter.MODE else "event"
                    val label=if(day)"Day" else "Home"
                    val player=DayPlayer(a){error("resolution must not open a video surface")}
                    val home=EventTuner()
                    val health=GuardianReliability()
                    repeat(4){pass->
                        val rows=timed(label+if(pass==0)"Cold" else "Warm"){
                            if(day)player.switchRows(match,previous)
                            else home.switchRows(a,match,a.lineup.channels,a.shows,
                                System.currentTimeMillis(),previous,health)
                        }
                        assertEquals("$label ${g.league} pass $pass",expected,rows.map{it.station.id})
                    }
                }
                // Concurrent requests use different tuners on one immutable lineup.
                // Instrument these outside timing windows. The initial index and the
                // evidence scan must run once, even if both callers arrive together.
                val shared=install()
                val channels=a.lineup.channels
                val main=Thread.currentThread()
                val playlistReads=AtomicLong()
                val guideReads=AtomicLong()
                val counted=object:AbstractList<Station>(){
                    override val size get()=channels.size
                    override fun get(index:Int):Station{
                        check(Thread.currentThread()!==main){"playlist index on UI"}
                        playlistReads.incrementAndGet()
                        return channels[index]
                    }
                }
                val guide=object:Map<String,List<Show>> by f.guide {
                    override fun get(key:String):List<Show>?{
                        check(Thread.currentThread()!==main){"evidence scan on UI"}
                        guideReads.incrementAndGet()
                        return f.guide[key]
                    }
                }
                val tuners=order.map{EventTuner()}
                val requests=tuners.map{tuner->async{
                    tuner.liveRows(shared,counted,guide,shared.verifiedAt,a.tunerMemory())
                }}
                for(rows in requests.awaitAll()){
                    assertEquals("remote ${g.league}",expected,rows.map{it.station.id})
                }
                assertEquals("duplicate playlist scan",channels.size.toLong(),playlistReads.get())
                assertTrue("duplicate EPG scan: ${guideReads.get()}",guideReads.get() in
                    f.guide.size.toLong()..(f.guide.size+expected.size).toLong())
                // Cold selector, with neither a ranked preview nor a populated picker cache.
                val target=install()
                a.mode=SportsCenter.MODE
                val player=DayPlayer(a){error("browse must never open a stream")}
                val first=AtomicLong()
                val exact=AtomicLong()
                val begin=System.nanoTime()
                val all=player.discover(target,emptyList()){partial->
                    val stamp=System.nanoTime()
                    if(partial.isNotEmpty())first.compareAndSet(0L,stamp)
                    if(partial.any{it.station==f.top && it.tier==DayTier.BEST})exact.compareAndSet(0L,stamp)
                }
                val finish=System.nanoTime()
                assertTrue("expected a non-empty early publication",first.get() in begin..finish)
                record("SelectorFirst",first.get()-begin)
                assertTrue("expected the top exact candidate before full listing",exact.get() in first.get()..finish)
                record("SelectorExact",exact.get()-begin)
                record("SelectorFull",finish-begin)
                assertEquals(expected,all.filter{it.tier==DayTier.BEST}.map{it.station.id})
                repeat(4){
                    val cached=timed("SelectorCached"){player.cachedCandidates(target)}
                    assertEquals("cached first ${g.league}",f.top,cached.firstOrNull()?.station)
                }
                if(i<0)stats.clear()
                else println("SPORTS ${g.league} channels=${f.rows.size} listings=${f.guide.size} shared_playlist_reads=${playlistReads.get()} shared_guide_reads=${guideReads.get()} options=${all.size} preferred=${f.top.group}/${f.top.name}")
            }
        }
        report()
    }

    @Test fun incompleteGuideAndRemovedStation()=activity{a->
        val g=events(System.currentTimeMillis()).first()
        val regional=station("regional","NFL","Buffalo Bills home")
        val national=station("national","Sports","ESPN")
        val league=station("league","NFL","Arena East")
        val other=station("other","General","Community")
        a.mode=SportsCenter.MODE
        a.lineup=Lineup(listOf(regional,national,league,other),"",2)
        val day=DayPlayer(a){error("no request to open a video")}
        runBlocking{
            for(guide in listOf(emptyMap(),mapOf(national.key to listOf(
                    Show(g.start,g.start+7200000,"Sports","Sports"))))){
                a.shows=guide
                assertTrue(day.choices(g).isEmpty())
                val choices=day.discover(g,emptyList())
                assertTrue(choices.none{it.tier==DayTier.BEST})
                for(s in listOf(regional,national,league)){
                    assertTrue("available despite missing evidence: ${s.name}",choices.any{it.station==s})
                    assertTrue(day.manualAllowed(g,s))
                }
                assertTrue(day.cachedCandidates(g).isNotEmpty())
            }
            val match=fixture(g,2)
            a.lineup=Lineup(match.rows,"",2)
            a.shows=match.guide
            assertEquals(match.top,day.choices(g).first().station)
            assertEquals(match.top,day.discover(g,emptyList()).first().station)
            a.shows=mapOf(match.top.key to listOf(
                Show(g.start,g.start+7200000,"Seattle Seahawks vs Detroit Lions","Sports")))
            assertTrue("stale exact match",day.cachedCandidates(g).none{it.tier==DayTier.BEST})
            assertTrue("contradictory guide",day.choices(g).isEmpty())
            a.lineup=Lineup(listOf(other),"",2)
            assertTrue(day.cachedCandidates(g).none{it.station==match.top})
            assertFalse(day.manualAllowed(g,match.top))
            assertTrue(day.choices(g).isEmpty())
            assertTrue(day.discover(g,emptyList()).isEmpty())
        }
        println("SPORTS empty/partial guide, manual eligibility, replacement guide and withdrawn channels passed")
    }

    @Test fun pendingShortGuideDoesNotGateFallback()=activity{a->
        // The old Day resolver waited up to 1.5 s for a missing higher tier.
        // Hold the short-guide job open with a fake transport. Pump ONLY due
        // UI messages, never advance the virtual guide timeout to make this pass.
        val g=events(System.currentTimeMillis()).first{it.league=="NHL"}
        val f=fixture(g,2)
        val unknown=station("missing","PPV 8K","Arena Central")
        a.sources=listOf(Source("https://fixture.invalid/timing","viewer","fixture"))
        a.mode=SportsCenter.MODE
        a.lineup=Lineup(f.rows+unknown,"",2)
        a.shows=f.guide
        assertEquals(listOf(unknown),EventPriority.dayLookups(g,listOf(unknown),f.top))
        val pending=Job()
        val field=PlayerActivity::class.java.getDeclaredField("shortJob").apply{isAccessible=true}
        val prior=field.get(a)
        field.set(a,pending)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val day=DayPlayer(a){error("no playback")}
        try{
            assertTrue(day.lookingUp)
            val task=scope.async{day.choices(g)}
            val main=Shadows.shadowOf(Looper.getMainLooper())
            val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
            while(!task.isCompleted && System.nanoTime()<deadline){
                main.idle()
                if(!task.isCompleted)Thread.sleep(5)
            }
            assertTrue("fallback delayed behind guide request",task.isCompleted)
            assertEquals(f.top,runBlocking{task.await()}.first().station)
            assertTrue("outstanding guide was still unresolved",pending.isActive)
            println("SPORTS fallback resolved before pending higher-priority short guide")
        }finally{
            scope.cancel();pending.cancel();field.set(a,prior)
        }
    }

    private class Transport:DayPlayback{
        var active:Station?=null
        val opens=mutableListOf<String>()
        val lookups=mutableListOf<String>()
        val cancelled=mutableListOf<String>()
        val stalled=mutableSetOf<String>()
        override suspend fun resolve(g:Match):Broadcast?=null
        override suspend fun choices(g:Match):List<Broadcast>{
            lookups+=g.id
            if(g.id in stalled){
                try{delay(1500)}
                catch(e:CancellationException){cancelled+=g.id;throw e}
            }
            return listOf(g.id,g.id+"-backup").map{id->
                Broadcast(Station(id,"Sports",id,"https://fixture.invalid/$id"),"Live game")
            }
        }
        override fun open(b:Broadcast):Boolean{
            assertNull("multiple active leases",active)
            active=b.station
            opens+=b.station.id
            return true
        }
        override fun volume(level:Float){}
        override fun stop(){
            assertNotNull("release without a session",active)
            active=null
        }
    }
    private fun tick(ms:Long)=Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS)

    @Test fun rapidSwitchAndRecoveryAcrossSports(){
        val labels=Scoreboards.feeds.keys+listOf("Boxing","MMA","WWE","AEW","PFL","RIZIN","Bellator",
            "BKFC","GLORY","ONE Championship","MotoGP","Wrestling","Swimming","Cycling","Track and Field")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
        val at=System.currentTimeMillis()
        val transport=Transport()
        val preview=DayPreview(scope,transport,{at},{_,_->},{})
        try{
            for((i,label) in labels.withIndex()){
                fun row(n:Int)=Match("switch-$i-$n",label,at-600000L,Side("Home $n","H$n"),Side("Away $n","A$n"),
                    "in","In progress",emptyList(),verifiedAt=at)
                val a=row(1);val b=row(2);val c=row(3)
                transport.stalled+=listOf(a.id,b.id)
                val start=transport.opens.size
                for(g in listOf(a,b,c)){
                    preview.select(g,true,true)
                    tick(1)
                }
                assertEquals(label,listOf(a.id,b.id),transport.cancelled.takeLast(2))
                assertEquals(label,listOf(c.id),transport.opens.drop(start))
                assertEquals(label,c.id,transport.active?.id)
                preview.frame()
                preview.verified(requireNotNull(transport.active).key)
                repeat(4){preview.guideChanged()}
                tick(1700)
                assertEquals("healthy $label",listOf(c.id),transport.opens.drop(start))
                preview.failed();tick(10)
                assertEquals(label,c.id+"-backup",transport.active?.id)
                preview.frame()
                preview.failed();tick(5000)
                assertNull(label,transport.active)
                assertFalse("indefinite search $label",preview.searching)
                assertEquals("unavailable $label",listOf(c.id,c.id+"-backup"),transport.opens.drop(start))
                preview.clear()
            }
            assertEquals(labels.size*2,transport.cancelled.size)
            println("SPORTS simulated labels=${labels.size} stale_cancelled=${transport.cancelled.size} switches=${labels.size} recoveries=${labels.size} exhausted=${labels.size} $labels")
        }finally{preview.clear();scope.cancel()}
    }

    @Test fun scoreboardKeyDispatch()=activity{a->
        val now=System.currentTimeMillis()
        val rows=events(now).map{it.asEvent(now)}
        val transport=Transport()
        val offline=object:DayData(a){override suspend fun insights(g:Match):DayInsights?=null}
        val day=EliteGameDay(a,SportsCenter(a,SportsCenter.DAY){},offline,transport){now}
        val phone=BuildConfig.FLAVOR=="mobile"
        val width=if(phone)824 else 1920
        val height=if(phone)1784 else 1080
        try{
            a.setContentView(day)
            day.bind(rows,SportsFollows(a,"timing"),false,now)
            repeat(3){
                day.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
                day.layout(0,0,width,height)
                day.viewTreeObserver.dispatchOnPreDraw()
            }
            tick(850)
            if(transport.active!=null)day.preview.frame()
            fun card(i:Int)=requireNotNull(day.findViewWithTag<View>("day-card-"+rows[i].id))
            assertTrue(card(0).requestFocusFromTouch())
            var i=0
            fun move(direction:Int){
                val code=if(direction>0)KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                val down=KeyEvent(KeyEvent.ACTION_DOWN,code)
                val up=KeyEvent(KeyEvent.ACTION_UP,code)
                val handled=timed("DpadDownUpPair"){day.dispatchKeyEvent(down) && day.dispatchKeyEvent(up)}
                assertTrue(handled)
                i+=direction
                assertTrue("missing focus at row $i",card(i).isFocused)
                tick(25)
            }
            // Establish an in-flight lookup. Key repeats must cancel it and
            // release only the final highlighted destination after its dwell.
            transport.stalled+=rows[1].id
            move(1);tick(275)
            assertEquals(rows[1].id,transport.lookups.last())
            val before=transport.lookups.size
            move(1)
            assertEquals(listOf(rows[1].id),transport.cancelled)
            repeat(10){move(1);move(-1)}
            move(1)
            assertEquals(before,transport.lookups.size)
            tick(275)
            assertEquals(listOf(rows[3].id),transport.lookups.drop(before))
            assertEquals(rows[3].id,transport.active?.id)
            day.preview.frame()
            tick(1700)
            assertFalse(rows[1].id in transport.opens)
            assertEquals(rows[3].id,transport.active?.id)
            assertTrue(card(3).isFocused)
            report()
        }finally{day.pause()}
    }
}
