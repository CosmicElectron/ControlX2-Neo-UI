package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import java.time.Duration
import java.time.Instant

// What the cartridge pages know about the pump, as plain values. Nothing here draws anything or talks to the pump,
// so every rule can be tested.

enum class Workflow { CHANGE_CARTRIDGE, FILL_TUBING, FILL_CANNULA }

/** What the pump says about its insulin. Only [STOPPED] lets a mode or a fill start. */
enum class Insulin {
    RUNNING,
    /** Stopped by a person, at the pump or from here. */
    STOPPED,
    /** Basal-IQ paused it by itself. It can start again by itself, so it does not count as stopped. */
    PAUSED_BY_BASAL_IQ,
    UNKNOWN,
}

fun insulinOf(status: BasalStatus?): Insulin = when (status) {
    BasalStatus.PUMP_SUSPENDED -> Insulin.STOPPED
    BasalStatus.BASALIQ_SUSPENDED -> Insulin.PAUSED_BY_BASAL_IQ
    null, BasalStatus.UNKNOWN -> Insulin.UNKNOWN
    else -> Insulin.RUNNING
}

// --- Where the pump is in loading --------------------------------------------------------------------------------------

data class LoadReport(
    val state: LoadStatusResponse.LoadState,
    val active: Boolean,
    val tubing: LoadStatusResponse.PrimeTubingStatus?,
)

fun loadReport(r: LoadStatusResponse?): LoadReport? {
    if (r == null) return null
    val state = r.loadState?.takeIf { it != LoadStatusResponse.LoadState.UNKNOWN } ?: LoadStatusResponse.LoadState.fromId(r.loadStateId)
    return LoadReport(state, r.isLoadingActive, r.primeTubingStatus)
}

/** The pump says it is in fill mode and can be asked to leave it. */
fun LoadReport?.pumpInFillMode(): Boolean =
    this?.tubing == LoadStatusResponse.PrimeTubingStatus.ENTERED_CAN_EXIT ||
        this?.tubing == LoadStatusResponse.PrimeTubingStatus.ENTERED_CANNOT_EXIT

/** What the app itself knows about a mode, apart from what the pump reports. */
data class AppMemory(
    val inChangeMode: Boolean = false,
    val inFillMode: Boolean = false,
    /** A workflow that was started on this page and not finished. */
    val runInProgress: Workflow? = null,
)

/**
 * Which workflow the pump is waiting for, if any. While one is demanded, the others stay shut.
 * Memory only counts where the pump does not say.
 */
fun demandedWorkflow(load: LoadReport?, memory: AppMemory): Workflow? {
    val state = load?.state
    if (load != null && !load.active &&
        (state == LoadStatusResponse.LoadState.PRIME_NUDGE || state == LoadStatusResponse.LoadState.PRIME_CANNULA)
    ) return null
    when (state) {
        LoadStatusResponse.LoadState.CHANGE_CARTRIDGE -> return Workflow.CHANGE_CARTRIDGE
        LoadStatusResponse.LoadState.LOAD_CARTRIDGE, LoadStatusResponse.LoadState.PRIME_TUBING -> return Workflow.FILL_TUBING
        LoadStatusResponse.LoadState.PRIME_CANNULA, LoadStatusResponse.LoadState.PRIME_NUDGE -> return Workflow.FILL_CANNULA
        else -> {}
    }
    return when {
        memory.inFillMode -> Workflow.FILL_TUBING
        memory.inChangeMode -> Workflow.CHANGE_CARTRIDGE
        else -> memory.runInProgress
    }
}

data class MenuRow(val enabled: Boolean, val inProgress: Boolean)

/** One row of the menu for each workflow. A row is open when nothing is demanded, or when it is the demanded one. */
fun menuRow(workflow: Workflow, demanded: Workflow?): MenuRow = MenuRow(
    enabled = demanded == null || demanded == workflow,
    inProgress = demanded == workflow,
)

// --- Results that must belong to this run -------------------------------------------------------------------------------

/**
 * Pump messages stay in the store after they were used. One that was already there when the run began is old and must
 * not count: otherwise a second run would open at "done". Messages are compared by identity, because every message the
 * pump sends is a new object, even when it says the same.
 */
fun <T : Any> fresh(current: T?, atStart: Any?): T? = if (current != null && current !== atStart) current else null

// --- Alerts that stand in the way ---------------------------------------------------------------------------------------

enum class NoteKind(val label: String) {
    ALERT("Alert"), ALARM("Alarm"), REMINDER("Reminder"), CGM_ALERT("Sensor alert"), MALFUNCTION("Malfunction"),
}

data class Note(val kind: NoteKind, val title: String, val detail: String?, val key: Any)

/** "LOW_INSULIN_ALERT" as people read it: "Low insulin alert". */
fun humanize(code: String): String =
    code.trim().lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

fun noteOf(n: NotificationEnum): Note? = when (n) {
    is AlertStatusResponse.AlertResponseType -> Note(NoteKind.ALERT, humanize(n.name), n.description?.takeIf { it.isNotBlank() }, n)
    is AlarmStatusResponse.AlarmResponseType -> Note(NoteKind.ALARM, humanize(n.name), n.description?.takeIf { it.isNotBlank() }, n)
    is ReminderStatusResponse.ReminderType -> Note(NoteKind.REMINDER, humanize(n.name), null, n)
    is CGMAlertStatusResponse.CGMAlert -> Note(NoteKind.CGM_ALERT, humanize(n.name), null, n)
    is HighestAamResponse -> Note(NoteKind.MALFUNCTION, "Malfunction ${n.errorString}", "The app cannot clear this. Tandem support can help, quote the code.", n)
    else -> null
}

/** Whether the app has heard the pump on alerts, and how long ago. Without it, "none" must not be believed. */
fun notesKnown(readAt: Instant?, now: Instant, maxAge: Duration = Duration.ofMinutes(2)): Boolean =
    readAt != null && Duration.between(readAt, now) <= maxAge

sealed interface NotesGate {
    /** Nothing in the way, and the pump has been asked. */
    data object Open : NotesGate

    /** Not asked yet, or no answer lately. */
    data object Unknown : NotesGate
    data class Blocked(val count: Int) : NotesGate
}

fun notesGate(known: Boolean, count: Int): NotesGate = when {
    !known -> NotesGate.Unknown
    count > 0 -> NotesGate.Blocked(count)
    else -> NotesGate.Open
}

/** Alerts can be cleared from a phone only on a Mobi. */
fun canClearHere(mobi: Boolean, note: Note): Boolean = mobi && note.kind != NoteKind.MALFUNCTION
