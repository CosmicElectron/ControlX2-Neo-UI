package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse

// How the answers of the pump are read into what the pages and the notification show. The pages (MainActivity, into the DataStore) and the
// notification (PumpLastsKeeper) read them the same way, by these functions.

/** Whether the battery is charging. Null when the answer does not say: the old one does not, and that is not the same as "no". */
internal fun chargingOf(message: CurrentBatteryAbstractResponse): Boolean? = (message as? CurrentBatteryV2Response)?.isCharging

/** What the home screen of the pump shows about the basal. */
internal fun basalStatusOf(icon: HomeScreenMirrorResponse.BasalStatusIcon?): BasalStatus = when (icon) {
    HomeScreenMirrorResponse.BasalStatusIcon.BASAL -> BasalStatus.ON
    HomeScreenMirrorResponse.BasalStatusIcon.ZERO_BASAL -> BasalStatus.ZERO
    HomeScreenMirrorResponse.BasalStatusIcon.TEMP_RATE -> BasalStatus.TEMP_RATE
    HomeScreenMirrorResponse.BasalStatusIcon.ZERO_TEMP_RATE -> BasalStatus.ZERO_TEMP_RATE
    HomeScreenMirrorResponse.BasalStatusIcon.SUSPEND -> BasalStatus.PUMP_SUSPENDED
    HomeScreenMirrorResponse.BasalStatusIcon.HYPO_SUSPEND_BASAL_IQ -> BasalStatus.BASALIQ_SUSPENDED
    HomeScreenMirrorResponse.BasalStatusIcon.INCREASE_BASAL -> BasalStatus.CONTROLIQ_INCREASED
    HomeScreenMirrorResponse.BasalStatusIcon.ATTENUATED_BASAL -> BasalStatus.CONTROLIQ_REDUCED
    else -> BasalStatus.UNKNOWN
}

/** Units per hour. */
internal fun basalRateOf(message: CurrentBasalStatusResponse): Double = message.currentBasalRate / 1000.0
