package com.jwoglom.controlx2.test

import com.jwoglom.controlx2.presentation.pump.Buzz
import com.jwoglom.controlx2.presentation.pump.WatchBolusBridge
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusPlan
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BolusCalcDataSnapshotRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBGRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBolusStatusV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import java.time.Instant

/** A pump that gives a bolus slowly, 0.05 u a second, and answers as the real one is known to. */
class PretendPump(private val seconds: () -> Long) {
    var snapshot = BolusCalcDataSnapshotResponse(false, 130, 850, 142, 110, 36, true, 10_000, 25_000, 0, false, false, true)
    var nextId = 77
    var refuses = false
    var takesBolus = true
    var stopsWhenTold = true

    /** What it was told to give, in thousandths. The one thing that must never be wrong. */
    val given = mutableListOf<InitiateBolusRequest>()
    val asked = mutableListOf<Message>()

    private class Bolus(val id: Int, val total: Long, val since: Long, val source: Int) {
        var stoppedAt: Long? = null
    }

    private var bolus: Bolus? = null

    /** The one before, whose record is the last one for as long as the next one runs. */
    private var before: Bolus? = null
    /** The pump's own clock. It counts from its last restart, here a quarter of an hour ago. */
    private fun clock(at: Long = seconds()) = 1000 + at
    private fun delivered(b: Bolus) = minOf(b.total, ((b.stoppedAt ?: seconds()) - b.since) * 50)
    private fun runs(b: Bolus?) = b != null && b.stoppedAt == null && delivered(b) < b.total

    /** One that was given from the phone. */
    fun start(id: Int, total: Long, source: Int = 8) { before = bolus; bolus = Bolus(id, total, seconds(), source) }

    fun take(request: InitiateBolusRequest): Message {
        if (!takesBolus) return InitiateBolusResponse(1, request.bolusID, 1)
        given += request
        start(request.bolusID, request.totalVolume)
        return InitiateBolusResponse(0, request.bolusID, 0)
    }

    fun answer(message: Message): Message? {
        asked += message
        val b = bolus
        return when (message) {
            is BolusCalcDataSnapshotRequest -> snapshot
            is LastBGRequest -> LastBGResponse(0, 0, 0)
            is TimeSinceResetRequest -> TimeSinceResetResponse(clock(), clock())
            is BolusPermissionRequest -> if (refuses) BolusPermissionResponse(1, 0, 1) else BolusPermissionResponse(0, nextId++, 0)
            is CurrentBolusStatusRequest ->
                if (runs(b)) CurrentBolusStatusResponse(1, b!!.id, clock(b.since), b.total, b.source, 0) else CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0)
            is LastBolusStatusV2Request -> (if (runs(b)) before else b).let { last ->
                if (last == null) LastBolusStatusV2Response(1, 60, 100, 2000, 3, 0, 1, 0, 2000)
                else LastBolusStatusV2Response(1, last.id, clock(last.since), delivered(last), if (delivered(last) < last.total) 4 else 3, last.source, 1, 0, last.total)
            }
            is CancelBolusRequest ->
                if (stopsWhenTold && runs(b) && b!!.id == message.bolusId) { b.stoppedAt = seconds(); CancelBolusResponse(0, message.bolusId, 0) }
                else CancelBolusResponse(1, message.bolusId, 2)
            else -> null
        }
    }
}

/**
 * The phone as the watch knows it: it carries the messages to the pump and back, keeps the bolus of the watch until its
 * user has approved it, signs it, and takes only what comes back with its own signature and has not been withdrawn.
 * The rules are those of BolusManager, BolusNotificationBroadcastReceiver, CommService and PumpCommHandler.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PretendPhone(private val startedAt: Instant = Instant.now()) {
    val time = TestCoroutineScheduler()
    val pump = PretendPump { time.currentTime / 1000 }
    val now: Instant get() = startedAt.plusMillis(time.currentTime)

    /** In reach of the watch. */
    var isThere = true
    var pumpIsThere = true
    var threshold = 0.0
    var autoSeconds = 0
    var deliveryActions = true

    val sent = mutableListOf<Pair<String, ByteArray>>()
    val buzzes = mutableListOf<Buzz>()
    var silences = 0

    private val scope = CoroutineScope(StandardTestDispatcher(time) + SupervisorJob())
    private var requests = 0
    private var requestedAt = 0L

    /** What waits for its user. */
    var waiting: InitiateBolusRequest? = null
        private set

    val bridge = WatchBolusBridge(
        scope,
        isConnected = { isThere && pumpIsThere },
        now = { now },
        buzz = { buzzes += it },
        onSilence = { silences++ },
        send = { path, data ->
            sent += path to data
            // It takes a moment through the air.
            scope.launch { delay(40); if (isThere) handle(path, data) }
        },
    )

    fun wait(seconds: Int) {
        time.advanceTimeBy(seconds * 1000L)
        time.runCurrent()
    }

    /** Just long enough for messages there and back. */
    fun moment() {
        time.advanceTimeBy(200)
        time.runCurrent()
    }

    private fun toWatch(path: String, data: ByteArray) {
        scope.launch { delay(40); if (isThere) bridge.onMessage(path, data) }
    }
    fun tell(message: Message) = toWatch(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(message))
    fun tell(path: String, text: String = "from_phone") = toWatch(path, text.toByteArray())

    fun paths() = sent.map { it.first }
    inline fun <reified T : Message> asked(): List<T> = pump.asked.filterIsInstance<T>()

    private fun secret() = "secret $requests"
    fun signed(request: InitiateBolusRequest): ByteArray = InitiateConfirmedBolusSerializer.toBytes(secret(), request)

    /** The user says yes on the phone. [instead]: a fault that signs another one. */
    fun approve(instead: InitiateBolusRequest? = null) {
        val request = waiting ?: return
        val valid = if (autoSeconds > 0) autoSeconds + 30 else 60
        if (time.currentTime - requestedAt > valid * 1000) return reject()
        if (!deliveryActions) {
            waiting = null
            return tell(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED)
        }
        toWatch(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, signed(instead ?: request))
    }

    fun reject() {
        waiting = null
        tell(MessagePaths.TO_CLIENT_BOLUS_REJECTED)
    }

    private fun handle(path: String, data: ByteArray) {
        when (path) {
            MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR -> {
                val request = PumpMessageSerializer.fromBytes(data) as InitiateBolusRequest
                val number = ++requests
                waiting = request
                requestedAt = time.currentTime
                tell(MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD, "$threshold")
                tell(MessagePaths.TO_CLIENT_WEAR_AUTO_APPROVE_TIMEOUT, "$autoSeconds")
                if (threshold != 0.0 && request.totalVolume < threshold * 1000) approve()
                else if (autoSeconds > 0) scope.launch { delay(autoSeconds * 1000L); if (requests == number) approve() }
            }
            MessagePaths.TO_SERVER_BOLUS_CANCEL -> if (waiting?.bolusID == String(data).toIntOrNull()) waiting = null
            MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS -> {
                val back = InitiateConfirmedBolusSerializer.fromBytes(secret(), data)
                when {
                    !back.left -> tell(MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)
                    waiting?.cargo?.contentEquals(back.right.cargo) != true -> {}
                    pumpIsThere -> tell(pump.take(back.right as InitiateBolusRequest))
                }
            }
            else -> if (path.startsWith(MessagePaths.PREFIX_TO_PUMP)) {
                for (message in PumpMessageSerializer.fromBulkBytes(data)) {
                    check(message !is InitiateBolusRequest) { "a bolus may only go to the pump signed" }
                    if (!pumpIsThere) tell(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED) else pump.answer(message)?.let(::tell)
                }
            }
        }
    }

    // --- Shortcuts for tests that begin in the middle ---------------------------------------------------------------------------

    /** The form is open and the pump has answered. */
    fun form(units: String = "", carbs: String = "", glucose: String = "", unit: GlucoseUnit = GlucoseUnit.MMOL): BolusPlan {
        bridge.open()
        wait(1)
        if (units.isNotEmpty()) bridge.setUnits(units)
        if (carbs.isNotEmpty()) bridge.setCarbs(carbs)
        if (glucose.isNotEmpty()) bridge.setGlucose(glucose, unit)
        return plan(unit)!!
    }

    fun plan(unit: GlucoseUnit = GlucoseUnit.MMOL): BolusPlan? = bridge.plan(unit, BolusGate(connected = isThere && pumpIsThere, deliveryActions = true))

    fun question(units: String = "", carbs: String = "45", glucose: String = "") {
        bridge.session.deliver(form(units, carbs, glucose))
        moment()
    }

    fun request(units: String = "", carbs: String = "45", glucose: String = "") {
        question(units, carbs, glucose)
        bridge.session.flow.confirm()
        moment()
    }

    fun running(units: String = "", carbs: String = "45") {
        request(units, carbs)
        approve()
        wait(3)
    }

    val stage: BolusStage get() = bridge.session.flow.stage
}
