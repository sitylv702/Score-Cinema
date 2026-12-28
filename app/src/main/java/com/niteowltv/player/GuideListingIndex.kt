package com.niteowltv.player

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import okio.ByteString.Companion.encodeUtf8
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.IdentityHashMap

/** Disposable viewport index. The authenticated playlist and durable guide snapshot
 * are independent of this database. Unpublished generations are invisible to readers. */
internal class GuideListingIndex(context:Context,identity:String) {
    private val profile=identity.encodeUtf8().sha256().hex()
    private val store=database(context.applicationContext)
    private val cache=GuideCache(context.cacheDir,identity)
    var savedRevision:Long?=null;private set
    private var capturedOpening=false
    data class Metadata(val saved:Long,val identities:Map<String,String>)

    private class Store(app:Context):SQLiteOpenHelper(app,File(app.cacheDir,"guide-window-v1.db").absolutePath,null,2){
        init{setWriteAheadLoggingEnabled(true)}
        override fun onConfigure(db:SQLiteDatabase){
            super.onConfigure(db)
            db.execSQL("PRAGMA synchronous=NORMAL")
            db.execSQL("PRAGMA temp_store=MEMORY")
        }
        override fun onCreate(db:SQLiteDatabase){
            db.execSQL("CREATE TABLE snapshot(profile TEXT PRIMARY KEY,saved INTEGER NOT NULL,latest_end INTEGER NOT NULL,generation TEXT NOT NULL UNIQUE)")
            db.execSQL("CREATE TABLE station(g TEXT NOT NULL,channel TEXT NOT NULL,schedule INTEGER,name TEXT,PRIMARY KEY(g,channel))")
            db.execSQL("CREATE TABLE listing(g TEXT NOT NULL,schedule INTEGER NOT NULL,part INTEGER NOT NULL,payload BLOB NOT NULL,PRIMARY KEY(g,schedule,part))")
            db.execSQL("CREATE TABLE pending(g TEXT PRIMARY KEY)")
        }
        override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
            // Only the rebuildable index, never the usable snapshot or provider database.
            for(table in listOf("listing","station","snapshot"))db.execSQL("DROP TABLE IF EXISTS $table")
            onCreate(db)
        }
    }
    companion object{
        private var cached:Pair<File,Store>?=null
        @Synchronized private fun database(app:Context):Store{
            val dir=app.cacheDir
            return cached?.takeIf{it.first==dir}?.second?:Store(app).also{cached=dir to it}
        }
    }
    fun metadata(now:Long,revision:Long?):Metadata?{
        if(revision==null || now-revision !in 0..GuideCache.RETENTION)return null
        val db=store.readableDatabase
        val generation=db.rawQuery("SELECT latest_end,generation FROM snapshot WHERE profile=? AND saved=?",arrayOf(profile,revision.toString())).use{
            if(it.moveToFirst() && (now-revision<=GuideCache.DAY || it.getLong(0)>now))it.getString(1) else null
        }?:return null
        val names=HashMap<String,String>()
        db.rawQuery("SELECT channel,name FROM station WHERE g=? AND name IS NOT NULL",arrayOf(generation)).use{
            while(it.moveToNext())names[it.getString(0)]=it.getString(1)
        }
        savedRevision=revision
        cache.trackRevision(revision)
        return Metadata(revision,names)
    }
    private inline fun SQLiteDatabase.batch(write:()->Unit){
        beginTransactionNonExclusive()
        try{write();setTransactionSuccessful()}finally{endTransaction()}
    }
    private fun sweep(db:SQLiteDatabase){
        val stale=ArrayList<String>()
        db.rawQuery("SELECT g FROM pending",null).use{while(it.moveToNext())stale+=it.getString(0)}
        for(g in stale){
            for(table in listOf("station","listing")){
                while(db.delete(table,"rowid IN (SELECT rowid FROM $table WHERE g=? LIMIT 512)",arrayOf(g))>0)Unit
            }
            db.delete("pending","g=?",arrayOf(g))
        }
    }
    fun replace(snapshot:GuideCache.Snapshot,guard:()->Unit={})=synchronized(store){
        val db=store.writableDatabase
        sweep(db)
        val current=db.rawQuery("SELECT saved FROM snapshot WHERE profile=?",arrayOf(profile)).use{if(it.moveToFirst())it.getLong(0) else 0L}
        if(current>=snapshot.saved)return@synchronized
        val g=java.util.UUID.randomUUID().toString()
        db.execSQL("INSERT INTO pending VALUES(?)",arrayOf(g))
        val ids=IdentityHashMap<List<Show>,Long>()
        var lastEnd=0L
        val keys=sequence{
            yieldAll(snapshot.entries.keys)
            for(key in snapshot.identities.keys)if(key !in snapshot.entries)yield(key)
        }
        db.compileStatement("INSERT INTO listing VALUES(?,?,?,?)").use{listing->
            db.compileStatement("INSERT INTO station VALUES(?,?,?,?)").use{station->
                for(chunk in keys.chunked(128)){
                    guard()
                    db.batch{
                        for(key in chunk){
                            val rows=snapshot.entries[key]
                            val id=if(rows.isNullOrEmpty())null else ids.getOrPut(rows){
                                val index=ids.size.toLong()
                                val data=if(rows is GuidePages.Page)rows.binary() else GuidePages.encode(rows)
                                lastEnd=maxOf(lastEnd,if(rows is GuidePages.Page)rows.lastEnd else rows.maxOf{it.end})
                                listing.bindString(1,g);listing.bindLong(2,index)
                                // Keep even unusually verbose XML below the CursorWindow row size.
                                for(i in data.indices step 262144){
                                    listing.bindLong(3,i.toLong())
                                    listing.bindBlob(4,if(data.size<=262144)data else data.copyOfRange(i,minOf(i+262144,data.size)))
                                    listing.executeInsert()
                                }
                                index
                            }
                            station.bindString(1,g);station.bindString(2,key)
                            if(id==null)station.bindNull(3) else station.bindLong(3,id)
                            val name=snapshot.identities[key]
                            if(name==null)station.bindNull(4) else station.bindString(4,name)
                            station.executeInsert()
                        }
                    }
                }
            }
        }
        guard()
        db.batch{
            val args=arrayOf<Any>(profile,snapshot.saved-GuideCache.RETENTION)
            db.execSQL("INSERT INTO pending SELECT generation FROM snapshot WHERE profile=? OR saved<?",args)
            db.execSQL("DELETE FROM snapshot WHERE profile=? OR saved<?",args)
            db.execSQL("INSERT INTO snapshot VALUES(?,?,?,?)",arrayOf(profile,snapshot.saved,lastEnd,g))
            db.delete("pending","g=?",arrayOf(g))
        }
        sweep(db)
    }

    /** One statement sees a single committed generation even when the writer flips profiles. */
    fun window(keys:List<String>,from:Long,until:Long,selected:String?):Map<String,List<Show>>{
        if(keys.isEmpty())return emptyMap()
        val db=store.readableDatabase
        val result=HashMap<String,List<Show>>()
        val requested=(if(selected==null || selected in keys)keys else keys+selected)
        for(group in requested.chunked(256)){
            val slots=group.joinToString(","){"?"}
            val sql="SELECT s.channel,l.payload FROM snapshot p JOIN station s ON s.g=p.generation JOIN listing l ON l.g=s.g AND l.schedule=s.schedule WHERE p.profile=? AND s.channel IN ($slots) ORDER BY s.channel,l.part"
            db.rawQuery(sql,(listOf(profile)+group).toTypedArray()).use{rows->
                var channel:String?=null
                val bytes=ByteArrayOutputStream(8192)
                fun emit(){
                    val key=channel?:return
                    val schedule=try{GuidePages.decode(bytes.toByteArray())}
                    catch(_:Exception){throw android.database.sqlite.SQLiteException("Incomplete guide index block")}
                    val first=GuideWindow.first(schedule,from)
                    val range=ArrayList<Show>(12)
                    var extra=0
                    for(i in first until schedule.size){
                        val show=schedule[i]
                        if(show.end<=from)continue
                        if(show.start>=until){
                            if(key!=selected || ++extra>3)break
                        }
                        range.add(show)
                    }
                    if(range.isNotEmpty())result[key]=range
                    bytes.reset()
                }
                while(rows.moveToNext()){
                    val key=rows.getString(0)
                    if(key!=channel){emit();channel=key}
                    bytes.write(rows.getBlob(1))
                }
                emit()
            }
        }
        if(!capturedOpening && from==GuideWindow.floor(System.currentTimeMillis()) && selected!=null && result[selected]?.isNotEmpty()==true){
            savedRevision?.let{cache.rememberWindow(it,result)}
            capturedOpening=true
        }
        return result
    }
}
