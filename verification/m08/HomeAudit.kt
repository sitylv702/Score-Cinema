package com.niteowltv.player
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-xhdpi")
class HomeAudit {
    @Test fun replay(){
        val app=RuntimeEnvironment.getApplication()
        for(mode in 2..2){
            app.getSharedPreferences("interface-style",0).edit().putBoolean("signature",true).putBoolean("elite",true).commit();Signature.init(app)
            val create=mutableListOf<Long>()
            val focus=mutableListOf<Long>()
            val refresh=mutableListOf<Long>()
            repeat(10){pass->
                val t=System.nanoTime()
                val owner=Robolectric.buildActivity(MainActivity::class.java).create()
                val a=owner.get()
                val panel=MainActivity::class.java.getDeclaredField("dashboard").apply{isAccessible=true}.get(a) as HomePanel
                val v=panel.panel
                v.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
                v.layout(0,0,1920,1080)
                create+=(System.nanoTime()-t)/1000
                check(panel is EliteHome)
                owner.start().resume().visible()
                val date=ScheduleDates.today()
                val buttons=panel.buttons.values.toList()
                repeat(12){i->
                    val b=buttons[i%buttons.size]
                    val start=System.nanoTime();val ok=b.requestFocus();val elapsed=(System.nanoTime()-start)/1000
                    if(ok && b.hasFocus())focus.add(elapsed)
                    val startDate=System.nanoTime();panel.setEventDate(date,date);refresh+=((System.nanoTime()-startDate)/1000)
                }
                owner.pause().stop().destroy()
            }
            check(focus.size>=60)
            val style="Home"
            println("HOME $style createLayout_us="+create.joinToString(","))
            println("HOME $style focus_us="+focus.joinToString(","))
            println("HOME $style repeatDate_us="+refresh.joinToString(","))
        }
    }
}
