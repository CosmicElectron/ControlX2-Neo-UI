package com.jwoglom.controlx2.presentation.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.theme.Cx
import kotlinx.coroutines.delay

/**
 * Asks before something is changed on the pump, sends it, and stays open until the pump has said yes or no.
 *
 * It closes by itself only when the pump has said yes. A refusal, or no answer at all, stays on the screen in words
 * until the user closes it.
 */
@Composable
fun CxChangeDialog(
    change: PumpChange,
    title: String,
    /** What will happen, not "OK": "Stop insulin", "Save profile". */
    confirmText: String,
    /** Sends it: `change.send(request, thenRead = …)`. */
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    tone: CxTone = CxTone.ACCENT,
    confirmStyle: CxButtonStyle = CxButtonStyle.PRIMARY,
    confirmEnabled: Boolean = true,
    cancelText: String = "Cancel",
    /** Shown for a moment at the bottom of the page once the pump has said yes: "Insulin stopped". */
    doneText: String? = null,
    /** False for a command that adds up when it is sent twice, such as filling the cannula. */
    mayRepeat: Boolean = true,
    /** The question is out of date for good, so "Try again" goes too. Not the same as a button that waits for something. */
    locked: Boolean = !confirmEnabled,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val state = change.state
    LaunchedEffect(state) {
        if (state == ChangeState.Done) {
            doneText?.let { CxNotices.show(it) }
            change.reset()
            onClose()
        }
    }

    fun close() {
        change.reset()
        onClose()
    }

    CxDialog(
        onDismissRequest = { close() },
        title = title,
        text = text,
        icon = icon,
        tone = tone,
        dismissible = !change.busy,
        modifier = modifier,
        content = if (content == null && state in setOf(ChangeState.Idle, ChangeState.Sending, ChangeState.Done)) null else {
            {
                content?.invoke(this)
                val problem: Triple<String, String, CxTone>? = when (state) {
                    is ChangeState.Blocked -> Triple("Nothing was sent", state.blocker.words, CxTone.WARNING)
                    is ChangeState.Refused -> Triple("Not changed", state.words, CxTone.DANGER)
                    is ChangeState.Doubtful -> Triple("The pump may not take this", state.words, CxTone.WARNING)
                    ChangeState.Silence -> Triple(
                        "No answer from the pump",
                        "It may have made the change or not. Look at the pump before you do anything else.",
                        CxTone.WARNING,
                    )
                    else -> null
                }
                if (problem != null) {
                    if (content != null) Spacer(Modifier.height(14.dp))
                    CxBanner(problem.first, text = problem.second, tone = problem.third)
                }
            }
        },
    ) {
        val wide = Modifier.fillMaxWidth()
        when (state) {
            ChangeState.Idle, ChangeState.Sending, ChangeState.Done -> {
                CxButton(
                    if (change.busy) "Waiting for the pump" else confirmText,
                    onClick = onConfirm,
                    style = confirmStyle,
                    enabled = confirmEnabled && !change.busy,
                    busy = change.busy,
                    modifier = wide,
                )
                CxButton(cancelText, onClick = { close() }, style = CxButtonStyle.TEXT, enabled = !change.busy, modifier = wide)
            }
            is ChangeState.Blocked -> CxButton("Close", onClick = { close() }, style = CxButtonStyle.TONAL, modifier = wide)
            is ChangeState.Doubtful -> {
                CxButton("Send it anyway", onClick = onConfirm, enabled = confirmEnabled, modifier = wide)
                CxButton("Close", onClick = { close() }, style = CxButtonStyle.TEXT, modifier = wide)
            }
            is ChangeState.Refused, ChangeState.Silence -> {
                // A question that was locked (out of date) offers no second go, only the way out. Nor does a pump that has said
                // it does not take this from a phone.
                val again = mayRepeat && !locked && (state as? ChangeState.Refused)?.final != true
                if (again) CxButton("Try again", onClick = onConfirm, enabled = confirmEnabled, modifier = wide)
                CxButton("Close", onClick = { close() }, style = if (again) CxButtonStyle.TEXT else CxButtonStyle.TONAL, modifier = wide)
            }
        }
    }
}

/** Short words at the bottom of the screen that something worked. For anything that went wrong use a [CxBanner]. */
object CxNotices {
    internal class Notice(val text: String, val tone: CxTone)

    internal var current by mutableStateOf<Notice?>(null)

    fun show(text: String, tone: CxTone = CxTone.OK) {
        current = Notice(text, tone)
    }
}

/** Where [CxNotices] appear. There is one, above the tab bar. */
@Composable
internal fun CxNoticeHost(modifier: Modifier = Modifier) {
    val notice = CxNotices.current
    var last by remember { mutableStateOf<CxNotices.Notice?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            last = notice
            delay(3500)
            if (CxNotices.current === notice) CxNotices.current = null
        }
    }
    AnimatedVisibility(
        visible = notice != null,
        modifier = modifier,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        val shown = notice ?: last ?: return@AnimatedVisibility
        Surface(
            shape = CircleShape,
            color = Cx.colors.surfaceRaised,
            contentColor = Cx.colors.text,
            border = BorderStroke(1.dp, Cx.colors.outline),
            shadowElevation = 8.dp,
            modifier = Modifier.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Row(Modifier.padding(start = 14.dp, end = 18.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    when (shown.tone) {
                        CxTone.OK -> Icons.Rounded.CheckCircle
                        CxTone.WARNING, CxTone.DANGER -> Icons.Rounded.WarningAmber
                        else -> Icons.Rounded.Info
                    },
                    null, tint = shown.tone.strong(), modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(9.dp))
                Text(shown.text, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
