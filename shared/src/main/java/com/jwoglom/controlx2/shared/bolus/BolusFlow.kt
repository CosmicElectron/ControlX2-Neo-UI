package com.jwoglom.controlx2.shared.bolus

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse.CurrentBolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** Exactly what is sent. Fixed when the user taps Deliver; every figure shown from then on comes from here. */
data class BolusOrder(
    val parameters: BolusParameters,
    val breakdown: BolusCalcUnits,
    val glucose: BolusGlucose?,
    val snapshot: BolusCalcDataSnapshotResponse,
    val timeSinceReset: TimeSinceResetResponse,
    /** The user's own dose. It stands whatever the calculator says. */
    val isTyped: Boolean = false,
) {
    val units: Double get() = parameters.units

    companion object {
        /** Null unless the plan can be given. */
        fun from(plan: BolusPlan?, answers: BolusAnswers): BolusOrder? {
            if (plan == null || plan.problem != null || plan.units < MIN_BOLUS_UNITS) return null
            return BolusOrder(plan.parameters, plan.breakdown, plan.glucose, answers.snapshot ?: return null, answers.timeSinceReset ?: return null, plan.isTyped)
        }

        /** For a bolus that was found running. Only its size is known. */
        internal fun found(units: Double) =
            BolusOrder(BolusParameters(units, 0, 0), BolusCalcUnits.fromUser(units), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
    }
}

/** The pump's word on whether a bolus may be given now. */
sealed interface BolusPermission {
    data object Asking : BolusPermission
    data class Granted(val bolusId: Int) : BolusPermission
    data class Refused(val reason: BolusPermissionResponse.NackReason?) : BolusPermission
    data object NoAnswer : BolusPermission
}

/** The question about a dose went away by itself: the dose does not hold any more, because of something that happened meanwhile, or nobody answered. */
data class DoseChange(val was: Double, val why: Why) {
    enum class Why { OTHER_INSULIN, ON_BOARD, GLUCOSE, PROFILE, RAN_OUT }
}

enum class BolusPhase {
    /** The pump has taken it and has not started. */
    PREPARING,
    DELIVERING,

    /** No longer running. How much was given is being asked. */
    CHECKING,
}

/** Why a bolus was certainly not given. */
enum class NotGivenReason {
    REFUSED_BY_PUMP,
    NOT_APPROVED,
    NOT_APPROVED_IN_TIME,
    CANCELLED,

    /** Approved while the pump was out of reach, so it was not even sent. */
    OUT_OF_REACH,

    /** Given on the page of the phone, but held back there: another request came in between, or it was not passed on in time. */
    NOT_SENT,

    /** Other insulin was given while it waited for approval, or the sum would be another one now. */
    OUTDATED,

    /** A request from the watch took its place. */
    REPLACED,

    /** Approved on the phone, but not sent: the watch has to give it back first, and did not. */
    WATCH_SILENT,

    // Only for a bolus of the watch, which the phone has to approve and send.

    /** The phone did not take the request. */
    PHONE_SILENT,

    /** Insulin delivery actions are switched off on the phone. */
    SWITCHED_OFF,

    /** The phone did not recognise what came back from the watch. */
    BLOCKED,

    /** The phone sent something else back than what was asked for on the watch. */
    DIFFERENT,
}

sealed interface BolusOutcome {
    data class Delivered(val units: Double) : BolusOutcome

    /** Less than was asked for, possibly nothing. [units] is what the pump says it gave. */
    data class StoppedEarly(val units: Double, val status: BolusStatus?) : BolusOutcome
    data class NotGiven(val reason: NotGivenReason) : BolusOutcome

    /** The pump has not said what came of it. Only its own screen can tell. */
    data class Unknown(val stopped: Boolean) : BolusOutcome
}

sealed interface BolusStage {
    data object Editing : BolusStage

    /**
     * [since]: when the dose was fixed. [otherInsulin]: how often other insulin was heard of since. Only the question about a dose that the user has
     * typed goes on then. [otherBolus]: the last one of these, by its number.
     */
    data class Confirming(
        val order: BolusOrder, val permission: BolusPermission, val since: Instant = Instant.now(), val otherInsulin: Int = 0, val otherBolus: Int? = null,
    ) : BolusStage

    /**
     * Handed over. As far as is known the pump has not taken it yet. [approved]: it may be on its way. Before that it is
     * held back, whether or not anyone is asked. [resumed]: the app was restarted in the middle of it, so the pump may
     * have taken it long ago.
     */
    data class Sending(
        val order: BolusOrder, val bolusId: Int, val needsApproval: Boolean, val approved: Boolean, val since: Instant, val resumed: Boolean = false,
    ) : BolusStage {
        val isWaitingForApproval: Boolean get() = needsApproval && !approved
    }

    /** [since]: when the pump began with this phase, as far as it says so. [stopRefused]: the pump was asked to stop it and did not. */
    data class Running(val order: BolusOrder, val bolusId: Int, val phase: BolusPhase, val since: Instant, val stopRefused: Boolean = false) : BolusStage

    /** The pump is being told to stop, again and again until it answers. [answered] is what it said. */
    data class Stopping(val order: BolusOrder, val bolusId: Int, val since: Instant, val answered: Boolean? = null) : BolusStage
    data class Finished(val order: BolusOrder, val bolusId: Int, val outcome: BolusOutcome) : BolusStage

    /** Something has been handed over and is not settled. */
    val isUnderWay: Boolean get() = this is Sending || this is Running || this is Stopping
}

/** Everything the flow does to the outside. */
interface BolusPort {
    fun isConnected(): Boolean
    fun askPermission()

    /** Gives a permission back that will not be used, so that the pump is free for a bolus of its own again. */
    fun releasePermission(bolusId: Int)

    /** Hands the bolus over. It starts once it is approved. */
    fun request(order: BolusOrder, bolusId: Int)

    /** The bolus goes out next. What the pump writes down with it, the carbs and the glucose, goes out before it. */
    fun sendEntries(order: BolusOrder, bolusId: Int) {}
    fun cancel(bolusId: Int)

    /** Throws away the request that waits for approval, so that a late "yes" can no longer start it. */
    fun forgetRequest(bolusId: Int)
    fun askCurrent()
    fun askLast()
    fun needsApproval(units: Double): Boolean
    val approvalSeconds: Int

    /** Whether the request still waits for approval. Null where that cannot be seen. */
    fun isRequestWaiting(): Boolean?

    /**
     * True where a bolus has to pass through here, over [BolusFlow.approved], before it goes to the pump. Until then it is
     * certain that no insulin is given, and nobody has to ask the pump about it.
     */
    val isGate: Boolean get() = true
}

/**
 * One bolus, from the tap on Deliver to what the pump says it gave.
 *
 * It belongs to the app and not to a screen: closing the bolus page or leaving the app never loses a running bolus, nor
 * the way to stop it. It follows exactly one bolus, by the id the pump gave with its permission, and never acts on
 * another one.
 */
@Stable
class BolusFlow(
    private val scope: CoroutineScope,
    private val port: BolusPort,
    private val now: () -> Instant = Instant::now,
    /** Turns a time of the pump's clock into the real one. */
    private val realTime: (Instant) -> Instant = { pumpTimeToLocalTz(it) },
    /** Asks the pump again for what a dose is worked out from. */
    private val askNumbers: () -> Unit = {},
) {
    var stage by mutableStateOf<BolusStage>(BolusStage.Editing)
        private set

    /** Why the last question was closed without the user. It stands on the form until something is done there. */
    var change by mutableStateOf<DoseChange?>(null)
        private set

    /** Told about every change of [stage], also while no screen is looking. */
    var onStage: (BolusStage) -> Unit = {}

    /** The form is back, after a question that was closed or a bolus that is over. */
    internal var onEditing: () -> Unit = {}

    /** The bolus that is under way. */
    val bolusId: Int? get() = stage.id()

    private var ticker: Job? = null

    /** Seconds in this stage, and how many of them with the pump in reach. */
    private var ticks = 0
    private var connectedTicks = 0

    /** Seconds the question has been open, whatever the pump has answered to it. */
    private var questionTicks = 0

    /** The pump was out of reach in the last second. What was asked then has gone nowhere. */
    private var wasAway = false

    /** The pump has shown in one way or another that it took this bolus. */
    private var started = false

    /** It was under way before the app was started again, so "nothing is known of a start" does not mean that there was none. */
    private var isFromBefore = false

    /** Since when it has been delivering. */
    private var deliveringSince: Instant? = null

    /** The pump's latest word on what is running: this bolus or not. */
    private var isRunningNow = false

    /** It has said so at least once. */
    private var wasListed = false

    // Answers heard since the last turning point, that do not know this bolus
    private var currentDenies = false
    private var lastDenies = false
    private var requestGoneFor = 0
    private var expired = false

    /** It goes back to the watch before it goes to the pump. */
    private var isWithWatch = false

    /** A no that came after the approval, see [turnedDownLate]. */
    private var lateNo: NotGivenReason? = null

    /**
     * Permissions that were asked for and have not been answered, the oldest first. The pump answers in the order it was
     * asked and names no question. The watch hears the same answers and asks for permissions of its own.
     */
    private val asked = ArrayDeque<Ask>()
    private class Ask(val at: Instant, val question: Int)
    private var question = 0

    /** Since when the result stands. */
    var finishedAt: Instant? = null
        private set

    /** The one bolus whose messages count: the one under way, or one of which the pump has not said yet what came of it. */
    private fun BolusStage.followedId(): Int? = id() ?: (this as? BolusStage.Finished)?.takeIf { it.isOpenEnd }?.bolusId
    private val BolusStage.Finished.isOpenEnd: Boolean get() = outcome is BolusOutcome.Unknown

    /**
     * Whether the pump's word on what is running is wanted: nothing is followed, or the last one was given up on because the
     * pump did not say what came of it.
     */
    val wantsToKnow: Boolean get() = stage.let { it == BolusStage.Editing || it is BolusStage.Finished && it.isOpenEnd }

    private fun enter(next: BolusStage) {
        stage = next
        ticks = 0
        connectedTicks = 0
        currentDenies = false
        lastDenies = false
        finishedAt = if (next is BolusStage.Finished) now() else null
        if (next is BolusStage.Editing || next is BolusStage.Finished && !next.isOpenEnd) {
            ticker?.cancel()
            ticker = null
        } else if (ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    delay(1000)
                    tick()
                }
            }
        }
        if (next is BolusStage.Editing) onEditing()
        onStage(next)
    }

    // --- What the user does ---------------------------------------------------------------------------------------------------

    fun deliver(order: BolusOrder) {
        if (stage != BolusStage.Editing || order.units < MIN_BOLUS_UNITS) return
        questionTicks = 0
        wasAway = false
        change = null
        question++
        asked += Ask(now(), question)
        enter(BolusStage.Confirming(order, BolusPermission.Asking, now()))
        port.askPermission()
    }

    /**
     * Closes the question. Nothing has been sent at that point. There is no other way on from a refusal: what the pump
     * asks for then, such as finishing a bolus of its own, is just what makes this dose wrong.
     */
    fun backToEditing() {
        val s = stage as? BolusStage.Confirming ?: return
        giveBack(s.permission)
        enter(BolusStage.Editing)
    }

    /** One that is still to come is given back when it does, see [onPermission]. */
    private fun giveBack(permission: BolusPermission) {
        if (permission is BolusPermission.Granted) port.releasePermission(permission.bolusId)
        // Perhaps because a bolus runs that nobody follows here. The form picks it up then, and with it the way to stop it.
        if (permission is BolusPermission.Refused) port.askCurrent()
    }

    /** The form goes on, with other numbers or without anybody. */
    internal fun forgetChange() {
        change = null
    }

    /** The sum is another one now. So the question goes, and the one that waits for an approval too, for which nothing has left yet. */
    internal fun changed(why: DoseChange.Why) {
        when (val s = stage) {
            is BolusStage.Confirming -> close(s, why)
            is BolusStage.Sending -> outdate(s)
            else -> {}
        }
    }

    private fun close(s: BolusStage.Confirming, why: DoseChange.Why) {
        giveBack(s.permission)
        change = DoseChange(s.order.units, why)
        enter(BolusStage.Editing)
    }

    /**
     * Insulin was given by somebody else: by Control-IQ, on the pump, from the watch. A dose that was worked out does not allow for it. One that the
     * user has typed stands, but the question says so, and "Deliver" is new again, see [BolusStage.Confirming.otherInsulin]. While a bolus waits for
     * its approval there is nobody to tell: who approves it on the phone does not see what is on board. So there it holds for a typed one too.
     *
     * @param snapshot the pump's numbers with that insulin, when they are known
     */
    internal fun otherInsulin(snapshot: BolusCalcDataSnapshotResponse? = null, bolus: Int? = null) {
        val s = stage
        if (s !is BolusStage.Confirming || !s.order.isTyped) return changed(DoseChange.Why.OTHER_INSULIN)
        stage = s.copy(
            order = if (snapshot != null) s.order.copy(snapshot = snapshot) else s.order,
            otherInsulin = s.otherInsulin + 1, otherBolus = bolus ?: s.otherBolus,
        )
        onStage(stage)
    }

    /** A bolus with a later number than the one this question has its permission for, and than the last one it was told about. */
    private fun heardOf(bolus: Int, s: BolusStage.Confirming) {
        val own = (s.permission as? BolusPermission.Granted)?.bolusId ?: return
        if (isNewer(bolus, than = s.otherBolus?.takeIf { isNewer(it, than = own) } ?: own)) otherInsulin(bolus = bolus)
    }

    /** Insulin on board and glucose move on while the question stands open. */
    private fun isTooOld(s: BolusStage.Confirming) =
        questionTicks >= CONFIRM_SECONDS || Duration.between(s.since, now()).seconds >= CONFIRM_SECONDS

    fun confirm() {
        val s = stage as? BolusStage.Confirming ?: return
        val granted = s.permission as? BolusPermission.Granted ?: return
        if (isTooOld(s)) return close(s, DoseChange.Why.RAN_OUT)
        forgetTheLastOne()
        val asks = port.needsApproval(s.order.units)
        enter(BolusStage.Sending(s.order, granted.bolusId, asks, approved = !asks && !port.isGate, since = now()))
        // The last look may be some seconds old, and the yes on the phone can come at once.
        if (asks) lookAgain()
        port.request(s.order, granted.bolusId)
    }

    private fun forgetTheLastOne() {
        started = false
        isRunningNow = false
        wasListed = false
        requestGoneFor = 0
        expired = false
        lateNo = null
        isFromBefore = false
        isWithWatch = false
        deliveringSince = null
    }

    /**
     * A bolus that was approved, though it was not begun here: one from the watch, or one from before the app was
     * restarted. From here on it is followed, and can be stopped, like any other. [held]: it has not been sent yet,
     * because it goes back to the watch once more. [approved] tells when it goes out.
     */
    fun follow(units: Double, bolusId: Int, resumed: Boolean = false, held: Boolean = false) {
        val s = stage
        if (bolusId <= 0 || s.id() == bolusId) return
        // The newer request has taken the place of one that nobody has approved yet.
        if (s.isUnderWay && (s as? BolusStage.Sending)?.approved != false) return
        if (!isPermissionOf(bolusId)) backToEditing()
        forgetTheLastOne()
        isFromBefore = resumed
        isWithWatch = held
        enter(BolusStage.Sending(BolusOrder.found(units), bolusId, needsApproval = false, approved = !held, since = now(), resumed = resumed))
    }

    /** The question that is open here has the very permission this bolus uses: one answer of the pump reached the phone and the watch. */
    private fun isPermissionOf(bolusId: Int) = (stage as? BolusStage.Confirming)?.permission == BolusPermission.Granted(bolusId)

    /**
     * The watch asks for a bolus of its own under the same number. Only the latest request counts, so what was asked for
     * here is over. The number and the stored request are the watch's now, so neither is given back.
     */
    fun replacedBy(bolusId: Int) {
        val s = stage
        when {
            isPermissionOf(bolusId) -> enter(BolusStage.Editing)
            s is BolusStage.Sending && !s.approved && s.bolusId == bolusId ->
                enter(BolusStage.Finished(s.order, bolusId, BolusOutcome.NotGiven(NotGivenReason.REPLACED)))
        }
    }

    /** It goes to the pump next. Where that is not heard of, it is seen by what the pump does then. */
    fun approved() {
        val s = stage as? BolusStage.Sending ?: return
        if (s.approved) return
        port.sendEntries(s.order, s.bolusId)
        enter(s.copy(approved = true))
    }

    /** Turned down, or not sent for another reason. Only while it certainly has not been sent. */
    fun rejected(reason: NotGivenReason = NotGivenReason.NOT_APPROVED) {
        val s = stage as? BolusStage.Sending ?: return
        if (!s.approved) neverSent(s, reason)
    }

    /** Insulin was given after this dose was worked out, by Control-IQ or on the pump, and nobody has approved it yet. */
    private fun outdate(s: BolusStage.Sending) {
        if (!s.approved && port.isGate) neverSent(s, NotGivenReason.OUTDATED)
    }

    /** It is over before it began, so the pump may have its permission back. */
    private fun neverSent(s: BolusStage.Sending, reason: NotGivenReason) {
        finish(BolusOutcome.NotGiven(reason))
        port.releasePermission(s.bolusId)
    }

    /**
     * Word that it was not sent, although it had been approved and handed on. Such a message does not name the bolus it
     * is about, so it is believed only once the pump knows nothing of this one either.
     */
    fun turnedDownLate(reason: NotGivenReason) {
        val s = stage as? BolusStage.Sending ?: return
        if (!s.approved) return rejected(reason)
        if (started) return
        lateNo = reason
        currentDenies = false
        lastDenies = false
        port.askCurrent()
        port.askLast()
    }

    fun stop() {
        val s = stage
        val (order, id) = when (s) {
            is BolusStage.Sending -> s.order to s.bolusId
            is BolusStage.Running -> s.order to s.bolusId
            else -> return
        }
        if (s is BolusStage.Sending && !s.approved && port.isGate) {
            // It has not left, so it is over at once. The pump is told all the same: a tap on "cancel" never stays in here.
            neverSent(s, NotGivenReason.CANCELLED)
            port.cancel(id)
            return
        }
        enter(BolusStage.Stopping(order, id, now()))
        port.forgetRequest(id)
        port.cancel(id)
    }

    /** The outcome has been read. */
    fun done() {
        val s = stage as? BolusStage.Finished ?: return
        enter(BolusStage.Editing)
        // Nobody has said yet that it is over.
        if (s.isOpenEnd) port.askCurrent()
    }

    // --- What the pump says -----------------------------------------------------------------------------------------------------

    /** Which question the pump answers now. Null when nobody has asked here lately: then it is the watch's, and none of our business. */
    private fun answeredQuestion(): Int? {
        val now = now()
        asked.removeAll { it.at < now.minusSeconds(ANSWER_SECONDS) }
        // One without an answer for so long is lost rather than late, as soon as there is a newer one that can be meant.
        while (asked.size > 1 && asked.first().at <= now.minusSeconds(PERMISSION_SECONDS.toLong())) asked.removeFirst()
        return asked.removeFirstOrNull()?.question
    }

    fun onPermission(r: BolusPermissionResponse) {
        val answered = answeredQuestion() ?: return
        val s = stage as? BolusStage.Confirming
        if (s == null || answered != question || s.permission != BolusPermission.Asking) {
            // The answer to a question that is no longer open.
            if (r.isPermissionGranted) port.releasePermission(r.bolusId)
            return
        }
        enter(s.copy(permission = if (r.isPermissionGranted && r.bolusId > 0) BolusPermission.Granted(r.bolusId) else BolusPermission.Refused(r.nackReason)))
    }

    /** A general error that names the permission request. */
    fun onPermissionError() {
        val answered = answeredQuestion() ?: return
        val s = stage as? BolusStage.Confirming ?: return
        if (answered == question && s.permission == BolusPermission.Asking) enter(s.copy(permission = BolusPermission.Refused(null)))
    }

    fun onInitiated(r: InitiateBolusResponse) {
        val s = stage
        val (order, id) = when (s) {
            is BolusStage.Sending -> s.order to s.bolusId
            is BolusStage.Stopping -> s.order to s.bolusId
            is BolusStage.Finished -> if (s.isOpenEnd && r.bolusId == s.bolusId) s.order to s.bolusId else return
            else -> return
        }
        if (r.wasBolusInitiated()) {
            if (r.bolusId != id) return // another one, from the watch or the pump
            started = true
            if (s is BolusStage.Stopping) {
                // It started after it was told to stop. What the pump said about stopping it was about nothing.
                enter(s.copy(answered = null))
                port.cancel(id)
            } else {
                enter(BolusStage.Running(order, id, BolusPhase.PREPARING, now()))
                port.askCurrent()
            }
        } else if (r.bolusId == id || r.bolusId == 0) {
            finish(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP))
        }
    }

    /** A general error that names the bolus request. */
    fun onInitiateError() {
        if (stage is BolusStage.Sending || stage is BolusStage.Stopping) {
            if (!started) finish(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP))
        }
    }

    fun onCancelled(r: CancelBolusResponse) {
        val s = stage
        val (order, id) = when (s) {
            is BolusStage.Sending -> s.order to s.bolusId
            is BolusStage.Running -> s.order to s.bolusId
            is BolusStage.Stopping -> s.order to s.bolusId
            else -> return
        }
        if (r.bolusId != id && r.bolusId != 0) return
        when {
            s is BolusStage.Stopping && s.answered == true -> return // a yes stands
            r.wasCancelled() -> enter(BolusStage.Stopping(order, id, (s as? BolusStage.Stopping)?.since ?: now(), answered = true))
            s is BolusStage.Stopping -> enter(s.copy(answered = false))
            else -> return // a try from the notification or the watch that failed changes nothing
        }
        port.askCurrent()
        port.askLast()
    }

    fun onCurrent(r: CurrentBolusStatusResponse) {
        val s = stage
        if (s == BolusStage.Editing) return adopt(r)
        val runs = r.status == CurrentBolusStatus.REQUESTING || r.status == CurrentBolusStatus.DELIVERING
        if (s is BolusStage.Confirming && runs) heardOf(r.bolusId, s)
        val id = s.followedId() ?: return
        if (runs && s is BolusStage.Sending && isNewer(r.bolusId, than = id)) outdate(s)
        if (stage !== s) return
        val active = r.bolusId == id && runs
        isRunningNow = active
        if (active) {
            started = true
            wasListed = true
            currentDenies = false
            val phase = if (r.status == CurrentBolusStatus.DELIVERING) BolusPhase.DELIVERING else BolusPhase.PREPARING
            when (s) {
                is BolusStage.Sending -> enter(BolusStage.Running(s.order, id, phase, since(r, phase)))
                is BolusStage.Running -> {
                    val since = if (s.phase == phase && saidStart(r) == null) s.since else since(r, phase)
                    if (s.phase != phase || Duration.between(s.since, since).abs() > SAME_START) {
                        stage = s.copy(phase = phase, since = since)
                        onStage(stage)
                    }
                }
                is BolusStage.Stopping -> if (s.answered == false) enter(BolusStage.Running(s.order, id, phase, since(r, phase), stopRefused = true))
                // It began late, after the app had given up on it. Now there is something to stop again.
                is BolusStage.Finished -> enter(BolusStage.Running(s.order, id, phase, since(r, phase)))
                else -> {}
            }
            return
        }
        currentDenies = true
        if (s is BolusStage.Running && s.phase != BolusPhase.CHECKING) {
            // The pump has taken it. As long as it has never listed it, that may still come, and there is something to stop. If it is over already, as
            // a very small one can be, its record says so. Once it was listed, "nothing is running" means that it is over.
            if (wasListed || ticks >= LISTED_SECONDS) enter(s.copy(phase = BolusPhase.CHECKING))
            port.askLast()
        }
        settle()
    }

    /** Since when it has been in this phase: the pump's word, else what has been seen here. */
    private fun since(r: CurrentBolusStatusResponse, phase: BolusPhase): Instant {
        val since = saidStart(r) ?: deliveringSince.takeIf { phase == BolusPhase.DELIVERING } ?: now()
        if (phase == BolusPhase.DELIVERING) deliveringSince = since
        return since
    }

    /** When the pump says that this phase began. Null when its clock cannot be right. */
    private fun saidStart(r: CurrentBolusStatusResponse): Instant? {
        val said = realTime(r.timestampInstant)
        val now = now()
        return if (said > now.minus(LONGEST_BOLUS) && said < now.plus(CLOCK_SLACK)) minOf(said, now) else null
    }

    /**
     * A bolus that was given by app and is running, though nothing is known of it here: the app was closed and has started
     * again, or it was given from the watch. It is followed, and can be stopped, like any other.
     */
    private fun adopt(r: CurrentBolusStatusResponse) {
        val active = r.status == CurrentBolusStatus.REQUESTING || r.status == CurrentBolusStatus.DELIVERING
        if (!active || r.bolusId <= 0 || r.bolusSource != BolusSource.BLUETOOTH_REMOTE_BOLUS) return
        forgetTheLastOne()
        started = true
        isRunningNow = true
        wasListed = true
        val phase = if (r.status == CurrentBolusStatus.DELIVERING) BolusPhase.DELIVERING else BolusPhase.PREPARING
        enter(BolusStage.Running(BolusOrder.found(InsulinUnit.from1000To1(r.requestedVolume)), r.bolusId, phase, since(r, phase)))
    }

    fun onLast(r: LastBolusStatusAbstractResponse) {
        // Zeros say nothing: a pump that has allowed a bolus has numbered some before.
        if (r.bolusId == 0) return
        val s = stage
        if (s is BolusStage.Confirming) return heardOf(r.bolusId, s)
        val id = s.followedId() ?: return
        if (isRunningNow) return // it is going on, so no record can be its result yet
        if (s is BolusStage.Finished) {
            // It may still be running, and this be only a part of it. The pump says that first.
            val saysNothing = r.deliveredVolume == 0L && r.bolusStatus != BolusStatus.REJECTED_WIRELESS
            if (!currentDenies || saysNothing) return
        }
        if (r.bolusId != id) {
            when {
                s is BolusStage.Finished -> {}
                // The newest bolus the pump has finished came before this one, so this one has not been finished.
                isOlder(r.bolusId, than = id) -> {
                    lastDenies = true
                    settle()
                }
                s is BolusStage.Sending && !s.approved -> outdate(s)
                // Another bolus came after this one and covers its result. What came of this one cannot be told from here. But a later number can also
                // be from before it: this one got its own with the permission, and may have been taken long after that. So it is given the time to be
                // listed, or to be written down.
                ticks < RECORD_SECONDS || s is BolusStage.Running && s.phase == BolusPhase.PREPARING -> {}
                currentDenies || (s is BolusStage.Running && s.phase == BolusPhase.CHECKING) ->
                    finish(BolusOutcome.Unknown(stopped = (s as? BolusStage.Stopping)?.answered == true))
            }
            return
        }
        started = true
        val given = InsulinUnit.from1000To1(r.deliveredVolume)
        val asked = stage.order()?.units ?: return
        val isOver = currentDenies || s is BolusStage.Running && s.phase == BolusPhase.CHECKING || s is BolusStage.Stopping && s.answered == true
        if (!isOver && given < asked - 0.0051 && r.bolusStatus != BolusStatus.REJECTED_WIRELESS) {
            // Only a part, and nobody has said that it is over. It could be the record of one that is still running.
            port.askCurrent()
            return
        }
        finish(
            when {
                r.bolusStatus == BolusStatus.REJECTED_WIRELESS && given == 0.0 -> BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP)
                given >= asked - 0.0051 -> BolusOutcome.Delivered(given)
                else -> BolusOutcome.StoppedEarly(given, r.bolusStatus)
            }
        )
    }

    // --- Time ---------------------------------------------------------------------------------------------------------------------

    private fun tick() {
        ticks++
        if (port.isConnected()) connectedTicks++
        val isBack = wasAway && port.isConnected()
        wasAway = !port.isConnected()
        when (val s = stage) {
            is BolusStage.Confirming -> {
                questionTicks++
                if (!port.isConnected()) asked.clear() // what is on its way then gets lost, and so do the answers
                if (isBack || questionTicks % LOOK_EVERY_SECONDS == 0) lookAgain()
                when {
                    isTooOld(s) -> close(s, DoseChange.Why.RAN_OUT)
                    s.permission == BolusPermission.Asking && ticks >= PERMISSION_SECONDS -> enter(s.copy(permission = BolusPermission.NoAnswer))
                }
            }

            is BolusStage.Sending -> if (s.approved) waitForPump() else waitForApproval(s, isBack)

            is BolusStage.Running -> {
                val often = ticks <= 10
                if (often || ticks % 3 == 0) {
                    if (s.phase == BolusPhase.CHECKING) port.askLast()
                    port.askCurrent()
                }
                if (s.phase == BolusPhase.CHECKING && connectedTicks >= RESULT_SECONDS) finish(BolusOutcome.Unknown(stopped = false))
            }

            is BolusStage.Stopping -> {
                if (s.answered == null && ticks % CANCEL_EVERY_SECONDS == 0) port.cancel(s.bolusId)
                if (ticks % 2 == 0) {
                    port.askCurrent()
                    port.askLast()
                }
                // Without an answer it goes on trying as long as the pump may still be giving it.
                if ((s.answered != null || currentDenies) && connectedTicks >= RESULT_SECONDS) finish(BolusOutcome.Unknown(stopped = s.answered == true))
            }

            // The user has been sent to the pump. Its own word is better, and may only be late.
            is BolusStage.Finished -> if (ticks > ASK_ON_SECONDS) {
                ticker?.cancel()
            } else if (ticks % ASK_ON_EVERY_SECONDS == 0) {
                port.askCurrent()
                port.askLast()
            }

            else -> {}
        }
    }

    private fun waitForApproval(s: BolusStage.Sending, isBack: Boolean) {
        // Gone while nobody here answered: turned down in the notification, or no longer valid. The pump may have
        // refused it in the same moment, so its answer gets a chance to come first.
        requestGoneFor = if (port.isRequestWaiting() == false) requestGoneFor + 1 else 0
        when {
            // Who has said yes on this phone wants to know. The others have said no, here or on the watch.
            requestGoneFor >= 3 -> neverSent(s, if (s.needsApproval || isWithWatch) NotGivenReason.NOT_APPROVED else NotGivenReason.NOT_SENT)
            ticks > (if (s.needsApproval) port.approvalSeconds else HAND_OVER_SECONDS) -> {
                if (port.isGate) return neverSent(s, if (s.needsApproval) NotGivenReason.NOT_APPROVED_IN_TIME else if (isWithWatch) NotGivenReason.WATCH_SILENT else NotGivenReason.NOT_SENT)
                // It may have been approved elsewhere in the last moment, and then it is on its way. Only the pump knows.
                port.forgetRequest(s.bolusId)
                expired = true
                enter(s.copy(approved = true))
                port.askCurrent()
                port.askLast()
            }
            // The dose has to hold until it goes out. And the "yes" may have been given elsewhere, and the pump's answer been missed.
            isBack || ticks % LOOK_EVERY_SECONDS == 0 -> if (s.needsApproval) lookAgain() else port.askCurrent()
        }
    }

    /** Has insulin been given meanwhile, and would the sum be another one now? What is on its way is only the question, so this is all in time. */
    private fun lookAgain() {
        port.askCurrent()
        port.askLast()
        askNumbers()
    }

    private fun waitForPump() {
        if (ticks % 3 == 0) {
            port.askCurrent()
            port.askLast()
        }
        // It went out, and the pump has neither taken nor refused it. That is not the same as "not given".
        if (connectedTicks >= UNCONFIRMED_SECONDS) finish(BolusOutcome.Unknown(stopped = false))
    }

    /** Whether it is now certain that this bolus never started. */
    private fun settle() {
        if (started || !currentDenies || !lastDenies) return
        when (val s = stage) {
            is BolusStage.Stopping -> when {
                // The pump has stopped something, or it was under way before the app was started again. Then insulin may have
                // been given, and the record of it is only not written yet.
                s.answered == true || isFromBefore -> {}
                // The pump had nothing to stop. A record that is still to come gets a few seconds.
                s.answered == false && connectedTicks >= RECORD_SECONDS || connectedTicks >= UNCONFIRMED_SECONDS -> {
                    finish(BolusOutcome.NotGiven(NotGivenReason.CANCELLED))
                    // Withdrawn while it still waited to be written, it never used the pump's permission.
                    port.releasePermission(s.bolusId)
                }
            }
            is BolusStage.Sending ->
                if (expired) finish(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED_IN_TIME))
                else lateNo?.let { finish(BolusOutcome.NotGiven(it)) }
            else -> {}
        }
    }

    private fun finish(outcome: BolusOutcome) {
        val order = stage.order() ?: return
        val id = stage.followedId() ?: return
        if (outcome is BolusOutcome.NotGiven || outcome is BolusOutcome.Unknown) port.forgetRequest(id)
        enter(BolusStage.Finished(order, id, outcome))
    }

    private fun BolusStage.id(): Int? = when (this) {
        is BolusStage.Sending -> bolusId
        is BolusStage.Running -> bolusId
        is BolusStage.Stopping -> bolusId
        else -> null
    }

    /** The pump counts boluses up, in two bytes, and starts again at the end. */
    private fun isOlder(id: Int, than: Int): Boolean = ((than - id) and 0xFFFF) in 1..0x7FFF
    private fun isNewer(id: Int, than: Int): Boolean = isOlder(than, than = id)

    companion object {
        internal const val PERMISSION_SECONDS = 10
        internal const val CONFIRM_SECONDS = 60

        /** How often the pump is asked whether a dose still holds, while a question about it stands. */
        internal const val LOOK_EVERY_SECONDS = 5
        internal const val CANCEL_EVERY_SECONDS = 5
        internal const val RESULT_SECONDS = 45
        internal const val UNCONFIRMED_SECONDS = 20

        /** How long an approved bolus may take before it goes out. */
        internal const val HAND_OVER_SECONDS = 20

        /**
         * How long the pump may take to list a bolus as running after it has taken it. Meanwhile it can be stopped. A t:slim X2 begins to deliver about
         * 15 seconds after the request.
         */
        internal const val LISTED_SECONDS = 45

        /** How long after its end the pump may take to write down a bolus. */
        internal const val RECORD_SECONDS = 5

        /** An answer that comes later than this after a permission was asked for is not the answer to that. */
        internal const val ANSWER_SECONDS = 15L

        /** After the user has been told to look at the pump, it is asked on. Most boluses are over by then. */
        internal const val ASK_ON_EVERY_SECONDS = 10
        private const val ASK_ON_SECONDS = 15 * 60

        /** Extended ones included. */
        private val LONGEST_BOLUS: Duration = Duration.ofHours(9)
        private val CLOCK_SLACK: Duration = Duration.ofMinutes(5)
        private val SAME_START: Duration = Duration.ofSeconds(30)
    }
}

/** What was asked for, in every stage that has it. */
fun BolusStage.order(): BolusOrder? = when (this) {
    BolusStage.Editing -> null
    is BolusStage.Confirming -> order
    is BolusStage.Sending -> order
    is BolusStage.Running -> order
    is BolusStage.Stopping -> order
    is BolusStage.Finished -> order
}
