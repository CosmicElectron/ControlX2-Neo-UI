package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CartridgeStepsTest {
    private fun change(
        insulin: Insulin = Insulin.STOPPED, entered: Boolean = false, ready: Boolean = false, detecting: Detecting = Detecting.None,
        inserted: Boolean = false,
    ) = changeStep(ChangeFacts(insulin, entered, ready, detecting, inserted))

    @Test
    fun cartridgeChangeFollowsThePump() {
        assertEquals(ChangeStep.STOP_INSULIN, change(Insulin.RUNNING))
        assertEquals(ChangeStep.STOP_INSULIN, change(Insulin.UNKNOWN))
        assertEquals(ChangeStep.STOP_INSULIN, change(Insulin.PAUSED_BY_BASAL_IQ))
        assertEquals(ChangeStep.START, change())
        assertEquals(ChangeStep.WAITING, change(entered = true))
        assertEquals(ChangeStep.SWAP, change(entered = true, ready = true))
        assertEquals(ChangeStep.DETECTING, change(entered = true, ready = true, detecting = Detecting.Percent(40)))
        assertEquals(ChangeStep.DETECTING, change(detecting = Detecting.Busy))
        assertEquals(ChangeStep.DONE, change(detecting = Detecting.Percent(100), inserted = true))
    }

    // "End cartridge change" closes the run while the pump still sends 40, 60, 80, 100 about it.
    @Test
    fun theEndOfAnEarlierCheckDoesNotFinishThisRun() {
        assertEquals(ChangeStep.DETECTING, change(detecting = Detecting.Percent(80)))
        assertEquals(ChangeStep.START, change(detecting = Detecting.Percent(100)))
        assertEquals(ChangeStep.STOP_INSULIN, change(Insulin.RUNNING, detecting = Detecting.Percent(100)))
        assertEquals(ChangeStep.SWAP, change(entered = true, ready = true, detecting = Detecting.Percent(100)))
    }

    // What the page remembers never beats what the pump says about its insulin.
    @Test
    fun theCartridgeComesOutOnlyWhileInsulinIsStopped() {
        for (i in Insulin.entries.filter { it != Insulin.STOPPED }) assertNotEquals("$i", ChangeStep.SWAP, change(i, entered = true, ready = true))
        assertEquals(ChangeStep.STOP_INSULIN, change(Insulin.RUNNING, entered = true, ready = true))
        assertEquals(ChangeStep.WAITING, change(Insulin.UNKNOWN, entered = true, ready = true))
        assertEquals(TubingStep.STOP_INSULIN, tubing(Insulin.RUNNING, entered = true))
    }

    // CRT-D13: "take out the cartridge" only while the pump is in change mode.
    @Test
    fun theCartridgeIsNeverSaidToComeOutWithoutTheModeAnswer() {
        assertEquals(ChangeStep.START, change(ready = true))
        assertEquals(ChangeStep.STOP_INSULIN, change(Insulin.RUNNING, ready = true))
    }

    // After "the cartridge is in" the page must not tell the user to swap again, even before the pump starts counting.
    @Test
    fun afterTheCartridgeIsInTheStepIsNeverSwapAgain() {
        assertEquals(ChangeStep.DETECTING, change(entered = true, ready = true, inserted = true))
        assertEquals(ChangeStep.DETECTING, change(entered = false, ready = true, inserted = true))
    }

    @Test
    fun doneOnlyAtOneHundredPercent() {
        assertEquals(ChangeStep.DETECTING, change(detecting = Detecting.Percent(99)))
        assertEquals(ChangeStep.DONE, change(detecting = Detecting.Percent(100), inserted = true))
    }

    private fun tubing(
        insulin: Insulin = Insulin.STOPPED, entered: Boolean = false, exitAsked: Boolean = false, filled: Boolean = false,
    ) = tubingStep(TubingFacts(insulin, entered, exitAsked, filled))

    @Test
    fun tubingFillFollowsThePump() {
        assertEquals(TubingStep.STOP_INSULIN, tubing(Insulin.RUNNING))
        assertEquals(TubingStep.START, tubing())
        assertEquals(TubingStep.FILLING, tubing(entered = true))
        assertEquals(TubingStep.EXITING, tubing(entered = true, exitAsked = true))
        assertEquals(TubingStep.DONE, tubing(entered = true, exitAsked = true, filled = true))
    }

    // CRT-D5, CRT-D20: "filled" is the answer to an exit asked for in this run, in the right form of the message.
    @Test
    fun theGeneralPumpStateMessageIsNotTubingFilled() {
        assertTrue(tubingFilled(true, ExitStream(TUBING_FILLED_ID, pumpingForm = false)))
        assertFalse(tubingFilled(true, ExitStream(TUBING_FILLED_ID, pumpingForm = true)))
        assertFalse(tubingFilled(false, ExitStream(TUBING_FILLED_ID, pumpingForm = false)))
        assertFalse(tubingFilled(true, ExitStream(0, pumpingForm = false)))
        assertFalse(tubingFilled(true, null))
    }

    @Test
    fun filledWithoutAnExitDoesNotShowDone() {
        assertEquals(TubingStep.FILLING, tubing(entered = true, filled = true))
    }

    // CRT-M7 and CRT-D19
    @Test
    fun theFillCanEndOnlyAfterAPressAndWithAFingerOff() {
        assertEquals(FillLook.NOT_YET, fillLook(Button.UNKNOWN))
        assertEquals(FillLook.HOLDING, fillLook(Button.DOWN))
        assertEquals(FillLook.RELEASED, fillLook(Button.UP))
        assertFalse(mayCompleteTubing(FillLook.NOT_YET, NotesGate.Open))
        assertFalse(mayCompleteTubing(FillLook.HOLDING, NotesGate.Open))
        assertTrue(mayCompleteTubing(FillLook.RELEASED, NotesGate.Open))
        assertFalse(mayCompleteTubing(FillLook.RELEASED, NotesGate.Blocked(1)))
        assertFalse(mayCompleteTubing(FillLook.RELEASED, NotesGate.Unknown))
    }

    private fun cannula(insulin: Insulin = Insulin.STOPPED, sent: Int? = null, filled: Boolean = false) =
        cannulaStep(CannulaFacts(insulin, sent, filled))

    @Test
    fun cannulaFillFollowsThePump() {
        assertEquals(CannulaStep.STOP_INSULIN, cannula(Insulin.RUNNING))
        assertEquals(CannulaStep.AMOUNT, cannula())
        assertEquals(CannulaStep.FILLING, cannula(sent = 3))
        assertEquals(CannulaStep.DONE, cannula(sent = 3, filled = true))
    }

    // CRT-D4: nothing was sent in this run, so an old "cannula filled" cannot finish it.
    @Test
    fun anOldFilledMessageCannotFinishARunThatSentNothing() {
        assertEquals(CannulaStep.AMOUNT, cannula(filled = true))
    }

    @Test
    fun theAmountIsOneNumberFromTheScreenToThePump() {
        assertEquals(3, PRIME_DEFAULT_TENTHS)
        assertEquals("0.3", primeText(3))
        assertEquals("2.0", primeText(20))
        assertEquals("0.1", primeText(1))
        assertEquals(1, stepPrime(1, -1))
        assertEquals(20, stepPrime(20, 1))
        assertEquals(4, stepPrime(3, 1))
        // CRT-D16: every allowed value goes out exactly as shown, 0.7 is 700 and not 699.
        for (t in PRIME_MIN_TENTHS..PRIME_MAX_TENTHS) {
            assertEquals(t * 100, primeMilliunits(t))
            assertEquals(primeText(t), "%.1f".format(java.util.Locale.US, primeMilliunits(t) / 1000.0))
        }
        assertEquals(700, primeMilliunits(7))
        assertEquals(300, primeMilliunits(3))
        assertEquals(2000, primeMilliunits(20))
    }

    @Test
    fun theLibraryAcceptsEveryAllowedAmount() {
        for (t in PRIME_MIN_TENTHS..PRIME_MAX_TENTHS) {
            val request = com.jwoglom.pumpx2.pump.messages.request.control.FillCannulaRequest(primeMilliunits(t))
            assertEquals(primeMilliunits(t), request.primeSizeMilliUnits)
        }
    }

    // CRT-D8 and CRT-D10
    @Test
    fun leavingAsksWhenSomethingIsLeftOnThePump() {
        // in the mode: ask and end it
        assertEquals(LeaveRule(ask = true, sendExit = true), leaveRule(true, true, false, Insulin.STOPPED))
        // the request to enter went out and no answer is known: still end it
        assertEquals(LeaveRule(ask = true, sendExit = true), leaveRule(true, true, false, Insulin.RUNNING))
        // the pump is already checking: ask, send nothing more
        assertEquals(LeaveRule(ask = true, sendExit = false), leaveRule(true, false, false, Insulin.STOPPED))
        // nothing started and insulin running: free
        assertEquals(LeaveRule(ask = false, sendExit = false), leaveRule(false, false, false, Insulin.RUNNING))
        // finished, but insulin still stopped: ask, say so
        assertEquals(LeaveRule(ask = true, sendExit = false), leaveRule(true, true, true, Insulin.STOPPED))
        // finished and running: free
        assertEquals(LeaveRule(ask = false, sendExit = false), leaveRule(true, true, true, Insulin.RUNNING))
    }
}
