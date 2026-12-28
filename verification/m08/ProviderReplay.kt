package com.niteowltv.player
import android.content.Intent
import android.view.View
import android.view.KeyEvent
import java.io.File
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import androidx.media3.ui.PlayerView
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-xhdpi")
class ProviderReplay {
 @Test fun publicFeeds(){
   val dir=File(System.getenv("D"),"feeds")
   for((sport,n) in listOf("NFL" to 12,"NHL" to 9,"NBA" to 10)){
    val rows=Scoreboards.parse(sport,File(dir,sport.lowercase()).readText())
    println("scoreboard $sport count="+rows.size+" completed="+rows.count{it.state=="post"})
    assertEquals(n,rows.size)
    assertTrue(rows.all{it.first.name.isNotBlank() && it.second.name.isNotBlank() && it.start>0L})
    val participants=rows.flatMap{listOf(it.first,it.second)}
    val directory=ExplorerDirectory.teams(participants,null)
    println("resolved $sport team ids="+directory.size)
    assertTrue(directory.isNotEmpty())
   }
   val source=EliteGalleryFeed.sources(listOf("NFL"),null).first{it.name=="NFL"}
   val clips=EliteGalleryFeed.parse(File(dir,"highlights").readText(),source,System.currentTimeMillis())
   println("NFL parsed clips="+clips.size+" with images="+clips.count{it.image.startsWith("https://")})
   assertTrue(clips.isNotEmpty())
   val det=TeamHighlights("NFL","Detroit Lions","DET")
   val matches=clips.filter(det::matches)
   println("Lions clips="+matches.size+" recap="+matches.count{EliteGalleryFeed.category(it)==1})
   assertTrue(matches.any{it.title.contains("Vikings")})
   assertTrue(clips.all{it.title.isNotBlank() && it.watchUrl.startsWith("https://www.youtube.com/watch?v=")})
 }
 @Test fun remoteAndLargeList(){
   val app=RuntimeEnvironment.getApplication()
   val ctrl=Robolectric.buildActivity(PlayerActivity::class.java,Intent(app,PlayerActivity::class.java).putExtra("mode","settings")).create().visible()
   try{
    val a=ctrl.get();ctrl.windowFocusChanged(true)
    val player=PlayerView(a).apply{isFocusable=true;isFocusableInTouchMode=true;useController=false}
    val panel=EliteLiveBoard(a,player,listOf("Home" to "home","Live TV" to "live","Sports" to "sports"),{},{},{},{})
    a.setContentView(panel)
    a.selectedGroup="All channels";a.groupNames=listOf(a.selectedGroup,"News")
    a.filtered=List(6800){Station("Station $it","News","id$it","https://fixture.invalid/$it")}
    var selected:Station?=null
    panel.bindLists({6800},{false},{},{selected=it},{})
    fun layout(){
     panel.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY))
     panel.layout(0,0,1920,1080)
    }
    fun key(code:Int){assertTrue(panel.key(code){error("unexpected category change")});layout()}
    layout();panel.categories.requestFocus();panel.categories.setSelection(0);layout()
    key(KeyEvent.KEYCODE_DPAD_RIGHT);assertTrue(panel.channels.hasFocus())
    key(KeyEvent.KEYCODE_DPAD_UP);assertTrue(player.hasFocus())
    key(KeyEvent.KEYCODE_DPAD_DOWN);assertTrue(panel.channels.hasFocus())
    key(KeyEvent.KEYCODE_DPAD_LEFT);assertTrue(panel.categories.hasFocus())
    assertNull(selected)
    key(KeyEvent.KEYCODE_DPAD_RIGHT)
    assertEquals(6800,panel.channels.count);assertTrue(panel.channels.childCount in 1..30)
    panel.channels.performItemClick(panel.channels.getChildAt(0),0,0L)
    assertEquals(a.filtered[0],selected)
    println("large directory visibleViews="+panel.channels.childCount+" total="+panel.channels.count)
   }finally{ctrl.destroy()}
 }
}
