package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse.NackReason
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BolusWordsTest {
    private fun snapshot(cgm: Int = 126, iob: Long = 0) = BolusCalcDataSnapshotResponse(false, cgm, iob, 180, 110, 36, true, 10_000, 10_000, 0, false, false, true)
    private fun plan(s: BolusCalcDataSnapshotResponse, input: BolusInput, declined: Set<CorrectionKind> = emptySet()) =
        planBolus(input, GlucoseUnit.MMOL, BolusAnswers(s, LastBGResponse(0, 0, 0), TimeSinceResetResponse(1, 1)), declined, BolusGate(true, true))!!

    @Test
    fun numbers() {
        assertEquals("4.10", unitsText(4.1))
        assertEquals("4.10 units", unitsWords(4.1))
        assertEquals("1.00 unit", unitsWords(1.0))
        assertEquals("0.05 units", unitsWords(0.05))
        assertEquals("+0.44", signedUnits(0.44))
        assertEquals("−1.50", signedUnits(-1.5))
        assertEquals("10", shortNumber(10.0))
        assertEquals("7.5", shortNumber(7.5))
    }

    @Test
    fun everyProblemHasWordsInTheUsersUnit() {
        for (p in BolusProblem.values()) {
            val words = p.words(snapshot(), GlucoseUnit.MMOL)
            assertTrue(p.name, words.length > 10)
            assertFalse(p.name, words.contains("mg/dL") || words.contains("_"))
        }
        assertTrue(BolusProblem.GLUCOSE_UNREADABLE.words(null, GlucoseUnit.MMOL).contains("1.1 and 33.3 mmol/L"))
        assertTrue(BolusProblem.GLUCOSE_UNREADABLE.words(null, GlucoseUnit.MGDL).contains("20 and 600 mg/dL"))
        assertTrue(BolusProblem.TOO_LARGE.words(snapshot(), GlucoseUnit.MMOL).contains("10 units"))
        assertTrue(BolusProblem.TOO_SMALL.words(null, GlucoseUnit.MMOL).contains("0.05"))
    }

    @Test
    fun everyRefusalHasWords() {
        for (r in NackReason.values().toList() + null) assertTrue(BolusPermission.Refused(r).words().endsWith("."))
    }

    @Test
    fun theSumAddsUp() {
        val s = snapshot(cgm = 182, iob = 850)
        val p = plan(s, BolusInput(carbs = "45"))
        assertEquals(
            listOf(
                BolusLine("Carbs", "45 g, 1 u for 10 g", 4.5, true),
                BolusLine("Glucose", "10.1, target 6.1", 2.0, true),
                BolusLine("Insulin on board", "still working", -0.85, true),
            ),
            bolusLines(p, s, GlucoseUnit.MMOL),
        )
        assertEquals(p.units, bolusLines(p, s, GlucoseUnit.MMOL).filter { it.counts }.sumOf { it.units }, 0.001)
    }

    @Test
    fun whatIsLeftOutIsMarked() {
        val s = snapshot(cgm = 182, iob = 850)
        val declined = plan(s, BolusInput(carbs = "45"), setOf(CorrectionKind.MORE))
        assertEquals(listOf(true, false, false), bolusLines(declined, s, GlucoseUnit.MMOL).map { it.counts })
        assertNull("the user knows, they switched it off", bolusNote(declined, s))

        val covered = snapshot(cgm = 182, iob = 3000)
        assertEquals("Insulin on board already covers the correction, so none is added.", bolusNote(plan(covered, BolusInput(carbs = "45")), covered))
        val blind = snapshot(cgm = 0, iob = 850)
        assertEquals("Without a glucose there is no correction, and insulin on board is not taken off.", bolusNote(plan(blind, BolusInput(carbs = "45")), blind))
    }

    @Test
    fun goingAgainstALowIsSaid() {
        val low = snapshot(cgm = 74)
        val p = plan(low, BolusInput(carbs = "45"), setOf(CorrectionKind.LESS))
        assertEquals("Your glucose is below target. This dose does not allow for that.", bolusNote(p, low))
    }

    @Test
    fun outcomes() {
        assertEquals("4.10 units delivered", BolusOutcome.Delivered(4.1).title())
        val early = BolusOutcome.StoppedEarly(1.35, BolusStatus.STOPPED_USER_TERMINATED)
        assertEquals("Stopped at 1.35 units", early.title())
        assertEquals("4.10 units were asked for. It was stopped on the pump.", early.text(4.1))
        assertEquals("Stopped, nothing delivered", BolusOutcome.StoppedEarly(0.0, null).title())
        assertEquals("No insulin was delivered.", BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED).text(4.1))
        assertFalse("never claims to know", BolusOutcome.Unknown(stopped = false).text(4.1)!!.contains("No insulin"))
    }
}
