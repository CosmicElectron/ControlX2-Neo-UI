package com.jwoglom.controlx2.presentation.ui.alerts

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertSeverity
import com.jwoglom.controlx2.shared.alerts.AlertsMode
import com.jwoglom.controlx2.shared.alerts.CLEAR_ON_PUMP
import com.jwoglom.controlx2.shared.alerts.RequiredAnswers
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.alerts.alertsKnowledge
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AlertsTextTest {
    private val opened = Instant.parse("2031-03-04T10:00:00Z")
    private val all = RequiredAnswers.associateWith { opened.plusSeconds(5) }
    private val complete = alertsKnowledge(all, opened)
    private val partial = alertsKnowledge(all.entries.take(2).associate { it.key to it.value }, opened)
    private val none = alertsKnowledge(emptyMap(), opened)

    private fun low() = alertEntries(listOf(AlertResponseType.LOW_INSULIN_ALERT)).single()
    private fun alarm() = alertEntries(listOf(AlarmResponseType.OCCLUSION_ALARM)).single()

    @Test
    fun severityFirstAndNeverTheNameOfAClass() {
        assertEquals(WxTone.DANGER, AlertSeverity.DANGER.tone())
        assertEquals(WxTone.WARNING, AlertSeverity.WARNING.tone())
        assertEquals(WxTone.ACCENT, AlertSeverity.REMINDER.tone())
        val e = low()
        assertEquals("Low insulin", e.title)
        assertFalse(cardNote(e).contains("LOW_INSULIN"))
        assertTrue(cardNote(e).contains("change it"))
        assertEquals(WxTone.DANGER, alarm().severity.tone())
        assertEquals("Alarm. ${alarm().title}. ${alarm().line}", cardSpoken(alarm()))
    }

    @Test
    fun everyKindHasAHeadingAndAWord() {
        AlertKind.values().forEach {
            assertTrue(it.watchHeading().isNotBlank())
            assertTrue(it.said().isNotBlank())
        }
        assertEquals("Alarms", AlertKind.ALARM.watchHeading())
        assertEquals("Sensor alert", AlertKind.CGM_ALERT.said())
    }

    @Test
    fun noAlertsIsSaidOnlyWhenThePumpHasAnsweredEverything() {
        assertEquals("No alerts", alertsEmpty(AlertsMode.LIVE, complete, "2 min ago")!!.title)
        assertTrue(alertsEmpty(AlertsMode.LIVE, complete, "2 min ago")!!.sure)
        assertEquals("Checked 2 min ago", alertsEmpty(AlertsMode.LIVE, complete, "2 min ago")!!.text)
        assertNull(alertsEmpty(AlertsMode.ASKING, none, null))
        assertNull(alertsEmpty(AlertsMode.SLOW, partial, "3 min ago"))
        // Out of reach: what was last read is not a fact about now.
        val old = alertsEmpty(AlertsMode.OFFLINE, complete, "9 min ago")!!
        assertFalse(old.sure)
        assertEquals("No alerts when last read", old.title)
        val unknown = alertsEmpty(AlertsMode.OFFLINE, none, null)!!
        assertFalse(unknown.sure)
        assertEquals("Nothing to show", unknown.title)
    }

    @Test
    fun aSlowPumpSaysWhatItHasNotAnswered() {
        val b = alertsBanner(AlertsMode.SLOW, partial, null)!!
        assertTrue(b.askAgain)
        assertTrue(b.text, b.text.startsWith("Still waiting for "))
        assertTrue(b.text.contains("may be incomplete"))
        assertEquals(WxTone.WARNING, b.tone)
    }

    @Test
    fun anOfflinePageSaysWhenItWasRead() {
        assertTrue(alertsBanner(AlertsMode.OFFLINE, complete, "9 min ago")!!.text.contains("last read 9 min ago"))
        assertTrue(alertsBanner(AlertsMode.OFFLINE, none, null)!!.text.contains("Nothing has been read"))
        assertNull(alertsBanner(AlertsMode.LIVE, complete, null))
        assertNull(alertsBanner(AlertsMode.ASKING, none, null))
    }

    @Test
    fun aT_slimX2ClearsOnThePumpAndSaysItOnce() {
        assertEquals(CLEAR_ON_PUMP, alertsFootnote(false, AlertsMode.OFFLINE, null))
        assertEquals("$CLEAR_ON_PUMP Checked 2 min ago", alertsFootnote(false, AlertsMode.LIVE, "2 min ago"))
        assertEquals("Checked 2 min ago", alertsFootnote(true, AlertsMode.LIVE, "2 min ago"))
        assertNull(alertsFootnote(true, AlertsMode.ASKING, "2 min ago"))
    }

    @Test
    fun theQuestionNamesWhatWillBeCleared() {
        val q = clearQuestion(low())
        assertEquals("Clear low insulin?", q.title)
        assertEquals("Clear on pump", q.confirm)
        assertTrue(q.text.contains("only when the pump no longer reports it"))
        assertEquals("CGM error", "CGM error".lowercaseFirstLetter())
        assertEquals("occlusion", "Occlusion".lowercaseFirstLetter())
    }

    @Test
    fun theScreenReaderHearsTheCountAndWhetherItCanBeTrusted() {
        assertEquals("No alerts", alertsSpoken(0, AlertsMode.LIVE))
        assertEquals("1 alert", alertsSpoken(1, AlertsMode.LIVE))
        assertEquals("3 alerts", alertsSpoken(3, AlertsMode.LIVE))
        assertTrue(alertsSpoken(0, AlertsMode.OFFLINE).startsWith("Pump out of reach"))
        assertEquals("Asking the pump", alertsSpoken(0, AlertsMode.ASKING))
    }

    @Test
    fun theWatchAsksForTheSameAnswersAsBeforePlusRemindersAndLeavesOutWhatThePumpDoesNotKnow() {
        val names = alertsCommands(KnownApiVersion.API_V2_5.get()).map { it.javaClass.simpleName }
        assertTrue(names.toString(), names.containsAll(listOf(
            "HomeScreenMirrorRequest", "AlertStatusRequest", "AlarmStatusRequest", "CGMAlertStatusRequest", "MalfunctionStatusRequest",
        )))
        assertTrue(names.contains("ReminderStatusRequest"))
        // A request the pump's software does not know is not sent.
        val old = alertsCommands(KnownApiVersion.API_V2_1.get())
        old.forEach { assertFalse(it.props().minApi.get().greaterThan(KnownApiVersion.API_V2_1.get())) }
        assertNotNull(ReminderStatusRequest())
    }
}
