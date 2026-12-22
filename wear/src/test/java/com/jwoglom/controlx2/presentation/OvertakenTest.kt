package com.jwoglom.controlx2.presentation

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavHostController
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.navigateClearBackStack
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.control.SetModesResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.math.BigInteger
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Questions and claims that time has passed by: the pump has changed meanwhile, or the app was out of sight. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class OvertakenTest {
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private val sent = mutableListOf<Pair<SendType, List<Message>>>()

    /** A Tandem Mobi on the home page, the pump that takes changes from an app. */
    @Before
    fun start() {
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        dataStore = DataStore()
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        dataStore.pumpModel.value = KnownDeviceModel.MOBI
        dataStore.pumpConnected.value = true
        dataStore.phoneAnswers.value = true
        dataStore.controlIQMode.value = UserMode.NONE
        dataStore.basalStatus.value = BasalStatus.ON
        dataStore.cgmSessionState.value = "Active"
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides dataStore) {
                nav = rememberSwipeDismissableNavController()
                WearApp(
                    navController = nav,
                    sendPumpCommands = { type, messages -> sent += type to messages },
                    sendPhoneConnectionCheck = {},
                    sendPhoneCommand = {},
                    sendPhoneOpenActivity = {},
                )
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread { nav.navigateClearBackStack(Screen.Landing.route) }
        rule.waitForIdle()
    }

    private fun go(screen: Screen) { rule.runOnUiThread { nav.navigate(screen.route) }; rule.waitForIdle() }
    private fun now(change: () -> Unit) { rule.runOnUiThread(change); rule.waitForIdle() }
    private fun tap(text: String) { rule.onNodeWithText(text).performClick(); rule.waitForIdle() }
    private fun scrollTo(text: String) { rule.onNode(hasScrollAction()).performScrollToNode(hasText(text)); rule.waitForIdle() }
    private fun isThere(text: String) { rule.onNodeWithText(text).assertExists() }
    private fun isGone(text: String) { rule.onNodeWithText(text).assertDoesNotExist() }
    private fun leave() { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED) }
    private fun comeBack() { rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED); rule.waitForIdle() }
    private fun stack() = nav.currentBackStack.value.mapNotNull { it.destination.route }
    private fun asked() = sent.filter { it.first == SendType.BUST_CACHE }.flatMap { it.second }.map { it.javaClass.simpleName }

    // --- Questions ----------------------------------------------------------------------------------------------------------------

    @Test
    fun aQuestionNeverTurnsIntoItsOpposite() {
        go(Screen.SuspendPumpingSet)
        now { dataStore.basalStatus.value = BasalStatus.CONTROLIQ_INCREASED }
        isThere("Stop insulin")
        // Somebody stops it on the pump. The button used to say "Start insulin" from then on, in the same place.
        now { dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED }
        isThere("Out of date")
        isGone("Start insulin")
        isGone("Stop insulin")
        tap("Close")
        assertEquals(listOf("Landing"), stack())
        assertTrue(asked().none { it.endsWith("PumpingRequest") })
    }

    @Test
    fun aQuestionDoesNotWaitWhileTheAppIsAway() {
        go(Screen.SleepModeSet)
        isThere("Turn on")
        leave()
        comeBack()
        assertEquals("closed once, and not the page behind it as well", listOf("Landing"), stack())
        isGone("Turn on")
    }

    @Test
    fun aRefusalIsStillThereAfterwardsAndCannotBeSentAgain() {
        go(Screen.SleepModeSet)
        tap("Turn on")
        leave()
        comeBack()
        now { PumpAnswers.deliver(SetModesResponse(byteArrayOf(1))) }
        isThere("The pump did not accept this. Look at the pump's screen to see why.")
        isGone("Try again")
    }

    @Test
    fun afterSilenceItIsNotSentTwiceWhenThePumpHasDoneIt() {
        go(Screen.SleepModeSet)
        tap("Turn on")
        rule.mainClock.advanceTimeBy(13_000)
        rule.waitForIdle()
        isThere("Try again")
        now { dataStore.controlIQMode.value = UserMode.SLEEP }
        isThere("No answer")
        isGone("Try again")
    }

    private fun shows(at: Instant) = LocalDateTime.ofInstant(at, ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun thePumpSaysTempRate(active: Boolean, minutesAgo: Long = 10) = now {
        dataStore.basalStatusResponse.value = CurrentBasalStatusResponse(850, 850, 0)
        dataStore.takeTempRate(TempRateResponse(active, 150, shows(Instant.now().minusSeconds(minutesAgo * 60)), 3600))
    }

    @Test
    fun aTempRateQuestionIsLockedWhenAnotherOneRuns() {
        go(Screen.TempBasalSet)
        thePumpSaysTempRate(false)
        tap("Continue")
        isThere("Set temp rate?")
        thePumpSaysTempRate(true)
        isThere("Out of date")
        isGone("Set temp rate")
    }

    @Test
    fun aTempRateIsOnlyOfferedAfterThePumpHasAnsweredAgain() {
        go(Screen.TempBasalSet)
        thePumpSaysTempRate(false)
        isThere("Continue")
        leave()
        comeBack()
        isGone("Continue")
        thePumpSaysTempRate(true)
        scrollTo("Stop temp rate")
        tap("Stop temp rate")
        isThere("Stop the temp rate?")
        thePumpSaysTempRate(true, minutesAgo = 1)
        isThere("Out of date")
    }

    @Test
    fun stoppingASensorIsLockedWhenThePumpHasStoppedIt() {
        go(Screen.CGMTransmitter)
        scrollTo("Stop the sensor")
        tap("Stop the sensor")
        isThere("Stop sensor")
        now { dataStore.cgmSessionState.value = "Stopped" }
        isThere("Out of date")
        isGone("Stop sensor")
    }

    // --- Claims -------------------------------------------------------------------------------------------------------------------

    private fun calm(alerts: Long = 0): NotificationBundle = PumpAlerts()
        .add(AlertStatusResponse(BigInteger.valueOf(alerts))).add(AlarmStatusResponse(BigInteger.ZERO)).add(CGMAlertStatusResponse(0))
        .add(ReminderStatusResponse(BigInteger.ZERO)).add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO)).add(HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)))

    @Test
    fun noAlertsIsForThisVisitOnly() {
        go(Screen.Notifications)
        now { dataStore.notificationBundle.value = calm() }
        isThere("No alerts")
        leave()
        Thread.sleep(5)
        comeBack()
        isGone("No alerts")
        now { dataStore.notificationBundle.value = calm() }
        isThere("No alerts")

        now { dataStore.pumpConnected.value = false }
        isThere("No alerts when last read")
        Thread.sleep(5)
        sent.clear()
        now { dataStore.pumpConnected.value = true }
        isGone("No alerts")
        assertTrue("the pump is asked, and not the phone's memory", "AlarmStatusRequest" in asked())
    }

    @Test
    fun clearingIsLockedWhenTheAlertIsGone() {
        go(Screen.Notifications)
        now { dataStore.notificationBundle.value = calm(alerts = 1) }
        rule.onNodeWithText("Tap to clear", substring = true).performClick()
        rule.waitForIdle()
        isThere("Clear on pump")
        now { dataStore.notificationBundle.value = calm() }
        isGone("Clear on pump")
        isThere("Out of date")
    }

    @Test
    fun aTempRateFromAnEarlierVisitIsNotShownAsRunning() {
        thePumpSaysTempRate(true)
        now { dataStore.basalRate.value = "0.85u" }
        go(Screen.BasalDetail)
        isGone("Temp rate")
        thePumpSaysTempRate(true)
        isThere("Temp rate")
    }
}
