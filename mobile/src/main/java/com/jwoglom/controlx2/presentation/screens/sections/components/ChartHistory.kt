package com.jwoglom.controlx2.presentation.screens.sections.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.LiveData
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.ClockChangeLogs
import com.jwoglom.controlx2.db.historylog.HistoryLogHole
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.clockMovedBy
import com.jwoglom.controlx2.shared.cgm.CgmReadingHistoryLogs
import com.jwoglom.controlx2.shared.cgm.recordedReadings
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.forecast.CycleGuess
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.history.CarbLogs
import com.jwoglom.controlx2.shared.history.eatenCarbs
import com.jwoglom.controlx2.shared.history.extendedBoluses
import com.jwoglom.controlx2.shared.history.isExtended
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse.UserModeType
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQCycleHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQUserModeChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HypoMinimizerResumeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HypoMinimizerSuspendHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingResumedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateCompletedHistoryLog
import java.time.Instant
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import timber.log.Timber

// Reads the pump's history log and shapes it for the glucose chart. The drawing is in GlucoseChart.kt.

/** When it really happened, whatever the pump's clock shows. */
internal fun HistoryLog.toChartTimestampSeconds(pumpTime: PumpTime? = null): Long =
    pumpTime.real(Dates.fromJan12008EpochSecondsToDate(pumpTimeSec)).epochSecond

internal fun HistoryLogItem.toCgmDataPoint(): CgmDataPoint? = parse().toCgmDataPoint()

internal fun HistoryLog.toCgmDataPoint(): CgmDataPoint? =
    recordedReadings(listOf(this to toChartTimestampSeconds())).firstOrNull()?.point

data class BolusEvent(
    val timestamp: Long,       // Seconds since 1970, the real moment
    val units: Float,          // Insulin units delivered
    val isAutomated: Boolean,  // True if Control-IQ auto-bolus
    val bolusType: String      // Type identifier
)

data class BasalDataPoint(
    val timestamp: Long,       // Seconds since 1970, the real moment
    val rate: Float,           // Units per hour
    val isTemp: Boolean,       // True if temporary basal
    val duration: Int?         // Duration in minutes (for temp basal)
)

internal fun BasalDeliveryHistoryLog.toBasalDataPoint(): BasalDataPoint? {
    val commandedRateUnits = commandedRate / 1000f
    return BasalDataPoint(
        timestamp = toChartTimestampSeconds(),
        rate = commandedRateUnits,
        isTemp = tempRate > 0,
        duration = null
    )
}

internal fun BasalRateChangeHistoryLog.toBasalDataPoint(): BasalDataPoint? {
    val effectiveRate = when (getChangeType()) {
        BasalRateChangeHistoryLog.ChangeType.TIMED_SEGMENT,
        BasalRateChangeHistoryLog.ChangeType.NEW_PROFILE,
        BasalRateChangeHistoryLog.ChangeType.TEMP_RATE_END,
        BasalRateChangeHistoryLog.ChangeType.PUMP_RESUMED -> {
            if (commandBasalRate > 0f) commandBasalRate else baseBasalRate
        }
        BasalRateChangeHistoryLog.ChangeType.TEMP_RATE_START -> {
            commandBasalRate
        }
        BasalRateChangeHistoryLog.ChangeType.PUMP_SUSPENDED,
        BasalRateChangeHistoryLog.ChangeType.PUMP_SHUT_DOWN,
        null -> {
            commandBasalRate
        }
    }

    if (effectiveRate < 0f) return null

    return BasalDataPoint(
        timestamp = toChartTimestampSeconds(),
        rate = effectiveRate,
        isTemp = getChangeType() == BasalRateChangeHistoryLog.ChangeType.TEMP_RATE_START,
        duration = null
    )
}

data class CarbEvent(
    val timestamp: Long,       // Seconds since 1970, the real moment
    val grams: Int,            // Carbohydrate grams
    val note: String? = null   // Optional note (e.g., "meal", "snack")
)

data class ModeEvent(
    val timestamp: Long,       // Seconds since 1970, the real moment
    val mode: TherapyMode,     // Sleep, Exercise, or Standard
    val duration: Int?,        // Duration in minutes (null = ongoing)
    val seqId: Long = 0        // The number of the record it comes from
)

enum class TherapyMode {
    SLEEP,
    EXERCISE,
    STANDARD
}

data class ChartPreviewData(
    val cgmDataPoints: List<CgmDataPoint>,
    val bolusEvents: List<BolusEvent> = emptyList(),
    val basalDataPoints: List<BasalDataPoint> = emptyList(),
    val carbEvents: List<CarbEvent> = emptyList(),
    val modeEvents: List<ModeEvent> = emptyList(),
    val currentTimeSeconds: Long? = null,
    /** What the tiles learn from, to say how long insulin and battery last. */
    val pumpRecords: PumpRecords? = null,
    /** The newest record of Control-IQ's own cycle, for its forecast. */
    val cycle: CycleGuess? = null,
)

data class BasalInterval(
    val startTimestamp: Long,
    val endTimestamp: Long,
    val rate: Float,
    val isTemp: Boolean
)

enum class TimeRange(val label: String, val hours: Int) {
    THREE_HOURS("3h", 3),
    SIX_HOURS("6h", 6),
    TWELVE_HOURS("12h", 12),
    TWENTY_FOUR_HOURS("24h", 24)
}

internal fun String.toTimeRangeOrNull(): TimeRange? {
    return TimeRange.values().firstOrNull { it.name == this }
}

// --- Reading ----------------------------------------------------------------------------------------------------------

/** Everything the chart draws from, as the pump writes it. The boluses are among [CarbLogs]. */
private val ChartLogs: List<Class<out HistoryLog>> = CgmReadingHistoryLogs + CarbLogs + listOf(
    BasalDeliveryHistoryLog::class.java,
    BasalRateChangeHistoryLog::class.java,
    TempRateActivatedHistoryLog::class.java,
    TempRateCompletedHistoryLog::class.java,
    PumpingSuspendedHistoryLog::class.java,
    PumpingResumedHistoryLog::class.java,
    HypoMinimizerSuspendHistoryLog::class.java,
    HypoMinimizerResumeHistoryLog::class.java,
    DailyBasalHistoryLog::class.java,
) + ClockChangeLogs

/** What the history says, in real moments. */
@Immutable
internal data class ChartRecords(
    val readings: List<CgmDataPoint> = emptyList(),
    val boluses: List<BolusEvent> = emptyList(),
    val carbs: List<CarbEvent> = emptyList(),
    val basal: List<BasalDataPoint> = emptyList(),
    val modes: List<ModeEvent> = emptyList(),
    /** When the pump wrote anything at all, in order. Where that is nothing for long, nothing is known. */
    val heard: List<Long> = emptyList(),
    /** The newest record 227: what Control-IQ expects 30 minutes after its reading. */
    val cycle: CycleGuess? = null,
)

/** What the pump writes in some minutes. Hours of it are many more. */
private const val A_FEW_RECORDS = 50L

private val HistoryLog.isClockChange: Boolean get() = this::class.java in ClockChangeLogs

/**
 * By how many seconds the clock was moved after each of [logs], which are in the order of their numbers. The records from
 * before that still show the old time, and would otherwise all move by hours the moment somebody puts the clock right.
 *
 * The record says how far it was moved. Where it does not, that is read from the records before and after, and where that
 * could as well be a pause between two records, or records that are missing, nothing is moved.
 */
internal fun clockMovedAfter(logs: List<HistoryLog>): LongArray {
    val moved = LongArray(logs.size)
    var sum = 0L
    var i = logs.lastIndex
    while (i >= 0) {
        if (!logs[i].isClockChange) {
            moved[i--] = sum
            continue
        }
        // Time and day are two records, one after the other.
        val after = logs.getOrNull(i + 1) ?: logs[i]
        var said: Long? = 0
        while (i >= 0 && logs[i].isClockChange) {
            said = logs[i].clockMovedBy()?.let { by -> said?.plus(by) }
            moved[i--] = sum
        }
        if (said != null) {
            sum += said
            continue
        }
        val before = logs.getOrNull(i) ?: break
        val pause = logs.getOrNull(i - 1)?.let { before.pumpTimeSec - it.pumpTimeSec }
        val writesOften = pause != null && pause in 0..NOTHING_MISSED_SECONDS
        val jump = after.pumpTimeSec - before.pumpTimeSec
        val nothingBetween = after.sequenceNum - before.sequenceNum < A_FEW_RECORDS
        if (nothingBetween && (jump < 0 || (writesOften && jump > 2 * NOTHING_MISSED_SECONDS))) sum += jump
    }
    return moved
}

/** One row of the history as pumpX2 understands it. Null when it does not. */
internal fun HistoryLogItem.read(): HistoryLog? = try {
    HistoryLogParser.LOG_MESSAGE_IDS[typeId]?.getDeclaredConstructor()?.newInstance()?.also { it.parse(cargo) }
} catch (e: Exception) {
    Timber.w(e, "history: record $seqId of type $typeId cannot be read")
    null
}

/**
 * Turns rows into what is drawn. It keeps what it has read, so a new record costs one record and not all of them. (The
 * cache in [HistoryLogItem.parse] is too small for a day.) One for each pump, and not on the main thread.
 */
internal class ChartReader(private val parse: (HistoryLogItem) -> HistoryLog? = HistoryLogItem::read) {
    private var known: Map<Long, HistoryLog?> = emptyMap()

    fun read(rows: List<HistoryLogItem>, pumpTime: PumpTime?): ChartRecords {
        val logs = LinkedHashMap<Long, HistoryLog?>(rows.size * 2)
        for (row in rows) logs[row.seqId] = if (row.seqId in known) known[row.seqId] else parse(row)
        known = logs

        val written = mutableListOf<Pair<HistoryLog, Long>>()
        val boluses = mutableListOf<BolusEvent>()
        val carbs = mutableListOf<CarbEvent>()
        val basal = mutableListOf<BasalDataPoint>()
        val modes = mutableListOf<ModeEvent>()
        val heard = mutableListOf<Long>()
        var cycle: CycleGuess? = null
        val inOrder = logs.values.filterNotNull().sortedBy { it.sequenceNum }
        val moved = clockMovedAfter(inOrder)
        val eaten = eatenCarbs(inOrder)
        // An extended bolus is one bar where it began, with all it has given. The pump writes that down every few minutes anew.
        val extended = extendedBoluses(inOrder.filterIsInstance<BolusDeliveryHistoryLog>()).associateBy { it.id }.toMutableMap()
        inOrder.forEachIndexed { i, log ->
            val at = log.toChartTimestampSeconds(pumpTime) + moved[i]
            heard += at
            when (log) {
                is BolusDeliveryHistoryLog -> {
                    val given = if (log.isExtended) extended.remove(log.bolusID)?.given ?: 0 else log.deliveredTotal
                    if (given > 0) boluses += BolusEvent(
                        timestamp = at,
                        units = given / 1000f,
                        isAutomated = log.bolusSource == BolusDeliveryHistoryLog.BolusSource.CONTROL_IQ_AUTO_BOLUS,
                        bolusType = log.bolusTypes.toString(),
                    )
                }
                is CarbEnteredHistoryLog -> log.carbs.toInt().let { if (it > 0 && log.sequenceNum in eaten) carbs += CarbEvent(at, it) }
                is BasalDeliveryHistoryLog -> log.toBasalDataPoint()?.let { basal += it.copy(timestamp = at) }
                is BasalRateChangeHistoryLog -> log.toBasalDataPoint()?.let { basal += it.copy(timestamp = at) }
                // Changes back to standard are kept: they are what ends a sleep or exercise stretch.
                is ControlIQUserModeChangeHistoryLog -> modes += ModeEvent(
                    timestamp = at,
                    mode = when (UserModeType.fromId(log.currentUserMode)) {
                        UserModeType.SLEEP -> TherapyMode.SLEEP
                        UserModeType.EXERCISE -> TherapyMode.EXERCISE
                        else -> TherapyMode.STANDARD
                    },
                    duration = null,
                    seqId = log.sequenceNum,
                )
                is ControlIQCycleHistoryLog -> cycle = CycleGuess(at, log.predictedGlucoseX100)
                else -> written += log to at
            }
        }
        return ChartRecords(
            readings = recordedReadings(written).map { it.point },
            boluses = boluses.sortedBy { it.timestamp },
            carbs = carbs.sortedBy { it.timestamp },
            basal = basal.distinctBy { Triple(it.timestamp, it.rate, it.isTemp) }.sortedBy { it.timestamp },
            modes = modes.sortedBy { it.timestamp },
            heard = heard.sorted(),
            cycle = cycle,
        )
    }

    private var sure: Long? = null

    /**
     * Without the mode that was switched on before [since], if records are missing after it: the one that ended it may be
     * among them. Once it is sure it stays so. New records do not come in order, and it must not blink with each.
     */
    suspend fun checked(records: ChartRecords, since: Long, holesAfter: suspend (Long) -> List<HistoryLogHole>): ChartRecords {
        val old = records.modes.lastOrNull { it.timestamp < since }?.takeIf { it.mode != TherapyMode.STANDARD } ?: return records
        if (sure == old.seqId) return records
        val isMissing = try {
            holesAfter(old.seqId).isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "history: what is missing cannot be told")
            true
        }
        if (isMissing) return records.copy(modes = records.modes - old)
        sure = old.seqId
        return records
    }
}

/** New records come in by the thousand while the history is read from the pump. This often is still at once for the eye. */
private const val READ_EVERY_MS = 500L

/**
 * The question [query] goes to the database again only when [since] changes. What it finds is worked out away from the main
 * thread, and the last result stays meanwhile. [since] is on the pump's clock.
 */
@Composable
private fun rememberRecords(history: HistoryLogViewModel, since: Long, query: () -> List<LiveData<List<HistoryLogItem>>>): ChartRecords = key(history) {
    val pumpTime = rememberUpdatedState(LocalDataStore.current.pumpTime.observeAsState().value)
    val rows = rememberUpdatedState(remember(since) { query() }.map { it.observeAsState().value })
    val from = rememberUpdatedState(since)
    var records by remember { mutableStateOf(ChartRecords()) }
    LaunchedEffect(Unit) {
        val reader = ChartReader()
        snapshotFlow { rows.value to pumpTime.value }.distinctUntilChanged().conflate().collect { (found, time) ->
            if (found.any { it == null }) return@collect
            records = withContext(Dispatchers.Default) {
                reader.checked(reader.read(found.flatMap { it.orEmpty() }, time), momentOf(from.value, time), history::readHolesSince)
            }
            delay(READ_EVERY_MS)
        }
    }
    records
}

private fun momentOf(pumpSeconds: Long, pumpTime: PumpTime?): Long = pumpTime.real(Dates.fromJan12008EpochSecondsToDate(pumpSeconds)).epochSecond

/** What a day can hold: each reading, and after a restart of the pump all of them once more, maybe twice. */
private const val DAY_OF_READINGS = 900

/** The sensor readings of the last day, for the time in range. */
@Composable
internal fun rememberDayOfReadings(history: HistoryLogViewModel?): List<CgmDataPoint> =
    if (history == null) emptyList() else rememberRecords(history, 0) {
        listOf(history.latestItemsForTypes(CgmReadingHistoryLogs, DAY_OF_READINGS), history.latestItemsForTypes(ClockChangeLogs, 10))
    }.readings

/** The history is asked from a round time on, so that it is the same question for a while. */
private const val ASK_AGAIN_SECONDS = 600L

/** From one end of the world to the other the clocks differ by this much. */
private const val FARTHEST_FLIGHT_SECONDS = 26L * 3600L

@Composable
private fun rememberChartRecords(history: HistoryLogViewModel, timeRange: TimeRange, end: Long): ChartRecords {
    val pumpTime by LocalDataStore.current.pumpTime.observeAsState()
    val start = Instant.ofEpochSecond(end - timeRange.hours * 3600L - LONGEST_SILENCE_SECONDS)
    val shown = Math.floorDiv(Dates.fromInstantToJan12008EpochSeconds(pumpTime.shows(start)), ASK_AGAIN_SECONDS) * ASK_AGAIN_SECONDS
    // What the pump wrote before its clock was put forward carries an earlier time. It belongs on the chart all the same.
    val lastClockChange = remember(history) { history.latestItemsForTypes(ClockChangeLogs, 1) }.observeAsState().value
    val change = (lastClockChange ?: return ChartRecords()).firstOrNull()
    val wasSet = change != null && change.pumpTimeSec >= shown - FARTHEST_FLIGHT_SECONDS
    val since = if (wasSet) shown - FARTHEST_FLIGHT_SECONDS else shown
    return rememberRecords(history, since) {
        listOf(
            history.itemsForTypesSince(ChartLogs, since),
            // The mode that is on may have been switched on long before the chart begins.
            history.latestItemsForTypes(listOf(ControlIQUserModeChangeHistoryLog::class.java), 60),
            // Control-IQ writes its own record every five minutes. Only the newest is of use, and it is the one that moves the chart's end.
            history.latestItemsForTypes(listOf(ControlIQCycleHistoryLog::class.java), 2),
        )
    }
}

// --- How far the history tells ----------------------------------------------------------------------------------------

/** The pump writes at least once an hour. A longer silence means that records are missing. */
internal const val LONGEST_SILENCE_SECONDS = 90L * 60L

/** With a sensor the pump writes every five minutes, so up to this long after the last record nothing has been missed. */
internal const val NOTHING_MISSED_SECONDS = 10L * 60L

/** What is known of the time: [times] are the moments the pump wrote something, and after the last of them all is known up to [until]. */
internal class Heard(times: List<Long>, private val until: Long) {
    private val times = times.sorted()

    /** What was so at [moment] is known to have stayed so up to here, unless the pump writes otherwise before. */
    fun upTo(moment: Long): Long {
        val before = times.lastOrNull { it <= moment } ?: return moment
        if (moment - before > LONGEST_SILENCE_SECONDS) return moment
        var t = moment
        for (next in times) {
            if (next <= t) continue
            if (next - t > LONGEST_SILENCE_SECONDS) return t
            t = next
        }
        return if (until - t > LONGEST_SILENCE_SECONDS) t else maxOf(t, until)
    }
}

/**
 * Up to when all is known that the pump did. While it is connected and every one of its records is here, that is now.
 * Otherwise it is the newest record and a little more. Once known stays known: new records come in all the time, and the
 * chart must not shrink and grow with each.
 */
@Composable
private fun rememberKnownUntil(history: HistoryLogViewModel?, end: Long): Long {
    if (history == null) return end
    val ds = LocalDataStore.current
    val connected by ds.pumpConnected.observeAsState()
    val pumpTime by ds.pumpTime.observeAsState()
    val onPump by ds.historyLogStatus.observeAsState()
    val newest by remember(history) { history.latest }.observeAsState()
    // An answer from before the page was opened can be hours old.
    val oldAnswer = remember(history) { ds.historyLogStatus.value }
    var complete by remember(history) { mutableLongStateOf(0L) }
    val kept = newest ?: return complete
    val status = onPump
    val isComplete = connected == true && status != null && status !== oldAnswer && kept.seqId >= status.lastSequenceNum
    SideEffect { if (isComplete && end > complete) complete = end }
    return minOf(end, maxOf(if (isComplete) end else complete, momentOf(kept.pumpTimeSec, pumpTime) + NOTHING_MISSED_SECONDS))
}

/** The rate is only drawn for as long as the history shows that nothing else has been missed. */
internal fun buildBasalIntervals(
    startTimeSeconds: Long,
    currentTimeSeconds: Long,
    basalDataPoints: List<BasalDataPoint>,
    heard: Heard,
): List<BasalInterval> {
    val points = basalDataPoints.filter { it.timestamp <= currentTimeSeconds }.sortedBy { it.timestamp }
    return points.mapIndexedNotNull { i, point ->
        val from = max(point.timestamp, startTimeSeconds)
        val next = points.getOrNull(i + 1)?.timestamp ?: currentTimeSeconds
        if (next <= from) return@mapIndexedNotNull null
        val to = minOf(next, heard.upTo(point.timestamp))
        if (to > from) BasalInterval(from, to, point.rate, point.isTemp) else null
    }
}

/**
 * Everything the chart draws for the last [timeRange], up to now. "Now" moves on every minute while the screen is
 * open, so new readings appear at the right-hand edge. That moves the picture and reads nothing.
 */
@Composable
fun rememberGlucoseChartData(
    historyLogViewModel: HistoryLogViewModel?,
    timeRange: TimeRange,
    previewData: ChartPreviewData? = null,
): GlucoseChartData {
    val minute = intervalOf(60)
    val end = remember(minute, timeRange, previewData) { previewData?.currentTimeSeconds ?: Instant.now().epochSecond }
    val start = end - timeRange.hours * 3600L

    val records = when {
        previewData != null -> remember(previewData) { previewData.records() }
        historyLogViewModel != null -> rememberChartRecords(historyLogViewModel, timeRange, end)
        else -> remember { ChartRecords() }
    }
    val knownUntil = if (previewData != null) end else rememberKnownUntil(historyLogViewModel, end)
    return remember(records, start, end, knownUntil) {
        val heard = Heard(records.heard, knownUntil)
        GlucoseChartData(
            start = start,
            end = end,
            readings = records.readings,
            boluses = records.boluses,
            carbs = records.carbs,
            basal = buildBasalIntervals(start, end, records.basal, heard),
            modes = buildModeIntervals(records.modes, start, end, heard),
            cycle = records.cycle,
        )
    }
}

private fun ChartPreviewData.records() = ChartRecords(
    cgmDataPoints, bolusEvents, carbEvents, basalDataPoints, modeEvents,
    heard = (cgmDataPoints.map { it.timestamp } + basalDataPoints.map { it.timestamp }).sorted(),
    cycle = cycle,
)
