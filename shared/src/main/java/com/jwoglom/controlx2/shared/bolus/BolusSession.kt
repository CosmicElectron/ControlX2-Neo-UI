package com.jwoglom.controlx2.shared.bolus

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionReleaseResponse
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/**
 * The bolus page's memory: what is typed, what the pump has answered, and the bolus that follows from it.
 *
 * Nothing is worked out from old numbers. The pump is asked for insulin on board, glucose and settings every time the
 * page opens or comes back, and every minute while it stays open.
 *
 * @param askPump asks for the three answers in [BolusAnswers]. True for the first time, when nothing from a cache will
 * do, false for a repeat.
 */
@Stable
class BolusSession(
    private val scope: CoroutineScope,
    port: BolusPort,
    private val now: () -> Instant = Instant::now,
    private val askPump: (first: Boolean) -> Unit,
) {
    val flow = BolusFlow(scope, port, now)

    var isOpen by mutableStateOf(false)
        private set
    var input by mutableStateOf(BolusInput())
        private set
    var declined by mutableStateOf(emptySet<CorrectionKind>())
        private set
    var answers by mutableStateOf(BolusAnswers())
        private set

    /** Everything has been answered since the page opened or came back, and not too long ago. */
    var fresh by mutableStateOf(false)
        private set

    private enum class Part { SNAPSHOT, GLUCOSE, CLOCK }

    private val missing = mutableSetOf<Part>()
    private val answeredAt = mutableMapOf<Part, Instant>()
    private var loader: Job? = null
    private var leftAt: Instant? = null

    // --- The page -----------------------------------------------------------------------------------------------------------------

    /** Opens on a bolus that is still under way, or whose result has not been read, if there is one. Otherwise empty. */
    fun open(prefill: BolusInput? = null) {
        isOpen = true
        leftAt = null
        if (flow.stage.isUnderWay || flow.stage is BolusStage.Finished) return
        flow.backToEditing()
        input = prefill ?: BolusInput()
        declined = emptySet()
        load()
    }

    /** Forgets what was typed. A bolus under way goes on, and stays in [flow]. */
    fun close() {
        isOpen = false
        loader?.cancel()
        flow.backToEditing()
        flow.done()
        input = BolusInput()
        declined = emptySet()
        answers = BolusAnswers()
        fresh = false
    }

    fun appLeft() {
        if (!isOpen) return
        leftAt = now()
        loader?.cancel()
        fresh = false
        flow.backToEditing()
    }

    /** What was typed survives a look at another app, but not half an afternoon. The pump is asked again either way. */
    fun appBack() {
        if (!isOpen) return
        val away = Duration.between(leftAt ?: return, now())
        leftAt = null
        if (away > KEEP_TYPED_FOR) {
            input = BolusInput()
            declined = emptySet()
        }
        if (!flow.stage.isUnderWay && flow.stage !is BolusStage.Finished) load()
    }

    fun type(change: (BolusInput) -> BolusInput) {
        input = change(input)
    }

    /** An answer counts for one kind of correction. A different kind, after other numbers, is a new question. */
    fun useCorrection(kind: CorrectionKind, use: Boolean) {
        declined = if (use) declined - kind else declined + kind
    }

    fun plan(unit: GlucoseUnit, gate: BolusGate): BolusPlan? =
        planBolus(input, unit, answers, declined, gate.copy(fresh = fresh), now())

    fun deliver(plan: BolusPlan?) {
        BolusOrder.from(plan, answers)?.let(flow::deliver)
    }

    /** Something the dose depends on has changed. Asks again behind the scenes; the numbers on screen stay until then. */
    fun refresh() {
        if (isOpen && loader?.isActive == true && missing.isEmpty() && flow.stage == BolusStage.Editing) askPump(true)
    }

    // --- The pump's answers ---------------------------------------------------------------------------------------------------------

    /**
     * Every fresh answer of the pump goes through here.
     * @return true when it is a yes or no that the bolus page shows, so that nothing else has to.
     */
    fun onPumpMessage(message: Message): Boolean {
        when (message) {
            is BolusCalcDataSnapshotResponse -> got(Part.SNAPSHOT) { it.copy(snapshot = message) }
            is LastBGResponse -> got(Part.GLUCOSE) { it.copy(lastGlucose = message) }
            is TimeSinceResetResponse -> got(Part.CLOCK) { it.copy(timeSinceReset = message) }
            is CurrentBolusStatusResponse -> flow.onCurrent(message)
            is LastBolusStatusAbstractResponse -> flow.onLast(message)
            is CancelBolusResponse -> flow.onCancelled(message)
            // Given back or not, there is nothing for the user to do about it.
            is BolusPermissionReleaseResponse -> return true
            is BolusPermissionResponse -> {
                val shown = flow.stage is BolusStage.Confirming
                flow.onPermission(message)
                return shown
            }
            is InitiateBolusResponse -> {
                val shown = flow.stage is BolusStage.Sending || flow.stage is BolusStage.Stopping
                flow.onInitiated(message)
                return shown
            }
        }
        return false
    }

    private fun got(part: Part, change: (BolusAnswers) -> BolusAnswers) {
        if (!isOpen) return
        answers = change(answers)
        missing -= part
        answeredAt[part] = now()
        if (missing.isEmpty() && loader?.isActive == true) fresh = true
    }

    private fun load() {
        fresh = false
        missing += Part.values()
        loader?.cancel()
        loader = scope.launch {
            askPump(true)
            var sinceAsked = 0
            var wasBusy = false
            while (isActive) {
                delay(STEP_MS)
                sinceAsked += STEP_MS.toInt()
                if (flow.stage != BolusStage.Editing) {
                    wasBusy = true
                    continue
                }
                val age = answeredAt.values.minOrNull()?.let { Duration.between(it, now()) } ?: Duration.ZERO
                when {
                    missing.isNotEmpty() -> if (sinceAsked >= RETRY_MS) {
                        askPump(false)
                        sinceAsked = 0
                    }
                    wasBusy || (age >= RENEW_AFTER && sinceAsked >= RENEW_RETRY_MS) -> {
                        askPump(true)
                        sinceAsked = 0
                        wasBusy = false
                    }
                }
                if (missing.isEmpty()) fresh = age < STALE_AFTER
            }
        }
    }

    companion object {
        private const val STEP_MS = 250L
        internal const val RETRY_MS = 2500
        private const val RENEW_RETRY_MS = 10_000
        private val RENEW_AFTER: Duration = Duration.ofSeconds(60)
        private val STALE_AFTER: Duration = Duration.ofSeconds(100)
        private val KEEP_TYPED_FOR: Duration = Duration.ofMinutes(5)
    }
}
