package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.Notifications
import com.jwoglom.controlx2.presentation.screens.sections.notificationsCommands
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.alerts.SLOW_AFTER_SECONDS
import com.jwoglom.controlx2.shared.alerts.requiredAnswers
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigInteger
import java.time.Instant

/** "No alerts" is the most dangerous sentence of the app. It is said only when the pump has just said so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class AlertsPageTest {
    @get:Rule val rule = createComposeRule()
    private val sent = mutableListOf<Pair<SendType, List<Message>>>()

    @Before fun setUp() {
        setUpPreviewState(dataStore)
        Prefs(ApplicationProvider.getApplicationContext<Context>()).setServiceEnabled(true)
    }

    @After fun cleanUp() {
        PumpState.setPumpAPIVersion(null)
        setUpPreviewState(dataStore)
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun open() {
        rule.setContent { CxPreview { Notifications(PaddingValues(), sendMessage = { _, _ -> }, sendPumpCommands = { t, m -> sent += t to m }) } }
        rule.waitForIdle()
    }

    private fun answers(at: Instant = Instant.now()) = PumpAlerts()
        .with(AlertStatusResponse(BigInteger.ZERO), now = at).with(AlarmStatusResponse(BigInteger.ZERO), now = at)
        .with(CGMAlertStatusResponse(0), now = at).with(ReminderStatusResponse(BigInteger.ZERO), now = at)
        .with(MalfunctionBitmaskStatusResponse(BigInteger.ZERO), now = at).with(HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)), now = at)

    private fun hear(bundle: PumpAlerts) { rule.runOnUiThread { dataStore.notificationBundle.value = bundle }; rule.waitForIdle() }
    private fun link(on: Boolean) { rule.runOnUiThread { dataStore.pumpConnected.value = on }; rule.waitForIdle() }

    @Test fun answersFromBeforeTheVisitAreNotEnough() {
        dataStore.notificationBundle.value = answers(Instant.now().minusSeconds(40))
        open()
        assertFalse(shows("No alerts"))
        assertTrue(shows("Asking the pump"))
        hear(answers())
        assertTrue(shows("No alerts"))
    }

    @Test fun offlineSaysNoAlertsOnlyWhenEverythingHadAnswered() {
        dataStore.pumpConnected.value = false
        // Only "alerts" ever answered.
        dataStore.notificationBundle.value = PumpAlerts().with(AlertStatusResponse(BigInteger.ZERO))
        open()
        assertFalse("although alarms were never read", shows("No alerts"))
        assertTrue(shows("The pump never answered about: alarms, glucose and sensor alerts, reminders and malfunctions"))
        hear(answers())
        assertTrue(shows("No alerts when last read"))
    }

    /** Half the answers and no alert among them: that is no list, and nothing that looks like "no alerts" either. */
    @Test fun aHalfAnsweredPageSaysThatItDoesNotKnow() {
        open()
        rule.mainClock.advanceTimeBy(1000 * SLOW_AFTER_SECONDS + 2000)
        hear(PumpAlerts().with(AlertStatusResponse(BigInteger.ZERO)))
        assertTrue(shows("this page cannot say yet whether there are alerts"))
        assertTrue(shows("Not known yet"))
        assertFalse(shows("What is listed"))
        hear(PumpAlerts().with(AlertStatusResponse(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT.withBit())))
        assertTrue(shows("What is listed may be incomplete"))
        assertFalse(shows("Not known yet"))
    }

    @Test fun aNewLinkBeginsANewVisit() {
        open()
        hear(answers())
        assertTrue(shows("No alerts"))
        link(false)
        assertTrue(shows("No alerts when last read"))
        sent.clear()
        link(true)
        assertFalse("answers from before the link was lost", shows("No alerts"))
        assertTrue("asks past the app's memory", sent.any { it.first == SendType.BUST_CACHE && it.second.size == notificationsCommands().size })
        hear(answers())
        assertTrue(shows("No alerts"))
    }

    /** The list is longer than the window, and holds on to its first row by name. */
    @Test @Config(qualifiers = "w412dp-h640dp-420dpi")
    fun whatIsWrongIsSaidInSight() {
        open()
        val several = AlertStatusResponse.AlertResponseType.entries.take(8).fold(BigInteger.ZERO) { bits, one -> bits.or(one.withBit()) }
        hear(answers().with(AlertStatusResponse(several)))
        assertFalse(shows("out of reach"))
        link(false)
        rule.onNodeWithText("The pump is out of reach").assertIsDisplayed()
    }

    /** With some number of alerts the list fits, and with the words above them it does not. */
    @Test @Config(qualifiers = "w412dp-h640dp-420dpi")
    fun whatIsWrongIsWhollyInSight() {
        open()
        fun longer() = rule.onNode(hasScrollToIndexAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue() > 0
        var grewTooLong = 0
        for (n in 1..8) {
            link(true)
            hear(answers().with(AlertStatusResponse(AlertStatusResponse.AlertResponseType.entries.take(n).fold(BigInteger.ZERO) { bits, one -> bits.or(one.withBit()) })))
            val before = longer()
            link(false)
            if (!before && longer()) grewTooLong++
            val title = rule.onNodeWithText("The pump is out of reach")
            title.assertIsDisplayed()
            assertEquals("$n alerts", title.getUnclippedBoundsInRoot(), title.getBoundsInRoot())
        }
        assertTrue(grewTooLong > 0)
    }

    /** What the page waits for is what it asks for. */
    @Test fun everythingAskedForIsWaitedFor() {
        for (api in listOf(KnownApiVersion.API_V2_1, KnownApiVersion.API_V2_5, KnownApiVersion.API_V3_4, KnownApiVersion.MOBI_API_V3_5)) {
            PumpState.setPumpAPIVersion(api.get())
            val asked = notificationsCommands().filter { it !is HomeScreenMirrorRequest }.map { it.responseClass }.toSet()
            assertEquals("$api", asked, requiredAnswers(api.get()).toSet())
        }
    }
}
