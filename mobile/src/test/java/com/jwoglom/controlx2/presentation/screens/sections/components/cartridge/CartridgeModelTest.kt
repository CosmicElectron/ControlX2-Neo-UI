package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse.LoadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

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
        val now = Instant.parse("2026-12-22T04:00:00Z")
        assertFalse(notesKnown(null, now))
        assertTrue(notesKnown(now.minusSeconds(30), now))
        assertFalse(notesKnown(now.minus(Duration.ofMinutes(5)), now))
        assertEquals(NotesGate.Unknown, notesGate(known = false, count = 0))
        assertEquals(NotesGate.Unknown, notesGate(known = false, count = 3))
        assertEquals(NotesGate.Open, notesGate(known = true, count = 0))
        assertEquals(NotesGate.Blocked(2), notesGate(known = true, count = 2))
    }

    @Test
    fun alertsAreReadInPlainWords() {
        assertEquals("Low insulin alert", humanize("LOW_INSULIN_ALERT"))
        val note = noteOf(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT)!!
        assertEquals(NoteKind.ALERT, note.kind)
        assertEquals("Low insulin alert", note.title)
        assertFalse(note.title.contains("_"))
    }

    @Test
    fun onlyAMobiCanClearAnAlertHere() {
        val note = noteOf(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT)!!
        assertTrue(canClearHere(true, note))
        assertFalse(canClearHere(false, note))
        assertFalse(canClearHere(true, note.copy(kind = NoteKind.MALFUNCTION)))
    }
}
