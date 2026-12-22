package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.Prefs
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
            val requests = order.toRequests(bolusId)
            Timber.i("bolus request: %s after %s", requests.bolus, requests.entries)
            if (requests.entries.isNotEmpty()) line?.send(SendType.STANDARD, requests.entries)
            line?.requestBolus(requests.bolus)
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
        override fun isRequestWaiting(): Boolean? =
            context?.getSharedPreferences("WearX2", Context.MODE_PRIVATE)?.let { !it.getString("initiateBolusRequest", null).isNullOrEmpty() }
    }

    val session: BolusSession by lazy {
        BolusSession(MainScope(), port) { first ->
            // Insulin on board decides the dose, so these three never come from a cache.
            send(if (first) SendType.BUST_CACHE else SendType.STANDARD, BolusCalcDataSnapshotRequest(), LastBGRequest(), TimeSinceResetRequest())
        }
    }

    val isConnected: Boolean get() = line?.isConnected() == true

    private fun send(type: SendType, vararg messages: Message) {
        val line = line ?: return
        if (line.isConnected()) line.send(type, messages.toList())
    }

    /** How long a request may wait for its approval. The one that approves itself gets half a minute more. */
    fun approvalSeconds(context: Context): Int = Prefs(context).wearBolusAutoApproveTimeoutSeconds().takeIf { it > 0 }?.plus(30) ?: 60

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
        if (service == null) return session.onPumpMessage(message)
        return when (message) {
            is BolusPermissionReleaseResponse -> true
            is BolusPermissionResponse -> session.flow.stage is BolusStage.Confirming
            is InitiateBolusResponse -> hasOne
            else -> false
        }
    }

    /** @return true when the error is about the bolus on screen, which then shows it. */
    fun onPumpError(error: ErrorPresentation): Boolean = when {
        service == null -> take(error)
        error.isAnswerTo(PERMISSION_OP_CODE) -> session.flow.stage is BolusStage.Confirming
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

    /** After a start or a reconnect: is a bolus from this app or the watch still running? The answer goes to the flow. */
    fun lookForRunning() {
        if (session.flow.stage == BolusStage.Editing) port.askCurrent()
    }

    // --- The second yes -----------------------------------------------------------------------------------------------------------

    fun askApproval(request: InitiateBolusRequest, fromWatch: Boolean, autoApproveSeconds: Int) {
        if (approval?.request?.bolusID == request.bolusID) return
        approval = BolusApproval(request, fromWatch, autoApproveSeconds, port.approvalSeconds)
    }

    /** The answer given in the app. It takes the same way as the buttons of the notification, with the same checks. */
    fun answerApproval(yes: Boolean) {
        val asked = approval ?: return
        approval = null
        val context = context ?: return
        Timber.i("bolus approval in the app: %s for %s u", yes, asked.units)
        context.sendBroadcast(BolusNotificationBroadcastReceiver.answer(context, asked.request, yes))
    }

    /** The question has been settled elsewhere, or has run out. */
    fun isApprovalOver(asked: BolusApproval, now: Instant = Instant.now()): Boolean =
        asked.secondsLeft(now) <= 0 || port.isRequestWaiting() == false ||
            (!asked.fromWatch && session.flow.stage !is BolusStage.Sending)

    /** Approved and about to be sent. One from the watch is followed from here on. */
    fun approved(request: InitiateBolusRequest) {
        approval = null
        if (session.flow.bolusId == request.bolusID) session.flow.approved()
        else session.flow.follow(InsulinUnit.from1000To1(request.totalVolume), request.bolusID)
    }

    /** It was turned down, or could not be sent. */
    fun notSent(bolusId: Int, reason: NotGivenReason = NotGivenReason.NOT_APPROVED) {
        if (approval?.request?.bolusID == bolusId) approval = null
        if (session.flow.bolusId == bolusId) session.flow.rejected(reason)
    }

    /** From the notification. It may be from before the app was restarted, so this bolus need not be known here. */
    fun stop(bolusId: Int, units: Double) {
        session.flow.follow(units, bolusId, resumed = true)
        if (session.flow.bolusId == bolusId) session.flow.stop() else port.cancel(bolusId)
    }
}
