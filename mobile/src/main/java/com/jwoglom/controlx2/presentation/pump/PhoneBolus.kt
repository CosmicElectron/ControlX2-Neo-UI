package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.pump.BolusManager
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.toRequests
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BolusCalcDataSnapshotRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ExtendedBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBGRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionReleaseResponse
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import kotlinx.coroutines.MainScope
import timber.log.Timber
import java.time.Duration
import java.time.Instant

/** A bolus that waits for the second yes. It comes from this phone or from the watch. */
class BolusApproval(
    val request: InitiateBolusRequest,
    val fromWatch: Boolean,
    /** More than 0: it goes ahead by itself after this many seconds. */
    val autoApproveSeconds: Int,
    val validSeconds: Int,
    val since: Instant = Instant.now(),
    /** The bolus of the page in this app, and not one from the watch or from elsewhere. */
    val isOwn: Boolean = false,
    /** Its user was looking at the app when it was asked. */
    val isAskedOnPage: Boolean = false,
) {
    val units: Double get() = InsulinUnit.from1000To1(request.totalVolume)
    fun secondsLeft(now: Instant): Int = (validSeconds - Duration.between(since, now).seconds).toInt()
}

/**
 * The phone's one bolus. It lives as long as the app's process, so neither closing the page nor closing the app loses
 * it, and the page and the notification always say the same.
 *
 * The pump is reached through the service in this process. Only when the watch holds the connection, and there is no
 * such service, does the activity stand in with its way over the message bus.
 *
 * Everything here happens on the main thread.
 */
object PhoneBolus {
    /** A way to the pump. */
    interface Line {
        fun isConnected(): Boolean
        fun send(type: SendType, messages: List<Message>)

        /** Hands the bolus over. It starts once it is approved. */
        fun requestBolus(request: InitiateBolusRequest)

        /** Throws the bolus away if it still waits for approval. */
        fun forgetRequest(bolusId: Int)
    }

    private var context: Context? = null
    private var service: Line? = null
    private var activity: Line? = null
    private val line: Line? get() = service ?: activity

    var approval by mutableStateOf<BolusApproval?>(null)

    private val port = object : BolusPort {
        override fun isConnected() = this@PhoneBolus.isConnected
        override fun askPermission() = send(SendType.BUST_CACHE, BolusPermissionRequest())
        override fun releasePermission(bolusId: Int) = send(SendType.BUST_CACHE, BolusPermissionReleaseRequest(bolusId))
        override fun request(order: BolusOrder, bolusId: Int) {
            val bolus = order.toRequests(bolusId).bolus
            Timber.i("bolus request: %s", bolus)
            // The watch holds the connection and takes it from here.
            if (!isGate) sendEntries(order, bolusId)
            line?.requestBolus(bolus)
        }
        override fun sendEntries(order: BolusOrder, bolusId: Int) {
            val entries = order.toRequests(bolusId).entries
            Timber.i("before bolus %d: %s", bolusId, entries)
            if (entries.isNotEmpty()) line?.send(SendType.STANDARD, entries)
        }
        override fun cancel(bolusId: Int) = send(SendType.BUST_CACHE, CancelBolusRequest(bolusId))
        override fun forgetRequest(bolusId: Int) {
            line?.forgetRequest(bolusId)
        }
        override fun askCurrent() = send(SendType.BUST_CACHE, CurrentBolusStatusRequest())
        override fun askLast() = send(SendType.STANDARD, LastBolusStatusRequestBuilder.create(PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()))

        // The same rules as BolusManager and BolusNotificationBroadcastReceiver have.
        override fun needsApproval(units: Double): Boolean {
            val threshold = context?.let { Prefs(it).bolusConfirmationInsulinThreshold() } ?: 0.0
            return threshold == 0.0 || units >= threshold
        }
        override val approvalSeconds: Int get() = context?.let(::approvalSeconds) ?: 60
        override fun isRequestWaiting(): Boolean? = isWaiting(session.flow.bolusId)

        // The service of this phone sends a bolus only after BolusNotificationBroadcastReceiver has reported it here.
        override val isGate: Boolean get() = service != null
    }

    /** Whether this bolus is the one that is stored and waits. Null when it is not this phone that keeps it. */
    private fun isWaiting(bolusId: Int?): Boolean? {
        val context = context ?: return null
        return if (service == null) null else BolusManager.waitingBolusId(context) == bolusId
    }

    val session: BolusSession by lazy {
        BolusSession(MainScope(), port) { first ->
            // Insulin on board decides the dose, so these three never come from a cache.
            send(if (first) SendType.BUST_CACHE else SendType.STANDARD, BolusCalcDataSnapshotRequest(), LastBGRequest(), TimeSinceResetRequest())
        }
    }

    val isConnected: Boolean get() = line?.isConnected() == true

    /** The bolus page says what is still to come of an extended bolus that runs. This only asks, and is not part of the dose. */
    fun askExtended() = send(SendType.STANDARD, ExtendedBolusStatusRequest())

    /** The second question is put by the service of this phone. When the watch holds the connection, the watch asks. */
    val asksHere: Boolean get() = service != null

    /** Whether this phone will put the second question about a bolus of so many units. */
    fun asksAgain(units: Double): Boolean = asksHere && port.needsApproval(units)

    /**
     * A bolus is under way and can be stopped over this link, so the app must not be restarted now. Without a link a restart
     * can only help: the bolus is picked up again afterwards.
     */
    val needsLink: Boolean get() = isConnected && session.flow.stage.isUnderWay

    /** The pump has something to say about a bolus, from the question whether it permits one on. */
    val mayBeAnswered: Boolean get() = session.flow.stage.let { it is BolusStage.Confirming || it.isUnderWay }

    private fun send(type: SendType, vararg messages: Message) {
        val line = line ?: return
        if (line.isConnected()) line.send(type, messages.toList())
    }

    /** How long a request may wait for its approval. The one that approves itself gets half a minute more. */
    fun approvalSeconds(context: Context): Int = Prefs(context).wearBolusAutoApproveTimeoutSeconds().takeIf { it > 0 }?.plus(30) ?: 60

    // --- What the user is looking at --------------------------------------------------------------------------------------------

    /** The app is on the screen. What it says there must not pop up over it as well. */
    var isInSight = false
        set(value) {
            if (field == value) return
            field = value
            tellNotification()
        }

    /** The bolus page is open in front of the user, and says all there is to say about this bolus. */
    fun isPageInSight(bolusId: Int?): Boolean = isInSight && session.isOpen && bolusId != null && bolusId == session.flow.stage.lastId()

    private fun BolusStage.lastId(): Int? = if (this is BolusStage.Finished) bolusId else session.flow.bolusId

    /**
     * Whether a question has to be put into a notification: only for someone who is not looking at the app, such as the owner of
     * the watch with the phone in a pocket. A bolus of the app itself is approved in the app and nowhere else. The notification cannot
     * ask for a finger, so with that switched on it never asks about a bolus of this phone.
     */
    fun asksInNotification(question: BolusApproval): Boolean =
        !isInSight && !question.isAskedOnPage && (question.fromWatch || context?.let { Prefs(it).ownerCheckBeforeBolus() } != true)

    // --- Who reaches the pump ---------------------------------------------------------------------------------------------------

    /** The service is there. From now on it passes on everything the pump says, and is told how the bolus goes. */
    fun serve(context: Context, line: Line, onStage: (BolusStage) -> Unit) {
        this.context = context.applicationContext
        service = line
        session.flow.onStage = onStage
    }

    fun stopServing(line: Line) {
        if (service !== line) return
        service = null
        session.flow.onStage = {}
    }

    fun connect(context: Context, line: Line) {
        this.context = context.applicationContext
        activity = line
    }

    fun disconnect(line: Line) {
        if (activity === line) activity = null
    }

    // --- What the pump says -----------------------------------------------------------------------------------------------------

    fun fromService(message: Message) {
        session.onPumpMessage(message)
    }

    fun fromService(error: ErrorPresentation) {
        take(error)
    }

    /**
     * The activity has got an answer of the pump. The service has passed it on already, if there is one.
     * @return true when the bolus page shows what came of it, so that nothing else has to.
     */
    fun onPumpMessage(message: Message): Boolean {
        // Every answer to a permission was asked for by a bolus of this phone. If its page is gone (the user went back
        // before the pump answered), there is nothing left to do and a box about it would only confuse.
        if (message is BolusPermissionResponse) {
            if (service == null) session.onPumpMessage(message)
            return true
        }
        if (service == null) return session.onPumpMessage(message)
        return when (message) {
            is BolusPermissionReleaseResponse -> true
            is InitiateBolusResponse -> hasOne
            else -> false
        }
    }

    /** @return true when the error is about the bolus on screen, which then shows it. */
    fun onPumpError(error: ErrorPresentation): Boolean = when {
        service == null -> take(error) || error.isAnswerTo(PERMISSION_OP_CODE)
        error.isAnswerTo(PERMISSION_OP_CODE) -> true
        error.isAnswerTo(INITIATE_OP_CODE) -> hasOne
        else -> false
    }

    /** A bolus is under way, or its result stands. */
    private val hasOne: Boolean get() = session.flow.stage.isUnderWay || session.flow.stage is BolusStage.Finished

    private fun take(error: ErrorPresentation): Boolean {
        val stage = session.flow.stage
        return when {
            error.isAnswerTo(PERMISSION_OP_CODE) -> (stage is BolusStage.Confirming).also { session.flow.onPermissionError() }
            error.isAnswerTo(INITIATE_OP_CODE) -> (stage is BolusStage.Sending || stage is BolusStage.Stopping).also { session.flow.onInitiateError() }
            else -> false
        }
    }

    private fun ErrorPresentation.isAnswerTo(opCode: Byte) = name == TandemError.ERROR_RESPONSE.name && requestCodeId?.toByte() == opCode
    private val PERMISSION_OP_CODE: Byte = BolusPermissionRequest().opCode()
    private val INITIATE_OP_CODE: Byte = InitiateBolusRequest().opCode()

    /**
     * After a start or a reconnect: is a bolus from this app or the watch still running? And what came of the one that the
     * pump had said nothing about? The answers go to the flow.
     */
    fun lookForRunning() {
        if (!session.flow.wantsToKnow) return
        port.askCurrent()
        port.askLast()
    }

    // --- The second yes -----------------------------------------------------------------------------------------------------------

    /** The user went back before the question was even put. It gets its "no" as soon as it comes. */
    private var declined: Int? = null

    fun askApproval(request: InitiateBolusRequest, fromWatch: Boolean, autoApproveSeconds: Int) {
        if (approval?.request?.cargo?.contentEquals(request.cargo) == true) return
        val isOwn = !fromWatch && session.flow.bolusId == request.bolusID
        approval = BolusApproval(request, fromWatch, autoApproveSeconds, port.approvalSeconds, isOwn = isOwn, isAskedOnPage = isOwn && isInSight)
        // One answer of the pump can reach both devices, and then both use the same number for different doses.
        if (fromWatch) session.flow.replacedBy(request.bolusID)
        if (isOwn && declined == request.bolusID) answerApproval(false)
        tellNotification()
    }

    /** Question and result share one place in the notification, so it has to know when a question comes or goes. */
    private fun tellNotification() = session.flow.onStage(session.flow.stage)

    /** The answer given in the app. It takes the same way as the buttons of the notification, with the same checks. */
    fun answerApproval(yes: Boolean) {
        val asked = approval
        declined = if (asked == null && !yes) session.flow.bolusId else null
        if (asked == null) return
        approval = null
        val context = context ?: return
        Timber.i("bolus approval in the app: %s for %s u", yes, asked.units)
        context.sendBroadcast(BolusNotificationBroadcastReceiver.answer(context, asked.request, yes))
    }

    /** The question has been settled elsewhere, or has run out. */
    fun isApprovalOver(asked: BolusApproval, now: Instant = Instant.now()): Boolean =
        asked.secondsLeft(now) <= 0 || isWaiting(asked.request.bolusID) == false ||
            (asked.isOwn && session.flow.stage !is BolusStage.Sending)

    /** The question that stands at this moment, on the screen or in the notification. */
    fun openQuestion(now: Instant = Instant.now()): BolusApproval? = approval?.takeUnless { isApprovalOver(it, now) }

    /**
     * Approved. One from this phone goes out at once. One from the watch goes back there first, which compares it with
     * what was asked for, and is followed from here on.
     */
    fun approved(request: InitiateBolusRequest, fromWatch: Boolean) {
        approval = null
        if (session.flow.bolusId == request.bolusID) session.flow.approved()
        else session.flow.follow(InsulinUnit.from1000To1(request.totalVolume), request.bolusID, held = fromWatch && service != null)
    }

    /** The service hands it to the pump now. */
    fun goesOut(bolusId: Int) {
        if (session.flow.bolusId == bolusId) session.flow.approved()
    }

    /** It was turned down, or could not be sent. */
    fun notSent(bolusId: Int, reason: NotGivenReason = NotGivenReason.NOT_APPROVED) {
        if (approval?.request?.bolusID == bolusId) approval = null
        if (session.flow.bolusId == bolusId) session.flow.rejected(reason)
        else tellNotification()
    }

    /** Nobody wants it any more: it was cancelled on the watch, or here. There is nothing left to ask. */
    fun withdrawn(bolusId: Int) {
        if (approval?.request?.bolusID != bolusId) return
        approval = null
        tellNotification()
    }

    /** From the notification. It may be from before the app was restarted, so this bolus need not be known here. */
    fun stop(bolusId: Int, units: Double) {
        session.flow.follow(units, bolusId, resumed = true)
        if (session.flow.bolusId == bolusId) session.flow.stop() else port.cancel(bolusId)
    }
}
