package com.jwoglom.controlx2.pump

import com.jwoglom.pumpx2.pump.messages.response.qualifyingEvent.QualifyingEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionsAfterEventsTest {
    private fun names(vararg events: QualifyingEvent) = questionsAfter(events.toSet()).map { it.javaClass.simpleName }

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
