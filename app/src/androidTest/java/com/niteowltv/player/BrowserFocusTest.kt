package com.niteowltv.player

import android.content.Intent
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BrowserFocusTest {
    @Test fun deepChannelCanReachHeaderAndReturn(){
        val inst=InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch<PlayerActivity>(Intent(inst.targetContext,PlayerActivity::class.java).putExtra("mode","settings")).use{scenario->
            scenario.onActivity{a->
                a.stopped=true
                a.lineup=Lineup((0..600).map{Station("Channel $it","News","$it","https://example.invalid/$it")},"",1)
                a.guide();a.position=580;a.channels.isFocusableInTouchMode=true
                a.channels.requestFocus();a.channels.setSelectionFromTop(580,0)
            }
            fun key(code:Int){inst.sendKeyDownUpSync(code);inst.waitForIdleSync()}
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            scenario.onActivity{assertTrue(it.groups.hasFocus())}
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            scenario.onActivity{assertEquals("Live TV",it.currentFocus?.contentDescription)}
            key(KeyEvent.KEYCODE_DPAD_DOWN);key(KeyEvent.KEYCODE_DPAD_RIGHT)
            scenario.onActivity{assertTrue(it.channels.hasFocus());assertEquals(580,it.position)}
        }
    }
}
