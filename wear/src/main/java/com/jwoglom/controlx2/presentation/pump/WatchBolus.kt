package com.jwoglom.controlx2.presentation.pump

import android.content.Context
import android.media.AudioAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.messaging.WearHybridMessageBus
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPlan
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.PhoneApproval
import com.jwoglom.controlx2.shared.bolus.toRequests
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.messaging.MessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BolusCalcDataSnapshotRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBGRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Duration
import java.time.Instant

/** What the wrist feels, so that nobody has to keep looking. */
enum class Buzz {
    /** The phone has approved it. */
    APPROVED,

    /** It did not end as planned: look at the watch. */
    TROUBLE,
}

/** How long the phone has to take the request before the watch gives up on it. */
internal const val PHONE_TAKES_SECONDS = 15

/** How long a request may wait for its approval on the phone, and how much longer when it goes ahead by itself (BolusManager). */
private const val APPROVAL_SECONDS = 60
private const val APPROVAL_AFTER_AUTO_SECONDS = 30

/** The yes needs a moment from the phone to the watch. */
private const val APPROVAL_GRACE_SECONDS = 4

/** Anything the phone says counts as an answer. */
private const val SILENCE_MS = 10_000L

/** A bolus that went as planned is old news after this. */
private val READ_BY_ITSELF: Duration = Duration.ofMinutes(2)

/**
 * The watch's side of a bolus: the shared [BolusSession], and the way over the phone to the pump.
 *
 * A bolus of the watch goes to the phone, which asks its user, signs it and sends it back. The watch compares it with
 * what was asked for here and only then returns it, and only that makes the phone send it to the pump. So up to that
 * moment it is certain that no insulin is given, whatever the phone or the pump say or do not say.
 *
 * Everything here happens on one thread, the main one.
 */
@Stable
class WatchBolusBridge(
    private val scope: CoroutineScope,
    private val isConnected: () -> Boolean,
    val now: () -> Instant = Instant::now,
    private val buzz: (Buzz) -> Unit = {},
    /** The phone has not said anything for a while although it was asked. */
    private val onSilence: () -> Unit = {},
    private val send: (path: String, data: ByteArray) -> Unit,
) {
    /** The amount from which on the phone asks its user. It comes with every request, so before the first one it is not known. */
    private var threshold by mutableStateOf<Double?>(null)
    private var autoApproveSeconds by mutableStateOf(0)

    /** When the phone took the request that waits. Its own clock for the approval runs from about then. */
    private var takenAt by mutableStateOf<Instant?>(null)

    /** Exactly what was asked for. */
    private var asked: InitiateBolusRequest? = null
    private var waiting: Job? = null
    private var stoppedHere = false

    /** The unit the glucose in the form was chosen in. */
    private var glucoseUnit: GlucoseUnit? = null

    /** Runs from the first message that has no answer yet. */
    private var silence: Job? = null
    private var linkIsUp = false

    /** When the last bolus ended. */
    var finishedAt by mutableStateOf<Instant?>(null)
        private set

    private val port = object : BolusPort {
        override fun isConnected() = this@WatchBolusBridge.isConnected()
        override fun askPermission() = toPump(SendType.BUST_CACHE, BolusPermissionRequest())
        override fun releasePermission(bolusId: Int) = toPump(SendType.BUST_CACHE, BolusPermissionReleaseRequest(bolusId))
        override fun request(order: BolusOrder, bolusId: Int) {
            val bolus = order.toRequests(bolusId).bolus
            Timber.i("watch bolus request: %s", bolus)
            asked = bolus
            stoppedHere = false
            takenAt = null
            out(MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR, PumpMessageSerializer.toBytes(bolus))
            waitForPhone()
        }
        override fun sendEntries(order: BolusOrder, bolusId: Int) {
            val entries = order.toRequests(bolusId).entries
            if (entries.isNotEmpty()) toPump(SendType.STANDARD, *entries.toTypedArray())
        }
        override fun cancel(bolusId: Int) = toPump(SendType.BUST_CACHE, CancelBolusRequest(bolusId))
        override fun forgetRequest(bolusId: Int) = out(MessagePaths.TO_SERVER_BOLUS_CANCEL, "$bolusId".toByteArray())
        override fun askCurrent() = toPump(SendType.BUST_CACHE, CurrentBolusStatusRequest())

        // The watch does not know the pump's version, and the library then takes it for an old one. But only a pump from this
        // version on takes a bolus from an app, and the phone asks it the same way.
        override fun askLast() = toPump(SendType.STANDARD, LastBolusStatusRequestBuilder.create(KnownApiVersion.API_V2_5.get()))

        // Also a bolus too small for a question goes over the phone first, and until it comes back nothing is given.
        override fun needsApproval(units: Double) = true

        // Longer than waitForPhone waits, which knows better when the time is up.
        override val approvalSeconds: Int get() = validSeconds() + 2 * APPROVAL_GRACE_SECONDS + PHONE_TAKES_SECONDS
        override fun isRequestWaiting(): Boolean? = null
    }

    /** A bolus is under way and can be stopped over this link. Where the watch holds the link, the app must not be restarted now. */
    val needsLink: Boolean get() = isConnected() && flow.stage.isUnderWay

    /** The pump has something to say about a bolus, from the question whether it permits one on. */
    val mayBeAnswered: Boolean get() = flow.stage.let { it is BolusStage.Confirming || it.isUnderWay }

    val session: BolusSession = BolusSession(scope, port, now) { first ->
        // Insulin on board decides the dose, so these never come from a cache. The reading comes along for its age.
        toPump(if (first) SendType.BUST_CACHE else SendType.STANDARD, BolusCalcDataSnapshotRequest(), LastBGRequest(), TimeSinceResetRequest(), CurrentEGVGuiDataRequest())
    }
    private val flow get() = session.flow

    init {
        flow.onStage = ::onStage
    }

    private fun toPump(type: SendType, vararg messages: Message) =
        out("${MessagePaths.PREFIX_TO_PUMP}${type.slug}", PumpMessageSerializer.toBulkBytes(messages.toList()))

    private fun out(path: String, data: ByteArray) {
        send(path, data)
        if (silence?.isActive == true) return
        silence = scope.launch {
            delay(SILENCE_MS)
            linkIsUp = false
            onSilence()
        }
    }

    // --- The form -----------------------------------------------------------------------------------------------------------------

    /** The bolus page opens: on a bolus that is under way or whose result has not been read, and otherwise empty. */
    fun open() {
        dropOldNews()
        glucoseUnit = null
        session.open()
    }

    /** A bolus that went as planned does not have to be looked at for ever. */
    fun dropOldNews() {
        val outcome = (flow.stage as? BolusStage.Finished)?.outcome
        if (outcome is BolusOutcome.Delivered && (finishedAt == null || Duration.between(finishedAt, now()) > READ_BY_ITSELF)) flow.done()
    }

    fun setUnits(text: String) = session.type { it.copy(units = text) }
    fun setCarbs(text: String) = session.type { it.copy(carbs = text) }
    fun setGlucose(text: String, unit: GlucoseUnit) {
        glucoseUnit = unit
        session.type { it.copy(glucose = text) }
    }

    /** The same number means something else in another unit, so when the unit changes a chosen glucose is dropped. */
    fun useUnit(unit: GlucoseUnit) {
        if (session.input.glucose.isNotBlank() && glucoseUnit != unit) session.type { it.copy(glucose = "") }
    }

    fun plan(unit: GlucoseUnit, gate: BolusGate): BolusPlan? =
        if (session.input.glucose.isNotBlank() && glucoseUnit != unit) null else session.plan(unit, gate)

    // --- The phone ----------------------------------------------------------------------------------------------------------------

    private fun validSeconds() = if (autoApproveSeconds > 0) autoApproveSeconds + APPROVAL_AFTER_AUTO_SECONDS else APPROVAL_SECONDS

    private fun sinceTaken(): Int = takenAt?.let { Duration.between(it, now()).seconds.toInt() } ?: 0

    /** How far the question on the phone is, while there is one. */
    fun phoneApproval(): PhoneApproval? {
        val s = flow.stage as? BolusStage.Sending ?: return null
        if (!s.isWaitingForApproval) return null
        val limit = threshold ?: 0.0
        return PhoneApproval(
            heard = takenAt != null,
            asksUser = limit == 0.0 || s.order.units >= limit,
            secondsLeft = (validSeconds() - sinceTaken()).coerceAtLeast(0),
            goesAheadIn = if (autoApproveSeconds > 0) (autoApproveSeconds - sinceTaken()).coerceAtLeast(0) else null,
        )
    }

    /** 1 at the start of the wait, 0 when it ends one way or the other. */
    fun approvalLeft(): Float {
        val p = phoneApproval() ?: return 0f
        return if (p.goesAheadIn != null) p.goesAheadIn!!.toFloat() / autoApproveSeconds else p.secondsLeft.toFloat() / validSeconds()
    }

    private fun waitForPhone() {
        waiting?.cancel()
        waiting = scope.launch {
            delay(PHONE_TAKES_SECONDS * 1000L)
            if (takenAt == null) return@launch flow.rejected(NotGivenReason.PHONE_SILENT)
            while (!isTooLate()) delay(500)
            flow.rejected(NotGivenReason.NOT_APPROVED_IN_TIME)
        }
    }

    private fun isTooLate() = takenAt != null && sinceTaken() > validSeconds() + APPROVAL_GRACE_SECONDS

    /** The phone's yes, signed. The watch cannot check the signature, only the phone can. It checks what is in it. */
    private fun onSigned(data: ByteArray) {
        val s = flow.stage as? BolusStage.Sending
        val mine = asked
        if (s == null || !s.isWaitingForApproval || mine == null) {
            Timber.w("an approved bolus came back, and none is waiting for it. Nothing is passed on.")
            return
        }
        val back = try {
            InitiateConfirmedBolusSerializer.fromBytes("IGNORED_BY_WEAR", data)?.right as? InitiateBolusRequest
        } catch (e: Exception) {
            Timber.e(e, "the approved bolus cannot be read")
            null
        }
        if (back != null && back.bolusID != s.bolusId) {
            Timber.w("bolus %d was approved, but %d is waiting. Nothing is passed on.", back.bolusID, s.bolusId)
            return
        }
        val isTheSame = back != null && mine.bolusID == s.bolusId && back.totalVolume == Math.round(s.order.units * 1000) && back.cargo.contentEquals(mine.cargo)
        when {
            !isTheSame -> {
                Timber.e("the phone sent back %s, asked for was %s. Nothing is passed on.", back, mine)
                flow.rejected(NotGivenReason.DIFFERENT)
            }
            isTooLate() -> flow.rejected(NotGivenReason.NOT_APPROVED_IN_TIME)
            else -> {
                Timber.i("passing on the approved bolus %s", back)
                flow.approved()
                buzz(Buzz.APPROVED)
                out(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS, data)
            }
        }
    }

    /** The phone's no carries no bolus number. One that comes before the phone has taken this request is about another. */
    private fun onRejected() {
        if (takenAt != null) flow.rejected(NotGivenReason.NOT_APPROVED)
    }

    private fun onNotSent(reason: NotGivenReason) {
        val waits = (flow.stage as? BolusStage.Sending)?.isWaitingForApproval == true
        if (!waits || takenAt != null) flow.turnedDownLate(reason)
    }

    fun stop() {
        stoppedHere = true
        flow.stop()
    }

    // --- What comes in --------------------------------------------------------------------------------------------------------------

    /** Every message of the phone, in the order it came. */
    fun onMessage(path: String, data: ByteArray) {
        if (path == MessagePaths.FROM_PUMP_RECEIVE_MESSAGE) PumpMessageSerializer.fromBytes(data)?.let(::onPumpMessage) else onOther(path, data)
    }

    /** A fresh answer of the pump. Not one from the phone's cache. */
    fun onPumpMessage(message: Message) {
        silence?.cancel()
        session.onPumpMessage(message)
    }

    fun onOther(path: String, data: ByteArray) {
        silence?.cancel()
        when (path) {
            MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD -> {
                threshold = String(data).toDoubleOrNull()
                if (takenAt == null && (flow.stage as? BolusStage.Sending)?.isWaitingForApproval == true) takenAt = now()
            }
            MessagePaths.TO_CLIENT_WEAR_AUTO_APPROVE_TIMEOUT -> autoApproveSeconds = String(data).toIntOrNull()?.coerceAtLeast(0) ?: 0
            MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS -> onSigned(data)
            MessagePaths.TO_CLIENT_BOLUS_REJECTED -> onRejected()
            MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED -> onNotSent(NotGivenReason.SWITCHED_OFF)
            MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE, MessagePaths.TO_CLIENT_BOLUS_BLOCKED_SIGNATURE -> onNotSent(NotGivenReason.BLOCKED)
            MessagePaths.TO_CLIENT_GLUCOSE_UNIT -> GlucoseUnit.fromName(String(data))?.let(::useUnit)
            MessagePaths.FROM_PUMP_PUMP_CONNECTED -> {
                // After a start or a reconnect: is a bolus running, and what came of the one the pump had said nothing about?
                // The answers go to the flow, which picks it up.
                if (!linkIsUp && flow.wantsToKnow) {
                    port.askCurrent()
                    port.askLast()
                }
                linkIsUp = true
            }
            MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED -> linkIsUp = false
            MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR -> readError(data)?.let {
                if (it.isAnswerTo(PERMISSION_OP_CODE)) flow.onPermissionError()
                if (it.isAnswerTo(INITIATE_OP_CODE)) flow.onInitiateError()
            }
        }
    }

    /** True when the error is about the bolus on the screen, which then says it. */
    fun shows(error: ErrorPresentation): Boolean = when {
        error.isAnswerTo(PERMISSION_OP_CODE) -> flow.stage is BolusStage.Confirming
        error.isAnswerTo(INITIATE_OP_CODE) -> flow.stage.isUnderWay || flow.stage is BolusStage.Finished
        else -> false
    }

    private fun readError(data: ByteArray): ErrorPresentation? = try { ErrorPresentation.fromJson(String(data)) } catch (_: Exception) { null }
    private fun ErrorPresentation.isAnswerTo(opCode: Byte) = name == TandemError.ERROR_RESPONSE.name && requestCodeId?.toByte() == opCode

    private fun onStage(stage: BolusStage) {
        val waits = stage is BolusStage.Sending && stage.isWaitingForApproval
        if (!waits) waiting?.cancel()
        finishedAt = if (stage is BolusStage.Finished) now() else null
        val isOwn = asked != null && when (stage) {
            is BolusStage.Finished -> stage.bolusId == asked?.bolusID
            is BolusStage.Running -> stage.bolusId == asked?.bolusID
            else -> false
        }
        if (!isOwn) return
        val trouble = when (stage) {
            is BolusStage.Running -> stage.stopRefused
            is BolusStage.Finished -> when (val outcome = stage.outcome) {
                is BolusOutcome.Delivered -> false
                is BolusOutcome.StoppedEarly -> !stoppedHere
                is BolusOutcome.NotGiven -> outcome.reason != NotGivenReason.CANCELLED
                is BolusOutcome.Unknown -> true
            }
            else -> false
        }
        if (trouble) buzz(Buzz.TROUBLE)
    }

    private companion object {
        val PERMISSION_OP_CODE: Byte = BolusPermissionRequest().opCode()
        val INITIATE_OP_CODE: Byte = InitiateBolusRequest().opCode()
    }
}

/**
 * The watch's one bolus. It lives as long as the app's process and listens on its own, so neither leaving the bolus page
 * nor closing the app loses it: the approval still gets through, and it can still be stopped.
 */
object WatchBolus {
    var bridge: WatchBolusBridge = create()
        internal set // for tests, which put a pretend phone behind it

    val session: BolusSession get() = bridge.session

    private var context: Context? = null
    private var bus: MessageBus? = null
    private var role: DeviceRole? = null

    private fun create() = WatchBolusBridge(
        MainScope(),
        isConnected = {
            val holdsLink = role == DeviceRole.PUMP_HOST
            val enabled = !holdsLink || context?.let { WearPrefs(it).serviceEnabled() } != false
            pumpLink(dataStore.pumpConnected.value, dataStore.phoneAnswers.value, holdsLink, enabled) == PumpLink.CONNECTED
        },
        buzz = ::vibrate,
        onSilence = { if (dataStore.phoneAnswers.value != false) dataStore.phoneAnswers.value = false },
        send = { path, data -> bus?.sendMessage(path, data, MessageBusSender.MOBILE_UI) ?: Timber.w("bolus message %s before the start", path) },
    )

    /** From the activity, whenever it is created. Only the first time does something. */
    fun start(context: Context) {
        val app = context.applicationContext
        val now = StatePrefs(app).deviceRole()
        if (bus != null && role == now) return
        bus?.close()
        this.context = app
        role = now
        val inbox = Channel<Pair<String, ByteArray>>(Channel.UNLIMITED)
        bus = WearHybridMessageBus(app, now, MessageBusSender.MOBILE_UI).also {
            it.addMessageListener(object : MessageListener {
                override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) {
                    // The history comes in by the thousand and says nothing about the bolus of this moment.
                    if (path == MessagePaths.FROM_PUMP_RECEIVE_MESSAGE && String(data).contains("HISTORY_LOG")) return
                    inbox.trySend(path to data)
                }
            })
        }
        MainScope().launch {
            // One after the other: a pump's answer must not be overtaken because it takes longer to read.
            for ((path, data) in inbox) {
                keepLink(path)
                if (path == MessagePaths.FROM_PUMP_RECEIVE_MESSAGE) {
                    withContext(Dispatchers.Default) {
                        try { PumpMessageSerializer.fromBytes(data) } catch (e: Exception) { Timber.w(e, "unreadable pump message"); null }
                    }?.let { bridge.onPumpMessage(it) }
                } else bridge.onOther(path, data)
            }
        }
    }

    /** The activity does the same while it is there. Without it a bolus still has to know whether the pump is in reach. */
    private fun keepLink(path: String) {
        if (dataStore.phoneAnswers.value != true) dataStore.phoneAnswers.value = true
        val connected = when (path) {
            MessagePaths.FROM_PUMP_PUMP_CONNECTED -> true
            MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED -> false
            else -> return
        }
        if (dataStore.pumpConnected.value != connected) dataStore.pumpConnected.value = connected
    }

    /** As after a new start of the process. */
    internal fun forgetAllForTests() {
        bus?.close()
        bus = null
        role = null
        bridge = create()
    }

    @Suppress("DEPRECATION") // its replacement needs a newer Wear OS
    private fun vibrate(what: Buzz) {
        val vibrator = context?.getSystemService(Vibrator::class.java) ?: return
        val effect = when (what) {
            Buzz.APPROVED -> VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE)
            Buzz.TROUBLE -> VibrationEffect.createWaveform(longArrayOf(0, 260, 140, 260, 140, 260), -1)
        }
        try {
            // As a notification, because that is also felt while the screen is off.
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        } catch (e: Exception) {
            Timber.w(e, "no vibration")
        }
    }
}
