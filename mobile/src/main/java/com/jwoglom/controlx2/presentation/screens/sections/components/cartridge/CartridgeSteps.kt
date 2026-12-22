package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

// The three workflows as state machines. A step is worked out from what the pump has reported, on every change. It is
// never a counter, and a tap alone never moves it on.

// --- Change cartridge ---------------------------------------------------------------------------------------------------

enum class ChangeStep(val number: Int) { STOP_INSULIN(1), START(2), WAITING(3), SWAP(4), DETECTING(5), DONE(6) }

const val CHANGE_STEPS = 6

sealed interface Detecting {
    data object None : Detecting

    /** The pump counts the insulin it finds in the new cartridge. */
    data class Percent(val value: Int) : Detecting

    /** The pump is checking, and sent a state in place of a percentage. */
    data object Busy : Detecting
}

data class ChangeFacts(
    val insulin: Insulin,
    /** The pump has said yes to "enter change mode" in this run. */
    val entered: Boolean,
    /** Fresh message "ready to change". */
    val ready: Boolean,
    val detecting: Detecting,
    /** "The cartridge is in" was sent in this run. */
    val inserted: Boolean = false,
)

fun changeStep(f: ChangeFacts): ChangeStep {
    val counted = f.detecting is Detecting.Percent && f.detecting.value >= 100
    return when {
        // Only the check that this run asked for finishes it. An earlier change can still be sending its last figures.
        f.inserted && counted -> ChangeStep.DONE
        f.inserted || (f.detecting != Detecting.None && !counted) -> ChangeStep.DETECTING
        // Whatever this page remembers, the pump is not changing its cartridge while it gives insulin.
        f.insulin == Insulin.RUNNING || f.insulin == Insulin.PAUSED_BY_BASAL_IQ -> ChangeStep.STOP_INSULIN
        // The cartridge may only be touched when the pump said "ready", said yes to the request, and says insulin is stopped.
        f.ready && f.entered && f.insulin == Insulin.STOPPED -> ChangeStep.SWAP
        f.entered -> ChangeStep.WAITING
        f.insulin == Insulin.STOPPED -> ChangeStep.START
        else -> ChangeStep.STOP_INSULIN
    }
}

// --- Fill tubing --------------------------------------------------------------------------------------------------------

enum class TubingStep(val number: Int) { STOP_INSULIN(1), START(2), FILLING(3), EXITING(4), DONE(5) }

const val TUBING_STEPS = 5

enum class Button { UNKNOWN, DOWN, UP }

/** The pump's message while it leaves fill mode. [pumpingForm] is the 5-byte form that carries general pump state. */
data class ExitStream(val id: Int, val pumpingForm: Boolean)

data class TubingFacts(
    val insulin: Insulin,
    val entered: Boolean,
    /** The app asked the pump to leave fill mode in this run. */
    val exitAsked: Boolean,
    val filled: Boolean,
)

/**
 * "Tubing filled" counts only as the answer to an exit that was asked for in this run, in the short form of the message
 * (the long form carries general pump state, and its first byte means something else), and with the id for filled.
 */
fun tubingFilled(exitAsked: Boolean, stream: ExitStream?): Boolean =
    exitAsked && stream != null && !stream.pumpingForm && stream.id == TUBING_FILLED_ID

const val TUBING_FILLED_ID = 1

fun tubingStep(f: TubingFacts): TubingStep = when {
    f.exitAsked && f.filled -> TubingStep.DONE
    f.exitAsked -> TubingStep.EXITING
    f.insulin == Insulin.RUNNING -> TubingStep.STOP_INSULIN
    f.entered -> TubingStep.FILLING
    f.insulin == Insulin.STOPPED -> TubingStep.START
    else -> TubingStep.STOP_INSULIN
}

enum class FillLook { NOT_YET, HOLDING, RELEASED }

/**
 * The pump sends "released" only after a press, so a message of either kind proves that one happened, even if it came
 * while the screen was off.
 */
fun fillLook(button: Button): FillLook = when (button) {
    Button.DOWN -> FillLook.HOLDING
    Button.UP -> FillLook.RELEASED
    Button.UNKNOWN -> FillLook.NOT_YET
}

/** Ending the fill needs a finger off the pump's button, after at least one fill, and no alert in the way. */
fun mayCompleteTubing(look: FillLook, gate: NotesGate): Boolean = look == FillLook.RELEASED && gate == NotesGate.Open

// How long a step waits for the pump's word before the page says that it has not come. How long the pump really takes is
// not documented, so nothing more is claimed then, and a word that comes later still counts.

const val READY_WAIT_SECONDS = 60L

/** Counted from the pump's last message about its check. */
const val DETECT_WAIT_SECONDS = 60L
const val EXIT_CONFIRM_SECONDS = 20L
const val FILL_WAIT_SECONDS = 90L
const val START_WAIT_SECONDS = 30L

// --- Fill cannula -------------------------------------------------------------------------------------------------------

enum class CannulaStep(val number: Int) { STOP_INSULIN(1), AMOUNT(2), FILLING(3), DONE(4) }

const val CANNULA_STEPS = 4

data class CannulaFacts(
    val insulin: Insulin,
    /** Tenths of a unit that were sent, or null when nothing was sent in this run. */
    val sentTenths: Int?,
    /** Fresh message "cannula filled". */
    val filled: Boolean,
)

fun cannulaStep(f: CannulaFacts): CannulaStep = when {
    f.sentTenths != null && f.filled -> CannulaStep.DONE
    f.sentTenths != null -> CannulaStep.FILLING
    f.insulin == Insulin.STOPPED -> CannulaStep.AMOUNT
    else -> CannulaStep.STOP_INSULIN
}

// --- The amount for the cannula ------------------------------------------------------------------------------------------
// Whole tenths of a unit, so that what is shown, what is confirmed and what is sent are one number.

const val PRIME_MIN_TENTHS = 1
const val PRIME_MAX_TENTHS = 20
const val PRIME_DEFAULT_TENTHS = 3

fun stepPrime(tenths: Int, by: Int): Int = (tenths + by).coerceIn(PRIME_MIN_TENTHS, PRIME_MAX_TENTHS)

fun primeText(tenths: Int): String = "${tenths / 10}.${tenths % 10}"

/** The pump takes thousandths of a unit. 0.7 units is 700, not 699. */
fun primeMilliunits(tenths: Int): Int = tenths * 100

// --- Leaving in the middle ---------------------------------------------------------------------------------------------

/**
 * What leaving a workflow page involves.
 * @property ask the user is asked first
 * @property sendExit the pump is told to leave its mode
 */
data class LeaveRule(val ask: Boolean, val sendExit: Boolean)

/**
 * @param modeMaybeOpen the pump is in the mode, or may be: the request was sent and no answer is known
 * @param exitPossible leaving the mode is still something to ask for (not already asked, not finished)
 * @param finished the workflow ended
 */
fun leaveRule(modeMaybeOpen: Boolean, exitPossible: Boolean, finished: Boolean, insulin: Insulin): LeaveRule {
    val exit = modeMaybeOpen && exitPossible && !finished
    val stopped = insulin == Insulin.STOPPED
    return LeaveRule(ask = exit || stopped || (modeMaybeOpen && !finished), sendExit = exit)
}
