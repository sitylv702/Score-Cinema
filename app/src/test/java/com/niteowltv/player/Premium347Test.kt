package com.niteowltv.player

import android.graphics.*
import android.view.*
import android.widget.*
import androidx.media3.common.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="land")
class Premium347Test{
    private val one=Station("FOX HD","Sports","x","https://example.invalid/x")
    private val two=Station("Regional Sports","Sports","y","https://example.invalid/y")
    private fun group(lang:String?,name:String?,active:Boolean,role:Int=0):Tracks.Group{
        val format=Format.Builder().setSampleMimeType("audio/mp4a-latm").setLanguage(lang).setLabel(name).setRoleFlags(role).build()
        return Tracks.Group(TrackGroup(name.orEmpty(),format),false,intArrayOf(C.FORMAT_HANDLED),booleanArrayOf(active))
    }
    private fun screen(block:(PlayerActivity)->Unit){
        val c=Robolectric.buildActivity(PlayerActivity::class.java).setup()
        val a=c.get()
        try{
            c.windowFocusChanged(true)
            a.sources=listOf(Source("https://example.invalid/list",limit=1));a.lineup=Lineup(listOf(one,two),"",1)
            a.window.decorView.requestFocusFromTouch()
            a.guide();a.tune(one);a.expand(true)
            block(a)
        }finally{c.pause().stop().destroy()}
    }
    @Test fun originalAudioAndManualOverrideStayIndependentOfChannelTuning()=screen{a->
        val p=a.player!!
        val spanish=group("es","Spanish",true)
        val english=group("en","English",false)
        val both=Tracks(listOf(spanish,english))
        val key="audio-track-"+one.key
        a.manualTracks.restore(p,both)
        assertEquals(1f,p.volume,0f)
        assertTrue(p.trackSelectionParameters.overrides.isEmpty())
        a.pref.edit().putString(key,listOf(english.getTrackFormat(0).language,"English",0,null,0).joinToString("|")).apply()
        a.manualTracks.tune(p,one)
        a.manualTracks.restore(p,both)
        assertEquals("English",p.trackSelectionParameters.overrides.keys.single().getFormat(0).label)
        a.tune(two)
        assertSame(p,a.player)
        assertEquals(two,a.playing)
        assertTrue(p.trackSelectionParameters.overrides.isEmpty())
        a.manualTracks.restore(p,Tracks(listOf(spanish)))
        assertTrue(p.trackSelectionParameters.preferredAudioLanguages.isEmpty())
        assertEquals(1f,p.volume,0f)
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun renderAndOperateControls()=screen{a->
        val root=a.window.decorView
        fun layout(){
            root.measure(View.MeasureSpec.makeMeasureSpec(1672,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(940,View.MeasureSpec.EXACTLY))
            root.layout(0,0,1672,940)
        }
        layout();a.playbackMenu();layout()
        val panel=root.findViewWithTag<View>("playback-controls")
        val header=root.findViewWithTag<PlaybackHeader>("playback-header")
        val now=System.currentTimeMillis()
        val fixture=Match("NFL/347","NFL",now-1800000,Side("San Francisco","SF",score="7"),Side("Los Angeles","LA",score="3"),
            "in","Q1 5:07",emptyList(),verifiedAt=now,period=1,context=GameContext(situation="2nd and 8",displayClock="5:07"))
        val show=Show(now-1800000,now+5400000,"NFL Football","Sports")
        assertEquals(.25f,PlaybackInfo.progress(show,now)!!,0f)
        assertNull(PlaybackInfo.progress(show,show.end))
        assertNull(PlaybackInfo.scoreboard(fixture.copy(verifiedAt=now-90000),now))
        assertNull(PlaybackInfo.scoreboard(fixture.copy(state="post"),now))
        assertEquals(fixture,PlaybackInfo.scoreboard(fixture,now))
        header.bind(one,show,now,fixture,null,"");layout()
        val row=panel.findViewWithTag<ViewGroup>("playback-actions")
        fun press(i:Int){
            a.playbackMenu();layout()
            val button=row.getChildAt(i)
            assertTrue(button.requestFocus())
            assertTrue(button.performClick())
        }
        assertTrue(panel.width>0 && panel.height>0)
        val bitmap=Bitmap.createBitmap(panel.width,panel.height,Bitmap.Config.ARGB_8888)
        row.getChildAt(1).scrollTo(524288,0)
        panel.draw(Canvas(bitmap))
        val offset=IntArray(2)
        val origin=IntArray(2)
        panel.getLocationInWindow(origin)
        for(i in 1..7){
            val button=row.getChildAt(i)
            button.getLocationInWindow(offset)
            val left=offset[0]-origin[0]
            val top=offset[1]-origin[1]
            var white=0
            for(y in button.height/4 until button.height*3/4)for(x in button.width/4 until button.width*9/10){
                val pixel=bitmap.getPixel(left+x,top+y)
                if(Color.red(pixel)>210 && Color.green(pixel)>210 && Color.blue(pixel)>210)white++
            }
            assertTrue("Visible button label $i",white>5)
        }
        System.getProperty("niteowl.renderDir")?.let{dir->
            File(dir,"fixture-panel.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        }
        assertNotEquals(0,bitmap.getPixel(bitmap.width/2,bitmap.height/2))
        for(i in listOf(2,4,5,6,7)){
            press(i)
            if(i==6){
                assertTrue("Director opens Sports Center",a.centerVisible)
                a.dismissCenterForPlayback()
                assertFalse(a.centerVisible)
                continue
            }
            val dialog=ShadowAlertDialog.getLatestAlertDialog()
            assertTrue("Dialog for action $i",dialog?.isShowing==true)
            if(i==7)assertEquals("Audio tracks",dialog.listView.adapter.getItem(4))
            dialog.dismiss()
        }
        press(3);assertTrue(one.key in a.favorites())
        press(3);assertFalse(one.key in a.favorites())
    }
}
