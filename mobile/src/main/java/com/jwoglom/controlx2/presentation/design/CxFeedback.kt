package com.jwoglom.controlx2.presentation.design

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jwoglom.controlx2.presentation.theme.Cx

private fun CxTone.defaultIcon(): ImageVector = when (this) {
    CxTone.OK -> Icons.Rounded.CheckCircle
    CxTone.WARNING -> Icons.Rounded.WarningAmber
    CxTone.DANGER -> Icons.Rounded.ErrorOutline
    else -> Icons.Rounded.Info
}

/** Something the user should know before going on, with what they can do about it. */
@Composable
fun CxBanner(
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    tone: CxTone = CxTone.ACCENT,
    icon: ImageVector = tone.defaultIcon(),
    onClick: (() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val body: @Composable () -> Unit = {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp)) {
            Icon(icon, null, tint = tone.strong(), modifier = Modifier.padding(top = 1.dp).size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = tone.onSoft())
                if (!text.isNullOrEmpty()) {
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = tone.onSoft())
                }
                if (content != null) {
                    Spacer(Modifier.height(7.dp))
                    content()
                }
            }
        }
    }
    val m = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    // The grey one is drawn like a card. A quiet button has the grey of the tone itself and would not be seen on it.
    val neutral = tone == CxTone.NEUTRAL
    val color = if (neutral) Cx.colors.surface else tone.soft()
    val border = if (neutral) BorderStroke(1.dp, Cx.colors.hairline) else null
    if (onClick != null) {
        Surface(onClick, m, shape = CxSpace.CardShape, color = color, contentColor = tone.onSoft(), border = border, content = body)
    } else {
        Surface(m, shape = CxSpace.CardShape, color = color, contentColor = tone.onSoft(), border = border, content = body)
    }
}

/** A notice that can wait: one low row, with a cross that puts it away. With [onClick] it leads somewhere, and says so with an arrow. */
@Composable
fun CxNote(title: String, text: String?, tone: CxTone, icon: ImageVector, onPutAway: () -> Unit, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val body: @Composable () -> Unit = {
        Row(Modifier.padding(start = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tone.strong(), modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = tone.onSoft())
                if (!text.isNullOrEmpty()) Text(text, style = MaterialTheme.typography.bodySmall, color = tone.onSoft())
            }
            if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = tone.onSoft(), modifier = Modifier.padding(start = 6.dp).size(20.dp))
            CxIconButton(Icons.Rounded.Close, "Leave it", onPutAway, tint = tone.onSoft())
        }
    }
    val m = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    if (onClick != null) Surface(onClick, m, shape = CxSpace.CardShape, color = tone.soft(), contentColor = tone.onSoft(), content = body)
    else Surface(m, shape = CxSpace.CardShape, color = tone.soft(), contentColor = tone.onSoft(), content = body)
}

/** Shown where a list would be, when there is nothing in it. */
@Composable
fun CxEmptyState(icon: ImageVector, title: String, modifier: Modifier = Modifier, text: String? = null, tone: CxTone = CxTone.NEUTRAL) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CxIconTile(icon, tone = tone, size = 64.dp)
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (!text.isNullOrEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted, textAlign = TextAlign.Center)
        }
    }
}

/** Waiting for the pump, in the place where the answer will appear. */
@Composable
fun CxLoading(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), color = Cx.colors.accent, strokeWidth = 2.5.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted)
    }
}

/** A thin moving line that says "refreshing" without covering anything. */
@Composable
fun CxRefreshLine(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "refresh")
    val x by transition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "refresh",
    )
    val color = Cx.colors.accent
    Box(
        // It comes in from beyond its ends, and on a phone on its side there is something to see beyond them.
        modifier.fillMaxWidth().height(2.dp).clipToBounds().drawBehind {
            drawRoundRect(color, Offset(x * size.width, 0f), Size(size.width * 0.35f, size.height), CornerRadius(size.height))
        }
    )
}

/** Where the user is in a sequence of steps. */
@Composable
fun CxSteps(step: Int, total: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        for (i in 1..total) {
            Box(
                Modifier.weight(1f).height(5.dp).clip(CircleShape)
                    .background(if (i <= step) Cx.colors.accent else Cx.colors.textMuted.copy(alpha = 0.28f))
            )
        }
    }
}

/**
 * The one kind of dialog. Buttons are full width and stacked, the main one first, so that two answers are never
 * a thumb's width apart.
 */
@Composable
fun CxDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    tone: CxTone = CxTone.ACCENT,
    /** False while something is under way that the user must not lose sight of. */
    dismissible: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) {
    KeepRowWhileOpen()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissible,
            dismissOnClickOutside = dismissible,
            usePlatformDefaultWidth = false,
        ),
    ) { CxDialogCard(title, modifier, text, icon, tone, content, buttons) }
}

/**
 * For a dialog that belongs to a row of a list. A list drops the rows that are out of sight, and with one of them its dialog and what was typed there.
 * That happens when the phone is turned, because fewer rows can be seen then.
 */
@Composable
internal fun KeepRowWhileOpen() {
    val row = LocalPinnableContainer.current
    DisposableEffect(row) {
        val pin = row?.pin()
        onDispose { pin?.release() }
    }
}

/**
 * The card of [CxDialog] on its own, for a question that has to stay in the window of the page it belongs to.
 *
 * On a phone on its side the buttons stand beside the words, in the same order, and stay there when the words have to be scrolled.
 */
@Composable
fun CxDialogCard(
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: ImageVector? = null,
    tone: CxTone = CxTone.ACCENT,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) = LessTextWhile(isVeryLow()) {
    val isLow = isLowAndWide()
    val inside = if (isVeryLow()) 14.dp else if (isLow) 18.dp else 22.dp
    val scroll = rememberScrollState()
    Surface(
        modifier.padding(horizontal = 24.dp, vertical = if (isVeryLow()) 8.dp else if (isLow) 12.dp else 32.dp).widthIn(max = if (isLow) 660.dp else 420.dp).fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = Cx.colors.surfaceRaised,
        contentColor = Cx.colors.text,
        border = BorderStroke(1.dp, Cx.colors.hairline),
    ) {
        val words: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                // It only says once more what the title says, and here it would push the words out.
                if (icon != null && !isLow) {
                    CxIconTile(icon, tone = tone, size = 52.dp)
                    Spacer(Modifier.height(14.dp))
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                if (!text.isNullOrEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary, textAlign = TextAlign.Center)
                }
                if (content != null) {
                    Spacer(Modifier.height(if (isLow) 10.dp else 16.dp))
                    content()
                }
            }
        }
        val answers: @Composable () -> Unit = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), content = buttons) }
        // One layout for both, so that nothing typed is lost when the phone is turned.
        Layout(contents = listOf(words, answers), modifier = (if (isLow) Modifier.softEdges(scroll, page = Cx.colors.surfaceRaised) else Modifier).verticalScroll(scroll).padding(inside)) { (above, below), constraints ->
            val width = constraints.maxWidth
            val between = 22.dp.roundToPx()
            val side = if (isLow) (width * 0.44f).toInt() else width
            val said = above.map { it.measure(Constraints.fixedWidth(if (isLow) width - side - between else width)) }
            val asked = below.map { it.measure(Constraints.fixedWidth(side)) }
            val saidHeight = said.sumOf { it.height }
            val askedHeight = asked.sumOf { it.height }
            val height = if (isLow) maxOf(saidHeight, askedHeight) else saidHeight + between + askedHeight
            layout(width, height) {
                if (isLow) {
                    // In the middle of what can be seen of the card, however far the words are scrolled
                    val seen = minOf(height, scroll.viewportSize - 2 * inside.roundToPx())
                    said.forEach { it.place(0, (height - saidHeight) / 2) }
                    asked.forEach { it.place(width - side, (scroll.value + (seen - askedHeight).coerceAtLeast(0) / 2).coerceAtMost(height - askedHeight)) }
                } else {
                    said.forEach { it.place(0, 0) }
                    asked.forEach { it.place(0, saidHeight + between) }
                }
            }
        }
    }
}
