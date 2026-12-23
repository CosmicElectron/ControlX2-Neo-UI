package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.design.forValue
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.order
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
internal fun ColumnScope.DoseFigure(units: Double) {
    Text(
        buildAnnotatedString {
            append(unitsText(units))
            withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Medium, color = Cx.colors.textMuted)) { append(" units") }
        },
        style = CxNumbers.Dose,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    )
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium.forValue(value), color = Cx.colors.text)
    }
}

/**
 * Both questions about a bolus of this app, on one card: is this the bolus, and then the second yes. The dose stands still
 * between them, and only the words and the button under it change. "Go back" leads back to the form from either.
 *
 * @param asked the second question, once it stands
 * @param calculated what the calculator says, when the user has typed a dose of their own
 */
@Composable
internal fun BolusQuestionCard(
    stage: BolusStage,
    asked: BolusApproval?,
    now: Instant,
    unit: GlucoseUnit,
    calculated: Double?,
    onConfirm: () -> Unit,
    onApprove: () -> Unit,
    onBack: () -> Unit,
) {
    val order = stage.order() ?: return
    val trouble = (stage as? BolusStage.Confirming)?.permission?.trouble()
    CxDialog(
        onDismissRequest = onBack,
        title = if (asked == null) "Deliver this bolus?" else "Approve this bolus?",
        icon = CxIcons.Drop,
        content = {
            DoseFigure(order.units)
            Spacer(Modifier.height(14.dp))
            // As high as what was there before, so that the dose does not move.
            var room by remember { mutableIntStateOf(0) }
            Swap(asked) { second ->
                if (second == null) Box(Modifier.onSizeChanged { room = it.height }) { Facts(stage, order, unit, calculated) }
                else Box(Modifier.heightIn(min = with(LocalDensity.current) { room.toDp() }), contentAlignment = Alignment.Center) { SecondYes(second, now) }
            }
        },
    ) {
        val wide = Modifier.fillMaxWidth()
        Swap(asked) { second ->
            val permission = (stage as? BolusStage.Confirming)?.permission
            when {
                second != null -> SlowButton("Approve ${unitsWords(order.units)}", onApprove, wide)
                permission == BolusPermission.Asking -> CxButton("Asking the pump", onClick = {}, enabled = false, busy = true, modifier = wide)
                permission is BolusPermission.Granted -> CxButton("Deliver ${unitsWords(order.units)}", onClick = onConfirm, modifier = wide)
            }
        }
        CxButton("Go back", onClick = onBack, style = if (trouble == null) CxButtonStyle.TEXT else CxButtonStyle.TONAL, modifier = wide)
    }
}

/** One thing gives way to the other in the same place, quickly. */
@Composable
private fun Swap(asked: BolusApproval?, content: @Composable (BolusApproval?) -> Unit) {
    AnimatedContent(
        targetState = asked,
        contentKey = { it != null },
        transitionSpec = { (fadeIn(tween(170, delayMillis = 60)) togetherWith fadeOut(tween(90))) using SizeTransform(clip = false) { _, _ -> tween(170) } },
        contentAlignment = Alignment.Center,
        label = "question",
    ) { content(it) }
}

/** All figures are the frozen ones that will be sent. If the pump does not allow a bolus now, it says why. */
@Composable
private fun Facts(stage: BolusStage, order: BolusOrder, unit: GlucoseUnit, calculated: Double?) {
    val permission = (stage as? BolusStage.Confirming)?.permission
    val trouble = permission?.trouble()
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
private fun SecondYes(asked: BolusApproval, now: Instant) {
    val left = asked.secondsLeft(now).coerceAtLeast(0)
    val byItself = asked.autoApproveSeconds > 0
    val seconds = if (byItself) (asked.autoApproveSeconds - (asked.validSeconds - left)).coerceAtLeast(0) else left
    val of = if (byItself) asked.autoApproveSeconds else asked.validSeconds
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
                "$seconds s", style = MaterialTheme.typography.labelMedium.forValue("$seconds"), color = if (hurry) c.glucoseHigh else c.textMuted,
                textAlign = TextAlign.End, modifier = Modifier.padding(start = 10.dp).widthIn(min = 30.dp),
            )
        }
    }
}

/**
 * Comes up right where another button has just been tapped, so it takes half a second to fill before it does anything. A double tap
 * never answers two questions.
 */
@Composable
private fun SlowButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val still = LocalInspectionMode.current
    val filled = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { filled.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }
    val c = Cx.colors
    val ready = filled.value >= 1f
    Box(
        modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(c.accentSoft)
            .drawBehind { drawRect(c.accent, size = Size(size.width * filled.value, size.height)) }
            .clickable(enabled = ready, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (filled.value > 0.55f) c.onAccent else c.onAccentSoft, textAlign = TextAlign.Center)
    }
}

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
    BolusApprovalDialog(asked, now, onYes = { PhoneBolus.answerApproval(true) }, onNo = { PhoneBolus.answerApproval(false) })
}

@Composable
internal fun BolusApprovalDialog(asked: BolusApproval, now: Instant, onYes: () -> Unit, onNo: () -> Unit) {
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
        CxButton("Approve ${unitsWords(asked.units)}", onClick = onYes, modifier = Modifier.fillMaxWidth())
        CxButton("Reject", onClick = onNo, style = CxButtonStyle.DANGER_SOFT, modifier = Modifier.fillMaxWidth())
    }
}
