"""Compile and exercise the production Engine request/cache methods with in-memory IO.
No Android transport or provider is mocked as a physical performance measurement.
"""
from pathlib import Path
import os, subprocess, tempfile
root=Path(__file__).resolve().parents[2]
toolchain=Path(os.environ.get('KOTLIN_FIXTURE_LIBS',str(root.parent/'toolchain')))
source=(root/'unified/app/src/main/java/com/niteowltv/ondemand/Engine.kt').read_text()
request=source[source.index('    private class RequestScope'):source.index('    val http=')]
cache=source[source.index('    fun cached('):source.index('    fun clearCache(')]
prelude='''import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
fun String.digest()=java.security.MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString("") { "%02x".format(it) }
class Store {
 val records=ConcurrentHashMap<String,Pair<Long,String>>()
 fun read(b:String,k:String)=records[b+"|"+k]
 fun write(b:String,k:String,v:String){records[b+"|"+k]=System.currentTimeMillis() to v}
 companion object {fun day(t:Long=System.currentTimeMillis())=java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.of("America/Los_Angeles")).toLocalDate().toString()}
}
class EngineProbe {
 val db=Store();var playing=false
 private val gates=ConcurrentHashMap<String,FutureTask<Pair<String,Boolean>>>()
 private val staleRetryAfter=ConcurrentHashMap<String,Long>()
 private val cacheGeneration=AtomicLong(0)
 val usedStale=ThreadLocal<Boolean>()
'''
tests='''
 fun attach(call:okhttp3.Call){requestScope.get()!!.calls.add(call)}
 fun activeCount()=activeRequests.size
}
class FakeCall:okhttp3.Call {var cancelled=false;override fun cancel(){cancelled=true}}
fun main(){
 val e=EngineProbe();val first=FakeCall();val second=FakeCall();val entered=CountDownLatch(2);val finish=CountDownLatch(1)
 val t1=Thread{e.request("first"){e.attach(first);entered.countDown();finish.await()}}
 val t2=Thread{e.request("second"){e.attach(second);entered.countDown();finish.await()}}
 t1.start();t2.start();check(entered.await(2,TimeUnit.SECONDS));e.cancelRequest("first");check(first.cancelled&&!second.cancelled)
 finish.countDown();t1.join();t2.join();check(e.activeCount()==0)
 val count=AtomicInteger();val start=CountDownLatch(1);val release=CountDownLatch(1);val exec=Executors.newFixedThreadPool(4)
 val producer=exec.submit<String>{e.cached("test","equal"){count.incrementAndGet();start.countDown();release.await();"shared"}}
 check(start.await(2,TimeUnit.SECONDS))
 val waiterStarted=CountDownLatch(1);val interrupted=CountDownLatch(1)
 val waiter=Thread{waiterStarted.countDown();try{e.cached("test","equal"){count.incrementAndGet();"wrong"}}catch(_:InterruptedException){interrupted.countDown()}}
 waiter.start();waiterStarted.await();Thread.sleep(30);waiter.interrupt();check(interrupted.await(2,TimeUnit.SECONDS))
 val follower=exec.submit<String>{e.cached("test","equal"){count.incrementAndGet();"wrong"}}
 Thread.sleep(30);release.countDown();check(producer.get(2,TimeUnit.SECONDS)=="shared");check(follower.get(2,TimeUnit.SECONDS)=="shared");check(count.get()==1)
 val key="offline".digest();e.db.records["cache:test|"+key]=(System.currentTimeMillis()-86400000L) to "old";val tries=AtomicInteger()
 check(e.cached("test","offline"){tries.incrementAndGet();throw java.io.IOException()}=="old")
 check(e.usedStale.get()==true)
 check(e.cached("test","offline"){tries.incrementAndGet();throw java.io.IOException()}=="old");check(tries.get()==1)
 check(e.cached("test","offline",true){tries.incrementAndGet();"fresh"}=="fresh");check(tries.get()==2)
 exec.shutdownNow();println("PASS Engine production methods: per-request cancellation isolation, scope cleanup, concurrent cache coalescing, interrupted waiter safety, stale retry cooldown, forced recovery")
}
'''
with tempfile.TemporaryDirectory(prefix='niteowl-engine-') as directory:
 d=Path(directory)
 (d/'Probe.kt').write_text(prelude+request+cache+tests)
 (d/'Call.kt').write_text('package okhttp3\ninterface Call { fun cancel() }\n')
 (d/'Clock.kt').write_text('package android.os\nobject SystemClock { fun elapsedRealtime()=System.nanoTime()/1000000L }\n')
 stdlib=toolchain/'kotlin-stdlib-2.3.0.jar';cp=os.pathsep.join(str(p) for p in toolchain.glob('*.jar'))
 subprocess.run(['java','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-jvm-target','17','-classpath',str(stdlib),'-d',str(d/'classes'),str(d/'Probe.kt'),str(d/'Call.kt'),str(d/'Clock.kt')],check=True,timeout=45)
 subprocess.run(['java','-cp',str(d/'classes')+os.pathsep+str(stdlib),'ProbeKt'],check=True,timeout=15)
