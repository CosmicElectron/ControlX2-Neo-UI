package com.jwoglom.controlx2.presentation.ui.more

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.navigateClearBackStack
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.WearApp
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.pump.WatchBolus
import com.jwoglom.controlx2.test.PretendPhone
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The restart of the phone app takes the link to the pump away for a moment, and with it the way to stop a bolus. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class RestartPhoneAppTest {
    @get:Rule(order = 0) val changes = StateChangesArrive()
    @get:Rule(order = 1) val rule = createComposeRule()
    private lateinit var nav: NavHostController
    private val toPhone = mutableListOf<String>()
    private val phone = PretendPhone()

    @Before
    fun openTheList() {
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        dataStore = DataStore()
        WatchBolus.bridge = phone.bridge
        dataStore.pumpModel.value = KnownDeviceModel.TSLIM_X2
        dataStore.pumpConnected.value = true
        dataStore.phoneAnswers.value = true
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides dataStore) {
                nav = rememberSwipeDismissableNavController()
                WearApp(navController = nav, sendPumpCommands = { _, _ -> }, sendPhoneConnectionCheck = {}, sendPhoneCommand = { toPhone += it }, sendPhoneOpenActivity = {})
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread {
            nav.navigateClearBackStack(Screen.Landing.route)
            nav.navigate(Screen.SettingsHub.route)
        }
        rule.waitForIdle()
    }

    private fun tapTheRow() {
        for (i in 1..12) {
            if (runCatching { rule.onNodeWithText("Restart phone app").assertExists() }.isSuccess) break
            rule.onNode(hasScrollAction()).performScrollToIndex(i)
            rule.waitForIdle()
        }
        rule.onNodeWithText("Restart phone app").performClick()
        rule.waitForIdle()
    }

    @Test
    fun itAsksFirst() {
        tapTheRow()
        assertEquals("sent at once, without a question", emptyList<String>(), toPhone)
        rule.onNodeWithText("Restart").performClick()
        rule.waitForIdle()
        assertEquals(listOf("force-reload"), toPhone)
    }

    @Test
    fun aRunningBolusIsNotCutOffFromItsStop() {
        rule.runOnUiThread { phone.running() }
        rule.waitForIdle()
        assertTrue(phone.stage.isUnderWay)
        tapTheRow()
        rule.onNodeWithText("Not during a bolus").assertExists()
        rule.onNodeWithText("Restart").assertDoesNotExist()
        rule.onNodeWithText("Close").performClick()
        rule.waitForIdle()
        assertEquals(emptyList<String>(), toPhone)
    }
}
