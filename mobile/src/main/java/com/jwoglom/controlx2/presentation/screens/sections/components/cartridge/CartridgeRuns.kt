package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * One go at a workflow, from the moment its page opens to the moment it is finished or ended.
 *
 * The pump's progress messages stay in the store after they were used, so [baseline] keeps the ones that were there at
 * the start: they are old and never count (see [fresh]). The run itself lives as long as the app's process, so leaving
 * the page by a tab and coming back goes on where it was.
 */
@Stable
class WorkflowRun(val workflow: Workflow, val baseline: List<Any?>) {
    /** The pump said yes to entering the mode. */
    var entered by mutableStateOf(false)

    /** The request to enter was sent and its answer is not known, or did not come. The pump may be in the mode. */
    var enterUncertain by mutableStateOf(false)

    /** The request to leave the mode (or "cartridge is in", or "finish tubing") was sent in this run. */
    var exitAsked by mutableStateOf(false)

    /** The pump said yes to it. */
    var exitAccepted by mutableStateOf(false)
    var exitAskedAtMs by mutableStateOf(0L)

    /** Tenths of a unit sent for the cannula in this run. */
    var sentTenths by mutableStateOf<Int?>(null)

    /** Insulin was started again from this page. */
    var resumed by mutableStateOf(false)

    val modeMaybeOpen: Boolean get() = entered || enterUncertain

    /** Something was sent to the pump in this run. Before that, leaving the page forgets the run. */
    val started: Boolean get() = entered || enterUncertain || exitAsked || sentTenths != null
}

/** The runs that are open. Nothing is stored on disk: a restart forgets them, and the pump's own report takes over. */
object CartridgeRuns {
    private val runs = mutableMapOf<Workflow, WorkflowRun>()

    /** The run in progress, or a new one whose baseline is [baseline], taken now. */
    fun open(workflow: Workflow, baseline: () -> List<Any?>): WorkflowRun =
        runs.getOrPut(workflow) { WorkflowRun(workflow, baseline()) }

    /** The workflow that was started and not ended. */
    fun active(): Workflow? = runs.values.firstOrNull { it.started }?.workflow

    /** Called when a page closes: a run that sent nothing is dropped, so old baselines never outlive their page. */
    fun leave(workflow: Workflow) {
        if (runs[workflow]?.started == false) runs.remove(workflow)
    }

    fun close(workflow: Workflow) {
        runs.remove(workflow)
    }

    internal fun clearAll() = runs.clear()
}
