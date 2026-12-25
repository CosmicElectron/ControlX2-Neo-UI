package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.lifecycleOfTheApp
import com.jwoglom.controlx2.shared.presentation.LifecycleStateObserver
import kotlinx.coroutines.delay
import kotlin.math.sqrt

/**
 * One question on the whole screen. The answer that does something is a wide button, the way out is smaller and below.
 * For anything that changes the pump use [WxChangeQuestion], which waits for the pump's yes.
 *
 * @param confirmText what will happen, not "OK": "Stop insulin". Null when there is nothing to do but close.
 */
@Composable
fun WxQuestion(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    confirmText: String? = null,
    onConfirm: () -> Unit = {},
    text: String? = null,
    icon: ImageVector? = null,
    tone: WxTone = WxTone.ACCENT,
    confirmStyle: WxButtonStyle = WxButtonStyle.MAIN,
    busy: Boolean = false,
    closeText: String = "Cancel",
) {
    WxStill(
        modifier, clock = false, bottomSpace = if (confirmText == null) edgeButtonHeight() + 6.dp else 4.dp,
        bottom = if (confirmText != null) null else ({ WxEdgeButton(closeText, onClose, Modifier.align(Alignment.BottomCenter), style = WxButtonStyle.QUIET) }),
    ) {
        PageHead(icon.takeIf { confirmText == null || isLargeScreen() }, tone, title, text)
        if (confirmText != null) {
            Spacer(Modifier.height(10.dp))
            WxButton(if (busy) "Asking the pump" else confirmText, onConfirm, style = confirmStyle, enabled = !busy, busy = busy)
            WxTextButton(closeText, onClose, enabled = !busy)
        }
    }
}

/** Icon, title and text of a full-screen page. The icon gives way first when room is short, on a 40 mm watch to the button and the way out. */
@Composable
private fun PageHead(icon: ImageVector?, tone: WxTone, title: String, text: String?) {
    val hasIcon = icon != null && !isSmallScreen() && LocalDensity.current.fontScale < 1.3f
    if (icon != null && hasIcon) {
        WxBadge(icon, tone, size = 34.dp)
        Spacer(Modifier.height(6.dp))
    }
    val words: @Composable (Modifier) -> Unit = {
        Text(title, style = WxType.Title, color = Wx.colors.text, textAlign = TextAlign.Center, modifier = it.semantics { heading() })
    }
    if (hasIcon) words(Modifier) else {
        // Nothing stands over it, so on a full page it is where the round screen is narrow.
        val radius = screenSize().value / 2
        val room = (2 * sqrt(radius * radius - (radius - StillTop.value - 5).let { it * it })).dp
        val line = rememberTextMeasurer().measure(title, WxType.Title, softWrap = false, maxLines = 1).size.width
        val isOneLine = line <= with(LocalDensity.current) { (screenSize() - Wx.Side * 2).toPx() }
        if (isOneLine) FitWidth(AnnotatedString(title), WxType.Title, room) { words(Modifier) } else words(Modifier.widthIn(max = room))
    }
    if (text != null) {
        Spacer(Modifier.height(3.dp))
        Text(text, style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

/** What came of something, on the whole screen. */
@Composable
fun WxResult(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    tone: WxTone = WxTone.OK,
    /** Closes by itself after a moment. Only for something that worked. */
    autoClose: (() -> Unit)? = null,
    /** The way out along the lower edge, when there are no [buttons]. */
    onClose: (() -> Unit)? = null,
    /** What can be done about it. */
    buttons: (@Composable () -> Unit)? = null,
) {
    val close by rememberUpdatedState(autoClose)
    val still = LocalInspectionMode.current
    if (autoClose != null && !still) LaunchedEffect(Unit) {
        delay(1600)
        close?.invoke()
    }
    val plain = buttons == null && onClose == null
    WxStill(
        modifier.semantics { liveRegion = LiveRegionMode.Assertive }, clock = false,
        bottomSpace = if (plain) 26.dp else if (buttons != null) 4.dp else edgeButtonHeight() + 6.dp,
        bottom = if (buttons != null || onClose == null) null else ({ WxEdgeButton("Close", onClose, Modifier.align(Alignment.BottomCenter), style = WxButtonStyle.QUIET) }),
    ) {
        if (plain) {
            WxBadge(icon, tone, size = 64.dp)
            Spacer(Modifier.height(12.dp))
            PageHead(null, tone, title, text)
        } else PageHead(icon.takeIf { buttons == null || isLargeScreen() }, tone, title, text)
        if (buttons != null) {
            Spacer(Modifier.height(10.dp))
            buttons()
        }
    }
}

/**
 * Asks before something is changed on the pump, sends it, and stays until the pump has said yes or no.
 *
 * It leaves by itself only after the pump's yes. A refusal, or no answer at all, stays on the screen in words. While the
 * pump is being asked the page cannot be left, so the answer is not missed.
 *
 * It does not wait for ever. When what it names has changed on the pump, or when the app goes out of sight, it can no longer
 * be answered with yes: the wrist comes up again hours later, and the finger lands on the button.
 *
 * ```
 * val change = rememberPumpChange(sendPumpCommands)
 * WxChangeQuestion(
 *     change,
 *     title = "Stop insulin?",
 *     confirmText = "Stop insulin",
 *     doneText = "Insulin stopped",
 *     onConfirm = { change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest())) },
 *     onClose = { navController.popBackStack() },
 * )
 * ```
 */
@Composable
fun WxChangeQuestion(
    change: PumpChange,
    title: String,
    confirmText: String,
    doneText: String,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    tone: WxTone = WxTone.ACCENT,
    confirmStyle: WxButtonStyle = WxButtonStyle.MAIN,
    /** False for a command that adds up when it is sent twice. */
    mayRepeat: Boolean = true,
    /** What has changed on the pump since the question opened, "The mode", or null. See rememberOvertaken. */
    overtaken: String? = null,
) {
    // The pump's new state reaches the page before the pump's yes is read. What was asked must not change under the
    // user's finger, so the words are those of the moment the question was sent.
    var asked by remember { mutableStateOf<Asked?>(null) }
    if (change.state == ChangeState.Idle) asked = Asked(title, confirmText, doneText, text)
    val q = asked ?: Asked(title, confirmText, doneText, text)

    HoldPage(change.busy)
    val close = {
        change.reset()
        onClose()
    }
    // What was asked before the app was away is not sent again after it, and a question without an answer is closed.
    var wasAway by remember { mutableStateOf(false) }
    LocalContext.current.lifecycleOfTheApp()?.let { app ->
        LifecycleStateObserver(app, onStop = {
            wasAway = true
            if (change.state == ChangeState.Idle || change.state == ChangeState.Done || change.state is ChangeState.Blocked) close()
        }) {}
    }
    val again = mayRepeat && overtaken == null && !wasAway
    when (val state = change.state) {
        ChangeState.Idle, ChangeState.Sending -> if (overtaken != null && !change.busy) WxResult(
            Icons.Rounded.SyncProblem, "Out of date", modifier, tone = WxTone.WARNING, onClose = close,
            text = "$overtaken changed on the pump. Close this and look again.",
        ) else WxQuestion(
            title = q.title, text = q.text, icon = icon, tone = tone,
            confirmText = q.confirm, confirmStyle = confirmStyle, busy = change.busy,
            onConfirm = onConfirm, onClose = close, modifier = modifier,
        )
        ChangeState.Done -> WxResult(Icons.Rounded.Check, q.done, modifier, autoClose = close)
        is ChangeState.Blocked -> WxResult(Icons.Rounded.Block, "Nothing was sent", modifier, text = state.blocker.words, tone = WxTone.WARNING, onClose = close)
        is ChangeState.Refused -> WxResult(Icons.Rounded.ErrorOutline, "Not changed", modifier, text = state.words, tone = WxTone.DANGER) {
            if (again) WxButton("Try again", onConfirm)
            WxTextButton("Close", close)
        }
        ChangeState.Silence -> WxResult(
            Icons.Rounded.HourglassEmpty, "No answer", modifier, tone = WxTone.WARNING,
            // The phone keeps silent when its switch for insulin delivery actions is off, so that is worth a word.
            text = "It may have worked or not: look at the pump. On the phone, insulin delivery actions must be on.",
        ) {
            if (again) WxButton("Try again", onConfirm, style = WxButtonStyle.QUIET)
            WxTextButton("Close", close)
        }
    }
}

private data class Asked(val title: String, val confirm: String, val done: String, val text: String?)
