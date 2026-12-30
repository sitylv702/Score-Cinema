package com.niteowltv.ondemand

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.time.*
import java.util.Calendar
import java.util.TimeZone
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Date

class Store(context: Context) : SQLiteOpenHelper(context,"ondemand-niteowl.db",null,2) {
    init { setWriteAheadLoggingEnabled(true) }
    private val cacheGen = java.util.concurrent.atomic.AtomicLong(0)
    private val maxCachedChars = 65_536
    private val memCache = object : android.util.LruCache<String, Pair<Long, String>>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Pair<Long, String>): Int =
            ((key.length + value.second.length) * 2).coerceAtLeast(64)
    }
    private fun cacheKey(b: String, k: String) = "$b\u0000$k"
    private fun evictBucketPrefix(prefix: String) {
        val snap = memCache.snapshot()
        for (k in snap.keys) {
            if (k.startsWith(prefix)) memCache.remove(k)
        }
    }
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.rawQuery("PRAGMA busy_timeout=5000", null).use { it.moveToFirst() } }
        runCatching { db.rawQuery("PRAGMA cache_size=-4000", null).use { it.moveToFirst() } }
        db.execSQL("PRAGMA synchronous=NORMAL")
        db.execSQL("PRAGMA temp_store=MEMORY")
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE records (bucket TEXT NOT NULL,k TEXT NOT NULL,v BLOB NOT NULL,ts INTEGER NOT NULL,PRIMARY KEY(bucket,k))")
        db.execSQL("CREATE INDEX by_time ON records(bucket,ts)")
        indexSchema(db)
    }
    private fun indexSchema(db:SQLiteDatabase){
        db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS title_search USING fts4(ref,name)")
    }
    override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int){if(old<2)indexSchema(db)}
    // Changes to provider settings invalidate just the derived Home page. This
    // reads no URL, credential, profile history or encrypted catalog payload.
    internal fun catalogRevision():String {
        val stamps=StringBuilder()
        readableDatabase.rawQuery("""SELECT bucket,k,ts FROM records
            WHERE (bucket='settings' AND k IN ('addons','on:cinema','on:service'))
            OR (bucket='provider' AND k='tmdb') OR bucket='addon-kind'
            ORDER BY bucket,k""",null).use{c->while(c.moveToNext()){
            stamps.append(c.getString(0)).append('/').append(c.getString(1)).append('=').append(c.getLong(2)).append('|')
        }}
        return stamps.toString().digest()
    }
    fun indexTitles(rows:org.json.JSONArray?){
        val entries=linkedMapOf<String,org.json.JSONObject>()
        for(i in arrayObjects(rows)){
            if(i.optString("name").isBlank() || i.optString("id").isBlank())continue
            val ref=(i.optString("type")+"|"+i.optString("id")+"|"+i.optString("owner")).digest()
            entries.putIfAbsent(ref,i)
        }
        if(entries.isEmpty())return
        val db=writableDatabase;db.beginTransaction()
        try{
            for(batch in entries.keys.toList().chunked(200)){
                val params=batch.joinToString(","){"?"}
                db.rawQuery("SELECT k FROM records WHERE bucket='cache:title-index' AND k IN ($params)",batch.toTypedArray()).use{c->
                    while(c.moveToNext())entries.remove(c.getString(0))
                }
            }
            for((ref,row) in entries){
                db.execSQL("INSERT INTO title_search(ref,name) VALUES(?,?)",arrayOf(ref,row.getString("name")))
                write("cache:title-index",ref,row.toString())
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun findTitles(query:String,page:Int):org.json.JSONObject{
        val terms=Regex("""[\p{L}\p{N}]+""").findAll(query.take(400)).map{it.value+"*"}.joinToString(" ")
        val rows=org.json.JSONArray()
        if(terms.isNotBlank())readableDatabase.rawQuery("""SELECT t.ref,r.v FROM title_search AS t
            JOIN records AS r ON r.bucket='cache:title-index' AND r.k=t.ref
            WHERE t.name MATCH ? ORDER BY t.name LIMIT 80 OFFSET ?""",arrayOf(terms,((page.coerceAtLeast(1)-1)*80).toString())).use{c->
            while(c.moveToNext())rows.put(org.json.JSONObject(unseal("cache:title-index",c.getString(0),c.getBlob(1))))
        }
        return obj("items" to rows,"more" to (rows.length()==80))
    }
    val profiles by lazy { Profiles(this) }
    private val boundProfile=ThreadLocal<String>()
    fun profileId()=boundProfile.get()?:profiles.active()
    fun <T> asProfile(id:String,work:()->T):T{
        val previous=boundProfile.get();boundProfile.set(id)
        try{return work()}finally{if(previous==null)boundProfile.remove() else boundProfile.set(previous)}
    }
    private fun namespace(b:String,k:String):String {
        if(!Profiles.personal(b,k))return b
        val profile=profileId()
        return if(profile==Profiles.PRIMARY)b else "profile:"+profile+"|"+b
    }
    fun deleteProfileRecords(id:String){
        try {
            for(type in listOf("movie","series"))del("cache:home-release-v1",(id+"|"+type).digest())
            if(id!=Profiles.PRIMARY){writableDatabase.delete("records","bucket GLOB ?",arrayOf("profile:"+id+"|*"));return}
            val rows=mutableListOf<Pair<String,String>>()
            readableDatabase.rawQuery("SELECT bucket,k FROM records WHERE bucket IN ('ui','trakt','release-reminders','episode-alert','nexus-watch') OR bucket GLOB 'trakt-data:*' OR bucket GLOB 'outbox:*'",null).use{c->
                while(c.moveToNext()){val b=c.getString(0);val key=c.getString(1);if(Profiles.personal(b,key))rows.add(b to key)}
            }
            for((b,key) in rows)writableDatabase.delete("records","bucket=? AND k=?",arrayOf(b,key))
        } finally {
            cacheGen.incrementAndGet()
            memCache.evictAll()
        }
    }
    private val secret:SecretKey by lazy {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("niteowl-local-v1",null) as? SecretKey) ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("niteowl-local-v1",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun write(b:String,k:String,v:String) {
        if(!Profiles.personal(b,k)){rawWrite(b,k,v);return}
        synchronized(profiles){if(profiles.contains(profileId()))rawWrite(namespace(b,k),k,v)}
    }
    private fun rawWrite(b:String,k:String,v:String) {
        val ts=System.currentTimeMillis()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,secret)
        cipher.updateAAD((b+"|"+k).toByteArray())
        val data=cipher.iv+cipher.doFinal(v.toByteArray())
        writableDatabase.execSQL("INSERT OR REPLACE INTO records(bucket,k,v,ts) VALUES(?,?,?,?)",arrayOf(b,k,data,ts))
        cacheGen.incrementAndGet()
        val ck=cacheKey(b,k)
        if(v.length<=maxCachedChars)memCache.put(ck,ts to v) else memCache.remove(ck)
    }
    fun read(bucket:String,k:String):Pair<Long,String>? = rawRead(namespace(bucket,k),k)
    // Bounded, indexed reads. Derive the namespace per key, exactly like read().
    // Each record still has its own AES-GCM check and authenticated bucket/key.
    internal fun page(bucket:String,keys:Collection<String>):Map<String,String>{
        val out=HashMap<String,String>()
        for((b,requested) in keys.distinct().groupBy{namespace(bucket,it)}){
            val missing=ArrayList<String>()
            for(key in requested){
                val hit=memCache.get(cacheKey(b,key))
                if(hit!=null)out[key]=hit.second else missing.add(key)
            }
            if(missing.isEmpty())continue
            for(chunk in missing.chunked(32)){
                val args=chunk.joinToString(","){"?"}
                val gen=cacheGen.get()
                try{
                    readableDatabase.rawQuery("SELECT k,ts,v FROM records WHERE bucket=? AND k IN ($args)",
                        (listOf(b)+chunk).toTypedArray()).use{cursor->
                        while(cursor.moveToNext()){
                            val key=cursor.getString(0)
                            val ts=cursor.getLong(1)
                            val blob=cursor.getBlob(2)
                            try{
                                val plain=unseal(b,key,blob)
                                out[key]=plain
                                if(plain.length<=maxCachedChars && cacheGen.get()==gen){
                                    memCache.put(cacheKey(b,key),ts to plain)
                                }
                            }catch(_:java.security.GeneralSecurityException){
                                if(b.startsWith("cache:")){
                                    runCatching{writableDatabase.delete("records","bucket=? AND k=?",arrayOf(b,key))}
                                    memCache.remove(cacheKey(b,key))
                                }
                            }catch(_:Exception){}
                        }
                    }
                }catch(_:android.database.sqlite.SQLiteException){
                    for(key in chunk)runCatching{rawRead(b,key)}.getOrNull()?.let{out[key]=it.second}
                }
            }
        }
        return out
    }
    private fun rawRead(b:String,k:String):Pair<Long,String>? {
        val ck=cacheKey(b,k)
        memCache.get(ck)?.let{return it}
        val gen=cacheGen.get()
        val row=readableDatabase.rawQuery("SELECT ts,v FROM records WHERE bucket=? AND k=?",arrayOf(b,k)).use {
            if(!it.moveToFirst()) return null
            it.getLong(0) to it.getBlob(1)
        }
        val plain=try{
            unseal(b,k,row.second)
        }catch(e:java.security.GeneralSecurityException){
            if(b.startsWith("cache:")){
                runCatching{writableDatabase.delete("records","bucket=? AND k=?",arrayOf(b,k))}
                memCache.remove(ck)
                return null
            }
            throw e
        }
        val pair=row.first to plain
        if(plain.length<=maxCachedChars && cacheGen.get()==gen){
            memCache.put(ck,pair)
        }
        return pair
    }
    private fun unseal(b:String,k:String,bytes:ByteArray):String {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,secret,GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        cipher.updateAAD((b+"|"+k).toByteArray())
        return String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8)
    }
    fun del(b:String,k:String){
        val ns=namespace(b,k)
        cacheGen.incrementAndGet()
        memCache.remove(cacheKey(ns,k))
        writableDatabase.delete("records","bucket=? AND k=?",arrayOf(ns,k))
    }
    fun clearCache(){
        cacheGen.incrementAndGet()
        evictBucketPrefix("cache:")
        writableDatabase.execSQL("DELETE FROM title_search")
        writableDatabase.delete("records","bucket LIKE 'cache:%'",null)
    }
    fun expire(){
        cacheGen.incrementAndGet()
        evictBucketPrefix("cache:")
        writableDatabase.execSQL("UPDATE records SET ts=0 WHERE bucket LIKE 'cache:%'")
    }
    fun purge(b:String){
        cacheGen.incrementAndGet()
        evictBucketPrefix("$b\u0000")
        writableDatabase.delete("records","bucket=?",arrayOf(b))
    }
    fun keys(b:String):List<String> = readableDatabase.rawQuery("SELECT k FROM records WHERE bucket=? ORDER BY ts DESC",arrayOf(namespace(b,""))).use { c -> buildList { while(c.moveToNext()) add(c.getString(0)) } }
    companion object {
       val pacific:TimeZone=TimeZone.getTimeZone("America/Los_Angeles")
       private val dayFormat=object:ThreadLocal<SimpleDateFormat>(){
           override fun initialValue()=SimpleDateFormat("yyyy-MM-dd",Locale.US).apply{timeZone=pacific}
       }
       fun day(time:Long=System.currentTimeMillis()):String=dayFormat.get()!!.format(Date(time))
       fun midnight():Long=Calendar.getInstance(pacific).apply { add(Calendar.DAY_OF_MONTH,1);set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0) }.timeInMillis
    }
}
