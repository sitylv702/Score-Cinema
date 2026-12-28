package com.niteowltv.player
import android.app.*
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

val Context.diskSettings by preferencesDataStore("storage")
val folderKey=stringPreferencesKey("recording_tree")
@Entity(tableName="recordings") data class Capture(@PrimaryKey val job:String,val name:String,val status:String,val uri:String="")
@Dao interface CaptureDao {
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun save(c:Capture)
    @Query("SELECT * FROM recordings ORDER BY rowid DESC LIMIT 100") suspend fun recent():List<Capture>
}
@Database(entities=[Capture::class],version=1,exportSchema=false)
abstract class LibraryDb:RoomDatabase(){
    abstract fun recordings():CaptureDao
    companion object{
        @Volatile private var instance:LibraryDb?=null
        fun get(c:Context)=instance?:synchronized(this){instance?:Room.databaseBuilder(c.applicationContext,LibraryDb::class.java,"recordings.db").build().also{instance=it}}
    }
}
object Connections {
    private val owners=HashMap<Any,String>()
    @Synchronized fun take(owner:Any,source:String,limit:Int):Boolean{
        if(owners[owner]==source)return true
        if(owners.values.count{it==source}>=limit)return false
        owners[owner]=source;return true
    }
    @Synchronized fun count(source:String)=owners.values.count{it==source}
    @Synchronized fun handoff(from:Any,to:Any,source:String,limit:Int):Boolean{
        if(owners[from]!=source || owners.containsKey(to) || count(source)>limit)return false
        owners.remove(from);owners[to]=source;return true
    }
    @Synchronized fun drop(owner:Any){owners.remove(owner)}
}
private val recordingFailures = setOf(
    "Recording window ended", "Subscription removed", "Choose a recording folder",
    "Channel unavailable", "Provider connection limit", "Stream unavailable",
    "Recording requires an MPEG-TS stream", "Folder unavailable"
)

internal fun recordingFailureMessage(error: Exception): String =
    error.message?.takeIf { error is IllegalStateException && it in recordingFailures }
        ?: "Provider or storage unavailable"

class Recorder(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params){
    private val repo=LibraryDb.get(ctx).recordings()
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        val c=applicationContext;val job=id.toString();val name=inputData.getString("title")?:return@withContext Result.failure()
        val end=inputData.getLong("end",0);var doc:Uri?=null;var complete=false
        try{
            check(end>System.currentTimeMillis()){"Recording window ended"}
            val source=Vault(c).get().firstOrNull{sourceKey(it)==inputData.getString("source")}?:error("Subscription removed")
            val tree=Uri.parse(c.diskSettings.data.first()[folderKey]?:error("Choose a recording folder"))
            val feed=Feeds.lineup(source);val channel=feed.channels.firstOrNull{it.key==inputData.getString("station")}?:error("Channel unavailable")
            check(!FamilyRestrictions(c).blocked(channel)){"Restricted channel"}
            val max=if(!source.xtream)runCatching{Feeds.accountCounters(source)?.simultaneousStreams}.getOrNull() else feed.simultaneousStreams
            check(Connections.take(this@Recorder,source.reservationKey(),source.playbackLimit(max))){"Provider connection limit"}
            setForeground(foreground(name))
            val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
            val call=Feeds.http.newCall(okhttp3.Request.Builder().url(channel.url).build())
            // Interrupt a blocked socket read when WorkManager cancels this recording.
            val cancelRead=launch(start=CoroutineStart.UNDISPATCHED){try{awaitCancellation()}finally{call.cancel()}}
            try{call.execute().use{resp->
                check(resp.isSuccessful){"Stream unavailable"};val bytes=resp.body!!.byteStream().buffered();bytes.mark(564)
                val probe=ByteArray(377);java.io.DataInputStream(bytes).readFully(probe);bytes.reset()
                check(probe[0]==0x47.toByte() && probe[188]==0x47.toByte() && probe[376]==0x47.toByte()){"Recording requires an MPEG-TS stream"}
                val dest=DocumentsContract.createDocument(c.contentResolver,parent,"video/mp2t",name.replace(Regex("[^\\p{L}\\p{N} ._-]"),"_").take(75)+"-"+System.currentTimeMillis()+".ts")?:error("Folder unavailable")
                doc=dest
                repo.save(Capture(job,name,"Recording",dest.toString()))
                c.contentResolver.openOutputStream(dest,"w")!!.use{out->
                    val chunk=ByteArray(65536);while(System.currentTimeMillis()<end){ensureActive();val n=bytes.read(chunk);if(n<0)throw IOException("Stream ended early");out.write(chunk,0,n)}
                }
            }}finally{cancelRead.cancel()}
            complete=true;repo.save(Capture(job,name,"Finished",doc.toString()));Result.success()
        }catch(e:CancellationException){withContext(NonCancellable){repo.save(Capture(job,name,"Interrupted"))};throw e}
        catch(e:Exception){repo.save(Capture(job,name,recordingFailureMessage(e)));Result.failure()}
        finally{Connections.drop(this@Recorder);if(!complete)doc?.let{runCatching{DocumentsContract.deleteDocument(c.contentResolver,it)}}}
    }
    private fun foreground(name:String):ForegroundInfo {
        val c=applicationContext;val nm=c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder=if(Build.VERSION.SDK_INT>=26){nm.createNotificationChannel(NotificationChannel("record","Recordings",NotificationManager.IMPORTANCE_LOW));Notification.Builder(c,"record")}else Notification.Builder(c)
        val n=builder.setSmallIcon(com.niteowltv.player.R.drawable.owl).setContentTitle("Score Cinema recording").setContentText(name).setOngoing(true).build()
        return if(Build.VERSION.SDK_INT>=29)ForegroundInfo(id.hashCode(),n,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(id.hashCode(),n)
    }
}
fun sourceKey(s:Source)=Station("","","",s.url+"\u0000"+s.user).key
