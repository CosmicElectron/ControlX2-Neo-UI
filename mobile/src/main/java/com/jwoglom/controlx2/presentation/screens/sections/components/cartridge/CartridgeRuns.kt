package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import androidx.compose.runtime.mutableIntStateOf
import android.os.SystemClock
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
class WorkflowRun(val workflow: Workflow, baseline: List<Any?>, broken: Boolean = false) {
    var baseline by mutableStateOf(baseline)
        private set

    /** This run took the place of one that ended because the pump gives insulin again. */
    var broken by mutableStateOf(broken)

    /** The pump said yes to entering the mode. */
    var entered by mutableStateOf(false)

    /** The request to enter was sent and its answer is not known, or did not come. The pump may be in the mode. */
    var enterUncertain by mutableStateOf(false)

    /** The request to leave the mode (or "cartridge is in", or "finish tubing") was sent in this run. */
    var exitAsked by mutableStateOf(false)

    /** The pump said yes to it. */
    var exitAccepted by mutableStateOf(false)

    /** Tenths of a unit sent for the cannula in this run. */
    var sentTenths by mutableStateOf<Int?>(null)

    /** The pump did not answer the fill, so it may have begun or not. */
    var silent by mutableStateOf(false)

    /** Insulin was started again from this page. */
    var resumed by mutableStateOf(false)

    /** The pump said that it is done. Such a run is forgotten when its page closes. */
    var finished by mutableStateOf(false)

    private var waitUntil by mutableStateOf<Long?>(null)
    internal var touchedAt = CartridgeRuns.clock()

    /** The step waits for the pump's word from now on, for so long. */
    fun waitFor(seconds: Long) {
        touchedAt = CartridgeRuns.clock()
        waitUntil = touchedAt + seconds * 1000
    }

    fun stopWaiting() {
        waitUntil = null
    }

    val waiting: Boolean get() = waitUntil != null

    /** The pump's word has not come in time. */
    val overdue: Boolean get() = waitUntil?.let { CartridgeRuns.clock() >= it } == true

    /** What is in the store now is old: called just before the request whose outcome comes as message [index]. */
    fun forgetMessage(index: Int, current: Any?) {
        baseline = baseline.mapIndexed { i, old -> if (i == index) current else old }
    }

    val modeMaybeOpen: Boolean get() = entered || enterUncertain

    /** Something was sent to the pump in this run. Before that, leaving the page forgets the run. */
    val started: Boolean get() = entered || enterUncertain || exitAsked || sentTenths != null
}

/**
 * The runs that are open. Nothing is stored on disk: a restart forgets them, and the pump's own report takes over. They
 * are forgotten too when their page closes after the pump said "done", after [FORGET_AFTER_MS] without anything new, and
 * when another pump connects.
 */
object CartridgeRuns {
    private const val FORGET_AFTER_MS = 2 * 60 * 60 * 1000L

    /** Milliseconds that only go forward, whatever is done to the phone's clock. */
    internal var clock: () -> Long = SystemClock::elapsedRealtime

    private val runs = mutableMapOf<Workflow, WorkflowRun>()
    private var pump: String? = null

    /** Changes when a run was replaced, so that an open page takes the new one. */
    var version by mutableIntStateOf(0)
        private set

    private fun current(workflow: Workflow): WorkflowRun? {
        val run = runs[workflow] ?: return null
        if (clock() - run.touchedAt < FORGET_AFTER_MS) return run
        runs.remove(workflow)
        return null
    }

    /** The run in progress, or a new one whose baseline is [baseline], taken now. */
    fun open(workflow: Workflow, baseline: () -> List<Any?>): WorkflowRun =
        current(workflow) ?: WorkflowRun(workflow, baseline()).also { runs[workflow] = it }

    /** The workflow that was started and not ended. One whose wait led to nothing does not hold up the others. */
    fun active(): Workflow? =
        Workflow.entries.firstOrNull { w -> current(w)?.let { it.started && !it.finished && !it.overdue } == true }

    /** Called when a page closes: a run that sent nothing or is finished is dropped, so it never opens again at its end. */
    fun leave(workflow: Workflow) {
        val run = runs[workflow] ?: return
        if (!run.started || run.finished) runs.remove(workflow)
    }

    fun close(workflow: Workflow) {
        runs.remove(workflow)
    }

    /** The pump gives insulin, so nothing is going on in it. What was begun and not finished is over. */
    fun insulinRuns(baseline: (Workflow) -> List<Any?>) {
        val over = runs.values.filter { it.started && !it.finished }.map { it.workflow }
        over.forEach { runs[it] = WorkflowRun(it, baseline(it), broken = true) }
        if (over.isNotEmpty()) version++
    }

    /** @return true when this is another pump than before, so everything remembered was about that one and is dropped. */
    fun connectedTo(name: String?): Boolean {
        if (name.isNullOrBlank() || name == pump) return false
        val changed = pump != null
        pump = name
        if (changed) {
            runs.clear()
            version++
        }
        return changed
    }

    internal fun clearAll() {
        runs.clear()
        pump = null
        clock = SystemClock::elapsedRealtime
    }
}
