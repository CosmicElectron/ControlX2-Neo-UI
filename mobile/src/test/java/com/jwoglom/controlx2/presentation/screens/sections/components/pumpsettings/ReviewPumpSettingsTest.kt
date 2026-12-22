package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse.WeightUnit as LibraryUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review: each of these fails and shows a defect. */
class ReviewPumpSettingsTest {
    /** The bytes of a real pump set to kilograms, from pumpX2's ControlIQInfoV1ResponseTest. The unit byte is 2. */
    @Test
    fun aRealPumpInKilogramsCanBeRead() {
        val pump = ControlIQInfoV1Response().apply { parse(byteArrayOf(1, 0x8c.toByte(), 0, 2, 0x4b, 0, 0, 0, 4, 0)) }
        // as MainActivity.onPumpMessageReceived does it
        val stored = when (pump.weightUnit) {
            LibraryUnit.POUNDS -> "lbs"
            LibraryUnit.KILOGRAMS -> "kg"
            else -> ""
        }
        val plan = ciqPlan(CiqNow(pump.closedLoopEnabled, pump.weight, weightUnitOf(stored), tdiFromPump(pump.totalDailyInsulin)), enabled = false)
        assertTrue("$plan", plan is CiqPlan.Ready)
    }

    /** pumpX2's SetPumpSoundsRequestTest, "allVibrate_cgmAlertHypoRepeat", captured from Tandem's own app: 0,3,3,3,3,3,0,3,-128. */
    @Test
    fun theCgmSoundIsMarkedAsChangedTheWayTandemsAppDoes() {
        val allVibrate = soundsNow(PumpGlobalsResponse(0, 500, 2000, 0, 0, 3, 3, 3, 3, 3, 3, 3))
        assertArrayEquals(byteArrayOf(0, 3, 3, 3, 3, 3, 0, 3, -128), cgmSoundsRequest(allVibrate, CgmSound.HYPO_REPEAT).cargo)
    }

    /** Tandem's support page "Basal Limit Feature": "Control-IQ technology is not affected by the Basal Limit." */
    @Test
    fun theBasalLimitDoesNotPromiseToHoldControlIQ() {
        assertFalse(MaxBasalSpec.protects, "Control-IQ included" in MaxBasalSpec.protects)
    }
}
