package com.jwoglom.controlx2.presentation.ui.temprate

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Picker
import androidx.wear.compose.material.PickerState
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.rememberPickerState
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxButton
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxChangeQuestion
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxResult
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.awaitRewritten
import com.jwoglom.controlx2.presentation.pump.lifecycleOfTheApp
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.shared.presentation.LifecycleStateObserver
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.pump.tempRateNow
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

private enum class Step { OVERVIEW, WHEELS, ASK, STOP }

/**
 * A temp rate, on a pump that takes it (a Tandem Mobi): percent and duration on two wheels, one line that says what
 * comes out of them, a question, and then the pump's own answer. A running temp rate is shown with the time left, and
 * can be stopped. Which of these the page offers is decided only from what the pump has said since the page opened.
 */
@Composable
fun TempRateScreen(sendPumpCommands: (SendType, List<Message>) -> Unit, onClose: () -> Unit) {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val send by rememberUpdatedState(sendPumpCommands)
    val link = rememberPumpLink()
    val mobi = com.jwoglom.controlx2.presentation.pump.isMobi()
    val own = watchHoldsLink()
    val obstacle = tempRateObstacle(mobi, if (own) WearPrefs(context).insulinDeliveryActions() else null, link)
    if (obstacle != null) {
        WxResult(obstacle.icon(), obstacle.title, text = obstacle.text, tone = obstacle.tone, onClose = onClose)
        return
    }

    val active by ds.tempRateActive.observeAsState()
    val details by ds.tempRateDetails.observeAsState()
    val startedAt by ds.tempRateStarted.observeAsState()
    val answer by ds.basalStatusResponse.observeAsState()
    val ciq by ds.controlIQStatus.observeAsState()
    val status by ds.basalStatus.observeAsState()
    intervalOf(20)
    val now = Instant.now()

    // --- What the pump says. Never from the cache, and nothing is offered before it has been heard. ---
    var round by remember { mutableIntStateOf(0) }
    var heard by remember { mutableStateOf(false) }
    var wait by remember { mutableStateOf(TempRateWait.ASKING) }
    LaunchedEffect(round) {
        heard = false
        wait = TempRateWait.ASKING
        val fields = listOf(ds.tempRateActive, ds.basalStatusResponse)
        coroutineScope {
            var type = SendType.BUST_CACHE
            var tries = 0
            while (!heard && tries < TEMP_RATE_TRIES) {
                val answered = async { awaitRewritten(fields, timeoutMs = TEMP_RATE_TRY_MS) }
                send(type, tempRateCommands())
                heard = answered.await()
                type = SendType.STANDARD
                tries++
            }
        }
        if (!heard) {
            wait = TempRateWait.NO_ANSWER
            return@LaunchedEffect
        }
        while (true) {
            delay(60_000)
            send(SendType.STANDARD, tempRateCommands())
        }
    }

    val running = tempRateNow(active, details, now, started = startedAt)
    val profileRate = answer?.profileBasalRate?.takeIf { it > 0 }
    val change = rememberPumpChange(sendPumpCommands)

    // The branch is chosen once, from the fresh answer. After that the user stays where they are.
    var step by remember { mutableStateOf<Step?>(null) }
    LaunchedEffect(heard) { if (heard && step == null) step = if (running != null) Step.OVERVIEW else Step.WHEELS }
    var choice by remember { mutableStateOf(TempRateChoice(DEFAULT_PERCENT, DEFAULT_MINUTES)) }
    var asked by remember { mutableStateOf<Pair<TempRateChoice, AskTempRate>?>(null) }
    // The pump said yes: the page has done its work and leaves when the question closes.
    var accepted by remember { mutableStateOf(false) }

    // Out of sight for a while: the pump is asked again before anything is offered, and numbers from long ago are gone. A
    // question closes by itself, see WxChangeQuestion.
    var leftAt by remember { mutableStateOf<Instant?>(null) }
    context.lifecycleOfTheApp()?.let { app ->
        LifecycleStateObserver(app, onStop = { leftAt = Instant.now() }) {
            val left = leftAt ?: return@LifecycleStateObserver
            leftAt = null
            if (step == Step.ASK || step == Step.STOP) return@LifecycleStateObserver
            if (Duration.between(left, Instant.now()) > KEEP_CHOICE_FOR) choice = TempRateChoice(DEFAULT_PERCENT, DEFAULT_MINUTES)
            step = null
            heard = false // at once, or the page would choose by the old answer
            round++
        }
    }
    val insulinStopped = status == com.jwoglom.controlx2.shared.enums.BasalStatus.PUMP_SUSPENDED
    val overtaken = rememberOvertaken(Triple(profileRate, running?.copy(left = null), insulinStopped), key = step)

    if (!heard) {
        TempRateWaiting(wait, onTryAgain = { round++ }, onClose = onClose)
        return
    }

    when (step) {
        Step.ASK -> {
            val (c, q) = asked ?: return
            WxChangeQuestion(
                change, title = q.title, text = noBreakUnits(q.text), confirmText = q.confirm, doneText = q.done,
                icon = Icons.Rounded.Timelapse, tone = if (q.zero) WxTone.DANGER else WxTone.ACCENT,
                confirmStyle = if (q.zero) WxButtonStyle.DANGER else WxButtonStyle.MAIN,
                onConfirm = { change.send(c.request(), thenRead = tempRateCommands(), readTimes = 5, onDone = { accepted = true }) },
                onClose = { if (accepted) onClose() else step = Step.WHEELS },
                overtaken = "The basal".takeIf { overtaken },
            )
        }
        Step.STOP -> {
            val q = stopTempRate(running, profileRate)
            WxChangeQuestion(
                change, title = q.title, text = q.text, confirmText = q.confirm, doneText = q.done,
                icon = Icons.Rounded.Stop, tone = WxTone.DANGER, confirmStyle = WxButtonStyle.DANGER,
                onConfirm = { change.send(stopRequest(), thenRead = tempRateCommands(), readTimes = 5, onDone = { accepted = true }) },
                onClose = { if (accepted) onClose() else step = if (running != null) Step.OVERVIEW else Step.WHEELS },
                overtaken = "The temp rate".takeIf { overtaken },
            )
        }
        Step.WHEELS -> TempWheels(
            initial = choice, profileRate = profileRate, now = now,
            onConfirm = { c ->
                choice = c
                asked = c to askTempRate(
                    c, profileRate,
                    controlIqOn = ciq != null && ciq != "CIQ Off",
                    insulinStopped = insulinStopped,
                    running = running != null, now = now,
                )
                step = Step.ASK
            },
        )
        Step.OVERVIEW, null -> if (running == null) {
            // It ended while the page was open.
            LaunchedEffect(Unit) { step = Step.WHEELS }
        } else RunningContent(running, profileRate, now, onStop = { step = Step.STOP }, onNew = { step = Step.WHEELS })
    }
}

/** As long as the bolus form keeps what was typed. */
private val KEEP_CHOICE_FOR: Duration = Duration.ofMinutes(5)

/** Before the pump has said whether a temp rate is running: asking, or no answer with a way to ask again. */
@Composable
internal fun TempRateWaiting(wait: TempRateWait, onTryAgain: () -> Unit, onClose: () -> Unit) {
    if (wait == TempRateWait.NO_ANSWER) WxResult(
        Icons.Rounded.Refresh, "No answer", text = "The pump has not said whether a temp rate is running. Nothing is offered until it does.",
        tone = WxTone.WARNING,
    ) {
        WxButton("Try again", onTryAgain)
        com.jwoglom.controlx2.presentation.design.WxTextButton("Close", onClose)
    } else WxLoading("Asking the pump")
}

private fun TempRateObstacle.icon() = when (this) {
    TempRateObstacle.ON_THE_PUMP -> Icons.Rounded.Timelapse
    TempRateObstacle.ACTIONS_OFF -> Icons.Rounded.Lock
    TempRateObstacle.OUT_OF_REACH -> Icons.Rounded.BluetoothDisabled
}

/** A temp rate that is running: what it is, how long it has left, and the way to stop it. */
@Composable
internal fun RunningContent(running: com.jwoglom.controlx2.shared.pump.TempRateNow, profileRate: Long?, now: Instant, onStop: () -> Unit, onNew: () -> Unit) {
    val row = runningRow(running, profileRate, now)
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    WxList(title = "Temp rate") {
        item { WxRow("Running", side, Icons.Rounded.Timelapse, row.percent, "%", row.note, WxTone.WARNING) }
        row.figures?.let { item { WxRow("Rate", side, value = null, note = noBreakUnits(it)) } }
        item { WxButton("Stop temp rate", onStop, side, style = WxButtonStyle.DANGER) }
        item { WxRow("Set a new one", side, quiet = true, onClick = onNew) }
    }
}

/** The two wheels. Each position is exactly the value that is set, and nothing else can be selected. */
@Composable
internal fun TempWheels(initial: TempRateChoice, profileRate: Long?, now: Instant, onConfirm: (TempRateChoice) -> Unit) {
    val percent = rememberPickerState(PercentOptions.size, percentIndex(initial.percent))
    val minutes = rememberPickerState(MinutesOptions.size, minutesIndex(initial.minutes))
    var focused by remember { mutableIntStateOf(0) }
    val choice = choiceAt(percent.selectedOption, minutes.selectedOption)
    TempWheelsFrame(
        choice = choice, profileRate = profileRate, now = now, focused = focused,
        percent = percent, minutes = minutes, onFocus = { focused = it }, onConfirm = { onConfirm(choice) },
    )
}

/** The wheels with their states given: the part that is drawn in pictures. */
@Composable
internal fun TempWheelsFrame(
    choice: TempRateChoice,
    profileRate: Long?,
    now: Instant,
    focused: Int,
    percent: PickerState,
    minutes: PickerState,
    onFocus: (Int) -> Unit,
    onConfirm: () -> Unit,
) {
    val c = Wx.colors
    val size = screenSize()
    val small = isSmallScreen()
    val bandHeight = if (small) 40.dp else 48.dp
    val buttonHeight = if (small) 46.dp else 54.dp
    // Where the chosen line is, and the meaning below it. The small watch needs both a little higher.
    val centre = size * (if (small) 0.40f else 0.43f)
    val meaningAt = size * (if (small) 0.575f else 0.62f)
    // The wheels and the lines around them have a fixed place. Their words grow a little with the text size, and the
    // meaning line is read out in full by the page's description.
    CapFontScale(1.15f) {
    Box(Modifier.fillMaxSize().background(c.background)) {
        // Where the chosen line is.
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = centre - bandHeight / 2)
                .fillMaxWidth().padding(horizontal = 22.dp).height(bandHeight)
                .clip(RoundedCornerShape(bandHeight / 2)).background(c.surface),
        )
        Row(
            Modifier.align(Alignment.TopCenter).offset(y = centre - size * 0.17f)
                .fillMaxWidth().padding(horizontal = 26.dp).height(size * 0.34f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Wheel(percent, 0, focused, onFocus, "Percent", Modifier.weight(1f)) { WheelText("${PercentOptions[it]}", "%", it == percent.selectedOption, focused == 0) }
            Wheel(minutes, 1, focused, onFocus, "Hours and minutes", Modifier.weight(1f)) { WheelText(minutesLabel(MinutesOptions[it]), "h", it == minutes.selectedOption, focused == 1) }
        }
        Text(
            "Temp rate", style = WxType.Label, color = c.text, textAlign = TextAlign.Center, maxLines = 1,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = size * 0.075f),
        )
        Text(
            noBreakUnits(tempRateMeaning(choice, profileRate, now)),
            style = WxType.Note, color = if (choice.percent == 0) c.glucoseHigh else c.textSecondary, textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = meaningAt).fillMaxWidth(0.72f)
                .semantics { contentDescription = tempRateSpoken(choice, profileRate, now) },
        )
        WxEdgeButton("Continue", onConfirm, Modifier.align(Alignment.BottomCenter), height = buttonHeight)
    }
    }
}

@Composable
private fun Wheel(
    state: PickerState,
    index: Int,
    focused: Int,
    onFocus: (Int) -> Unit,
    description: String,
    modifier: Modifier,
    option: @Composable (Int) -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(focused) { if (focused == index) runCatching { focus.requestFocus() } }
    Box(modifier.fillMaxHeight()) {
        Picker(
            state = state,
            contentDescription = description,
            modifier = Modifier.fillMaxSize().focusRequester(focus).focusable().pointerInput(index) {
                // A touch also gives the crown to this wheel. It is only looked at here, the wheel still gets it.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    onFocus(index)
                }
            },
            // Not "readOnly" for the other wheel: that paints over the band behind it.
            onSelected = { onFocus(index) },
            gradientColor = Color.Black,
            // Short, so that it fades only what lies outside the band of the chosen line.
            gradientRatio = 0.2f,
        ) { option(it) }
    }
}

@Composable
private fun WheelText(value: String, unit: String, isChosen: Boolean, hasCrown: Boolean) {
    val c = Wx.colors
    Text(
        buildAnnotatedString {
            append(value)
            withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textMuted)) { append(" $unit") }
        },
        style = com.jwoglom.controlx2.presentation.design.WxNumbers.Wheel.copy(fontSize = if (isSmallScreen()) 24.sp else 28.sp, lineHeight = 32.sp),
        color = when {
            isChosen -> if (hasCrown) c.text else c.textSecondary
            else -> c.textMuted.copy(alpha = if (hasCrown) 0.75f else 0.4f)
        },
        maxLines = 1,
        textAlign = TextAlign.Center,
    )
}
