package com.jwoglom.controlx2.presentation.ui.basal

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.pump.TempRateNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class BasalTextTest {
    private val now = Instant.parse("2031-03-04T16:30:00Z")
    private val zone = ZoneId.of("UTC")

    @Test
    fun theRateIsWhatTheHomePageSaysAndTheShapeSaysWhatChangesIt() {
        val v = basalView("0.85u", BasalStatus.CONTROLIQ_INCREASED, 800, 850, null)
        assertEquals("0.85", v.rate)
        assertEquals("u/h", v.unit)
        assertEquals("Raised by Control-IQ", v.shape)
        assertEquals(WxTone.ACCENT, v.shapeTone)
    }

    @Test
    fun theProfileRateIsTheProfilesOwnAndSaysWhenItIsTheSame() {
        val differs = basalView("0.85u", BasalStatus.CONTROLIQ_INCREASED, 800, 850, null).profile!!
        assertEquals("0.80", differs.value)
        assertEquals("u/h", differs.unit)
        assertEquals("What the profile gives at this hour", differs.note)
        assertEquals("The same as now", basalView("0.80u", BasalStatus.ON, 800, 800, null).profile!!.note)
        assertNull(basalView("0.80u", BasalStatus.ON, null, null, null).profile)
    }

    @Test
    fun aStoppedPumpSaysSoInsteadOfOnlyZero() {
        val v = basalView("0.00u", BasalStatus.PUMP_SUSPENDED, 800, 0, null)
        assertEquals("Insulin stopped", v.shape)
        assertEquals(WxTone.DANGER, v.shapeTone)
        assertEquals("0.80", v.profile!!.value)
    }

    @Test
    fun aRunningTempRateShowsPercentAndTimeLeft() {
        val temp = TempRateNow(150, now.minusSeconds(600), 60, Duration.ofMinutes(50))
        val row = basalView("1.20u", BasalStatus.TEMP_RATE, 800, 1200, temp).temp!!
        assertEquals("150", row.value)
        assertEquals("%", row.unit)
        assertEquals("50 min left", row.note)
        assertNull(basalView("1.20u", BasalStatus.ON, 800, 1200, null).temp)
    }

    @Test
    fun nothingIsMadeUpBeforeThePumpHasSpoken() {
        val v = basalView(null, null, null, null, null)
        assertNull(v.rate)
        assertNull(v.shape)
        assertNull(v.profile)
        assertTrue(basalSpoken(v).contains("not known yet"))
    }

    @Test
    fun theScreenReaderHearsTheRateTheShapeAndTheProfile() {
        val spoken = basalSpoken(basalView("0.85u", BasalStatus.CONTROLIQ_REDUCED, 900, 850, null))
        assertEquals("Basal 0.85 units per hour, Lowered by Control-IQ. Profile rate 0.90 units per hour", spoken)
    }

    @Test
    fun historyIsInPlainWords() {
        assertEquals("Rate changed to 0.85 u/h", basalEventWords(BasalEvent(BasalEvent.Kind.RATE_CHANGED, now, 850)))
        assertEquals("Rate changed", basalEventWords(BasalEvent(BasalEvent.Kind.RATE_CHANGED, now)))
        assertEquals("Temp rate started", basalEventWords(BasalEvent(BasalEvent.Kind.TEMP_STARTED, now)))
        assertEquals("Temp rate ended", basalEventWords(BasalEvent(BasalEvent.Kind.TEMP_ENDED, now)))
        assertEquals("Insulin stopped", basalEventWords(BasalEvent(BasalEvent.Kind.STOPPED, now)))
        assertEquals("Insulin started", basalEventWords(BasalEvent(BasalEvent.Kind.STARTED, now)))
        assertEquals(WxTone.DANGER, basalEventTone(BasalEvent(BasalEvent.Kind.STOPPED, now)))
        assertEquals("4:12 pm", basalEventWhen(BasalEvent(BasalEvent.Kind.STARTED, Instant.parse("2031-03-04T16:12:00Z")), now, zone))
        assertEquals("Yesterday at 9:05 am", basalEventWhen(BasalEvent(BasalEvent.Kind.STARTED, Instant.parse("2031-03-03T09:05:00Z")), now, zone))
    }

    @Test
    fun aWatchWithoutHistoryDoesNotPromiseOne() {
        assertFalse(NO_BASAL_HISTORY.contains("will", ignoreCase = true))
        assertFalse(NO_BASAL_HISTORY.contains("soon", ignoreCase = true))
        assertTrue(NO_BASAL_HISTORY.startsWith("This watch keeps no basal history"))
    }
}
