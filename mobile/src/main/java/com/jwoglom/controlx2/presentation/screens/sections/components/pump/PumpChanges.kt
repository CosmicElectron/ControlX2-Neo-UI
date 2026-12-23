package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ANSWER_TIMEOUT_MS
import com.jwoglom.controlx2.presentation.pump.PumpAnswer
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.screens.sections.apiVersion
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LoadStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.controlx2.shared.pump.tempRateNow

// What a Tandem Mobi takes from the phone: insulin off and on, a temp rate, exercise and sleep.

/** Which question is open. */
internal sealed interface PumpQuestion {
    data object StopInsulin : PumpQuestion
    data object StartInsulin : PumpQuestion
    data class StopTempRate(val temp: TempRateNow?) : PumpQuestion
    data class Mode(val mode: PumpMode, val on: Boolean) : PumpQuestion
}

internal enum class PumpMode(val label: String, val user: UserMode, val icon: ImageVector, val tone: CxTone) {
    EXERCISE("Exercise", UserMode.EXERCISE, Icons.AutoMirrored.Rounded.DirectionsRun, CxTone.EXERCISE),
    SLEEP("Sleep", UserMode.SLEEP, Icons.Rounded.Bedtime, CxTone.SLEEP);

    fun command(on: Boolean): SetModesRequest.ModeCommand = when (this) {
        EXERCISE -> if (on) SetModesRequest.ModeCommand.EXERCISE_MODE_ON else SetModesRequest.ModeCommand.EXERCISE_MODE_OFF
        SLEEP -> if (on) SetModesRequest.ModeCommand.SLEEP_MODE_ON else SetModesRequest.ModeCommand.SLEEP_MODE_OFF
    }
}

/** A mode can be turned on only from none, and only the one that runs can be turned off. */
internal fun modeText(mode: PumpMode, now: UserMode?, controlIq: Boolean?): ActionText {
    fun no(why: String) = ActionText(mode.label, why, possible = false)
    return when {
        now == mode.user -> ActionText(mode.label, "Tap to turn it off", possible = true, on = true)
        now == null || now == UserMode.UNKNOWN -> no("The pump has not said yet if this is on")
        now != UserMode.NONE -> no("${PumpMode.values().first { it.user == now }.label} is on. Turn that off first")
        controlIq == false -> no("Needs Control-IQ, which is off")
        else -> ActionText(mode.label, "Off", possible = true)
    }
}

/**
 * Asks the pump five more times, a second apart, once the answer to a change is in. The change can take a moment to show
 * up, and [change] itself reads only once.
 */
internal fun followUp(scope: CoroutineScope, change: PumpChange, read: List<Message>, send: (SendType, List<Message>) -> Unit) {
    if (!change.busy) return // nothing went out
    scope.launch {
        snapshotFlow { change.busy }.first { !it }
        repeat(5) {
            delay(1000)
            send(SendType.BUST_CACHE, read)
        }
    }
}

/** The rows. What cannot be done right now stays readable and says why, but does nothing when tapped. */
@Composable
internal fun PumpChangeRows(
    insulin: Insulin,
    connected: Boolean,
    ask: (PumpQuestion) -> Unit,
    openTempRate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ds = LocalDataStore.current
    val tempActive by ds.tempRateActive.observeAsState()
    val tempDetails by ds.tempRateDetails.observeAsState()
    val tempStarted by ds.tempRateStarted.observeAsState()
    val mode by ds.controlIQMode.observeAsState()
    val controlIq by ds.controlIQEnabled.observeAsState()
    intervalOf(20)
    val temp = tempRateNow(tempActive, tempDetails, Instant.now(), started = tempStarted)

    Column(modifier.fillMaxWidth()) {
        CxSectionTitle(if (connected) "Change from here" else "Change from here, once the pump is back", place = CxTitlePlace.FIRST)
        CxRowCard {
            // A stopped pump is started with the button in the card at the top.
            if (insulin != Insulin.STOPPED) {
                ActionRow(stopInsulinText(insulin), Icons.Rounded.PauseCircle, CxTone.DANGER, connected) { ask(PumpQuestion.StopInsulin) }
                CxDivider(inset = CxRowTextInset)
            }
            ActionRow(tempRateText(tempActive, temp), Icons.Rounded.Timelapse, CxTone.ACCENT, connected) {
                if (tempActive == true) ask(PumpQuestion.StopTempRate(temp)) else openTempRate()
            }
            PumpMode.values().forEach { m ->
                CxDivider(inset = CxRowTextInset)
                val text = modeText(m, mode, controlIq)
                ActionRow(text, m.icon, m.tone, connected) { ask(PumpQuestion.Mode(m, on = !text.on)) }
            }
        }
    }
}

@Composable
private fun ActionRow(text: ActionText, icon: ImageVector, tone: CxTone, connected: Boolean, onClick: () -> Unit) {
    val possible = text.possible && connected
    CxRow(
        title = text.title,
        subtitle = text.subtitle,
        icon = icon,
        tone = if (possible) tone else CxTone.NEUTRAL,
        onClick = if (possible) onClick else null,
        trailing = if (text.on) ({ CxPill("On", tone = if (connected) tone else CxTone.NEUTRAL) }) else null,
    )
}

/** Asks, sends and waits for the pump's word, for whichever question is open. */
@Composable
internal fun PumpQuestionDialog(
    question: PumpQuestion,
    change: PumpChange,
    follow: CoroutineScope,
    send: (SendType, List<Message>) -> Unit,
    openCartridge: () -> Unit,
    onClose: () -> Unit,
) {
    fun go(request: Message, read: List<Message>) {
        change.send(request, thenRead = read)
        followUp(follow, change, read, send)
    }
    val deliveryReads = listOf(HomeScreenMirrorRequest(), CurrentBasalStatusRequest())
    // What a question names must still be so when it is sent: the temp rate that runs, the mode that is on.
    val ds = LocalDataStore.current
    val tempActive by ds.tempRateActive.observeAsState()
    val tempDetails by ds.tempRateDetails.observeAsState()
    val liveTemp = tempRateNow(tempActive, tempDetails, Instant.now())?.copy(left = null)
    val tempOvertaken = rememberOvertaken(liveTemp, change, key = question)
    // Whatever else it names, a question the phone was put away over is read again before it is sent.
    val away = rememberOvertaken(Unit, change, key = question)

    when (question) {
        PumpQuestion.StopInsulin -> CxChangeDialog(
            change,
            title = "Stop insulin?",
            text = "The pump stops basal, any running bolus and Control-IQ. It does not start again by itself: you have to start it.",
            icon = Icons.Rounded.PauseCircle,
            tone = CxTone.DANGER,
            confirmText = "Stop insulin",
            confirmStyle = CxButtonStyle.DANGER,
            doneText = "Insulin stopped",
            confirmEnabled = !away,
            onConfirm = { go(SuspendPumpingRequest(), deliveryReads) },
            onClose = onClose,
            content = overtakenContent(away, "Insulin delivery"),
        )

        PumpQuestion.StartInsulin -> StartInsulinDialog(
            change, send, openCartridge,
            onConfirm = { go(ResumePumpingRequest(), deliveryReads) },
            onClose = onClose,
        )

        is PumpQuestion.StopTempRate -> CxChangeDialog(
            change,
            title = "Stop the temp rate?",
            text = (question.temp?.let { "It is set to ${it.percent} % until ${clockWords(it.end)}. " } ?: "") + "Basal goes back to your profile's rate.",
            icon = Icons.Rounded.Timelapse,
            confirmText = "Stop temp rate",
            doneText = "Temp rate stopped",
            confirmEnabled = !tempOvertaken,
            onConfirm = { go(StopTempRateRequest(), listOf(TempRateRequest()) + deliveryReads) },
            onClose = onClose,
            content = overtakenContent(tempOvertaken, "The temp rate"),
        )

        is PumpQuestion.Mode -> {
            val now by LocalDataStore.current.controlIQMode.observeAsState()
            val m = question.mode
            val request = remember(question) { SetModesRequest(m.command(question.on)) }
            val stillSo = change.busy || now == if (question.on) UserMode.NONE else m.user
            CxChangeDialog(
                change,
                title = if (question.on) "Turn on ${m.label.lowercase()}?" else "Turn off ${m.label.lowercase()}?",
                text = when {
                    !question.on -> "Control-IQ goes back to its usual target."
                    m == PumpMode.EXERCISE -> "Control-IQ aims for a higher glucose until you turn it off."
                    else -> "Control-IQ aims for a narrower range and gives no correction boluses by itself until sleep ends."
                },
                icon = m.icon,
                tone = m.tone,
                confirmText = if (question.on) "Turn on" else "Turn off",
                // The pump may have changed it by itself while this was open.
                confirmEnabled = stillSo && !away,
                doneText = "${m.label} is ${if (question.on) "on" else "off"}",
                onConfirm = { go(request, listOf(ControlIQInfoRequestBuilder.create(apiVersion()), HomeScreenMirrorRequest())) },
                onClose = onClose,
                content = overtakenContent(!stillSo || away, "The mode"),
            )
        }
    }
}

private sealed interface LoadAnswer {
    data object Asking : LoadAnswer
    data object None : LoadAnswer
    data class Got(val load: LoadStatusResponse) : LoadAnswer
}

/** Insulin is started only after the pump has just said that no cartridge change is open. */
@Composable
private fun StartInsulinDialog(
    change: PumpChange,
    send: (SendType, List<Message>) -> Unit,
    openCartridge: () -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    val ds = LocalDataStore.current
    val liveLoad by ds.loadStatusResponse.observeAsState()
    var attempt by remember { mutableStateOf(0) }
    var answer by remember { mutableStateOf<LoadAnswer>(LoadAnswer.Asking) }
    LaunchedEffect(attempt) {
        answer = LoadAnswer.Asking
        val request = LoadStatusRequest()
        val got = if (ds.pumpConnected.value != true) null
        else PumpAnswers.ask(request, ANSWER_TIMEOUT_MS) { send(SendType.BUST_CACHE, listOf(request)) } as? PumpAnswer.Ok
        answer = (got?.message as? LoadStatusResponse)?.let { LoadAnswer.Got(it) } ?: LoadAnswer.None
    }

    // The pump's word is only good on the visit it was asked for on. It can come in while the page is away, so the visit
    // counts from the asking and not from the answer. And only while nothing newer says otherwise.
    val away = rememberOvertaken(Unit, change, key = attempt)
    val wide = Modifier.fillMaxWidth()
    when (val a = answer) {
        LoadAnswer.Asking -> CxDialog(onClose, title = "Start insulin?", icon = Icons.Rounded.PlayArrow, content = {
            CxLoading("Asking the pump if it is ready")
        }) {
            CxButton("Cancel", onClose, wide, style = CxButtonStyle.TEXT)
        }

        LoadAnswer.None -> CxDialog(onClose, title = "Start insulin?", icon = Icons.Rounded.PlayArrow, content = {
            CxBanner("No answer from the pump", text = "It did not say if it is ready, so insulin was not started.", tone = CxTone.WARNING)
        }) {
            CxButton("Ask again", { attempt++ }, wide)
            CxButton("Close", onClose, wide, style = CxButtonStyle.TEXT)
        }

        is LoadAnswer.Got -> {
            val check = startCheck(a.load)
            val overtaken = away || (!change.busy && liveLoad?.let { !startCheck(it).mayStart } == true)
            if (check.mayStart) CxChangeDialog(
                change,
                title = "Start insulin?",
                text = check.words,
                icon = Icons.Rounded.PlayArrow,
                confirmText = "Start insulin",
                doneText = "Insulin started",
                confirmEnabled = !overtaken,
                onConfirm = onConfirm,
                onClose = onClose,
                content = overtakenContent(overtaken, "The state of the cartridge"),
            ) else CxDialog(onClose, title = "Insulin cannot start yet", icon = Icons.Rounded.PlayArrow, tone = CxTone.WARNING, text = check.words) {
                if (check.cartridge) CxButton("Go to Cartridge", { onClose(); openCartridge() }, wide)
                CxButton("Close", onClose, wide, style = if (check.cartridge) CxButtonStyle.TEXT else CxButtonStyle.TONAL)
            }
        }
    }
}
