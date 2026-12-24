package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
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
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.trouble
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.design.forValue
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import kotlinx.coroutines.delay
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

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

/** On one line, and with the value under its label where the text is too large for that. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Fact(label: String, value: String) {
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted, modifier = Modifier.padding(end = 12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium.forValue(value), color = Cx.colors.text)
    }
}

/**
 * The question about a bolus of this app: the dose, what it is made of, and the one button that gives it. It works once the pump has
 * said that it allows a bolus now.
 *
 * It lies in the window of the page and not in one of its own, so that it can turn into the page that follows the bolus. So it has
 * to keep fingers and TalkBack away from the form below by itself.
 *
 * It comes up under a finger that has just tapped "Review", and that finger may tap twice. So for [NEW_FOR_MS] it takes no touch at all, and
 * "Deliver" none for as long after it has appeared.
 *
 * @param calculated what the calculator says, when the user has typed a dose of their own
 * @param reviewButton where the button is that has brought it up. "Deliver" keeps out of its place.
 * @param doseModifier for the way of the dose from here to the next page
 * @param lacksLock the owner is to be asked for, and the phone has nothing to ask for
 */
@Composable
internal fun BolusQuestionCard(
    order: BolusOrder,
    permission: BolusPermission,
    unit: GlucoseUnit,
    calculated: Double?,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    doseModifier: Modifier = Modifier,
    lacksLock: Boolean = false,
    reviewButton: Rect? = null,
) {
    val title = "Deliver this bolus?"
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() } // and with it the keyboard
    BackHandler(onBack = onBack)
    val isNew = !rememberAfterAMoment()
    val back by rememberUpdatedState { if (!isNew) onBack() }
    Box(
        Modifier
            .fillMaxSize()
            .semantics { paneTitle = title }
            .background(Cx.colors.scrim)
            .pointerInput(Unit) { detectTapGestures { back() } }
            // The keyboard is on its way out. The card does not run after it.
            .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime)),
    ) {
        CxDialogCard(
            title = title,
            modifier = Modifier.centredAwayFrom(reviewButton).pointerInput(Unit) { detectTapGestures {} },
            icon = CxIcons.Drop,
            content = {
                DoseFigure(order.units, doseModifier)
                Spacer(Modifier.height(14.dp))
                Facts(order, permission, unit, calculated)
            },
        ) {
            val wide = Modifier.fillMaxWidth()
            if (lacksLock) CxBanner(OwnerText.NO_LOCK, text = OwnerText.NO_LOCK_ON_PAGE, tone = CxTone.WARNING)
            when (permission) {
                BolusPermission.Asking -> CxButton("Asking the pump", onClick = {}, enabled = false, busy = true, modifier = wide.isDeliver())
                is BolusPermission.Granted -> SlowButton("Deliver ${unitsWords(order.units)}", onConfirm, wide.isDeliver())
                else -> {}
            }
            CxButton("Go back", onClick = { back() }, style = if (permission.trouble() == null) CxButtonStyle.TEXT else CxButtonStyle.TONAL, modifier = wide)
        }
    }
}

/** How long something that has just come up takes no touch. It is counted, not animated: with animations switched off it is as long. */
internal const val NEW_FOR_MS = 500L

/** False when it is first drawn, true from [NEW_FOR_MS] on. */
@Composable
private fun rememberAfterAMoment(): Boolean {
    val inPicture = LocalInspectionMode.current
    var isAfter by remember { mutableStateOf(inPicture) }
    LaunchedEffect(Unit) {
        delay(NEW_FOR_MS)
        isAfter = true
    }
    return isAfter
}

private val DeliverTop = HorizontalAlignmentLine(::minOf)
private val DeliverBottom = HorizontalAlignmentLine(::maxOf)

/** Tells [centredAwayFrom] where the button is. */
private fun Modifier.isDeliver() = layout { measurable, constraints ->
    val button = measurable.measure(constraints)
    layout(button.width, button.height, mapOf(DeliverTop to 0, DeliverBottom to button.height)) { button.place(0, 0) }
}

/**
 * In the middle, unless the button that gives the bolus would come to lie where [taken] is, the button that was tapped just before. Then
 * as far above it as it takes, or below it. When there is no room for either it stays in the middle.
 */
private fun Modifier.centredAwayFrom(taken: Rect?) = layout { measurable, constraints ->
    val card = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val height = constraints.maxHeight
    layout(constraints.maxWidth, height) {
        val middle = (height - card.height) / 2
        val top = card[DeliverTop]
        val bottom = card[DeliverBottom]
        val origin = coordinates?.positionInRoot()?.y
        var y = middle
        if (taken != null && origin != null && top != AlignmentLine.Unspecified) {
            val gap = 8.dp.roundToPx()
            val from = (taken.top - origin).toInt() - gap
            val to = (taken.bottom - origin).roundToInt() + gap
            if (middle + top < to && middle + bottom > from) {
                // The card has empty room around it, and may give most of that up.
                val spare = 24.dp.roundToPx()
                val above = from - bottom
                val below = to - top
                y = if (above >= -spare) above else if (below + card.height <= height + spare) below else middle
            }
        }
        card.place((constraints.maxWidth - card.width) / 2, y)
    }
}

/** All figures are the frozen ones that will be sent. If the pump does not allow a bolus now, it says why. */
@Composable
private fun Facts(order: BolusOrder, permission: BolusPermission, unit: GlucoseUnit, calculated: Double?) {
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

/** What the yes does, and how long it still counts. */
@Composable
private fun ApprovalTime(asked: BolusApproval, now: Instant) {
    val left = asked.secondsLeft(now).coerceAtLeast(0)
    val byItself = asked.autoApproveSeconds > 0
    val of = if (byItself) asked.autoApproveSeconds else asked.validSeconds
    val seconds = if (byItself) (of - (asked.validSeconds - left)).coerceAtLeast(0) else left
    val c = Cx.colors
    val hurry = seconds <= 10
    val share by animateFloatAsState(seconds.toFloat() / of, tween(500, easing = LinearEasing), label = "left")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            if (byItself) "It goes ahead by itself unless you reject it." else "The pump starts as soon as you approve.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = if (byItself) "Goes ahead in $seconds seconds" else "Runs out in $seconds seconds" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(c.surfaceInput)) {
                Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(if (hurry) c.glucoseHigh else c.accent))
            }
            Text(
                "$seconds s", style = MaterialTheme.typography.labelMedium.forValue("0"), color = if (hurry) c.glucoseHigh else c.textMuted,
                textAlign = TextAlign.End, modifier = Modifier.padding(start = 10.dp).widthIn(min = 30.dp),
            )
        }
    }
}

/** Fills for a moment before it does anything, so that a double tap on what was there before does not reach it. */
@Composable
private fun SlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val still = LocalInspectionMode.current
    val filled = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { filled.animateTo(1f, tween(NEW_FOR_MS.toInt(), easing = LinearEasing)) }
    val ready = rememberAfterAMoment()
    val c = Cx.colors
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
            // Not "clickable, but not yet enabled": that would take a finger that came down too early and goes up in time.
            .then(
                if (ready) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.semantics(mergeDescendants = true) { role = Role.Button; disabled() }
            ),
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

/** The time for a question that stands. It goes away when it has run out or was settled elsewhere. */
@Composable
private fun rememberQuestionTime(asked: BolusApproval): Instant {
    var now by remember(asked) { mutableStateOf(Instant.now()) }
    LaunchedEffect(asked) {
        while (true) {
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

/**
 * The question about a bolus that nobody has said yes to on the bolus page, such as one from the watch. It runs out by itself. The page asks
 * about its own bolus itself, and that never comes here.
 */
@Composable
fun BolusApprovalHost() {
    val asked = PhoneBolus.approval ?: return
    val now = rememberQuestionTime(asked)
    // Not from the watch, so the finger is asked for here as well.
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
            ApprovalTime(asked, now)
        },
    ) {
        if (lacksLock) CxBanner(OwnerText.NO_LOCK, text = OwnerText.NO_LOCK_ON_PAGE, tone = CxTone.WARNING)
        CxButton("Approve ${unitsWords(asked.units)}", onClick = onYes, modifier = Modifier.fillMaxWidth())
        CxButton("Reject", onClick = onNo, style = CxButtonStyle.DANGER_SOFT, modifier = Modifier.fillMaxWidth())
    }
}
