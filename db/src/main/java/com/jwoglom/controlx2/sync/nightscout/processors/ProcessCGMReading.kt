package com.jwoglom.controlx2.sync.nightscout.processors

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.TrendArrowCalculator
import com.jwoglom.controlx2.sync.nightscout.api.NightscoutApi
import com.jwoglom.controlx2.sync.nightscout.models.NightscoutEntry
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import timber.log.Timber

/**
 * Process CGM readings (glucose values) for Nightscout upload
 *
 * Handles both Dexcom G6 and G7 CGM readings, and calculates trend
 * direction arrows from recent readings since the pump history logs
 * don't include trend data.
 */
class ProcessCGMReading(
    nightscoutApi: NightscoutApi,
    historyLogRepo: HistoryLogRepo
) : BaseProcessor(nightscoutApi, historyLogRepo) {

    override fun processorType() = ProcessorType.CGM_READING

    override fun supportedTypeIds(): Set<Int> {
        return setOf(
            HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[DexcomG6CGMHistoryLog::class.java] ?: -1,
            HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[DexcomG7CGMHistoryLog::class.java] ?: -1
        ).filter { it != -1 }.toSet()
    }

    override suspend fun process(
        logs: List<HistoryLogItem>,
        config: NightscoutSyncConfig
    ): Int {
        if (logs.isEmpty()) {
            return 0
        }

        // Parse all readings first for trend calculation
        val parsedReadings = logs.mapNotNull { item ->
            try {
                val sgv = extractGlucose(item) ?: return@mapNotNull null
                Triple(item, item.pumpTimeLocal(), sgv)
            } catch (e: Exception) {
                Timber.e(e, "Failed to parse CGM reading seqId=${item.seqId}")
                null
            }
        }.sortedBy { it.second }

        if (parsedReadings.isEmpty()) {
            Timber.d("${processorName()}: No entries to upload")
            return 0
        }

        // Build entries with trend directions calculated from sliding window
        val entries = parsedReadings.mapIndexed { index, (item, timestamp, sgv) ->
            // Use up to the last 3 readings ending at this one for trend calculation
            val windowStart = maxOf(0, index - 2)
            val window = parsedReadings.subList(windowStart, index + 1)
                .map { it.second to it.third }

            val direction = TrendArrowCalculator.calculateDirection(window)

            NightscoutEntry.fromTimestamp(
                timestamp = timestamp,
                sgv = sgv,
                direction = direction,
                seqId = item.seqId
            )
        }

        // Upload to Nightscout
        val result = nightscoutApi.uploadEntries(entries)
        return result.getOrThrow()
    }

    private fun extractGlucose(item: HistoryLogItem): Int? {
        return when (val parsed = item.parse()) {
            is DexcomG6CGMHistoryLog -> sgvOf(parsed.currentGlucoseDisplayValue, parsed.glucoseValueStatusRaw)
            is DexcomG7CGMHistoryLog -> sgvOf(parsed.currentGlucoseDisplayValue, parsed.glucoseValueStatusRaw)
            else -> {
                Timber.w("Unexpected CGM type: ${parsed.javaClass.simpleName}")
                null
            }
        }
    }
}

/** What Nightscout shows as "LOW" and "HIGH", as Dexcom's own uploads do. */
internal const val SGV_LOW = 39
internal const val SGV_HIGH = 401

/**
 * The number to upload. Outside of what the sensor can measure the pump writes down 0 and says in the status which side
 * it was. Left out, the lowest and the highest readings would be gaps. Null when there was no reading.
 */
internal fun sgvOf(value: Int, status: Int): Int? = when {
    value > 0 -> value
    status == DexcomG6CGMHistoryLog.GlucoseValueStatus.SPECIAL_LOW.id -> SGV_LOW
    status == DexcomG6CGMHistoryLog.GlucoseValueStatus.SPECIAL_HIGH.id -> SGV_HIGH
    else -> null
}
