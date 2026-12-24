package com.jwoglom.controlx2.pump

import com.jwoglom.pumpx2.pump.messages.bluetooth.PumpStateSupplier
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.qualifyingEvent.QualifyingEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionsAfterEventsTest {
    private fun names(vararg events: QualifyingEvent, model: KnownDeviceModel? = KnownDeviceModel.TSLIM_X2) = questionsAfter(events.toSet(), model).map { it.javaClass.simpleName }

    /** It answers with an error and hangs up, each time it starts or stops pumping. */
    @Test
    fun aTslimX2IsNotAskedWhatOnlyAMobiKnows() {
        assertEquals(listOf("LoadStatusRequest"), names(QualifyingEvent.PUMPING_STATUS, model = KnownDeviceModel.MOBI))
        assertEquals(emptyList<String>(), names(QualifyingEvent.PUMPING_STATUS))
        assertEquals("as long as nobody knows which one it is", emptyList<String>(), names(QualifyingEvent.PUMPING_STATUS, model = null))
        assertEquals(listOf("AlertStatusRequest"), names(QualifyingEvent.ALERT, model = null))
    }

    /** Else the arrow on the watch face would lag behind its reading by up to five minutes. */
    @Test
    fun withANewReadingTheArrowIsAskedForTooAndAfterIt() {
        val asked = names(QualifyingEvent.CGM_CHANGE)
        assertEquals(setOf("CGMStatusRequest", "CurrentEGVGuiDataRequest", "HomeScreenMirrorRequest"), asked.toSet())
        assertEquals("HomeScreenMirrorRequest", asked.last())
    }

    /** So the phone knows at once that an extended bolus was started, ended or stopped on the pump. */
    @Test
    fun whenAnExtendedBolusChangesItsStateIsAsked() {
        // The library builds one of its questions by the version of the pump's interface
        PumpStateSupplier.pumpApiVersion = java.util.function.Supplier { com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion.API_V2_5.get() }
        assertTrue(names(QualifyingEvent.EXTENDED_BOLUS_CHANGE).contains("ExtendedBolusStatusRequest"))
        assertTrue(names(QualifyingEvent.EXTENDED_BOLUS_CHANGE, model = KnownDeviceModel.MOBI).contains("ExtendedBolusStatusRequest"))
    }

    /** The alarm for stopped insulin goes by the sign on the home screen, and has to begin and end with it. The library does not ask for it here. */
    @Test
    fun whenInsulinStopsOrRunsAgainTheSignOnTheHomeScreenIsAskedFor() {
        PumpStateSupplier.controlIQSupported = java.util.function.Supplier { true }
        PumpStateSupplier.pumpApiVersion = java.util.function.Supplier { com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion.API_V2_5.get() }
        for (event in listOf(QualifyingEvent.PUMP_SUSPEND, QualifyingEvent.PUMP_RESUME)) {
            val asked = names(event)
            assertTrue("InsulinStatusRequest" in asked)
            assertEquals("$event", "HomeScreenMirrorRequest", asked.last())
        }
        assertEquals("once", 1, names(QualifyingEvent.PUMP_SUSPEND, QualifyingEvent.HOME_SCREEN_CHANGE).count { it == "HomeScreenMirrorRequest" })
    }

    @Test
    fun severalEventsAtOnceLoseNothing() {
        val asked = names(QualifyingEvent.BASAL_CHANGE, QualifyingEvent.CGM_CHANGE, QualifyingEvent.PROFILE_CHANGE)
        assertTrue(asked.containsAll(listOf("CurrentBasalStatusRequest", "TempRateRequest", "ProfileStatusRequest", "CurrentEGVGuiDataRequest")))
        assertEquals(listOf("HomeScreenMirrorRequest", "HomeScreenMirrorRequest"), asked.takeLast(2))
        assertEquals(emptyList<String>(), names(QualifyingEvent.HEARTBEAT))
    }
}
