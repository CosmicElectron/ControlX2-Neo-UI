package com.jwoglom.controlx2.shared.alerts

import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ActiveAamBitsResponse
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
        assertEquals("Alert 30", alertText(AlertResponseType.DEFAULT_ALERT_30).title)
        assertEquals("Alarm 4", alarmText(AlarmResponseType.DEFAULT_ALARM_4).title)
        assertEquals("CGM alert 0", cgmAlertText(CGMAlert.DEFAULT_CGM_ALERT_0).title)
        assertEquals("Reminder 9", reminderText(ReminderType.DEFAULT_REMINDER_9).title)
    }

    // --- What the texts must say, from Tandem's t:slim X2 user guide and its support page about alarms -------------------

    private fun all(t: AlertText) = "${t.title}. ${t.line}".lowercase()
    private fun alert(id: Int) = alertText(AlertResponseType.fromSingularId(id.toLong())!!)
    private fun alarm(id: Int) = alarmText(AlarmResponseType.fromSingularId(id.toLong())!!)

    /** Guide chapter 13: "all deliveries have stopped" for every one of these. */
    @Test
    fun alarmsThatStopInsulinSaySoFirst() {
        val stop = listOf(1, 2, 3, 5, 6, 7, 8, 9, 10, 11, 12, 14, 15, 16, 19, 20, 21, 22, 24, 25, 26, 29, 30, 31, 34)
        stop.forEach { assertTrue("$it: ${alarm(it).line}", Regex("^Insulin (is blocked and )?has stopped").containsMatchIn(alarm(it).line)) }
        assertTrue(malfunctionText().line.startsWith("Insulin has stopped"))
        // and the ones nobody has explained say that it may have
        AlarmResponseType.values().filter { it.id !in stop && it.id != 18 }.forEach { assertTrue("${it.id}", alarmText(it).line.startsWith("Insulin may have stopped")) }
        AlarmResponseType.values().forEach { assertFalse("${it.id} speaks of later", all(alarmText(it)).contains("will stop")) }
    }

    /** After an alarm insulin does not start by itself. */
    /** The sign on the card comes from the topic, and air pressure has nothing to do with a thermometer. */
    @Test
    fun anAltitudeAlarmIsNotAboutTemperature() =
        listOf(6, 21, 24).forEach { assertEquals(AlertTopic.OTHER, alarm(it).topic) }

    @Test
    fun alarmsWithAKnownCureEndWithStartingInsulin() =
        listOf(1, 2, 5, 6, 7, 8, 9, 10, 11, 12, 14, 15, 16, 18, 19, 20, 21, 22, 24, 25, 26, 29, 30, 31, 34)
            .forEach { assertTrue("$it: ${alarm(it).line}", alarm(it).line.contains("start insulin", ignoreCase = true)) }

    @Test
    fun aSecondOcclusionHasItsOwnAdviceAndTakesOverTheFirst() {
        assertTrue(alarm(2).line.contains("Check the cartridge"))
        assertTrue(alarm(26).line.contains("Change the cartridge, tubing and infusion site"))
        val both = list(AlarmResponseType.OCCLUSION_ALARM, AlarmResponseType.OCCLUSION_ALARM2).single()
        assertEquals("Occlusion again", both.title)
        assertEquals("both are cleared", listOf(2L, 26L), sent(both).map { it.notificationId })
    }

    @Test
    fun batteryAlertsGetMoreUrgent() {
        assertTrue(all(alert(3)).contains("insulin stops within 30 minutes"))
        assertEquals(AlertSeverity.WARNING, list(AlertResponseType.LOW_POWER_ALERT)[0].severity)
        assertEquals(AlertSeverity.DANGER, list(AlertResponseType.LOW_POWER_ALERT2)[0].severity)
        assertTrue(all(alert(5)).contains("insulin is about to stop"))
    }

    @Test
    fun alertsSayWhatTheGuideSays() {
        assertTrue(all(alert(4)).contains("profiles and settings"))
        listOf(6, 8, 18, 26, 56).forEach { assertTrue("$it", all(alert(it)).contains("temp rate")) }
        listOf(9, 10).forEach { assertTrue("$it", all(alert(it)).contains("usb")) }
        assertTrue(all(alert(51)).contains("eat carbs"))
        assertEquals(AlertSeverity.DANGER, list(AlertResponseType.fromSingularId(51)!!)[0].severity)
        assertTrue(all(alert(50)).contains("check the cartridge, tubing and site"))
        assertTrue(all(alert(52)).contains("pauses insulin"))
        assertTrue(all(cgmAlertText(CGMAlert.fromId(24)!!)).contains("predicted to be very low"))
    }

    /** The library's words and the firmware's names do not agree on these, so the text holds for both. */
    @Test
    fun uncertainOnesHoldEitherWay() {
        assertTrue(all(alert(19)).contains("button") && all(alert(19)).contains("transmitter"))
        assertEquals(alert(33), alert(34))
        listOf(19, 20, 21, 22, 23, 24, 33, 34).forEach { assertTrue("$it", all(alert(it)).contains("look at the pump")) }
    }

    /** The watch shows them too, and a card is known by its title. */
    @Test
    fun titlesAreShortAndOneTitleHasOneText() {
        val kinds = listOf(
            AlertResponseType.values().map(::alertText), AlarmResponseType.values().map(::alarmText) + malfunctionText(),
            CGMAlert.values().map(::cgmAlertText), ReminderType.values().map(::reminderText),
        )
        for (texts in kinds) {
            texts.forEach { assertTrue("${it.title}: ${it.title.length}", it.title.length <= 28) }
            texts.forEach { assertTrue("${it.title}: ${it.line.length}", it.line.length <= 120) }
            texts.groupBy { it.title }.forEach { (title, same) -> assertEquals(title, 1, same.toSet().size) }
        }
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
        val entries = list(AlertResponseType.CONNECTION_ERROR_ALERT, AlertResponseType.CONNECTION_ERROR_ALERT2)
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
        assertEquals(AlertSeverity.DANGER, list(AlarmResponseType.OCCLUSION_ALARM)[0].severity)
        assertEquals(AlertSeverity.DANGER, list(HighestAamResponse(7, 1, byteArrayOf(1, 1, 0)))[0].severity)
        assertEquals(AlertSeverity.WARNING, list(AlertResponseType.LOW_INSULIN_ALERT)[0].severity)
        assertEquals(AlertSeverity.DANGER, list(CGMAlert.FIXED_LOW_CGM_ALERT)[0].severity)
        assertEquals(AlertSeverity.WARNING, list(CGMAlert.HIGH_CGM_ALERT)[0].severity)
        assertEquals(AlertSeverity.REMINDER, list(ReminderType.SITE_CHANGE_REMINDER)[0].severity)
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
    private val soon = opened.plusSeconds(4)
    private val required: List<Class<*>> = listOf(
        AlertStatusResponse::class.java, AlarmStatusResponse::class.java, CGMAlertStatusResponse::class.java, ReminderStatusResponse::class.java,
        HighestAamResponse::class.java, MalfunctionBitmaskStatusResponse::class.java,
    )

    @Test
    fun everyKindThatIsAskedForMustAnswer() {
        assertEquals(required, RequiredAnswers)
        assertEquals(required, requiredAnswers(null))
        assertEquals(required, requiredAnswers(KnownApiVersion.API_V2_5.get()))
        assertEquals(required + ActiveAamBitsResponse::class.java, requiredAnswers(KnownApiVersion.MOBI_API_V3_5.get()))
        for (one in required) {
            val k = alertsKnowledge((required - one).associateWith { opened.plusSeconds(3) }, opened, soon)
            assertFalse("$one", k.complete)
            assertEquals(1, k.missing.size)
            assertEquals(k.missing, k.neverRead)
        }
    }

    /** The page stayed open for nine hours, or the pump fell silent. */
    @Test
    fun anAnswerFromLongAgoIsNotLive() {
        val times = required.associateWith { opened.plusSeconds(5) }
        assertTrue(alertsKnowledge(times, opened, opened.plusSeconds(60)).complete)
        val later = alertsKnowledge(times, opened, opened.plus(Duration.ofHours(9)))
        assertFalse(later.complete)
        assertTrue(later.everythingRead)
        assertEquals(5, later.missing.size)
        assertFalse(mayCallItEmpty(alertsMode(true, later, Duration.ofMinutes(1)), emptyList()))
    }

    @Test
    fun offlineSaysNoAlertsOnlyWhenEverythingWasRead() {
        fun words(vararg types: Class<*>) = offlineEmptyWords(alertsKnowledge(types.associateWith { opened }, opened, soon))
        assertEquals("No alerts when last read", words(*required.toTypedArray()).first)
        val some = words(AlertStatusResponse::class.java, HighestAamResponse::class.java)
        assertFalse(some.first.contains("No alerts"))
        assertTrue(some.second, some.second.contains("alarms, glucose and sensor alerts, reminders and malfunctions"))
        assertFalse(words().first.contains("No alerts"))
    }

    @Test
    fun nothingHeardIsNotAnAnswer() {
        val k = alertsKnowledge(emptyMap<Class<*>, Instant>(), opened, soon)
        assertFalse(k.complete)
        assertFalse(k.heardAnything)
        assertEquals(listOf("alerts", "alarms", "glucose and sensor alerts", "reminders", "malfunctions"), k.missing)
        assertFalse(k.everythingRead)
    }

    @Test
    fun anAnswerFromBeforeThePageOpenedDoesNotCount() {
        val k = alertsKnowledge(required.associateWith { opened.minusSeconds(60) }, opened, soon)
        assertFalse(k.complete)
        assertTrue(k.heardAnything)
    }

    @Test
    fun oneAnswerMissingKeepsItIncompleteAndNamesIt() {
        val times = required.associateWith { opened.plusSeconds(3) }.toMutableMap()
        times.remove(HighestAamResponse::class.java)
        val k = alertsKnowledge(times, opened, soon)
        assertFalse(k.complete)
        assertEquals(listOf("malfunctions"), k.missing)
    }

    @Test
    fun everyAnswerSinceOpeningIsComplete() {
        val k = alertsKnowledge(required.associateWith { opened.plusSeconds(3) }, opened, soon)
        assertTrue(k.complete)
        assertEquals(opened.plusSeconds(3), k.oldestAnswer)
    }

    @Test
    fun noAlertsIsSaidOnlyWhenLiveAndEmpty() {
        val done = alertsKnowledge(required.associateWith { opened.plusSeconds(3) }, opened, soon)
        val none = alertsKnowledge(emptyMap<Class<*>, Instant>(), opened, soon)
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
