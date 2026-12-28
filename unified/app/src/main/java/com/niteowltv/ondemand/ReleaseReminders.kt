package com.niteowltv.ondemand

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.Executors

class ReleaseReminderReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val pending=goAsync()
        ReleaseReminders.worker.execute{try{ReleaseReminders.deliver(Engine.get(context))}finally{pending.finish()}}
    }
}

object ReleaseReminders {
    const val OPEN="com.niteowltv.ondemand.RELEASE"
    private const val BUCKET="release-reminders"
    val worker=Executors.newSingleThreadExecutor()
    fun list(e:Engine)=JSONArray(e.db.keys(BUCKET).mapNotNull{e.db.read(BUCKET,it)?.let{v->JSONObject(v.second)}})
    fun due(event:JSONObject,lead:Int):Long{
        val time=event.optLong("at").takeIf{it>0}?:ReleaseDates.dayAt(event.getString("day"),9)
        return Calendar.getInstance(Store.pacific).apply{timeInMillis=time;add(Calendar.DATE,-lead)}.timeInMillis
    }
    @Synchronized fun save(e:Engine,args:JSONObject):String{
        val event=args.getJSONObject("event");val id=event.getString("eventId");val lead=args.getInt("lead")
        require(id.length in 1..200&&lead in listOf(0,1,7)&&ReleaseDates.valid(event.getString("day")))
        require(event.getString("day")>=Store.day()){"This release date has passed."}
        val old=e.db.read(BUCKET,id)?.let{JSONObject(it.second)}
        val sent=old?.optBoolean("sent")==true&&old.optJSONObject("event")?.optString("day")==event.optString("day")
        val row=obj("event" to event,"lead" to lead,"due" to due(event,lead),"sent" to sent)
        e.db.write(BUCKET,id,row.toString());schedule(e)
        return if(EpisodeAlerts.allowed(e.ctx))"Reminder saved" else "Reminder saved · allow notifications to receive it"
    }
    @Synchronized fun deleted(e:Engine,profile:String,rows:JSONArray){
        val manager=e.ctx.getSystemService(NotificationManager::class.java)
        for(row in arrayObjects(rows))manager.cancel(profile+"|"+row.getJSONObject("event").getString("eventId"),1)
        manager.cancel(profile,6021);schedule(e)
    }
    @Synchronized fun remove(e:Engine,id:String){e.db.del(BUCKET,id);e.ctx.getSystemService(NotificationManager::class.java).cancel(e.db.profileId()+"|"+id,1);schedule(e)}
    fun observePage(e:Engine,events:List<JSONObject>){
        if(events.isEmpty())return
        val byId=events.associateBy{it.optString("eventId")}
        for(profile in e.db.profiles.ids())e.db.asProfile(profile){
            for(id in e.db.keys(BUCKET))byId[id]?.let{observe(e,it)}
        }
    }
    @Synchronized fun observe(e:Engine,event:JSONObject){
        val id=event.optString("eventId");val row=e.db.read(BUCKET,id)?.let{JSONObject(it.second)}?:return
        val old=row.getJSONObject("event")
        if(old.optString("day")==event.optString("day")&&old.optLong("at")==event.optLong("at"))return
        row.put("event",event).put("due",due(event,row.getInt("lead")))
        // An event already delivered keeps its single notification identity.
        e.db.write(BUCKET,id,row.toString());schedule(e)
    }
    private fun schedule(e:Engine){
        val ctx=e.ctx;val alarm=ctx.getSystemService(AlarmManager::class.java)
        val pending=PendingIntent.getBroadcast(ctx,437,Intent(ctx,ReleaseReminderReceiver::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val all=e.db.profiles.ids().flatMap{id->e.db.asProfile(id){arrayObjects(list(e))}}
        val next=all.filter{!it.optBoolean("sent")&&it.getJSONObject("event").optString("day")>=Store.day()}.minOfOrNull{it.getLong("due")}
        if(next==null||!EpisodeAlerts.allowed(ctx)||!ctx.getSystemService(NotificationManager::class.java).areNotificationsEnabled())alarm.cancel(pending)
        else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,maxOf(next,System.currentTimeMillis()+1200),pending)
    }
    @Synchronized fun deliver(e:Engine){
        val ctx=e.ctx;val manager=ctx.getSystemService(NotificationManager::class.java)
        if(!EpisodeAlerts.allowed(ctx)||!manager.areNotificationsEnabled()){schedule(e);return}
        if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(NotificationChannel("release-calendar","Release reminders",NotificationManager.IMPORTANCE_DEFAULT))
        for(profile in e.db.profiles.ids())e.db.asProfile(profile){for(row in arrayObjects(list(e))){
            val event=row.getJSONObject("event");val day=event.getString("day");val id=event.getString("eventId")
            if(row.optBoolean("sent")||row.getLong("due")>System.currentTimeMillis()||day<Store.day())continue
            val open=Intent(ctx,MainActivity::class.java).setAction(OPEN).setData(Uri.parse("niteowl-reminder:"+Uri.encode(profile+"|"+id))).putExtra("profile",profile).putExtra("day",day)
            val content=PendingIntent.getActivity(ctx,0,open,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val b=if(Build.VERSION.SDK_INT>=26)Notification.Builder(ctx,"release-calendar") else Notification.Builder(ctx)
            manager.notify(profile+"|"+id,1,b.setSubText(e.db.profiles.name(profile)).setVisibility(Notification.VISIBILITY_PRIVATE).setSmallIcon(com.niteowltv.ondemand.R.drawable.owl_icon).setContentTitle(event.getJSONObject("item").getString("name")).setContentText(day+" · "+event.getJSONArray("kinds").optString(0)).setContentIntent(content).setOnlyAlertOnce(true).setAutoCancel(true).build())
            e.db.write(BUCKET,id,row.put("sent",true).toString())
        }}
        schedule(e)
    }
    fun refresh(e:Engine,stop:()->Boolean){
        val seen=mutableMapOf<String,JSONObject?>()
        for(profile in e.db.profiles.ids()){
            if(stop()||e.playing)return
            e.db.asProfile(profile){
                for(row in arrayObjects(list(e))){
                    if(stop()||e.playing||row.optBoolean("sent"))continue
                    val event=row.getJSONObject("event");val id=event.getString("eventId")
                    if(!seen.containsKey(id))seen[id]=runCatching{e.calendar.recheck(event)}.getOrNull()
                    seen[id]?.let{observe(e,it)}
                }
            }
        }
        deliver(e)
    }
}
