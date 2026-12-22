package com.jwoglom.controlx2.presentation.ui.sensor

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.cgm.CgmAction
import com.jwoglom.controlx2.shared.cgm.ON_THE_PUMP
import com.jwoglom.controlx2.shared.cgm.SensorCodeChoice
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class SensorTextTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2031-03-04T16:30:00Z")
    private val started = Instant.parse("2031-02-26T09:40:00Z")

    @Test
    fun theDayInUseAndWhenItStarted() {
        val v = sensorView("Active", started, "OK", now, zone)
        assertEquals("Day 7", v.day.value)
        assertEquals("3 d left of 10", v.day.note)
        assertEquals("Wed 26 Feb", v.started!!.value)
        assertEquals("at 9:40 am", v.started!!.note)
        assertEquals("Battery OK", v.transmitter!!.value)
        assertEquals(WxTone.OK, v.transmitter!!.tone)
    }

    @Test
    fun troubleWithTheTransmitterIsSaidInWords() {
        assertEquals(WxTone.DANGER, transmitterRow("Expired")!!.tone)
        assertEquals("Out of range", transmitterRow("OOR")!!.value)
        assertEquals(WxTone.DANGER, transmitterRow("Error")!!.tone)
        assertNull(transmitterRow("Unknown"))
        assertNull(transmitterRow(null))
    }

    @Test
    fun aStoppedSensorHasNoStartOrTransmitter() {
        val v = sensorView("Stopped", started, "OK", now, zone)
        assertEquals("None", v.day.value)
        assertNull(v.started)
        assertNull(v.transmitter)
    }

    @Test
    fun nothingIsMadeUpBeforeThePumpHasSpoken() {
        val v = sensorView(null, null, null, now, zone)
        assertEquals("--", v.day.value)
        assertNull(v.started)
        assertNull(v.transmitter)
        assertEquals(null, sessionOf("Unknown"))
        assertEquals(CGMSessionState.ACTIVE, sessionOf("Active"))
    }

    @Test
    fun theScreenReaderHearsDayStartAndTransmitter() {
        assertEquals(
            "Sensor Day 7, 3 d left of 10. Started Wed 26 Feb at 9:40 am. Transmitter Battery OK",
            sensorSpoken(sensorView("Active", started, "OK", now, zone)),
        )
    }

    // --- What may be done ---

    @Test
    fun aT_slimX2OffersNothingAndAMobiOffersThreeThings() {
        assertTrue(sensorActions(false, CGMSessionState.STOPPED, true, null).isEmpty())
        assertEquals(
            listOf(CgmAction.START_G6, CgmAction.START_G7, CgmAction.STOP),
            sensorActions(true, CGMSessionState.STOPPED, true, null).map { it.action },
        )
        assertTrue(ON_THE_PUMP.startsWith("On the pump, open Options"))
    }

    @Test
    fun startNeedsNoSensorAndStopNeedsOne() {
        val stopped = sensorActions(true, CGMSessionState.STOPPED, true, null).associateBy { it.action }
        assertTrue(stopped.getValue(CgmAction.START_G6).state.enabled)
        assertFalse(stopped.getValue(CgmAction.STOP).state.enabled)
        assertEquals("No sensor is running.", stopped.getValue(CgmAction.STOP).state.why)
        val active = sensorActions(true, CGMSessionState.ACTIVE, true, null).associateBy { it.action }
        assertFalse(active.getValue(CgmAction.START_G6).state.enabled)
        assertTrue(active.getValue(CgmAction.STOP).state.enabled)
    }

    @Test
    fun nothingCanBeDoneOutOfReachOrBeforeTheSessionIsKnown() {
        sensorActions(true, CGMSessionState.STOPPED, false, null).forEach { assertFalse(it.state.enabled) }
        sensorActions(true, null, true, null).forEach { assertFalse(it.state.enabled) }
    }

    @Test
    fun aG7NeedsNewerSoftware() {
        val old = sensorActions(true, CGMSessionState.STOPPED, true, KnownApiVersion.MOBI_API_V3_5.get()).associateBy { it.action }
        assertFalse(old.getValue(CgmAction.START_G7).state.enabled)
        assertTrue(old.getValue(CgmAction.START_G6).state.enabled)
        val new = sensorActions(true, CGMSessionState.STOPPED, true, KnownApiVersion.MOBI_API_V3_6.get()).associateBy { it.action }
        assertTrue(new.getValue(CgmAction.START_G7).state.enabled)
    }

    // --- The forms ---

    @Test
    fun aG6FormChecksBeforeAnythingIsSent() {
        assertTrue(g6Check("ABC123", SensorCodeChoice.CODE, "1234", true).ready)
        assertTrue(g6Check("ABC123", SensorCodeChoice.NO_CODE, "", true).ready)
        assertFalse(g6Check("ABC12", SensorCodeChoice.CODE, "1234", true).ready)
        assertFalse(g6Check("ABC123", SensorCodeChoice.CODE, "12", true).ready)
        assertFalse(g6Check("", SensorCodeChoice.NO_CODE, "", true).ready)
    }

    @Test
    fun aFormStartsWithoutAListOfMistakes() {
        val fresh = g6Check("", SensorCodeChoice.CODE, "", false)
        assertNull(fresh.problem)
        assertFalse(fresh.ready)
        assertEquals("Enter the transmitter ID.", g6Check("", SensorCodeChoice.CODE, "", true).problem)
        assertTrue(g6Check("ABC123", SensorCodeChoice.CODE, "12", true).problem!!.contains("4 digits"))
    }

    @Test
    fun aG7PairingCodeHasFourDigits() {
        assertTrue(g7Check("1234", true).ready)
        assertFalse(g7Check("12345678", true).ready)
        assertFalse(g7Check("", true).ready)
        assertNull(g7Check("12", false).problem)
    }

    @Test
    fun aFieldShowsWhatWasEnteredOrAsksForIt() {
        assertEquals("Enter", enteredOrAsk("", "Enter"))
        assertEquals("AB12CD", enteredOrAsk("AB12CD", "Enter"))
    }

    @Test
    fun theG6QuestionNamesWhatThePumpIsGiven() {
        assertEquals("Transmitter ID 8X1234, sensor code 1234.", g6AskText("8X1234", SensorCodeChoice.CODE, "1234"))
        assertEquals("Transmitter ID 8X1234, no sensor code.", g6AskText("8X1234", SensorCodeChoice.NO_CODE, ""))
    }
}
