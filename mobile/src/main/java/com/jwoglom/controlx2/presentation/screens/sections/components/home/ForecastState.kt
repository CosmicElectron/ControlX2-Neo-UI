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
import com.jwoglom.controlx2.db.historylog.HistoryLogHole
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.sections.components.read
import com.jwoglom.controlx2.pump.basalRateOf
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.forecast.BatteryForecast
import com.jwoglom.controlx2.shared.forecast.BatteryNow
import com.jwoglom.controlx2.shared.forecast.BatteryUse
import com.jwoglom.controlx2.shared.forecast.HISTORY_DAYS
import com.jwoglom.controlx2.shared.forecast.InsulinForecast
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.InsulinUse
import com.jwoglom.controlx2.shared.forecast.JUST_TAKEN_SECONDS
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.forecast.RecordHole
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.controlx2.shared.forecast.forecastBattery
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.controlx2.shared.forecast.learnBatteryUse
import com.jwoglom.controlx2.shared.forecast.learnInsulinUse
import com.jwoglom.controlx2.shared.forecast.readPumpRecords
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.toProfiles
import com.jwoglom.controlx2.shared.util.clockZone
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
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

/**
 * Reads the last two weeks from the phone's copy of the history and learns from them. Takes a moment, never on the main thread.
 *
 * @param items the records of these kinds from a pump time on (the pump's clock, as in the records)
 * @param holes where records are missing among those from a record number on
 */
internal suspend fun readHabits(
    items: suspend (List<Class<out HistoryLog>>, Long) -> List<HistoryLogItem>,
    holes: suspend (Long) -> List<HistoryLogHole>,
    now: Instant,
    zone: ZoneId,
): PumpHabits = withContext(Dispatchers.Default) {
    val since = clockOf(now, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH - HISTORY_DAYS * 24 * 3600
    val rows = items(PumpRecords.types, since)
    val missing = rows.firstOrNull()?.let { first -> holes(first.seqId) }.orEmpty()
    // Not HistoryLogItem.parse: thousands of these would push everything else out of that small cache.
    learnHabits(readPumpRecords(rows.mapNotNull { it.read() }, missing.map { RecordHole(it.afterSeqId, it.beforeSeqId) }), now, zone)
}

/** Habits that were learned a while ago, with the boluses taken since then. Reads a few records only. [at]: when the level was heard. */
internal suspend fun InsulinUse.withRecentBoluses(items: suspend (List<Class<out HistoryLog>>, Long) -> List<HistoryLogItem>, at: Instant, zone: ZoneId): InsulinUse {
    val since = clockOf(at, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH - JUST_TAKEN_SECONDS
    return withRecent(readPumpRecords(items(PumpRecords.bolusTypes, since).mapNotNull { it.read() }))
}

internal suspend fun readHabits(history: HistoryLogViewModel, now: Instant, zone: ZoneId): PumpHabits =
    readHabits(history::readItemsForTypesSince, history::readHolesSince, now, zone)

/** New records come in by the thousand while the history is read from the pump. Learning again once a minute is plenty. */
private const val LEARN_EVERY_MS = 60_000L

@Composable
private fun rememberHabits(history: HistoryLogViewModel?, preview: PumpRecords?, zone: ZoneId): PumpHabits? {
    if (history == null || preview != null) {
        return remember(preview, zone) { learnHabits(preview ?: PumpRecords(), Instant.now(), zone) }
    }
    var habits by remember(history, zone) { mutableStateOf<PumpHabits?>(null) }
    val latest = rememberUpdatedState(history.latest.observeAsState().value?.seqId)
    LaunchedEffect(history, zone) {
        snapshotFlow { latest.value }.distinctUntilChanged().conflate().collect {
            try {
                habits = readHabits(history, Instant.now(), zone)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It goes on with what was learned before, or with basal alone, which needs no history.
                Timber.e(e, "forecast: the history cannot be read")
                habits = habits ?: learnHabits(PumpRecords(), Instant.now(), zone)
            }
            delay(LEARN_EVERY_MS)
        }
    }
    return habits
}

/**
 * The rates for [InsulinNow.profile]. The segments of the active profile count only while they say the same about this moment as the pump does: they were
 * read some time ago, and may have been changed on the pump since. Where one segment follows the other, the pump's word may still be about the last one,
 * or already about the next. A rate of 0 is one as well: some have it for hours of the night.
 */
internal fun profileRates(profiles: List<PumpProfile>?, basal: CurrentBasalStatusResponse?, clock: Long): List<Double> {
    val now = basal?.profileBasalRate ?: return emptyList()
    val active = profiles?.firstOrNull { it.isActive }?.takeIf { it.segments.isNotEmpty() }
    val minute = Math.floorMod(clock, 24 * 3600L).toInt() / 60
    val isStillTrue = active != null && listOf(0, -5, 1).any { active.segments[active.segmentAt(Math.floorMod(minute + it, 24 * 60))].basal.toLong() == now }
    return if (active != null && isStillTrue) active.basalByHour else if (now > 0) listOf(now / 1000.0) else emptyList()
}

/**
 * How long insulin and battery last, from the levels now and the habits learned from the history. Null until the
 * history has been looked at once. While the pump is out of reach, everything counts from when it was last heard.
 */
@Composable
fun rememberPumpForecast(history: HistoryLogViewModel?, connected: Boolean, preview: PumpRecords? = null): PumpForecast? {
    val ds = LocalDataStore.current
    // Meals and nights in the history are on the pump's clock, so the hours ahead are counted on it as well.
    val zone = ds.pumpTime.observeAsState().value.clockZone()
    val habits = rememberHabits(history, preview, zone)
    val units by ds.cartridgeRemainingUnits.observeAsState()
    val atLeast by ds.cartridgeRemainingEstimate.observeAsState()
    val percent by ds.batteryPercent.observeAsState()
    val charging by ds.batteryCharging.observeAsState()
    val basal by ds.currentBasal.observeAsState()
    val status by ds.basalStatus.observeAsState()
    // It changes with every message, and only matters when no more of them come.
    val heard = if (connected) null else ds.pumpLastMessageTimestamp.observeAsState().value
    val minute = intervalOf(60)

    val today = remember(minute, units, percent, connected) { Instant.now() }
    val at = if (connected) today else heard ?: today
    val profiles by ds.idpManager.observeAsState()
    val profile = remember(profiles, basal, minute) { profileRates(profiles?.toProfiles(), basal, clockOf(at, zone)) }
    val insulin = InsulinNow(units, atLeast == true, at, basal?.let(::basalRateOf), stopped = status == BasalStatus.PUMP_SUSPENDED, profile = profile)
    val battery = BatteryNow(percent, charging == true, at)

    fun work(h: PumpHabits) = PumpForecast(
        forecastInsulin(insulin, h.insulin, zone, today),
        forecastBattery(battery, h.battery, today),
    )
    // Pictures do not wait for another thread.
    if (LocalInspectionMode.current) return remember(habits, insulin, battery, today) { habits?.let(::work) }
    val forecast by produceState<PumpForecast?>(null, habits, insulin, battery, today) {
        if (habits != null) value = withContext(Dispatchers.Default) { work(habits) }
    }
    return forecast
}
