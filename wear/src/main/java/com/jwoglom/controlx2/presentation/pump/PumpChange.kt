package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.pump.PhoneChanges
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the pump gets to answer one request. The way over the phone takes a little longer than on the phone itself. */
internal const val ANSWER_TIMEOUT_MS = 12_000L

/** Why a change cannot be sent at all right now. */
enum class ChangeBlocker(val words: String) {
    NOT_ON_THIS_PUMP("A t:slim X2 does not take this from a watch or phone. Do it on the pump itself."),
    MODEL_NOT_KNOWN("The watch does not know yet which pump this is, so nothing can be changed."),
    NOT_IN_THIS_SOFTWARE("The software on this pump does not take this from a watch or phone. Do it on the pump itself."),
    DELIVERY_ACTIONS_OFF("Insulin delivery actions are turned off on this watch."),
    NO_PHONE("The phone does not answer. Bring it closer and open ControlX2 on it."),
    NOT_CONNECTED("The pump is not connected right now."),
}

/**
 * The checks that hold for every change on every page. pumpX2 does not check the pump's model before it sends, so it is
 * settled here, before anything is sent. A pump that is not known yet counts as a t:slim X2, which takes the least.
 *
 * @param deliveryActions null when the phone holds the link: the switch is a setting of the phone, which the watch cannot
 * see. The phone then sends nothing and says nothing, and the change ends in [ChangeState.Silence].
 */
internal fun changeBlocker(
    requests: List<Message>,
    link: PumpLink,
    model: KnownDeviceModel?,
    deliveryActions: Boolean?,
    api: ApiVersion? = null,
): ChangeBlocker? = when {
    requests.any { PhoneChanges.refusal(it, model) == PhoneChanges.Why.NOT_ON_THIS_PUMP } -> ChangeBlocker.NOT_ON_THIS_PUMP
    requests.any { PhoneChanges.refusal(it, model) == PhoneChanges.Why.MODEL_NOT_KNOWN } -> ChangeBlocker.MODEL_NOT_KNOWN
    api != null && requests.any { it.props().minApi.get().greaterThan(api) } -> ChangeBlocker.NOT_IN_THIS_SOFTWARE
    deliveryActions == false && requests.any { it.props().modifiesInsulinDelivery } -> ChangeBlocker.DELIVERY_ACTIONS_OFF
    link == PumpLink.NO_PHONE -> ChangeBlocker.NO_PHONE
    link != PumpLink.CONNECTED -> ChangeBlocker.NOT_CONNECTED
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
 * WxChangeQuestion.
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
     * Sends [requests] in order, each one only after the pump has said yes to the one before.
     *
     * @param thenRead asked for afterwards, whatever came of it, so the page shows what the pump really has now
     * @param readTimes how often [thenRead] is asked, a second apart: the pump reports some changes only after a while
     * @param onDone runs once the pump has said yes to all of them
     */
    fun send(
        requests: List<Message>,
        thenRead: List<Message> = emptyList(),
        readTimes: Int = 1,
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
            if (thenRead.isNotEmpty()) repeat(readTimes) {
                delay(1000) // the pump needs a moment before it reports the new value
                sendPumpCommands(SendType.BUST_CACHE, thenRead)
            }
        }
    }

    fun send(
        request: Message,
        thenRead: List<Message> = emptyList(),
        readTimes: Int = 1,
        type: SendType = SendType.BUST_CACHE,
        onDone: () -> Unit = {},
    ) = send(listOf(request), thenRead, readTimes, type, onDone)

    /** Back to the start, for the next time the question opens. Does nothing while a request is on its way. */
    fun reset() {
        if (!busy) state = ChangeState.Idle
    }
}

/**
 * A scope that lives as long as the app is on screen, given by WearApp. On a watch each question is a page of its own,
 * and it is gone before the last answer is read back. Work that must outlive the page runs here.
 */
val LocalAppScope = compositionLocalOf<CoroutineScope?> { null }

@Composable
fun rememberPumpChange(sendPumpCommands: (SendType, List<Message>) -> Unit): PumpChange {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val ownScope = rememberCoroutineScope()
    val scope = LocalAppScope.current ?: ownScope
    val send by rememberUpdatedState(sendPumpCommands)
    val link by rememberUpdatedState(rememberPumpLink())
    return remember(ds, scope) {
        PumpChange(
            scope = scope,
            sendPumpCommands = { type, messages -> send(type, messages) },
            blocker = { requests ->
                val ownLink = StatePrefs(context).deviceRole() == DeviceRole.PUMP_HOST
                changeBlocker(
                    requests,
                    link = link,
                    model = ds.pumpModel.value,
                    deliveryActions = if (ownLink) WearPrefs(context).insulinDeliveryActions() else null,
                    // The one the phone has passed on is put back into the library when the app starts.
                    api = toldApiVersion(),
                )
            },
        )
    }
}
