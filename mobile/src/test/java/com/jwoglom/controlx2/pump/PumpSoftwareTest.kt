package com.jwoglom.controlx2.pump

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PumpSoftwareTest {
    @After
    fun cleanUp() = PumpState.setPumpAPIVersion(null)

    /** It fails as well when a new version of the library keeps the figure somewhere else. */
    @Test
    fun onlyWhatThePumpHasToldCounts() {
        PumpState.setPumpAPIVersion(null)
        assertNotNull("the library guesses", PumpState.getPumpAPIVersion())
        assertNull(toldApiVersion())
        PumpState.setPumpAPIVersion(KnownApiVersion.API_V2_5.get())
        assertEquals(KnownApiVersion.API_V2_5.get(), toldApiVersion())
    }
}
