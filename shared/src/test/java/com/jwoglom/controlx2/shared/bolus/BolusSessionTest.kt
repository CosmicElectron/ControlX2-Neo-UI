package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class BolusSessionTest {
    private object NoPort : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() {}
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) {}
        override fun cancel(bolusId: Int) {}
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting(): Boolean? = null
    }

    private val asked = mutableListOf<Boolean>()
    private lateinit var session: BolusSession
    private val gate = BolusGate(connected = true, deliveryActions = true)

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        val scope = CoroutineScope(coroutineContext + Job())
        val start = Instant.parse("2026-12-22T04:00:00Z")
        session = BolusSession(scope, NoPort, { start.plusMillis(currentTime) }) { asked += it }
        try { body() } finally { scope.cancel() } // else a failing test never ends
    }

    private fun TestScope.wait(seconds: Double) {
        advanceTimeBy((seconds * 1000).toLong() + 1)
        runCurrent()
    }

    private fun snapshot(cgm: Int = 126, iob: Long = 0) = BolusCalcDataSnapshotResponse(false, cgm, iob, 180, 110, 36, true, 10_000, 10_000, 0, false, false, true)
    private fun answerAll(iob: Long = 0) {
        session.onPumpMessage(snapshot(iob = iob))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }

    private fun plan() = session.plan(GlucoseUnit.MMOL, gate)

    @Test
    fun nothingCanBeGivenBeforeAllThreeAnswers() = test {
        // BOL-M5, BOL-D19
        session.open()
        runCurrent()
        assertEquals(listOf(true), asked)
        session.type { it.copy(units = "2") }
        session.onPumpMessage(snapshot())
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        assertEquals(BolusProblem.WAITING_FOR_PUMP, plan()?.problem)
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        assertNull(plan()?.problem)
    }

    @Test
    fun aResultOfThisMorningDoesNotGreetTheNextBolus() = test {
        fun finish() {
            session.flow.follow(4.1, 11)
            session.flow.onLast(LastBolusStatusResponse(1, 11, 100, 4100, LastBolusStatusAbstractResponse.BolusStatus.COMPLETE.id(), 0, 0, 0, byteArrayOf(0, 0)))
        }
        finish()
        wait(60.0)
        session.open()
        assertTrue("what came of the last one is still news", session.flow.stage is BolusStage.Finished)
        session.close()
        finish()
        wait(10 * 3600.0)
        session.open()
        assertEquals(BolusStage.Editing, session.flow.stage)
        runCurrent()
        assertTrue("and the pump is asked for the new one", asked.last())
    }

    @Test
    fun theFormAfterABolusAsksThePumpAlsoWhenTheOwnerLookedAtAnotherAppMeanwhile() = test {
        session.open()
        runCurrent()
        answerAll()
        session.flow.follow(4.1, 11)
        session.appLeft()
        session.appBack()
        session.flow.onLast(LastBolusStatusResponse(1, 11, 100, 4100, LastBolusStatusAbstractResponse.BolusStatus.COMPLETE.id(), 0, 0, 0, byteArrayOf(0, 0)))
        runCurrent()
        asked.clear()
        session.flow.done()
        runCurrent()
        assertEquals(listOf(true), asked)
    }

    @Test
    fun itAsksAgainUntilItIsAnswered() = test {
        session.open()
        wait(2.5)
        assertEquals(listOf(true, false), asked)
        wait(5.0)
        assertEquals(listOf(true, false, false, false), asked)
        answerAll()
        wait(20.0)
        assertEquals("and then leaves the pump in peace", 4, asked.size)
    }

    @Test
    fun aPageLeftOpenDoesNotGrowOld() = test {
        // BOL-D6: 5 u given on the pump ten minutes ago, and the page still counted no insulin on board
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(carbs = "50") }
        assertEquals(5.44, plan()!!.units, 0.0)
        wait(60.5)
        assertEquals(listOf(true, true), asked)
        assertTrue("the numbers stay up meanwhile", session.fresh)
        answerAll(iob = 5000)
        assertEquals(5.0, plan()!!.units, 0.0)
    }

    @Test
    fun oldNumbersStopCounting() = test {
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(units = "2") }
        wait(99.0)
        assertTrue(session.fresh)
        wait(1.5)
        assertFalse(session.fresh)
        assertNull("not even to look at: it could be typed into the pump by hand", plan())
        assertEquals("what was typed stays", "2", session.input.units)
        answerAll()
        assertNull(plan()!!.problem)
    }

    @Test
    fun noDoseFromNumbersOfHoursAgo() = test {
        // Out of reach of the pump it said "7.00 u, Calculated" from the insulin on board of three hours before
        session.open()
        runCurrent()
        answerAll()
        session.appLeft()
        wait(3 * 3600.0)
        session.appBack()
        session.type { it.copy(carbs = "50") }
        assertNull(session.plan(GlucoseUnit.MMOL, gate.copy(connected = false)))
    }

    @Test
    fun aRefusedDoseIsWorkedOutAgain() = test {
        // "Finish or close it there, then try again", and trying again sent the dose from before the bolus on the pump
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(carbs = "50", glucose = "10") }
        val before = plan()!!
        session.deliver(before)
        session.onPumpMessage(BolusPermissionResponse(1, 0, 3))
        wait(30.0)
        session.flow.backToEditing()
        assertFalse(session.fresh)
        session.deliver(plan())
        assertEquals("not from the numbers of before", BolusStage.Editing, session.flow.stage)
        answerAll(iob = 2000)
        val after = plan()!!
        assertTrue("${after.units} instead of ${before.units}", after.units < before.units)
        session.deliver(after)
        assertEquals(after.units, session.flow.stage.order()!!.units, 0.0)
    }

    @Test
    fun insulinGivenJustBeforeTheTapIsNoticed() = test {
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(carbs = "50") }
        wait(40.0)
        asked.clear()
        session.deliver(plan())
        assertEquals("the pump is asked once more", listOf(true), asked)
        answerAll(iob = 40)
        assertTrue("what the basal adds changes nothing that counts", session.flow.stage is BolusStage.Confirming)
        answerAll(iob = 2000)
        assertEquals(BolusStage.Editing, session.flow.stage)
        assertEquals(DoseChange(5.44, DoseChange.Why.OTHER_INSULIN), session.flow.change)
        assertEquals("and the page shows the new sum", 5.0, plan()!!.units, 0.0)
    }

    /** A question about a dose of the calculator, allowed by the pump. */
    private fun TestScope.question(input: BolusInput = BolusInput(carbs = "50"), cgm: Int = 180, iob: Long = 1000): BolusPlan {
        session.open(input)
        runCurrent()
        answer(cgm, iob)
        val plan = plan()!!
        session.deliver(plan)
        session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        return plan
    }
    private fun answer(cgm: Int, iob: Long) {
        session.onPumpMessage(snapshot(cgm, iob))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }
    private val asks get() = session.flow.stage is BolusStage.Confirming

    @Test
    fun aNewReadingThatChangesTheSumClosesTheQuestion() = test {
        val before = question()
        answer(cgm = 181, iob = 1000)
        assertTrue("three hundredths of a unit are nothing", asks)
        answer(cgm = 162, iob = 1000)
        assertFalse(asks)
        assertEquals(DoseChange(before.units, DoseChange.Why.GLUCOSE), session.flow.change)
        assertEquals(before.units - 0.5, plan()!!.units, 0.0051)
        wait(1.0)
        session.type { it.copy(carbs = "40") }
        assertNull("it is read once something is done", session.flow.change)
    }

    @Test
    fun insulinOnBoardThatOnlyGoesDownClosesNothing() = test {
        val before = question(iob = 1500)
        answer(cgm = 180, iob = 1460)
        assertTrue(asks)
        answer(cgm = 180, iob = 1300)
        assertTrue("however much it is: the dose on the button is the smaller one", asks)
        assertEquals(before.units, session.flow.stage.order()!!.units, 0.0)
        answer(cgm = 190, iob = 1300)
        assertEquals("but something else beside it does", DoseChange.Why.GLUCOSE, session.flow.change?.why)
    }

    @Test
    fun anotherBolusForTheSameMealClosesAlsoASumWithoutGlucose() = test {
        question(cgm = 0, iob = 0)
        answer(cgm = 0, iob = 2000)
        assertEquals(DoseChange(5.0, DoseChange.Why.OTHER_INSULIN), session.flow.change)
        assertEquals("the sum is the same, and is asked about anew", 5.0, plan()!!.units, 0.0)
    }

    @Test
    fun aTypedDoseIsTheUsersAndStands() = test {
        question(BolusInput(carbs = "50", units = "3"))
        answer(cgm = 80, iob = 1000)
        val first = session.flow.stage as BolusStage.Confirming
        assertEquals(0, first.otherInsulin)
        answer(cgm = 80, iob = 1900)
        val s = session.flow.stage as BolusStage.Confirming
        assertEquals(1, s.otherInsulin)
        assertEquals(3.0, s.order.units, 0.0)
        assertEquals(1900L, s.order.snapshot.iob)
        answer(cgm = 80, iob = 1910)
        assertEquals("said once", 1, (session.flow.stage as BolusStage.Confirming).otherInsulin)
    }

    /** At eleven another part of the profile begins, with other numbers. */
    @Test
    fun anotherCarbRatioClosesTheQuestion() = test {
        question()
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 180, 1000, 180, 110, 36, true, 8_000, 10_000, 0, false, false, true))
        assertEquals(DoseChange.Why.PROFILE, session.flow.change?.why)
    }

    /** Between two answers the pump's insulin on board is nearly always another number, and the glucose moves by a little. That is not what closes it. */
    @Test
    fun whatIsSaidIsWhatMovedTheDose() = test {
        question()
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 180, 996, 180, 110, 36, true, 8_000, 10_000, 0, false, false, true))
        assertEquals(DoseChange.Why.PROFILE, session.flow.change?.why)
        session.close()
        question()
        answer(cgm = 181, iob = 1190)
        assertEquals(DoseChange.Why.ON_BOARD, session.flow.change?.why)
        session.close()
        question()
        answer(cgm = 162, iob = 1010)
        assertEquals(DoseChange.Why.GLUCOSE, session.flow.change?.why)
        session.close()
        question()
        answer(cgm = 0, iob = 1010)
        assertEquals("the sensor has none any more", DoseChange.Why.GLUCOSE, session.flow.change?.why)
    }

    /** The reading was taken for one from a finger once the sensor had moved on, and the pump counts such a one for a quarter of an hour. */
    @Test
    fun aReadingOfTheSensorStaysOneAfterOtherInsulin() = test {
        question(BolusInput(carbs = "50", units = "3"), cgm = 180)
        fun reading() = session.flow.stage.order()!!.toRequests(77).entries.filterIsInstance<RemoteBgEntryRequest>().single()
        val before = reading().cargo.toList()
        answer(cgm = 171, iob = 1900)
        assertEquals(1, (session.flow.stage as BolusStage.Confirming).otherInsulin)
        assertEquals(before, reading().cargo.toList())
        assertEquals("with the insulin on board of now", 1900L, session.flow.stage.order()!!.toRequests(77).bolus.bolusIOB)
    }

    /** A reading every minute, insulin on board that goes up and down, and somebody who needs eight seconds from "Review" to "Deliver". */
    @Test
    fun whoeverNeedsInsulinGetsIt() = test {
        for (start in 0..59 step 7) {
            val r = kotlin.random.Random(start)
            var cgm = 180
            var iob = 1000L
            var tries = 0
            session.open(BolusInput(carbs = "50"))
            wait(start / 10.0)
            var second = start
            while (session.flow.stage !is BolusStage.Sending && tries < 10) {
                answer(cgm, iob)
                session.deliver(plan())
                session.onPumpMessage(BolusPermissionResponse(0, 77 + tries, 0))
                tries++
                repeat(8) {
                    wait(1.0)
                    if (++second % 60 == 0) cgm += r.nextInt(-6, 7)
                    if (second % 5 == 0) { iob += r.nextInt(-20, 21); answer(cgm, iob) }
                }
                session.flow.confirm()
            }
            assertTrue("from second $start: $tries tries", tries <= 3)
            session.flow.rejected()
            session.close()
        }
    }

    /** A glucose from a finger counts for a quarter of an hour, and that can end while the question stands. */
    @Test
    fun aGlucoseThatHasGrownTooOldClosesTheQuestion() = test {
        val clock = 600_000_000L
        session.open(BolusInput(carbs = "50"))
        runCurrent()
        session.onPumpMessage(snapshot(cgm = 0))
        session.onPumpMessage(TimeSinceResetResponse(clock, 1000))
        session.onPumpMessage(LastBGResponse(clock - 14 * 60 - 40, 180, 0))
        session.deliver(plan())
        session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        wait(25.0)
        session.onPumpMessage(LastBGResponse(clock - 14 * 60 - 40, 180, 0))
        assertEquals(DoseChange.Why.GLUCOSE, session.flow.change?.why)
        assertEquals(5.0, plan()!!.units, 0.0)
    }

    @Test
    fun afterABolusTheFormStartsFromNewNumbers() = test {
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(units = "2") }
        session.deliver(plan())
        session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        session.flow.confirm()
        session.flow.rejected()
        session.flow.done()
        assertFalse(session.fresh)
    }

    @Test
    fun thePumpsClockDecidesHowOldAnEarlierGlucoseIs() = test {
        // The pump's clock is an hour behind the phone's: ten minutes old, and it looked like seventy
        session.open()
        runCurrent()
        val clock = 600_000_000L
        session.onPumpMessage(snapshot(cgm = 0))
        session.onPumpMessage(LastBGResponse(clock - 600, 180, 0))
        session.onPumpMessage(TimeSinceResetResponse(clock, 1000))
        session.type { it.copy(carbs = "20") }
        val glucose = plan()!!.glucose as BolusGlucose.Earlier
        assertEquals(600L, java.time.Duration.between(glucose.at, Instant.parse("2026-12-22T04:00:00Z")).seconds)

        session.onPumpMessage(LastBGResponse(clock - 1200, 180, 0))
        assertNull("twenty minutes are too many", plan()!!.glucose)
    }

    @Test
    fun comingBackAsksAgainAndKeepsWhatWasTypedForAMoment() = test {
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(carbs = "50") }
        session.appLeft()
        assertFalse(session.fresh)
        wait(120.0)
        assertEquals("quiet while away", 1, asked.size)
        session.appBack()
        runCurrent()
        assertEquals(listOf(true, true), asked)
        assertEquals("50", session.input.carbs)
        assertFalse("not from before", session.fresh)
        answerAll()
        assertNull(plan()?.problem)

        session.appLeft()
        wait(301.0)
        session.appBack()
        assertTrue(session.input.isEmpty)
    }

    @Test
    fun closingForgetsEverythingTyped() = test {
        // BOL-M6
        session.open(BolusInput(carbs = "50"))
        assertEquals("50", session.input.carbs)
        session.useCorrection(CorrectionKind.MORE, false)
        session.close()
        session.open()
        assertTrue(session.input.isEmpty)
        assertTrue(session.declined.isEmpty())
        assertNull(plan())
    }

    @Test
    fun answersAreNotTakenWhileThePageIsClosed() = test {
        answerAll()
        assertNull(session.answers.snapshot)
    }

    @Test
    fun aRunningBolusOutlivesThePageAndTheApp() = test {
        // BOL-D5, BOL-D3
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(units = "2") }
        session.deliver(plan())
        assertTrue(session.onPumpMessage(BolusPermissionResponse(0, 77, 0)))
        session.flow.confirm()
        assertTrue(session.onPumpMessage(InitiateBolusResponse(0, 77, 0)))
        session.onPumpMessage(CurrentBolusStatusResponse(1, 77, 100, 2000, 0, 0))

        session.appLeft()
        assertTrue(session.flow.stage is BolusStage.Running)
        session.appBack()
        assertTrue(session.flow.stage is BolusStage.Running)
        session.close()
        assertTrue(session.flow.stage is BolusStage.Running)
        session.open(BolusInput(units = "3"))
        assertTrue("the page opens on it", session.flow.stage is BolusStage.Running)
        assertTrue("and nothing new can be typed under it", session.input.isEmpty)
    }

    /** The whole app can go with the page open, while the service lives on and the bolus runs. */
    @Test
    fun aPageThatWentWithTheAppIsNotOpenAnyMore() = test {
        session.open()
        runCurrent()
        answerAll()
        val visit = session.pageCame()
        session.type { it.copy(units = "2") }
        session.flow.follow(2.0, 11)
        session.appLeft()
        session.pageWent(visit)
        assertFalse(session.isOpen)
        assertTrue(session.input.isEmpty)
        assertTrue("the bolus goes on", session.flow.stage.isUnderWay)
        session.flow.onCurrent(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
        session.flow.onLast(LastBolusStatusResponse(1, 11, 100, 500, LastBolusStatusAbstractResponse.BolusStatus.STOPPED_ALARM.id(), 0, 0, 0, byteArrayOf(0, 0)))
        session.open()
        assertTrue("and nobody has read yet what came of it", session.flow.stage is BolusStage.Finished)
    }

    @Test
    fun theLastPageDoesNotCloseTheNextOne() = test {
        session.open()
        val first = session.pageCame()
        session.close()
        session.open(BolusInput(units = "3"))
        session.pageCame()
        session.pageWent(first)
        assertTrue(session.isOpen)
        assertEquals("3", session.input.units)
    }

    @Test
    fun leavingTheAppClosesTheQuestion() = test {
        session.open()
        runCurrent()
        answerAll()
        session.type { it.copy(units = "2") }
        session.deliver(plan())
        session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        session.appLeft()
        assertEquals(BolusStage.Editing, session.flow.stage)
    }

    @Test
    fun aRefusalIsOnlyClaimedWhileThePageShowsIt() = test {
        assertFalse("another device's bolus", session.onPumpMessage(InitiateBolusResponse(1, 5, 0)))
        assertFalse(session.onPumpMessage(BolusPermissionResponse(1, 0, 1)))
    }
}
