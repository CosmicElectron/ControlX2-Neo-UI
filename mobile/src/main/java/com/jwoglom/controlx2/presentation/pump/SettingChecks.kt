package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogHole
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.tdiFromPump
import com.jwoglom.controlx2.presentation.screens.sections.components.read
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.forecast.RecordHole
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.controlx2.shared.forecast.dailyUse
import com.jwoglom.controlx2.shared.forecast.pumpEstimate
import com.jwoglom.controlx2.shared.forecast.readPumpRecords
import com.jwoglom.controlx2.shared.settings.SettingCheck
import com.jwoglom.controlx2.shared.settings.dailyInsulinCheck
import com.jwoglom.controlx2.shared.util.clockZone
import com.jwoglom.controlx2.shared.util.observeFresh
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.WeakHashMap

/**
 * The checks of the numbers that are set in Control-IQ. The page, the notice on the home page and the mark on the row that leads to
 * the page all take them from here.
 */
object SettingChecks {
    /**
     * Checks beside the one of daily insulin. Whoever knows another number that is set in Control-IQ puts the check of it here, from
     * the main thread, and takes it out again when it is no longer known. Nothing else has to be changed for it.
     */
    var more: List<SettingCheck> by mutableStateOf(emptyList())

    internal class Kept(val at: Instant, val zone: ZoneId, val value: DailyInsulin)

    /** What was read, for each pump's history. Three places ask for the same, one after the other. */
    internal val kept = WeakHashMap<HistoryLogViewModel, Kept>()

    /** What this pump (by its number) has said last to be set. */
    internal var told: Pair<Int, Int>? = null
}

/** For tests and pictures: what is known about daily insulin, without a history. */
val LocalDailyInsulin = staticCompositionLocalOf<DailyInsulin?> { null }

/** Reads the last two weeks from the phone's copy of the history. [items] and [holes] as in `readHabits`. */
internal suspend fun readDailyInsulin(
    items: suspend (List<Class<out HistoryLog>>, Long) -> List<HistoryLogItem>,
    holes: suspend (Long) -> List<HistoryLogHole>,
    now: Instant,
    zone: ZoneId,
): DailyInsulin = withContext(Dispatchers.Default) {
    val clock = clockOf(now, zone)
    val rows = items(PumpRecords.typesWithClock, DailyInsulin.recordsSince(clock) - Dates.JANUARY_1_2008_UNIX_EPOCH)
    val missing = rows.minOfOrNull { it.seqId }?.let { holes(it) }.orEmpty()
    val records = readPumpRecords(rows.mapNotNull { it.read() }, missing.map { RecordHole(it.afterSeqId, it.beforeSeqId) })
    val estimates = items(DailyInsulin.estimateTypes, clock - DailyInsulin.ESTIMATE_COUNTS_SECONDS - Dates.JANUARY_1_2008_UNIX_EPOCH)
    DailyInsulin(dailyUse(records, clock), pumpEstimate(estimates.mapNotNull { it.read() }, clock))
}

private val READ_EVERY: Duration = Duration.ofMinutes(30)

/** While too few days are known, the history may just be on its way from the pump. */
private val TOO_LITTLE_EVERY: Duration = Duration.ofMinutes(2)

private fun SettingChecks.Kept.isStillGood(now: Instant, zone: ZoneId): Boolean =
    this.zone == zone && Duration.between(at, now) in Duration.ZERO..(if (value.use == null) TOO_LITTLE_EVERY else READ_EVERY)

/** What is known about this person's daily insulin. Null until the history has been looked at. */
@Composable
internal fun rememberDailyInsulin(history: HistoryLogViewModel?): DailyInsulin? {
    LocalDailyInsulin.current?.let { return it }
    if (history == null) return null
    val zone = LocalDataStore.current.pumpTime.observeAsState().value.clockZone()
    var known by remember(history, zone) { mutableStateOf(SettingChecks.kept[history]?.takeIf { it.isStillGood(Instant.now(), zone) }?.value) }
    LaunchedEffect(history, zone) {
        while (true) {
            val now = Instant.now()
            val kept = SettingChecks.kept[history]?.takeIf { it.isStillGood(now, zone) }
            if (kept != null) known = kept.value else try {
                known = readDailyInsulin(history::readItemsForTypesSince, history::readHolesSince, now, zone).also { SettingChecks.kept[history] = SettingChecks.Kept(now, zone, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Nothing is claimed then.
                Timber.e(e, "daily insulin: the history cannot be read")
                known = null
            }
            delay(60_000)
        }
    }
    return known
}

/** The daily insulin that is set, as this pump has said it since the app runs. The store can still hold that of another one. */
@Composable
private fun rememberSetDailyInsulin(): Int? {
    val live = LocalDataStore.current.controlIQTotalDailyInsulin
    if (LocalInspectionMode.current) return live.observeAsState().value?.let(::tdiFromPump)
    val fresh by live.observeFresh()
    val sid = Prefs(LocalContext.current).currentPumpSid()
    LaunchedEffect(fresh) { fresh?.let { SettingChecks.told = sid to tdiFromPump(it) } }
    return fresh?.let(::tdiFromPump) ?: SettingChecks.told?.takeIf { it.first == sid }?.second
}

/**
 * The checks that are off, for the notice and the mark. None while the pump is out of reach, since somebody may have put it right, and none
 * while Control-IQ is off and uses none of these numbers.
 */
@Composable
internal fun rememberChecksThatAreOff(history: HistoryLogViewModel?): List<SettingCheck> {
    val ds = LocalDataStore.current
    val connected by ds.pumpConnected.observeAsState()
    val enabled by ds.controlIQEnabled.observeAsState()
    // Where it is changed is said on the page only.
    val own = dailyInsulinCheck(rememberSetDailyInsulin(), rememberDailyInsulin(history), where = null)
    return if (connected == true && enabled == true) (listOfNotNull(own) + SettingChecks.more).filter { it.isOff } else emptyList()
}
