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
        assertTrue(c.note!!.startsWith("Past 10 days"))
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

    // --- Entering codes -----------------------------------------------------------------------------------------------

    @Test
    fun lowerCaseBecomesCapitalsAndIsNotLost() {
        assertEquals("ABC123", cleanTransmitterId("abc123"))
        assertEquals("ABC123", cleanTransmitterId("a b-c 1_2.3"))
        assertEquals("ABC123", cleanTransmitterId("abc123456"))
    }

    @Test
    fun theTransmitterIdMustHaveSixCharacters() {
        assertNull(checkTransmitterId("ABC123"))
        assertNotNull(checkTransmitterId(""))
        assertTrue(checkTransmitterId("ABC12")!!.contains("6"))
        assertTrue(checkTransmitterId("ABC12")!!.contains("5"))
        assertNotNull(checkTransmitterId("abc123"))
    }

    @Test
    fun digitsAreKeptAndCutAtFour() {
        assertEquals("1234", cleanDigits("12a34 56"))
        assertEquals("", cleanDigits("abc"))
    }

    @Test
    fun theSensorCodeIsFourDigitsOrExplicitlyNone() {
        assertNull(checkSensorCode(SensorCodeChoice.CODE, "1234"))
        assertNull(checkSensorCode(SensorCodeChoice.CODE, "0000"))
        assertNotNull(checkSensorCode(SensorCodeChoice.CODE, ""))
        assertNotNull(checkSensorCode(SensorCodeChoice.CODE, "12"))
        assertNotNull(checkSensorCode(SensorCodeChoice.CODE, "12345"))
        assertNull(checkSensorCode(SensorCodeChoice.NO_CODE, ""))
    }

    @Test
    fun noCodeSendsZeroAndACodeSendsItself() {
        assertEquals(0, sensorCodeValue(SensorCodeChoice.NO_CODE, "1234"))
        assertEquals(1234, sensorCodeValue(SensorCodeChoice.CODE, "1234"))
        assertEquals(0, sensorCodeValue(SensorCodeChoice.CODE, "0000"))
        assertEquals(34, sensorCodeValue(SensorCodeChoice.CODE, "0034"))
    }

    @Test
    fun thePairingCodeIsFourDigits() {
        assertNull(checkPairingCode("4821"))
        assertNotNull(checkPairingCode(""))
        assertNotNull(checkPairingCode("482"))
        assertNotNull(checkPairingCode("48211"))
    }

    // --- What is sent: same requests, same order as before; the typed sensor code now reaches the pump -------------------

    @Test
    fun startingG6SendsTheTransmitterThenTheCode() {
        val sent = g6StartRequests("ABC123", SensorCodeChoice.CODE, "4321")
        assertEquals(2, sent.size)
        assertTrue(sent[0] is SetG6TransmitterIdRequest)
        assertTrue(sent[1] is StartDexcomG6SensorSessionRequest)
        // 4321 = 0x10E1, little-endian E1 10
        assertEquals(listOf<Byte>(0xE1.toByte(), 0x10), sent[1].cargo.toList())
        assertEquals(SetG6TransmitterIdRequest("ABC123").cargo.toList(), sent[0].cargo.toList())
    }

    @Test
    fun startingG6WithoutACodeSendsTheNoCodeValue() {
        val sent = g6StartRequests("ABC123", SensorCodeChoice.NO_CODE, "")
        assertEquals(listOf<Byte>(0, 0), sent[1].cargo.toList())
    }

    @Test
    fun startingG7SendsOnlyThePairingCode() {
        val sent = g7StartRequests("4821")
        assertEquals(1, sent.size)
        assertEquals(SetDexcomG7PairingCodeRequest(4821).cargo.toList(), sent[0].cargo.toList())
    }

    @Test
    fun stoppingSendsTheStopRequest() {
        assertTrue(stopRequests().single() is StopDexcomCGMSensorSessionRequest)
    }

    @Test
    fun theConfirmationShowsWhatIsSent() {
        assertEquals(
            "The pump is given transmitter ID ABC123, then told to start a session with sensor code 4321.",
            g6ConfirmText("ABC123", SensorCodeChoice.CODE, "4321"),
        )
        assertTrue(g6ConfirmText("ABC123", SensorCodeChoice.NO_CODE, "").endsWith("without a sensor code."))
        assertTrue(g7ConfirmText("4821").contains("4821"))
        assertTrue(STOP_WARNING.contains("usually not be started again"))
    }

    // --- What this pump takes -----------------------------------------------------------------------------------------

    @Test
    fun aTslimX2TakesNoneOfThemFromAPhone() {
        for (a in CgmAction.values()) {
            val s = cgmActionState(a, KnownDeviceModel.TSLIM_X2, true, CGMSessionState.STOPPED)
            assertFalse(a.name, s.enabled)
            assertTrue(s.why!!.contains("t:slim X2"))
        }
        assertTrue(ON_THE_PUMP.contains("My CGM"))
    }

    @Test
    fun anUnknownPumpModelTakesNone() {
        assertFalse(cgmActionState(CgmAction.START_G6, null, true, CGMSessionState.STOPPED).enabled)
    }

    @Test
    fun aMobiTakesStartWhenStoppedAndStopWhenRunning() {
        val m = KnownDeviceModel.MOBI
        assertTrue(cgmActionState(CgmAction.START_G6, m, true, CGMSessionState.STOPPED).enabled)
        assertTrue(cgmActionState(CgmAction.START_G7, m, true, CGMSessionState.STOPPED).enabled)
        assertFalse(cgmActionState(CgmAction.STOP, m, true, CGMSessionState.STOPPED).enabled)
        assertTrue(cgmActionState(CgmAction.STOP, m, true, CGMSessionState.ACTIVE).enabled)
        assertFalse(cgmActionState(CgmAction.START_G6, m, true, CGMSessionState.ACTIVE).enabled)
        assertFalse(cgmActionState(CgmAction.START_G6, m, true, CGMSessionState.STARTING).enabled)
        assertFalse(cgmActionState(CgmAction.STOP, m, true, CGMSessionState.STOPPING).enabled)
    }

    @Test
    fun nothingIsOfferedWhileTheStateIsUnknownOrTheLinkIsOff() {
        val m = KnownDeviceModel.MOBI
        for (a in CgmAction.values()) {
            assertFalse(cgmActionState(a, m, true, null).enabled)
            assertFalse(cgmActionState(a, m, false, CGMSessionState.ACTIVE).enabled)
            assertFalse(cgmActionState(a, m, false, CGMSessionState.STOPPED).enabled)
        }
        assertTrue(cgmActionState(CgmAction.START_G6, m, false, CGMSessionState.STOPPED).why!!.contains("not connected"))
    }

    @Test
    fun g7NeedsSoftwareThatTakesIt() {
        val m = KnownDeviceModel.MOBI
        val old = KnownApiVersion.MOBI_API_V3_5.get()
        assertFalse(cgmActionState(CgmAction.START_G7, m, true, CGMSessionState.STOPPED, old).enabled)
        assertTrue(cgmActionState(CgmAction.START_G6, m, true, CGMSessionState.STOPPED, old).enabled)
        assertTrue(cgmActionState(CgmAction.START_G7, m, true, CGMSessionState.STOPPED, KnownApiVersion.MOBI_API_V3_6.get()).enabled)
    }
}
