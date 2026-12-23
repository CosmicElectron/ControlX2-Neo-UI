package com.jwoglom.controlx2.presentation

import androidx.lifecycle.MutableLiveData
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.history.ExtendedBolusAnswer
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.controlStream.DetectingCartridgeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.ExitFillTubingModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillTubingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.PumpingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import timber.log.Timber
import java.time.Instant

class DataStore {
    val pumpConnected = MutableLiveData<Boolean>()
    val pumpLastConnectionTimestamp = MutableLiveData<Instant>()
    val pumpLastMessageTimestamp = MutableLiveData<Instant>()
    val watchConnected = MutableLiveData<Boolean>()

    val pumpSetupStage = MutableLiveData<PumpSetupStage>(PumpSetupStage.WAITING_PUMP_FINDER_INIT)
    val pumpFinderPumps = MutableLiveData<List<Pair<String, String>>>() // pump name, pump MAC
    val setupDeviceName = MutableLiveData<String>()
    val pumpReadyState = MutableLiveData<PumpReadyState>()
    val setupPairingCodeType = MutableLiveData<PairingCodeType>()
    val pumpSid = MutableLiveData<Int>()
    val setupDeviceModel = MutableLiveData<String>()
    val pumpCriticalError = MutableLiveData<PumpCriticalErrorState?>()
    /** The setup was finished once, but no code for the pump is saved any more. Every attempt to connect stops there. */
    val pairingCodeMissing = MutableLiveData(false)
    /** What is being done about the link. Null until the service that holds it has said so. */
    val linkState = MutableLiveData<LinkState?>()
    /** "name=address" of a pump that Android itself still has paired and does not let go of. The user has to remove it there. */
    val pumpStillBonded = MutableLiveData<String?>()

    val notificationBundle = MutableLiveData<NotificationBundle>(PumpAlerts())
    val batteryPercent = MutableLiveData<Int>()
    val batteryCharging = MutableLiveData<Boolean>()
    val iobUnits = MutableLiveData<Double>()
    val cartridgeRemainingUnits = MutableLiveData<Int>()
    val cartridgeRemainingEstimate = MutableLiveData<Boolean>()
    val lastBolusStatus = MutableLiveData<String?>()
    /** The pump's full answer about the last bolus. */
    val lastBolus = MutableLiveData<LastBolusStatusAbstractResponse>()
    val lastBolusAt = MutableLiveData<Instant?>()
    /** What the pump last said about its extended bolus, with its start as a real moment. Null before the first answer. */
    val extendedBolus = MutableLiveData<ExtendedBolusAnswer?>()
    val controlIQStatus = MutableLiveData<String>()
    val controlIQMode = MutableLiveData<UserMode>()
    val controlIQEnabled = MutableLiveData<Boolean>()
    val controlIQWeight = MutableLiveData<Int>()
    val controlIQWeightUnit = MutableLiveData<String>()
    val controlIQTotalDailyInsulin = MutableLiveData<Int>()
    val basalRate = MutableLiveData<String>()
    /** The pump's full answer about basal: the rate now, and the profile's own rate that a temp rate is worked out from. */
    val currentBasal = MutableLiveData<CurrentBasalStatusResponse>()
    var basalStatus = MutableLiveData<BasalStatus>()
    var tempRateActive = MutableLiveData<Boolean>()
    var tempRateDetails = MutableLiveData<TempRateResponse>()
    val tempRateStarted = MutableLiveData<Instant?>()
    val pumpGlobalsResponse = MutableLiveData<PumpGlobalsResponse>()
    val controlIQInfoResponse = MutableLiveData<ControlIQInfoAbstractResponse>()
    val controlIQSleepScheduleResponse = MutableLiveData<ControlIQSleepScheduleResponse>()
    val globalMaxBolusSettingsResponse = MutableLiveData<GlobalMaxBolusSettingsResponse>()
    val basalLimitSettingsResponse = MutableLiveData<BasalLimitSettingsResponse>()
    val cgmSessionState = MutableLiveData<CGMSessionState>()
    val cgmSessionExpireRelative = MutableLiveData<String>()
    val cgmSessionExpireExact = MutableLiveData<String>()
    val cgmTransmitterStatus = MutableLiveData<String>()
    val cgmReading = MutableLiveData<Int>()
    /** When the sensor took [cgmReading], and whether the pump says that the number can be used. */
    val cgmReadingTime = MutableLiveData<Instant?>()
    val cgmReadingStatus = MutableLiveData<CurrentEGVGuiDataResponse.EGVStatus?>()
    val cgmSensorStarted = MutableLiveData<Instant?>()
    val cgmDelta = MutableLiveData<Int>()
    val cgmStatusText = MutableLiveData<String>()
    val cgmHighLowState = MutableLiveData<String>()
    val cgmDeltaArrow = MutableLiveData<String>()
    val cgmSetupG6TxId = MutableLiveData<String>()
    val cgmSetupG6SensorCode = MutableLiveData<String>()
    val cgmSetupG7SensorCode = MutableLiveData<String>()
    val savedG7PairingCode = MutableLiveData<Int>()
    val idpManager = MutableLiveData<IDPManager?>(IDPManager())

    val tempRatePercentRawValue = MutableLiveData<String?>()
    val tempRateMinutesRawValue = MutableLiveData<String?>()
    val tempRateHoursRawValue = MutableLiveData<String?>()

    val timeSinceResetResponse = MutableLiveData<TimeSinceResetResponse>()

    /** What the pump's clock showed when it was last asked. Turns the pump's times into real ones, see [PumpTime]. */
    val pumpTime = MutableLiveData<PumpTime?>()

    /** Behind every time of the pump in this store. Written by StoredTimes.kt only. */
    internal val moments = PumpMoments()
    internal var cgmSensorRuns = false
    val loadStatusResponse = MutableLiveData<LoadStatusResponse>()

    val inChangeCartridgeMode = MutableLiveData<Boolean>()
    val inFillTubingMode = MutableLiveData<Boolean>()
    val enterChangeCartridgeState = MutableLiveData<EnterChangeCartridgeModeStateStreamResponse>()
    val detectingCartridgeState = MutableLiveData<DetectingCartridgeStateStreamResponse>()
    val fillTubingState = MutableLiveData<FillTubingStateStreamResponse>()
    val exitFillTubingState = MutableLiveData<ExitFillTubingModeStateStreamResponse>()
    val fillCannulaState = MutableLiveData<FillCannulaStateStreamResponse>()
    val pumpingState = MutableLiveData<PumpingStateStreamResponse>()

    val historyLogStatus = MutableLiveData<HistoryLogStatusResponse>()

    val historyLogCache = MutableLiveData<MutableMap<Long, HistoryLog>>(mutableMapOf())
    val debugMessageCache = MutableLiveData<List<Pair<Message, Instant>>>()
    val debugPromptAwaitingResponses = MutableLiveData<MutableSet<String>>()

    val glucoseUnitPreference = MutableLiveData<GlucoseUnit>()

    private fun <T> MutableLiveData<T>.logOnChange(fieldName: String) {
        var initialized = false
        var previous: Any? = null
        observeForever { current ->
            if (!initialized || previous != current) {
                Timber.d("DataStore.$fieldName=$current")
                previous = current
                initialized = true
            }
        }
    }

    init {
        pumpConnected.logOnChange("pumpConnected")
        pumpLastConnectionTimestamp.logOnChange("pumpLastConnectionTimestamp")
        pumpLastMessageTimestamp.logOnChange("pumpLastMessageTimestamp")
        watchConnected.logOnChange("watchConnected")

        pumpSetupStage.logOnChange("setupStage")
        pumpFinderPumps.logOnChange("pumpFinderPumps")
        setupDeviceName.logOnChange("setupDeviceName")
        setupPairingCodeType.logOnChange("setupPairingCodeType")
        pumpSid.logOnChange("pumpSid")
        setupDeviceModel.logOnChange("setupDeviceModel")
        pumpCriticalError.logOnChange("pumpCriticalError")

        notificationBundle.logOnChange("notificationBundle")
        batteryPercent.logOnChange("batteryPercent")
        batteryCharging.logOnChange("batteryCharging")
        iobUnits.logOnChange("iobUnits")
        cartridgeRemainingUnits.logOnChange("cartridgeRemainingUnits")
        cartridgeRemainingEstimate.logOnChange("cartridgeRemainingEstimate")
        lastBolusStatus.logOnChange("lastBolusStatus")
        lastBolus.logOnChange("lastBolus")
        lastBolusAt.logOnChange("lastBolusAt")
        extendedBolus.logOnChange("extendedBolus")
        controlIQStatus.logOnChange("controlIQStatus")
        controlIQMode.logOnChange("controlIQMode")
        controlIQEnabled.logOnChange("controlIQEnabled")
        controlIQWeight.logOnChange("controlIQWeight")
        controlIQWeightUnit.logOnChange("controlIQWeightUnit")
        controlIQTotalDailyInsulin.logOnChange("controlIQTotalDailyInsulin")
        basalRate.logOnChange("basalRate")
        currentBasal.logOnChange("currentBasal")
        basalStatus.logOnChange("basalStatus")
        tempRateActive.logOnChange("tempRateActive")
        tempRateDetails.logOnChange("tempRateDetails")
        pumpGlobalsResponse.logOnChange("pumpGlobalsResponse")
        controlIQInfoResponse.logOnChange("controlIQInfoResponse")
        controlIQSleepScheduleResponse.logOnChange("controlIQSleepScheduleResponse")
        globalMaxBolusSettingsResponse.logOnChange("globalMaxBolusSettingsResponse")
        basalLimitSettingsResponse.logOnChange("basalLimitSettingsResponse")
        cgmSessionState.logOnChange("cgmSessionState")
        cgmSessionExpireRelative.logOnChange("cgmSessionExpireRelative")
        cgmSessionExpireExact.logOnChange("cgmSessionExpireExact")
        cgmTransmitterStatus.logOnChange("cgmTransmitterStatus")
        cgmReading.logOnChange("cgmReading")
        cgmReadingTime.logOnChange("cgmReadingTime")
        cgmReadingStatus.logOnChange("cgmReadingStatus")
        cgmSensorStarted.logOnChange("cgmSensorStarted")
        cgmDelta.logOnChange("cgmDelta")
        cgmStatusText.logOnChange("cgmStatusText")
        cgmHighLowState.logOnChange("cgmHighLowState")
        cgmDeltaArrow.logOnChange("cgmDeltaArrow")
        cgmSetupG6TxId.logOnChange("cgmSetupG6TxId")
        cgmSetupG6SensorCode.logOnChange("cgmSetupG6SensorId")
        cgmSetupG7SensorCode.logOnChange("cgmSetupG7SensorId")
        savedG7PairingCode.logOnChange("savedG7PairingCode")
        idpManager.logOnChange("idpManager")

        tempRatePercentRawValue.logOnChange("tempRatePercentRawValue")
        tempRateMinutesRawValue.logOnChange("tempRateMinutesRawValue")
        tempRateHoursRawValue.logOnChange("tempRateHoursRawValue")

        timeSinceResetResponse.logOnChange("timeSinceResetResponse")
        pumpTime.logOnChange("pumpTime")
        loadStatusResponse.logOnChange("loadStatusResponse")

        inChangeCartridgeMode.logOnChange("inChangeCartridgeMode")
        inFillTubingMode.logOnChange("inFillTubingMode")
        enterChangeCartridgeState.logOnChange("enterChangeCartridgeState")
        detectingCartridgeState.logOnChange("detectingCartridgeState")
        fillTubingState.logOnChange("fillTubingState")
        exitFillTubingState.logOnChange("exitFillTubingState")
        fillCannulaState.logOnChange("fillCannulaState")
        pumpingState.logOnChange("pumpingState")

        historyLogStatus.logOnChange("historyLogStatus")

        historyLogCache.logOnChange("historyLogCache")
        debugMessageCache.logOnChange("debugMessageCache")
        debugPromptAwaitingResponses.logOnChange("debugPromptAwaitingResponses")

        glucoseUnitPreference.logOnChange("glucoseUnitPreference")
    }

}

/**
 * Coalesced pump-critical-error state held by [DataStore.pumpCriticalError].
 * Same `presentation.name` arriving repeatedly bumps `occurrences`/`lastSeenAt`
 * rather than replacing — see MainActivity's FROM_PUMP_PUMP_CRITICAL_ERROR handler.
 */
data class PumpCriticalErrorState(
    val presentation: ErrorPresentation,
    val firstSeenAt: Instant,
    val lastSeenAt: Instant,
    val occurrences: Int,
    val errorStage: PumpSetupStage?,
)
