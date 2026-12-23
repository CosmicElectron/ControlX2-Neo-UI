package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import java.time.Instant

// The times inside the pump's answers, for the phone and the watch. A pump that has no time to give sends zero, which is
// not a time. See PumpMoments for how they become real moments.

const val READING_TIME = "reading"
const val BOLUS_TIME = "bolus"
const val SENSOR_TIME = "sensor"
const val TEMP_RATE_TIME = "temp rate"
const val EXTENDED_BOLUS_TIME = "extended bolus"

/** When the sensor took this reading, on the pump's clock. */
fun CurrentEGVGuiDataResponse.sentTime(): Instant? =
    bgReadingTimestampSeconds.takeIf { it > 0 }?.let { Dates.fromJan12008EpochSecondsToDate(it) }

fun PumpMoments.put(message: CurrentEGVGuiDataResponse, now: Instant = Instant.now()): Instant? = put(READING_TIME, message.sentTime(), now)

/** The end of the last bolus. */
fun PumpMoments.put(message: LastBolusStatusAbstractResponse, now: Instant = Instant.now()): Instant? =
    put(BOLUS_TIME, message.timestampInstant.takeIf { message.timestamp > 0 }, now)

/** When the sensor was started. */
fun PumpMoments.put(message: CGMStatusResponse, now: Instant = Instant.now()): Instant? =
    put(SENSOR_TIME, message.sensorStartedTimestampInstant.takeIf { message.sensorStartedTimestamp > 0 }, now)

/** When the temp rate that runs now was started. */
fun PumpMoments.put(message: TempRateResponse, now: Instant = Instant.now()): Instant? =
    put(TEMP_RATE_TIME, message.startTimeInstant.takeIf { message.active && message.startTimeRaw > 0 }, now)

/** When the extended bolus that runs was begun. */
fun ExtendedBolusStatusResponse.sentTime(): Instant? = timestamp.takeIf { it > 0 }?.let { Dates.fromJan12008EpochSecondsToDate(it) }

fun ExtendedBolusStatusV2Response.sentTime(): Instant? = timestamp.takeIf { it > 0 }?.let { Dates.fromJan12008EpochSecondsToDate(it) }

fun PumpMoments.put(message: ExtendedBolusStatusResponse, now: Instant = Instant.now()): Instant? = put(EXTENDED_BOLUS_TIME, message.sentTime(), now)

fun PumpMoments.put(message: ExtendedBolusStatusV2Response, now: Instant = Instant.now()): Instant? = put(EXTENDED_BOLUS_TIME, message.sentTime(), now)
