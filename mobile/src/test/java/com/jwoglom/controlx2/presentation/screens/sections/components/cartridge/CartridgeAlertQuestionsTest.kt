package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.shared.alerts.requiredAnswers
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the Cartridge page asks about alerts follows the software the pump says it has, also when it said so late. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CartridgeAlertQuestionsTest {
    @After
    fun cleanUp() = PumpState.setPumpAPIVersion(null)

    /** The Cartridge page is opened before the pump is connected. Then the Mobi connects and says its version. */
    @Test
    fun whatMustBeAnsweredIsAskedForWhenTheVersionComesLate() {
        PumpState.setPumpAPIVersion(null)
        cartridgeNotificationCommands
        PumpState.setPumpAPIVersion(KnownApiVersion.MOBI_API_V3_5.get())
        val asked = cartridgeNotificationCommands.map { it.responseClass }.toSet()
        val missing = requiredAnswers(cartridgeApiVersion()).filter { it !in asked }.map { it.simpleName }
        assertEquals("needed before the buttons open, and never asked for", emptyList<String>(), missing)
    }
}
