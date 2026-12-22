package com.jwoglom.controlx2.presentation.design

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.PumpChange
import kotlinx.coroutines.delay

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
    WxStill(modifier, clock = false, bottomSpace = 4.dp) {
        if (icon != null) {
            WxBadge(icon, tone, size = 34.dp)
            Spacer(Modifier.height(6.dp))
        }
        Text(title, style = WxType.Title, color = Wx.colors.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        if (text != null) {
            Spacer(Modifier.height(3.dp))
            Text(text, style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(10.dp))
        if (confirmText != null) {
            WxButton(if (busy) "Asking the pump" else confirmText, onConfirm, style = confirmStyle, enabled = !busy, busy = busy)
            WxTextButton(closeText, onClose, enabled = !busy)
        } else {
            WxButton(closeText, onClose, style = WxButtonStyle.QUIET)
            Spacer(Modifier.height(20.dp))
        }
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
    buttons: (@Composable () -> Unit)? = null,
) {
    val close by rememberUpdatedState(autoClose)
    val still = LocalInspectionMode.current
    if (autoClose != null && !still) LaunchedEffect(Unit) {
        delay(1600)
        close?.invoke()
    }
    WxStill(modifier.semantics { liveRegion = LiveRegionMode.Assertive }, clock = false, bottomSpace = if (buttons == null) 26.dp else 4.dp) {
        WxBadge(icon, tone, size = if (buttons == null) 64.dp else 34.dp)
        Spacer(Modifier.height(if (buttons == null) 12.dp else 6.dp))
        Text(title, style = WxType.Title, color = Wx.colors.text, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(3.dp))
            Text(text, style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center)
        }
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
) {
    // The pump's new state reaches the page before the pump's yes is read. What was asked must not change under the
    // user's finger, so the words are those of the moment the question was sent.
    var asked by remember { mutableStateOf<Asked?>(null) }
    if (change.state == ChangeState.Idle) asked = Asked(title, confirmText, doneText, text)
    val q = asked ?: Asked(title, confirmText, doneText, text)

    BackHandler(enabled = change.busy) {}
    val close = {
        change.reset()
        onClose()
    }
    when (val state = change.state) {
        ChangeState.Idle, ChangeState.Sending -> WxQuestion(
            title = q.title, text = q.text, icon = icon, tone = tone,
            confirmText = q.confirm, confirmStyle = confirmStyle, busy = change.busy,
            onConfirm = onConfirm, onClose = close, modifier = modifier,
        )
        ChangeState.Done -> WxResult(Icons.Rounded.Check, q.done, modifier, autoClose = close)
        is ChangeState.Blocked -> WxResult(Icons.Rounded.Block, "Nothing was sent", modifier, text = state.blocker.words, tone = WxTone.WARNING) {
            WxButton("Close", close, style = WxButtonStyle.QUIET)
            Spacer(Modifier.height(20.dp))
        }
        is ChangeState.Refused -> WxResult(Icons.Rounded.ErrorOutline, "Not changed", modifier, text = state.words, tone = WxTone.DANGER) {
            if (mayRepeat) WxButton("Try again", onConfirm)
            WxTextButton("Close", close)
        }
        ChangeState.Silence -> WxResult(
            Icons.Rounded.HourglassEmpty, "No answer", modifier, tone = WxTone.WARNING,
            text = "The pump may have done it or not. Look at the pump first. If it did not, check that insulin delivery actions are on in the phone app.",
        ) {
            if (mayRepeat) WxButton("Try again", onConfirm, style = WxButtonStyle.QUIET)
            WxTextButton("Close", close)
        }
    }
}

private data class Asked(val title: String, val confirm: String, val done: String, val text: String?)
