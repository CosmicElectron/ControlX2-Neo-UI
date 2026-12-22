package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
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
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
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
 * The phone's one bolus. It lives as long as the app's process, so neither closing the page nor turning the phone loses
 * it. The activity plugs in how to reach the pump; everything else only looks at [session] and [approval].
 */
object PhoneBolus {
    private var context: Context? = null
    private var sendPumpCommands: (SendType, List<Message>) -> Unit = { _, _ -> }
    private var sendRequest: (Int, BolusParameters, BolusCalcUnits, BolusCalcDataSnapshotResponse, TimeSinceResetResponse) -> Unit = { _, _, _, _, _ -> }
    private var forget: () -> Unit = {}

    var approval by mutableStateOf<BolusApproval?>(null)

    private val port = object : BolusPort {
        override fun isConnected() = dataStore.pumpConnected.value == true
        override fun askPermission() = sendPumpCommands(SendType.BUST_CACHE, listOf(BolusPermissionRequest()))
        override fun releasePermission(bolusId: Int) = sendPumpCommands(SendType.BUST_CACHE, listOf(BolusPermissionReleaseRequest(bolusId)))
        override fun request(order: BolusOrder, bolusId: Int) =
            sendRequest(bolusId, order.parameters, order.breakdown, order.snapshot, order.timeSinceReset)
        override fun cancel(bolusId: Int) = sendPumpCommands(SendType.BUST_CACHE, listOf(CancelBolusRequest(bolusId)))
        override fun forgetRequest() = forget()
        override fun askCurrent() = sendPumpCommands(SendType.BUST_CACHE, listOf(CurrentBolusStatusRequest()))
        override fun askLast() = sendPumpCommands(
            SendType.STANDARD, listOf(LastBolusStatusRequestBuilder.create(PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get())),
        )

        // The same rules as BolusManager and BolusNotificationBroadcastReceiver have in the service.
        override fun needsApproval(units: Double): Boolean {
            val threshold = context?.let { Prefs(it).bolusConfirmationInsulinThreshold() } ?: 0.0
            return threshold == 0.0 || units >= threshold
        }
        override val approvalSeconds: Int
            get() = context?.let { Prefs(it).wearBolusAutoApproveTimeoutSeconds() }?.takeIf { it > 0 }?.plus(30) ?: 60

        override fun isRequestWaiting(): Boolean? =
            context?.getSharedPreferences("WearX2", Context.MODE_PRIVATE)?.let { !it.getString("initiateBolusRequest", null).isNullOrEmpty() }
    }

    val session: BolusSession by lazy {
        BolusSession(MainScope(), port) { first ->
            // Insulin on board decides the dose, so these three never come from a cache.
            sendPumpCommands(
                if (first) SendType.BUST_CACHE else SendType.STANDARD,
                listOf(BolusCalcDataSnapshotRequest(), LastBGRequest(), TimeSinceResetRequest()),
            )
        }
    }

    fun connect(
        context: Context,
        sendPumpCommands: (SendType, List<Message>) -> Unit,
        sendServiceBolusRequest: (Int, BolusParameters, BolusCalcUnits, BolusCalcDataSnapshotResponse, TimeSinceResetResponse) -> Unit,
        sendServiceBolusCancel: () -> Unit,
    ) {
        this.context = context.applicationContext
        this.sendPumpCommands = sendPumpCommands
        this.sendRequest = sendServiceBolusRequest
        this.forget = sendServiceBolusCancel
    }

    /** After a start or a reconnect: is a bolus from this app or the watch still running? The answer goes to the flow. */
    fun lookForRunning() {
        if (session.flow.stage == BolusStage.Editing) port.askCurrent()
    }

    /** The service asks for the second yes. */
    fun askApproval(request: InitiateBolusRequest, fromWatch: Boolean, autoApproveSeconds: Int) {
        approval = BolusApproval(request, fromWatch, autoApproveSeconds, port.approvalSeconds)
    }

    fun answerApproval(yes: Boolean) {
        val asked = approval ?: return
        approval = null
        val context = context ?: return
        Timber.i("bolus approval in the app: %s for %s u", yes, asked.units)
        // The same broadcast as the buttons of the notification. The receiver checks the request, its age and the signature.
        context.sendBroadcast(
            Intent(context, BolusNotificationBroadcastReceiver::class.java)
                .putExtra("action", if (yes) "INITIATE" else "REJECT")
                .apply { if (yes) putExtra("request", com.jwoglom.controlx2.shared.PumpMessageSerializer.toBytes(asked.request)) }
        )
        if (!asked.fromWatch) if (yes) session.flow.approved() else session.flow.rejected()
    }

    /** The question has been settled elsewhere, or has run out. */
    fun isApprovalOver(asked: BolusApproval, now: Instant = Instant.now()): Boolean =
        asked.secondsLeft(now) <= 0 || port.isRequestWaiting() == false ||
            (!asked.fromWatch && session.flow.stage !is BolusStage.Sending)

    /** @return true when the error is about the bolus on screen, which then shows it. */
    fun onPumpError(error: ErrorPresentation): Boolean {
        if (error.name != TandemError.ERROR_RESPONSE.name) return false
        val stage = session.flow.stage
        return when (error.requestCodeId?.toByte()) {
            BolusPermissionRequest().opCode() -> (stage is BolusStage.Confirming).also { session.flow.onPermissionError() }
            INITIATE_OP_CODE -> (stage is BolusStage.Sending || stage is BolusStage.Stopping).also { session.flow.onInitiateError() }
            else -> false
        }
    }

    private val INITIATE_OP_CODE: Byte = InitiateBolusRequest().opCode()
}
