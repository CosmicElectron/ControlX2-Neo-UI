package com.jwoglom.controlx2.presentation.screens.sections.components.cgm

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.SetDexcomG7PairingCodeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetG6TransmitterIdRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StartDexcomG6SensorSessionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopDexcomCGMSensorSessionRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** What the CGM page says and sends. A wrong code sent to the pump is as bad as a wrong number. */
class CgmTextTest {
    private val now = Instant.parse("2026-12-22T04:00:00Z")
    private val utc = ZoneOffset.UTC

    // --- The sensor card ----------------------------------------------------------------------------------------------

    @Test
    fun aRunningSensorSaysWhichDayItIsOn() {
        val c = sensorCard(CGMSessionState.ACTIVE, now.minus(Duration.ofHours(6 * 24 + 5)), "OK", now, utc)
        assertEquals("Running", c.state)
        assertEquals("Day 7", c.day)
        assertEquals("of 10 days", c.measure)
        assertEquals(0.6208f, c.used!!, 0.001f)
        assertEquals("Battery OK", c.transmitter)
        assertEquals(CxTone.OK, c.stateTone)
        assertNull(c.note)
    }

    @Test
    fun theFirstHoursAreDayOne() {
        assertEquals("Day 1", sensorCard(CGMSessionState.ACTIVE, now.minus(Duration.ofHours(3)), "OK", now, utc).day)
    }

    @Test
    fun theStartIsSaidAsPeopleSayIt() {
        val c = sensorCard(CGMSessionState.ACTIVE, Instant.parse("2026-12-15T09:40:00Z"), "OK", now, utc)
        assertEquals("Started Tue 15 Dec at 9:40 am", c.started)
        assertEquals("Tue 15 Dec at 9:40 pm", sensorStartWords(Instant.parse("2026-12-15T21:40:00Z"), utc))
    }

    @Test
    fun withoutAStartTimeThereIsNoDayAndNoPromise() {
        val c = sensorCard(CGMSessionState.ACTIVE, null, "OK", now, utc)
        assertEquals("Running", c.state)
        assertNull(c.day)
        assertNull(c.used)
        assertNull(c.started)
    }

    @Test
    fun pastTenDaysIsAWarningNotAnEnd() {
        val c = sensorCard(CGMSessionState.ACTIVE, now.minus(Duration.ofDays(10).plusHours(3)), "OK", now, utc)
        assertEquals("Day 11", c.day)
        assertEquals(1f, c.used!!, 0.001f)
        assertEquals(CxTone.WARNING, c.stateTone)
        assertEquals("not 'Day 11 of 10 days'", "past the usual 10 days", c.measure)
        assertTrue(c.note!!.startsWith("Check the pump"))
    }

    @Test
    fun theLastDayIsAWarning() {
        val c = sensorCard(CGMSessionState.ACTIVE, now.minus(Duration.ofDays(9).plusHours(5)), "OK", now, utc)
        assertEquals(CxTone.WARNING, c.stateTone)
        assertNotNull(c.note)
    }

    @Test
    fun aTransmitterProblemTurnsTheSensorAmber() {
        val c = sensorCard(CGMSessionState.ACTIVE, now.minus(Duration.ofDays(2)), "OOR", now, utc)
        assertEquals("Out of range", c.transmitter)
        assertEquals(CxTone.WARNING, c.stateTone)
    }

    @Test
    fun everyStateHasWordsAndNoneSaysNull() {
        for (s in listOf(null) + CGMSessionState.values()) {
            val c = sensorCard(s, now.minus(Duration.ofDays(1)), "", now, utc)
            assertTrue(c.state.isNotBlank())
            assertFalse(c.state.contains("null", ignoreCase = true))
        }
        assertEquals("Asking the pump", sensorCard(null, null, null, now, utc).state)
        assertEquals("Not running", sensorCard(CGMSessionState.STOPPED, null, null, now, utc).state)
        assertNull(sensorCard(CGMSessionState.STOPPED, null, null, now, utc).day)
    }

    @Test
    fun transmitterWordsCoverWhatThePumpSays() {
        assertEquals("Battery OK", transmitterWords("OK")!!.first)
        assertEquals("Expired", transmitterWords("Expired")!!.first)
        assertEquals("Out of range", transmitterWords("OOR")!!.first)
        assertEquals("Error", transmitterWords("Error")!!.first)
        assertNull(transmitterWords(""))
        assertNull(transmitterWords(null))
    }
}
