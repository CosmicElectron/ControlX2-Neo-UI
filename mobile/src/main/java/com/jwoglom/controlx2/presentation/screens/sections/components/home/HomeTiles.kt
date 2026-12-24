package com.jwoglom.controlx2.presentation.screens.sections.components.home

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxGauge
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.isLowAndWide
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.ReadProfiles
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.phoneClock
import com.jwoglom.controlx2.presentation.screens.sections.components.rememberDayOfReadings
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.forecast.ForecastLine
import com.jwoglom.controlx2.shared.forecast.NoEstimate
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import com.jwoglom.controlx2.shared.design.CgmDataPoint

/** A figure with its name, and one line that explains it. */
data class TileText(
    val value: String,
    val unit: String? = null,
    val note: String? = null,
    val tone: CxTone = CxTone.NEUTRAL,
    /** What the note means, when that is not what the figure means. */
    val noteTone: CxTone = tone,
)

private val NoValue = TileText("--")

// --- What each tile says. Plain functions, so the wording can be tested without drawing anything. ----------------------

/** A t:slim X2 cartridge holds 300 units, a Mobi cartridge 200. */
internal fun cartridgeSize(model: KnownDeviceModel?): Int = if (model == KnownDeviceModel.MOBI) 200 else 300

internal fun reservoirText(units: Int?, isEstimate: Boolean?): TileText = when {
    units == null -> NoValue
    units <= 0 -> TileText("Empty", tone = CxTone.DANGER, note = "Change the cartridge")
    else -> TileText(
        // The pump shows "+" while it only knows that at least this much is left.
        value = if (isEstimate == true) "$units+" else "$units",
        unit = "u",
        tone = when {
            units < 20 -> CxTone.DANGER
            units < 50 -> CxTone.WARNING
            else -> CxTone.ACCENT
        },
    )
}

internal fun batteryText(percent: Int?, charging: Boolean?): TileText = when {
    percent == null -> NoValue
    else -> TileText(
        value = "$percent",
        unit = "%",
        note = if (charging == true) "Charging" else null,
        tone = when {
            charging == true -> CxTone.OK
            percent < 10 -> CxTone.DANGER
            percent < 25 -> CxTone.WARNING
            else -> CxTone.OK
        },
    )
}

/** The pump says that no basal comes out. Its answer with the rate comes separately, and may still be the one from before. */
private val NoBasal = setOf(BasalStatus.PUMP_SUSPENDED, BasalStatus.BASALIQ_SUSPENDED, BasalStatus.ZERO_TEMP_RATE, BasalStatus.ZERO)

/**
 * Basal, and what is changing it. A stopped pump also reports 0.00 u/h, so the reason must be spelled out.
 * [rate] is what the store keeps, "0.85u", with a comma where the phone's language has one.
 */
internal fun basalText(rate: String?, status: BasalStatus?): TileText {
    val number = if (status in NoBasal) twoDecimalPlaces(0.0) else rate?.removeSuffix("u")?.trim()?.takeIf { it.isNotEmpty() }
    val (note, tone) = when (status) {
        BasalStatus.PUMP_SUSPENDED -> "Insulin stopped" to CxTone.DANGER
        BasalStatus.BASALIQ_SUSPENDED -> "Paused, low predicted" to CxTone.WARNING
        BasalStatus.CONTROLIQ_INCREASED -> "Raised by Control-IQ" to CxTone.ACCENT
        BasalStatus.CONTROLIQ_REDUCED -> "Lowered by Control-IQ" to CxTone.ACCENT
        BasalStatus.TEMP_RATE -> "Temp rate" to CxTone.WARNING
        BasalStatus.ZERO_TEMP_RATE -> "Temp rate, zero" to CxTone.WARNING
        BasalStatus.ZERO -> "Zero right now" to CxTone.WARNING
        BasalStatus.ON, BasalStatus.PUMP_RESUMED -> "Profile rate" to CxTone.NEUTRAL
        BasalStatus.UNKNOWN, null -> null to CxTone.NEUTRAL
    }
    return TileText(number ?: "--", unit = number?.let { "u/h" }, note = note, tone = tone)
}

/**
 * The last bolus: what was delivered, when, and whether it is less than what was asked for.
 * [at] is the real moment of it. [fallback] is the short text the app also keeps ("2.50u at 3:05pm"), for when the full
 * answer is not there.
 */
internal fun lastBolusText(last: LastBolusStatusAbstractResponse?, at: Instant?, fallback: String?, now: Instant): TileText {
    if (last != null && at != null) {
        val cutShort = last.bolusStatus != null && last.bolusStatus != LastBolusStatusAbstractResponse.BolusStatus.COMPLETE
        return TileText(
            value = twoDecimalPlaces1000Unit(last.deliveredVolume),
            unit = "u",
            note = if (cutShort) "Stopped early, ${ReadingAge.words(at, now)}" else ReadingAge.words(at, now),
            tone = if (cutShort) CxTone.WARNING else CxTone.ACCENT,
        )
    }
    val parts = fallback?.split(" at ") ?: return NoValue
    return TileText(parts[0].removeSuffix("u"), unit = "u", note = parts.getOrNull(1)?.let { "at $it" }, tone = CxTone.ACCENT)
}

/** One reading stands for this long, and for no longer: what the glucose did in a gap is not known. */
private const val READING_SECONDS = 5 * 60L

/** Share of the readings of the last 24 hours that were between 70 and 180 mg/dL. */
internal fun timeInRangeText(readings: List<Pair<Long, Float>>, now: Instant): TileText {
    val since = now.epochSecond - 24 * 3600
    val day = readings.filter { it.first in since..(now.epochSecond + 15 * 60) }.distinctBy { it.first }.sortedBy { it.first }
    if (day.isEmpty()) return TileText("--", note = "last 24 h")
    val inside = day.count { it.second >= GlucoseRange.TARGET_LOW && it.second <= GlucoseRange.TARGET_HIGH }
    val hours = (READING_SECONDS + day.zipWithNext { a, b -> minOf(b.first - a.first, READING_SECONDS) }.sum()) / 3600.0
    return TileText(
        value = "${(inside * 100f / day.size).roundToInt()}",
        unit = "%",
        note = when {
            hours >= 22 -> "last 24 h"
            hours >= 1 -> "of ${hours.roundToInt()} h known"
            else -> "of ${(hours * 60).roundToInt()} min known"
        },
        tone = CxTone.OK,
    )
}

/**
 * The sensor. The pump tells when it was started, not how long this kind lasts, so the tile counts days in use and
 * names the 10-day life it measures against instead of promising an end that may be wrong.
 */
internal fun sensorText(session: CGMSessionState?, started: Instant?, transmitter: String?, now: Instant): TileText {
    val trouble = when (transmitter) {
        "Error" -> "Transmitter error"
        "Expired" -> "Transmitter expired"
        "OOR" -> "Transmitter out of range"
        else -> null
    }
    return when (session) {
        CGMSessionState.ACTIVE -> {
            val used = started?.let { Duration.between(it, now) }?.takeIf { !it.isNegative }
            val left = used?.let { Duration.ofDays(10).minus(it) }
            val note = trouble ?: when {
                left == null -> "Running"
                left.isNegative -> "Past 10 days"
                left.toHours() < 24 -> "${left.toHours()} h left of 10 days"
                else -> "${left.toDays()} d left of 10"
            }
            TileText(
                value = used?.let { "Day ${it.toDays() + 1}" } ?: "On",
                note = note,
                tone = if (trouble != null || (left != null && left.toHours() < 24)) CxTone.WARNING else CxTone.OK,
            )
        }
        CGMSessionState.STARTING -> TileText("Starting", note = trouble ?: "Warming up")
        CGMSessionState.STOPPING -> TileText("Stopping", note = trouble)
        CGMSessionState.STOPPED -> TileText("None", note = "No sensor running")
        null -> TileText("--", note = trouble)
    }
}

/** Adds how long it lasts. What the tile has to say already, "Change the cartridge" or "Charging", is more important. */
internal fun TileText.lasting(line: ForecastLine?): TileText =
    if (note != null || line == null) this else copy(note = line.text, noteTone = line.urgency.tone())

// --- Drawing ----------------------------------------------------------------------------------------------------------

@Composable
fun StatTile(
    icon: ImageVector,
    label: String,
    text: TileText,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    level: Float? = null,
    /** Opens more about it. The tile then shows a small arrow. */
    onClick: (() -> Unit)? = null,
) {
    val c = Cx.colors
    val noteTone = if (dimmed) CxTone.NEUTRAL else text.noteTone
    val tone = if (dimmed) CxTone.NEUTRAL else text.tone
    CxCard(
        modifier.clearAndSetSemantics {
            contentDescription = listOfNotNull(label, text.value + (text.unit?.let { " $it" } ?: ""), text.note?.takeIf { it.isNotEmpty() }).joinToString(", ")
            if (onClick != null) {
                role = Role.Button
                onClick(label = "How long it lasts") { onClick(); true }
            }
        },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (tone == CxTone.NEUTRAL) c.textMuted else tone.strong(), modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = c.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onClick != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.textMuted, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            buildAnnotatedString {
                append(text.value)
                text.unit?.let {
                    withStyle(SpanStyle(fontSize = MaterialTheme.typography.bodyMedium.fontSize, fontWeight = FontWeight.Medium, color = c.textMuted)) { append(" $it") }
                }
            },
            style = CxNumbers.Medium,
            color = when {
                dimmed || text.value == "--" -> c.textMuted
                tone == CxTone.DANGER -> c.danger
                else -> c.text
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (level != null) {
            Spacer(Modifier.height(8.dp))
            CxGauge(level, if (dimmed) c.textMuted else tone.strong())
        }
        if (text.note != null || level == null) {
            Spacer(Modifier.height(if (level != null) 6.dp else 1.dp))
            Text(
                text.note ?: "",
                style = MaterialTheme.typography.bodySmall,
                color = if (noteTone == CxTone.DANGER || noteTone == CxTone.WARNING) noteTone.strong() else c.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TileRow(tiles: List<@Composable () -> Unit>) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
        for (tile in tiles) Column(Modifier.weight(1f).fillMaxHeight()) { tile() }
    }
}

/** The six figures under the chart. [connected] false draws them grey: they are the last ones heard. */
@Composable
fun HomeTiles(
    historyLogViewModel: HistoryLogViewModel?,
    connected: Boolean,
    modifier: Modifier = Modifier,
    previewReadings: List<CgmDataPoint>? = null,
    previewRecords: PumpRecords? = null,
    sendPumpCommands: (SendType, List<Message>) -> Unit = { _, _ -> },
) {
    val ds = LocalDataStore.current
    intervalOf(30)
    val now = Instant.now()

    val deviceName by ds.setupDeviceName.observeAsState()
    val units by ds.cartridgeRemainingUnits.observeAsState()
    val estimate by ds.cartridgeRemainingEstimate.observeAsState()
    val battery by ds.batteryPercent.observeAsState()
    val charging by ds.batteryCharging.observeAsState()
    val basalRate by ds.basalRate.observeAsState()
    val basalStatus by ds.basalStatus.observeAsState()
    val lastBolus by ds.lastBolus.observeAsState()
    val lastBolusAt by ds.lastBolusAt.observeAsState()
    val lastBolusShort by ds.lastBolusStatus.observeAsState()
    val session by ds.cgmSessionState.observeAsState()
    val sensorStarted by ds.cgmSensorStarted.observeAsState()
    val transmitter by ds.cgmTransmitterStatus.observeAsState()

    val extended = rememberExtendedBolus(historyLogViewModel)?.takeIf { !it.isOver(now) }
    val known = previewReadings ?: rememberDayOfReadings(historyLogViewModel)
    val readings = remember(known) { known.map { it.timestamp to it.value } }

    val model = determinePumpModel(deviceName ?: "")
    val full = cartridgeSize(model)
    val forecast = rememberPumpForecast(historyLogViewModel, connected, previewRecords)
    // Only as long as the history says too little: then it is the profile that tells how much basal a day has.
    ReadProfiles(connected && forecast?.insulin?.why == NoEstimate.TOO_LITTLE_HISTORY, wholly = true, round = intervalOf(60), send = sendPumpCommands)
    val context = LocalContext.current
    val is24h = remember(context) { DateFormat.is24HourFormat(context) }
    val words = forecastWords(now, is24h, historyIsRead = remember(context) { Prefs(context).autoFetchHistoryLogs() })
    // While the history is being looked at, an empty line keeps the place.
    val insulinLine = forecast?.insulin.let { if (it == null) ForecastLine("") else words.insulinTile(it) }
    val batteryLine = forecast?.battery.let { if (it == null) ForecastLine("") else words.batteryTile(it) }
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val tile = Modifier.fillMaxHeight()

    val tiles = listOf<@Composable () -> Unit>(
        {
            StatTile(
                Icons.Rounded.WaterDrop, "Insulin left", reservoirText(units, estimate).lasting(insulinLine), tile, !connected,
                level = (units ?: 0) / full.toFloat(), onClick = { opened = "insulin" },
            )
        },
        {
            StatTile(
                if (charging == true) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                "Pump battery", batteryText(battery, charging).lasting(batteryLine), tile, !connected,
                level = (battery ?: 0) / 100f, onClick = { opened = "battery" },
            )
        },
        {
            // One that runs on its own is not in the insulin on board: what is to come is what somebody wants to know.
            if (extended != null) StatTile(CxIcons.Drop, "Extended bolus", extendedBolusTile(extended, now, phoneClock(context)), tile, !connected)
            else StatTile(CxIcons.Drop, "Last bolus", lastBolusText(lastBolus, lastBolusAt, lastBolusShort, now), tile, !connected)
        },
        { StatTile(CxIcons.Basal, "Basal", basalText(basalRate, basalStatus), tile, !connected) },
        { StatTile(Icons.Rounded.Percent, "Time in range", timeInRangeText(readings, now), tile) },
        { StatTile(Icons.Rounded.Sensors, "Sensor", sensorText(session, sensorStarted, transmitter, now), tile, !connected) },
    )
    // Two beside each other, or three where the phone is on its side and has the width.
    Column(modifier, verticalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
        tiles.chunked(if (isLowAndWide()) 3 else 2).forEach { TileRow(it) }
    }

    if (opened != null) {
        ForecastDialog(
            forecast, connected, isMobi = model == KnownDeviceModel.MOBI, words, now, is24h,
            batteryFirst = opened == "battery", onClose = { opened = null },
        )
    }
}
