package com.jwoglom.controlx2.presentation.ui.bolus

import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.FitWidth
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.edgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxEdgeLevel
import com.jwoglom.controlx2.presentation.design.WxEdgeWait
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTextButton
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isLargeScreen
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.WatchBolusBridge
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.advice
import com.jwoglom.controlx2.shared.bolus.guessedShare
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.timeLeftWords
import com.jwoglom.controlx2.shared.bolus.trouble
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.presentation.intervalOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.Locale

/** "14:32" or "2:32 pm", the way the watch shows its own time. */
private fun watchClock(context: Context): (Instant) -> String {
    val format = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.getDefault())
    return { format.format(Date(it.toEpochMilli())).lowercase(Locale.getDefault()) }
}

/** Lines of about equal length, so that no word is left alone on the last one. */
internal fun TextStyle.balanced() = copy(lineBreak = LineBreak.Heading)

/** The button of the form lies in the same place. A second tap on it must not be the answer to the question. */
private const val NOT_BEFORE_MS = 700L

/**
 * The question: is this the bolus? All figures are the frozen ones that will be sent. The button works once the pump has
 * said that it allows a bolus now. If it does not, the only way is back to the form, which then works the dose out anew.
 */
@Composable
internal fun BolusQuestion(
    stage: BolusStage.Confirming,
    unit: GlucoseUnit,
    /** What the calculator says, when the dose is the user's own. */
    calculated: Double?,
    ignoresLow: Boolean,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
) {
    val c = Wx.colors
    val small = isSmallScreen()
    val large = isLargeScreen()
    val order = stage.order
    val trouble = stage.permission.trouble()
    val inPicture = LocalInspectionMode.current
    var ready by remember { mutableStateOf(inPicture) }
    // Again when other insulin was given: a finger that was on its way has not read that.
    LaunchedEffect(stage.otherInsulin) { ready = inPicture; delay(NOT_BEFORE_MS); ready = true }
    KeepScreenOn()

    WxList(contentPadding = PaddingValues(bottom = 30.dp), quietMark = true) {
        item {
            Box(Modifier.fillMaxWidth().height(screenSize())) {
                CapFontScale(if (small) 1f else 1.12f) {
                    Column(
                        Modifier.fillMaxWidth().height(screenSize() - edgeButtonHeight()).padding(top = if (small) 22.dp else if (large) 30.dp else 26.dp, bottom = if (small) 2.dp else 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val title = trouble?.title ?: "Deliver ${unitsWords(order.units)}?"
                        val warning = if (trouble == null) warning(order, calculated, ignoresLow, stage.otherInsulin > 0) else null
                        val head = (if (small) WxType.Label else if (trouble != null && !large) WxType.Title else WxType.Title.copy(fontSize = 19.sp, lineHeight = 24.sp)).balanced()
                        val heading: @Composable () -> Unit = {
                            Text(
                                title, style = head, color = c.text, textAlign = TextAlign.Center, maxLines = if (trouble == null) 1 else 2,
                                modifier = Modifier.padding(horizontal = if (trouble == null) 0.dp else screenSize() * 0.16f).semantics { heading() },
                            )
                        }
                        // The more there is below it, the higher it stands, and there the circle is narrower.
                        if (trouble != null) heading() else FitWidth(AnnotatedString(title), head, screenSize() * if (warning != null) 0.71f else 0.78f, heading)
                        Spacer(Modifier.height(if (small) 5.dp else 10.dp))
                        if (trouble != null) Text(
                            trouble.text, style = (if (small) WxType.Note else WxType.Body).balanced(), color = c.textSecondary, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = screenSize() * 0.1f).semantics { liveRegion = LiveRegionMode.Assertive },
                        ) else {
                            for (fact in facts(order, unit)) Row(
                                Modifier.fillMaxWidth().padding(horizontal = screenSize() * if (large) 0.15f else 0.12f, vertical = if (small) 0.dp else 2.dp).semantics(mergeDescendants = true) {},
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(fact.name, style = WxType.Body, color = c.textMuted, modifier = Modifier.weight(1f).padding(end = 6.dp), maxLines = 1)
                                Text(fact.value, style = WxType.Body.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1)
                            }
                            warning?.let {
                                Text(it, style = WxType.Note, color = WxTone.WARNING.strong, textAlign = TextAlign.Center, modifier = Modifier.padding(top = if (small) 3.dp else 7.dp))
                            }
                        }
                    }
                }
                val bottom = Modifier.align(Alignment.BottomCenter)
                when (stage.permission) {
                    BolusPermission.Asking -> WxEdgeButton("Asking the pump", {}, bottom, style = WxButtonStyle.QUIET, enabled = false)
                    is BolusPermission.Granted -> WxEdgeButton("Deliver ${unitsText(order.units)} u", { if (ready) onConfirm() }, bottom, textStyle = if (small) WxType.Label else null)
                    else -> WxEdgeButton("Go back", onBack, bottom, style = WxButtonStyle.QUIET)
                }
            }
        }
        if (trouble == null) item { WxTextButton("Go back", onBack) }
    }
    if (stage.permission == BolusPermission.Asking) WxEdgeWait(c.accent)
}

/** Follows a bolus: what is happening, how much, and the way to stop it. */
@Composable
internal fun BolusProgress(bridge: WatchBolusBridge, link: PumpLink, onHome: () -> Unit) {
    val stage = bridge.session.flow.stage
    val order = stage.order() ?: return
    val context = LocalContext.current
    val clock = remember(context) { watchClock(context) }
    intervalOf(1)
    val phone = bridge.phoneApproval()
    val words = stage.words(clock, phone) ?: return

    // The pump says that it delivers, not how far it is. What is known is how long that usually takes on a t:slim X2.
    val running = (stage as? BolusStage.Running)?.takeIf { it.phase == BolusPhase.DELIVERING && !isMobi() }
    val share = running?.let { guessedShare(it.order.units, it.since, bridge.now()) }
    var reached by remember { mutableStateOf<Float?>(null) }
    if (stage is BolusStage.Finished) {
        Outcome(stage, words.title, words.text, bridge.finishedAt, bridge.now(), reached, onHome)
        return
    }
    reached = share ?: reached ?: 0f
    KeepScreenOn()

    val c = Wx.colors
    val small = isSmallScreen()
    val advice = stage.advice(link == PumpLink.CONNECTED, bridge.now(), phoneSilent = link == PumpLink.NO_PHONE)
    val tone = when {
        advice?.isSerious == true || stage is BolusStage.Stopping -> WxTone.DANGER
        advice != null -> WxTone.WARNING
        else -> WxTone.ACCENT
    }
    val canStop = stage is BolusStage.Sending || (stage is BolusStage.Running && stage.phase != BolusPhase.CHECKING)
    // Before the approval there is nothing to stop yet, only something to take back.
    val buttonHeight = if (canStop && phone == null && !small) 62.dp else edgeButtonHeight()

    WxStill(
        clock = advice == null,
        bottomSpace = buttonHeight + 4.dp,
        bottom = {
            Scrim(buttonHeight)
            when {
                // The time that is left for a yes: it empties.
                phone?.heard == true && phone.asksUser -> WxEdgeLevel(bridge.approvalLeft(), tone.strong)
                share != null -> WxEdgeLevel(glide(share), tone.strong, alive = true)
                else -> WxEdgeWait(tone.strong)
            }
            val at = Modifier.align(Alignment.BottomCenter)
            when {
                phone != null -> WxEdgeButton("Cancel", bridge::stop, at, style = WxButtonStyle.QUIET)
                canStop -> WxEdgeButton("Stop", bridge::stop, at, style = WxButtonStyle.DANGER, icon = Icons.Rounded.Stop, height = buttonHeight)
                else -> WxEdgeButton("Close", onHome, at, style = WxButtonStyle.QUIET)
            }
        },
    ) {
        if (advice == null) {
            DoseFigure(unitsText(order.units), screenSize() * 0.21f, c.text)
            Spacer(Modifier.height(if (small) 2.dp else 6.dp))
        } else {
            // The advice comes first now, but which bolus it is about stays.
            Text("Bolus of ${unitsText(order.units)} u", style = WxType.Note, color = c.textMuted)
            Spacer(Modifier.height(3.dp))
        }
        Text(
            advice?.title ?: words.title, style = WxType.Title.balanced(), color = if (advice != null) tone.strong else c.text, textAlign = TextAlign.Center,
            // Not while seconds are counted down: it would be read out again every second.
            modifier = Modifier.semantics { heading(); if (phone == null) liveRegion = LiveRegionMode.Polite },
        )
        (advice?.text ?: running?.let { r -> timeLeftWords(r.order.units, r.since, bridge.now()) }?.replaceFirstChar { it.uppercase() } ?: words.text)?.let {
            Spacer(Modifier.height(3.dp))
            Text(it, style = (if (advice != null || small) WxType.Note else WxType.Body).balanced(), color = c.textSecondary, textAlign = TextAlign.Center)
        }
    }
}

/** From one guess to the next, once a second, without a jump. */
@Composable
private fun glide(share: Float): Float {
    if (LocalInspectionMode.current) return share
    val at by animateFloatAsState(share, tween(1000, easing = LinearEasing), label = "share")
    return at
}

/**
 * What came of it, in the pump's own figures. It stays until it has been read.
 *
 * @param reached how far the ring was when the bolus ended here before the user's eyes. It closes from there, turns green, and the tick
 * comes up, all in half a second. Null when the result is only read: then it stands there as it is.
 */
@Composable
private fun Outcome(stage: BolusStage.Finished, title: String, text: String?, at: Instant?, now: Instant, reached: Float?, onHome: () -> Unit) {
    val c = Wx.colors
    val outcome = stage.outcome
    val small = isSmallScreen()
    val (icon, tone) = when (outcome) {
        is BolusOutcome.Delivered -> Icons.Rounded.Check to WxTone.OK
        is BolusOutcome.StoppedEarly -> Icons.Rounded.Stop to WxTone.WARNING
        is BolusOutcome.NotGiven -> Icons.Rounded.Close to WxTone.NEUTRAL
        is BolusOutcome.Unknown -> Icons.Rounded.PriorityHigh to WxTone.WARNING
    }
    // What the pump says it gave, as a share of what was asked for. After a stop the ring stands where it really ended.
    val given = when (outcome) {
        is BolusOutcome.Delivered -> 1f
        is BolusOutcome.StoppedEarly -> (outcome.units / stage.order.units).toFloat().coerceIn(0f, 1f)
        else -> null
    }
    val moves = reached != null && given != null && !LocalInspectionMode.current
    val ring = remember { Animatable(if (moves) reached!! else given ?: 0f) }
    val badge = remember { Animatable(if (moves) 0.4f else 1f) }
    val view = LocalView.current
    LaunchedEffect(Unit) {
        if (!moves) return@LaunchedEffect
        view.performHapticFeedback(if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) HapticFeedbackConstants.VIRTUAL_KEY else if (tone == WxTone.OK) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)
        launch { badge.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) }
        ring.animateTo(given!!, tween(420, easing = FastOutSlowInEasing))
    }
    val ringColor by animateColorAsState(if (moves && ring.value < given!! - 0.02f && tone == WxTone.OK) c.accent else tone.strong, tween(200), label = "ring")
    // Read hours later it must not look as if it had just happened.
    val age = at?.takeIf { Duration.between(it, now).seconds >= 60 }?.let { ReadingAge.words(it, now) }
    WxStill(
        Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, clock = false, bottomSpace = edgeButtonHeight() + 6.dp,
        bottom = {
            Scrim(edgeButtonHeight())
            if (given != null) WxEdgeLevel(ring.value, ringColor)
            WxEdgeButton("Done", onHome, Modifier.align(Alignment.BottomCenter), style = WxButtonStyle.QUIET)
        },
    ) {
        if (outcome is BolusOutcome.Delivered) {
            WxBadge(icon, tone, Modifier.scale(badge.value), size = if (small) 36.dp else 46.dp)
            Spacer(Modifier.height(if (small) 6.dp else 10.dp))
            DoseFigure(unitsText(outcome.units), screenSize() * 0.21f, c.text)
            Text("Delivered", style = WxType.Title, color = tone.strong, modifier = Modifier.padding(top = 4.dp))
        } else {
            if (!small) {
                WxBadge(icon, tone, Modifier.scale(badge.value), size = 34.dp)
                Spacer(Modifier.height(6.dp))
            }
            Text(title, style = WxType.Title.balanced(), color = if (tone == WxTone.WARNING) tone.strong else c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            if (text != null) Text(
                text, style = (if (small || text.length > 90) WxType.Note else WxType.Body).balanced(), color = c.textSecondary, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (age != null) Text(age, style = WxType.Note, color = c.textMuted, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Long text goes away under the button and does not come out again below it. */
@Composable
private fun BoxScope.Scrim(button: Dp) {
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(button + 8.dp).background(Brush.verticalGradient(0f to Color.Transparent, 0.12f to Wx.colors.background)))
}

/** A bolus is watched, so the screen stays on for it. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

/** On a watch that holds the pump itself nobody can approve a bolus, so it is not even begun. */
@Composable
internal fun NotFromThisWatch(onHome: () -> Unit) {
    WxStill(
        clock = false, bottomSpace = edgeButtonHeight() + 6.dp,
        bottom = { WxEdgeButton("Close", onHome, Modifier.align(Alignment.BottomCenter), style = WxButtonStyle.QUIET) },
    ) {
        if (!isSmallScreen()) {
            WxBadge(Icons.Rounded.ErrorOutline, WxTone.WARNING, size = 34.dp)
            Spacer(Modifier.height(6.dp))
        }
        Text("Not from this watch", style = WxType.Title, color = Wx.colors.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(
            "The watch holds the pump link itself, and then a bolus cannot be approved. Give it on the pump.",
            style = (if (isSmallScreen()) WxType.Note else WxType.Body).balanced(), color = Wx.colors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp),
        )
    }
}
