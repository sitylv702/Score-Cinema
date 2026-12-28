package com.niteowltv.player

import android.app.*
import android.content.*
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object FightReminders {
    val offsets=listOf(1440,60,15,0)
    fun prefs(c:Context)=c.getSharedPreferences("event-reminders",Context.MODE_PRIVATE)
    fun target(start:Long,minutes:Int)=start-minutes*60000L
    fun key(id:String)="fight-reminder-"+UUID.nameUUIDFromBytes(id.toByteArray())
    @Synchronized fun put(c:Context,f:Fight,minutes:Int){
        if(minutes !in offsets)return
        val token=UUID.randomUUID().toString()
        val data=JSONObject().put("start",f.start).put("minutes",minutes).put("title",f.title).put("token",token).put("promotion",f.promotion)
        prefs(c).edit().putString(f.id,data.toString()).commit()
        val work=OneTimeWorkRequestBuilder<FightReminderWorker>().setBackoffCriteria(BackoffPolicy.LINEAR,30,TimeUnit.SECONDS).setInputData(workDataOf("id" to f.id,"token" to token))
            .setInitialDelay(maxOf(0,target(f.start,minutes)-System.currentTimeMillis()),TimeUnit.MILLISECONDS).build()
        val wm=WorkManager.getInstance(c)
        wm.enqueueUniqueWork(key(f.id),ExistingWorkPolicy.REPLACE,work)

    }
    @Synchronized fun remove(c:Context,id:String){
        prefs(c).edit().remove(id).commit()
        WorkManager.getInstance(c).cancelUniqueWork(key(id))
        c.getSystemService(NotificationManager::class.java).cancel(id,1)
        if(prefs(c).all.isEmpty())WorkManager.getInstance(c).cancelUniqueWork("fight-reminder-updates")
    }
    @Synchronized fun reconcile(c:Context,events:List<Fight>){
        if(prefs(c).all.isEmpty())return
        val known=events.mapTo(hashSetOf()){it.id}
        for((id,value) in prefs(c).all){
            if(id in known)continue
            val r=(value as? String)?.let(::JSONObject)?:continue
            if(id.startsWith("guide/")){
                val replacement=events.singleOrNull{it.id.startsWith("guide/") && it.title.equals(r.optString("title"),true) && it.promotion==r.optString("promotion") && kotlin.math.abs(it.start-r.optLong("start"))<=3*86400000L}
                if(replacement!=null){remove(c,id);if(replacement.state=="UPCOMING")put(c,replacement,r.getInt("minutes"));continue}
            }
            if(r.optLong("start")<System.currentTimeMillis()-8*3600000L)remove(c,id)
        }
        for(f in events){val v=prefs(c).getString(f.id,null)?.let(::JSONObject)?:continue
            if(f.state in listOf("CANCELLED","FINAL","POSTPONED") || f.start<System.currentTimeMillis()-8*3600000L)remove(c,f.id)
            else if(v.getLong("start")!=f.start)put(c,f,v.getInt("minutes"))
        }
    }
}
class FightReminderWorker(val ctx:Context,p:WorkerParameters):CoroutineWorker(ctx,p){
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        val id=inputData.getString("id") ?: run {
            // Retire the v2.2.13 periodic reconciliation job after an in-place update.
            WorkManager.getInstance(ctx).cancelUniqueWork("fight-reminder-updates")
            return@withContext Result.success()
        }
        val prefs=FightReminders.prefs(ctx);if(prefs.all.isEmpty())return@withContext Result.success()
        val stored=prefs.getString(id,null)?.let(::JSONObject)?:return@withContext Result.success()
        if(stored.optString("token")!=inputData.getString("token"))return@withContext Result.success()
        val settings=ctx.getSharedPreferences("player",Context.MODE_PRIVATE)
        val initial=DirectorPreferences.sport(stored.optString("promotion")).takeUnless{it=="Other sports"}
            ?:DirectorPreferences.sport(stored.optString("title"))
        if(!DirectorPreferences(settings).allows(initial,DirectorType.START))return@withContext Result.success()
        val now=System.currentTimeMillis()
        val source=runCatching{val list=Vault(ctx).get();list.getOrNull(ctx.getSharedPreferences("player",0).getInt("active",0))}.getOrNull()
        val lineup=source?.let{runCatching{Feeds.lastKnown(it)?:PlaylistCache.forBrowse(ctx,it)}.getOrNull()}
        val guide=if(source!=null && lineup!=null)runCatching{
            GuideSync.remember(source,lineup)
            val identity=GuideSync.cacheIdentity(ctx,source,lineup.guide)
            val snapshot=GuideSync.current(ctx,source)?.snapshot?.takeIf{it.saved>0}?:GuideCache(ctx.cacheDir,identity).read(now)
            if(identity==GuideSync.cacheIdentity(ctx,source,lineup.guide))snapshot?.entries.orEmpty() else emptyMap()
        }.getOrDefault(emptyMap()) else emptyMap()
        val cards=FightCards(ctx)
        val store=FightStore(ctx)
        val events=store.refreshActive(store.load(false)).map{if(prefs.contains(it.id))cards.detail(it,false) else it}
        FightReminders.reconcile(ctx,events)
        val r=prefs.getString(id,null)?.let(::JSONObject)?:return@withContext Result.success()
        if(r.getString("token")!=inputData.getString("token"))return@withContext Result.success()
        val start=r.getLong("start");val atStart=r.getInt("minutes")==0
        if(now-FightReminders.target(start,r.getInt("minutes")) !in 0..(if(atStart)8*3600000L else 900000L)){FightReminders.remove(ctx,id);return@withContext Result.success()}
        val f=events.firstOrNull{it.id==id}
        if(f==null)return@withContext Result.retry()
        if(f.state in setOf("FINAL","CANCELLED","POSTPONED"))return@withContext Result.success()
        val preferences=DirectorPreferences(settings)
        val sport=DirectorPreferences.fight(f)
        if(!preferences.allows(sport,DirectorType.START))return@withContext Result.success()
        val broadcasts=FightData.broadcasts(f,lineup?.channels.orEmpty(),guide,now)
        if(atStart && !GuardianPro.verified(f,now).state.endsWith("LIVE"))return@withContext Result.retry()
        val n=ctx.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)n.createNotificationChannel(NotificationChannel("fight-events","Fight Night reminders",NotificationManager.IMPORTANCE_LOW))
        val builder=NotificationCompat.Builder(ctx,"fight-events").setSmallIcon(com.niteowltv.player.R.drawable.owl)
            .setContentTitle(r.getString("title")).setContentText("Scheduled "+GameCalendar.format(start,"EEE, MMM d · h:mm a z"))
            .setSilent(true).setAutoCancel(true).setOnlyAlertOnce(true).setTimeoutAfter(30*60000L)
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val uri=Uri.Builder().scheme("niteowl").authority("fight").appendPath(id).build()
        val view=Intent(ctx,PlayerActivity::class.java).setData(uri).putExtra("mode","fight").putExtra("fight-id",id)
        // Notification bodies are informational in Elite. Only the explicit action may open playback.
        val watch=broadcasts.isNotEmpty() && GuardianPro.verified(f,now).state.endsWith("LIVE")
        if(watch){
            builder.addAction(0,"Watch Now",PendingIntent.getActivity(ctx,1,Intent(view).putExtra("fight-watch",true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),flags))
        }
        builder.addAction(0,"Dismiss",PendingIntent.getBroadcast(ctx,0,Intent(ctx,FightDismiss::class.java).setData(uri),flags))
        if(n.areNotificationsEnabled() && prefs.getString(id,null)==r.toString() && NetworkPolicy.fight(settings,f,manual=true)
            && "fight-reminders" !in NetworkPolicy.blocked(settings) && NetworkPolicy.record(settings,"reminder-"+id+start+r.getInt("minutes"),
                f.title,"Scheduled "+GameCalendar.format(start,"EEE, MMM d · h:mm a z"),f.promotion,manual=true)){
            n.notify(id,1,builder.build())
            if(NetworkPolicy.overlay(settings))FightAlert.current.value=FightAlert.Notice(id,r.getString("title"),start,now,watch,sport,
                broadcasts.firstOrNull{it.current}?.let{GameSwitch.Route(it.station,null,f,it)})
        }
        if(prefs.getString(id,null)==r.toString())prefs.edit().remove(id).commit()
        if(prefs.all.isEmpty())WorkManager.getInstance(ctx).cancelUniqueWork("fight-reminder-updates")
        Result.success()
    }
}
class FightDismiss:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){i.data?.lastPathSegment?.let{c.getSystemService(NotificationManager::class.java).cancel(it,1)}}}
