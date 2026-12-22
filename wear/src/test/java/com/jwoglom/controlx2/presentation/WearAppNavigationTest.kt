package com.jwoglom.controlx2.presentation

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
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
import com.jwoglom.controlx2.presentation.pump.WatchBolus
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.PretendPhone
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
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
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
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
            first.second.map { it.javaClass.simpleName }.filter { n -> listOf("Battery", "ControlIQInfo", "LastBolus").none { it in n } }.drop(1).take(7),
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

    // --- The bolus ------------------------------------------------------------------------------------------------------------

    private val phone = PretendPhone()
    private fun phone(what: PretendPhone.() -> Unit) { rule.runOnUiThread { phone.what() }; rule.waitForIdle() }
    private fun swipeBack() { rule.onRoot().performTouchInput { swipeRight() }; rule.waitForIdle() }
    private fun tap(text: String) { rule.onNodeWithText(text).performClick(); rule.waitForIdle() }

    /** On the home page of a t:slim X2, with a pretend phone behind the watch. */
    private fun startForBolus() {
        WatchBolus.bridge = phone.bridge
        dataStore.glucoseUnitPreference.value = GlucoseUnit.MMOL
        start(KnownDeviceModel.TSLIM_X2)
        home()
        tap("Bolus")
        phone { wait(1) }
    }

    @Test
    fun aBolusFromTheHomePageAndBack() {
        startForBolus()
        assertEquals(listOf("Landing", "Bolus"), stack())
        phone { bridge.setCarbs("45") }
        tap("Deliver 4.50 u")
        rule.onNodeWithText("Asking the pump").assertExists()
        phone { moment() }
        rule.onNodeWithText("Deliver 4.50 units?").assertExists()

        swipeBack()
        assertEquals("from the question back to the form, not home", listOf("Landing", "Bolus"), stack())
        rule.onNodeWithText("Deliver 4.50 units?").assertDoesNotExist()
        phone { moment() } // the form asks the pump again first
        tap("Deliver 4.50 u")
        phone { moment() }
        rule.mainClock.advanceTimeBy(1000)
        tap("Deliver 4.50 u")
        phone { moment() }
        rule.onNodeWithText("Approve it on your phone").assertExists()

        swipeBack()
        assertEquals(listOf("Landing"), stack())
        tap("Waiting 4.50 u")
        rule.onNodeWithText("Approve it on your phone").assertExists()
        phone { approve(); wait(2) }
        rule.onNodeWithText("Delivering").assertExists()
        swipeBack()
        rule.onNodeWithText("Delivering 4.50 u").assertExists()
        phone { wait(100) }
        tap("Delivered 4.50 u")
        tap("Done")
        assertEquals(listOf("Landing"), stack())
        rule.onNodeWithText("Bolus").assertExists()
        assertEquals(listOf(4500L), phone.pump.given.map { it.totalVolume })
    }

    @Test
    fun aSecondTapInTheSamePlaceIsNoAnswer() {
        startForBolus()
        phone { bridge.setCarbs("45") }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Deliver 4.50 u").performClick()
        phone { moment() }
        rule.mainClock.advanceTimeBy(300)
        rule.onNodeWithText("Deliver 4.50 u").performClick()
        rule.mainClock.advanceTimeBy(50)
        assertTrue("the question still stands", phone.stage is BolusStage.Confirming)
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText("Deliver 4.50 u").performClick()
        rule.mainClock.advanceTimeBy(50)
        assertTrue(phone.stage is BolusStage.Sending)
    }

    @Test
    fun theWheelsBelongToTheVisitAndTheNextOneStartsEmpty() {
        startForBolus()
        phone { bridge.setCarbs("45") }
        rule.onNodeWithText("Carbs").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Landing", "Bolus", "BolusSelectCarbs"), stack())
        tap("Keep 45 g")
        assertEquals("back in the form with what was in it", listOf("Landing", "Bolus"), stack())
        rule.onNodeWithText("Deliver 4.50 u").assertExists()
        swipeBack()
        tap("Bolus")
        phone { wait(1) }
        assertTrue(phone.bridge.session.isOpen)
        assertTrue("WBL-D07", phone.bridge.session.input.isEmpty)
        rule.onNodeWithContentDescription("Enter carbs or a dose", substring = true).assertExists()
    }

    @Test
    fun aBolusThatIsFoundRunningTakesThePlaceOfTheWheel() {
        startForBolus()
        rule.onNodeWithText("Carbs").performClick()
        rule.waitForIdle()
        phone { pump.start(70, 3000); tell(CurrentBolusStatusResponse(1, 70, 100, 3000, 8, 0)); wait(1) }
        assertEquals(listOf("Landing", "Bolus"), stack())
        rule.onNodeWithText("Delivering").assertExists()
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
