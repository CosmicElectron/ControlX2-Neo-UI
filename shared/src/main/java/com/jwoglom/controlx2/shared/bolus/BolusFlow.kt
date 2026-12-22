package com.jwoglom.controlx2.shared.bolus

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import java.time.Instant

/** Exactly what is sent. Fixed when the user taps Deliver; every figure shown from then on comes from here. */
data class BolusOrder(
    val parameters: BolusParameters,
    val breakdown: BolusCalcUnits,
    val glucose: BolusGlucose?,
    val snapshot: BolusCalcDataSnapshotResponse,
    val timeSinceReset: TimeSinceResetResponse,
) {
    val units: Double get() = parameters.units

    companion object {
        /** Null unless the plan can be given. */
        fun from(plan: BolusPlan?, answers: BolusAnswers): BolusOrder? {
            if (plan == null || plan.problem != null || plan.units < MIN_BOLUS_UNITS) return null
            return BolusOrder(plan.parameters, plan.breakdown, plan.glucose, answers.snapshot ?: return null, answers.timeSinceReset ?: return null)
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
    data class Confirming(val order: BolusOrder, val permission: BolusPermission) : BolusStage

    /**
     * Handed over. As far as is known the pump has not taken it yet. [resumed]: the app was restarted in the middle of
     * it, so the pump may have taken it long ago.
     */
    data class Sending(
        val order: BolusOrder, val bolusId: Int, val needsApproval: Boolean, val approved: Boolean, val since: Instant, val resumed: Boolean = false,
    ) : BolusStage {
        val isWaitingForApproval: Boolean get() = needsApproval && !approved
    }

    /** [stopRefused]: the pump was asked to stop it and did not. */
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
    fun request(order: BolusOrder, bolusId: Int)
    fun cancel(bolusId: Int)

    /** Throws away the request that waits for approval, so that a late "yes" can no longer start it. */
    fun forgetRequest(bolusId: Int)
    fun askCurrent()
    fun askLast()
    fun needsApproval(units: Double): Boolean
    val approvalSeconds: Int

    /** Whether the request still waits for approval. Null where that cannot be seen. */
    fun isRequestWaiting(): Boolean?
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
) {
    var stage by mutableStateOf<BolusStage>(BolusStage.Editing)
        private set

    /** Told about every change of [stage], also while no screen is looking. */
    var onStage: (BolusStage) -> Unit = {}

    /** The bolus that is under way. */
    val bolusId: Int? get() = stage.id()

    private var ticker: Job? = null

    /** Seconds in this stage, and how many of them with the pump in reach. */
    private var ticks = 0
    private var connectedTicks = 0

    /** The pump has shown in one way or another that it took this bolus. */
    private var started = false

    /** The pump's latest word on what is running: this bolus or not. */
    private var isRunningNow = false

    // Answers heard since the last turning point, that do not know this bolus
    private var currentDenies = false
    private var lastDenies = false
    private var requestGoneFor = 0
    private var expired = false

    /** A no that came after the approval, see [turnedDownLate]. */
    private var lateNo: NotGivenReason? = null

    /** The question was closed before the pump answered. A yes that still comes has to be given back. */
    private var owesRelease = false

    private fun enter(next: BolusStage) {
        stage = next
        ticks = 0
        connectedTicks = 0
        currentDenies = false
        lastDenies = false
        if (next is BolusStage.Editing || next is BolusStage.Finished) {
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
        onStage(next)
    }

    // --- What the user does ---------------------------------------------------------------------------------------------------

    fun deliver(order: BolusOrder) {
        if (stage != BolusStage.Editing || order.units < MIN_BOLUS_UNITS) return
        owesRelease = false
        enter(BolusStage.Confirming(order, BolusPermission.Asking))
        port.askPermission()
    }

    fun askPermissionAgain() {
        val s = stage as? BolusStage.Confirming ?: return
        if (s.permission is BolusPermission.Refused || s.permission is BolusPermission.NoAnswer) {
            enter(s.copy(permission = BolusPermission.Asking))
            port.askPermission()
        }
    }

    /** Closes the question. Nothing has been sent at that point. */
    fun backToEditing() {
        val s = stage as? BolusStage.Confirming ?: return
        when (val permission = s.permission) {
            is BolusPermission.Granted -> port.releasePermission(permission.bolusId)
            BolusPermission.Asking, BolusPermission.NoAnswer -> owesRelease = true
            is BolusPermission.Refused -> {}
        }
        enter(BolusStage.Editing)
    }

    fun confirm() {
        val s = stage as? BolusStage.Confirming ?: return
        val granted = s.permission as? BolusPermission.Granted ?: return
        forgetTheLastOne()
        enter(BolusStage.Sending(s.order, granted.bolusId, port.needsApproval(s.order.units), approved = false, since = now()))
        port.request(s.order, granted.bolusId)
    }

    private fun forgetTheLastOne() {
        started = false
        isRunningNow = false
        requestGoneFor = 0
        expired = false
        lateNo = null
    }

    /**
     * A bolus that was approved and sent, though it was not begun here: one from the watch, or one from before the app
     * was restarted. From here on it is followed, and can be stopped, like any other.
     */
    fun follow(units: Double, bolusId: Int, resumed: Boolean = false) {
        val s = stage
        if (bolusId <= 0 || s.id() == bolusId) return
        // The newer request has taken the place of one that nobody has approved yet.
        if (s.isUnderWay && (s as? BolusStage.Sending)?.isWaitingForApproval != true) return
        backToEditing()
        forgetTheLastOne()
        enter(BolusStage.Sending(BolusOrder.found(units), bolusId, needsApproval = false, approved = true, since = now(), resumed = resumed))
    }

    /** Approved. Where that is not heard of, it is seen by what the pump does next. */
    fun approved() {
        val s = stage as? BolusStage.Sending ?: return
        if (s.isWaitingForApproval) enter(s.copy(approved = true))
    }

    /** Turned down, or not sent for another reason. Only while it certainly has not been sent. */
    fun rejected(reason: NotGivenReason = NotGivenReason.NOT_APPROVED) {
        val s = stage as? BolusStage.Sending ?: return
        if (s.isWaitingForApproval) finish(BolusOutcome.NotGiven(reason))
    }

    /**
     * Word that it was not sent, although it had been approved and handed on. Such a message does not name the bolus it
     * is about, so it is believed only once the pump knows nothing of this one either.
     */
    fun turnedDownLate(reason: NotGivenReason) {
        val s = stage as? BolusStage.Sending ?: return
        if (s.isWaitingForApproval) return rejected(reason)
        if (started) return
        lateNo = reason
        currentDenies = false
        lastDenies = false
        port.askCurrent()
        port.askLast()
    }

    fun stop() {
        val (order, id) = when (val s = stage) {
            is BolusStage.Sending -> s.order to s.bolusId
            is BolusStage.Running -> s.order to s.bolusId
            else -> return
        }
        enter(BolusStage.Stopping(order, id, now()))
        port.forgetRequest(id)
        port.cancel(id)
    }

    /** The outcome has been read. */
    fun done() {
        if (stage is BolusStage.Finished) enter(BolusStage.Editing)
    }

    // --- What the pump says -----------------------------------------------------------------------------------------------------

    fun onPermission(r: BolusPermissionResponse) {
        val s = stage as? BolusStage.Confirming
        if (s == null || s.permission != BolusPermission.Asking) {
            // The answer to a question that is no longer open. Without one it is the watch's, and none of our business.
            if ((owesRelease || s?.permission == BolusPermission.NoAnswer) && r.isPermissionGranted) port.releasePermission(r.bolusId)
            owesRelease = false
            return
        }
        enter(s.copy(permission = if (r.isPermissionGranted && r.bolusId > 0) BolusPermission.Granted(r.bolusId) else BolusPermission.Refused(r.nackReason)))
    }

    /** A general error that names the permission request. */
    fun onPermissionError() {
        val s = stage as? BolusStage.Confirming ?: return
        if (s.permission == BolusPermission.Asking) enter(s.copy(permission = BolusPermission.Refused(null)))
    }

    fun onInitiated(r: InitiateBolusResponse) {
        val s = stage
        val (order, id) = when (s) {
            is BolusStage.Sending -> s.order to s.bolusId
            is BolusStage.Stopping -> s.order to s.bolusId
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
        val id = s.id() ?: return
        val active = r.bolusId == id && (r.status == CurrentBolusStatus.REQUESTING || r.status == CurrentBolusStatus.DELIVERING)
        isRunningNow = active
        if (active) {
            started = true
            currentDenies = false
            val phase = if (r.status == CurrentBolusStatus.DELIVERING) BolusPhase.DELIVERING else BolusPhase.PREPARING
            when (s) {
                is BolusStage.Sending -> enter(BolusStage.Running(s.order, id, phase, now()))
                is BolusStage.Running -> if (s.phase != phase) {
                    stage = s.copy(phase = phase, since = if (s.phase == BolusPhase.CHECKING) s.since else now())
                    onStage(stage)
                }
                is BolusStage.Stopping -> if (s.answered == false) enter(BolusStage.Running(s.order, id, phase, now(), stopRefused = true))
                else -> {}
            }
            return
        }
        currentDenies = true
        if (s is BolusStage.Running && s.phase != BolusPhase.CHECKING && (s.phase == BolusPhase.DELIVERING || ticks >= 2)) {
            // Right after it was taken, the pump may not list it for a moment. Later it means that it is over.
            enter(s.copy(phase = BolusPhase.CHECKING))
            port.askLast()
        }
        settle()
    }

    /**
     * A bolus that was given by app and is running, though nothing is known of it here: the app was closed and has started
     * again, or it was given from the watch. It is followed, and can be stopped, like any other.
     */
    private fun adopt(r: CurrentBolusStatusResponse) {
        val active = r.status == CurrentBolusStatus.REQUESTING || r.status == CurrentBolusStatus.DELIVERING
        if (!active || r.bolusId <= 0 || r.bolusSource != BolusSource.BLUETOOTH_REMOTE_BOLUS) return
        started = true
        isRunningNow = true
        val phase = if (r.status == CurrentBolusStatus.DELIVERING) BolusPhase.DELIVERING else BolusPhase.PREPARING
        enter(BolusStage.Running(BolusOrder.found(InsulinUnit.from1000To1(r.requestedVolume)), r.bolusId, phase, now()))
    }

    fun onLast(r: LastBolusStatusAbstractResponse) {
        val s = stage
        val id = s.id() ?: return
        if (isRunningNow) return // it is going on, so no record can be its result yet
        if (r.bolusId != id) {
            when {
                // The newest bolus the pump has finished came before this one, so this one has not been finished.
                isOlder(r.bolusId, than = id) -> {
                    lastDenies = true
                    settle()
                }
                // Another bolus came after this one and covers its result. What came of this one cannot be told from here,
                // except while nobody has approved it yet.
                s is BolusStage.Sending && s.isWaitingForApproval && !expired -> {}
                currentDenies || (s is BolusStage.Running && s.phase == BolusPhase.CHECKING) ->
                    finish(BolusOutcome.Unknown(stopped = (s as? BolusStage.Stopping)?.answered == true))
            }
            return
        }
        started = true
        val given = InsulinUnit.from1000To1(r.deliveredVolume)
        val asked = stage.order()?.units ?: return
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
        when (val s = stage) {
            is BolusStage.Confirming -> when {
                s.permission == BolusPermission.Asking && ticks >= PERMISSION_SECONDS -> enter(s.copy(permission = BolusPermission.NoAnswer))
                // Insulin on board and glucose move on while the question stands open.
                ticks >= CONFIRM_SECONDS -> backToEditing()
            }

            is BolusStage.Sending -> if (s.isWaitingForApproval) waitForApproval(s.bolusId) else waitForPump()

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
                if (s.answered != null && connectedTicks >= RESULT_SECONDS) finish(BolusOutcome.Unknown(stopped = s.answered))
            }

            else -> {}
        }
    }

    private fun waitForApproval(bolusId: Int) {
        // Gone while nobody here answered: turned down in the notification, or no longer valid. The pump may have
        // refused it in the same moment, so its answer gets a chance to come first.
        requestGoneFor = if (port.isRequestWaiting() == false) requestGoneFor + 1 else 0
        when {
            requestGoneFor >= 3 -> finish(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED))
            !expired && ticks > port.approvalSeconds -> {
                expired = true
                port.forgetRequest(bolusId)
                currentDenies = false
                lastDenies = false
                port.askCurrent()
                port.askLast()
            }
            expired -> {
                port.askCurrent()
                port.askLast()
                if (ticks > port.approvalSeconds + UNCONFIRMED_SECONDS && connectedTicks >= UNCONFIRMED_SECONDS) finish(BolusOutcome.Unknown(stopped = false))
            }
            // In case the "yes" was given elsewhere and the pump's answer was missed.
            ticks % 5 == 0 -> port.askCurrent()
        }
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
            is BolusStage.Stopping ->
                if (s.answered != null || connectedTicks >= UNCONFIRMED_SECONDS) finish(BolusOutcome.NotGiven(NotGivenReason.CANCELLED))
            is BolusStage.Sending ->
                if (expired) finish(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED_IN_TIME))
                else lateNo?.let { finish(BolusOutcome.NotGiven(it)) }
            else -> {}
        }
    }

    private fun finish(outcome: BolusOutcome) {
        val order = stage.order() ?: return
        val id = stage.id() ?: return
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

    companion object {
        internal const val PERMISSION_SECONDS = 10
        internal const val CONFIRM_SECONDS = 60
        internal const val CANCEL_EVERY_SECONDS = 5
        internal const val RESULT_SECONDS = 45
        internal const val UNCONFIRMED_SECONDS = 20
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
