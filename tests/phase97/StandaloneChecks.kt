package com.niteowltv.player
import java.security.MessageDigest
import java.nio.ByteBuffer
fun main(){
 val rows=List(20000){i->listOf("key-$i","Channel $i","USA Local","id-$i","","Las Vegas $i")}.flatten()
 fun old():String {val d=MessageDigest.getInstance("SHA-256");for(s in rows){val b=s.toByteArray();d.update(ByteBuffer.allocate(4).putInt(b.size).array());d.update(b)};return d.digest().joinToString(""){"%02x".format(it)}}
 fun new():String {val d=LocalIndexDigest();rows.forEach(d::add);return d.finish()}
 check(old()==new());repeat(5){old();new()}
 fun median(f:()->String)=List(11){val t=System.nanoTime();f();(System.nanoTime()-t)/1e6}.sorted()[5]
 println("20,000 synthetic stations: old digest median ${median(::old)} ms; new digest median ${median(::new)} ms; identical SHA-256")
 var layouts=0
 for(n in MultiLayout.sizes)for((w,h) in listOf(1280 to 720,1920 to 1080,3840 to 2160,1080 to 1920)){val c=MultiLayout.cells(n,w,0,h,h>w);check(c.size==n);check(c.sumOf{(it.right-it.left).toLong()*(it.bottom-it.top)}==w.toLong()*h);for(i in c.indices)for(j in i+1 until c.size){val a=c[i];val b=c[j];check(a.right<=b.left||b.right<=a.left||a.bottom<=b.top||b.bottom<=a.top)};layouts++}
 println("$layouts layout geometry checks passed")
 val a=WindowRecovery();val b=WindowRecovery();for(i in 0..8){val t=i*2000L;check((a.sample(t,false,1,t)!=null)==(i==8));check(b.sample(t,false,i,t)==null)};check(a.nextDelay()==1000L);check(a.nextDelay()==2000L);check(a.nextDelay()==4000L);check(a.nextDelay()==null);check(b.attempts==0);for(i in 0..16)a.sample(20000+i*2000L,false,i,i*2000L);check(a.nextDelay()==1000L);println("Independent recovery, retry exhaustion and sustained reset checks passed")
}
