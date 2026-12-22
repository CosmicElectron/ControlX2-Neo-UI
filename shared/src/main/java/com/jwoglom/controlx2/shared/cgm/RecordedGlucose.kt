package com.jwoglom.controlx2.shared.cgm

import com.jwoglom.controlx2.shared.design.READS_HIGH
import com.jwoglom.controlx2.shared.design.READS_LOW
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl2HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataGxHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog.GlucoseValueStatus
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog

/** The pump's log entries that carry a sensor reading. */
val CgmReadingHistoryLogs: List<Class<out HistoryLog>> = listOf(
    DexcomG6CGMHistoryLog::class.java,
    DexcomG7CGMHistoryLog::class.java,
    CgmDataGxHistoryLog::class.java,
    CgmDataFsl2HistoryLog::class.java,
    CgmDataFsl3HistoryLog::class.java,
)

/**
 * The glucose in a record of the pump's history, in mg/dL. Null when there was no reading.
 *
 * Outside of what the sensor can measure the pump writes down 0, and says in the status on which side it was. That is
 * [READS_LOW] or [READS_HIGH] here. Left out, the lowest and the highest readings would be gaps.
 */
fun HistoryLog.recordedGlucose(): Int? = when (this) {
    is DexcomG6CGMHistoryLog -> glucoseOf(currentGlucoseDisplayValue, glucoseValueStatusRaw)
    is DexcomG7CGMHistoryLog -> glucoseOf(currentGlucoseDisplayValue, glucoseValueStatusRaw)
    is CgmDataFsl2HistoryLog -> glucoseOf(value, status)
    is CgmDataFsl3HistoryLog -> glucoseOf(value, status)
    // From old pump software. What its status means is not known.
    is CgmDataGxHistoryLog -> value.takeIf { it > 0 }
    else -> null
}

/** For a Libre the status is one byte. PumpX2 reads the kind of reading, which comes after it, as a part of it. */
private fun glucoseOf(value: Int, status: Int): Int? = when (GlucoseValueStatus.fromId(status and 0xFF)) {
    GlucoseValueStatus.DO_NOT_SHOW -> null
    GlucoseValueStatus.SPECIAL_LOW -> if (value > 0) value else READS_LOW
    GlucoseValueStatus.SPECIAL_HIGH -> if (value > 0) value else READS_HIGH
    else -> value.takeIf { it > 0 }
}
