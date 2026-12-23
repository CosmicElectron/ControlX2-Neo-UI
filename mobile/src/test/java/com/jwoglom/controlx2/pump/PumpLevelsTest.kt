package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.BasalStatusIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How the pages and the notification read the answers of the pump. */
class PumpLevelsTest {
    @Test
    fun theBasalStatusIsWhatTheHomeScreenOfThePumpShows() {
        assertEquals(BasalStatus.ON, basalStatusOf(BasalStatusIcon.BASAL))
        assertEquals(BasalStatus.ZERO, basalStatusOf(BasalStatusIcon.ZERO_BASAL))
        assertEquals(BasalStatus.TEMP_RATE, basalStatusOf(BasalStatusIcon.TEMP_RATE))
        assertEquals(BasalStatus.ZERO_TEMP_RATE, basalStatusOf(BasalStatusIcon.ZERO_TEMP_RATE))
        assertEquals(BasalStatus.PUMP_SUSPENDED, basalStatusOf(BasalStatusIcon.SUSPEND))
        assertEquals(BasalStatus.BASALIQ_SUSPENDED, basalStatusOf(BasalStatusIcon.HYPO_SUSPEND_BASAL_IQ))
        assertEquals(BasalStatus.CONTROLIQ_INCREASED, basalStatusOf(BasalStatusIcon.INCREASE_BASAL))
        assertEquals(BasalStatus.CONTROLIQ_REDUCED, basalStatusOf(BasalStatusIcon.ATTENUATED_BASAL))
        assertEquals(BasalStatus.UNKNOWN, basalStatusOf(BasalStatusIcon.HIDE))
        assertEquals(BasalStatus.UNKNOWN, basalStatusOf(null))
    }

    @Test
    fun theOldBatteryAnswerDoesNotSayWhetherItIsCharging() {
        assertNull(chargingOf(CurrentBatteryV1Response(60, 60)))
        assertEquals(true, chargingOf(CurrentBatteryV2Response(60, 60, 1, 0, 0, 0, 0)))
        assertEquals(false, chargingOf(CurrentBatteryV2Response(60, 60, 0, 0, 0, 0, 0)))
    }

    @Test
    fun theRateIsInUnitsAnHour() {
        assertEquals(0.85, basalRateOf(CurrentBasalStatusResponse(850, 850, 0)), 1e-9)
    }
}
