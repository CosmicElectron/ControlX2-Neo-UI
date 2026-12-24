package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.content.Context
import android.text.format.DateFormat
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.LessTextWhile
import com.jwoglom.controlx2.presentation.design.isLowAndWide
import com.jwoglom.controlx2.presentation.design.isVeryLow
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.advice
import com.jwoglom.controlx2.shared.bolus.guessedShare
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.timeLeftWords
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

/** A short tick for a yes, a double one for a no. */
internal fun View.feel(isGood: Boolean) {
    performHapticFeedback(
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> HapticFeedbackConstants.VIRTUAL_KEY
            isGood -> HapticFeedbackConstants.CONFIRM
            else -> HapticFeedbackConstants.REJECT
        }
    )
}

/** How far the delivery usually is by now. Null for a pump whose pace is not known, and while nothing is delivered. */
@Composable
private fun BolusStage.usualShare(now: Instant): Float? {
    val s = this as? BolusStage.Running
    return if (s == null || s.phase != BolusPhase.DELIVERING || isMobi()) null else guessedShare(s.order.units, s.since, now)
}

/** "About 2 min left" */
@Composable
private fun BolusStage.usualTimeLeft(now: Instant): String? {
    val s = this as? BolusStage.Running
    return if (s == null || s.phase != BolusPhase.DELIVERING || isMobi()) null
    else timeLeftWords(s.order.units, s.since, now)?.replaceFirstChar { it.uppercase() }
}

/** Follows a bolus: what the pump is doing, how much, and the way to stop it. */
@Composable
internal fun BolusProgress(stage: BolusStage, connected: Boolean, onStop: () -> Unit, onClose: () -> Unit, doseModifier: Modifier = Modifier) {
    val c = Cx.colors
    val order = stage.order() ?: return
    val words = stage.words(rememberClock()) ?: return
    val tone = stage.tone()
    val glow by animateColorAsState(tone.strong(), tween(400), label = "glow")
    intervalOf(1)
    val now = Instant.now()
    val isLow = isLowAndWide()
    val isSettled = rememberAfterAMoment()

    // A bolus is watched, so the screen stays on for it.
    val view = LocalView.current
    DisposableEffect(stage.isUnderWay) {
        view.keepScreenOn = stage.isUnderWay
        onDispose { view.keepScreenOn = false }
    }

    // How it ends can be felt, so nobody has to keep looking.
    val hasSeenItRun = remember { stage.isUnderWay }
    val outcome = (stage as? BolusStage.Finished)?.outcome
    LaunchedEffect(outcome) { if (outcome != null && hasSeenItRun) view.feel(isGood = outcome is BolusOutcome.Delivered) }

    // The large number is always what it says: asked for while the bolus runs, given once it is over.
    val number = when (outcome) {
        null -> order.units
        is BolusOutcome.Delivered -> outcome.units
        is BolusOutcome.StoppedEarly -> outcome.units.takeIf { it > 0 }
        else -> null
    }
    val said = Said(
        title = when {
            outcome is BolusOutcome.Delivered -> "Delivered"
            outcome is BolusOutcome.StoppedEarly && number != null -> "Given before it stopped"
            else -> words.title
        },
        timeLeft = stage.usualTimeLeft(now), text = words.text, aloud = words.title,
    )

    // It has another place when the phone is turned, and goes on there instead of growing up again.
    val drop = remember { movableContentOf<BolusStage, Float?> { s, share -> BolusDrop(s, share) } }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .background(Brush.verticalGradient(0f to glow.copy(alpha = if (c.isDark) 0.14f else 0.10f), 0.5f to Color.Transparent))
            .safeDrawingPadding()
            .padding(horizontal = CxSpace.Screen),
    ) {
        val figureAndWords: @Composable ColumnScope.() -> Unit = {
            if (number != null) DoseFigure(number, doseModifier)
            AnimatedContent(
                said, contentKey = { it.title }, contentAlignment = Alignment.TopCenter, label = "said",
                transitionSpec = { (fadeIn(tween(200, delayMillis = 70)) togetherWith fadeOut(tween(100))) using SizeTransform(clip = false) },
            ) { Words(it) }
        }
        val advice = stage.advice(connected, now)
        val adviceCard: @Composable () -> Unit = { advice?.let { CxBanner(it.title, text = it.text, tone = if (it.isSerious) CxTone.DANGER else CxTone.WARNING) } }
        val buttons: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth().padding(bottom = if (isLow) 6.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val wide = Modifier.fillMaxWidth()
                when (stage) {
                    is BolusStage.Sending -> {
                        if (stage.resumed) CxButton("Stop the bolus", onClick = onStop, style = CxButtonStyle.DANGER, icon = Icons.Rounded.Stop, modifier = wide)
                        // It comes up where "Deliver" was on a phone lying on its side, and a double tap there is no wish to cancel. "Stop" works at once.
                        else CxButton("Cancel the bolus", onClick = { if (isSettled) onStop() }, style = CxButtonStyle.DANGER_SOFT, icon = Icons.Rounded.Close, modifier = wide)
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

        // On its side: the drop at the left, and beside it the number and the words, over the buttons. Advice must be read whole, so the drop makes room for it.
        if (isLow) LessTextWhile(isVeryLow()) { Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(CxSpace.Screen)) {
            Column(Modifier.weight(0.42f).fillMaxHeight()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { drop(stage, stage.usualShare(now)) }
                if (advice != null) Box(Modifier.padding(bottom = 6.dp).verticalScroll(rememberScrollState())) { adviceCard() }
            }
            Column(Modifier.weight(0.58f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    content = figureAndWords,
                )
                Spacer(Modifier.height(8.dp))
                buttons()
            }
        } } else {
            // The drop stands still from the first moment to the last, whatever comes and goes below it.
            val above = ((maxHeight - 560.dp) * 0.4f).coerceAtLeast(4.dp)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(above))
                    drop(stage, stage.usualShare(now))
                    Spacer(Modifier.height(14.dp))
                    figureAndWords()
                    if (advice != null) Spacer(Modifier.height(24.dp))
                    adviceCard()
                    Spacer(Modifier.height(24.dp))
                }
                buttons()
            }
        }
    }
}

/** What stands under the number. [aloud]: the same as a whole sentence, for TalkBack. */
private data class Said(val title: String, val timeLeft: String?, val text: String?, val aloud: String)

@Composable
private fun Words(said: Said) {
    val c = Cx.colors
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            said.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                if (said.aloud != said.title) contentDescription = said.aloud
            },
        )
        if (said.timeLeft != null) {
            Spacer(Modifier.height(8.dp))
            Text(said.timeLeft, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary, textAlign = TextAlign.Center)
        }
        if (said.text != null) {
            val isSmall = said.timeLeft != null
            Spacer(Modifier.height(if (isSmall) 2.dp else 8.dp))
            Text(
                said.text, style = if (isSmall) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
                color = if (isSmall) c.textMuted else c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 340.dp),
            )
        }
    }
}

private const val LET_IT_RUN = "Close, let it run"

/** A line above the tabs for a bolus whose page is closed. It stays until the bolus is over and its result was seen. [isLowest]: there are no tabs under it. */
@Composable
fun BolusMiniBar(session: BolusSession, visible: Boolean, isLowest: Boolean = false, onOpen: () -> Unit) {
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
        intervalOf(1)
        val order = stage.order() ?: return@AnimatedVisibility
        val words = stage.words(rememberClock()) ?: return@AnimatedVisibility
        val tone = stage.tone()
        val c = Cx.colors
        val edges = WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        Column(Modifier.fillMaxWidth().background(c.surfaceRaised).then(if (isLowest) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(edges)) else Modifier)) {
            Box(Modifier.fillMaxWidth().height(2.dp).background(tone.strong()))
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = "Open the bolus", onClick = onOpen).heightIn(min = 60.dp).padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BolusDrop(stage, stage.usualShare(Instant.now()), size = 34.dp, halo = false)
                Spacer(Modifier.width(10.dp))
                // Its words belong to the bar, which is one button. Merged for themselves they would leave it without a name.
                Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(words.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (finished == null) listOfNotNull("${unitsText(order.units)} u", stage.usualTimeLeft(Instant.now())?.lowercase()).joinToString(", ") else "Tap to read more",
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
