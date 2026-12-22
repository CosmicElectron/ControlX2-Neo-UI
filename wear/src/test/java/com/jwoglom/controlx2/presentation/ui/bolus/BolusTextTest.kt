package com.jwoglom.controlx2.presentation.ui.bolus

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.bolus.BolusAnswers
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusProblem
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.planBolus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BolusTextTest {
    private val now: Instant = Instant.parse("2026-12-22T04:00:00Z")
    private fun snapshot(cgm: Int = 182, left: Int = 142) = BolusCalcDataSnapshotResponse(false, cgm, 850, left, 110, 36, true, 10_000, 10_000, 0, false, false, true)
    private fun answers(s: BolusCalcDataSnapshotResponse) = BolusAnswers(s, LastBGResponse(0, 0, 0), TimeSinceResetResponse(1000, 1000))
    private fun plan(input: BolusInput, s: BolusCalcDataSnapshotResponse = snapshot(), declined: Set<CorrectionKind> = emptySet()) =
        planBolus(input, GlucoseUnit.MMOL, answers(s), declined, openGate)!!

    @Test
    fun theLineUnderTheDose() {
        fun line(input: BolusInput, declined: Set<CorrectionKind> = emptySet()) = plan(input, declined = declined).let { doseLine(it, it.problem, snapshot(), PumpLink.CONNECTED) }
        assertEquals(Words("Calculated"), line(BolusInput(carbs = "45")))
        assertEquals(Words("Your own dose"), line(BolusInput(units = "4.1", carbs = "45")))
        assertEquals("what the user has left out is said", Words("Without correction"), line(BolusInput(carbs = "45"), setOf(CorrectionKind.MORE)))
        val low = snapshot(cgm = 61)
        val ignored = plan(BolusInput(carbs = "60"), low, setOf(CorrectionKind.LESS))
        assertEquals("against a low it is a warning", Words("Without correction", WxTone.WARNING), doseLine(ignored, ignored.problem, low, PumpLink.CONNECTED))
        assertEquals("Glucose is below target", warning(BolusOrder.from(ignored, answers(low))!!, null, ignored.ignoresLow))
        assertEquals(Words("Must be below 10 u", WxTone.WARNING), line(BolusInput(units = "10")))
        assertEquals(Words("Asking the pump"), doseLine(null, BolusProblem.WAITING_FOR_PUMP, null, PumpLink.CONNECTED))
        // WBL-D12: a missing phone is not a missing pump.
        assertEquals("Pump out of reach", doseLine(null, BolusProblem.NOT_CONNECTED, null, PumpLink.RECONNECTING).text)
        assertEquals("No phone link", doseLine(null, BolusProblem.NOT_CONNECTED, null, PumpLink.NO_PHONE).text)
    }

    @Test
    fun withoutAPlanTheOuterReasonIsTold() {
        assertEquals(BolusProblem.NOT_CONNECTED, BolusGate(connected = false, deliveryActions = true).problemWithoutPlan())
        assertEquals(BolusProblem.WAITING_FOR_PUMP, openGate.problemWithoutPlan())
    }

    @Test
    fun aGlucoseSaysWhereItIsFromAndHowOld() {
        fun sensor(minutes: Long?) = glucoseCell(BolusGlucose.Sensor(130), GlucoseUnit.MMOL, minutes?.let { now.minusSeconds(it * 60 + 5) }, now)
        assertEquals(Cell("7.2", null, "Sensor 2 min"), sensor(2))
        assertEquals("Sensor now", sensor(0).about)
        assertEquals("a time that has not come yet is not now", "Time unclear", sensor(-60).about)
        assertEquals("10 min ago", sensor(10).about)
        assertEquals(Cell("7.2", null, "Old, 26 min", WxTone.WARNING), sensor(26))
        assertEquals("Old, 3 h", sensor(190).about)
        assertEquals("the age of another reading is not told", "Sensor", sensor(null).about)
        assertEquals("Set by you", glucoseCell(BolusGlucose.ByHand(223), GlucoseUnit.MMOL, now, now).about)
        assertEquals("Earlier 8 min", glucoseCell(BolusGlucose.Earlier(130, now.minusSeconds(500)), GlucoseUnit.MMOL, now, now).about)
        assertEquals("the pump's own number says so", Cell("130", null, "in mg/dL"), glucoseCell(BolusGlucose.Sensor(130), null, now, now))
        assertEquals("No glucose", glucoseCell(null, GlucoseUnit.MMOL, now, now).about)
        assertEquals("not said before the pump has answered", "Glucose", glucoseCell(null, GlucoseUnit.MMOL, now, now, asking = true).about)
    }

    @Test
    fun theQuestionNamesWhatMatters() {
        fun order(input: BolusInput, s: BolusCalcDataSnapshotResponse = snapshot()) = BolusOrder.from(plan(input, s), answers(s))!!
        val meal = order(BolusInput(carbs = "45"))
        assertEquals(listOf(Fact("Carbs", "45 g"), Fact("Glucose", "10.1, sensor"), Fact("On board", "0.85 u")), facts(meal, GlucoseUnit.MMOL))
        assertNull(warning(meal, null))
        val own = order(BolusInput(units = "4.1", glucose = "12.4"))
        assertEquals(listOf(Fact("Glucose", "12.4, by you"), Fact("On board", "0.85 u")), facts(own, GlucoseUnit.MMOL))
        assertEquals("Calculated is 5.65 u", warning(own, 5.65))
        assertNull("the same number needs no remark", warning(own, 4.1))
        assertEquals("Only 3 u left in the pump", warning(order(BolusInput(carbs = "45"), snapshot(left = 3)), 9.0))
    }

    @Test
    fun theHomePageSaysWhatTheBolusIsDoing() {
        val order = BolusOrder.from(plan(BolusInput(units = "4.1")), answers(snapshot()))!!
        fun text(stage: BolusStage) = homeBolus(stage)?.text
        fun ended(outcome: BolusOutcome) = BolusStage.Finished(order, 77, outcome)
        assertNull(text(BolusStage.Editing))
        assertEquals("Waiting 4.10 u", text(BolusStage.Sending(order, 77, needsApproval = true, approved = false, since = now)))
        assertEquals("Delivering 4.10 u", text(BolusStage.Running(order, 77, BolusPhase.DELIVERING, now)))
        assertEquals("Stopping 4.10 u", text(BolusStage.Stopping(order, 77, now)))
        assertEquals("the pump's own figure", "Stopped at 1.20 u", text(ended(BolusOutcome.StoppedEarly(1.2, null))))
        assertEquals("Bolus not given", text(ended(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED))))
        assertEquals("Check the bolus", text(ended(BolusOutcome.Unknown(false))))
        for (stage in listOf(ended(BolusOutcome.Delivered(24.95)), ended(BolusOutcome.StoppedEarly(24.95, null)))) assertTrue(text(stage)!!.length <= 18)
    }
}
