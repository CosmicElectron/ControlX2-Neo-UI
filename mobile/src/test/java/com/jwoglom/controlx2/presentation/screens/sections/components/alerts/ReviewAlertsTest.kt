package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.Notifications
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.tslimGuide
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigInteger
import java.time.Duration
import java.time.Instant

/** Review: each test says what should hold. One that fails is a finding (ids ALM-R..). Meanings: Tandem t:slim X2 user guide, 7.4 mmol/L. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class ReviewAlertsTest {
    @get:Rule val rule = createComposeRule()

    @After fun cleanUp() { setUpPreviewState(dataStore) }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    // Guide 11.2: the Auto-Off Alarm "notifies you that your pump has stopped delivering insulin".
    @Test fun autoOffAlarmSaysInsulinHasStopped() {
        val t = alarmText(AlarmResponseType.AUTO_OFF_ALARM)
        assertFalse("says: ${t.title}. ${t.line}", "will stop" in (t.title + " " + t.line).lowercase())
    }

    // Guide ch. 13 and 14: "all deliveries have stopped" for each of these.
    @Test fun alarmsThatStopInsulinSaySo() {
        val texts = listOf(
            AlarmResponseType.BATTERY_SHUTDOWN_ALARM, AlarmResponseType.STUCK_BUTTON_ALARM, AlarmResponseType.PUMP_RESET_ALARM,
            AlarmResponseType.ALTITUDE_ALARM, AlarmResponseType.TEMPERATURE_ALARM, AlarmResponseType.CARTRIDGE_ALARM,
            AlarmResponseType.CARTRIDGE_REMOVED_ALARM, AlarmResponseType.OCCLUSION_ALARM,
        ).associate { it.name to alarmText(it) } + ("MALFUNCTION" to malfunctionText())
        val silent = texts.filterValues { "stopped" !in (it.title + " " + it.line).lowercase() }.map { "${it.key}: ${it.value.title}. ${it.value.line}" }
        assertTrue("do not say insulin has stopped:\n" + silent.joinToString("\n"), silent.isEmpty())
    }

    // Guide 13.7: Occlusion Alarm 2: "Change the cartridge, tubing, and infusion site".
    @Test fun secondOcclusionHasItsOwnAdvice() =
        assertTrue(alarmText(AlarmResponseType.OCCLUSION_ALARM2).line, "change" in alarmText(AlarmResponseType.OCCLUSION_ALARM2).line.lowercase())

    // Guide 12.2: alert 2 is under 5 %, 30 minutes to go, "charge your pump immediately".
    @Test fun secondBatteryAlertIsMoreUrgentThanTheFirst() =
        assertFalse(alertText(AlertResponseType.LOW_POWER_ALERT2).line, alertText(AlertResponseType.LOW_POWER_ALERT2) == alertText(AlertResponseType.LOW_POWER_ALERT))

    // Guide 12.15: "Check your Personal Profiles and pump settings to verify that they are accurate."
    @Test fun dataErrorSaysToCheckTheProfiles() =
        assertTrue(alertText(AlertResponseType.DATA_ERROR_ALERT).line, "profile" in alertText(AlertResponseType.DATA_ERROR_ALERT).line.lowercase())

    // Guide 12.10, 12.11: about a temp rate or a request against the user's own limit / lowest profile rate.
    @Test fun minAndMaxBasalAreAboutATempRate() {
        val wrong = listOf(AlertResponseType.MIN_BASAL_ALERT2, AlertResponseType.MAX_BASAL_RATE_ALERT)
            .map { alertText(it).line }.filter { "temp rate" !in it.lowercase() }
        assertTrue("$wrong", wrong.isEmpty())
    }

    // Guide 12.12: USB cable to a computer.
    @Test fun connectionErrorIsAboutTheUsbCable() =
        assertTrue(alertText(AlertResponseType.CONNECTION_ERROR_ALERT).line, "usb" in alertText(AlertResponseType.CONNECTION_ERROR_ALERT).line.lowercase())

    // Firmware names in pumpX2's current source: 50 TZ_HYPER_LIGHT, 51 TZ_HYPO_LIGHT, 52 TZ_IIDM; CGM 24 URGENT_LOW_SOON.
    @Test fun controlIqLowAndUrgentLowSoonHaveWords() {
        val bare = listOf(51, 50, 52).map { id -> alertText(AlertResponseType.fromSingularId(id.toLong())!!).title } + cgmAlertText(CGMAlert.fromId(24)!!).title
        assertTrue("$bare", bare.none { Regex("alert \\d+$").containsMatchIn(it.lowercase()) })
    }

    // Guide 6.4: "Tap START ... Tap STOP after 3 drops". Holding a button is the Mobi.
    @Test fun theX2GuideFillsTheTubingWithStartAndStop() {
        val step = tslimGuide.first { it.title == "Fill the tubing" }
        assertFalse(step.text, "hold the pump's button" in step.text.lowercase())
    }

    @Test fun offlineSaysNoAlertsOnlyWhenEverythingHadAnswered() {
        setUpPreviewState(dataStore)
        Prefs(ApplicationProvider.getApplicationContext<Context>()).setServiceEnabled(true)
        dataStore.pumpConnected.value = false
        // Only "alerts" ever answered. Alarms, glucose alerts and malfunctions were never read.
        dataStore.notificationBundle.value = NotificationBundle().add(AlertStatusResponse(BigInteger.ZERO))
        rule.setContent { CxPreview { Notifications(PaddingValues(), sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }) } }
        rule.waitForIdle()
        assertFalse("'No alerts when last read' although alarms were never read", shows("No alerts when last read"))
    }

    @Test fun anAnswerFromHoursAgoIsNotLive() {
        val opened = Instant.now().minus(Duration.ofHours(9))
        val answers = RequiredAnswers.associateWith { opened.plusSeconds(5) }
        val mode = alertsMode(connected = true, knowledge = alertsKnowledge(answers, opened), waited = Duration.ofHours(1))
        assertFalse("green 'No alerts' from an answer 9 hours old", mayCallItEmpty(mode, emptyList()))
    }

    @Test fun aRemindersIdDoesNotHideAMalfunction() {
        fun bundle(reminder: Boolean) = NotificationBundle()
            .add(AlertStatusResponse(BigInteger.ZERO)).add(AlarmStatusResponse(BigInteger.ZERO)).add(CGMAlertStatusResponse(0))
            .add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO.setBit(2)))
            .add(HighestAamResponse(2, 0x1234, byteArrayOf(4, 1, 0)))
            .also { if (reminder) it.add(ReminderStatusResponse(ReminderType.toBitmask(ReminderType.SITE_CHANGE_REMINDER))) }
        assertEquals("without the reminder", AlertKind.MALFUNCTION, alertEntries(bundle(false).get()).first().kind)
        assertEquals("with a site change reminder", AlertKind.MALFUNCTION, alertEntries(bundle(true).get()).first().kind)
    }

    @Test fun oldMalfunctionBitsDoNotMakeItEmpty() {
        val opened = Instant.now()
        // read by the home page earlier: no malfunction. Since the page opened the bits have not come again.
        val b = NotificationBundle().add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO))
        b.lastUpdatedTimes[MalfunctionBitmaskStatusResponse::class.java] = opened.minusSeconds(60)
        b.add(AlertStatusResponse(BigInteger.ZERO)).add(AlarmStatusResponse(BigInteger.ZERO)).add(CGMAlertStatusResponse(0))
            .add(HighestAamResponse(9, 0x1234, byteArrayOf(4, 1, 0)))
        val mode = alertsMode(true, alertsKnowledge(b.lastUpdatedTimes, opened), Duration.ZERO)
        assertFalse("'No alerts' while the pump names malfunction 9-0x1234", mayCallItEmpty(mode, alertEntries(b.get())))
    }

    @Test fun theHomePageAsksForWhatItCounts() =
        assertTrue("reminders are counted in badge and banner but never read again", dashboardCommands.any { it is ReminderStatusRequest })
}
