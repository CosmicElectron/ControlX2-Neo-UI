package com.jwoglom.controlx2.shared.bolus

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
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
import kotlin.math.abs

/**
 * The bolus page's memory: what is typed, what the pump has answered, and the bolus that follows from it.
 *
 * Nothing is worked out from old numbers. The pump is asked for insulin on board, glucose and settings every time the
 * page opens or comes back, every minute while it stays open, once more when the user taps Deliver, and again after a
 * question that did not lead to a bolus.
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
    /** What the pump's clock shows, so that its times can be read. */
    private var pumpTime: PumpTime? = null

    val flow = BolusFlow(scope, port, now, realTime = { pumpTime.real(it) }, askNumbers = { askPump(true) }).also { it.onEditing = ::onEditing }

    /** What the dose of the question was worked out from. The answers are those of now: it stands also while the page is gone. */
    private class Basis(val input: BolusInput, val unit: GlucoseUnit, val declined: Set<CorrectionKind>, val first: BolusAnswers) {
        var answers = first
    }
    private var basis: Basis? = null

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
    private var visits = 0

    // --- The page -----------------------------------------------------------------------------------------------------------------

    /** Opens on a bolus that is still under way, or whose result has not been read, if there is one. Otherwise empty. */
    fun open(prefill: BolusInput? = null) {
        // What came of the bolus of this morning must not greet whoever wants to give the next one.
        if (flow.finishedAt?.let { Duration.between(it, now()) > RESULT_IS_NEWS_FOR } == true) flow.done()
        isOpen = true
        leftAt = null
        if (flow.stage.isUnderWay || flow.stage is BolusStage.Finished) return
        flow.backToEditing()
        flow.forgetChange()
        input = prefill ?: BolusInput()
        declined = emptySet()
        load()
    }

    /** Forgets what was typed. A bolus under way goes on, and stays in [flow]. */
    fun close() {
        leave()
        flow.done()
    }

    private fun leave() {
        isOpen = false
        leftAt = null
        loader?.cancel()
        flow.backToEditing()
        flow.forgetChange()
        input = BolusInput()
        declined = emptySet()
        answers = BolusAnswers()
        fresh = false
    }

    /** The page is drawn. What it gets back it says when it goes. */
    fun pageCame(): Int = ++visits

    /**
     * The page went without having been closed, for example with the whole app. Until this was told, the app took it for a page in front of the
     * user, and a bolus that ended badly made no sound. A result that came meanwhile has not been read by anybody, so it stays.
     * @param visit what [pageCame] gave. The next page can be there before the last one has gone.
     */
    fun pageWent(visit: Int) {
        if (isOpen && visit == visits) leave()
    }

    fun appLeft() {
        if (!isOpen) return
        leftAt = now()
        loader?.cancel()
        fresh = false
        flow.backToEditing()
    }

    /** A question was closed without a bolus, or a bolus is over. Either way the numbers from before it no longer count. */
    private fun onEditing() {
        // Not "while it is loading". Nothing loads during a bolus, so whoever looked at another app then came back to a form that asked for
        // nothing any more and stood at "Asking the pump" for ever.
        if (isOpen && leftAt == null) load()
    }

    /** What was typed survives a look at another app, but not half an afternoon. The pump is asked again either way. */
    fun appBack() {
        if (!isOpen) return
        val away = Duration.between(leftAt ?: return, now())
        leftAt = null
        if (away > KEEP_TYPED_FOR) {
            flow.forgetChange()
            input = BolusInput()
            declined = emptySet()
        }
        if (!flow.stage.isUnderWay && flow.stage !is BolusStage.Finished) load()
    }

    fun type(change: (BolusInput) -> BolusInput) {
        input = change(input)
        flow.forgetChange()
    }

    /** An answer counts for one kind of correction. A different kind, after other numbers, is a new question. */
    fun useCorrection(kind: CorrectionKind, use: Boolean) {
        declined = if (use) declined - kind else declined + kind
        flow.forgetChange()
    }

    fun plan(unit: GlucoseUnit, gate: BolusGate): BolusPlan? =
        planBolus(input, unit, answers, declined, gate.copy(fresh = fresh), now())

    fun deliver(plan: BolusPlan?) {
        val order = BolusOrder.from(plan, answers) ?: return
        if (plan == null || flow.stage != BolusStage.Editing) return
        basis = Basis(input, plan.unit, declined, answers)
        // What it was worked out from can be a minute and a half old. From here on it is worked out again with every answer, see [stillHolds].
        askPump(true)
        flow.deliver(order)
    }

    /**
     * The pump has said something new while a question about a dose stands, here or for the approval on the phone. Would the same dose be suggested now?
     *
     * - A dose that the user has typed is theirs.
     * - A sum that comes to something else closes the question. The smallest bolus the pump gives, 0.05 u, is the line: what is less than that, nobody
     *   would give for its own sake.
     * - Insulin on board goes down all the time. That alone closes nothing, however much it is: the dose that stands is then the smaller one, and
     *   the difference has just worked.
     * - [MORE_ON_BOARD] more of it was a bolus. That closes the question also where the sum does not count it, as with carbs alone: it may
     *   have been for the same meal.
     */
    private fun stillHolds() {
        val basis = basis ?: return
        val order = when (val s = flow.stage) {
            is BolusStage.Confirming -> s.order
            is BolusStage.Sending -> if (s.isWaitingForApproval) s.order else return
            else -> return
        }
        val new = basis.answers.snapshot ?: return
        if (new.iob - order.snapshot.iob > MORE_ON_BOARD) return flow.otherInsulin(order.snapshot.with(iob = new.iob, left = new.cartridgeRemainingInsulin))
        if (order.isTyped) return

        fun sum(answers: BolusAnswers) =
            planBolus(basis.input, basis.unit, answers, basis.declined, BolusGate(connected = true, deliveryActions = true), now())
        fun isAnother(plan: BolusPlan?) = plan != null && abs(plan.units - order.units) > MIN_BOLUS_UNITS - 0.001
        val now = sum(basis.answers)
        if (now == null || !isAnother(now)) return
        if (new.iob < order.snapshot.iob && !isAnother(sum(basis.answers.copy(snapshot = new.with(iob = order.snapshot.iob))))) return
        flow.changed(whatMoved(basis.first, basis.answers, order, now, ::sum))
    }

    /**
     * What the user is told. Insulin on board is never the same twice, and a glucose moves by a little with every reading, so that something is
     * another number says nothing: it is the one that alone moves the dose the most.
     */
    private fun whatMoved(first: BolusAnswers, last: BolusAnswers, order: BolusOrder, now: BolusPlan, sum: (BolusAnswers) -> BolusPlan?): DoseChange.Why {
        val old = first.snapshot
        val new = last.snapshot
        if (old != null && new != null) {
            fun units(answers: BolusAnswers) = sum(answers)?.units ?: order.units
            // Time has gone by, and with it perhaps a glucose that was entered earlier.
            val before = units(first)
            val moved = listOf(
                DoseChange.Why.GLUCOSE to units(last.copy(snapshot = old.with(glucose = new.correctionFactor, fills = new.isAutopopAllowed))) - order.units,
                DoseChange.Why.ON_BOARD to units(first.copy(snapshot = old.with(iob = new.iob))) - before,
                DoseChange.Why.PROFILE to units(first.copy(snapshot = new.with(iob = old.iob, glucose = old.correctionFactor, fills = old.isAutopopAllowed))) - before,
            ).maxBy { abs(it.second) }
            if (abs(moved.second) > 0.001) return moved.first
        }
        // None of them alone, but two together
        return when {
            now.glucose?.mgdl != order.glucose?.mgdl -> DoseChange.Why.GLUCOSE
            new?.iob != order.snapshot.iob -> DoseChange.Why.ON_BOARD
            else -> DoseChange.Why.PROFILE
        }
    }

    /** The same numbers of the pump but for these. [fills]: it takes its sensor's [glucose] by itself. */
    private fun BolusCalcDataSnapshotResponse.with(
        iob: Long = this.iob, glucose: Int = correctionFactor, fills: Boolean = isAutopopAllowed, left: Int = cartridgeRemainingInsulin,
    ) = BolusCalcDataSnapshotResponse(
        isUnacked, glucose, iob, left, targetBg, isf, carbEntryEnabled, carbRatio, maxBolusAmount, maxBolusHourlyTotal,
        maxBolusEventsExceeded, maxIobEventsExceeded, fills,
    )

    /** Something the dose depends on has changed. Asks again behind the scenes; the numbers on screen stay until then. */
    fun refresh() {
        if (isOpen && loader?.isActive == true && missing.isEmpty() && (flow.stage == BolusStage.Editing || flow.stage is BolusStage.Confirming)) askPump(true)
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
            is TimeSinceResetResponse -> {
                val time = PumpTime(message, now())
                pumpTime = time
                got(Part.CLOCK) { it.copy(timeSinceReset = message, pumpTime = time) }
            }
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
        basis?.let { it.answers = change(it.answers) }
        stillHolds()
        if (!isOpen) return
        answers = change(answers)
        missing -= part
        answeredAt[part] = now()
        if (missing.isEmpty() && loader?.isActive == true) fresh = true
    }

    /** How old the oldest answer is. */
    private fun age(): Duration = answeredAt.values.minOrNull()?.let { Duration.between(it, now()) } ?: Duration.ZERO

    /** A dose from numbers like these must not even be shown: with the pump out of reach it could be typed into the pump by hand. */
    private fun forgetOldAnswers() {
        if (age() < STALE_AFTER) return
        answers = BolusAnswers()
        answeredAt.clear()
        missing += Part.values()
        fresh = false
    }

    private fun load() {
        fresh = false
        missing += Part.values()
        forgetOldAnswers()
        loader?.cancel()
        loader = scope.launch {
            askPump(true)
            var sinceAsked = 0
            while (isActive) {
                delay(STEP_MS)
                sinceAsked += STEP_MS.toInt()
                if (flow.stage != BolusStage.Editing) continue
                forgetOldAnswers()
                when {
                    missing.isNotEmpty() -> if (sinceAsked >= RETRY_MS) {
                        askPump(false)
                        sinceAsked = 0
                    }
                    age() >= RENEW_AFTER && sinceAsked >= RENEW_RETRY_MS -> {
                        askPump(true)
                        sinceAsked = 0
                    }
                }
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
        private val RESULT_IS_NEWS_FOR: Duration = Duration.ofHours(1)

        /** In thousandths of a unit. What Control-IQ adds to the basal within a minute or two is less. */
        private const val MORE_ON_BOARD = 200
    }
}
