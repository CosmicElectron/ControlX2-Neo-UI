package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** What the Alerts page says. Every id the pump can set must come out as words a person can read. */
class AlertsTextTest {
    private fun readable(who: String, text: AlertText) {
        assertTrue("$who: empty title", text.title.isNotBlank())
        assertFalse("$who: underscore in '${text.title}'", text.title.contains('_'))
        assertFalse("$who: all capitals '${text.title}'", text.title == text.title.uppercase())
        assertTrue("$who: empty line", text.line.isNotBlank())
        assertFalse("$who: underscore in '${text.line}'", text.line.contains('_'))
        assertFalse("$who: exclamation mark", text.title.contains('!') || text.line.contains('!'))
    }

    @Test fun everyAlertReadsAsWords() = AlertResponseType.values().forEach { readable(it.name, alertText(it)) }
    @Test fun everyAlarmReadsAsWords() = AlarmResponseType.values().forEach { readable(it.name, alarmText(it)) }
    @Test fun everyReminderReadsAsWords() = ReminderType.values().forEach { readable(it.name, reminderText(it)) }
    @Test fun everyGlucoseAlertReadsAsWords() = CGMAlert.values().forEach { readable(it.name, cgmAlertText(it)) }

    @Test
    fun anIdWithoutANameIsStillShownWithItsNumber() {
        assertEquals("Alert 21", alertText(AlertResponseType.DEFAULT_ALERT_21).title)
        assertEquals("Alarm 4", alarmText(AlarmResponseType.DEFAULT_ALARM_4).title)
        assertEquals("CGM alert 0", cgmAlertText(CGMAlert.DEFAULT_CGM_ALERT_0).title)
        assertEquals("Reminder 9", reminderText(ReminderType.DEFAULT_REMINDER_9).title)
    }

    @Test
    fun placeholdersAreTheOnesWithoutAName() {
        assertTrue(AlertResponseType.DEFAULT_ALERT_21.isPlaceholder())
        assertFalse(AlertResponseType.LOW_INSULIN_ALERT.isPlaceholder())
    }

    @Test
    fun theOwnersCommonAlertsHavePlainTitles() {
        assertEquals("Low insulin", alertText(AlertResponseType.LOW_INSULIN_ALERT).title)
        assertEquals("Occlusion", alarmText(AlarmResponseType.OCCLUSION_ALARM).title)
        assertEquals("Battery low", alertText(AlertResponseType.LOW_POWER_ALERT).title)
        assertEquals("Urgent low glucose", cgmAlertText(CGMAlert.FIXED_LOW_CGM_ALERT).title)
    }

    @Test
    fun theMalfunctionCodeIsPrintedTheWayTandemAsksForIt() {
        assertEquals("7-0x1234", malfunctionCode(7, 0x1234))
        assertEquals("19-0xabc", malfunctionCode(19, 0xabc))
        val response = HighestAamResponse(7, 0x1234, byteArrayOf(1, 1, 0))
        assertEquals(response.errorString, response.code())
    }

    // --- The list -----------------------------------------------------------------------------------------------------

    private fun list(vararg items: NotificationEnum) = alertEntries(items.toList())

    @Test
    fun theMostSeriousComeFirst() {
        val entries = list(
            ReminderType.SITE_CHANGE_REMINDER,
            CGMAlert.HIGH_CGM_ALERT,
            AlertResponseType.LOW_INSULIN_ALERT,
            AlarmResponseType.OCCLUSION_ALARM,
            HighestAamResponse(7, 0x1234, byteArrayOf(1, 1, 0)),
        )
        assertEquals(
            listOf(AlertKind.MALFUNCTION, AlertKind.ALARM, AlertKind.ALERT, AlertKind.CGM_ALERT, AlertKind.REMINDER),
            entries.map { it.kind },
        )
    }

    @Test
    fun twoIdsForOneSituationAreOneCardThatClearsBoth() {
        val entries = list(AlertResponseType.LOW_POWER_ALERT, AlertResponseType.LOW_POWER_ALERT2)
        assertEquals(1, entries.size)
        assertEquals(2, entries[0].items.size)
        assertEquals(2, clearRequests(entries[0])!!.size)
    }

    @Test
    fun nothingTheLibraryListsIsLeftOut() {
        val all: List<NotificationEnum> =
            AlertResponseType.values().toList() + AlarmResponseType.values() + CGMAlert.values() + ReminderType.values()
        assertEquals(all.size, alertEntries(all).sumOf { it.items.size })
    }

    @Test
    fun anAlarmAndAnAlertWithSimilarWordsStayApart() {
        assertEquals(2, list(AlarmResponseType.AUTO_OFF_ALARM, AlertResponseType.AUTO_OFF_ALERT).size)
    }

    @Test
    fun colourFollowsTheKind() {
        assertEquals(CxTone.DANGER, list(AlarmResponseType.OCCLUSION_ALARM)[0].tone)
        assertEquals(CxTone.DANGER, list(HighestAamResponse(7, 1, byteArrayOf(1, 1, 0)))[0].tone)
        assertEquals(CxTone.WARNING, list(AlertResponseType.LOW_INSULIN_ALERT)[0].tone)
        assertEquals(CxTone.DANGER, list(CGMAlert.FIXED_LOW_CGM_ALERT)[0].tone)
        assertEquals(CxTone.WARNING, list(CGMAlert.HIGH_CGM_ALERT)[0].tone)
        assertEquals(CxTone.ACCENT, list(ReminderType.SITE_CHANGE_REMINDER)[0].tone)
    }

    // --- Clearing: must match what the old swipe sent (and the library's own test) --------------------------------------

    private fun sent(entry: AlertEntry) = clearRequests(entry)!!.map { it as DismissNotificationRequest }

    @Test
    fun clearingSendsTheOldRequestForEachKind() {
        val alert = sent(list(AlertResponseType.CGM_GRAPH_REMOVED)[0]).single()
        assertEquals(DismissNotificationRequest.NotificationType.ALERT, alert.notificationType)
        assertEquals(25L, alert.notificationId)
        assertFalse(alert.executeExtraAction)

        val alarm = sent(list(AlarmResponseType.OCCLUSION_ALARM)[0]).single()
        assertEquals(DismissNotificationRequest.NotificationType.ALARM, alarm.notificationType)
        assertEquals(2L, alarm.notificationId)

        val cgm = sent(list(CGMAlert.HIGH_CGM_ALERT)[0]).single()
        assertEquals(DismissNotificationRequest.NotificationType.CGM_ALERT, cgm.notificationType)
        assertEquals(2L, cgm.notificationId)

        val reminder = sent(list(ReminderType.SITE_CHANGE_REMINDER)[0]).single()
        assertEquals(DismissNotificationRequest.NotificationType.REMINDER, reminder.notificationType)
        assertEquals(2L, reminder.notificationId)
    }

    @Test
    fun theLibrarysOwnExampleStillHolds() {
        // Library test: CGM_GRAPH_REMOVED as an alert is {25,0,0,0,1,0}
        assertEquals(listOf<Byte>(25, 0, 0, 0, 1, 0), sent(list(AlertResponseType.CGM_GRAPH_REMOVED)[0]).single().cargo.toList())
    }

    @Test
    fun aMalfunctionHasNothingToClear() {
        val malfunction = list(HighestAamResponse(7, 0x1234, byteArrayOf(1, 1, 0)))[0]
        assertNull(clearRequests(malfunction))
        assertFalse(canClearFromPhone(true, malfunction))
    }

    @Test
    fun onlyAMobiTakesAClearFromThePhone() {
        val entry = list(AlertResponseType.LOW_INSULIN_ALERT)[0]
        assertTrue(canClearFromPhone(true, entry))
        assertFalse(canClearFromPhone(false, entry))
    }

    // --- Has the pump answered? ---------------------------------------------------------------------------------------

    private val opened = Instant.parse("2026-12-22T04:00:00Z")
    private val required: List<Class<*>> = listOf(
        AlertStatusResponse::class.java, AlarmStatusResponse::class.java, CGMAlertStatusResponse::class.java, HighestAamResponse::class.java,
    )

    @Test
    fun nothingHeardIsNotAnAnswer() {
        val k = alertsKnowledge(emptyMap<Class<*>, Instant>(), opened)
        assertFalse(k.complete)
        assertFalse(k.heardAnything)
        assertEquals(4, k.missing.size)
    }

    @Test
    fun anAnswerFromBeforeThePageOpenedDoesNotCount() {
        val k = alertsKnowledge(required.associateWith { opened.minusSeconds(60) }, opened)
        assertFalse(k.complete)
        assertTrue(k.heardAnything)
    }

    @Test
    fun oneAnswerMissingKeepsItIncompleteAndNamesIt() {
        val times = required.associateWith { opened.plusSeconds(3) }.toMutableMap()
        times.remove(HighestAamResponse::class.java)
        val k = alertsKnowledge(times, opened)
        assertFalse(k.complete)
        assertEquals(listOf("malfunctions"), k.missing)
    }

    @Test
    fun everyAnswerSinceOpeningIsComplete() {
        val k = alertsKnowledge(required.associateWith { opened.plusSeconds(3) }, opened)
        assertTrue(k.complete)
        assertEquals(opened.plusSeconds(3), k.oldestAnswer)
    }

    @Test
    fun noAlertsIsSaidOnlyWhenLiveAndEmpty() {
        val done = alertsKnowledge(required.associateWith { opened.plusSeconds(3) }, opened)
        val none = alertsKnowledge(emptyMap<Class<*>, Instant>(), opened)
        val one = list(AlertResponseType.LOW_INSULIN_ALERT)

        assertEquals(AlertsMode.LIVE, alertsMode(true, done, Duration.ZERO))
        assertTrue(mayCallItEmpty(AlertsMode.LIVE, emptyList()))
        assertFalse(mayCallItEmpty(AlertsMode.LIVE, one))

        assertEquals(AlertsMode.ASKING, alertsMode(true, none, Duration.ofSeconds(3)))
        assertFalse(mayCallItEmpty(AlertsMode.ASKING, emptyList()))
        assertEquals(AlertsMode.SLOW, alertsMode(true, none, Duration.ofSeconds(SLOW_AFTER_SECONDS)))
        assertFalse(mayCallItEmpty(AlertsMode.SLOW, emptyList()))

        // Out of reach: even a complete old answer never reads as "no alerts" now.
        assertEquals(AlertsMode.OFFLINE, alertsMode(false, done, Duration.ZERO))
        assertFalse(mayCallItEmpty(AlertsMode.OFFLINE, emptyList()))
    }

    @Test
    fun missingThingsAreListedInWords() {
        assertEquals("alarms", missingWords(listOf("alarms")))
        assertEquals("alarms and malfunctions", missingWords(listOf("alarms", "malfunctions")))
        assertEquals("alerts, alarms and malfunctions", missingWords(listOf("alerts", "alarms", "malfunctions")))
    }
}
