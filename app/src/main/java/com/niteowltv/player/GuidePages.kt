package com.niteowltv.player

import java.io.*
import java.util.zip.*

/** Each cursor owns a channel, not the whole XML document. Temporary files are unlinked
 * immediately. Existing readers can finish after a refresh or cache eviction on Android. */
internal object GuidePages {
    fun scratch(dir:File?):RandomAccessFile{
        val f=File.createTempFile("guide-stage-", ".tmp",dir)
        val file=RandomAccessFile(f,"rw")
        if(!f.delete()){file.close();throw IOException("Unable to isolate guide staging file")}
        return file
    }
    fun bytes(s:Show)=128+2*(s.title.length+s.description.length+s.category.length+s.art.length)
    fun encode(shows:List<Show>):ByteArray{
        val bytes=ByteArrayOutputStream()
        val zip=Deflater(Deflater.BEST_SPEED)
        try{
            DataOutputStream(BufferedOutputStream(DeflaterOutputStream(bytes,zip,16384),16384)).use{out->
                out.writeInt(shows.size)
                for(s in shows){
                    out.writeLong(s.start);out.writeLong(s.end);out.writeUTF(s.title)
                    out.writeUTF(s.category);out.writeUTF(s.description);out.writeUTF(s.art)
                }
            }
        }finally{zip.end()}
        return bytes.toByteArray()
    }
    fun decode(blob:ByteArray):List<Show> = DataInputStream(BufferedInputStream(InflaterInputStream(blob.inputStream()))).use{input->
        val n=input.readInt()
        require(n in 1..250000)
        val rows=List(n){Show(input.readLong(),input.readLong(),input.readUTF(),input.readUTF(),input.readUTF(),input.readUTF())}
        check(input.read()==-1)
        rows
    }
    class Store(private val directory:File?=null){
        private val file by lazy{scratch(directory)}
        private var position=0L
        private val hot=LinkedHashMap<Long,List<Show>>(32,.75f,true)
        private var usage=0
        // A guide scan can touch more channels than the decoded-page LRU holds.
        // Keep only the active interval, never a reference to the full decoded page.
        private class Interval(val start:Long,val end:Long,val show:Show?,val following:Show?){
            val cost=144+(show?.let{bytes(it)}?:0)+(following?.let{bytes(it)}?:0)
        }
        private val current=LinkedHashMap<Long,Interval>(64,.75f,true)
        private var currentBytes=0
        fun program(page:Page,t:Long):Show?=window(page,t)?.show
        fun next(page:Page,t:Long):Show?=window(page,t)?.following
        private fun window(page:Page,t:Long):Interval? {
            synchronized(current){
                current[page.offset]?.let{if(t>=it.start && t<it.end)return it}
            }
            val rows=read(page)
            if(rows.isEmpty())return null
            val index=GuideWindow.first(rows,t)
            val row=rows[index]
            val after=rows.getOrNull(index+1)
            val next=after?.start?:Long.MAX_VALUE
            // Respect gaps, overlaps, backwards seeks and the exclusive end boundary.
            val interval=when{
                t<row.start -> Interval(Long.MIN_VALUE,row.start,null,row)
                t<row.end -> Interval(row.start,minOf(next,row.end),row,after)
                else -> Interval(maxOf(row.start,row.end),next,null,after)
            }
            if(interval.cost<=512*1024)synchronized(current){
                currentBytes-=current.remove(page.offset)?.cost?:0
                while(current.isNotEmpty() && (currentBytes+interval.cost>512*1024 || current.size>=1024)){
                    currentBytes-=current.remove(current.keys.first())!!.cost
                }
                current[page.offset]=interval
                currentBytes+=interval.cost
            }
            return interval
        }
        fun freeze(rows:List<Show>):List<Show>{
            if(rows.isEmpty() || rows is Page)return rows
            val blob=encode(rows)
            return append(blob,rows.size,rows.first().start,rows.last().end)
        }
        fun append(blob:ByteArray,n:Int,first:Long,last:Long):Page{
            val start=position
            file.seek(start);file.write(blob);position+=blob.size
            return Page(this,start,blob.size,n,first,last)
        }
        @Synchronized fun raw(page:Page):ByteArray{
            file.seek(page.offset)
            return ByteArray(page.length).also{file.readFully(it)}
        }
        fun read(page:Page):List<Show>{
            synchronized(hot){hot[page.offset]?.let{return it}}
            val decoded=decode(raw(page))
            val cost=decoded.sumOf(::bytes)
            synchronized(hot){
                hot[page.offset]?.let{return it}
                while(hot.isNotEmpty() && (usage+cost>2*1024*1024 || hot.size>=96)){
                    usage-=hot.remove(hot.keys.first())!!.sumOf(::bytes)
                }
                if(cost<=2*1024*1024){hot[page.offset]=decoded;usage+=cost}
            }
            return decoded
        }
    }
    class Page(private val store:Store,val offset:Long,val length:Int,override val size:Int,
               val firstStart:Long,val lastEnd:Long):AbstractList<Show>(){
        override fun get(index:Int)=store.read(this)[index]
        override fun iterator()=store.read(this).iterator()
        fun program(t:Long)=store.program(this,t)
        fun next(t:Long)=store.next(this,t)
        fun binary()=store.raw(this)
    }

    /** Bounded staging for interleaved and unsorted XMLTV. Fragments are linked on disk
     * so the in-memory directory is proportional to channel count even for time-major feeds. */
    class Stage(private val directory:File?):Closeable{
        private var file:RandomAccessFile?=null
        private val batch=LinkedHashMap<String,MutableList<Show>>()
        private var memory=0
        private val links=HashMap<String,Long>()
        val pages=Store(directory)
        val paged get()=file!=null
        fun accept(id:String,row:Show){
            batch.getOrPut(id){ArrayList()}.add(row)
            memory+=bytes(row)
            if(memory>=2*1024*1024)flush()
        }
        private fun flush(){
            if(batch.isEmpty())return
            val f=file?:scratch(directory).also{file=it}
            val out=ByteArrayOutputStream()
            val writer=DataOutputStream(out)
            val base=f.filePointer
            for((id,rows) in batch){
                val previous=links.put(id,base+out.size())?:-1L
                writer.writeLong(previous)
                val blob=encode(rows)
                writer.writeInt(blob.size);writer.write(blob)
            }
            f.write(out.toByteArray())
            batch.clear();memory=0
        }
        fun keys():Set<String>{
            if(paged)flush()
            return if(paged)links.keys else batch.keys
        }
        fun collect(id:String,dest:MutableList<Show>){
            val f=file
            if(f==null){batch.remove(id)?.let(dest::addAll);return}
            var pos=links.remove(id)?:return
            val chunks=ArrayList<List<Show>>()
            var total=0
            while(pos>=0){
                f.seek(pos);pos=f.readLong()
                val data=ByteArray(f.readInt())
                f.readFully(data)
                val rows=decode(data)
                total+=rows.sumOf(::bytes)
                if(total>16*1024*1024)throw IOException("Oversized schedule for a single channel")
                chunks.add(rows)
            }
            for(i in chunks.indices.reversed())dest.addAll(chunks[i])
        }
        override fun close(){file?.close();batch.clear();links.clear()}
    }
}
