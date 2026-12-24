package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.KeepRowWhileOpen
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.forecast.BATTERY_LAST_WARNING
import com.jwoglom.controlx2.shared.forecast.BatteryForecast
import com.jwoglom.controlx2.shared.forecast.ForecastWords
import com.jwoglom.controlx2.shared.forecast.InsulinForecast
import com.jwoglom.controlx2.shared.forecast.NoEstimate
import com.jwoglom.controlx2.shared.forecast.Urgency
import java.time.Instant
import java.time.ZoneId

// "How long it lasts": opened by a tap on the insulin or the battery tile.

/** A headline with one or two sentences, for when there is no estimate. */
internal data class NoAnswer(val title: String, val text: String)

internal const val HISTORY_IS_OFF = "\"Read the pump's history\" is switched off in Settings."

private val NeedsHistory = NoAnswer("Needs the pump's history", "The estimate is learned from it. $HISTORY_IS_OFF")

internal fun insulinNoAnswer(f: InsulinForecast, words: ForecastWords, now: Instant): NoAnswer? = when (f.why) {
    NoEstimate.NO_LEVEL -> NoAnswer("Not known yet", "The pump has not said how much insulin is left.")
    NoEstimate.EMPTY -> NoAnswer("Empty", "Change the cartridge.")
    NoEstimate.STOPPED -> NoAnswer("Insulin is stopped", "The level stays as it is. The estimate comes back when insulin is started again.")
    NoEstimate.LEVEL_TOO_OLD -> NoAnswer("Not heard for a while", "The last level is from ${ReadingAge.words(f.now.at, now)}. The estimate comes back with the pump.")
    NoEstimate.TOO_LITTLE_HISTORY -> if (!words.historyIsRead) NeedsHistory else NoAnswer(
        "Known after a day of history",
        "Your usual boluses are learned from the pump's history. ${words.progress(f.basis?.knownHours ?: 0.0)}",
    )
    else -> null
}

internal fun batteryNoAnswer(f: BatteryForecast, words: ForecastWords, now: Instant, isMobi: Boolean): NoAnswer? = when (f.why) {
    NoEstimate.NO_LEVEL -> NoAnswer("Not known yet", "The pump has not said how full its battery is.")
    NoEstimate.CHARGING -> NoAnswer("Charging", "The estimate comes back when the pump is off the charger.")
    NoEstimate.CHARGE_NOW -> NoAnswer(
        "Charge it now",
        if (isMobi) "The battery is almost empty."
        else "Under $BATTERY_LAST_WARNING % the pump warns for the last time. It switches off half an hour later.",
    )
    NoEstimate.LEVEL_TOO_OLD -> NoAnswer("Not heard for a while", "The last level is from ${ReadingAge.words(f.now.at, now)}. The estimate comes back with the pump.")
    NoEstimate.TOO_LITTLE_HISTORY -> if (!words.historyIsRead) NeedsHistory else {
        val hours = f.use?.knownHours ?: 0.0
        NoAnswer(
            "Known after a day of history",
            "The drain is measured while the pump is not charging. " +
                if (hours >= 23) "It has hardly fallen so far." else words.progress(hours),
        )
    }
    else -> null
}

internal fun Urgency.tone(): CxTone = when (this) {
    Urgency.NONE -> CxTone.NEUTRAL
    Urgency.SOON -> CxTone.WARNING
    Urgency.TONIGHT -> CxTone.DANGER
}

/** The page on top of everything, with the back button and the cross to leave it. */
@Composable
fun ForecastDialog(forecast: PumpForecast?, connected: Boolean, isMobi: Boolean, words: ForecastWords, now: Instant, is24h: Boolean, batteryFirst: Boolean, onClose: () -> Unit) {
    KeepRowWhileOpen()
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val dark = Cx.colors.isDark
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                WindowCompat.getInsetsController(window, view).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        ForecastPage(forecast, connected, isMobi, words, now, is24h, batteryFirst, onClose)
    }
}

@Composable
fun ForecastPage(forecast: PumpForecast?, connected: Boolean, isMobi: Boolean, words: ForecastWords, now: Instant, is24h: Boolean, batteryFirst: Boolean = false, onClose: () -> Unit) {
    CxPage(
        "How long it lasts",
        onBack = onClose,
        closes = true,
        innerPadding = WindowInsets.navigationBars.asPaddingValues(),
        // Whoever taps the battery wants to see the battery.
        listState = rememberLazyListState(if (batteryFirst && forecast != null) 1 else 0),
    ) {
        if (forecast == null) {
            item { CxLoading("Reading the history") }
            return@CxPage
        }
        item { InsulinCard(forecast.insulin, connected, words, now, is24h) }
        item { BatteryCard(forecast.battery, connected, isMobi, words, now, is24h) }
    }
}

@Composable
private fun CardHead(icon: ImageVector, tone: CxTone, title: String, level: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CxIconTile(icon, tone = tone)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
        if (level != null) Text(level, style = MaterialTheme.typography.titleMedium, color = Cx.colors.textSecondary)
    }
}

/** Keeps a number and its unit on one line. */
internal fun glued(text: String): String = text.replace(Regex("""(\d\+?) (?=(am|pm|u|h|hours?|days?|units)\b|%)"""), "$1\u00A0")

/** The answer, how far away it is, and what else is likely. [name] says what the answer is about. */
@Composable
private fun Answer(name: String?, title: String, urgency: Urgency, vararg lines: String?) {
    Spacer(Modifier.height(16.dp))
    if (name != null) Text(name, style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
    Text(
        glued(title),
        style = MaterialTheme.typography.headlineMedium,
        color = when (urgency) {
            Urgency.NONE -> Cx.colors.text
            else -> urgency.tone().strong()
        },
    )
    lines.filterNotNull().forEachIndexed { i, line ->
        Spacer(Modifier.height(if (i == 0) 4.dp else 2.dp))
        Text(glued(line), style = MaterialTheme.typography.bodyMedium, color = if (i == 0) Cx.colors.text else Cx.colors.textSecondary)
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) {
    Text(glued(text), style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted, modifier = modifier)
}

private enum class Sample { LINE, BAND, DASHES }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(vararg entries: Triple<Sample, Color, String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((kind, color, name) in entries) Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(18.dp, 12.dp)) {
                val y = size.height / 2
                when (kind) {
                    Sample.LINE -> drawLine(color, Offset(0f, y), Offset(size.width, y), 2.75.dp.toPx(), StrokeCap.Round)
                    Sample.DASHES -> drawLine(color, Offset(0f, y), Offset(size.width, y), 1.75.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                    Sample.BAND -> drawRoundRect(color.copy(alpha = 0.3f), Offset.Zero, Size(size.width, size.height), CornerRadius(3.dp.toPx()))
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(name, style = MaterialTheme.typography.labelSmall, color = Cx.colors.textMuted)
        }
    }
}

/** An old level is still the best there is, but it must be known that it is old. */
@Composable
private fun OldLevel(at: Instant, now: Instant, connected: Boolean) {
    if (connected) return
    Spacer(Modifier.height(6.dp))
    Text("Worked out from the level ${ReadingAge.words(at, now)}. The pump is out of reach.", style = MaterialTheme.typography.bodySmall, color = CxTone.WARNING.strong())
}

@Composable
private fun InsulinCard(f: InsulinForecast, connected: Boolean, words: ForecastWords, now: Instant, is24h: Boolean) = CxCard {
    val c = Cx.colors
    val level = f.now.units?.let { if (f.now.atLeast) "$it+ u" else "$it u" }
    val atLeast = f.now.atLeast
    CardHead(Icons.Rounded.WaterDrop, reservoirText(f.now.units, atLeast).tone, "Insulin", level)

    val smart = f.smart
    if (smart != null) {
        Answer(
            "Runs out".takeIf { smart.end != null && smart.end!! > now }, words.headline(smart, f.range, atLeast), words.insulinUrgency(f),
            words.inHowLong(smart, atLeast),
            if (atLeast) "The pump only knows that at least ${f.now.units} units are left. It knows better once 10 units have been given."
            else words.range(f.range),
        )
        OldLevel(f.now.at, now, connected)
    } else insulinNoAnswer(f, words, now)?.let { Answer(null, it.title, if (f.why == NoEstimate.EMPTY) Urgency.TONIGHT else Urgency.NONE, it.text) }

    // How wide the likely part is says nothing while the level itself is only a "more than".
    val chart = insulinChart(if (atLeast) f.copy(range = null, band = emptyList()) else f)
    if (smart != null && chart != null) {
        Spacer(Modifier.height(18.dp))
        ForecastChart(chart, c.accent, level.orEmpty(), "Insulin from now to empty. ${words.headline(smart, f.range, atLeast)}", is24h)
        Spacer(Modifier.height(10.dp))
        val entries = listOfNotNull(
            Triple(Sample.LINE, c.accent, "Your usual use"),
            Triple(Sample.BAND, c.accent, "Most likely").takeIf { chart.band.isNotEmpty() },
            Triple(Sample.DASHES, c.textMuted, "Basal alone").takeIf { f.basalAlone != null },
        )
        Legend(*entries.toTypedArray())
        f.basis?.let { Quiet(words.insulinBasis(it), Modifier.padding(top = 12.dp)) }
    }

    f.basalAlone?.let { alone ->
        CxDivider(Modifier.padding(vertical = 16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("With basal alone", style = MaterialTheme.typography.titleSmall, color = c.textSecondary, modifier = Modifier.semantics { heading() })
        }
        Spacer(Modifier.height(4.dp))
        Text(glued(words.headline(alone, null, atLeast)), style = MaterialTheme.typography.titleLarge)
        words.inHowLong(alone, atLeast)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary) }
        if (smart == null) OldLevel(f.now.at, now, connected)
        words.basalAloneBasis(f)?.let { Quiet(it, Modifier.padding(top = 8.dp)) }
        if (smart == null && chart != null) {
            ForecastChart(chart, c.textSecondary, level.orEmpty(), "Insulin from now to empty with basal alone. ${words.headline(alone, null, atLeast)}", is24h, Modifier.padding(top = 18.dp), height = 150.dp)
        }
    }
}

@Composable
private fun ColumnScope.BatteryAnswer(f: BatteryForecast, connected: Boolean, isMobi: Boolean, words: ForecastWords, now: Instant, is24h: Boolean) {
    val path = f.path ?: return
    val c = Cx.colors
    Answer("Down to $BATTERY_LAST_WARNING %".takeIf { path.end != null && path.end!! > now }, words.headline(path, f.range), words.batteryUrgency(f), words.inHowLong(path), words.range(f.range))
    OldLevel(f.now.at, now, connected)
    batteryChart(f)?.let { chart ->
        Spacer(Modifier.height(18.dp))
        ForecastChart(chart, c.glucoseInRange, "${f.now.percent} %", "Battery from now to $BATTERY_LAST_WARNING percent. ${words.headline(path, f.range)}", is24h, height = 140.dp)
    }
    val end = if (isMobi) "Counted down to $BATTERY_LAST_WARNING %, not to empty."
    else "Counted down to $BATTERY_LAST_WARNING %. There the pump warns for the last time, and half an hour later it switches off."
    Quiet(listOfNotNull(f.use?.let(words::batteryBasis), end).joinToString(" "), Modifier.padding(top = 12.dp))
}

@Composable
private fun BatteryCard(f: BatteryForecast, connected: Boolean, isMobi: Boolean, words: ForecastWords, now: Instant, is24h: Boolean) = CxCard {
    CardHead(if (f.now.charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd, batteryText(f.now.percent, f.now.charging).tone, "Pump battery", f.now.percent?.let { "$it %" })
    val none = batteryNoAnswer(f, words, now, isMobi)
    if (none != null) Answer(null, none.title, if (f.why == NoEstimate.CHARGE_NOW) Urgency.TONIGHT else Urgency.NONE, none.text)
    else BatteryAnswer(f, connected, isMobi, words, now, is24h)
}

/** The words for this moment, in this time zone. */
internal fun forecastWords(now: Instant, is24h: Boolean, historyIsRead: Boolean = true) = ForecastWords(now, ZoneId.systemDefault(), is24h, historyIsRead)
