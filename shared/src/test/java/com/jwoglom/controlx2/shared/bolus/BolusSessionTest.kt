package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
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
        body()
        scope.cancel()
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
        assertEquals(BolusProblem.WAITING_FOR_PUMP, plan()?.problem)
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
