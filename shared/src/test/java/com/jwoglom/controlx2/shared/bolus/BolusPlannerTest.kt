package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Made-up profile: target 110 mg/dL (6.1 mmol/L), 1 u per 36 mg/dL (2.0 mmol/L), 1 u per 10 g, largest bolus 10 u.
 * The numbers in the comments are the ones the old screen gave for the same input.
 */
class BolusPlannerTest {
    private val singapore = ZoneId.of("Asia/Singapore")
    private val now = Instant.parse("2026-12-22T04:00:00Z") // noon in Singapore
    private val open = BolusGate(connected = true, deliveryActions = true)

    private fun snapshot(
        cgm: Int = 126, iob: Double = 0.0, target: Int = 110, isf: Int = 36, carbs: Boolean = true, ratio: Long = 10_000,
        max: Int = 10_000, autopop: Boolean = true,
    ) = BolusCalcDataSnapshotResponse(
        false, cgm, (iob * 1000).toLong(), 180, target, isf, carbs, ratio, max, 0, false, false, autopop,
    )

    /** What the pump sends for a glucose typed this long ago: its own clock face, as if that were UTC. */
    private fun entered(mgdl: Int, ago: Duration, zone: ZoneId = singapore): LastBGResponse {
        val clockFace = LocalDateTime.ofInstant(now.minus(ago), zone).toInstant(ZoneOffset.UTC)
        return LastBGResponse(Dates.fromInstantToJan12008EpochSeconds(clockFace), mgdl, 0)
    }

    private val noEntry = LastBGResponse(0, 0, 0)

    private fun plan(
        units: String = "", carbs: String = "", glucose: String = "", snapshot: BolusCalcDataSnapshotResponse = snapshot(),
        last: LastBGResponse = noEntry, declined: Set<CorrectionKind> = emptySet(), gate: BolusGate = open,
        unit: GlucoseUnit = GlucoseUnit.MMOL, zone: ZoneId = singapore,
    ) = planBolus(BolusInput(units, carbs, glucose), unit, BolusAnswers(snapshot, last, TimeSinceResetResponse(1000, 1000)), declined, gate, now, zone)!!

    // --- Glucose ----------------------------------------------------------------------------------------------------------

    @Test
    fun anUntouchedGlucoseIsTheSensorsExactValue() {
        val p = plan(carbs = "50")
        assertEquals(BolusGlucose.Sensor(126), p.glucose)
        assertEquals("not converted there and back: 7.0 would come back as 126, 7.1 as 127", 126, p.parameters.glucoseMgdl)
        assertEquals(128, plan(snapshot = snapshot(cgm = 128)).parameters.glucoseMgdl)
        assertEquals(5.44, p.units, 0.0)
    }

    @Test
    fun aTypedGlucoseIsUsedNotReplacedByTheSensor() {
        // BOL-D1: 7.2 and 12 used to spring back to the sensor's 7.0, so 0.44 u was suggested for both
        val twelve = plan(glucose = "12")
        assertEquals(BolusGlucose.ByHand(216), twelve.glucose)
        assertEquals(2.94, twelve.units, 0.0)
        assertEquals(0.56, plan(glucose = "7.2").units, 0.0)
        assertEquals("a comma is a decimal point too", 0.56, plan(glucose = "7,2").units, 0.0)
        assertEquals("half typed: 7. is 7.0", plan(glucose = "7").units, plan(glucose = "7.").units, 0.0)
    }

    @Test
    fun aTypedGlucoseIsUsedWithoutASensorToo() {
        // BOL-D1: "12.0" and "8.0" were shown as entered, and left out of the dose. A low of 3 mmol/L gave the full 5.00 u.
        val none = snapshot(cgm = 0)
        assertEquals(3.14, plan(glucose = "12.4", snapshot = none).units, 0.0)
        assertEquals(3.44, plan(carbs = "50", glucose = "3", snapshot = none).units, 0.0)
        assertNull(plan(carbs = "50", snapshot = none).glucose)
    }

    @Test
    fun aBlankGlucoseMeansNotTyped() {
        // BOL-D8: in mg/dL a cleared box counted as 0 mg/dL and took 3 u off the dose
        assertEquals(5.44, plan(carbs = "50", glucose = "", unit = GlucoseUnit.MGDL).units, 0.0)
        assertEquals(5.44, plan(carbs = "50", glucose = " ").units, 0.0)
    }

    @Test
    fun aGlucoseThatCannotBeRightStopsTheDose() {
        // BOL-D8: ".0" counted as 0 mg/dL
        for (text in listOf("0", ".0", "0.5", "40", "120400.0", ".", "7.2.2")) {
            assertEquals(text, BolusProblem.GLUCOSE_UNREADABLE, plan(carbs = "50", glucose = text).problem)
        }
        assertEquals("mmol/L typed by someone set to mg/dL", BolusProblem.GLUCOSE_UNREADABLE, plan(glucose = "7", unit = GlucoseUnit.MGDL).problem)
        assertNull(plan(carbs = "50", glucose = "1.1").problem?.takeIf { it == BolusProblem.GLUCOSE_UNREADABLE })
        assertNull(plan(carbs = "5", glucose = "216", unit = GlucoseUnit.MGDL).problem)
    }

    @Test
    fun anOldEntryDoesNotCount() {
        // BOL-D7: the pump's clock face was compared with UTC, so in Singapore a breakfast value still counted at lunch
        val none = snapshot(cgm = 0)
        assertNull(plan(snapshot = none, last = entered(270, Duration.ofHours(4))).glucose)
        assertNull(plan(snapshot = none, last = entered(270, Duration.ofMinutes(15))).glucose)
        assertNull("eight hours exactly is the trap", plan(snapshot = none, last = entered(270, Duration.ofHours(8))).glucose)
    }

    @Test
    fun aRecentEntryCountsInEveryTimeZone() {
        val none = snapshot(cgm = 0)
        for (zone in listOf("Asia/Singapore", "Australia/Sydney", "UTC", "America/New_York").map { ZoneId.of(it) }) {
            val p = plan(snapshot = none, last = entered(270, Duration.ofMinutes(10), zone), zone = zone)
            assertEquals(zone.id, BolusGlucose.Earlier(270, now.minus(Duration.ofMinutes(10))), p.glucose)
            assertEquals(zone.id, 4.44, p.units, 0.0)
        }
        assertEquals("the pump's clock may run a little ahead", 270, plan(snapshot = none, last = entered(270, Duration.ofMinutes(-3))).glucose?.mgdl)
    }

    @Test
    fun anEntryTheCalculatorDoesNotTakeIsNoFaultOfTheProfile() {
        // 25 mmol/L from five minutes ago: "The profile on the pump has no usable target", and 0.00 u for 50 g
        for (mgdl in listOf(450, 401, 39, 20)) {
            val plan = plan(carbs = "50", snapshot = snapshot(cgm = 0), last = entered(mgdl, ago = Duration.ofMinutes(5)))
            assertNull("$mgdl", plan.problem)
            assertNull(plan.glucose)
            assertEquals(5.0, plan.units, 0.0)
        }
        assertTrue(plan(carbs = "50", snapshot = snapshot(cgm = 0), last = entered(400, ago = Duration.ofMinutes(5))).glucose is BolusGlucose.Earlier)
    }

    @Test
    fun theSensorWinsOverAnEntryAndTypingOverBoth() {
        val last = entered(270, Duration.ofMinutes(5))
        assertEquals(BolusGlucose.Sensor(126), plan(last = last).glucose)
        assertEquals(BolusGlucose.ByHand(216), plan(last = last, glucose = "12").glucose)
        assertEquals("the pump does not offer this reading for a dose", BolusGlucose.Earlier(270, now.minus(Duration.ofMinutes(5))), plan(snapshot = snapshot(autopop = false), last = last).glucose)
    }

    // --- Dose ----------------------------------------------------------------------------------------------------------------

    @Test
    fun aTypedDoseReplacesTheCalculationAndClearingItBringsItBack() {
        val typed = plan(units = "3.5", carbs = "50")
        assertEquals(3.5, typed.units, 0.0)
        assertTrue(typed.isTyped)
        assertEquals("still shown beside it", 5.44, typed.calculated.total, 0.0)
        assertEquals("the carbs go into the record all the same", 50, typed.parameters.carbsGrams)

        val cleared = plan(units = "", carbs = "50")
        assertEquals(5.44, cleared.units, 0.0)
        assertFalse(cleared.isTyped)
    }

    @Test
    fun aDoseThatCannotBeReadIsNotReplacedByTheCalculation() {
        assertEquals(BolusProblem.UNITS_UNREADABLE, plan(units = ".", carbs = "50").problem)
        assertEquals("BOL-T1", 1.5, plan(units = "1,5").units, 0.0)
        assertEquals(BolusProblem.CARBS_UNREADABLE, plan(carbs = "99999999999").problem)
    }

    @Test
    fun aPointInTheCarbsNeverMakesThemTenTimesAsMany() {
        // The field dropped the point, and 12.5 g became 125 g. The pump takes whole grams, so they are rounded.
        assertEquals(Typed.Value(13), readCarbs("12.5"))
        assertEquals(Typed.Value(13), readCarbs("12,5"))
        assertEquals(Typed.Value(12), readCarbs("12.4"))
        assertEquals(Typed.Value(12), readCarbs("12."))
        assertEquals(Typed.Value(999), readCarbs("999"))
        for (wrong in listOf("1000", "-5", ".", "12.5.5", "NaN", "Infinity", "1e9")) assertEquals(wrong, Typed.Unreadable, readCarbs(wrong))
        val plan = plan(carbs = "12.5")
        assertEquals(13, plan.parameters.carbsGrams)
        assertEquals("what is shown and what is sent come from the same number", 1.3, plan.calculated.fromCarbs, 0.001)
    }

    @Test
    fun limits() {
        // BOL-M4, and a reason for each (BOL-D20)
        assertEquals(BolusProblem.TOO_SMALL, plan(units = "0.04").problem)
        assertEquals(BolusProblem.TOO_SMALL, plan(units = "0").problem)
        assertNull(plan(units = "0.05").problem)
        assertNull(plan(units = "9.99").problem)
        assertEquals(BolusProblem.TOO_LARGE, plan(units = "10").problem)
        assertEquals("a calculated dose too", BolusProblem.TOO_LARGE, plan(carbs = "120").problem)
    }

    @Test
    fun nothingToDo() {
        assertEquals(BolusProblem.NOTHING_ENTERED, plan(snapshot = snapshot(cgm = 110)).problem)
        assertEquals("a low with no carbs", BolusProblem.NOTHING_ENTERED, plan(snapshot = snapshot(cgm = 70)).problem)
        assertEquals("20 g is less than the glucose is short of", BolusProblem.NOTHING_NEEDED, plan(carbs = "20", glucose = "2").problem)
    }

    @Test
    fun aProfileTheCalculatorCannotUse() {
        assertEquals(BolusProblem.PROFILE_INCOMPLETE, plan(carbs = "50", snapshot = snapshot(target = 0)).problem)
        assertEquals(BolusProblem.PROFILE_INCOMPLETE, plan(carbs = "50", snapshot = snapshot(isf = 0)).problem)
        assertNull("a typed dose needs no profile", plan(units = "2", snapshot = snapshot(isf = 0)).problem)
    }

    @Test
    fun carbsThatThePumpWouldIgnoreAreSaid() {
        // BOL-D20: they were silently left out of the dose
        assertEquals(BolusProblem.CARBS_OFF_ON_PUMP, plan(carbs = "50", snapshot = snapshot(carbs = false)).problem)
        assertNull(plan(units = "5", carbs = "50", snapshot = snapshot(carbs = false)).problem)
    }

    // --- Correction ------------------------------------------------------------------------------------------------------------

    @Test
    fun aCorrectionCanBeLeftOutAndPutBack() {
        // BOL-D2: 60 g with a declined +2.00 u was sent as 8.00 u although the button said 6.00 u
        val high = snapshot(cgm = 182)
        val with = plan(carbs = "60", snapshot = high)
        assertEquals(Correction(CorrectionKind.MORE, 2.0, declined = false), with.correction)
        assertEquals(8.0, with.units, 0.0)

        val without = plan(carbs = "60", snapshot = high, declined = setOf(CorrectionKind.MORE))
        assertEquals(6.0, without.units, 0.0)
        assertEquals(6.0, without.breakdown.total, 0.0)
        assertEquals("still offered", Correction(CorrectionKind.MORE, 2.0, declined = true), without.correction)
    }

    @Test
    fun insulinOnBoardOnlyEatsUpTheCorrection() {
        assertEquals(6.15, plan(carbs = "50", snapshot = snapshot(cgm = 182, iob = 0.85)).units, 0.0)
        val covered = plan(carbs = "50", snapshot = snapshot(cgm = 182, iob = 3.0))
        assertEquals(5.0, covered.units, 0.0)
        assertNull("nothing to switch on or off", covered.correction)
    }

    @Test
    fun belowTargetTakesAway() {
        val low = snapshot(cgm = 74, iob = 0.5)
        val p = plan(carbs = "50", snapshot = low)
        assertEquals(Correction(CorrectionKind.LESS, -1.5, declined = false), p.correction)
        assertEquals(3.5, p.units, 0.0)
        assertEquals(5.0, plan(carbs = "50", snapshot = low, declined = setOf(CorrectionKind.LESS)).units, 0.0)

        val nothing = plan(carbs = "10", snapshot = low)
        assertEquals(CorrectionKind.NONE_AT_ALL, nothing.correction?.kind)
        assertEquals(BolusProblem.NOTHING_NEEDED, nothing.problem)
        assertEquals("declining one kind says nothing about another", BolusProblem.NOTHING_NEEDED, plan(carbs = "10", snapshot = low, declined = setOf(CorrectionKind.LESS)).problem)
        assertEquals(1.0, plan(carbs = "10", snapshot = low, declined = setOf(CorrectionKind.NONE_AT_ALL)).units, 0.0)
    }

    // --- What has to be in order first -------------------------------------------------------------------------------------------

    @Test
    fun gates() {
        fun problem(gate: BolusGate) = plan(carbs = "50", gate = gate).problem
        assertNull(problem(open))
        assertEquals("BOL-D13", BolusProblem.DELIVERY_ACTIONS_OFF, problem(open.copy(deliveryActions = false, connected = false)))
        assertEquals("BOL-T8", BolusProblem.NOT_CONNECTED, problem(open.copy(connected = false)))
        assertEquals("BOL-M5", BolusProblem.WAITING_FOR_PUMP, problem(open.copy(fresh = false)))
        assertEquals(BolusProblem.PUMP_TOO_OLD, problem(open.copy(pumpTakesBoluses = false)))
    }

    @Test
    fun withoutThePumpsClockNothingCanBeSent() {
        // BOL-D19: the request was silently dropped while the screen said it was on its way
        val p = planBolus(BolusInput(carbs = "50"), GlucoseUnit.MMOL, BolusAnswers(snapshot(), noEntry, null), emptySet(), open, now, singapore)
        assertEquals(BolusProblem.WAITING_FOR_PUMP, p?.problem)
        assertNull(planBolus(BolusInput(carbs = "50"), GlucoseUnit.MMOL, BolusAnswers(null, noEntry, null), emptySet(), open, now, singapore))
    }
}
