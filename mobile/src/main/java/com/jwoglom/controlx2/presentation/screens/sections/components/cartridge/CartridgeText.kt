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

/** Written from chapter 6 of Tandem's t:slim X2 user guide. The pump's guide comes first. */
val tslimGuide = listOf(
    GuideStep(
        "Get a filled cartridge ready",
        "Fill a new cartridge with insulin and have the tubing and a new infusion set at hand.",
    ),
    GuideStep(
        "Take the tubing off your body",
        "Disconnect the infusion set from your body before you touch the cartridge, and keep it off until the tubing is filled.",
    ),
    GuideStep(
        "Change the cartridge",
        "Agree that insulin stops. Take the old cartridge out, slide the new one on and tap the unlock icon. The pump then checks it.",
        path = "Options, then Load, then Change Cartridge",
    ),
    GuideStep(
        "Fill the tubing",
        "Choose New. Connect the tubing to the cartridge, hold the pump upright and tap Start. Insulin runs until you tap Stop, so tap it after 3 drops have come out of the end. Then tap Done.",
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
    Workflow.CHANGE_CARTRIDGE -> "Swap the old cartridge for a new one"
    Workflow.FILL_TUBING -> "Fill the new tubing, off your body"
    Workflow.FILL_CANNULA -> "Fill the soft tube, on your body"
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

/** @param overdue the pump has not said what this step waits for. Nothing is claimed then. */
fun changeCopy(step: ChangeStep, percent: Int? = null, overdue: Boolean = false): StepCopy = when (step) {
    ChangeStep.STOP_INSULIN -> stopInsulinCopy("Changing the cartridge", Insulin.RUNNING)
    ChangeStep.START -> StepCopy(
        "Get ready",
        "Insulin is stopped. Take the infusion set off your body, have a filled cartridge at hand, and clear every alert on the pump.",
    )
    ChangeStep.WAITING -> if (overdue) {
        StepCopy("The pump has not said it is ready", "Do not touch the cartridge yet. Look at the pump. Then end the change below, or close this page and start again.")
    } else StepCopy("The pump is getting ready", "Wait. The pump says when the cartridge can come out.")
    ChangeStep.SWAP -> StepCopy(
        "Change the cartridge now",
        "The pump is ready.",
        listOf("Take out the old cartridge.", "Put in the new cartridge and lock it.", "Then tap the button below."),
    )
    ChangeStep.DETECTING -> if (overdue) {
        StepCopy("The pump has not confirmed the cartridge", "It has said nothing more about its check. Look at the pump before you go on.")
    } else StepCopy(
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

/**
 * @param silent the pump did not answer the request, so it may be filling or not
 * @param overdue it has not said "filled" for too long
 */
fun cannulaCopy(step: CannulaStep, sentTenths: Int?, resumed: Boolean, silent: Boolean = false, overdue: Boolean = false): StepCopy = when (step) {
    CannulaStep.STOP_INSULIN -> stopInsulinCopy("Filling the cannula", Insulin.RUNNING)
    CannulaStep.AMOUNT -> StepCopy(
        "How much for the cannula?",
        "Use the amount in your infusion set's instructions.",
    )
    CannulaStep.FILLING -> {
        val units = primeText(sentTenths ?: PRIME_DEFAULT_TENTHS)
        when {
            overdue -> StepCopy(
                "The pump has not confirmed the fill",
                "The app asked for $units units. It is not known whether they went into your body. Look at the pump before you fill again.",
            )
            silent -> StepCopy("Is the pump filling?", "The app asked for $units units and the pump has not answered.")
            else -> StepCopy("Filling the cannula", "$units units were sent. The pump fills it by itself, and the app cannot stop it.")
        }
    }
    CannulaStep.DONE -> if (resumed) {
        StepCopy("Insulin is running", "The cannula is filled and the pump gives insulin again.")
    } else {
        StepCopy("Cannula is filled", "${primeText(sentTenths ?: PRIME_DEFAULT_TENTHS)} units went into your body. Insulin is still stopped until you start it.")
    }
}

/** The button that ends a wait that led to nothing. */
const val GIVE_UP = "I looked at the pump, close this"

const val BROKEN_TITLE = "Insulin is running"
const val BROKEN_TEXT = "The pump gives insulin again, so what was begun here is over. The app does not know how it ended. Start again from the first step if you need to."

// --- Leaving ------------------------------------------------------------------------------------------------------------

data class LeaveWords(val title: String, val text: String, val confirm: String, val stay: String)

/** What leaving says, including what the pump is left in. [unsure]: its word has not come, so nothing is said about it. */
fun leaveWords(w: Workflow, rule: LeaveRule, insulin: Insulin, filling: Boolean = false, detecting: Boolean = false, unsure: Boolean = false): LeaveWords {
    val stopped = if (insulin == Insulin.STOPPED) " Insulin stays stopped until you start it." else ""
    return when {
        unsure && !rule.sendExit -> LeaveWords(
            "Leave without the pump's word?",
            "The app does not know what the pump is doing. Look at the pump first.$stopped",
            "Leave",
            "Stay",
        )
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
