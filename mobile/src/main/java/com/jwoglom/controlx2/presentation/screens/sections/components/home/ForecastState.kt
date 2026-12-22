package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalInspectionMode
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.forecast.BatteryForecast
import com.jwoglom.controlx2.shared.forecast.BatteryNow
import com.jwoglom.controlx2.shared.forecast.BatteryUse
import com.jwoglom.controlx2.shared.forecast.HISTORY_DAYS
import com.jwoglom.controlx2.shared.forecast.InsulinForecast
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.InsulinUse
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.forecast.RecordHole
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.controlx2.shared.forecast.forecastBattery
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.controlx2.shared.forecast.learnBatteryUse
import com.jwoglom.controlx2.shared.forecast.learnInsulinUse
import com.jwoglom.controlx2.shared.forecast.readPumpRecords
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.time.ZoneId

/** What the pump's history says about this person's use of insulin and of the battery. */
data class PumpHabits(val insulin: InsulinUse, val battery: BatteryUse)

data class PumpForecast(val insulin: InsulinForecast, val battery: BatteryForecast)

internal fun learnHabits(records: PumpRecords, now: Instant, zone: ZoneId): PumpHabits {
    val clock = clockOf(now, zone)
    return PumpHabits(learnInsulinUse(records, clock), learnBatteryUse(records, clock))
}

/** Not [HistoryLogItem.parse]: thousands of these would push everything the chart needs out of that small cache. */
private fun HistoryLogItem.read(): HistoryLog? = try {
    HistoryLogParser.LOG_MESSAGE_IDS[typeId]?.getDeclaredConstructor()?.newInstance()?.also { it.parse(cargo) }
} catch (e: Exception) {
    Timber.w(e, "forecast: record $seqId of type $typeId cannot be read")
    null
}

/** Reads the last two weeks from the phone's copy of the history and learns from them. Takes a moment, never on the main thread. */
internal suspend fun readHabits(history: HistoryLogViewModel, now: Instant, zone: ZoneId): PumpHabits = withContext(Dispatchers.Default) {
    val since = clockOf(now, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH - HISTORY_DAYS * 24 * 3600
    val items = history.readItemsForTypesSince(PumpRecords.types, since)
    val holes = items.firstOrNull()?.let { first -> history.readHolesSince(first.seqId) }.orEmpty()
    learnHabits(readPumpRecords(items.mapNotNull { it.read() }, holes.map { RecordHole(it.afterSeqId, it.beforeSeqId) }), now, zone)
}

/** New records come in by the thousand while the history is read from the pump. Learning again once a minute is plenty. */
private const val LEARN_EVERY_MS = 60_000L

@Composable
private fun rememberHabits(history: HistoryLogViewModel?, preview: PumpRecords?): PumpHabits? {
    if (history == null || preview != null) {
        return remember(preview) { learnHabits(preview ?: PumpRecords(), Instant.now(), ZoneId.systemDefault()) }
    }
    var habits by remember(history) { mutableStateOf<PumpHabits?>(null) }
    val latest = rememberUpdatedState(history.latest.observeAsState().value?.seqId)
    LaunchedEffect(history) {
        snapshotFlow { latest.value }.distinctUntilChanged().conflate().collect {
            try {
                habits = readHabits(history, Instant.now(), ZoneId.systemDefault())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It goes on with what was learned before, or with basal alone, which needs no history.
                Timber.e(e, "forecast: the history cannot be read")
                habits = habits ?: learnHabits(PumpRecords(), Instant.now(), ZoneId.systemDefault())
            }
            delay(LEARN_EVERY_MS)
        }
    }
    return habits
}

/** The rate as the store keeps it, "0.85u". */
internal fun basalRateOf(text: String?): Double? = text?.filter { it.isDigit() || it == '.' }?.toDoubleOrNull()

/**
 * How long insulin and battery last, from the levels now and the habits learned from the history. Null until the
 * history has been looked at once. While the pump is out of reach, everything counts from when it was last heard.
 */
@Composable
fun rememberPumpForecast(history: HistoryLogViewModel?, connected: Boolean, preview: PumpRecords? = null): PumpForecast? {
    val ds = LocalDataStore.current
    val habits = rememberHabits(history, preview)
    val units by ds.cartridgeRemainingUnits.observeAsState()
    val atLeast by ds.cartridgeRemainingEstimate.observeAsState()
    val percent by ds.batteryPercent.observeAsState()
    val charging by ds.batteryCharging.observeAsState()
    val rate by ds.basalRate.observeAsState()
    val status by ds.basalStatus.observeAsState()
    // It changes with every message, and only matters when no more of them come.
    val heard = if (connected) null else ds.pumpLastMessageTimestamp.observeAsState().value
    val minute = intervalOf(60)

    val today = remember(minute, units, percent, connected) { Instant.now() }
    val at = if (connected) today else heard ?: today
    val insulin = InsulinNow(units, atLeast == true, at, basalRateOf(rate), stopped = status == BasalStatus.PUMP_SUSPENDED)
    val battery = BatteryNow(percent, charging == true, at)

    fun work(h: PumpHabits) = PumpForecast(
        forecastInsulin(insulin, h.insulin, ZoneId.systemDefault(), today),
        forecastBattery(battery, h.battery, today),
    )
    // Pictures do not wait for another thread.
    if (LocalInspectionMode.current) return remember(habits, insulin, battery, today) { habits?.let(::work) }
    val forecast by produceState<PumpForecast?>(null, habits, insulin, battery, today) {
        if (habits != null) value = withContext(Dispatchers.Default) { work(habits) }
    }
    return forecast
}
