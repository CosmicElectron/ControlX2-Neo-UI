package com.jwoglom.controlx2.presentation.screens.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppOptionsTextTest {
    private fun problem(text: String) = (readAskFrom(text) as? AskFrom.Problem)?.words

    @Test
    fun anAmountIsReadWithPointOrComma() {
        assertEquals(AskFrom.Units(2.5), readAskFrom("2.5"))
        assertEquals(AskFrom.Units(2.5), readAskFrom("2,5"))
        assertEquals(AskFrom.Units(25.0), readAskFrom("25"))
    }

    @Test
    fun aTypoNeverSwitchesTheQuestionOff() {
        listOf("", " ", ".", "abc", "-1", "NaN", "Infinity", "25.1", "100", "0.04", "0.0009", "2.5.1").forEach {
            assertTrue("\"$it\" was accepted", readAskFrom(it) is AskFrom.Problem)
        }
        assertEquals("Enter an amount from 0.05 to 25.00 units.", problem("100"))
        assertTrue(problem("0")!!.contains("Every bolus"))
    }

    @Test
    fun theTextSaysFromNotAbove() {
        // A bolus of exactly the amount is asked about as well.
        assertEquals("From 2.00 u the phone asks. Smaller ones go straight to the pump.", askFromSubtitle(2.0))
        assertEquals("The phone asks before any bolus from the watch is given.", askFromSubtitle(0.0))
        assertEquals("Always", askFromValue(0.0))
        assertEquals("2.00 u", askFromValue(2.0))
    }

    @Test
    fun anAmountAboveThePumpsLimitIsCalledWhatItIs() {
        assertEquals("Your pump's largest bolus is 10.00 units, so you would never be asked.", askFromConsequence(12.0, 10.0))
        assertEquals("A watch bolus under 3.00 units goes straight to the pump.", askFromConsequence(3.0, 10.0))
        assertEquals("A watch bolus under 12.00 units goes straight to the pump.", askFromConsequence(12.0, null))
    }

    @Test
    fun waitsForTheWatchAreSaidInFull() {
        assertEquals(listOf("Never", "30 seconds", "1 minute", "5 minutes"), watchWaits.map(::watchWaitName))
        assertEquals("45 seconds", watchWaitName(45)) // a value an older version may have saved
        assertTrue(watchWaitSubtitle(30).contains("unless you stop it"))
    }

    @Test
    fun onlyAPumpThatTakesSettingsIsPromisedThem() {
        assertTrue(deliveryOnText(true).contains("Boluses and insulin settings can be sent"))
        assertTrue(deliveryOnText(false).startsWith("On. Boluses can be sent"))
        assertTrue(turnOnDeliveryText(true).endsWith("from a distance, and change its insulin settings."))
        assertTrue(turnOnDeliveryText(false).endsWith("from a distance."))
    }

    @Test
    fun theUpdateCheckSaysWhatItSends() {
        listOf("GitHub", "Nothing about you").forEach { assertTrue(UPDATE_CHECK_TEXT.contains(it)) }
    }
}
