package com.jwoglom.controlx2.presentation

import androidx.lifecycle.MutableLiveData
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.shortTime
import com.jwoglom.controlx2.shared.util.shortTimeAgo
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Instant
import java.time.temporal.ChronoUnit

// The times the pump sends, put into the store as real moments. The answers come in any order: a glucose reading is often
// there before the pump has said what its clock shows, and every time in the store is put right once it has.

private const val READING = "reading"
private const val BOLUS = "bolus"
private const val SENSOR = "sensor"
private const val TEMP_RATE = "temp rate"

/** The pump says what its clock shows. */
fun DataStore.takePumpTime(message: TimeSinceResetResponse, cached: Boolean, now: Instant = Instant.now()) {
    timeSinceResetResponse.value = message
    // An answer from the cache shows the clock of up to half a minute ago. Better than nothing, but no more.
    if (cached && pumpTime.value != null) return
    moments.clockShows(PumpTime(message, now))
    if (pumpTime.value == moments.time) return
    pumpTime.value = moments.time
    cgmReadingTime.move(moments[READING])
    lastBolusAt.move(moments[BOLUS])
    cgmSensorStarted.move(moments[SENSOR])
    tempRateStarted.move(moments[TEMP_RATE])
    lastBolusStatus.move(lastBolusLine())
    showSensorEnd()
}

private fun <T> MutableLiveData<T>.move(to: T?) {
    if (value != to) value = to
}

fun DataStore.takeReadingTime(message: CurrentEGVGuiDataResponse, now: Instant = Instant.now()) {
    val sent = message.bgReadingTimestampSeconds.takeIf { it > 0 }?.let { Dates.fromJan12008EpochSecondsToDate(it) }
    cgmReadingTime.value = moments.put(READING, sent, now)
}

fun DataStore.takeLastBolus(message: LastBolusStatusAbstractResponse, now: Instant = Instant.now()) {
    lastBolusAt.value = moments.put(BOLUS, message.timestampInstant.takeIf { message.timestamp > 0 }, now)
    lastBolus.value = message
    lastBolusStatus.value = lastBolusLine()
}

/** "2.50u at 3:05pm" */
private fun DataStore.lastBolusLine(): String? = lastBolusAt.value?.let { at ->
    lastBolus.value?.let { "${twoDecimalPlaces1000Unit(it.deliveredVolume)}u at ${shortTime(at)}" }
}

fun DataStore.takeSensorStart(message: CGMStatusResponse, now: Instant = Instant.now()) {
    val sent = message.sensorStartedTimestampInstant.takeIf { message.sensorStartedTimestamp > 0 }
    cgmSensorStarted.value = moments.put(SENSOR, sent, now)
    cgmSensorRuns = message.sessionState == CGMStatusResponse.SessionState.SESSION_ACTIVE
    showSensorEnd()
}

private fun DataStore.showSensorEnd() {
    val end = cgmSensorStarted.value?.takeIf { cgmSensorRuns }?.plus(10, ChronoUnit.DAYS)
    cgmSessionExpireRelative.value = end?.let { shortTimeAgo(it, suffix = "left") } ?: ""
    cgmSessionExpireExact.value = end?.let { shortTime(it) } ?: ""
}

fun DataStore.takeTempRate(message: TempRateResponse, now: Instant = Instant.now()) {
    tempRateStarted.value = moments.put(TEMP_RATE, message.startTimeInstant.takeIf { message.active && message.startTimeRaw > 0 }, now)
    tempRateActive.value = message.active
    tempRateDetails.value = message
}
