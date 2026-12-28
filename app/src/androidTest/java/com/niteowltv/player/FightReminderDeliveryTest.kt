package com.niteowltv.player

import android.app.NotificationManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class FightReminderDeliveryTest {
    @Test fun rescheduledAdvanceReminderPostsOnce(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val vault=Vault(ctx);val original=vault.get()
        val server=MockWebServer();server.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:-1 tvg-id=\"arena\" group-title=\"Boxing\",Arena\nhttps://example.invalid/arena"))
        server.start()
        val source=Source(server.url("/playlist").toString(),guide=server.url("/epg").toString())
        val n=ctx.getSystemService(NotificationManager::class.java)
        var id:String?=null
        var schedule:ScheduledFightFixture?=null
        try{
            vault.put(listOf(source))
            val lineup=Feeds.openLineup(source);val now=System.currentTimeMillis()
            val show=Show(now+901500,now+7000000,"Boxing: Alpha vs Bravo","Boxing")
            val entries=mapOf(lineup.channels.first().key to listOf(show))
            GuideCache(ctx.cacheDir,sourceKey(source)+"|"+lineup.guide).write(GuideCache.Snapshot(now,entries))
            schedule=ScheduledFightFixture(ctx,show.title,show.start,false)
            val event=Fight(schedule.id,show.title,"UFC",show.start,"UPCOMING");id=event.id
            FightReminders.put(ctx,event.copy(start=show.start+3600000),15)
            val prefs=FightReminders.prefs(ctx)
            val token=JSONObject(prefs.getString(event.id,null)!!).getString("token")
            FightReminders.reconcile(ctx,listOf(event))
            assertNotEquals(token,JSONObject(prefs.getString(event.id,null)!!).getString("token"))
            val deadline=SystemClock.elapsedRealtime()+100000
            while(n.activeNotifications.none{it.tag==event.id} && SystemClock.elapsedRealtime()<deadline)Thread.sleep(500)
            val posted=n.activeNotifications.filter{it.tag==event.id};assertEquals(1,posted.size)
            assertEquals(event.title,posted.single().notification.extras.getString("android.title"))
            assertTrue(posted.single().notification.actions.any{it.title=="Dismiss"})
            assertFalse(posted.single().notification.actions.any{it.title=="Watch Now"})
            assertFalse(prefs.contains(event.id))
        }finally{schedule?.close();id?.let{FightReminders.remove(ctx,it)};vault.put(original);server.shutdown()}
    }
}
