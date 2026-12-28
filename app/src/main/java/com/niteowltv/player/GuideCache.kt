package com.niteowltv.player

import java.io.*
import java.lang.ref.WeakReference
import okio.ByteString.Companion.encodeUtf8
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** A replaceable, app-private XMLTV snapshot. No URLs or credentials are written to disk. */
internal class GuideCache(directory:File, identity:String) {
    private val key=identity.encodeUtf8().sha256().hex()
    private val folder=File(directory,"live-guide-v1")
    private val file=File(folder,key)
    data class Snapshot(val saved:Long,val entries:Map<String,List<Show>>,val identities:Map<String,String> = emptyMap(),
        val origins:Map<String,String> = emptyMap(),val matches:Map<String,String> = emptyMap())
    private fun savedAt(header:Long,input:DataInputStream)=if(header in -7L..-2L)input.readLong() else header
    private data class Generation(val inode:Long,val modified:Long,val nanos:Long,val size:Long)
    internal class Opening(val saved:Long,private val from:Long,source:Map<String,List<Show>>?,private val rows:Map<String,List<Show>>){
        private val source=WeakReference(source)
        fun listings(key:String,start:Long,span:Long):List<Show>?=source.get()?.get(key)
            ?:if(start>=from && start+span<=from+7*GuideWindow.STEP)rows[key] else null
    }
    private data class Recent(val file:File,val generation:Generation,val saved:Long,val opening:Opening?)
    // The app publishes snapshots by atomic rename. One metadata lookup also detects cache eviction.
    private fun generation(path:File):Generation?=try{
        val stat=android.system.Os.stat(path.path)
        val nanos=if(android.os.Build.VERSION.SDK_INT>=27)stat.st_mtim.tv_nsec else 0L
        Generation(stat.st_ino,stat.st_mtime,nanos,stat.st_size)
    }catch(_:android.system.ErrnoException){null}catch(_:RuntimeException){
        // Plain JVM tests have Android stubs only.
        if(path.isFile)Generation(0,path.lastModified(),0,path.length()) else null
    }
    fun opening(now:Long):Opening?{
        val entry=recent?:return null
        if(entry.file!=file || now-entry.saved !in 0..DAY || entry.opening==null)return null
        return entry.opening.takeIf{generation(file)==entry.generation}
    }
    private fun compact(entries:Map<String,List<Show>>,from:Long):Map<String,List<Show>>{
        val result=LinkedHashMap<String,List<Show>>()
        var bytes=0
        for((key,schedule) in entries.entries.take(64)){
            val window=ArrayList<Show>(8)
            val first=GuideWindow.first(schedule,from)
            val end=from+7*GuideWindow.STEP
            if(schedule.getOrNull(first+12)?.start?.let{it<end}==true)continue
            var following=0
            for(i in first until minOf(first+12,schedule.size)){
                val e=schedule[i]
                if(e.start>=end && ++following>3)break
                if(e.end<=from)continue
                bytes+=128+2*(e.title.length+e.description.length+e.category.length+e.art.length)
                if(bytes>512*1024){window.clear();break}
                window.add(e)
            }
            if(window.isNotEmpty())result[key]=window
            if(bytes>512*1024)break
        }
        return result
    }
    private fun remember(s:Snapshot,stamp:Generation){
        val from=GuideWindow.floor(System.currentTimeMillis())
        recent=Recent(file,stamp,s.saved,Opening(s.saved,from,s.entries,compact(s.entries,from)))
    }
    // A process that opened only the SQLite guide can retain its first actual viewport too.
    private var indexedGeneration:Recent?=null
    fun trackRevision(saved:Long){indexedGeneration=recent?.takeIf{it.file==file && it.saved==saved}}
    fun rememberWindow(saved:Long,entries:Map<String,List<Show>>){
        val prior=indexedGeneration?:return
        if(recent!==prior || prior.saved!=saved || entries.isEmpty())return
        val from=GuideWindow.floor(System.currentTimeMillis())
        val rows=compact(entries,from)
        if(rows.isEmpty())return
        synchronized(GuideCache::class.java){
            if(recent===prior)recent=prior.copy(opening=Opening(saved,from,null,rows))
        }
    }
    fun revision():Long?=runCatching {
        val stamp=generation(file)?:return null
        recent?.let{if(it.file==file && it.generation==stamp)return it.saved}
        val saved=DataInputStream(GZIPInputStream(file.inputStream())).use { savedAt(it.readLong(),it) }
        recent=Recent(file,stamp,saved,null)
        saved
    }.getOrNull()
    fun read(now:Long):Snapshot?=runCatching {
        if(!file.isFile || now-file.lastModified() !in 0..RETENTION)return null
        val stamp=generation(file)
        DataInputStream(BufferedInputStream(GZIPInputStream(BufferedInputStream(file.inputStream(),32768),32768),32768)).use { input ->
            val header=input.readLong()
            val extended=header==-2L || header==-3L
            val packed=header==-7L
            val legacy=!packed && header!=-6L
            val pages=GuidePages.Store(folder)
            var bytes=0L
            val saved=savedAt(header,input)
            require(now-saved in 0..RETENTION)
            val totalChannels=input.readInt().also{require(it>=0)}
            val map=HashMap<String,List<Show>>(minOf(totalChannels*4/3+1,65536))
            repeat(totalChannels){
                val id=input.readUTF()
                require(id.isNotBlank() && id !in map)
                var previousEnd=Long.MIN_VALUE
                val count=input.readInt().also{require(it in 0..250000)}
                if(packed && count>0){
                    val first=input.readLong();val last=input.readLong()
                    require(first>0 && last>first)
                    val blob=ByteArray(input.readInt().also{require(it in 1..24*1024*1024)})
                    input.readFully(blob)
                    map[id]=pages.append(blob,count,first,last)
                    return@repeat
                }
                val rows=List(count){
                    val show=Show(input.readLong(),input.readLong(),input.readUTF(),input.readUTF(),input.readUTF(),if(header in -6L..-5L)input.readUTF() else "")
                    // Build 12 cached extra episode fields after the standard guide fields.
                    if(extended){repeat(3){input.readUTF()};input.readBoolean();if(header==-3L)input.readBoolean()}
                    require(show.start>0 && show.end>show.start && show.title.isNotBlank() && (legacy || show.start>=previousEnd))
                    bytes+=GuidePages.bytes(show)
                    previousEnd=show.end
                    show
                }
                val valid=if(legacy)GuideMatching.normalize(rows) else rows
                if(!legacy || valid.isNotEmpty())map[id]=if(bytes>2*1024*1024)pages.freeze(valid) else valid
            }
            val identities=HashMap<String,String>()
            if(header in -7L..-4L)repeat(input.readInt().also{require(it>=0)}){identities[input.readUTF()]=input.readUTF()}
            fun dictionary():Map<String,String> = buildMap {
                if(packed || header==-6L)repeat(input.readInt().also{require(it>=0)}){put(input.readUTF(),input.readUTF())}
            }
            val origins=dictionary();val matches=dictionary()
            // Reading through EOF checks the gzip trailer/CRC before this snapshot is trusted.
            require(input.read()==-1)
            // Older writers kept duplicate and overlapping programmes. Normalize only complete
            // legacy files so one conflicting schedule cannot discard other valid channels.
            val entries=map
            if(now-saved>DAY && entries.values.none{events->if(events is GuidePages.Page)events.lastEnd>now else events.any{it.end>now}})null else Snapshot(saved,entries,identities,origins,matches).also{if(stamp!=null)remember(it,stamp)}
        }
    }.getOrNull()
    fun write(snapshot:Snapshot,guard:()->Unit={}){
        folder.mkdirs()
        val temp=File.createTempFile("guide-",".tmp",folder)
        try{
            DataOutputStream(BufferedOutputStream(GZIPOutputStream(BufferedOutputStream(temp.outputStream(),32768),32768),32768)).use{out->
                val packed=snapshot.entries.values.any{it is GuidePages.Page}
                var index=0
                out.writeLong(if(packed)-7L else -6L);out.writeLong(snapshot.saved);out.writeInt(snapshot.entries.size)
                for((id,events) in snapshot.entries){
                    if(index++%128==0)guard()
                    out.writeUTF(id);out.writeInt(events.size)
                    if(packed && events.isNotEmpty()){
                        val blob=if(events is GuidePages.Page)events.binary() else GuidePages.encode(events)
                        out.writeLong(if(events is GuidePages.Page)events.firstStart else events.first().start)
                        out.writeLong(if(events is GuidePages.Page)events.lastEnd else events.last().end)
                        out.writeInt(blob.size);out.write(blob)
                        continue
                    }
                    for(e in events){
                        out.writeLong(e.start);out.writeLong(e.end)
                        out.writeUTF(if(e.title.length>16000)e.title.take(16000) else e.title)
                        out.writeUTF(if(e.category.length>16000)e.category.take(16000) else e.category)
                        out.writeUTF(if(e.description.length>16000)e.description.take(16000) else e.description)
                        out.writeUTF(if(e.art.length>16000)e.art.take(16000) else e.art)
                    }
                }
                out.writeInt(snapshot.identities.size)
                snapshot.identities.forEach{(key,name)->out.writeUTF(key);out.writeUTF(name.take(4096))}
                for(values in listOf(snapshot.origins,snapshot.matches)){
                    out.writeInt(values.size);values.forEach{(key,value)->out.writeUTF(key);out.writeUTF(value.take(4096))}
                }
            }
            val stamp=generation(temp)
            guard()
            check(temp.renameTo(file))
            if(stamp!=null)remember(snapshot,stamp)
            var kept=file.length()
            folder.listFiles().orEmpty().filter{it.name.length==64 && it!=file}.sortedByDescending{it.lastModified()}.forEach{
                if(snapshot.saved-it.lastModified()>RETENTION || kept+it.length()>512L*1024*1024)it.delete()
                else kept+=it.length()
            }
        }finally{temp.delete()}
    }
    companion object {
        @Volatile private var recent:Recent?=null
        internal fun trimOpening(){recent=null}
        const val FRESH=30*60_000L;const val DAY=24*60*60_000L;const val RETENTION=7*DAY}
}
