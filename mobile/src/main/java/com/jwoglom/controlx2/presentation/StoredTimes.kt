package com.jwoglom.controlx2.presentation

import androidx.lifecycle.MutableLiveData
import com.jwoglom.controlx2.shared.history.toAnswer
import com.jwoglom.controlx2.shared.util.BOLUS_TIME
import com.jwoglom.controlx2.shared.util.EXTENDED_BOLUS_TIME
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.READING_TIME
import com.jwoglom.controlx2.shared.util.SENSOR_TIME
import com.jwoglom.controlx2.shared.util.TEMP_RATE_TIME
import com.jwoglom.controlx2.shared.util.put
import com.jwoglom.controlx2.shared.util.shortTime
import com.jwoglom.controlx2.shared.util.shortTimeAgo
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Instant
import java.time.temporal.ChronoUnit

// The times the pump sends, put into the store as real moments. The answers come in any order: a glucose reading is often
// there before the pump has said what its clock shows, and every time in the store is put right once it has.

/** The pump says what its clock shows. */
fun DataStore.takePumpTime(message: TimeSinceResetResponse, cached: Boolean, now: Instant = Instant.now()) {
    timeSinceResetResponse.value = message
    // An answer from the cache shows the clock of up to half a minute ago. Better than nothing, but no more.
    if (cached && pumpTime.value != null) return
    moments.clockShows(PumpTime(message, now))
    if (pumpTime.value == moments.time) return
    pumpTime.value = moments.time
    cgmReadingTime.move(moments[READING_TIME])
    lastBolusAt.move(moments[BOLUS_TIME])
    cgmSensorStarted.move(moments[SENSOR_TIME])
    tempRateStarted.move(moments[TEMP_RATE_TIME])
    extendedBolus.value?.let { answer -> moments[EXTENDED_BOLUS_TIME].let { if (it != answer.startedAt) extendedBolus.value = answer.copy(startedAt = it) } }
    lastBolusStatus.move(lastBolusLine())
    showSensorEnd()
}

private fun <T> MutableLiveData<T>.move(to: T?) {
    if (value != to) value = to
}

fun DataStore.takeReadingTime(message: CurrentEGVGuiDataResponse, now: Instant = Instant.now()) {
    cgmReadingTime.value = moments.put(message, now)
}

fun DataStore.takeLastBolus(message: LastBolusStatusAbstractResponse, now: Instant = Instant.now()) {
    lastBolusAt.value = moments.put(message, now)
    lastBolus.value = message
    lastBolusStatus.value = lastBolusLine()
}

/** The extended bolus that runs, as the pump says. Its start is put into the store as a real moment, like every other time. */
fun DataStore.takeExtendedBolus(message: ExtendedBolusStatusResponse, now: Instant = Instant.now()) {
    extendedBolus.value = message.toAnswer(moments.put(message, now), now)
}

fun DataStore.takeExtendedBolus(message: ExtendedBolusStatusV2Response, now: Instant = Instant.now()) {
    extendedBolus.value = message.toAnswer(moments.put(message, now), now)
}

/** "2.50u at 3:05pm" */
private fun DataStore.lastBolusLine(): String? = lastBolusAt.value?.let { at ->
    lastBolus.value?.let { "${twoDecimalPlaces1000Unit(it.deliveredVolume)}u at ${shortTime(at)}" }
}

fun DataStore.takeSensorStart(message: CGMStatusResponse, now: Instant = Instant.now()) {
    cgmSensorStarted.value = moments.put(message, now)
    cgmSensorRuns = message.sessionState == CGMStatusResponse.SessionState.SESSION_ACTIVE
    showSensorEnd()
}

private fun DataStore.showSensorEnd() {
    val end = cgmSensorStarted.value?.takeIf { cgmSensorRuns }?.plus(10, ChronoUnit.DAYS)
    cgmSessionExpireRelative.value = end?.let { shortTimeAgo(it, suffix = "left") } ?: ""
    cgmSessionExpireExact.value = end?.let { shortTime(it) } ?: ""
}

fun DataStore.takeTempRate(message: TempRateResponse, now: Instant = Instant.now()) {
    tempRateStarted.value = moments.put(message, now)
    tempRateActive.value = message.active
    tempRateDetails.value = message
}
