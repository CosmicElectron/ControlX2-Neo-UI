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
import java.time.Instant

class BolusWordsTest {
    private fun snapshot(cgm: Int = 126, iob: Long = 0) = BolusCalcDataSnapshotResponse(false, cgm, iob, 180, 110, 36, true, 10_000, 10_000, 0, false, false, true)
    private fun plan(s: BolusCalcDataSnapshotResponse, input: BolusInput, declined: Set<CorrectionKind> = emptySet()) =
        planBolus(input, GlucoseUnit.MMOL, BolusAnswers(s, LastBGResponse(0, 0, 0), TimeSinceResetResponse(1, 1)), declined, BolusGate(true, true))!!

    @Test
    fun noInsulinSaysWhy() {
        fun words(glucose: String, iob: Long = 0, declined: Set<CorrectionKind> = emptySet()): String {
            val s = snapshot(cgm = 0, iob = iob)
            val plan = plan(s, BolusInput(glucose = glucose), declined)
            assertEquals("$glucose: $plan", BolusProblem.NOTHING_NEEDED, plan.problem)
            return BolusProblem.NOTHING_NEEDED.words(s, GlucoseUnit.MMOL, plan)
        }
        assertEquals("Your glucose is below target, so no insulin is suggested.", words("5"))
        // The same was said in these cases, with a glucose of 10 and of 14
        assertEquals("The insulin on board covers it, so no more is suggested.", words("10", iob = 3000))
        assertEquals("The correction is left out, so there is nothing to give.", words("14", declined = setOf(CorrectionKind.MORE)))
        assertEquals("Your glucose is on target, so no insulin is suggested.", words("6.1"))
        assertEquals("No insulin is suggested.", BolusProblem.NOTHING_NEEDED.words(null, GlucoseUnit.MMOL))
    }

    @Test
    fun aQuestionWithoutAYesSaysWhatIsWrong() {
        assertNull(BolusPermission.Asking.trouble())
        assertNull(BolusPermission.Granted(77).trouble())
        for (p in listOf(BolusPermission.Refused(null), BolusPermission.NoAnswer)) {
            val trouble = p.trouble()!!
            assertTrue(trouble.title.isNotBlank() && trouble.text.endsWith("."))
        }
    }

    @Test
    fun aQuestionThatClosedByItselfSaysWhyInAFewWords() {
        for (why in DoseChange.Why.values()) if (why != DoseChange.Why.RAN_OUT) assertTrue(DoseChange(1.5, why).words().matches(Regex("Was 1\\.50 u\\. [A-Z][a-z ]+\\.")))
        assertEquals("New, was 1.50 u", DoseChange(1.5, DoseChange.Why.GLUCOSE).shortWords())
        // Other insulin closes a question also where the sum is the same afterwards.
        val same = DoseChange(1.5, DoseChange.Why.OTHER_INSULIN)
        assertEquals("Other insulin was given.", same.words(now = 1.501))
        assertEquals("Was 1.50 u. Other insulin was given.", same.words(now = 1.45))
        assertEquals("Other insulin given", same.shortWords(now = 1.5))
        assertEquals("Calculated again", DoseChange(1.5, DoseChange.Why.GLUCOSE).shortWords(now = 1.5))
        assertEquals("The question ran out. Nothing was sent.", DoseChange(1.5, DoseChange.Why.RAN_OUT).words())
        assertEquals("Too late, not sent", DoseChange(1.5, DoseChange.Why.RAN_OUT).shortWords())
    }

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
    fun theShortWordsFitAWatch() {
        for (p in BolusProblem.values()) {
            val words = p.shortWords(snapshot())
            assertTrue("$words is ${words.length} long", words.length in 5..25)
            assertFalse(words.endsWith(".") || words.contains("_"))
        }
        assertEquals("no two reasons look alike", BolusProblem.values().size, BolusProblem.values().map { it.shortWords(snapshot()) }.toSet().size)
        assertEquals("Must be below 10 u", BolusProblem.TOO_LARGE.shortWords(snapshot()))
        assertEquals("Must be below 25 u", BolusProblem.TOO_LARGE.shortWords(null))
        assertEquals("Smallest is 0.05 u", BolusProblem.TOO_SMALL.shortWords(null))
    }

    @Test
    fun nothingNeededIsTrueAlsoAboveTarget() {
        // Above target, with more on board than the correction needs. It said "Your glucose is below target".
        val covered = snapshot(cgm = 0, iob = 3000)
        val p = plan(covered, BolusInput(glucose = "9.0"))
        assertEquals(BolusProblem.NOTHING_NEEDED, p.problem)
        assertFalse(p.problem!!.words(covered, GlucoseUnit.MMOL).contains("below"))
    }

    @Test
    fun carbsThatWereRoundedSaySo() {
        assertEquals("Counts as 13 g", carbsNote("12.5"))
        assertEquals("Counts as 12 g", carbsNote("12,4"))
        assertEquals("Counts as 0 g", carbsNote("0.4"))
        for (plain in listOf("", "12", "12.", "12.0", "1000", "x")) assertNull(plain, carbsNote(plain))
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
                BolusLine("Insulin on board", "0.85 u still working", -0.85, true, "not taken off"),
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
        val onBoard = bolusLines(plan(blind, BolusInput(carbs = "45")), blind, GlucoseUnit.MMOL).last()
        assertEquals("then the user has to know how much it is", listOf("0.85 u still working", "not taken off"), listOf(onBoard.detail, onBoard.aside))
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

    private val order = BolusOrder.found(4.1)
    private val t0: Instant = Instant.parse("2026-12-22T06:32:00Z")
    private val clock: (Instant) -> String = { "14:32" }

    /** One of every kind, as they come one after the other. */
    private val stages = listOf(
        BolusStage.Sending(order, 77, needsApproval = true, approved = false, since = t0),
        BolusStage.Sending(order, 77, needsApproval = true, approved = true, since = t0),
        BolusStage.Sending(order, 77, needsApproval = false, approved = true, since = t0, resumed = true),
        BolusStage.Running(order, 77, BolusPhase.PREPARING, t0),
        BolusStage.Running(order, 77, BolusPhase.DELIVERING, t0),
        BolusStage.Running(order, 77, BolusPhase.CHECKING, t0),
        BolusStage.Running(order, 77, BolusPhase.DELIVERING, t0, stopRefused = true),
        BolusStage.Stopping(order, 77, t0),
        BolusStage.Stopping(order, 77, t0, answered = true),
        BolusStage.Stopping(order, 77, t0, answered = false),
    )

    @Test
    fun everyStageHasWords() {
        assertNull(BolusStage.Editing.words(clock))
        assertNull(BolusStage.Confirming(order, BolusPermission.Asking).words(clock))
        for (stage in stages) assertTrue("$stage", stage.words(clock)!!.title.isNotBlank())
        assertEquals("the title alone tells them apart", stages.size - 1, stages.map { it.words(clock)!!.title }.toSet().size)
        assertEquals("Since 14:32", stages[4].words(clock)!!.text)
        assertEquals("4.10 units delivered", BolusStage.Finished(order, 77, BolusOutcome.Delivered(4.1)).words(clock)!!.title)
    }

    @Test
    fun onTheWatchThePhoneIsAsked() {
        fun words(p: PhoneApproval) = stages[0].words(clock, p)!!
        assertEquals("Asking the phone", words(PhoneApproval(heard = false, asksUser = true, secondsLeft = 60, goesAheadIn = null)).title)
        val waiting = words(PhoneApproval(heard = true, asksUser = true, secondsLeft = 52, goesAheadIn = null))
        assertEquals(StageWords("Approve it on your phone", "52 s left"), waiting)
        assertEquals("Goes ahead by itself in 12 s", words(PhoneApproval(true, true, 42, 12)).title)
        assertEquals("Going ahead", words(PhoneApproval(true, true, 30, 0)).title)
        assertEquals("The phone passes it on", words(PhoneApproval(true, false, 60, null)).title)
        assertEquals("once approved it is as on the phone", stages[1].words(clock), stages[1].words(clock, PhoneApproval(true, true, 52, null)))
        assertEquals("The phone does not answer", stages[4].advice(false, t0, phoneSilent = true)!!.title)
        assertEquals("the pump's own trouble is not blamed on the phone", stages[6].advice(true, t0), stages[6].advice(true, t0, phoneSilent = true))
    }

    @Test
    fun everyReasonForNoInsulinHasItsOwnWords() {
        val all = NotGivenReason.values().map { BolusOutcome.NotGiven(it) }
        assertEquals(all.size, all.map { it.title() }.toSet().size)
        for (o in all) assertTrue("$o", listOf("No insulin was delivered.", "was not sent").any { it in o.text(4.1)!! })
    }

    @Test
    fun adviceComesWhenTheAppCannotDoIt() {
        for (stage in stages - stages[6]) assertNull("$stage", stage.advice(connected = true, now = t0))
        assertTrue("the pump did not stop it", stages[6].advice(connected = true, now = t0)!!.isSerious)
        val stopping = stages[7]
        assertNull(stopping.advice(true, t0.plusSeconds(STOP_ANSWER_SECONDS - 1L)))
        assertTrue("no answer", stopping.advice(true, t0.plusSeconds(STOP_ANSWER_SECONDS.toLong()))!!.isSerious)
        assertTrue("no way to ask", stopping.advice(false, t0)!!.isSerious)
        assertNull("it has stopped", stages[8].advice(false, t0))
        assertTrue("it runs on without us", stages[4].advice(false, t0)!!.text.contains("goes on"))
        assertTrue("nothing has been sent", stages[0].advice(false, t0)!!.text.contains("cannot start"))
        assertTrue("it may have been taken", stages[1].advice(false, t0)!!.text.contains("not known"))
    }
}
