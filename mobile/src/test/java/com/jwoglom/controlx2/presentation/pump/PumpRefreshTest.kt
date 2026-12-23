package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PumpRefreshTest {
    @get:Rule
    val rule = createComposeRule()

    /** One question that this pump never answers, while it answers the others. */
    @Test
    fun aQuestionThatIsNeverAnsweredIsNotAskedEveryFewSecondsForEver() {
        Prefs(ApplicationProvider.getApplicationContext<Context>()).setServiceEnabled(true)
        val store = DataStore().apply { pumpConnected.value = true }
        val never = MutableLiveData<String?>()
        var asked = 0
        lateinit var refresh: PumpRefresh
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides store) {
                refresh = rememberPumpRefresh(listOf(never), { _, _ -> asked++ }) { listOf(HomeScreenMirrorRequest()) }
            }
        }
        repeat(600) { rule.mainClock.advanceTimeBy(1_000) }
        assertFalse("the line at the top still moves after ten minutes", refresh.refreshing)
        assertTrue("asked $asked times in ten minutes", asked <= 30)
    }

    /** The pump was out of reach when the page opened. When it is back, what is missing is asked for again, and again only a few times. */
    @Test
    fun whatIsMissingIsAskedForAgainWhenThePumpComesBack() {
        Prefs(ApplicationProvider.getApplicationContext<Context>()).setServiceEnabled(true)
        val store = DataStore().apply { pumpConnected.value = false }
        val never = MutableLiveData<String?>()
        var asked = 0
        lateinit var refresh: PumpRefresh
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides store) {
                refresh = rememberPumpRefresh(listOf(never), { _, _ -> asked++ }) { listOf(HomeScreenMirrorRequest()) }
            }
        }
        repeat(60) { rule.mainClock.advanceTimeBy(1_000) }
        assertEquals("nothing is asked while the pump is out of reach", 0, asked)
        assertFalse(refresh.refreshing)
        rule.runOnUiThread { store.pumpConnected.value = true }
        rule.waitForIdle()
        repeat(5) { rule.mainClock.advanceTimeBy(100) }
        assertTrue("the line moves while the pump is asked again", refresh.refreshing)
        repeat(60) { rule.mainClock.advanceTimeBy(1_000) }
        assertFalse(refresh.refreshing)
        assertTrue("asked $asked times in the minute after it came back", asked in 1..12)
    }
}
