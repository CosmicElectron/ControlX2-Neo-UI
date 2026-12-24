package com.jwoglom.controlx2.presentation.ui.bolus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.FitWidth
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.edgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxSwitchRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isLargeScreen
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.WatchBolusBridge
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusPlan
import com.jwoglom.controlx2.shared.bolus.BolusProblem
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.bolus.bolusLines
import com.jwoglom.controlx2.shared.bolus.bolusNote
import com.jwoglom.controlx2.shared.bolus.signedUnits
import com.jwoglom.controlx2.shared.bolus.title
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import java.time.Instant

/** Which number is to be chosen on a wheel. */
enum class BolusNumber { DOSE, CARBS, GLUCOSE }

/** A size that belongs to the screen and not to the reading size chosen in the settings: for figures that are huge anyway. */
@Composable
private fun Dp.fixed(): TextUnit = with(LocalDensity.current) { this@fixed.toSp() }

/** The dose, as large as the screen allows, with a small quiet unit. */
@Composable
internal fun DoseFigure(text: String, size: Dp, color: Color, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            append(text)
            withStyle(SpanStyle(fontSize = (size * 0.38f).fixed(), fontWeight = FontWeight.Medium, color = Wx.colors.textMuted, letterSpacing = 0.sp)) { append(" u") }
        },
        style = WxNumbers.Hero.copy(fontSize = size.fixed(), lineHeight = size.fixed()),
        color = color, maxLines = 1, softWrap = false,
        // Digits have no descenders, so the line is made lower than the type asks for.
        modifier = modifier.height(size * 0.88f).wrapContentHeight(unbounded = true),
    )
}

/**
 * Carbs and glucose in, dose out. The first view has all of it: the dose in the middle, what it is made from below, and
 * the one button. Scrolling down shows how it adds up.
 */
@Composable
internal fun BolusForm(bridge: WatchBolusBridge, link: PumpLink, gate: BolusGate, onChoose: (BolusNumber) -> Unit) {
    val ds = LocalDataStore.current
    intervalOf(5) // keeps the ages right, and re-reads what is too old to count
    val now = bridge.now()
    val chosenUnit by ds.glucoseUnitPreference.observeAsState()
    val unit = chosenUnit ?: GlucoseUnit.MGDL
    val readingAt by ds.cgmReadingTime.observeAsState()
    val reading by ds.cgmReading.observeAsState()

    val session = bridge.session
    val plan = bridge.plan(unit, gate)
    val snapshot = session.answers.snapshot
    val problem = if (plan != null) plan.problem else gate.problemWithoutPlan()

    val row = Modifier.padding(horizontal = screenSize() * 0.055f)
    WxList(contentPadding = PaddingValues(bottom = 44.dp), quietMark = true) {
        item {
            Box(Modifier.fillMaxWidth().height(screenSize())) {
                FirstView(
                    plan, problem, doseLine(plan, problem, snapshot, link, session.flow.change),
                    carbs = carbsCell(session.input.carbs.toIntOrNull()),
                    glucose = glucoseCell(plan?.glucose, chosenUnit, readingAt?.takeIf { reading == plan?.glucose?.mgdl }, now, asking = plan == null),
                    glucoseColor = plan?.glucose?.takeIf { gate.connected }?.let { Wx.colors.glucose(GlucoseRange.of(it.mgdl, unit)) },
                    onChoose = onChoose,
                )
                WxEdgeButton(
                    // It only opens the question. The button in the question says "Deliver" and gives the insulin.
                    if (plan == null || plan.units <= 0.0) "Review" else "Review ${unitsText(plan.units)} u",
                    onClick = { session.deliver(plan) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enabled = problem == null,
                    textStyle = if (isSmallScreen()) WxType.Label else null,
                )
            }
        }
        // The whole sentence, for a reason the first view has only a few words for.
        if (problem != null && problem != BolusProblem.WAITING_FOR_PUMP && problem != BolusProblem.NOTHING_ENTERED) item {
            Explanation(problem.words(snapshot, unit, plan), WxTone.WARNING)
        }
        if (plan != null && snapshot != null) {
            howItAddsUp(plan, snapshot, unit, row, onCalculated = { bridge.setUnits("") }) { kind, use -> session.useCorrection(kind, use) }
        } else item { Explanation("How the dose adds up is shown here once the pump has answered.", WxTone.NEUTRAL) }
    }
}

@Composable
private fun FirstView(
    plan: BolusPlan?, problem: BolusProblem?, line: Words, carbs: Cell, glucose: Cell, glucoseColor: Color?, onChoose: (BolusNumber) -> Unit,
) {
    val c = Wx.colors
    val size = screenSize()
    val small = isSmallScreen()
    val large = isLargeScreen()
    val dose = plan?.units
    CapFontScale(if (small) 1f else 1.12f) {
        Column(
            Modifier.fillMaxWidth().height(size - edgeButtonHeight()).padding(top = if (small) 20.dp else 25.dp, bottom = if (large) 11.dp else 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClickLabel = "Choose the dose", role = Role.Button) { onChoose(BolusNumber.DOSE) }
                    .padding(horizontal = 16.dp)
                    .clearAndSetSemantics {
                        contentDescription = "Dose ${dose?.let(::unitsWords) ?: "unknown"}, ${line.text}"
                        liveRegion = LiveRegionMode.Polite
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                DoseFigure(
                    dose?.let(::unitsText) ?: "--", size * if (small) 0.245f else 0.25f,
                    color = when {
                        dose == null || dose == 0.0 || problem == BolusProblem.NOT_CONNECTED -> c.textMuted
                        problem == BolusProblem.TOO_LARGE -> c.danger
                        else -> c.text
                    },
                )
                Row(Modifier.padding(top = if (small) 0.dp else 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        line.text, style = if (small) WxType.Note else WxType.Body, maxLines = 1,
                        color = if (line.tone == WxTone.WARNING) WxTone.WARNING.strong else c.textSecondary,
                    )
                    // The dose can be chosen by hand as well, and nothing else tells.
                    if (line.tone == WxTone.NEUTRAL && plan != null) Icon(Icons.Rounded.Edit, null, tint = c.textMuted, modifier = Modifier.size(12.dp))
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.padding(horizontal = if (small) 9.dp else 17.dp), horizontalArrangement = Arrangement.spacedBy(if (small) 4.dp else 5.dp)) {
                NumberCell(carbs, if (carbs.value == "0" || problem == BolusProblem.NOT_CONNECTED) c.textMuted else c.carbs, "Choose the carbs", Modifier.weight(1f)) { onChoose(BolusNumber.CARBS) }
                NumberCell(glucose, glucoseColor ?: c.textMuted, "Choose the glucose", Modifier.weight(1f)) { onChoose(BolusNumber.GLUCOSE) }
            }
        }
    }
}

@Composable
private fun NumberCell(cell: Cell, color: Color, clickLabel: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Wx.colors
    val small = isSmallScreen()
    Column(
        modifier
            .height(if (small) 50.dp else if (isLargeScreen()) 58.dp else 54.dp)
            .clip(RoundedCornerShape(if (small) 18.dp else 22.dp))
            .background(c.surface)
            .clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            buildAnnotatedString {
                append(cell.value)
                cell.unit?.let { withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.textMuted, letterSpacing = 0.sp)) { append(" $it") } }
            },
            style = if (small) WxNumbers.Large.copy(fontSize = 19.sp, lineHeight = 21.sp) else WxNumbers.Large,
            color = color, maxLines = 1,
        )
        val room = (screenSize() - if (small) 22.dp else 39.dp) / 2 - 8.dp
        FitWidth(AnnotatedString(cell.about), WxType.Note, room) {
            Text(
                cell.about, style = WxType.Note, maxLines = 1, softWrap = false,
                color = if (cell.tone == WxTone.WARNING) WxTone.WARNING.strong else c.textSecondary,
            )
        }
    }
}

@Composable
private fun Explanation(text: String, tone: WxTone) {
    Text(
        text, style = WxType.Body.balanced(), color = if (tone == WxTone.WARNING) tone.strong else Wx.colors.textSecondary, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = screenSize() * 0.12f, vertical = 6.dp),
    )
}

/** Where the calculated dose comes from. What is shown but not part of the dose stands back. */
private fun ScalingLazyListScope.howItAddsUp(
    plan: BolusPlan, snapshot: BolusCalcDataSnapshotResponse, unit: GlucoseUnit, row: Modifier,
    onCalculated: () -> Unit, onCorrection: (CorrectionKind, Boolean) -> Unit,
) {
    if (plan.isTyped) item {
        WxRow("Use calculated", row, Icons.Rounded.Undo, unitsText(plan.calculated.total), "u", tone = WxTone.ACCENT, clickLabel = "Use the calculated dose", onClick = onCalculated)
    }
    val lines = bolusLines(plan, snapshot, unit)
    if (lines.isNotEmpty()) item { WxGroupTitle(if (plan.isTyped) "The calculator, not used" else "How it adds up", Modifier.padding(horizontal = 8.dp)) }
    for (line in lines) item {
        val (icon, tone) = when (line.label) {
            "Carbs" -> Icons.Rounded.Restaurant to WxTone.CARBS
            "Glucose" -> Icons.Rounded.Sensors to WxTone.ACCENT
            else -> Icons.Rounded.WaterDrop to WxTone.ACCENT
        }
        WxRow(
            line.label, row, icon, if (line.counts) signedUnits(line.units) else "Not used", if (line.counts) "u" else null,
            line.detail.replace(" g", "\u00A0g").replace("1 u", "1\u00A0u"), tone, dimmed = !line.counts || plan.isTyped,
        )
    }
    if (lines.count { it.counts } > 1) item {
        WxRow("Together", row, WxIcons.Drop, unitsText(plan.calculated.total), "u", tone = WxTone.ACCENT, dimmed = plan.isTyped)
    }
    plan.correction?.let { correction ->
        item {
            WxSwitchRow(
                correction.kind.title(), !correction.declined, { onCorrection(correction.kind, it) }, row,
                note = when {
                    correction.declined -> "Left out"
                    correction.kind == CorrectionKind.NONE_AT_ALL -> "Too far below target for these carbs"
                    else -> "${signedUnits(correction.units)} u"
                },
            )
        }
    }
    bolusNote(plan, snapshot)?.let { item { Explanation(it, if (plan.correction?.declined == true) WxTone.WARNING else WxTone.NEUTRAL) } }
}
