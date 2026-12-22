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
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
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
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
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
        fun flag(link: PumpLink = on, error: String? = null, basal: BasalStatus? = BasalStatus.ON, alerts: Int? = 0, mode: UserMode? = UserMode.NONE) =
            homeFlag(link, error, basal, alerts, mode)?.words
        assertNull(flag())
        assertNull("not known is nothing to say", flag(basal = null, alerts = null, mode = null))
        assertEquals("No phone link", flag(PumpLink.NO_PHONE, "x", BasalStatus.PUMP_SUSPENDED, 3))
        assertEquals("Pump error", flag(error = "x", basal = BasalStatus.PUMP_SUSPENDED))
        assertEquals("Insulin stopped", flag(basal = BasalStatus.PUMP_SUSPENDED, alerts = 2))
        assertEquals("1 alert", flag(alerts = 1, mode = UserMode.SLEEP))
        assertEquals("2 alerts", flag(alerts = 2))
        assertEquals("Temp rate", flag(basal = BasalStatus.ZERO_TEMP_RATE, mode = UserMode.SLEEP))
        assertEquals("Sleep", flag(mode = UserMode.SLEEP))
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

    private fun pumpClock(at: Instant) = LocalDateTime.ofInstant(at, ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun bolus(units: Double, at: Long, status: Int = 3) = LastBolusStatusResponse(1, 7, at, (units * 1000).toLong(), status, 0, 1, 0, byteArrayOf(0, 0))

    @Test
    fun lastBolus() {
        assertEquals(RowText("4.10", "u", "2 h ago", WxTone.ACCENT), lastBolusText(bolus(4.1, pumpClock(now.minusSeconds(7200))), now))
        assertEquals(RowText("1.20", "u", "Stopped early, 10 min ago", WxTone.WARNING), lastBolusText(bolus(1.2, pumpClock(now.minusSeconds(600)), status = 0), now))
        assertEquals("None", lastBolusText(bolus(0.0, 0), now).value)
        assertEquals("--", lastBolusText(null, now).value)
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

    @Test
    fun alertsAreOnlyNoneAfterThePumpHasSaidSo() {
        assertNull(alertCount(null))
        assertNull(alertCount(NotificationBundle()))
        val half = NotificationBundle().add(AlertStatusResponse(BigInteger.ZERO))
        assertNull("alarms are still missing", alertCount(half))
        assertEquals(0, alertCount(half.add(AlarmStatusResponse(BigInteger.ZERO))))
        assertEquals("--", alertsText(null).value)
        assertEquals("None", alertsText(0).value)
        assertEquals(RowText("2", note = "Tap to read", tone = WxTone.WARNING), alertsText(2))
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
        for (w in Waiting.values()) {
            assertTrue("no phone to open when the watch holds the link", text(w, own = true).action != WaitingAction.OPEN_PHONE)
            assertTrue("the watch cannot stop the phone's link", text(w).action != WaitingAction.STOP)
        }
    }
}
