package com.niteowltv.ondemand

import android.app.*
import android.content.*
import android.os.Build
import android.content.pm.PackageManager
import org.json.JSONArray

object EpisodeAlerts {
    fun allowed(ctx:Context)=Build.VERSION.SDK_INT<33||ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==PackageManager.PERMISSION_GRANTED
    fun deliver(e:Engine,day:String,cancel:()->Boolean){
        val ctx=e.ctx
        if(e.db.read("ui","episodeNotifications")?.second!="on"||!allowed(ctx))return
        val channels=ctx.getSystemService(NotificationManager::class.java)
        if(!channels.areNotificationsEnabled())return
        if(Build.VERSION.SDK_INT>=26)channels.createNotificationChannel(NotificationChannel("episode-releases","Episode releases",NotificationManager.IMPORTANCE_DEFAULT))
        val shows=listOf("favorites","following").flatMap{arrayObjects(JSONArray(e.db.read("ui",it)?.second?:"[]"))}.filter{it.optString("type")=="series"}.distinctBy{it.optString("id")}
        val rows=mutableListOf<Pair<String,String>>()
        for(s in shows){
            if(cancel()||e.playing)return
            val id=s.optString("id")
            val m=runCatching{if(id.startsWith("maze:"))e.feeds.mazeMeta(id)else e.meta(s.optString("owner"),"series",s.optString("playId").takeIf{it.startsWith("tt")}?:id)}.getOrNull()?:continue
            for(v in arrayObjects(m.optJSONArray("videos"))){
                val ref="series|"+id+"|"+v.optString("id");val marker=(day+"|"+ref).digest()
                if(v.optString("released").take(10)!=day||v.optInt("episode",-1)<0||e.db.read("episode-alert",marker)!=null||e.db.read("ui","watched:"+ref)?.second=="true")continue
                rows+=marker to (s.optString("name")+" · S"+v.optInt("season")+" E"+v.optInt("episode")+"  "+v.optString("title"))
            }
        }
        if(rows.isEmpty()||cancel()||e.playing)return
        val profile=e.db.profileId();val target=PendingIntent.getActivity(ctx,21,Intent(ctx,MainActivity::class.java).setAction("com.niteowltv.ondemand.EPISODES").setData(android.net.Uri.parse("niteowl-episodes:"+profile)).putExtra("profile",profile),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n=if(Build.VERSION.SDK_INT>=26)Notification.Builder(ctx,"episode-releases")else @Suppress("DEPRECATION") Notification.Builder(ctx)
        n.setSmallIcon(com.niteowltv.ondemand.R.drawable.owl_icon).setContentTitle(if(rows.size==1)"New episode" else rows.size.toString()+" new episodes").setContentText(rows.first().second).setContentIntent(target).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE)
        channels.notify(profile,6021,n.build());rows.forEach{e.db.write("episode-alert",it.first,day)}
    }
}
