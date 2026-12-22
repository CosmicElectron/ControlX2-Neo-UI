package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// All the words of the cartridge pages. Plain functions, so they can be tested without drawing anything.

// --- The t:slim X2 page: what to do on the pump ------------------------------------------------------------------------

data class GuideStep(val title: String, val text: String, val path: String? = null)

/** Written from Tandem's own quick references for the t:slim X2. The pump's guide comes first. */
val tslimGuide = listOf(
    GuideStep(
        "Get a filled cartridge ready",
        "Fill a new cartridge with insulin and have the tubing and a new infusion set at hand.",
    ),
    GuideStep(
        "Take the tubing off your body",
        "Disconnect the infusion set from your body before you touch the cartridge. The pump pushes insulin through the tubing, and anything connected to you would get it.",
    ),
    GuideStep(
        "Change the cartridge",
        "Tap Change Cartridge and agree that insulin stops. Take the old cartridge out, connect the tubing to the new one, and follow the screens.",
        path = "Options, then Load, then Change Cartridge",
    ),
    GuideStep(
        "Fill the tubing",
        "Choose New and follow the screens. Hold the pump's button until a drop shows at the end of the tubing.",
        path = "Options, then Load, then Fill Tubing",
    ),
    GuideStep(
        "Put the new infusion set on",
        "Insert it and connect the filled tubing to it.",
    ),
    GuideStep(
        "Fill the cannula",
        "Choose the amount for your infusion set. Steel needles have no cannula, so skip this step with them.",
        path = "Options, then Load, then Fill Cannula",
    ),
    GuideStep(
        "Start insulin again",
        "Tap Done on the pump when it offers it. Check that the pump shows insulin running again.",
    ),
)

const val TSLIM_GUIDE_FIRST = "Do these on the pump itself. Its own user guide and the steps on its screen come first; this list only helps you keep your place."
const val TSLIM_WHY = "A t:slim X2 takes only boluses and some settings from a phone. Stopping insulin, changing the cartridge and filling are done on the pump."
const val DISCONNECT_TITLE = "Disconnect the tubing from your body first"
const val DISCONNECT_CARTRIDGE_TEXT = "Take the infusion set off your body before you touch the cartridge."
const val DISCONNECT_TEXT = "Filling pushes insulin through the whole tubing. If it is still connected to you, that insulin goes into your body."

// --- Last fills (read from the pump's own history) ---------------------------------------------------------------------

enum class FillKind(val label: String) { CARTRIDGE("Cartridge"), TUBING("Tubing"), CANNULA("Cannula") }

data class FillEvent(val kind: FillKind, val at: Instant, val units: Float)

/** The newest event of each kind. */
fun lastFills(events: List<FillEvent>): Map<FillKind, FillEvent> =
    events.groupBy { it.kind }.mapValues { (_, list) -> list.maxBy { it.at } }

private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)

/** "2 days ago" is the answer; the date stands under it. */
fun fillAgo(at: Instant, now: Instant): String {
    val minutes = Duration.between(at, now).toMinutes()
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 48 * 60 -> "1 day ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

fun fillDate(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    LocalDateTime.ofInstant(at, zone).format(dayFormat).replace("AM", "am").replace("PM", "pm")

/** The amount a fill took, in units: "0.30 u". */
fun fillUnits(units: Float): String = String.format(Locale.US, "%.2f u", units)

/** For the cartridge the pump logs the amount it showed at the time: whole units. */
fun cartridgeUnits(units: Float): String = "${Math.round(units)} u"

// --- Menu ---------------------------------------------------------------------------------------------------------------

fun workflowTitle(w: Workflow): String = when (w) {
    Workflow.CHANGE_CARTRIDGE -> "Change cartridge"
    Workflow.FILL_TUBING -> "Fill tubing"
    Workflow.FILL_CANNULA -> "Fill cannula"
}

fun workflowAbout(w: Workflow): String = when (w) {
    Workflow.CHANGE_CARTRIDGE -> "Take out the old cartridge and put in a new one"
    Workflow.FILL_TUBING -> "Push insulin through the new tubing, off your body"
    Workflow.FILL_CANNULA -> "Fill the soft tube of a new infusion set, on your body"
}

/** What a row says: how it helps, or why it is shut, or that it is the one to go on with. */
fun menuRowText(w: Workflow, row: MenuRow, demanded: Workflow?): String = when {
    row.inProgress -> "Not finished. Go on here."
    !row.enabled -> "Finish " + workflowTitle(demanded ?: w).lowercase() + " first."
    else -> workflowAbout(w)
}

// --- Insulin state ------------------------------------------------------------------------------------------------------

const val STOPPED_TITLE = "Insulin is stopped"
const val STOPPED_TEXT = "No basal insulin is given until you start it again."

fun insulinLine(i: Insulin): String = when (i) {
    Insulin.STOPPED -> "Insulin is stopped"
    Insulin.RUNNING -> "Insulin is running"
    Insulin.PAUSED_BY_BASAL_IQ -> "Paused by Basal-IQ"
    Insulin.UNKNOWN -> "Insulin state not known yet"
}

fun insulinWord(i: Insulin): String = when (i) {
    Insulin.STOPPED -> "Stopped"
    Insulin.RUNNING -> "Running"
    Insulin.PAUSED_BY_BASAL_IQ -> "Paused by Basal-IQ"
    Insulin.UNKNOWN -> "Not known yet"
}

// --- What a step says ---------------------------------------------------------------------------------------------------

/** A step as the user reads it: one large line, a few plain words, and what the pump says now. */
data class StepCopy(
    val title: String,
    val text: String,
    /** Numbered lines for a step that is a short list of things to do. */
    val numbered: List<String> = emptyList(),
)

const val STOP_TEXT_IQ = "Basal-IQ has paused insulin on its own, and it may start again by itself. Stop it yourself first."

fun stopInsulinCopy(what: String, insulin: Insulin) = StepCopy(
    "Stop insulin first",
    (if (insulin == Insulin.PAUSED_BY_BASAL_IQ) "$STOP_TEXT_IQ " else "") +
        "$what needs insulin stopped. The pump gives no basal until you start it again.",
)

fun changeCopy(step: ChangeStep, percent: Int? = null): StepCopy = when (step) {
    ChangeStep.STOP_INSULIN -> stopInsulinCopy("Changing the cartridge", Insulin.RUNNING)
    ChangeStep.START -> StepCopy(
        "Get ready",
        "Insulin is stopped. Take the infusion set off your body, have a filled cartridge at hand, and clear every alert on the pump.",
    )
    ChangeStep.WAITING -> StepCopy("The pump is getting ready", "Wait. The pump says when the cartridge can come out.")
    ChangeStep.SWAP -> StepCopy(
        "Change the cartridge now",
        "The pump is ready.",
        listOf("Take out the old cartridge.", "Put in the new, filled cartridge and lock it.", "Then tap the button below."),
    )
    ChangeStep.DETECTING -> StepCopy(
        "The pump is checking the cartridge",
        if (percent != null) "It is measuring the insulin in the new cartridge. Wait until it is done." else "It is checking what it has been given. Wait until it is done.",
    )
    ChangeStep.DONE -> StepCopy(
        "Cartridge change finished",
        "Insulin is still stopped. Next fill the tubing, then the cannula, then start insulin.",
    )
}

fun tubingCopy(step: TubingStep, look: FillLook, unconfirmed: Boolean = false): StepCopy = when (step) {
    TubingStep.STOP_INSULIN -> stopInsulinCopy("Filling the tubing", Insulin.RUNNING)
    TubingStep.START -> StepCopy(
        "Fill the tubing",
        "Take the infusion set off your body and keep the tubing away from it. Clear every alert on the pump, then start.",
    )
    TubingStep.FILLING -> when (look) {
        FillLook.NOT_YET -> StepCopy("Hold the button on the pump", "Hold it until a drop shows at the end of the tubing, then let go.")
        FillLook.HOLDING -> StepCopy("Keep holding", "Let go when you see a drop at the end of the tubing.")
        FillLook.RELEASED -> StepCopy("Is there a drop at the end of the tubing?", "If not, hold the pump's button again. If there is, finish below.")
    }
    TubingStep.EXITING -> if (unconfirmed) {
        StepCopy("The pump has not confirmed", "The pump took the request but has not said the tubing is filled. Look at the pump's screen before you go on.")
    } else {
        StepCopy("Finishing", "Waiting for the pump to say the tubing is filled.")
    }
    TubingStep.DONE -> StepCopy(
        "Tubing is filled",
        "Insulin is still stopped. Put the new infusion set on your body, then fill the cannula.",
    )
}

fun cannulaCopy(step: CannulaStep, sentTenths: Int?, resumed: Boolean): StepCopy = when (step) {
    CannulaStep.STOP_INSULIN -> stopInsulinCopy("Filling the cannula", Insulin.RUNNING)
    CannulaStep.AMOUNT -> StepCopy(
        "How much for the cannula?",
        "The filled tubing must be connected to the new infusion set on your body. Choose the amount from your infusion set's instructions.",
    )
    CannulaStep.FILLING -> StepCopy(
        "Filling the cannula",
        "${primeText(sentTenths ?: PRIME_DEFAULT_TENTHS)} units were sent. The pump fills it by itself, and the app cannot stop it.",
    )
    CannulaStep.DONE -> if (resumed) {
        StepCopy("Insulin is running", "The cannula is filled and the pump gives insulin again.")
    } else {
        StepCopy("Cannula is filled", "${primeText(sentTenths ?: PRIME_DEFAULT_TENTHS)} units went into your body. Insulin is still stopped until you start it.")
    }
}

// --- Leaving ------------------------------------------------------------------------------------------------------------

data class LeaveWords(val title: String, val text: String, val confirm: String, val stay: String)

/** What leaving says, including what the pump is left in. */
fun leaveWords(w: Workflow, rule: LeaveRule, insulin: Insulin, filling: Boolean = false, detecting: Boolean = false): LeaveWords {
    val stopped = if (insulin == Insulin.STOPPED) " Insulin stays stopped until you start it." else ""
    return when {
        filling -> LeaveWords(
            "Leave while it fills?",
            "The pump keeps filling the cannula. The app cannot stop it.$stopped",
            "Leave",
            "Stay",
        )
        detecting -> LeaveWords(
            "Leave while the pump checks?",
            "The pump keeps checking the cartridge by itself.$stopped",
            "Leave",
            "Stay",
        )
        rule.sendExit && w == Workflow.CHANGE_CARTRIDGE -> LeaveWords(
            "End the cartridge change?",
            "The pump leaves cartridge change and checks the cartridge it finds, so put one in first.$stopped",
            "End cartridge change",
            "Stay",
        )
        rule.sendExit -> LeaveWords(
            "End the tubing fill?",
            "The pump leaves fill mode. Insulin that was already pushed through stays in the tubing.$stopped",
            "End tubing fill",
            "Stay",
        )
        else -> LeaveWords("Leave with insulin stopped?", "Nothing is running on the pump now.$stopped", "Leave", "Stay")
    }
}

// --- Words for what happens to a request that did not go through --------------------------------------------------------

const val DELIVERY_OFF_TITLE = "Insulin delivery actions are off"
const val DELIVERY_OFF_TEXT = "This app is not allowed to stop, start or fill from here. Turn them on in Settings if you want to."
const val OUT_OF_REACH_TITLE = "The pump is out of reach"
const val OUT_OF_REACH_TEXT = "What you see may be old, and nothing can be sent until it is back."
