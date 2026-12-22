package com.jwoglom.controlx2.presentation

import androidx.lifecycle.MutableLiveData
import com.jwoglom.controlx2.shared.util.BOLUS_TIME
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.READING_TIME
import com.jwoglom.controlx2.shared.util.SENSOR_TIME
import com.jwoglom.controlx2.shared.util.TEMP_RATE_TIME
import com.jwoglom.controlx2.shared.util.put
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Instant

// The times the pump sends, put into the store as real moments, as the phone does it. The answers come in any order: a
// glucose reading is often there before the pump has said what its clock shows, and every time in the store is put right
// once it has. StatePrefs does the same for what the watch keeps between starts.

/** The pump says what its clock shows. */
fun DataStore.takePumpTime(message: TimeSinceResetResponse, cached: Boolean, now: Instant = Instant.now()) {
    // An answer from the phone's memory shows the clock of up to half a minute ago. Better than nothing, but no more.
    if (cached && moments.time != null) return
    moments.clockShows(PumpTime(message, now))
    if (pumpTime.value == moments.time) return
    pumpTime.value = moments.time
    cgmReadingTime.move(moments[READING_TIME])
    lastBolusAt.move(moments[BOLUS_TIME])
    cgmSensorStarted.move(moments[SENSOR_TIME])
    tempRateStarted.move(moments[TEMP_RATE_TIME])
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
}

fun DataStore.takeSensorStart(message: CGMStatusResponse, now: Instant = Instant.now()) {
    cgmSensorStarted.value = moments.put(message, now)
}

fun DataStore.takeTempRate(message: TempRateResponse, now: Instant = Instant.now()) {
    tempRateStarted.value = moments.put(message, now)
    tempRateActive.value = message.active
    tempRateDetails.value = message
}
