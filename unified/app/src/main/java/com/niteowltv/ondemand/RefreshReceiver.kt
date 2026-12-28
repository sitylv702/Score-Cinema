package com.niteowltv.ondemand

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result=goAsync()
        foreground(context){result.finish()}
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        const val JOB = 29017

        fun foreground(context: Context, finished: ()->Unit = {}) {
            val ctx = context.applicationContext
            val alarm = PendingIntent.getBroadcast(ctx,17,Intent(ctx,RefreshReceiver::class.java)
                .setAction("com.niteowltv.ondemand.MIDNIGHT"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,Store.midnight(),alarm)
            worker.execute { try {
                if (com.niteowltv.player.LiveVisibility.active) return@execute
                val e = Engine.get(ctx)
                val today = Store.day()
                if (e.db.read("scheduler","installed") == null) {
                    e.db.write("scheduler","installed",today)
                    e.db.write("scheduler","finished",today)
                }
                if (e.playing || e.db.read("scheduler","finished")?.second == today) return@execute
                val jobs = ctx.getSystemService(JobScheduler::class.java)
                if (jobs.getPendingJob(JOB) != null) return@execute
                val request = JobInfo.Builder(JOB,ComponentName(ctx,DailyRefresh::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setBackoffCriteria(15*60*1000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build()
                jobs.schedule(request)
            } finally { finished() } }
        }
    }
}

class DailyRefresh : JobService() {
    private var cancelled = AtomicBoolean(false)
    override fun onStartJob(params: JobParameters): Boolean {
        val stop = AtomicBoolean(false)
        cancelled = stop
        Thread({
            val retry = try { com.niteowltv.player.LiveVisibility.active || refresh(Engine.get(this),stop) } catch (_: Exception) { true }
            if (!stop.get()) jobFinished(params,retry)
        },"Niteowl daily catalogs").start()
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        cancelled.set(true)
        return true
    }
    private fun refresh(e: Engine, stop: AtomicBoolean): Boolean {
        val today = Store.day()
        if (e.db.read("scheduler","finished")?.second == today) return false
        if (com.niteowltv.player.LiveVisibility.active || e.playing || stop.get()) return true
        if (e.db.read("scheduler","expired")?.second != today) {
            e.db.expire()
            e.db.write("scheduler","expired",today)
        }
        val recent = e.db.read("settings","lastService")?.second?.takeIf{it in e.codes}
        val services = (listOfNotNull("all",recent)+e.codes.keys).distinct()
        var retry = false
        for (service in services) {
            val types = if (service=="discovery-plus") listOf("series") else listOf("movie","series")
            for (type in types) {
                if (com.niteowltv.player.LiveVisibility.active || e.playing || stop.get() || Store.day()!=today) return true
                if (service=="all" && !e.enabled("cinema") || service in e.codes && !e.enabled("service")) continue
                val key = service+"|"+type
                val group = "refresh:"+today
                val attempts = e.db.read(group,key)?.second ?: "0"
                if (attempts=="ok" || (attempts.toIntOrNull() ?: 0)>=3) continue
                try {
                    e.feeds.ranks(service,type,"today",true)
                    check(e.usedStale.get()!=true)
                    e.db.write(group,key,"ok")
                } catch (_: Exception) {
                    if (com.niteowltv.player.LiveVisibility.active) return true
                    val count=(attempts.toIntOrNull() ?: 0)+1
                    e.db.write(group,key,count.toString())
                    retry = retry || count<3
                }
            }
        }
        if (!e.playing && !stop.get() && e.enabled("service")) {
            val bucket="refresh:"+today
            val previous=e.db.read(bucket,"official-netflix")?.second ?: "0"
            if(previous!="ok" && (previous.toIntOrNull() ?: 0)<3) {
                try {
                    e.usedStale.set(false)
                    e.feeds.netflix()
                    check(e.usedStale.get()!=true)
                    e.db.write(bucket,"official-netflix","ok")
                } catch(_:Exception) {
                    val count=(previous.toIntOrNull() ?: 0)+1
                    e.db.write(bucket,"official-netflix",count.toString())
                    retry=retry || count<3
                }
            }
        } else if(e.playing || stop.get()) return true
        if (com.niteowltv.player.LiveVisibility.active) return true
        if (!retry) {
            if(!e.playing&&!stop.get())runCatching{e.featured.refresh()}
            ReleaseReminders.refresh(e){stop.get() || com.niteowltv.player.LiveVisibility.active}
            for(profile in e.db.profiles.ids())e.db.asProfile(profile){EpisodeAlerts.deliver(e,today){stop.get() || com.niteowltv.player.LiveVisibility.active}}
            if(com.niteowltv.player.LiveVisibility.active || stop.get()||e.playing)return true
            e.db.write("scheduler","finished",today)
            e.db.purge("refresh:"+Store.day(System.currentTimeMillis()-9L*86400000L))
        }
        return retry
    }
}
