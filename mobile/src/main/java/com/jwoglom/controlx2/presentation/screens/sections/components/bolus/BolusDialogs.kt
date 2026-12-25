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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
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
import com.jwoglom.controlx2.presentation.design.isLowAndWide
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
import com.jwoglom.controlx2.shared.bolus.OTHER_INSULIN_GIVEN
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
 * @param reviewButton where the button is that has brought it up. "Deliver" keeps out of its place, see [placeOfQuestion].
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
    /** How often other insulin was given since the card came up. */
    otherInsulin: Int = 0,
    /** The sheet for the finger lies over the card, or is on its way out. Something new on the card takes the sheet away. */
    isUnderSheet: Boolean = false,
    /** [OwnerQuestion.takenAway]. "Deliver" is new again when a sheet has gone, also where nothing on the card is new: the phone was turned. */
    sheetsTaken: Int = 0,
) {
    val title = "Deliver this bolus?"
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() } // and with it the keyboard
    BackHandler(onBack = onBack)
    val isNew = !rememberAfterAMoment()
    val goBack by rememberUpdatedState { if (!isNew) onBack() }
    val places = remember { QuestionPlaces() }
    val isLow = isLowAndWide()
    Box(
        Modifier
            .fillMaxSize()
            .semantics { paneTitle = title }
            .background(Cx.colors.scrim)
            .pointerInput(Unit) { detectTapGestures { goBack() } }
            // The keyboard is on its way out. The card does not run after it.
            .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets.ime)),
    ) {
        CxDialogCard(
            title = title,
            modifier = Modifier.placedAwayFrom(reviewButton, places, spare = if (isLow) 6.dp else 24.dp).pointerInput(Unit) { detectTapGestures {} },
            icon = CxIcons.Drop,
            content = {
                DoseFigure(order.units, doseModifier)
                Spacer(Modifier.height(if (isLow) 4.dp else 14.dp))
                Facts(order, unit)
                if (!isLow) Warnings(order, permission, calculated, otherInsulin > 0, Modifier.padding(top = 10.dp))
            },
        ) {
            val wide = Modifier.fillMaxWidth()
            // Under the facts they would be out of sight there.
            if (isLow) Warnings(order, permission, calculated, otherInsulin > 0)
            if (lacksLock) CxBanner(OwnerText.NO_LOCK, text = OwnerText.NO_LOCK_ON_PAGE, tone = CxTone.WARNING)
            val back: @Composable () -> Unit = {
                CxButton("Go back", onClick = { goBack() }, style = if (permission.trouble() == null) CxButtonStyle.TEXT else CxButtonStyle.TONAL, modifier = wide)
            }
            when (permission) {
                BolusPermission.Asking -> DeliverAndBack(places, { CxButton("Asking the pump", onClick = {}, enabled = false, busy = true, modifier = wide) }, back)
                // Something new stands on the card, or a question about a bolus of the watch lay over it until now. So a finger that was on its way does not count.
                is BolusPermission.Granted -> DeliverAndBack(places, { key(otherInsulin, PhoneBolus.approval, sheetsTaken) {
                    SlowButton("Deliver ${unitsWords(order.units)}", onConfirm, wide, newFor = if (isUnderSheet) NEW_AFTER_SHEET_MS else NEW_FOR_MS)
                } }, back)
                else -> back()
            }
        }
    }
}

/** How long something that has just come up takes no touch. It is counted, not animated: with animations switched off it is as long. */
internal const val NEW_FOR_MS = 500L

/** The same for what lay under Android's sheet for the finger, when the sheet has gone by itself. It needs some tenths of a second to be out of sight. */
internal const val NEW_AFTER_SHEET_MS = 1000L

/** A sheet for the finger was taken away just now and may still be in sight, on this page or another one. */
@Composable
internal fun rememberIsSheetGoing(): Boolean {
    val times = OwnerQuestion.takenAway
    var gone by remember { mutableIntStateOf(times) }
    LaunchedEffect(times) {
        delay(NEW_AFTER_SHEET_MS)
        gone = times
    }
    return gone != times
}

/** False when it is first drawn, true from [ms] on. */
@Composable
internal fun rememberAfterAMoment(ms: Long = NEW_FOR_MS): Boolean {
    val inPicture = LocalInspectionMode.current
    var isAfter by remember { mutableStateOf(inPicture) }
    LaunchedEffect(Unit) {
        delay(ms)
        isAfter = true
    }
    return isAfter
}

/** All figures are the frozen ones that will be sent. */
@Composable
private fun Facts(order: BolusOrder, unit: GlucoseUnit) {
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
    }
}

/** What to know about this dose before the yes. If the pump does not allow a bolus now, it says why. Usually nothing. */
@Composable
private fun Warnings(order: BolusOrder, permission: BolusPermission, calculated: Double?, otherInsulin: Boolean, modifier: Modifier = Modifier) {
    val trouble = permission.trouble()
    val left = order.snapshot.cartridgeRemainingInsulin
    val warning = when {
        order.units > left -> "Only $left units are left in the cartridge."
        calculated != null && abs(calculated - order.units) >= 0.005 -> "You typed this dose. The calculator says ${unitsWords(calculated)}."
        else -> null
    }
    if (warning == null && trouble == null && !otherInsulin) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (otherInsulin) CxBanner(OTHER_INSULIN_GIVEN, tone = CxTone.WARNING, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
        if (warning != null) CxBanner(warning, tone = CxTone.WARNING)
        if (trouble != null) CxBanner(trouble.title, text = trouble.text, tone = CxTone.DANGER)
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

/** Fills for a moment before it does anything, so that a double tap on what was there before does not reach it. What [newFor] was at first counts. */
@Composable
private fun SlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, newFor: Long = NEW_FOR_MS) {
    val still = LocalInspectionMode.current
    val filled = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { filled.animateTo(1f, tween(newFor.toInt(), easing = LinearEasing)) }
    val ready = rememberAfterAMoment(newFor)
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
    val isSheetGoing = rememberIsSheetGoing()
    val asked = PhoneBolus.approval ?: return
    val now = rememberQuestionTime(asked)
    // Not from the watch, so the finger is asked for here as well.
    val check = rememberBolusOwnerCheck().takeUnless { asked.fromWatch }
    val scope = rememberCoroutineScope()
    val owner = remember { OwnerQuestion(scope) }
    LifecycleStateObserver(onStop = { owner.close() }) {}
    LaunchedEffect(asked, LocalConfiguration.current.orientation) { owner.close() }
    BolusApprovalDialog(
        asked, now, lacksLock = owner.lacksLock, isUnderSheet = isSheetGoing,
        onYes = { owner.ask(check, ownerTitle(asked.units)) { if (PhoneBolus.approval === asked) PhoneBolus.answerApproval(true) } },
        onNo = { owner.close(); PhoneBolus.answerApproval(false) },
    )
}

@Composable
internal fun BolusApprovalDialog(asked: BolusApproval, now: Instant, onYes: () -> Unit, onNo: () -> Unit, lacksLock: Boolean = false, isUnderSheet: Boolean = false) {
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
        // It comes up over whatever the user is doing, "Deliver" for another bolus too. A second one that takes its place is new again, and so is one
        // that lay under the sheet for the finger, its own or that of the bolus page.
        key(asked, OwnerQuestion.takenAway) {
            SlowButton("Approve ${unitsWords(asked.units)}", onYes, Modifier.fillMaxWidth(), newFor = if (isUnderSheet) NEW_AFTER_SHEET_MS else NEW_FOR_MS)
        }
        CxButton("Reject", onClick = onNo, style = CxButtonStyle.DANGER_SOFT, modifier = Modifier.fillMaxWidth())
    }
}
