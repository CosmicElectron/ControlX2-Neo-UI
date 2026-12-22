package com.jwoglom.controlx2.presentation.ui.home

import com.jwoglom.controlx2.presentation.components.arcGlucose
import com.jwoglom.controlx2.presentation.components.edgeNotice
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest.ModeCommand
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.alerts.PumpMalfunction
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneOffset

/** What the watch says. A wrong word here is as bad as a wrong number. */
class HomeTextTest {
    private val now = Instant.parse("2026-12-22T04:00:00Z")
    private val on = PumpLink.CONNECTED

    private fun glucose(
        mgdl: Int?, status: EGVStatus? = EGVStatus.VALID, icon: String? = "IN_RANGE", arrow: String? = "▶",
        at: Instant? = now.minusSeconds(125), unit: GlucoseUnit? = GlucoseUnit.MMOL, text: String? = "", session: String? = "Active",
    ) = glucoseNow(mgdl, status, icon, arrow, at, unit, text, session)

    // --- Glucose --------------------------------------------------------------------------------------------------------

    @Test
    fun theNumberDecidesTheRangeAndNotThePumpsIcon() {
        val g = glucose(62, icon = "HIGH")
        assertEquals(GlucoseReading.Value(62), g.reading)
        assertEquals("3.4", g.text)
        assertEquals("Low, 2 min ago", glucoseLine(g, on, now).text)
    }

    @Test
    fun offTheSensorsScale() {
        assertEquals(GlucoseReading.BelowScale, glucose(0, status = EGVStatus.LOW).reading)
        assertEquals("LOW", glucose(39, status = EGVStatus.LOW).text)
        assertEquals("HIGH", glucose(0, status = EGVStatus.HIGH).text)
        assertEquals(GlucoseReading.BelowScale, glucose(0, status = null, icon = "LOW").reading)
    }

    @Test
    fun anUnusableNumberIsNoNumber() {
        val g = glucose(100, status = EGVStatus.UNAVAILABLE)
        assertFalse(g.hasFigure)
        assertEquals("--", g.text)
        assertEquals("No sensor reading", glucoseLine(g, on, now).text)
        assertEquals("Calibration needed", glucoseLine(glucose(0, status = EGVStatus.INVALID, text = "Calibration Needed"), on, now).text)
        assertEquals("No sensor running", glucoseLine(glucose(0, session = "Stopped"), on, now).text)
        assertNull("no arrow without a number", g.trend)
    }

    @Test
    fun anOldReadingIsNeverCurrent() {
        val g = glucose(130, at = now.minusSeconds(26 * 60))
        assertFalse(g.isCurrent(on, now))
        val line = glucoseLine(g, on, now)
        assertEquals("Old reading, 26 min ago", line.text)
        assertEquals(WxTone.WARNING, line.tone)
        assertEquals("7.2, 26 min ago", arcGlucose(g, on, now))
    }

    @Test
    fun withoutALinkEvenAYoungReadingIsOnlyTheLastOne() {
        val g = glucose(130)
        assertTrue(g.isCurrent(on, now))
        for (link in PumpLink.values().filter { it != on }) {
            assertFalse(g.isCurrent(link, now))
            assertEquals("Last reading, 2 min ago", glucoseLine(g, link, now).text)
        }
        assertEquals("7.2, 2 min ago", arcGlucose(g, PumpLink.NO_PHONE, now))
        assertEquals("7.2 →", arcGlucose(g, on, now))
    }

    @Test
    fun aPumpClockAheadOfTheWatchCannotMakeAReadingYoung() {
        assertEquals(ReadingState.CURRENT, readingState(now.plusSeconds(120), now))
        assertEquals(ReadingState.TIME_UNCLEAR, readingState(now.plusSeconds(8 * 3600), now))
        assertEquals(ReadingState.TIME_UNCLEAR, readingState(null, now))
        assertFalse(glucose(130, at = now.plusSeconds(8 * 3600)).isCurrent(on, now))
        assertEquals("Time unclear, see the pump", glucoseLine(glucose(130, at = null), on, now).text)
    }

    @Test
    fun beforeTheFirstAnswer() {
        val g = glucose(null, status = null, at = null)
        assertEquals("Asking the pump", glucoseLine(g, on, now).text)
        assertEquals("No reading yet", glucoseLine(g, PumpLink.RECONNECTING, now).text)
        assertEquals("--", iobText(null))
    }

    @Test
    fun spoken() {
        assertEquals("Glucose 7.2 mmol/L, In range, 2 min ago, steady. Insulin on board 1.85 units.", spokenGlucose(glucose(130), 1.85, on, now))
        assertEquals("Glucose 130 mg/dL, Old reading, 20 min ago. Insulin on board unknown.", spokenGlucose(glucose(130, at = now.minusSeconds(1200), unit = null), null, on, now))
        assertEquals("Glucose Urgent low, Urgent low, 2 min ago, steady. Insulin on board 0.00 units.", spokenGlucose(glucose(0, status = EGVStatus.LOW), 0.0, on, now))
        assertEquals(GlucoseTrend.STEADY, glucose(130).trend)
    }

    // --- The word under the clock -----------------------------------------------------------------------------------------

    @Test
    fun theMostImportantThingFirst() {
        fun flag(link: PumpLink = on, error: String? = null, basal: BasalStatus? = BasalStatus.ON, alerts: Int = 0, mode: UserMode? = UserMode.NONE) =
            homeFlag(link, error, basal, HomeAlerts(alertEntries(threeAlerts.take(alerts))), mode)?.words
        assertNull(flag())
        assertNull("not known is nothing to say", flag(basal = null, mode = null))
        assertEquals("No phone link", flag(PumpLink.NO_PHONE, "x", BasalStatus.PUMP_SUSPENDED, 3))
        assertEquals("Pump error", flag(error = "x", basal = BasalStatus.PUMP_SUSPENDED))
        assertEquals("Insulin stopped", flag(basal = BasalStatus.PUMP_SUSPENDED, alerts = 2))
        assertEquals("1 alert", flag(alerts = 1, mode = UserMode.SLEEP))
        assertEquals("2 alerts", flag(alerts = 2))
        assertEquals("Temp rate", flag(basal = BasalStatus.ZERO_TEMP_RATE, mode = UserMode.SLEEP))
        assertEquals("Sleep", flag(mode = UserMode.SLEEP))
    }

    private val threeAlerts = listOf(AlertResponseType.LOW_INSULIN_ALERT, AlertResponseType.USB_CONNECTION_ALERT, AlertResponseType.LOW_POWER_ALERT)

    @Test
    fun anAlarmIsNotOneOfThreeAlerts() {
        val alarm = AlarmResponseType.OCCLUSION_ALARM
        fun flag(vararg items: NotificationEnum, error: String? = null, basal: BasalStatus = BasalStatus.ON) =
            homeFlag(on, error, basal, HomeAlerts(alertEntries(items.toList())), UserMode.NONE)!!
        flag(threeAlerts[0], threeAlerts[1], alarm).let {
            assertEquals("Pump alarm", it.words)
            assertEquals(WxTone.DANGER, it.tone)
        }
        assertEquals("a note about the link does not hide it", "Pump alarm", flag(alarm, error = "x").words)
        assertEquals("2 alarms", flag(alarm, AlarmResponseType.TEMPERATURE_ALARM).words)
        assertEquals("Malfunction", flag(alarm, PumpMalfunction(certain = true)).words)
        assertEquals(WxTone.WARNING, flag(threeAlerts[0]).tone)
        assertEquals(RowText("2", note = alertEntries(listOf(alarm)).single().title, tone = WxTone.DANGER), alertsText(HomeAlerts(alertEntries(listOf(threeAlerts[0], alarm)))))
    }

    @Test
    fun theLineAtTheLowerEdgeOfOtherScreens() {
        assertNull("it used to say null", edgeNotice(on, null))
        assertNull(edgeNotice(on, ""))
        assertEquals("Reconnecting", edgeNotice(PumpLink.RECONNECTING, "Reconnecting"))
        assertEquals("Pump error", edgeNotice(on, "Error: Another app is connected to the pump"))
        assertEquals("No phone link", edgeNotice(PumpLink.NO_PHONE, ""))
        assertEquals("Another app", pumpError("Error: Another app"))
        assertNull(pumpError("Reconnecting"))
    }

    // --- The edge ---------------------------------------------------------------------------------------------------------

    @Test
    fun levels() {
        assertEquals(Gauge(0.72f, "72%", WxTone.OK), batteryGauge(72))
        assertEquals(WxTone.WARNING, batteryGauge(24).tone)
        assertEquals(WxTone.DANGER, batteryGauge(9).tone)
        assertNull("not known is not empty", batteryGauge(null).level)
        assertEquals("142 u", insulinGauge(142, false, null).text)
        assertEquals("180+ u", insulinGauge(180, true, null).text)
        assertEquals(0.5f, insulinGauge(150, false, KnownDeviceModel.TSLIM_X2).level)
        assertEquals(0.75f, insulinGauge(150, false, KnownDeviceModel.MOBI).level)
        assertEquals(WxTone.WARNING, insulinGauge(49, false, null).tone)
        assertEquals(WxTone.DANGER, insulinGauge(19, false, null).tone)
        assertEquals("Empty", insulinGauge(0, false, null).text)
    }

    // --- The rows -----------------------------------------------------------------------------------------------------------

    @Test
    fun basalSaysWhyItIsWhatItIs() {
        assertEquals(RowText("0.85", "u/h", "Raised by Control-IQ", WxTone.ACCENT), basalText("0.85u", BasalStatus.CONTROLIQ_INCREASED))
        assertEquals(RowText("0.00", "u/h", "Insulin stopped", WxTone.DANGER), basalText("0.00u", BasalStatus.PUMP_SUSPENDED))
        assertEquals(RowText("--"), basalText(null, null))
        assertEquals("the reason stays when the rate is missing", "Insulin stopped", basalText(null, BasalStatus.PUMP_SUSPENDED).note)
    }

    @Test
    fun aDecimalCommaIsNotDropped() = assertEquals("085 u/h was a hundred times too much", "0,85", basalText("0,85u", BasalStatus.ON).value)

    @Test
    fun aStoppedPumpGivesNothingWhateverWasHeardBefore() {
        for (status in listOf(BasalStatus.PUMP_SUSPENDED, BasalStatus.BASALIQ_SUSPENDED, BasalStatus.ZERO, BasalStatus.ZERO_TEMP_RATE)) {
            assertEquals("$status", "0.00", basalText("0.85u", status).value)
        }
    }

    @Test
    fun insulinOnBoardFromHoursAgoSaysSo() {
        assertNull(iobAge(null, now))
        assertNull(iobAge(now.minusSeconds(600), now))
        assertEquals("5 h ago", iobAge(now.minusSeconds(5 * 3600 + 1200), now))
        assertEquals("26 min ago", iobAge(now.minusSeconds(26 * 60), now))
        assertEquals("Glucose 7.2 mmol/L, In range, 2 min ago, steady. Insulin on board 3.20 units, 5 h ago.", spokenGlucose(glucose(130), 3.2, on, now, now.minusSeconds(5 * 3600)))
    }

    private fun bolus(units: Double, at: Long, status: Int = 3) = LastBolusStatusResponse(1, 7, at, (units * 1000).toLong(), status, 0, 1, 0, byteArrayOf(0, 0))

    @Test
    fun lastBolus() {
        assertEquals(RowText("4.10", "u", "2 h ago", WxTone.ACCENT), lastBolusText(bolus(4.1, 1), now.minusSeconds(7200), now))
        assertEquals(RowText("1.20", "u", "Stopped early, 10 min ago", WxTone.WARNING), lastBolusText(bolus(1.2, 1, status = 0), now.minusSeconds(600), now))
        assertEquals("None", lastBolusText(bolus(0.0, 0), null, now).value)
        assertEquals("--", lastBolusText(null, null, now).value)
    }

    @Test
    fun controlIq() {
        assertEquals(RowText("On", note = "Raising basal", tone = WxTone.OK), controlIqText("Increase", UserMode.NONE))
        assertEquals("the mode does not hide what Control-IQ is doing", RowText("Sleep", note = "Lowering basal", tone = WxTone.SLEEP), controlIqText("Reduced", UserMode.SLEEP))
        assertEquals("Off", controlIqText("CIQ Off", UserMode.NONE).value)
        assertEquals("--", controlIqText(null, null).value)
        assertEquals("a mode that is not known is not a mode", "On", controlIqText("On", UserMode.UNKNOWN).value)
    }

    @Test
    fun sensor() {
        val day = 86400L
        fun text(started: Instant?, session: String? = "Active", transmitter: String? = "OK", exact: Boolean = false) =
            sensorText(session, started, transmitter, now, exact, ZoneOffset.UTC)
        assertEquals(RowText("Day 7", note = "3 d left of 10", tone = WxTone.OK), text(now.minusSeconds(6 * day + 5000)))
        assertEquals("5 h left of 10 days", text(now.minusSeconds(9 * day + 19 * 3600)).note)
        assertEquals("the pump does not say how long this kind lasts", "Past 10 days", text(now.minusSeconds(11 * day)).note)
        assertEquals("Transmitter expired", text(now.minusSeconds(day), transmitter = "Expired").note)
        assertEquals("Since 21 Dec, 4:00 am\nTransmitter battery OK", text(now.minusSeconds(day), exact = true).note)
        assertEquals("None", text(null, session = "Stopped").value)
        assertEquals("--", text(null, session = null, transmitter = null).value)
        assertEquals("On", text(null).value)
    }

    /** Everything answered at [at], with nothing going on. */
    private fun calm(at: Instant): PumpAlerts = listOf(
        AlertStatusResponse(BigInteger.ZERO), AlarmStatusResponse(BigInteger.ZERO), CGMAlertStatusResponse(0), ReminderStatusResponse(BigInteger.ZERO),
        MalfunctionBitmaskStatusResponse(BigInteger.ZERO), HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)),
    ).fold(PumpAlerts()) { all, message -> all.with(message, now = at) }

    @Test
    fun alertsAreOnlyNoneAfterThePumpHasSaidSo() {
        fun row(bundle: NotificationBundle?, away: Boolean = false, api: ApiVersion = ApiVersion(2, 5)) = alertsText(homeAlerts(bundle, now, api), away)
        assertEquals("--", row(null).value)
        assertEquals("--", row(PumpAlerts()).value)
        assertEquals("alarms and the others are still missing", "--", row(PumpAlerts().with(AlertStatusResponse(BigInteger.ZERO), now = now)).value)
        assertEquals("None", row(calm(now.minusSeconds(60))).value)
        assertEquals("after a night in the background", "--", row(calm(now.minusSeconds(9 * 3600))).value)
        assertEquals("a pump that knows one more kind has to answer it too", "--", row(calm(now), api = ApiVersion(3, 5)).value)
        assertEquals(RowText("None", note = "When last read"), row(calm(now.minusSeconds(600)), away = true))
        assertEquals("--", row(PumpAlerts(), away = true).value)
        val low = calm(now).with(AlertStatusResponse(BigInteger.ONE), now = now)
        assertEquals(RowText("1", note = "Tap to read", tone = WxTone.WARNING), row(low))
    }

    @Test
    fun aReminderDoesNotHideAMalfunctionWithTheSameNumber() {
        val broken = calm(now).with(ReminderStatusResponse(ReminderType.toBitmask(ReminderType.SITE_CHANGE_REMINDER)), now = now)
            .with(MalfunctionBitmaskStatusResponse(BigInteger.valueOf(4)), now = now)
        assertEquals("Malfunction", homeAlerts(broken, now, null).seriousWords)
    }

    @Test
    fun theHomePageAsksForAllItCounts() {
        val names = homeCommands(ApiVersion(2, 5)).map { it.javaClass.simpleName }
        assertEquals("the clock first, it puts the other times right", "TimeSinceResetRequest", names.first())
        for (kind in listOf("Alert", "Alarm", "CGMAlert", "Malfunction", "Reminder")) assertTrue(kind, "${kind}StatusRequest" in names)
        assertTrue("HighestAamRequest" in names)
        assertFalse("an older pump answers this with an error, and that stood here as a pump error", "ActiveAamBitsRequest" in names)
        assertTrue("ActiveAamBitsRequest" in homeCommands(ApiVersion(3, 5)).map { it.javaClass.simpleName })
        assertFalse("ApiVersionRequest" in names)
        assertTrue("ApiVersionRequest" in homeCommands(ApiVersion(2, 1), knowsVersion = false).map { it.javaClass.simpleName })
    }

    // --- Questions ----------------------------------------------------------------------------------------------------------

    private fun mode(q: PumpQuestion) = (q.request as SetModesRequest).command

    @Test
    fun eachQuestionSendsWhatItSays() {
        assertEquals(ModeCommand.SLEEP_MODE_ON, mode(sleepQuestion(UserMode.NONE)))
        assertEquals("Turn on sleep?", sleepQuestion(UserMode.NONE).title)
        assertEquals(ModeCommand.SLEEP_MODE_OFF, mode(sleepQuestion(UserMode.SLEEP)))
        assertEquals("Turn off sleep?", sleepQuestion(UserMode.SLEEP).title)
        assertEquals(ModeCommand.EXERCISE_MODE_ON, mode(exerciseQuestion(UserMode.NONE)))
        assertEquals(ModeCommand.EXERCISE_MODE_OFF, mode(exerciseQuestion(UserMode.EXERCISE)))
        assertTrue(insulinQuestion(BasalStatus.PUMP_SUSPENDED).request is ResumePumpingRequest)
        assertTrue(insulinQuestion(BasalStatus.ON).request is SuspendPumpingRequest)
        assertTrue(insulinQuestion(BasalStatus.BASALIQ_SUSPENDED).request is SuspendPumpingRequest)
    }

    @Test
    fun nothingCanBeSentWhileTheStateIsNotKnownOrTheOtherModeRuns() {
        for (q in listOf(
            sleepQuestion(null), sleepQuestion(UserMode.UNKNOWN), sleepQuestion(UserMode.EXERCISE),
            exerciseQuestion(null), exerciseQuestion(UserMode.UNKNOWN), exerciseQuestion(UserMode.SLEEP),
            insulinQuestion(null), insulinQuestion(BasalStatus.UNKNOWN),
        )) {
            assertNull(q.request)
            assertFalse(q.title.contains("null"))
        }
        assertEquals("Exercise is on", sleepQuestion(UserMode.EXERCISE).title)
    }

    // --- Waiting --------------------------------------------------------------------------------------------------------------

    @Test
    fun waiting() {
        val heard = now.minusSeconds(240)
        fun text(w: Waiting, link: PumpLink = PumpLink.RECONNECTING, own: Boolean = false, last: Instant? = heard) = waitingText(w, link, own, last, null, now)
        assertEquals("Reconnecting", text(Waiting.RECONNECTING).title)
        assertEquals("Last heard 4 min ago", text(Waiting.RECONNECTING).text)
        assertEquals(WaitingAction.OPEN_PHONE, text(Waiting.RECONNECTING).action)
        assertEquals("The phone does not answer", text(Waiting.PHONE, PumpLink.NO_PHONE).title)
        assertEquals("a phone that is silent says more than what was waited for", "The phone does not answer", text(Waiting.PUMP, PumpLink.NO_PHONE).title)
        assertEquals("Looking for the pump", text(Waiting.RECONNECTING, last = null).title)
        assertEquals("The pump link is off", text(Waiting.PHONE, PumpLink.OFF, own = true).title)
        assertEquals(WaitingAction.TURN_ON, text(Waiting.PHONE, PumpLink.OFF, own = true).action)
        assertFalse(text(Waiting.PAIRING_NEEDED).trying)
        val trouble = waitingText(Waiting.PUMP, PumpLink.RECONNECTING, false, heard, null, now, error = "Another app is connected to the pump.")
        assertEquals("Another app is connected to the pump.", trouble.text)
        assertFalse("it is not a matter of time", trouble.trying)
        for (w in Waiting.values()) {
            assertTrue("no phone to open when the watch holds the link", text(w, own = true).action != WaitingAction.OPEN_PHONE)
            assertTrue("the watch cannot stop the phone's link", text(w).action != WaitingAction.STOP)
        }
    }
}
