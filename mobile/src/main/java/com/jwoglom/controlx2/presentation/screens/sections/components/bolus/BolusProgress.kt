package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.soft
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.advice
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.controlx2.shared.presentation.intervalOf
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

internal fun BolusStage.tone(): CxTone = when (this) {
    is BolusStage.Stopping -> CxTone.DANGER
    is BolusStage.Finished -> when (outcome) {
        is BolusOutcome.Delivered -> CxTone.OK
        is BolusOutcome.StoppedEarly, is BolusOutcome.Unknown -> CxTone.WARNING
        is BolusOutcome.NotGiven -> CxTone.NEUTRAL
    }
    BolusStage.Editing, is BolusStage.Confirming -> CxTone.NEUTRAL
    else -> CxTone.ACCENT
}

/** "14:32" or "2:32 pm", the way the phone shows its own time. */
internal fun phoneClock(context: Context): (Instant) -> String {
    val format = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault())
    return { format.format(Date(it.toEpochMilli())).lowercase(Locale.getDefault()) }
}

@Composable
private fun rememberClock(): (Instant) -> String {
    val context = LocalContext.current
    return remember(context) { phoneClock(context) }
}

/** Follows a bolus: what the pump is doing, how much, and the way to stop it. */
@Composable
internal fun BolusProgress(stage: BolusStage, connected: Boolean, onStop: () -> Unit, onClose: () -> Unit) {
    val c = Cx.colors
    val order = stage.order() ?: return
    val words = stage.words(rememberClock()) ?: return
    val tone = stage.tone()
    intervalOf(1)

    // A bolus is watched, so the screen stays on for it.
    val view = LocalView.current
    DisposableEffect(stage.isUnderWay) {
        view.keepScreenOn = stage.isUnderWay
        onDispose { view.keepScreenOn = false }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .background(Brush.verticalGradient(0f to tone.strong().copy(alpha = if (c.isDark) 0.14f else 0.10f), 0.5f to Color.Transparent))
            .safeDrawingPadding()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(24.dp))
            BolusRing(tone, isMoving = stage.isUnderWay)
            Spacer(Modifier.height(30.dp))
            if (stage !is BolusStage.Finished) {
                DoseFigure(order.units)
                Spacer(Modifier.height(6.dp))
            }
            Text(
                words.title,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 340.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            words.text?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 340.dp))
            }
            stage.advice(connected, Instant.now())?.let {
                Spacer(Modifier.height(24.dp))
                CxBanner(it.title, text = it.text, tone = if (it.isSerious) CxTone.DANGER else CxTone.WARNING)
            }
            Spacer(Modifier.height(24.dp))
        }

        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val wide = Modifier.fillMaxWidth()
            when (stage) {
                is BolusStage.Sending -> {
                    if (stage.resumed) CxButton("Stop the bolus", onClick = onStop, style = CxButtonStyle.DANGER, icon = Icons.Rounded.Stop, modifier = wide)
                    else CxButton("Cancel the bolus", onClick = onStop, style = CxButtonStyle.DANGER_SOFT, icon = Icons.Rounded.Close, modifier = wide)
                    // Keeps the room of the button that comes below it. Without it "Close, let it run" would come up under a thumb that is
                    // on its way to "Cancel the bolus".
                    CxButton(LET_IT_RUN, onClick = {}, enabled = false, style = CxButtonStyle.TEXT, modifier = wide.alpha(0f).clearAndSetSemantics {})
                }
                is BolusStage.Running -> {
                    if (stage.phase != BolusPhase.CHECKING) CxButton("Stop the bolus", onClick = onStop, style = CxButtonStyle.DANGER, icon = Icons.Rounded.Stop, modifier = wide)
                    CxButton(if (stage.phase == BolusPhase.CHECKING) "Close" else LET_IT_RUN, onClick = onClose, style = CxButtonStyle.TEXT, modifier = wide)
                }
                is BolusStage.Stopping -> CxButton("Close, keep trying", onClick = onClose, style = CxButtonStyle.TEXT, modifier = wide)
                is BolusStage.Finished -> CxButton("Done", onClick = onClose, style = CxButtonStyle.TONAL, modifier = wide)
                BolusStage.Editing, is BolusStage.Confirming -> {}
            }
        }
    }
}

private const val LET_IT_RUN = "Close, let it run"

@Composable
private fun BolusRing(tone: CxTone, isMoving: Boolean) {
    val color = tone.strong()
    val still = LocalInspectionMode.current
    val turn = if (isMoving && !still) {
        val t = rememberInfiniteTransition(label = "ring")
        t.animateFloat(0f, 360f, infiniteRepeatable(tween(1700, easing = LinearEasing)), label = "ring").value
    } else 40f
    Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
        val soft = tone.soft()
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
            val inset = stroke.width / 2
            val box = androidx.compose.ui.geometry.Size(size.width - stroke.width, size.height - stroke.width)
            val at = androidx.compose.ui.geometry.Offset(inset, inset)
            drawCircle(soft, radius = size.minDimension / 2 - 16.dp.toPx())
            if (isMoving) {
                drawArc(soft, 0f, 360f, false, at, box, style = stroke)
                rotate(turn) { drawArc(color, 0f, 96f, false, at, box, style = stroke) }
            } else {
                drawArc(color, 0f, 360f, false, at, box, style = stroke)
            }
        }
        val icon: ImageVector = when {
            isMoving -> CxIcons.Drop
            tone == CxTone.OK -> Icons.Rounded.Check
            tone == CxTone.NEUTRAL -> Icons.Rounded.Close
            else -> Icons.Rounded.PriorityHigh
        }
        Icon(icon, null, tint = color, modifier = Modifier.size(52.dp))
    }
}

/** A line above the tabs for a bolus whose page is closed. It stays until the bolus is over and its result was seen. */
@Composable
fun BolusMiniBar(session: BolusSession, visible: Boolean, onOpen: () -> Unit) {
    val stage = session.flow.stage
    val finished = stage as? BolusStage.Finished
    LaunchedEffect(finished, visible) {
        // A bolus that went as planned needs no answer. Anything else stays until it is read.
        if (visible && finished?.outcome is BolusOutcome.Delivered) {
            delay(10_000)
            if (session.flow.stage === finished) session.flow.done()
        }
    }
    AnimatedVisibility(visible && (stage.isUnderWay || finished != null), enter = expandVertically(), exit = shrinkVertically()) {
        val order = stage.order() ?: return@AnimatedVisibility
        val words = stage.words(rememberClock()) ?: return@AnimatedVisibility
        val tone = stage.tone()
        val c = Cx.colors
        Column(Modifier.fillMaxWidth().background(c.surfaceRaised)) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(tone.strong()))
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Open the bolus", onClick = onOpen).heightIn(min = 60.dp).padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(CxIcons.Drop, null, tint = tone.strong(), modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(words.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (finished == null) "Bolus of ${unitsText(order.units)} u" else "Tap to read more",
                        style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1,
                    )
                }
                when {
                    stage is BolusStage.Running && stage.phase != BolusPhase.CHECKING || stage is BolusStage.Sending ->
                        Box(
                            Modifier.clip(CircleShape).background(c.danger).clickable(onClickLabel = "Stop the bolus") { session.flow.stop() }.heightIn(min = 44.dp).padding(horizontal = 20.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text("Stop", style = MaterialTheme.typography.labelLarge, color = c.onDanger) }
                    finished != null -> CxIconButton(Icons.Rounded.Close, "Close", onClick = { session.flow.done() })
                }
                Spacer(Modifier.width(6.dp))
            }
        }
    }
}
