package com.jwoglom.controlx2.presentation.screens.sections.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse.UserModeType
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl2HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataGxHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQUserModeChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HypoMinimizerResumeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HypoMinimizerSuspendHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingResumedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateCompletedHistoryLog
import timber.log.Timber
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.max

// Reads the pump's history log and shapes it for the glucose chart. The drawing is in GlucoseChart.kt.

/** The pump's log entries that carry a sensor reading. */
val CgmReadingHistoryLogs = listOf(
    DexcomG6CGMHistoryLog::class.java,
    DexcomG7CGMHistoryLog::class.java,
    CgmDataGxHistoryLog::class.java,
    CgmDataFsl2HistoryLog::class.java,
    CgmDataFsl3HistoryLog::class.java
)

data class CgmDataPoint(
    val timestamp: Long,
    val value: Float
)

internal fun HistoryLog.toChartTimestampSeconds(): Long {
    return pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(pumpTimeSec)).epochSecond
}

internal fun HistoryLogItem.toCgmDataPoint(): CgmDataPoint? {
    val parsed = parse()
    // PumpX2 1.8.8+: FSL2/FSL3 use the same post-header layout as Gx (see parse() in pumpx2-messages).
    val value = when (parsed) {
        is DexcomG6CGMHistoryLog -> parsed.currentGlucoseDisplayValue.toFloat()
        is DexcomG7CGMHistoryLog -> parsed.currentGlucoseDisplayValue.toFloat()
        is CgmDataGxHistoryLog -> parsed.value.toFloat()
        is CgmDataFsl2HistoryLog -> parsed.value.toFloat()
        is CgmDataFsl3HistoryLog -> parsed.value.toFloat()
        else -> null
    }

    if (value == null || value <= 0f) {
        return null
    }

    // Tandem history-log times need the same pump-local timezone correction used elsewhere.
    val timestamp = parsed.toChartTimestampSeconds()
    return CgmDataPoint(
        timestamp = timestamp,
        value = value
    )
}

private fun formatDebugTimestamp(timestampSeconds: Long): String {
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(timestampSeconds * 1000L))
}

private const val BASAL_LOOKBACK_SECONDS = 30L * 60L

data class BolusEvent(
    val timestamp: Long,       // Pump time in seconds
    val units: Float,          // Insulin units delivered
    val isAutomated: Boolean,  // True if Control-IQ auto-bolus
    val bolusType: String      // Type identifier
)

private data class BolusChartData(
    val events: List<BolusEvent>,
    val rawLogCount: Int,
    val zeroUnitCount: Int,
    val parseFailureCount: Int,
    val sampleFailureSeqIds: List<Long>
)

private data class BasalChartData(
    val events: List<BasalDataPoint>,
    val rawLogCount: Int,
    val parseFailureCount: Int,
    val sampleFailureSeqIds: List<Long>,
    val rawEntries: List<BasalHistoryDebugEntry>
)

private data class BasalHistoryDebugEntry(
    val seqId: Long,
    val timestamp: Long,
    val details: String
)

data class BasalDataPoint(
    val timestamp: Long,       // Pump time in seconds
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
    val timestamp: Long,       // Pump time in seconds
    val grams: Int,            // Carbohydrate grams
    val note: String? = null   // Optional note (e.g., "meal", "snack")
)

data class ModeEvent(
    val timestamp: Long,       // Pump time in seconds
    val mode: TherapyMode,     // Sleep, Exercise, or Standard
    val duration: Int?         // Duration in minutes (null = ongoing)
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
    val pumpRecords: PumpRecords? = null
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

@Composable
private fun rememberCgmChartData(
    historyLogViewModel: HistoryLogViewModel?,
    timeRange: TimeRange
): List<CgmDataPoint> {
    val cgmData = remember(historyLogViewModel, timeRange) {
        historyLogViewModel?.latestItemsForTypes(
            CgmReadingHistoryLogs,
            // Calculate how many data points we need (CGM reading every 5 min)
            (timeRange.hours * 60 / 5) + 20  // Extra buffer
        )
    }?.observeAsState(emptyList())

    return remember(cgmData?.value, timeRange) {
        cgmData?.value?.mapNotNull { dao -> dao.toCgmDataPoint() }?.reversed() ?: emptyList()
    }
}

@Composable
private fun rememberBolusData(
    historyLogViewModel: HistoryLogViewModel?,
    timeRange: TimeRange
): BolusChartData {
    val bolusHistoryLogs = remember(historyLogViewModel, timeRange) {
        historyLogViewModel?.latestItemsForTypes(
            listOf(BolusDeliveryHistoryLog::class.java),
            // Estimate: ~10-30 boluses per day, get enough for time range
            (timeRange.hours * 2) + 10
        )
    }?.observeAsState()

    val bolusChartData = remember(bolusHistoryLogs?.value, timeRange) {
        val rawLogs = bolusHistoryLogs?.value ?: emptyList()
        val events = mutableListOf<BolusEvent>()
        var zeroUnitCount = 0
        var parseFailureCount = 0
        val sampleFailureSeqIds = mutableListOf<Long>()

        rawLogs.forEach { dao ->
            try {
                val parsed = dao.parse()
                if (parsed is BolusDeliveryHistoryLog) {
                    val units = parsed.deliveredTotal / 1000f
                    if (units > 0f) {
                        val bolusSource = parsed.bolusSource
                        val isAutomated = bolusSource == BolusDeliveryHistoryLog.BolusSource.CONTROL_IQ_AUTO_BOLUS
                        val bolusType = parsed.bolusTypes.toString()
                        val timestamp = parsed.toChartTimestampSeconds()
                        events += BolusEvent(
                            timestamp = timestamp,
                            units = units,
                            isAutomated = isAutomated,
                            bolusType = bolusType
                        )
                    } else {
                        zeroUnitCount++
                    }
                } else {
                    parseFailureCount++
                    if (sampleFailureSeqIds.size < 5) sampleFailureSeqIds += dao.seqId
                }
            } catch (e: Exception) {
                parseFailureCount++
                if (sampleFailureSeqIds.size < 5) sampleFailureSeqIds += dao.seqId
            }
        }

        BolusChartData(
            events = events.reversed(),
            rawLogCount = rawLogs.size,
            zeroUnitCount = zeroUnitCount,
            parseFailureCount = parseFailureCount,
            sampleFailureSeqIds = sampleFailureSeqIds
        )
    }

    val sourceLogSignature = remember(bolusChartData, timeRange) {
        listOf(
            timeRange.label,
            bolusChartData.rawLogCount,
            bolusChartData.events.size,
            bolusChartData.zeroUnitCount,
            bolusChartData.parseFailureCount,
            bolusChartData.sampleFailureSeqIds.joinToString(",")
        ).joinToString("|")
    }
    var lastSourceLogSignature by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sourceLogSignature) {
        if (lastSourceLogSignature == sourceLogSignature) return@LaunchedEffect
        lastSourceLogSignature = sourceLogSignature
        Timber.i(
            "GlucoseChart bolus source: range=%s rawLogs=%d parsedEvents=%d zeroUnits=%d parseFailures=%d sampleFailureSeqIds=%s",
            timeRange.label,
            bolusChartData.rawLogCount,
            bolusChartData.events.size,
            bolusChartData.zeroUnitCount,
            bolusChartData.parseFailureCount,
            bolusChartData.sampleFailureSeqIds
        )
        bolusChartData.events.take(5).forEachIndexed { index, event ->
            Timber.i(
                "GlucoseChart bolus event[%d]: ts=%d (%s) units=%.3f auto=%s type=%s",
                index,
                event.timestamp,
                formatDebugTimestamp(event.timestamp),
                event.units,
                event.isAutomated,
                event.bolusType
            )
        }
    }

    return bolusChartData
}

@Composable
private fun rememberBasalData(
    historyLogViewModel: HistoryLogViewModel?,
    timeRange: TimeRange,
    startTimeSeconds: Long,
    currentTimeSeconds: Long
): BasalChartData {
    // Use all basal-related history log types so logging and charting reflect actual delivery records.
    val basalClasses = listOf(
        BasalDeliveryHistoryLog::class.java,
        BasalRateChangeHistoryLog::class.java,
        TempRateActivatedHistoryLog::class.java,
        TempRateCompletedHistoryLog::class.java,
        PumpingSuspendedHistoryLog::class.java,
        PumpingResumedHistoryLog::class.java,
        HypoMinimizerSuspendHistoryLog::class.java,
        HypoMinimizerResumeHistoryLog::class.java,
        DailyBasalHistoryLog::class.java
    )

    val dataStore = LocalDataStore.current
    val reportedPumpTimeSec = dataStore.timeSinceResetResponse.observeAsState().value?.currentTime
    val basalHistoryLogs = remember(historyLogViewModel, startTimeSeconds, currentTimeSeconds, reportedPumpTimeSec) {
        val currentPumpTimeSec = reportedPumpTimeSec ?: HistoryLogViewModel.estimateCurrentPumpTimeSec()
        val rangeSeconds = currentTimeSeconds - startTimeSeconds
        val minPumpTimeSec = currentPumpTimeSec - rangeSeconds - BASAL_LOOKBACK_SECONDS
        historyLogViewModel?.itemsForTypesSince(
            basalClasses,
            minPumpTimeSec
        )
    }?.observeAsState()

    val basalChartData = remember(basalHistoryLogs?.value, timeRange, startTimeSeconds, currentTimeSeconds) {
        val rawLogs = basalHistoryLogs?.value ?: emptyList()
        val lookbackStartTimeSeconds = startTimeSeconds - BASAL_LOOKBACK_SECONDS
        val events = mutableListOf<BasalDataPoint>()
        val rawEntries = mutableListOf<BasalHistoryDebugEntry>()
        var parseFailureCount = 0
        val sampleFailureSeqIds = mutableListOf<Long>()

        rawLogs.forEach { dao: HistoryLogItem ->
            try {
                val parsed = dao.parse()

                when (parsed) {
                    is BasalDeliveryHistoryLog -> {
                        val timestamp = parsed.toChartTimestampSeconds()
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = timestamp,
                            details = "type=BasalDeliveryHistoryLog commandedRateSource=${parsed.commandedRateSource} commandedRate=${parsed.commandedRate} profileBasalRate=${parsed.profileBasalRate} algorithmRate=${parsed.algorithmRate} tempRate=${parsed.tempRate}"
                        )
                        parsed.toBasalDataPoint()
                            ?.takeIf { it.timestamp in lookbackStartTimeSeconds..currentTimeSeconds }
                            ?.let(events::add)
                    }
                    is BasalRateChangeHistoryLog -> {
                        val timestamp = parsed.toChartTimestampSeconds()
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = timestamp,
                            details = "type=BasalRateChangeHistoryLog changeType=${parsed.changeType} changeTypeId=${parsed.changeTypeId} commandBasalRate=${parsed.commandBasalRate} baseBasalRate=${parsed.baseBasalRate} maxBasalRate=${parsed.maxBasalRate} insulinDeliveryProfile=${parsed.insulinDeliveryProfile}"
                        )
                        parsed.toBasalDataPoint()
                            ?.takeIf { it.timestamp in lookbackStartTimeSeconds..currentTimeSeconds }
                            ?.let(events::add)
                    }
                    is TempRateActivatedHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=TempRateActivatedHistoryLog percent=${parsed.percent} duration=${parsed.duration} tempRateId=${parsed.tempRateId}"
                        )
                    }
                    is TempRateCompletedHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=TempRateCompletedHistoryLog tempRateId=${parsed.tempRateId} timeLeft=${parsed.timeLeft}"
                        )
                    }
                    is PumpingSuspendedHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=PumpingSuspendedHistoryLog reason=${parsed.reason} reasonId=${parsed.reasonId} insulinAmount=${parsed.insulinAmount}"
                        )
                    }
                    is PumpingResumedHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=PumpingResumedHistoryLog insulinAmount=${parsed.insulinAmount}"
                        )
                    }
                    is HypoMinimizerSuspendHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=HypoMinimizerSuspendHistoryLog"
                        )
                    }
                    is HypoMinimizerResumeHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=HypoMinimizerResumeHistoryLog"
                        )
                    }
                    is DailyBasalHistoryLog -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=DailyBasalHistoryLog dailyTotalBasal=${parsed.dailyTotalBasal} lastBasalRate=${parsed.lastBasalRate} iob=${parsed.iob} finalEventForDay=${parsed.finalEventForDay} batteryChargeRaw=${parsed.batteryChargeRaw} lipoMv=${parsed.lipoMv}"
                        )
                    }
                    else -> {
                        rawEntries += BasalHistoryDebugEntry(
                            seqId = dao.seqId,
                            timestamp = parsed.toChartTimestampSeconds(),
                            details = "type=${parsed.javaClass.simpleName} unexpectedForBasal=true"
                        )
                        parseFailureCount++
                        if (sampleFailureSeqIds.size < 5) sampleFailureSeqIds += dao.seqId
                    }
                }
            } catch (e: Exception) {
                rawEntries += BasalHistoryDebugEntry(
                    seqId = dao.seqId,
                    timestamp = dao.pumpTimeLocal().atZone(ZoneId.systemDefault()).toEpochSecond(),
                    details = "parseFailure=${e.javaClass.simpleName}:${e.message ?: ""}"
                )
                parseFailureCount++
                if (sampleFailureSeqIds.size < 5) sampleFailureSeqIds += dao.seqId
            }
        }

        BasalChartData(
            events = events
                .filter { it.timestamp in lookbackStartTimeSeconds..currentTimeSeconds }
                .distinctBy { Triple(it.timestamp, it.rate, it.isTemp) }
                .sortedBy { it.timestamp },
            rawLogCount = rawLogs.size,
            parseFailureCount = parseFailureCount,
            sampleFailureSeqIds = sampleFailureSeqIds,
            rawEntries = rawEntries
                .filter { it.timestamp in lookbackStartTimeSeconds..currentTimeSeconds }
                .sortedBy { it.timestamp }
        )
    }

    val sourceLogSignature = remember(basalChartData, timeRange) {
        listOf(
            timeRange.label,
            basalChartData.rawLogCount,
            basalChartData.events.size,
            basalChartData.parseFailureCount,
            basalChartData.sampleFailureSeqIds.joinToString(",")
        ).joinToString("|")
    }
    var lastSourceLogSignature by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sourceLogSignature) {
        if (lastSourceLogSignature == sourceLogSignature) return@LaunchedEffect
        lastSourceLogSignature = sourceLogSignature
        Timber.i(
            "GlucoseChart basal source: range=%s leadInSeconds=%d rawLogs=%d parsedEvents=%d parseFailures=%d sampleFailureSeqIds=%s",
            timeRange.label,
            BASAL_LOOKBACK_SECONDS,
            basalChartData.rawLogCount,
            basalChartData.events.size,
            basalChartData.parseFailureCount,
            basalChartData.sampleFailureSeqIds
        )
        basalChartData.events.take(8).forEachIndexed { index, event ->
            Timber.i(
                "GlucoseChart basal event[%d]: ts=%d (%s) rate=%.3f temp=%s duration=%s",
                index,
                event.timestamp,
                formatDebugTimestamp(event.timestamp),
                event.rate,
                event.isTemp,
                event.duration?.toString() ?: "null"
            )
        }
    }

    return basalChartData
}

@Composable
private fun rememberCarbData(
    historyLogViewModel: HistoryLogViewModel?,
    timeRange: TimeRange
): List<CarbEvent> {
    // Carbs are recorded in CarbEnteredHistoryLog
    val carbHistoryLogs = remember(historyLogViewModel, timeRange) {
        historyLogViewModel?.latestItemsForTypes(
            listOf(CarbEnteredHistoryLog::class.java),
            (timeRange.hours * 2) + 10
        )
    }?.observeAsState()

    return remember(carbHistoryLogs?.value, timeRange) {
        carbHistoryLogs?.value?.mapNotNull { dao ->
            try {
                val parsed = dao.parse()
                if (parsed is CarbEnteredHistoryLog) {
                    val carbs = parsed.carbs.toInt()

                    if (carbs > 0) {
                        val timestamp = parsed.toChartTimestampSeconds()
                        CarbEvent(
                            timestamp = timestamp,
                            grams = carbs,
                            note = null
                        )
                    } else null
                } else null
            } catch (e: Exception) {
                null
            }
        }?.reversed() ?: emptyList()
    }
}

@Composable
private fun rememberModeData(
    historyLogViewModel: HistoryLogViewModel?,
    timeRange: TimeRange
): List<ModeEvent> {
    // Use ControlIQUserModeChangeHistoryLog to track mode changes
    val modeClasses = listOf(
        ControlIQUserModeChangeHistoryLog::class.java
    )

    val modeHistoryLogs = remember(historyLogViewModel, timeRange) {
        historyLogViewModel?.latestItemsForTypes(
            modeClasses,
            (timeRange.hours * 2) + 10
        )
    }?.observeAsState()

    return remember(modeHistoryLogs?.value, timeRange) {
        modeHistoryLogs?.value?.mapNotNull { dao: HistoryLogItem ->
            try {
                val parsed = dao.parse()
                if (parsed is ControlIQUserModeChangeHistoryLog) {
                    // Get the current user mode using the typed accessor
                    val userModeId = parsed.currentUserMode
                    val userModeType = UserModeType.fromId(userModeId)

                    // Map UserModeType to TherapyMode
                    val mode = when (userModeType) {
                        UserModeType.SLEEP -> TherapyMode.SLEEP
                        UserModeType.EXERCISE -> TherapyMode.EXERCISE
                        else -> TherapyMode.STANDARD
                    }

                    val timestamp = parsed.toChartTimestampSeconds()

                    // Changes back to standard are kept: they are what ends a sleep or exercise stretch.
                    ModeEvent(
                        timestamp = timestamp,
                        mode = mode,
                        duration = null  // Duration not available in ControlIQUserModeChangeHistoryLog
                    )
                } else null
            } catch (e: Exception) {
                null
            }
        }?.reversed() ?: emptyList()
    }
}

internal fun buildBasalIntervals(
    startTimeSeconds: Long,
    currentTimeSeconds: Long,
    basalDataPoints: List<BasalDataPoint>
): List<BasalInterval> {
    if (basalDataPoints.isEmpty()) return emptyList()

    val sortedPoints = basalDataPoints.sortedBy { it.timestamp }
    val inWindowPoints = sortedPoints.filter { it.timestamp in startTimeSeconds..currentTimeSeconds }
    if (inWindowPoints.isEmpty()) return emptyList()

    var activePoint = sortedPoints.lastOrNull { it.timestamp <= startTimeSeconds }
    var intervalStart = startTimeSeconds
    val intervals = mutableListOf<BasalInterval>()

    inWindowPoints.forEach { point ->
        if (activePoint != null && point.timestamp > intervalStart) {
            intervals += BasalInterval(
                startTimestamp = intervalStart,
                endTimestamp = point.timestamp,
                rate = activePoint!!.rate,
                isTemp = activePoint!!.isTemp
            )
        }
        activePoint = point
        intervalStart = max(point.timestamp, startTimeSeconds)
    }

    if (activePoint != null && intervalStart < currentTimeSeconds) {
        intervals += BasalInterval(
            startTimestamp = intervalStart,
            endTimestamp = currentTimeSeconds,
            rate = activePoint!!.rate,
            isTemp = activePoint!!.isTemp
        )
    }

    return intervals
}

/**
 * Everything the chart draws for the last [timeRange], up to now. "Now" moves on every minute while the screen is
 * open, so new readings appear at the right-hand edge.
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

    if (previewData != null) {
        return remember(previewData, start, end) {
            GlucoseChartData(
                start = start,
                end = end,
                readings = previewData.cgmDataPoints,
                boluses = previewData.bolusEvents,
                carbs = previewData.carbEvents,
                basal = buildBasalIntervals(start, end, previewData.basalDataPoints),
                modes = buildModeIntervals(previewData.modeEvents, start, end),
            )
        }
    }

    val readings = rememberCgmChartData(historyLogViewModel, timeRange)
    val boluses = rememberBolusData(historyLogViewModel, timeRange).events
    val basal = rememberBasalData(historyLogViewModel, timeRange, start, end).events
    val carbs = rememberCarbData(historyLogViewModel, timeRange)
    val modes = rememberModeData(historyLogViewModel, timeRange)
    return remember(readings, boluses, basal, carbs, modes, start, end) {
        GlucoseChartData(
            start = start,
            end = end,
            readings = readings,
            boluses = boluses,
            carbs = carbs,
            basal = buildBasalIntervals(start, end, basal),
            modes = buildModeIntervals(modes, start, end),
        )
    }
}
