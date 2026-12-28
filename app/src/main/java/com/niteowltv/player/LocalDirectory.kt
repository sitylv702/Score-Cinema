package com.niteowltv.player

import android.content.Context
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** A display-only directory. Neither stream URLs nor provider credentials go on disk here. */
internal object LocalDirectory {
    data class Entry(val market:String,val key:String,val name:String,val number:String,val nonstop:Boolean=false)
    private fun file(ctx:Context,profile:String)=AtomicFile(File(ctx.filesDir,"local-directory-v2/$profile"))
    private class Cached(val file:File,val stamp:Long,val rows:List<Entry>)
    private var cached:Cached?=null
    @Synchronized fun read(ctx:Context,profile:String):List<Entry> {
        val path=file(ctx,profile).baseFile
        val stamp=path.lastModified()
        cached?.let{if(it.file==path && stamp!=0L && it.stamp==stamp)return it.rows}
        return runCatching{
        DataInputStream(file(ctx,profile).openRead().buffered()).use{input->
            List(input.readInt().also{require(it in 0..200000)}){
                Entry(input.readUTF(),input.readUTF(),input.readUTF(),input.readUTF(),input.readBoolean())
            }
        }
        }.onSuccess{cached=Cached(path,path.lastModified(),it)}.getOrDefault(emptyList())
    }
    @Synchronized fun save(ctx:Context,profile:String,rows:List<Entry>){
        if(read(ctx,profile)==rows)return
        val f=file(ctx,profile);f.baseFile.parentFile?.mkdirs()
        runCatching{
            val raw=f.startWrite()
            try{val out=DataOutputStream(raw.buffered());out.writeInt(rows.size)
                rows.forEach{out.writeUTF(it.market);out.writeUTF(it.key);out.writeUTF(it.name);out.writeUTF(it.number);out.writeBoolean(it.nonstop)}
                out.flush();f.finishWrite(raw);cached=Cached(f.baseFile,f.baseFile.lastModified(),rows)
            }catch(e:Exception){f.failWrite(raw);throw e}
        }
    }
    fun ordered(rows:List<Entry>,market:String):List<Entry>{
        val (regular,nonstop)=rows.partition{!it.nonstop}
        val (near,rest)=regular.partition{it.market==market};return near+rest+nonstop
    }
    fun display(rows:List<Entry>)=rows.map{entry->Station(entry.name,entry.market,"","",number=entry.number).also{it.directoryKey=entry.key}}
}
