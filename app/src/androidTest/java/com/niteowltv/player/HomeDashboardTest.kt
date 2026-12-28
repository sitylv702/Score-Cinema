package com.niteowltv.player
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeDashboardTest {
    @Test fun fiveCardsAndLastSelectionSurviveRecreation() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun dashboard(a:MainActivity)=a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as EliteHome
            scenario.onActivity { a ->
                val home=dashboard(a)
                val cards=listOf("live","sports","multi","demand","universe").map{
                    requireNotNull(home.findViewWithTag<View>("card-"+it))
                }
                assertEquals(5,cards.toSet().size)
                cards.forEach{assertTrue(it.isFocusable && it.isClickable && it.requestFocus())}
                home.buttons.getValue(HomeItem.MULTI).requestFocus()
            }
            scenario.recreate()
            scenario.onActivity { a ->assertTrue(dashboard(a).buttons.getValue(HomeItem.MULTI).hasFocus())}
        }
    }
}
