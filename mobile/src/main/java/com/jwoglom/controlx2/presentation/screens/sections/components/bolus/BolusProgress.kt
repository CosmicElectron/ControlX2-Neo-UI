package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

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
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.text
import com.jwoglom.controlx2.shared.bolus.title
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.presentation.intervalOf
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.Locale

/** What the page says at one moment of a bolus. */
internal data class ProgressWords(val title: String, val text: String?, val tone: CxTone, val isMoving: Boolean)

internal fun progressWords(stage: BolusStage, clock: (Instant) -> String): ProgressWords = when (stage) {
    is BolusStage.Sending ->
        if (stage.needsApproval && !stage.approved) ProgressWords("Waiting for your approval", "Approve it here or in the notification. No insulin is given before that.", CxTone.ACCENT, true)
        else ProgressWords("Sending to the pump", "The pump has not confirmed it yet.", CxTone.ACCENT, true)
    is BolusStage.Running -> when (stage.phase) {
        BolusPhase.PREPARING -> ProgressWords("The pump is getting ready", "It has taken the bolus.", CxTone.ACCENT, true)
        BolusPhase.DELIVERING -> ProgressWords("Delivering", "Since ${clock(stage.since)}", CxTone.ACCENT, true)
        BolusPhase.CHECKING -> ProgressWords("Checking how much was given", "The bolus is no longer running.", CxTone.ACCENT, true)
    }
    is BolusStage.Stopping -> when (stage.answered) {
        null -> ProgressWords("Stopping", "The pump is told again and again until it answers.", CxTone.DANGER, true)
        true -> ProgressWords("Stopped", "Asking the pump how much it gave.", CxTone.DANGER, true)
        false -> ProgressWords("Not stopped", "The pump did not stop it. Asking what is going on.", CxTone.DANGER, true)
    }
    is BolusStage.Finished -> ProgressWords(
        stage.outcome.title(), stage.outcome.text(stage.order.units),
        when (stage.outcome) {
            is BolusOutcome.Delivered -> CxTone.OK
            is BolusOutcome.StoppedEarly, is BolusOutcome.Unknown -> CxTone.WARNING
            is BolusOutcome.NotGiven -> CxTone.NEUTRAL
        },
        isMoving = false,
    )
    BolusStage.Editing, is BolusStage.Confirming -> ProgressWords("", null, CxTone.NEUTRAL, false)
}

@Composable
private fun rememberClock(): (Instant) -> String {
    val context = LocalContext.current
    val format = remember(context) { SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault()) }
    return { format.format(Date(it.toEpochMilli())).lowercase(Locale.getDefault()) }
}

/** Follows a bolus: what the pump is doing, how much, and the way to stop it. */
@Composable
internal fun BolusProgress(stage: BolusStage, connected: Boolean, onStop: () -> Unit, onClose: () -> Unit) {
    val c = Cx.colors
    val order = stage.order() ?: return
    val words = progressWords(stage, rememberClock())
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
            .background(Brush.verticalGradient(0f to words.tone.strong().copy(alpha = if (c.isDark) 0.14f else 0.10f), 0.5f to Color.Transparent))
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
            BolusRing(words)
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
            if (words.text != null) {
                Spacer(Modifier.height(8.dp))
                Text(words.text, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 340.dp))
            }
            progressAdvice(stage, connected, Instant.now())?.let { (title, text, tone) ->
                Spacer(Modifier.height(24.dp))
                CxBanner(title, text = text, tone = tone)
            }
            Spacer(Modifier.height(24.dp))
        }

        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val wide = Modifier.fillMaxWidth()
            when (stage) {
                is BolusStage.Sending -> CxButton("Cancel the bolus", onClick = onStop, style = CxButtonStyle.DANGER_SOFT, icon = Icons.Rounded.Close, modifier = wide)
                is BolusStage.Running -> {
                    if (stage.phase != BolusPhase.CHECKING) CxButton("Stop the bolus", onClick = onStop, style = CxButtonStyle.DANGER, icon = Icons.Rounded.Stop, modifier = wide)
                    CxButton(if (stage.phase == BolusPhase.CHECKING) "Close" else "Close, let it run", onClick = onClose, style = CxButtonStyle.TEXT, modifier = wide)
                }
                is BolusStage.Stopping -> CxButton("Close, keep trying", onClick = onClose, style = CxButtonStyle.TEXT, modifier = wide)
                is BolusStage.Finished -> CxButton("Done", onClick = onClose, style = CxButtonStyle.TONAL, modifier = wide)
                BolusStage.Editing, is BolusStage.Confirming -> {}
            }
        }
    }
}

/** What the user may have to do themselves, because the app cannot. */
internal fun progressAdvice(stage: BolusStage, connected: Boolean, now: Instant): Triple<String, String, CxTone>? = when {
    stage is BolusStage.Running && stage.stopRefused ->
        Triple("The pump did not stop it", "Stop it on the pump's own screen. You can also try again here.", CxTone.DANGER)
    stage is BolusStage.Stopping && stage.answered == null && (!connected || Duration.between(stage.since, now).seconds >= 8) ->
        Triple("No answer from the pump", "Stop the bolus on the pump's own screen if you can. The app keeps trying.", CxTone.DANGER)
    stage is BolusStage.Running && !connected ->
        Triple("The pump is out of reach", "The bolus goes on in the pump. To stop it now, use the pump's own screen.", CxTone.WARNING)
    stage is BolusStage.Sending && !connected ->
        Triple("The pump is out of reach", "It is not known yet whether the pump has taken the bolus.", CxTone.WARNING)
    else -> null
}

@Composable
private fun BolusRing(words: ProgressWords) {
    val color = words.tone.strong()
    val still = LocalInspectionMode.current
    val turn = if (words.isMoving && !still) {
        val t = rememberInfiniteTransition(label = "ring")
        t.animateFloat(0f, 360f, infiniteRepeatable(tween(1700, easing = LinearEasing)), label = "ring").value
    } else 40f
    Box(Modifier.size(148.dp), contentAlignment = Alignment.Center) {
        val soft = words.tone.soft()
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
            val inset = stroke.width / 2
            val box = androidx.compose.ui.geometry.Size(size.width - stroke.width, size.height - stroke.width)
            val at = androidx.compose.ui.geometry.Offset(inset, inset)
            drawCircle(soft, radius = size.minDimension / 2 - 16.dp.toPx())
            if (words.isMoving) {
                drawArc(soft, 0f, 360f, false, at, box, style = stroke)
                rotate(turn) { drawArc(color, 0f, 96f, false, at, box, style = stroke) }
            } else {
                drawArc(color, 0f, 360f, false, at, box, style = stroke)
            }
        }
        val icon: ImageVector = when {
            words.isMoving -> CxIcons.Drop
            words.tone == CxTone.OK -> Icons.Rounded.Check
            words.tone == CxTone.NEUTRAL -> Icons.Rounded.Close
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
        val words = progressWords(stage, rememberClock())
        val c = Cx.colors
        Column(Modifier.fillMaxWidth().background(c.surfaceRaised)) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(words.tone.strong()))
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Open the bolus", onClick = onOpen).heightIn(min = 60.dp).padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(CxIcons.Drop, null, tint = words.tone.strong(), modifier = Modifier.size(24.dp))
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
