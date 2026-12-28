package com.niteowltv.ondemand

import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.niteowltv.player.Signature
import java.lang.reflect.Proxy
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A/B the real buffering callback with an idle transport, without opening a provider.
 * Run in a separate JVM for each release. Both versions receive a hidden view,
 * a closed menu, and the same STATE_BUFFERING signal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
class BufferComparisonTest {
    @Test fun compareHiddenControls(){
        val baseline=java.lang.Boolean.getBoolean("baseline")
        val app=RuntimeEnvironment.getApplication()
        Signature.init(app)
        val activity=Robolectric.buildActivity(CinemaPlayer::class.java).get()
        val type=activity.javaClass
        fun set(name:String,v:Any){type.getDeclaredField(name).apply{isAccessible=true}.set(activity,v)}
        val controls:LinearLayout=if(baseline) LinearLayout(app) else CinemaPro(app,true,true){}
        controls.visibility=View.GONE
        set("overlay",controls)
        set("menu",LinearLayout(app).apply{visibility=View.GONE})
        set("play",TextView(app))
        set("nexusStatus",TextView(app))
        set("timeline",SeekBar(app))
        val exo=ExoPlayer::class.java
        set("player",Proxy.newProxyInstance(exo.classLoader,arrayOf(exo)){_,m,_->
            when(m.returnType){java.lang.Boolean.TYPE->false;Integer.TYPE->0;java.lang.Long.TYPE->0L;else->null}
        })
        val listener=(1..40).asSequence().mapNotNull{
            runCatching{Class.forName(type.name+"\$onCreate\$"+it)}.getOrNull()
        }.first{Player.Listener::class.java.isAssignableFrom(it)}
            .getDeclaredConstructor(type).apply{isAccessible=true}.newInstance(activity) as Player.Listener
        check(controls.visibility==View.GONE)
        listener.onPlaybackStateChanged(Player.STATE_BUFFERING)
        println("BUFFER baseline=$baseline hidden -> "+(if(controls.visibility==View.VISIBLE)"visible" else "hidden"))
        check(controls.visibility==if(baseline)View.VISIBLE else View.GONE)
    }
}
