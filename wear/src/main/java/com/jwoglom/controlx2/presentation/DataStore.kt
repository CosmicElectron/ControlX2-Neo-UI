package com.jwoglom.controlx2.presentation

import androidx.lifecycle.MutableLiveData
import com.jwoglom.controlx2.presentation.navigation.PumpSetupStage
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import timber.log.Timber
import java.time.Instant

class DataStore {
    val connectionStatus = MutableLiveData<String>()
    /** What is being done about the link to the pump. Null until the service that holds it has said so. */
    val linkState = MutableLiveData<com.jwoglom.controlx2.shared.LinkState?>()
    val pumpConnected = MutableLiveData<Boolean>()
    val pumpLastConnectionTimestamp = MutableLiveData<Instant>()
    val pumpLastMessageTimestamp = MutableLiveData<Instant>()
    // False once the phone (or the watch's own pump service) has left a connection check without an answer.
    // Null until the first check has run its course.
    val phoneAnswers = MutableLiveData<Boolean>()
    // From the pump's name, which comes with every connection check. Kept in StatePrefs between starts.
    val pumpModel = MutableLiveData<KnownDeviceModel?>()
    // Short pump serial id (last 3 digits of BT device name). Reactive mirror
    // of `WearPrefs.currentPumpSid()` so Compose screens can recompose when a
    // pump pairs for the first time without the user navigating away and back.
    // `-1` means "no pump has ever been bound on this install".
    val currentPumpSid = MutableLiveData<Int>(-1)

    val glucoseUnitPreference = MutableLiveData<GlucoseUnit>()
    val batteryPercent = MutableLiveData<Int>()
    val iobUnits = MutableLiveData<Double>()
    val cartridgeRemainingUnits = MutableLiveData<Int>()
    val cartridgeRemainingEstimate = MutableLiveData<Boolean>()
    // When iobUnits was heard. It works off by the hour, so an old figure must not pass for the one of now.
    val iobHeardAt = MutableLiveData<Instant?>()
    val lastBolus = MutableLiveData<LastBolusStatusAbstractResponse>()
    // When it ended, as a real moment. Times of the pump go through StoredTimes.kt and are never set directly.
    val lastBolusAt = MutableLiveData<Instant?>()
    val controlIQStatus = MutableLiveData<String>()
    val controlIQMode = MutableLiveData<UserMode>()
    val basalRate = MutableLiveData<String>()
    // The whole answer, for the rate of the profile (the Basal page and the temp rate need it, basalRate does not carry it).
    val basalStatusResponse = MutableLiveData<CurrentBasalStatusResponse>()
    var basalStatus = MutableLiveData<BasalStatus>()
    // Temp-rate state, populated from TempRateResponse (refreshed on entry to
    // the watch TempBasalScreen + every poll after set/cancel). Mirrors mobile
    // DataStore.tempRateActive / tempRateDetails. `basalStatus` also exposes
    // TEMP_RATE / ZERO_TEMP_RATE, but tempRateActive gives us the boolean
    // directly and tempRateDetails carries the percent + duration for display.
    val tempRateActive = MutableLiveData<Boolean>()
    val tempRateDetails = MutableLiveData<TempRateResponse>()
    val tempRateStarted = MutableLiveData<Instant?>()
    // When the pump last said what its home screen shows: basal, Control-IQ and the arrow come with it.
    val homeHeardAt = MutableLiveData<Instant?>()
    val cgmSessionState = MutableLiveData<String>()
    val cgmSensorStarted = MutableLiveData<Instant?>()
    val cgmTransmitterStatus = MutableLiveData<String>()
    val cgmReading = MutableLiveData<Int>()
    // When the sensor took cgmReading (a real moment, not the pump's clock face), and what the pump thinks of it.
    val cgmReadingTime = MutableLiveData<Instant?>()
    val cgmReadingStatus = MutableLiveData<CurrentEGVGuiDataResponse.EGVStatus?>()
    val cgmDelta = MutableLiveData<Int>()
    // The readings this watch has heard in the last hours, for the glucose chart. See ui/chart/GlucoseTrace.kt.
    val cgmTrace = MutableLiveData<List<CgmDataPoint>>()
    val cgmStatusText = MutableLiveData<String>()
    val cgmHighLowState = MutableLiveData<String>()
    val cgmDeltaArrow = MutableLiveData<String>()
    val idpManager = MutableLiveData<IDPManager?>(IDPManager())
    // Active alerts / alarms / reminders / CGM alerts, as the phone keeps them: a malfunction is never hidden by another
    // alert, and each answer has its own age. Add to it with heard(message).
    val notificationBundle = MutableLiveData<NotificationBundle>(PumpAlerts())

    // What the pump's clock shows, and the real moments of the times it has sent. See StoredTimes.kt.
    val pumpTime = MutableLiveData<PumpTime?>()
    var moments = PumpMoments()
        private set

    /** What the pump's clock showed before the app was started again. Only a start: the pump is asked right away. */
    fun startWithClock(known: PumpTime?, confirmed: Instant?) {
        moments = PumpMoments(known, confirmed)
        pumpTime.value = known
    }

    /** The name in Bluetooth of the pump that all of this is about. */
    var pumpName: String? = null

    /** Tells which pump the phone is connected to. When it is another one than before, nothing that the last one said is true of it. */
    fun pumpIs(name: String) {
        if (name.isBlank() || name == pumpName) return
        if (pumpName != null) forgetPump()
        pumpName = name
    }

    private fun forgetPump() {
        startWithClock(null, null)
        listOf(
            batteryPercent, iobUnits, iobHeardAt, cartridgeRemainingUnits, cartridgeRemainingEstimate, lastBolus, lastBolusAt, controlIQStatus,
            controlIQMode, basalRate, basalStatusResponse, basalStatus, tempRateActive, tempRateDetails, tempRateStarted, homeHeardAt,
            cgmSessionState, cgmSensorStarted, cgmTransmitterStatus, cgmReading, cgmReadingTime, cgmReadingStatus, cgmDelta, cgmTrace,
            cgmStatusText, cgmHighLowState, cgmDeltaArrow,
        ).forEach { it.value = null }
        idpManager.value = IDPManager()
        notificationBundle.value = PumpAlerts()
    }

    // Watch-as-pump-host pairing flow state (populated only when DeviceRole.PUMP_HOST).
    val pumpSetupStage = MutableLiveData<PumpSetupStage>()
    val pumpFinderPumps = MutableLiveData<List<Pair<String, String>>>()
    val setupDeviceName = MutableLiveData<String>()
    val setupPairingCodeType = MutableLiveData<PairingCodeType>()
    val pumpReadyState = MutableLiveData<PumpReadyState>()
    val pumpPairingError = MutableLiveData<String?>()

    private fun <T> MutableLiveData<T>.logOnChange(fieldName: String) {
        var initialized = false
        var previous: Any? = null
        observeForever { current ->
            if (!initialized || previous != current) {
                Timber.i("DataStore.$fieldName=$current")
                previous = current
                initialized = true
            }
        }
    }

    init {
        connectionStatus.logOnChange("connectionStatus")
        pumpConnected.logOnChange("pumpConnected")
        pumpLastConnectionTimestamp.logOnChange("pumpLastConnectionTimestamp")
        pumpLastMessageTimestamp.logOnChange("pumpLastMessageTimestamp")
        phoneAnswers.logOnChange("phoneAnswers")
        pumpModel.logOnChange("pumpModel")
        currentPumpSid.logOnChange("currentPumpSid")

        batteryPercent.logOnChange("batteryPercent")
        iobUnits.logOnChange("iobUnits")
        cartridgeRemainingUnits.logOnChange("cartridgeRemainingUnits")
        cartridgeRemainingEstimate.logOnChange("cartridgeRemainingEstimate")
        lastBolusAt.logOnChange("lastBolusAt")
        controlIQStatus.logOnChange("controlIQStatus")
        controlIQMode.logOnChange("controlIQMode")
        basalRate.logOnChange("basalRate")
        basalStatus.logOnChange("basalStatus")
        tempRateActive.logOnChange("tempRateActive")
        tempRateDetails.logOnChange("tempRateDetails")
        cgmSessionState.logOnChange("cgmSessionState")
        cgmTransmitterStatus.logOnChange("cgmTransmitterStatus")
        cgmReading.logOnChange("cgmLastReading")
        cgmReadingTime.logOnChange("cgmReadingTime")
        pumpTime.logOnChange("pumpTime")
        cgmReadingStatus.logOnChange("cgmReadingStatus")
        cgmDelta.logOnChange("cgmDelta")
        cgmStatusText.logOnChange("cgmStatusText")
        cgmHighLowState.logOnChange("cgmHighLowState")
        cgmDeltaArrow.logOnChange("cgmDeltaArrow")
        idpManager.logOnChange("idpManager")
        notificationBundle.logOnChange("notificationBundle")

        pumpSetupStage.logOnChange("pumpSetupStage")
        pumpFinderPumps.logOnChange("pumpFinderPumps")
        setupDeviceName.logOnChange("setupDeviceName")
        setupPairingCodeType.logOnChange("setupPairingCodeType")
        pumpReadyState.logOnChange("pumpReadyState")
        pumpPairingError.logOnChange("pumpPairingError")

    }
}
