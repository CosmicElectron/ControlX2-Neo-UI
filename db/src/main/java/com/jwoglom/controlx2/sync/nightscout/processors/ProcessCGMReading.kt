package com.jwoglom.controlx2.sync.nightscout.processors

import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.shared.cgm.CgmReadingHistoryLogs
import com.jwoglom.controlx2.shared.cgm.RecordedReading
import com.jwoglom.controlx2.shared.cgm.recordedGlucose
import com.jwoglom.controlx2.shared.cgm.recordedReadings
import com.jwoglom.controlx2.shared.cgm.sentAgain
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.TimedLog
import com.jwoglom.controlx2.sync.nightscout.TrendArrowCalculator
import com.jwoglom.controlx2.sync.nightscout.UploadHistory
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutApi
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutEntry
import com.jwoglom.controlx2.sync.nightscout.parseOrNull
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import timber.log.Timber
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Process CGM readings (glucose values) for Nightscout upload
 *
 * Handles both Dexcom G6 and G7 CGM readings, and calculates trend
 * direction arrows from recent readings since the pump history logs
 * don't include trend data.
 *
 * What the sensor sends again after a gap or a restart of the pump goes out with the time it was taken ([TimedLog.at]) and with
 * `backfill`, and only when it is not in the history already: a site knows an entry only by its time, to the second, and the
 * two times of one reading are some seconds apart. One whose own time cannot be used is not sent at all.
 */
class ProcessCGMReading(
    nightscoutApi: NightscoutApi,
    historyLogRepo: HistoryLogRepo,
    private val history: UploadHistory,
) : BaseProcessor(nightscoutApi, historyLogRepo) {

    override fun processorType() = ProcessorType.CGM_READING

    override fun supportedTypeIds(): Set<Int> {
        return setOf(
            HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[DexcomG6CGMHistoryLog::class.java] ?: -1,
            HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[DexcomG7CGMHistoryLog::class.java] ?: -1
        ).filter { it != -1 }.toSet()
    }

    override suspend fun process(logs: List<TimedLog>, config: NightscoutSyncConfig): Int = send(logs, config).uploaded

    override suspend fun send(logs: List<TimedLog>, config: NightscoutSyncConfig): Outcome {
        val waiting = mutableSetOf<Long>()
        val here = if (logs.any { it.parseOrNull()?.sentAgain() != null }) readingsAround(logs) else null
        val readings = logs.mapNotNull { item ->
            val log = item.parseOrNull() ?: return@mapNotNull null
            val mgdl = log.recordedGlucose() ?: return@mapNotNull null
            val again = log.sentAgain()
            val isSentAgain = again != null
            // Nobody knows when it was. With the time of writing a site would take it for the reading of now, so it is left out for good.
            if (again?.lateBy == 0L) return@mapNotNull null
            if (isSentAgain && here != null) {
                // The history is read newest first, so the reading as it came the first time may be on its way.
                val before = here.lastOrNull { !it.isSentAgain && it.at < item.at.epochSecond - WELL_BEFORE_SECONDS && it.seqId < item.seqId }?.seqId ?: 0
                if (history.isMoreToCome(before, before = item.seqId)) waiting += item.seqId
                if (item.seqId in waiting || here.none { it.seqId == item.seqId }) return@mapNotNull null
            }
            Reading(item, mgdl, isSentAgain)
        }.sortedBy { it.item.at }

        if (readings.isEmpty()) {
            Timber.d("${processorName()}: No entries to upload")
            return Outcome(0, waiting)
        }

        // Build entries with trend directions calculated from sliding window
        val entries = readings.mapIndexed { index, reading ->
            // Use up to the last 3 readings ending at this one for trend calculation
            val window = readings.subList(maxOf(0, index - 2), index + 1)
                .map { LocalDateTime.ofInstant(it.item.at, ZoneOffset.UTC) to it.mgdl }

            NightscoutEntry.fromTimestamp(
                timestamp = reading.item.at,
                sgv = reading.mgdl,
                direction = TrendArrowCalculator.calculateDirection(window),
                seqId = reading.item.seqId,
                isSentAgain = reading.isSentAgain,
            )
        }

        // Upload to Nightscout
        return Outcome(nightscoutApi.uploadEntries(entries).getOrThrow(), waiting)
    }

    private class Reading(val item: TimedLog, val mgdl: Int, val isSentAgain: Boolean)

    /** All readings of the time that [logs] are about, each once, also those that were sent long ago. */
    private suspend fun readingsAround(logs: List<TimedLog>): List<RecordedReading> {
        val oldest = logs.mapNotNull { it.parseOrNull() }.minOf { it.pumpTimeSec - (it.sentAgain()?.lateBy ?: 0) }
        val known = logs.associate { it.seqId to it.at }
        val items = history.recordsSince(CgmReadingHistoryLogs, oldest - CLOCK_CAN_BE_SET_BY_SECONDS)
        val times = history.times(fromSeqId = items.minOfOrNull { it.seqId } ?: 0)
        return recordedReadings(items.mapNotNull { item ->
            val log = item.parseOrNull() ?: return@mapNotNull null
            val writtenAt = known[item.seqId]?.plusSeconds(log.sentAgain()?.lateBy ?: 0) ?: times.of(item.seqId, item.pumpTimeSec)
            writtenAt?.let { log to it.epochSecond }
        })
    }

    private companion object {
        /** More than the time of writing and that of the reading are apart when it comes at once. */
        const val WELL_BEFORE_SECONDS = 15 * 60L

        /** From one end of the world to the other the clocks differ by this much. */
        const val CLOCK_CAN_BE_SET_BY_SECONDS = 26 * 3600L
    }
}
