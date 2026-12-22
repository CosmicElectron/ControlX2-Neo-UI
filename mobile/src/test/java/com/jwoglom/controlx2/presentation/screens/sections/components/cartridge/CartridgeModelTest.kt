package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse.LoadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class CartridgeModelTest {
    private fun load(state: LoadState, active: Boolean = true, prime: Int = 0) = loadReport(LoadStatusResponse(active, state, prime))

    @Test
    fun onlyAStopByAPersonCountsAsStopped() {
        assertEquals(Insulin.STOPPED, insulinOf(BasalStatus.PUMP_SUSPENDED))
        // CRT-D17: Basal-IQ can start again by itself, so it must not open a mode.
        assertEquals(Insulin.PAUSED_BY_BASAL_IQ, insulinOf(BasalStatus.BASALIQ_SUSPENDED))
        assertEquals(Insulin.UNKNOWN, insulinOf(null))
        assertEquals(Insulin.UNKNOWN, insulinOf(BasalStatus.UNKNOWN))
        assertEquals(Insulin.RUNNING, insulinOf(BasalStatus.ON))
        assertEquals(Insulin.RUNNING, insulinOf(BasalStatus.CONTROLIQ_REDUCED))
    }

    @Test
    fun theLoadStateDecidesWhichWorkflowIsDemanded() {
        val none = AppMemory()
        assertEquals(Workflow.CHANGE_CARTRIDGE, demandedWorkflow(load(LoadState.CHANGE_CARTRIDGE), none))
        assertEquals(Workflow.FILL_TUBING, demandedWorkflow(load(LoadState.LOAD_CARTRIDGE), none))
        assertEquals(Workflow.FILL_TUBING, demandedWorkflow(load(LoadState.PRIME_TUBING), none))
        assertEquals(Workflow.FILL_CANNULA, demandedWorkflow(load(LoadState.PRIME_CANNULA), none))
        assertEquals(Workflow.FILL_CANNULA, demandedWorkflow(load(LoadState.PRIME_NUDGE), none))
    }

    @Test
    fun aFinishedFillDoesNotDemandAnything() {
        assertNull(demandedWorkflow(load(LoadState.PRIME_CANNULA, active = false), AppMemory(runInProgress = Workflow.FILL_CANNULA)))
        assertNull(demandedWorkflow(load(LoadState.PRIME_NUDGE, active = false), AppMemory()))
    }

    @Test
    fun whenThePumpDoesNotSayTheAppsMemoryDecides() {
        assertNull(demandedWorkflow(null, AppMemory()))
        assertNull(demandedWorkflow(load(LoadState.UNKNOWN), AppMemory()))
        assertEquals(Workflow.FILL_TUBING, demandedWorkflow(load(LoadState.INVALID), AppMemory(inFillMode = true)))
        assertEquals(Workflow.CHANGE_CARTRIDGE, demandedWorkflow(null, AppMemory(inChangeMode = true)))
        assertEquals(Workflow.FILL_CANNULA, demandedWorkflow(null, AppMemory(runInProgress = Workflow.FILL_CANNULA)))
        // the pump's own word beats memory
        assertEquals(Workflow.FILL_CANNULA, demandedWorkflow(load(LoadState.PRIME_CANNULA), AppMemory(inFillMode = true)))
    }

    @Test
    fun withADemandOnlyThatRowIsOpen() {
        Workflow.entries.forEach { assertTrue(menuRow(it, null).enabled) }
        assertTrue(menuRow(Workflow.FILL_TUBING, Workflow.FILL_TUBING).enabled)
        assertTrue(menuRow(Workflow.FILL_TUBING, Workflow.FILL_TUBING).inProgress)
        assertFalse(menuRow(Workflow.CHANGE_CARTRIDGE, Workflow.FILL_TUBING).enabled)
        assertFalse(menuRow(Workflow.FILL_CANNULA, Workflow.FILL_TUBING).enabled)
    }

    // CRT-D4: a result left over from an earlier run must not count.
    @Test
    fun anAnswerThatWasThereBeforeTheRunIsOld() {
        val old = EnterChangeCartridgeModeStateStreamResponse(2)
        assertNull(fresh(old, old))
        // the same words in a new message are new
        assertNotNull(fresh(EnterChangeCartridgeModeStateStreamResponse(2), old))
        assertNull(fresh(null as EnterChangeCartridgeModeStateStreamResponse?, old))
        assertNotNull(fresh(old, null))
    }

    @Test
    fun twoRunsDoNotShareBaselines() {
        CartridgeRuns.clearAll()
        val first = EnterChangeCartridgeModeStateStreamResponse(2)
        val run = CartridgeRuns.open(Workflow.CHANGE_CARTRIDGE) { listOf(null) }
        assertNotNull(fresh(first, run.baseline[0]))
        CartridgeRuns.close(Workflow.CHANGE_CARTRIDGE)
        val second = CartridgeRuns.open(Workflow.CHANGE_CARTRIDGE) { listOf(first) }
        assertNull(fresh(first, second.baseline[0]))
    }

    @Test
    fun aPageThatSentNothingForgetsItsRunOnLeaving() {
        CartridgeRuns.clearAll()
        val run = CartridgeRuns.open(Workflow.FILL_TUBING) { listOf(null) }
        assertNull(CartridgeRuns.active())
        CartridgeRuns.leave(Workflow.FILL_TUBING)
        assertTrue(CartridgeRuns.open(Workflow.FILL_TUBING) { listOf("x") } !== run)
        val started = CartridgeRuns.open(Workflow.FILL_TUBING) { listOf(null) }
        started.enterUncertain = true
        assertEquals(Workflow.FILL_TUBING, CartridgeRuns.active())
        CartridgeRuns.leave(Workflow.FILL_TUBING)
        assertEquals(Workflow.FILL_TUBING, CartridgeRuns.active())
        CartridgeRuns.clearAll()
    }

    // CRT-D11: "none" is believed only when the pump has been asked and has answered lately.
    @Test
    fun noAnswerYetIsNotTheSameAsNoAlerts() {
        assertEquals(NotesGate.Unknown, notesGate(known = false, count = 0))
        assertEquals(NotesGate.Unknown, notesGate(known = false, count = 3))
        assertEquals(NotesGate.Open, notesGate(known = true, count = 0))
        assertEquals(NotesGate.Blocked(2), notesGate(known = true, count = 2))
    }

    // --- When a run ends -------------------------------------------------------------------------------------------------

    private var time = 1_000_000L

    @Before fun fresh() { CartridgeRuns.clearAll(); CartridgeRuns.clock = { time } }
    @After fun clean() = CartridgeRuns.clearAll()

    private fun open(w: Workflow) = CartridgeRuns.open(w) { listOf(null, null) }

    @Test
    fun aFinishedRunIsForgottenWhenItsPageCloses() {
        val run = open(Workflow.FILL_CANNULA).apply { sentTenths = 3; finished = true }
        assertNull("nothing holds up the menu", CartridgeRuns.active())
        CartridgeRuns.leave(Workflow.FILL_CANNULA)
        assertNotSame(run, open(Workflow.FILL_CANNULA))
    }

    @Test
    fun aWaitHasAnEndAndTheRunGoesOnUntilItIsClosed() {
        val run = open(Workflow.FILL_CANNULA).apply { sentTenths = 3; waitFor(FILL_WAIT_SECONDS) }
        assertFalse(run.overdue)
        CartridgeRuns.leave(Workflow.FILL_CANNULA)
        assertSame("a fill that may be running is not offered again", run, open(Workflow.FILL_CANNULA))
        assertEquals(Workflow.FILL_CANNULA, CartridgeRuns.active())
        time += FILL_WAIT_SECONDS * 1000
        assertTrue(run.overdue)
        assertNull(CartridgeRuns.active())
        assertSame("the page still says that it is not known", run, open(Workflow.FILL_CANNULA))
    }

    @Test
    fun anOldRunIsForgotten() {
        val run = open(Workflow.CHANGE_CARTRIDGE).apply { entered = true; waitFor(60) }
        time += 3 * 60 * 60 * 1000
        assertNull(CartridgeRuns.active())
        assertNotSame(run, open(Workflow.CHANGE_CARTRIDGE))
    }

    @Test
    fun anotherPumpKnowsNothingOfTheRun() {
        assertFalse("the first one is not a change", CartridgeRuns.connectedTo("Tandem Mobi 111"))
        val run = open(Workflow.FILL_TUBING).apply { entered = true }
        assertFalse(CartridgeRuns.connectedTo("Tandem Mobi 111"))
        assertFalse(CartridgeRuns.connectedTo(null))
        assertSame(run, open(Workflow.FILL_TUBING))
        assertTrue(CartridgeRuns.connectedTo("Tandem Mobi 222"))
        assertNotSame(run, open(Workflow.FILL_TUBING))
    }

    @Test
    fun insulinRunningEndsWhatWasBegun() {
        val run = open(Workflow.CHANGE_CARTRIDGE).apply { entered = true }
        val done = open(Workflow.FILL_CANNULA).apply { sentTenths = 3; finished = true }
        val version = CartridgeRuns.version
        CartridgeRuns.insulinRuns { listOf("ready", null) }
        val next = open(Workflow.CHANGE_CARTRIDGE)
        assertNotSame(run, next)
        assertTrue(next.broken)
        assertFalse(next.started)
        assertEquals("the old ready is old for the new run", listOf("ready", null), next.baseline)
        assertSame(done, open(Workflow.FILL_CANNULA))
        assertTrue(CartridgeRuns.version > version)
    }

    @Test
    fun aMessageFromBeforeTheRequestIsOld() {
        val run = open(Workflow.CHANGE_CARTRIDGE)
        run.forgetMessage(1, "100 percent")
        assertEquals(listOf(null, "100 percent"), run.baseline)
        assertNull(fresh("100 percent", run.baseline[1]))
    }
}
