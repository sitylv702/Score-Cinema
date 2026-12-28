package com.niteowltv.player

import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImmersiveMultiTest {
    private fun find(v:View,label:String):View?{
        if(v.contentDescription==label)return v
        if(v is ViewGroup)for(i in 0 until v.childCount)find(v.getChildAt(i),label)?.let{return it}
        return null
    }
    @Test fun bottomRowRevealsAllLayoutsBackAndTimeout(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val intent=Intent(inst.targetContext,PlayerActivity::class.java).putExtra("mode","settings")
        ActivityScenario.launch<PlayerActivity>(intent).use{scenario->
            scenario.onActivity{it.multi()}
            for(size in MultiLayout.sizes){
                scenario.onActivity{a->val last=a.tileViews.last();last.isFocusableInTouchMode=true;last.requestFocus()}
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);inst.waitForIdleSync()
                scenario.onActivity{a->
                    val board=a.tileViews.first().parent as MultiBoard
                    assertTrue(board.controlsVisible)
                    val before=a.tileViews.first().width
                    assertTrue(before>0)
                    find(board,"$size screens")!!.performClick()
                    assertEquals(size,a.tileViews.size);assertFalse(board.controlsVisible)
                    assertTrue(a.tileViews.all{it.foreground!=null})
                }
            }
            scenario.onActivity{a->val board=a.tileViews.first().parent as MultiBoard
                a.tileViews.last().performLongClick();assertTrue(board.controlsVisible);a.onBackPressed()
                assertFalse(board.controlsVisible);a.tileViews.last().performLongClick()}
            SystemClock.sleep(5500)
            scenario.onActivity{a->assertFalse((a.tileViews.first().parent as MultiBoard).controlsVisible)}
        }
    }
}
