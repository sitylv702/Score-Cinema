package com.niteowltv.player

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class M08UpgradeTest {
    @Test fun migrateOnlyDisplayKeys(){
        val context=RuntimeEnvironment.getApplication()
        val prefs=context.getSharedPreferences("interface-style",0)
        val player=context.getSharedPreferences("player",0)
        val field=Signature.javaClass.getDeclaredField("loaded").apply{isAccessible=true}
        for(style in 0..2){
            prefs.edit().clear().putBoolean("signature",style>0).putBoolean("elite",style==2)
                .putBoolean("pending",true).putBoolean("elite-reduced",style==2).putString("unrelated","keep").commit()
            player.edit().putString("recent","7,15").putStringSet("favorites",setOf("12","49")).commit()
            val original=player.all.toMap()
            repeat(2){
                field.setBoolean(Signature,false)
                Signature.init(context)
                assertEquals(style==2,Signature.reduced)
                assertEquals("keep",prefs.getString("unrelated",null))
                assertTrue(listOf("signature","elite","pending").none(prefs::contains))
                assertEquals(original,player.all)
            }
        }
    }
    @Test fun currentAiringExpiresAtFirstBoundaryAndRespectsSnapshot(){
        val whenLive=1781726400000L
        val a=Station("Live Sports","PPV Sports","1","https://fixture.invalid/a")
        val b=a.copy(id="2",url="https://fixture.invalid/b")
        val rows=listOf(a,b)
        val old=Show(whenLive-5000,whenLive+10,"Boston Celtics vs New York Knicks","Sports")
        val next=old.copy(start=old.end,end=old.end+45000,title="Vegas Golden Knights vs New York Rangers")
        val guide=mapOf(a.key to listOf(old,next))
        fun select(t:Long)=GameBroadcasts.candidates(rows,guide,t,true).single().show
        assertEquals(old,select(whenLive))
        assertEquals(old,select(whenLive+9))
        assertEquals(next,select(whenLive+10))
        assertEquals(old,select(whenLive))
        assertTrue(GameBroadcasts.candidates(rows,mapOf(a.key to listOf(next)),whenLive,true).isEmpty())
        GameBroadcasts.trim()
    }
}
