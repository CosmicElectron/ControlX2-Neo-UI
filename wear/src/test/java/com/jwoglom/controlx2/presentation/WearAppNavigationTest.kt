package com.jwoglom.controlx2.presentation

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.NewIntentStep
import com.jwoglom.controlx2.afterNewIntent
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.navigateClearBackStack
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.control.SetModesResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SuspendPumpingResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The way through the app: what a tap leads to, what lies behind it, and what is sent. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class WearAppNavigationTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var nav: NavHostController
    private val sent = mutableListOf<Pair<SendType, List<Message>>>()
    private var checks = 0

    @Before
    fun fresh() {
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        dataStore = DataStore()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5)) // a watch that has just been switched on would be held to the 1.5 s between checks
    }

    private fun start(model: KnownDeviceModel = KnownDeviceModel.MOBI) {
        dataStore.pumpModel.value = model
        dataStore.pumpConnected.value = true
        dataStore.phoneAnswers.value = true
        dataStore.controlIQMode.value = UserMode.NONE
        dataStore.basalStatus.value = BasalStatus.ON
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides dataStore) {
                nav = rememberSwipeDismissableNavController()
                WearApp(
                    navController = nav,
                    sendPumpCommands = { type, messages -> sent += type to messages },
                    sendPhoneBolusRequest = { _, _, _, _, _ -> },
                    sendPhoneBolusCancel = {},
                    sendPhoneConnectionCheck = { checks++ },
                    sendPhoneCommand = {},
                    sendPhoneOpenActivity = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun go(route: String) { rule.runOnUiThread { nav.navigate(route) }; rule.waitForIdle() }
    private fun home() { rule.runOnUiThread { nav.navigateClearBackStack(Screen.Landing.route) }; rule.waitForIdle() }

    /** The routes on the stack, without the graph itself. */
    private fun stack() = nav.currentBackStack.value.mapNotNull { it.destination.route }
    private fun names(type: SendType) = sent.filter { it.first == type }.flatMap { it.second }.map { it.javaClass.simpleName }

    @Test
    fun startsOnOneWaitingScreenAndLeavesNothingBehindIt() {
        start()
        assertEquals("there used to be two", listOf("WaitingForPhone"), stack())
        assertTrue("asks for the link", checks > 0)
        home()
        assertEquals(listOf("Landing"), stack())
        go(Screen.SettingsHub.route)
        home()
        assertEquals("clearing works from anywhere, not only from the first screen", listOf("Landing"), stack())
    }

    @Test
    fun homeAsksForWhatItAskedForBeforeAndForAlerts() {
        start()
        home()
        val first = sent.first()
        assertEquals(SendType.STANDARD, first.first)
        assertEquals(
            listOf(
                "ControlIQIOBRequest", "InsulinStatusRequest", "HomeScreenMirrorRequest", "CurrentBasalStatusRequest",
                "CGMStatusRequest", "CurrentEGVGuiDataRequest", "GlobalMaxBolusSettingsRequest",
            ),
            first.second.map { it.javaClass.simpleName }.filter { n -> listOf("Battery", "ControlIQInfo", "LastBolus").none { it in n } }.take(7),
        )
        assertTrue(first.second.any { it.javaClass.simpleName == "AlertStatusRequest" })
        assertTrue("reading only", first.second.none { it.props().modifiesInsulinDelivery })
    }

    @Test
    fun aQuestionGoesBackToWhereItCameFrom() {
        start()
        home()
        go(Screen.SleepModeSet.route)
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertEquals("not a second home page on top of the question", listOf("Landing"), stack())
        assertTrue(names(SendType.BUST_CACHE).isEmpty())
    }

    @Test
    fun sleepWaitsForThePumpsYesAndThenLeaves() {
        start()
        home()
        go(Screen.SleepModeSet.route)
        rule.onNodeWithText("Turn on").performClick()
        rule.waitForIdle()
        assertEquals(listOf("SetModesRequest"), names(SendType.BUST_CACHE))
        rule.onRoot().performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals("the answer must not be missed, so a swipe does not leave now", "SleepModeSet", stack().last())
        // The pump's new mode may come before its yes. What was asked stays what it was.
        rule.runOnUiThread { dataStore.controlIQMode.value = UserMode.SLEEP }
        rule.runOnUiThread { PumpAnswers.deliver(SetModesResponse(byteArrayOf(0))) }
        rule.waitForIdle()
        rule.onNodeWithText("Sleep is on").assertExists()
        rule.mainClock.advanceTimeBy(5000)
        rule.waitForIdle()
        assertEquals(listOf("Landing"), stack())
        assertTrue("reads the mode back", names(SendType.BUST_CACHE).count { it == "HomeScreenMirrorRequest" } >= 1)
    }

    @Test
    fun aSwipeLeavesAQuestionThatIsNotAnswered() {
        start()
        home()
        go(Screen.SleepModeSet.route)
        rule.onRoot().performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(listOf("Landing"), stack())
    }

    @Test
    fun aNoStaysOnTheScreen() {
        start()
        home()
        go(Screen.SuspendPumpingSet.route)
        rule.onNodeWithText("Stop insulin").performClick()
        rule.waitForIdle()
        rule.runOnUiThread { PumpAnswers.deliver(SuspendPumpingResponse(1)) }
        rule.mainClock.advanceTimeBy(8000)
        rule.waitForIdle()
        rule.onNodeWithText("Not changed").assertExists()
        assertEquals("SuspendPumpingSet", stack().last())
    }

    @Test
    fun aTslimX2IsNotAskedForWhatItCannotDo() {
        start(KnownDeviceModel.TSLIM_X2)
        home()
        for (index in 1..7) {
            rule.onNode(hasScrollAction()).performScrollToIndex(index)
            rule.waitForIdle()
            for (name in listOf("Sleep", "Exercise", "Stop insulin", "Temp rate", "Profiles")) rule.onNodeWithText(name).assertDoesNotExist()
        }
        go(Screen.SuspendPumpingSet.route)
        rule.onNodeWithText("Not from here").assertExists()
        rule.onNodeWithText("Stop insulin").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theCrownScrollsTheHomePage() {
        start(KnownDeviceModel.TSLIM_X2)
        home()
        rule.onNodeWithText("Settings").assertDoesNotExist()
        rule.onNode(hasScrollAction()).performRotaryScrollInput { repeat(12) { rotateToScrollVertically(200f); advanceEventTime(50) } }
        rule.waitForIdle()
        rule.onNodeWithText("Settings").assertExists()
    }

    @Test
    fun openedAgainWhileRunning() {
        val bolus = Screen.Bolus.route
        assertEquals("a tap on the glucose only opens the app", NewIntentStep.STAY, afterNewIntent(null, Screen.SettingsHub.route))
        assertEquals("a half entered bolus is not thrown away", NewIntentStep.STAY, afterNewIntent(null, bolus))
        assertEquals(NewIntentStep.STAY, afterNewIntent(bolus, Screen.BolusSelectCarbsScreen.route))
        assertEquals(NewIntentStep.OPEN_BOLUS, afterNewIntent(bolus, Screen.Landing.route))
        assertEquals("also the second time", NewIntentStep.OPEN_BOLUS, afterNewIntent(bolus, Screen.Notifications.route))
        assertFalse(afterNewIntent(Screen.Landing.route, Screen.Landing.route) == NewIntentStep.OPEN_ROUTE)
    }
}
