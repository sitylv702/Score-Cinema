package com.niteowltv.player

import android.content.Context
import android.util.AtomicFile
import okio.ByteString.Companion.encodeUtf8
import java.io.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.spec.GCMParameterSpec

/** Private stream addresses require the same device-bound key protection as the subscriptions. */
internal object PlaylistCache {
    private const val MAX_BYTES=24L*1024*1024
    private fun file(ctx:Context,source:Source):File {
        val name=source.json().toString().encodeUtf8().sha256().hex()
        return File(ctx.cacheDir,"playlist-v1/$name")
    }
    private data class Loaded(val path:File,val modified:Long,val length:Long,val feed:java.lang.ref.WeakReference<Lineup>)
    private var loaded:Loaded?=null
    @Synchronized fun forBrowse(ctx:Context,source:Source):Lineup? {
        val path=file(ctx,source)
        val stamp=path.lastModified()
        val length=path.length()
        loaded?.let{
            if(it.path==path && stamp>0 && it.modified==stamp && it.length==length && !File(path.path+".bak").exists())
                it.feed.get()?.let{return it}
        }
        return read(ctx,source)?.also{loaded=Loaded(path,path.lastModified(),path.length(),java.lang.ref.WeakReference(it))}
    }
    @Synchronized fun read(ctx:Context,source:Source):Lineup?=runCatching {
        val f=file(ctx,source)
        val encrypted=AtomicFile(f).openRead().use{raw->
            require(f.length() in 30..MAX_BYTES)
            raw.readBytes()
        }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,Vault(ctx).key(),GCMParameterSpec(128,encrypted.copyOfRange(0,12)))
        val clear=cipher.doFinal(encrypted,12,encrypted.size-12)
        DataInputStream(GZIPInputStream(clear.inputStream(),32768).buffered()).use{input->
            val format=input.readInt();require(format in 1..2)
            val guide=input.readUTF();val limit=input.readInt();val reported=input.readInt();val active=input.readInt()
            val streams=if(format>=2)input.readInt().takeIf{it>0} else null
            val count=input.readInt().also{require(it>0)}
            val rows=ArrayList<Station>(minOf(count,65536))
            repeat(count){rows.add(Station(input.readUTF(),input.readUTF(),input.readUTF(),input.readUTF(),input.readUTF(),
                input.readUTF(),input.readInt(),input.readUTF(),input.readUTF()))}
            check(input.read()==-1)
            Lineup(rows,guide,limit,reported,active.takeIf{it>=0},streams)
        }
    }.getOrNull()

    @Synchronized fun write(ctx:Context,source:Source,feed:Lineup){
        if(feed.channels.isEmpty() || Feeds.lastKnown(source)!==feed)return
        runCatching {
            val f=file(ctx,source);val dir=f.parentFile!!;dir.mkdirs()
            loaded?.let{last->
                val prior=last.feed.get()
                if(last.path==f && prior!=null && prior.channels===feed.channels && prior==feed &&
                    f.lastModified()==last.modified && f.length()==last.length && !File(f.path+".bak").exists())return
            }
            val target=AtomicFile(f)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,Vault(ctx).key())}
            val raw=target.startWrite()
            try{
                raw.write(cipher.iv)
                val output=object:FilterOutputStream(raw){
                    override fun write(buffer:ByteArray,off:Int,len:Int){raw.write(buffer,off,len)}
                    override fun close(){flush()}
                }
                DataOutputStream(GZIPOutputStream(CipherOutputStream(output,cipher),32768).buffered()).use{out->
                    out.writeInt(2);out.writeUTF(feed.guide);out.writeInt(feed.limit);out.writeInt(feed.reported)
                    out.writeInt(feed.providerActive?:-1);out.writeInt(feed.simultaneousStreams?:0);out.writeInt(feed.channels.size)
                    for(s in feed.channels){
                        out.writeUTF(s.name);out.writeUTF(s.group);out.writeUTF(s.id);out.writeUTF(s.url);out.writeUTF(s.logo)
                        out.writeUTF(s.number);out.writeInt(s.archive);out.writeUTF(s.streamId);out.writeUTF(s.guideName)
                    }
                }
                require(raw.channel.size()<=MAX_BYTES)
                target.finishWrite(raw)
                loaded=Loaded(f,f.lastModified(),f.length(),java.lang.ref.WeakReference(feed))
            }catch(e:Exception){target.failWrite(raw);throw e}
            var total=0L
            dir.listFiles().orEmpty().filter{it.name.length==64}.sortedByDescending{it.lastModified()}.forEachIndexed{i,item->
                total+=item.length()
                if(i>=4 || total>48L*1024*1024)item.delete()
            }
        }
    }
}
