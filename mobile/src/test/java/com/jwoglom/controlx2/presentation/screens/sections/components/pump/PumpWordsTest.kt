package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest.ModeCommand
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingResumedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import com.jwoglom.controlx2.shared.pump.durationWords
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.pump.tempRateNow
import com.jwoglom.controlx2.shared.pump.leftWords

/** The Pump tab may never look surer than the pump. */
class PumpWordsTest {
    private val sydney = ZoneId.of("Australia/Sydney")

    /** 3:30 pm on 2 March 2026 in Sydney. */
    private val now = LocalDateTime.of(2026, 3, 2, 15, 30).atZone(sydney).toInstant()

    /** The pump counts seconds on its own clock face. */
    private fun pumpSeconds(at: LocalDateTime) = at.toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun basal(profile: Long, current: Long) = CurrentBasalStatusResponse(profile, current, 0)

    // --- Running, zero, stopped, unknown ---

    @Test
    fun running() {
        val p = pumpNow(BasalStatus.CONTROLIQ_INCREASED, basal(620, 850), "0.85u")
        assertEquals("Insulin is running", p.title)
        assertEquals("0.85", p.rate)
        assertEquals("Raised by Control-IQ", p.shape)
        assertEquals("0.62", p.profileRate)
        assertNull("the same rate is not said twice", pumpNow(BasalStatus.ON, basal(850, 850), null).profileRate)
    }

    @Test
    fun aRateOfZeroIsNotCalledRunning() {
        for (s in listOf(BasalStatus.ZERO, BasalStatus.ZERO_TEMP_RATE, BasalStatus.BASALIQ_SUSPENDED)) {
            assertEquals(Insulin.NONE_NOW, pumpNow(s, basal(850, 0), null).insulin)
        }
        val lowered = pumpNow(BasalStatus.CONTROLIQ_REDUCED, basal(850, 0), null)
        assertEquals("No basal right now", lowered.title)
        assertEquals("Lowered by Control-IQ", lowered.shape)
    }

    @Test
    fun stoppedSaysSoAndNoRate() {
        val p = pumpNow(BasalStatus.PUMP_SUSPENDED, basal(850, 0), "0.00u")
        assertEquals(Insulin.STOPPED, p.insulin)
        assertNull(p.rate)
    }

    @Test
    fun unknownIsNeverRunning() {
        for (s in listOf(null, BasalStatus.UNKNOWN)) {
            assertEquals(Insulin.UNKNOWN, pumpNow(s, basal(850, 850), null).insulin)
            assertEquals("Nothing heard from the pump yet", pumpNow(s, null, null).title)
            assertEquals("Basal", pumpNow(s, null, "0.85u").title)
        }
    }

    @Test
    fun anOldAnswerIsToldAsPast() {
        assertEquals("Insulin was running", pumpNow(BasalStatus.ON, basal(850, 850), null).titleFor(live = false))
        assertEquals("Insulin was stopped", pumpNow(BasalStatus.PUMP_SUSPENDED, null, null).titleFor(live = false))
        assertEquals("There was no basal", pumpNow(BasalStatus.ZERO, basal(850, 0), null).titleFor(live = false))
        assertEquals("Nothing heard from the pump yet", pumpNow(null, null, null).titleFor(live = false))
        assertEquals("Insulin is running", pumpNow(BasalStatus.ON, basal(850, 850), null).titleFor(live = true))
    }

    // --- Since when ---

    private fun stop(at: LocalDateTime, seq: Long) = HistoryLogItem(PumpingSuspendedHistoryLog(pumpSeconds(at), seq, 0, 0, 0, 0))

    @Test
    fun stoppedSinceIsOnlySaidWithACompleteHistory() {
        val at = LocalDateTime.of(2026, 3, 2, 15, 5)
        assertEquals(at.atZone(sydney).toInstant(), stoppedSince(stop(at, 100), 105, 105, sydney))
        assertNull("records are missing at the end", stoppedSince(stop(at, 100), 105, 106, sydney))
        assertNull(stoppedSince(stop(at, 100), 105, null, sydney))
        assertNull(stoppedSince(null, 105, 105, sydney))
        val started = HistoryLogItem(PumpingResumedHistoryLog(pumpSeconds(at), 100, 0, 0))
        assertNull("the newest record says it was started again", stoppedSince(started, 105, 105, sydney))
    }

    // --- Temp rate ---

    private fun temp(start: LocalDateTime, minutes: Long, percent: Int = 120) =
        tempRateNow(true, TempRateResponse(true, percent, pumpSeconds(start), minutes * 60), now, sydney)!!

    @Test
    fun timeLeftIsWorkedOutFromThePumpsStart() {
        val t = temp(LocalDateTime.of(2026, 3, 2, 15, 0), 90)
        assertEquals("1 h left", t.leftWords())
        assertEquals("4:30 pm", clockWords(t.end, now, sydney))
        assertEquals(1f / 3, t.over!!, 0.001f)
    }

    @Test
    fun aTempRateAtItsEnd() {
        assertEquals("less than a minute left", temp(LocalDateTime.of(2026, 3, 2, 15, 0, 30), 30).leftWords())
        assertEquals("ending now", temp(LocalDateTime.of(2026, 3, 2, 14, 58), 30).leftWords())
    }

    @Test
    fun clocksThatDoNotFitGiveNoTimeLeft() {
        for (start in listOf(LocalDateTime.of(2026, 3, 2, 17, 0), LocalDateTime.of(2026, 3, 2, 9, 0))) {
            val t = temp(start, 60)
            assertNull(t.left)
            assertNull(t.over)
            assertEquals("set for 1 h", t.leftWords())
        }
    }

    @Test
    fun noTempRate() {
        assertNull(tempRateNow(false, TempRateResponse(false, 0, 0, 0), now, sydney))
        assertNull(tempRateNow(null, null, now, sydney))
        assertEquals("Temp rate", tempRateText(false, null).title)
        assertFalse("not known yet, so not offered", tempRateText(null, null).possible)
        assertEquals("120 %, 1 h left", tempRateText(true, temp(LocalDateTime.of(2026, 3, 2, 15, 0), 90)).subtitle)
    }

    // --- Times ---

    @Test
    fun clock() {
        fun at(d: Int, h: Int, m: Int) = clockWords(LocalDateTime.of(2026, 3, d, h, m).atZone(sydney).toInstant(), now, sydney)
        assertEquals("12:05 am", at(2, 0, 5))
        assertEquals("12:00 pm", at(2, 12, 0))
        assertEquals("tomorrow at 9:00 am", at(3, 9, 0))
        assertEquals("yesterday at 11:59 pm", at(1, 23, 59))
        assertEquals("Thursday at 3:30 pm", at(5, 15, 30))
        assertEquals("20 Mar at 3:30 pm", at(20, 15, 30))
    }

    @Test
    fun durations() {
        assertEquals("30 min", durationWords(30))
        assertEquals("2 h", durationWords(120))
        assertEquals("1 h 30 min", durationWords(90))
    }

    // --- Stopping, exercise and sleep ---

    @Test
    fun insulinIsNotStoppedBlindly() {
        assertFalse(stopInsulinText(Insulin.UNKNOWN).possible)
        assertTrue(stopInsulinText(Insulin.RUNNING).possible)
        assertTrue(stopInsulinText(Insulin.NONE_NOW).possible)
    }

    @Test
    fun modesTurnOnFromNoneAndOffFromThemselves() {
        fun text(m: PumpMode, now: UserMode?, ciq: Boolean? = true) = modeText(m, now, ciq)
        assertTrue(text(PumpMode.EXERCISE, UserMode.NONE).possible)
        assertTrue(text(PumpMode.EXERCISE, UserMode.EXERCISE).let { it.possible && it.on })
        assertEquals("Sleep is on. Turn that off first", text(PumpMode.EXERCISE, UserMode.SLEEP).subtitle)
        assertFalse(text(PumpMode.EXERCISE, UserMode.SLEEP).possible)
        assertEquals("not known is not the same as another mode", "The pump has not said yet if this is on", text(PumpMode.SLEEP, null).subtitle)
        assertFalse(text(PumpMode.SLEEP, UserMode.UNKNOWN).possible)
        assertEquals("Needs Control-IQ, which is off", text(PumpMode.SLEEP, UserMode.NONE, false).subtitle)
    }

    @Test
    fun modeCommands() {
        assertEquals(ModeCommand.EXERCISE_MODE_ON, PumpMode.EXERCISE.command(true))
        assertEquals(ModeCommand.EXERCISE_MODE_OFF, PumpMode.EXERCISE.command(false))
        assertEquals(ModeCommand.SLEEP_MODE_ON, PumpMode.SLEEP.command(true))
        assertEquals(ModeCommand.SLEEP_MODE_OFF, PumpMode.SLEEP.command(false))
    }

    @Test
    fun insulinStartsOnlyWithNoCartridgeChangeOpen() {
        for (state in LoadStatusResponse.LoadState.values()) for (active in listOf(true, false)) {
            val may = startCheck(LoadStatusResponse(active, state, 0)).mayStart
            assertEquals("$state active=$active", state == LoadStatusResponse.LoadState.PRIME_CANNULA && !active, may)
        }
    }

    // --- On a t:slim X2 ---

    @Test
    fun theWayOnThePump() {
        assertEquals("Stop insulin: Options, then Stop Insulin", pumpPlaces(false).first().spoken)
        assertEquals("Start insulin: Options, then Resume Insulin", pumpPlaces(true).first().spoken)
        assertEquals("Temp rate: Options, then Activity, then Temp Rate", pumpPlaces(false)[1].spoken)
    }

    // --- Rows ---

    @Test
    fun settingsRows() {
        assertEquals("On, 62 kg", controlIqText(true, 62, "kg"))
        assertEquals("On", controlIqText(true, 0, "kg"))
        assertEquals("Off", controlIqText(false, 62, "kg"))
        assertEquals("Max bolus 15 u, max basal 2.5 u/h", limitsText(15000, 2500))
        assertEquals("Max basal 3 u/h", limitsText(null, 3000))
        assertEquals("Largest bolus and basal rate", limitsText(null, null))
        assertEquals("142+ u left", cartridgeText(142, true))
        assertEquals("Empty", cartridgeText(0, false))
        assertEquals("No sensor running", sensorRowText(CGMSessionState.STOPPED, null, "OK", now))
        assertEquals("Day 3, 7 d left of 10", sensorRowText(CGMSessionState.ACTIVE, now.minusSeconds((2 * 24 + 5) * 3600L), "OK", now))
    }

    @Test
    fun theActiveProfileIsNamed() {
        assertEquals("Basal rates, carb ratios and targets", profileText(null))
        assertEquals("Basal rates, carb ratios and targets", profileText(IDPManager()))
        val m = IDPManager()
            .processMessage(ProfileStatusResponse(2, 1, 0, -1, -1, -1, -1, 0))
            .processMessage(IDPSettingsResponse(0, "Sick days", 0, 300, 15000, true))
            .processMessage(IDPSettingsResponse(1, "Weekday", 0, 300, 15000, true))
        assertEquals("Weekday is active", profileText(m))
    }

    @Test
    fun quickBolusIsWordedForThePumpsButton() {
        assertEquals("Off", quickBolusText(PumpGlobalsResponse(0, 500, 2000, 0, 0, 3, 2, 2, 3, 1, 0, 2)))
        assertEquals("On, 0.5 units per press", quickBolusText(PumpGlobalsResponse(1, 500, 2000, 0, 0, 3, 2, 2, 3, 1, 0, 2)))
        assertEquals("On, 1 unit per press", quickBolusText(PumpGlobalsResponse(1, 1000, 2000, 0, 0, 3, 2, 2, 3, 1, 0, 2)))
        assertEquals("On, 10 grams of carbs per press", quickBolusText(PumpGlobalsResponse(1, 1000, 10000, 1, 0, 3, 2, 2, 3, 1, 0, 2)))
        assertEquals("A bolus with the pump's own button", quickBolusText(null))
    }
}
