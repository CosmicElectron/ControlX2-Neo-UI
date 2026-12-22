package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxChangeQuestion
import com.jwoglom.controlx2.presentation.design.WxQuestion
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.ChangeBlocker
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest.ModeCommand
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest

/** A question on the whole screen: its words and, when there is something to do, the one request it stands for. */
data class PumpQuestion(
    val title: String,
    val text: String? = null,
    val confirm: String = "",
    val done: String = "",
    val request: Message? = null,
    val stops: Boolean = false,
)

private val ModeUnknown = PumpQuestion("Not known yet", "The pump has not said which mode it is in. Try again in a moment.")

internal fun sleepQuestion(mode: UserMode?): PumpQuestion = when (mode) {
    UserMode.SLEEP -> PumpQuestion("Turn off sleep?", "Control-IQ goes back to its usual target.", "Turn off", "Sleep is off", SetModesRequest(ModeCommand.SLEEP_MODE_OFF))
    UserMode.NONE -> PumpQuestion("Turn on sleep?", "Control-IQ aims for its sleep target until you turn it off.", "Turn on", "Sleep is on", SetModesRequest(ModeCommand.SLEEP_MODE_ON))
    UserMode.EXERCISE -> PumpQuestion("Exercise is on", "Turn exercise off first. The pump keeps one mode at a time.")
    UserMode.UNKNOWN, null -> ModeUnknown
}

internal fun exerciseQuestion(mode: UserMode?): PumpQuestion = when (mode) {
    UserMode.EXERCISE -> PumpQuestion("Turn off exercise?", "Control-IQ goes back to its usual target.", "Turn off", "Exercise is off", SetModesRequest(ModeCommand.EXERCISE_MODE_OFF))
    UserMode.NONE -> PumpQuestion("Turn on exercise?", "Control-IQ aims higher until you turn it off.", "Turn on", "Exercise is on", SetModesRequest(ModeCommand.EXERCISE_MODE_ON))
    UserMode.SLEEP -> PumpQuestion("Sleep is on", "Turn sleep off first. The pump keeps one mode at a time.")
    UserMode.UNKNOWN, null -> ModeUnknown
}

internal fun insulinQuestion(status: BasalStatus?): PumpQuestion = when (status) {
    BasalStatus.PUMP_SUSPENDED -> PumpQuestion("Start insulin?", "The pump gives basal again.", "Start insulin", "Insulin started", ResumePumpingRequest())
    BasalStatus.UNKNOWN, null -> PumpQuestion("Not known yet", "The pump has not said whether insulin is running. Try again in a moment.")
    else -> PumpQuestion("Stop insulin?", "Basal stops, and a bolus that is running stops too.", "Stop insulin", "Insulin stopped", SuspendPumpingRequest(), stops = true)
}

@Composable
private fun PumpQuestionPage(
    question: PumpQuestion,
    iconOf: (PumpQuestion) -> ImageVector,
    tone: WxTone,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    /** What the question is about, for when it changes meanwhile. */
    about: String,
    thenRead: () -> List<Message>,
    readTimes: Int,
    onClose: () -> Unit,
) {
    // Reached by an old link on a pump that does not do this. The home page does not offer it there.
    if (!isMobi()) {
        WxQuestion("Not from here", onClose, text = ChangeBlocker.NOT_ON_THIS_PUMP.words, icon = Icons.Rounded.Block, tone = WxTone.WARNING, closeText = "Close")
        return
    }
    val change = rememberPumpChange(sendPumpCommands)
    // It stays what it was when it opened. If the pump is in another state meanwhile, it can no longer be sent: it must not
    // turn into its opposite under the finger either. Only a page that has nothing to send follows the pump.
    var asked by remember { mutableStateOf(question) }
    if (asked.request == null && asked.title != question.title) asked = question
    val request = asked.request
    val icon = iconOf(asked)
    if (request == null) {
        WxQuestion(asked.title, onClose, text = asked.text, icon = Icons.Rounded.HourglassEmpty.takeIf { asked === ModeUnknown } ?: icon, tone = WxTone.WARNING, closeText = "Close")
        return
    }
    WxChangeQuestion(
        change,
        title = asked.title, text = asked.text, confirmText = asked.confirm, doneText = asked.done,
        icon = icon, tone = if (asked.stops) WxTone.DANGER else tone,
        confirmStyle = if (asked.stops) WxButtonStyle.DANGER else WxButtonStyle.MAIN,
        onConfirm = { change.send(request, thenRead = thenRead(), readTimes = readTimes) },
        onClose = onClose,
        overtaken = about.takeIf { asked.title != question.title },
    )
}

private fun readMode() = listOf(
    ControlIQInfoRequestBuilder.create(PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()),
    HomeScreenMirrorRequest(),
)

@Composable
fun SleepQuestion(sendPumpCommands: (SendType, List<Message>) -> Unit, onClose: () -> Unit) {
    val mode by LocalDataStore.current.controlIQMode.observeAsState()
    PumpQuestionPage(sleepQuestion(mode), { Icons.Rounded.Bedtime }, WxTone.SLEEP, sendPumpCommands, "The mode", ::readMode, 2, onClose)
}

@Composable
fun ExerciseQuestion(sendPumpCommands: (SendType, List<Message>) -> Unit, onClose: () -> Unit) {
    val mode by LocalDataStore.current.controlIQMode.observeAsState()
    PumpQuestionPage(exerciseQuestion(mode), { Icons.AutoMirrored.Rounded.DirectionsRun }, WxTone.EXERCISE, sendPumpCommands, "The mode", ::readMode, 2, onClose)
}

@Composable
fun InsulinQuestion(sendPumpCommands: (SendType, List<Message>) -> Unit, onClose: () -> Unit) {
    val status by LocalDataStore.current.basalStatus.observeAsState()
    // The pump reports the new state only after a while, so it is asked five times, a second apart.
    PumpQuestionPage(insulinQuestion(status), { if (it.stops) Icons.Rounded.Stop else Icons.Rounded.PlayArrow }, WxTone.ACCENT, sendPumpCommands, "The insulin", { listOf(HomeScreenMirrorRequest()) }, 5, onClose)
}
