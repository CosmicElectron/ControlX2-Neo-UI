package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import java.time.Instant
import com.jwoglom.controlx2.shared.pump.durationWords
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.pump.changedRate

// The parts of the temp rate screen.

private val QuickPercents = listOf(50, 80, 120, 150)
private val QuickMinutes = listOf(30, 60, 120, 240)

/** From here on, four things no longer fit side by side. */
internal const val LARGE_FONT = 1.3f

/** How much: a percentage of the profile's rate, or units per hour that are turned into one. */
@Composable
internal fun AmountCard(input: TempRateInput, check: TempRateCheck, profileRate: Long?, onChange: (TempRateInput) -> Unit) {
    val focus = LocalFocusManager.current
    val next = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) })
    // Without the profile's rate, units cannot be turned into the percentage the pump wants, so that way is not offered.
    val unitsPossible = profileRate != null && profileRate > 0
    val byUnits = input.mode == TempRateMode.UNITS
    val largeFont = LocalDensity.current.fontScale > LARGE_FONT

    CxCard {
        Text("How much", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        if (unitsPossible || byUnits) {
            CxSegmented(
                options = TempRateMode.values().toList(),
                selected = input.mode,
                onSelect = { onChange(input.copy(mode = it)) },
                label = { if (it == TempRateMode.UNITS && largeFont) "u/h" else it.label },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
        }
        if (byUnits) {
            CxNumberField(
                label = "New basal rate",
                value = input.units,
                onValueChange = { onChange(input.copy(units = it)) },
                unit = "u/h",
                decimals = 2,
                placeholder = "\u2013",
                textStyle = CxNumbers.Dose,
                isError = check.amountError != null,
                hint = check.amountError ?: listOfNotNull(
                    profileRate?.let { "Your profile's rate is ${twoDecimalPlaces1000Unit(it)} u/h." },
                    check.percent?.let { "This is $it % of it." },
                ).joinToString(" ").glued(),
                imeAction = ImeAction.Next,
                keyboardActions = next,
            )
        } else {
            CxNumberField(
                label = "Share of your profile's rate",
                value = input.percent,
                onValueChange = { onChange(input.copy(percent = it)) },
                unit = "%",
                placeholder = "\u2013",
                textStyle = CxNumbers.Dose,
                isError = check.amountError != null,
                hint = check.amountError,
                imeAction = ImeAction.Next,
                keyboardActions = next,
            )
            Spacer(Modifier.height(10.dp))
            QuickChoices(QuickPercents, selected = check.percent, label = { "$it %" }) {
                focus.clearFocus()
                onChange(input.copy(percent = "$it"))
            }
        }
    }
}

/** How long, up to three days. */
@Composable
internal fun TimeCard(input: TempRateInput, check: TempRateCheck, onChange: (TempRateInput) -> Unit, onDone: () -> Unit) {
    val focus = LocalFocusManager.current
    CxCard {
        Text("How long", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CxNumberField(
                label = "Hours",
                value = input.hours,
                onValueChange = { onChange(input.copy(hours = it)) },
                placeholder = "\u2013",
                isError = check.timeError != null,
                imeAction = ImeAction.Next,
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
                modifier = Modifier.weight(1f),
            )
            CxNumberField(
                label = "Minutes",
                value = input.minutes,
                onValueChange = { onChange(input.copy(minutes = it)) },
                placeholder = "\u2013",
                isError = check.timeError != null,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            check.timeError ?: "From 15 minutes to 72 hours.",
            style = MaterialTheme.typography.bodySmall,
            color = if (check.timeError != null) Cx.colors.danger else Cx.colors.textMuted,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp),
        )
        Spacer(Modifier.height(10.dp))
        QuickChoices(QuickMinutes, selected = check.minutes, label = { durationWords(it.toLong()) }) {
            focus.clearFocus()
            onChange(input.copy(hours = "${it / 60}", minutes = "${it % 60}"))
        }
    }
}

@Composable
private fun QuickChoices(choices: List<Int>, selected: Int?, label: (Int) -> String, onPick: (Int) -> Unit) {
    // Four in a row, or two and two when the letters are large.
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.chunked(if (LocalDensity.current.fontScale > LARGE_FONT) 2 else 4).forEach { QuickRow(it, selected, label, onPick) }
    }
}

@Composable
private fun QuickRow(choices: List<Int>, selected: Int?, label: (Int) -> String, onPick: (Int) -> Unit) {
    val c = Cx.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { choice ->
            val on = choice == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(CxSpace.InnerShape)
                    .background(if (on) c.accentSoft else c.surfaceInput)
                    .border(1.5.dp, if (on) c.accent else Color.Transparent, CxSpace.InnerShape)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(choice) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(choice),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) c.onAccentSoft else c.text,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** What it comes to, right above the button. */
@Composable
internal fun MeaningLine(meaning: TempRateMeaning, zero: Boolean, modifier: Modifier = Modifier) {
    val c = Cx.colors
    Column(
        modifier.fillMaxWidth().padding(bottom = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (meaning.figures != null) Text(meaning.figures.glued(), style = CxNumbers.Medium, color = if (zero) c.danger else c.text, textAlign = TextAlign.Center)
        Text(meaning.words.glued(), style = MaterialTheme.typography.bodyMedium, color = c.textMuted, textAlign = TextAlign.Center)
    }
}

/** The temp rate that is about to be sent, read from the request itself. Fixed when the question opens. */
internal data class AskedTempRate(val request: SetTempRateRequest, val profileRate: Long?, val at: Instant) {
    /** Name and value of each line in the question. */
    val lines: List<Pair<String, String>>
        get() = listOf(
            "Rate" to when {
                request.percent == 0 -> "None, 0 %"
                profileRate == null || profileRate <= 0 -> "${request.percent} % of your profile's rate"
                else -> "${request.percent} %, ${twoDecimalPlaces1000Unit(changedRate(request.percent, profileRate))} units per hour"
            },
            "For" to durationWords(request.minutes.toLong()),
            "Until" to clockWords(at.plusSeconds(request.minutes * 60L), at),
        )
}

/** What to know before saying yes. With Control-IQ on, the rate that is set is not all that the pump may give. */
internal fun questionWords(asked: AskedTempRate, controlIq: Boolean?): String? = listOfNotNull(
    asked.takeIf { it.request.percent == 0 }?.let { "The rate is zero until ${clockWords(it.at.plusSeconds(it.request.minutes * 60L), it.at)}." },
    "Control-IQ is on and may still change the rate.".takeIf { controlIq == true },
).takeIf { it.isNotEmpty() }?.joinToString(" ")

@Composable
internal fun AskedLines(asked: AskedTempRate) {
    val c = Cx.colors
    Column(
        Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(c.surfaceInput).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        asked.lines.forEach { (name, value) ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Top) {
                Text(name, style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
                Spacer(Modifier.width(16.dp))
                Text(value.glued(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** A temp rate cannot be set from here: why, and what to do instead. */
@Composable
internal fun NotFromHere(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CxIconTile(icon, tone = CxTone.ACCENT, size = 64.dp)
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

/** What to tap on the pump, one after the other. */
@Composable
internal fun PumpStepsCard(title: String, steps: List<String>, modifier: Modifier = Modifier) {
    val c = Cx.colors
    CxCard(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            steps.forEachIndexed { i, step ->
                Row(Modifier.semantics(mergeDescendants = true) {}) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(c.surfaceInput), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = c.textSecondary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(step, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(top = 1.dp))
                }
            }
        }
    }
}

/** What another app asked for, on a pump that only takes it on its own screen. Null when nothing readable was asked. */
internal fun askedForWords(input: TempRateInput): String? {
    val check = checkTempRate(input, null)
    val parts = listOfNotNull(check.percent?.let { "$it %" }, check.minutes?.let { "for ${durationWords(it.toLong())}" })
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" ")
}
