package com.jwoglom.controlx2.pump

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

    @Test
    fun severalEventsAtOnceLoseNothing() {
        val asked = names(QualifyingEvent.BASAL_CHANGE, QualifyingEvent.CGM_CHANGE, QualifyingEvent.PROFILE_CHANGE)
        assertTrue(asked.containsAll(listOf("CurrentBasalStatusRequest", "TempRateRequest", "ProfileStatusRequest", "CurrentEGVGuiDataRequest")))
        assertEquals(listOf("HomeScreenMirrorRequest", "HomeScreenMirrorRequest"), asked.takeLast(2))
        assertEquals(emptyList<String>(), names(QualifyingEvent.HEARTBEAT))
    }
}
