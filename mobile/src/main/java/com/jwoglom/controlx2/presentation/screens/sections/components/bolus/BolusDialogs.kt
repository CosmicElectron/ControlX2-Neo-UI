package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDialogCard
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.OwnerQuestion
import com.jwoglom.controlx2.presentation.pump.OwnerText
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.pump.rememberBolusOwnerCheck
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.shared.design.forValue
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.trouble
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import kotlinx.coroutines.delay
import java.time.Instant
import kotlin.math.abs

/** The dose, as large as it can be. This is the number that is sent. */
@Composable
internal fun ColumnScope.DoseFigure(units: Double, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            append(unitsText(units))
            withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Medium, color = Cx.colors.textMuted)) { append(" units") }
        },
        style = CxNumbers.Dose,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.align(Alignment.CenterHorizontally).then(modifier),
    )
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium.forValue(value), color = Cx.colors.text)
    }
}

/** What the card asks at this moment. */
internal sealed interface BolusQuestion {
    val order: BolusOrder

    /** Is this the bolus? The button works once the pump has said that it allows one now. */
    data class First(override val order: BolusOrder, val permission: BolusPermission) : BolusQuestion

    /** The second yes. For the moment until the service has put the question, [asked] is null and nothing can be answered yet. */
    data class Second(override val order: BolusOrder, val asked: BolusApproval?) : BolusQuestion
}

/**
 * Both questions about a bolus of this app, on one card. The dose stands still between them, and only the words and the button
 * under it change. "Go back" leads back to the form from either.
 *
 * It lies in the window of the page and not in one of its own, so that it can turn into the page that follows the bolus. So it has
 * to keep fingers and TalkBack away from the form below by itself.
 *
 * @param calculated what the calculator says, when the user has typed a dose of their own
 * @param doseModifier for the way of the dose from here to the next page
 * @param lacksLock the owner is to be asked for, and the phone has nothing to ask for
 */
@Composable
internal fun BolusQuestionCard(
    question: BolusQuestion,
    now: Instant,
    unit: GlucoseUnit,
    calculated: Double?,
    onConfirm: () -> Unit,
    onApprove: () -> Unit,
    onBack: () -> Unit,
    doseModifier: Modifier = Modifier,
    lacksLock: Boolean = false,
) {
    val title = if (question is BolusQuestion.First) "Deliver this bolus?" else "Approve this bolus?"
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() } // and with it the keyboard
    BackHandler(onBack = { onBack() })
    Box(
        Modifier
            .fillMaxSize()
            .semantics { paneTitle = title }
            .background(Cx.colors.scrim)
            .pointerInput(Unit) { detectTapGestures { onBack() } }
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        CxDialogCard(
            title = title,
            modifier = Modifier.pointerInput(Unit) { detectTapGestures {} },
            icon = CxIcons.Drop,
            content = {
                DoseFigure(question.order.units, doseModifier)
                Spacer(Modifier.height(14.dp))
                // As high as what was there before, so that the dose does not move.
                var room by remember { mutableIntStateOf(0) }
                Swap(question) { q ->
                    when (q) {
                        is BolusQuestion.First -> Box(Modifier.onSizeChanged { room = it.height }) { Facts(q, unit, calculated) }
                        is BolusQuestion.Second ->
                            Box(Modifier.heightIn(min = with(LocalDensity.current) { room.toDp() }), contentAlignment = Alignment.Center) { SecondYes(q.asked, now) }
                    }
                }
            },
        ) {
            val wide = Modifier.fillMaxWidth()
            if (lacksLock) CxBanner(OwnerText.NO_LOCK, text = OwnerText.NO_LOCK_ON_PAGE, tone = CxTone.WARNING)
            Swap(question) { q ->
                when (q) {
                    is BolusQuestion.First -> when (q.permission) {
                        BolusPermission.Asking -> CxButton("Asking the pump", onClick = {}, enabled = false, busy = true, modifier = wide)
                        is BolusPermission.Granted -> CxButton("Deliver ${unitsWords(q.order.units)}", onClick = onConfirm, modifier = wide)
                        else -> {}
                    }
                    is BolusQuestion.Second -> SlowButton("Approve ${unitsWords(q.order.units)}", isAsked = q.asked != null, onApprove, wide)
                }
            }
            val trouble = (question as? BolusQuestion.First)?.permission?.trouble()
            CxButton("Go back", onClick = onBack, style = if (trouble == null) CxButtonStyle.TEXT else CxButtonStyle.TONAL, modifier = wide)
        }
    }
}

/** One question gives way to the other in the same place, quickly. What goes keeps its look until it is gone. */
@Composable
private fun Swap(question: BolusQuestion, content: @Composable (BolusQuestion) -> Unit) {
    AnimatedContent(
        targetState = question,
        contentKey = { it is BolusQuestion.First },
        transitionSpec = { (fadeIn(tween(170, delayMillis = 40)) togetherWith fadeOut(tween(90))) using SizeTransform(clip = false) { _, _ -> tween(170) } },
        contentAlignment = Alignment.Center,
        label = "question",
    ) { content(it) }
}

/** All figures are the frozen ones that will be sent. If the pump does not allow a bolus now, it says why. */
@Composable
private fun Facts(question: BolusQuestion.First, unit: GlucoseUnit, calculated: Double?) {
    val order = question.order
    val permission = question.permission
    val trouble = permission.trouble()
    val left = order.snapshot.cartridgeRemainingInsulin
    Column(Modifier.fillMaxWidth()) {
        order.parameters.carbsGrams?.takeIf { it > 0 }?.let { Fact("Carbs", "$it g") }
        order.glucose?.let {
            Fact(
                when (it) {
                    is BolusGlucose.ByHand -> "Glucose, typed by you"
                    is BolusGlucose.Sensor -> "Glucose, from the sensor"
                    is BolusGlucose.Earlier -> "Glucose, entered earlier"
                },
                "${GlucoseConverter.format(it.mgdl, unit)} ${unit.abbreviation}",
            )
        }
        Fact("Insulin on board", "${unitsText(InsulinUnit.from1000To1(order.snapshot.iob))} u")
        val warning = when {
            order.units > left -> "Only $left units are left in the cartridge."
            calculated != null && abs(calculated - order.units) >= 0.005 -> "You typed this dose. The calculator says ${unitsWords(calculated)}."
            else -> null
        }
        if (warning != null) {
            Spacer(Modifier.height(10.dp))
            CxBanner(warning, tone = CxTone.WARNING)
        }
        if (trouble != null) {
            Spacer(Modifier.height(10.dp))
            CxBanner(trouble.title, text = trouble.text, tone = if (permission == BolusPermission.Outdated) CxTone.WARNING else CxTone.DANGER)
        }
    }
}

/** What the second yes does, and how long it still counts. */
@Composable
private fun SecondYes(asked: BolusApproval?, now: Instant) {
    val left = asked?.secondsLeft(now)?.coerceAtLeast(0)
    val byItself = asked != null && asked.autoApproveSeconds > 0
    val of = if (asked == null) 1 else if (byItself) asked.autoApproveSeconds else asked.validSeconds
    val seconds = if (asked == null || left == null) null else if (byItself) (of - (asked.validSeconds - left)).coerceAtLeast(0) else left
    val c = Cx.colors
    val hurry = seconds != null && seconds <= 10
    val share by animateFloatAsState((seconds ?: of).toFloat() / of, tween(500, easing = LinearEasing), label = "left")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (byItself) "It goes ahead by itself unless you reject it." else "The pump starts as soon as you approve.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { if (seconds != null) contentDescription = if (byItself) "Goes ahead in $seconds seconds" else "Runs out in $seconds seconds" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(c.surfaceInput)) {
                Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (hurry) c.glucoseHigh else c.accent))
            }
            Text(
                if (seconds == null) "" else "$seconds s", style = MaterialTheme.typography.labelMedium.forValue("0"), color = if (hurry) c.glucoseHigh else c.textMuted,
                textAlign = TextAlign.End, modifier = Modifier.padding(start = 10.dp).widthIn(min = 30.dp),
            )
        }
    }
}

/**
 * Comes up right where another button has just been tapped, so it fills for a moment before it does anything. A double tap never answers
 * two questions.
 *
 * @param isAsked the question has been put, so an answer to it counts
 */
@Composable
private fun SlowButton(text: String, isAsked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val still = LocalInspectionMode.current
    val filled = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(isAsked) {
        val to = if (isAsked) 1f else 0.9f
        filled.animateTo(to, tween(((to - filled.value).coerceAtLeast(0f) * FILL_MILLIS).toInt(), easing = LinearEasing))
    }
    val c = Cx.colors
    val ready = isAsked && filled.value >= 1f
    val label: @Composable (Color) -> Unit = { color ->
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = color, textAlign = TextAlign.Center)
        }
    }
    Box(
        modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(c.accentSoft)
            .clickable(enabled = ready, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        label(c.onAccentSoft)
        // The same once more in the colours of a full button, as far as it is full.
        Box(
            Modifier.matchParentSize().clearAndSetSemantics {}
                .drawWithContent { clipRect(right = size.width * filled.value) { this@drawWithContent.drawContent() } }
                .background(c.accent),
            contentAlignment = Alignment.Center,
        ) { label(c.onAccent) }
    }
}

private const val FILL_MILLIS = 420

/** The time for a question that stands. It goes away when it has run out or was settled elsewhere. */
@Composable
internal fun rememberQuestionTime(asked: BolusApproval?): Instant {
    var now by remember(asked) { mutableStateOf(Instant.now()) }
    LaunchedEffect(asked) {
        while (asked != null) {
            delay(500)
            now = Instant.now()
            if (PhoneBolus.isApprovalOver(asked, now)) {
                if (PhoneBolus.approval === asked) PhoneBolus.approval = null
                break
            }
        }
    }
    return now
}

/** The bolus page asks about its own bolus itself. */
internal fun isAskedOnPage(asked: BolusApproval?): Boolean = asked != null && asked.isOwn && PhoneBolus.session.isOpen

/** The question about a bolus that does not come from the page, such as one from the watch. It runs out by itself. */
@Composable
fun BolusApprovalHost() {
    val asked = PhoneBolus.approval ?: return
    if (isAskedOnPage(asked)) return
    val now = rememberQuestionTime(asked)
    // One of this phone, whose page has gone meanwhile. The finger is asked for here as well.
    val check = rememberBolusOwnerCheck().takeUnless { asked.fromWatch }
    val scope = rememberCoroutineScope()
    val owner = remember { OwnerQuestion(scope) }
    LifecycleStateObserver(onStop = { owner.close() }) {}
    LaunchedEffect(asked, LocalConfiguration.current.orientation) { owner.close() }
    BolusApprovalDialog(
        asked, now, lacksLock = owner.lacksLock,
        onYes = { owner.ask(check, ownerTitle(asked.units)) { if (PhoneBolus.approval === asked) PhoneBolus.answerApproval(true) } },
        onNo = { owner.close(); PhoneBolus.answerApproval(false) },
    )
}

@Composable
internal fun BolusApprovalDialog(asked: BolusApproval, now: Instant, onYes: () -> Unit, onNo: () -> Unit, lacksLock: Boolean = false) {
    CxDialog(
        onDismissRequest = {},
        dismissible = false,
        title = if (asked.fromWatch) "Bolus from your watch" else "Approve this bolus?",
        icon = if (asked.fromWatch) Icons.Rounded.Watch else CxIcons.Drop,
        content = {
            DoseFigure(asked.units)
            Spacer(Modifier.height(10.dp))
            SecondYes(asked, now)
        },
    ) {
        if (lacksLock) CxBanner(OwnerText.NO_LOCK, text = OwnerText.NO_LOCK_ON_PAGE, tone = CxTone.WARNING)
        CxButton("Approve ${unitsWords(asked.units)}", onClick = onYes, modifier = Modifier.fillMaxWidth())
        CxButton("Reject", onClick = onNo, style = CxButtonStyle.DANGER_SOFT, modifier = Modifier.fillMaxWidth())
    }
}
