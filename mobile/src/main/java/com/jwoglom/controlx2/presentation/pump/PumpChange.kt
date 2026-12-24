package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.pump.PhoneChanges
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the pump gets to answer one request. */
internal const val ANSWER_TIMEOUT_MS = 10_000L

/** Why a change cannot be sent at all right now. */
enum class ChangeBlocker(val words: String) {
    NOT_CONNECTED("The pump is out of reach, so nothing can be changed."),
    NOT_ON_THIS_PUMP("A t:slim X2 does not take this from a phone. Do it on the pump itself."),
    MODEL_NOT_KNOWN("The app does not know yet which pump this is, so nothing can be changed."),
    NOT_IN_THIS_SOFTWARE("The software on this pump does not take this from a phone. Do it on the pump itself."),
    DELIVERY_ACTIONS_OFF("Insulin delivery actions are off in this app. You can turn them on in Settings."),
}

/** Settings that decide how much insulin is given, although pumpX2 does not mark them as such. */
private val dosingSettings = setOf(
    SetIDPSegmentRequest::class.java,
    SetIDPSettingsRequest::class.java,
    ChangeControlIQSettingsRequest::class.java,
    SetMaxBolusLimitRequest::class.java,
    SetMaxBasalLimitRequest::class.java,
    SetSleepScheduleRequest::class.java,
)

internal fun Message.changesInsulin(): Boolean = props().modifiesInsulinDelivery || javaClass in dosingSettings

/**
 * The checks that hold for every change on every page. pumpX2 does not check the pump's model before it sends, and it
 * throws when delivery actions are off, so both are settled here, before anything is sent.
 *
 * What a pump takes from a phone is decided by [PhoneChanges]: a t:slim X2 takes a bolus and nothing else, a Mobi takes
 * everything, and a pump of unknown model nothing but a bolus. A page offers a change only where this says null,
 * so the pages never show what the pump would refuse.
 */
internal fun changeBlocker(
    requests: List<Message>,
    connected: Boolean,
    model: KnownDeviceModel?,
    deliveryActions: Boolean,
    api: ApiVersion? = null,
): ChangeBlocker? = when {
    requests.any { PhoneChanges.refusal(it, model) == PhoneChanges.Why.NOT_ON_THIS_PUMP } -> ChangeBlocker.NOT_ON_THIS_PUMP
    requests.any { PhoneChanges.refusal(it, model) == PhoneChanges.Why.MODEL_NOT_KNOWN } -> ChangeBlocker.MODEL_NOT_KNOWN
    api != null && requests.any { it.props().minApi.get().greaterThan(api) } -> ChangeBlocker.NOT_IN_THIS_SOFTWARE
    !deliveryActions && requests.any { it.changesInsulin() } -> ChangeBlocker.DELIVERY_ACTIONS_OFF
    !connected -> ChangeBlocker.NOT_CONNECTED
    else -> null
}

sealed interface ChangeState {
    data object Idle : ChangeState

    /** Nothing was sent. */
    data class Blocked(val blocker: ChangeBlocker) : ChangeState

    /** Sent, and waiting for the pump's word. */
    data object Sending : ChangeState
    data object Done : ChangeState
    data class Refused(val words: String) : ChangeState

    /** No answer. The pump may have done it or not. */
    data object Silence : ChangeState
}

/**
 * One change on the pump, from the tap to the pump's word on it. Get one with [rememberPumpChange], and show it with
 * CxChangeDialog.
 */
@Stable
class PumpChange internal constructor(
    private val scope: CoroutineScope,
    private val sendPumpCommands: (SendType, List<Message>) -> Unit,
    private val blocker: (List<Message>) -> ChangeBlocker?,
    private val timeoutMs: Long = ANSWER_TIMEOUT_MS,
) {
    var state by mutableStateOf<ChangeState>(ChangeState.Idle)
        private set

    val busy: Boolean get() = state == ChangeState.Sending

    /**
     * How many times the page was stopped (phone locked, another app in front) since it opened. A question that was
     * open at such a stop is out of date when the page comes back: see [rememberOvertaken].
     */
    var stops by mutableIntStateOf(0)
        private set

    internal fun pageStopped() {
        stops++
    }

    /**
     * Sends [requests] in order, each one only after the pump has said yes to the one before.
     *
     * @param thenRead asked for afterwards, whatever came of it, so the page shows what the pump really has now
     * @param onDone runs once the pump has said yes to all of them
     */
    fun send(
        requests: List<Message>,
        thenRead: List<Message> = emptyList(),
        type: SendType = SendType.BUST_CACHE,
        onDone: () -> Unit = {},
    ) {
        if (busy || requests.isEmpty()) return
        blocker(requests)?.let {
            state = ChangeState.Blocked(it)
            return
        }
        state = ChangeState.Sending
        scope.launch {
            var outcome: ChangeState = ChangeState.Done
            for (request in requests) {
                when (val answer = PumpAnswers.ask(request, timeoutMs) { sendPumpCommands(type, listOf(request)) }) {
                    is PumpAnswer.Ok -> continue
                    is PumpAnswer.Refused -> outcome = ChangeState.Refused(answer.words)
                    PumpAnswer.Silence -> outcome = ChangeState.Silence
                }
                break
            }
            state = outcome
            if (outcome == ChangeState.Done) onDone()
            if (thenRead.isNotEmpty()) {
                delay(300) // the pump needs a moment before it reports the new value
                sendPumpCommands(SendType.BUST_CACHE, thenRead)
            }
        }
    }

    fun send(request: Message, thenRead: List<Message> = emptyList(), type: SendType = SendType.BUST_CACHE, onDone: () -> Unit = {}) =
        send(listOf(request), thenRead, type, onDone)

    /** Back to the start, for the next time the dialog opens. Does nothing while a request is on its way. */
    fun reset() {
        if (busy) return
        state = ChangeState.Idle
    }
}

@Composable
fun rememberPumpChange(sendPumpCommands: (SendType, List<Message>) -> Unit): PumpChange {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val send by rememberUpdatedState(sendPumpCommands)
    val change = remember(ds) {
        PumpChange(
            scope = scope,
            sendPumpCommands = { type, messages -> send(type, messages) },
            blocker = { requests ->
                changeBlocker(
                    requests,
                    connected = ds.pumpConnected.value == true,
                    model = ds.setupDeviceName.value?.let(::determinePumpModel),
                    deliveryActions = Prefs(context).insulinDeliveryActions(),
                    api = toldApiVersion(),
                )
            },
        )
    }
    LifecycleStateObserver(lifecycleOwner = LocalLifecycleOwner.current, onStop = { change.pageStopped() }, onStart = {})
    return change
}
