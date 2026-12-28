package com.niteowltv.player

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.*
import android.view.inspector.WindowInspector
import android.widget.*
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog

/** Exercise the real card, tab, pickers, preference keys and Android Back dispatch. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-xxxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CommandRenderTest{
    private val app get()=RuntimeEnvironment.getApplication()
    private val phone get()=BuildConfig.FLAVOR=="mobile"
    private val width get()=if(phone)824 else 3840
    private val height get()=if(phone)1784 else 2160
    private val team=Side("New England Patriots","NE",teamId="17")
    private val other=Side("Buffalo Bills","BUF",teamId="2")
    private val director="sports-card-5"

    private fun render(v:View){
        repeat(2){
            v.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            v.layout(0,0,width,height)
            v.viewTreeObserver.dispatchOnPreDraw()
        }
    }
    private fun idle()=Shadows.shadowOf(Looper.getMainLooper()).idle()
    private fun await(name:String,test:()->Boolean){
        repeat(200){idle();if(test())return;Thread.sleep(10)}
        fail(name)
    }
    private fun View.child(tag:String)=requireNotNull(findViewWithTag<View>(tag)){tag}
    private fun View.all():Sequence<View> = sequence{
        yield(this@all)
        if(this@all is ViewGroup)for(i in 0 until childCount)yieldAll(getChildAt(i).all())
    }
    private fun click(v:View,key:String){
        val item=v.child(key)
        assertTrue(key,item.isShown)
        if(!phone)item.requestFocusFromTouch()
        assertTrue(key,item.performClick())
        render(v)
    }
    private fun back(a:PlayerActivity,v:View){
        for(kind in listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP))
            assertTrue(a.dispatchKeyEvent(KeyEvent(kind,KeyEvent.KEYCODE_BACK)))
        idle();render(v)
    }
    private fun setup(){
        if(phone)RuntimeEnvironment.setQualifiers("w412dp-h892dp-port-xhdpi")
        Signature.init(app)
        app.getSharedPreferences("player",0).edit().putString("director-league","NFL").commit()
        File(app.cacheDir,"league-v1-clubs-football_nfl.json").writeText(LeagueDirectory.encode(listOf(other,team)))
        File(app.cacheDir,"league-v1-table-football_nfl.json").writeText(LeagueDirectory.encode(listOf(team,other)))
    }
    private fun player()=Robolectric.buildActivity(PlayerActivity::class.java,
        Intent(app,PlayerActivity::class.java).putExtra("mode",SportsCenter.MODE)).create().visible()
    private fun enter(a:PlayerActivity):View{
        val v=a.window.decorView.child(SportsCenter.MODE)
        await("active profile"){a.director.follows.viewer=="local"}
        render(v);click(v,"Command Center")
        val hub=v.child("sports-network") as NetworkScreen
        if(!phone){
            val alerts=v.child("sports-card-3")
            assertTrue(alerts.requestFocusFromTouch())
            assertSame(v.child(director),alerts.focusSearch(View.FOCUS_RIGHT))
            assertSame(alerts,v.child(director).focusSearch(View.FOCUS_LEFT))
        }

        return v
    }
    @Test fun commandRender(){
        setup()
        val ctrl=player()
        try{
            val v=enter(ctrl.get())
            val bmp=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bmp)
            render(v);v.draw(canvas)
            val ids=listOf(R.drawable.command_teams,R.drawable.command_board,R.drawable.command_alerts,R.drawable.command_director)
            val views=v.all().filterIsInstance<BroadcastArt>().toList()
            assertTrue(views.size>=4)
            await("command images"){ ids.all{DashboardArt.frame(v,it)!=null} }
            repeat(3){render(v);v.draw(canvas);idle()}
            val cards=listOf(0,1,3,5).map{v.child("sports-card-$it")}
            assertTrue(cards.all{it.width>0 && it.height>0 && it.isShown})
            for(c in cards){
                val art=c.all().filterIsInstance<BroadcastArt>().single()
                assertTrue(art.width>0 && art.height>0)
                for(label in c.all().filterIsInstance<TextView>()){
                    val layout=label.layout
                    assertTrue("Truncated text "+label.text,layout!=null && layout.lineCount>0 && (0 until layout.lineCount).all{layout.getEllipsisCount(it)==0})
                }
                println("command "+c.tag+" "+art.width+"x"+art.height)
            }
            File(System.getenv("D")+"/render/Command-"+BuildConfig.FLAVOR+".png").outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
            bmp.recycle()
        }finally{ctrl.destroy()}
    }
}
