package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfileValue.BASAL
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfileValue.CARB_RATIO
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfileValue.CORRECTION
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.ProfileValue.TARGET
import com.jwoglom.controlx2.shared.enums.GlucoseUnit.MGDL
import com.jwoglom.controlx2.shared.enums.GlucoseUnit.MMOL
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import com.jwoglom.controlx2.shared.profiles.timeText
import com.jwoglom.controlx2.shared.profiles.timeRangeText

/** The scales between the pump and the page. A slip here is a wrong dose. */
class ProfileUnitsTest {
    private fun raw(value: ProfileValue, text: String, mmol: Boolean = true): Long =
        (readValue(value, text, if (mmol) MMOL else MGDL) as Typed.Number).raw

    private fun wrong(value: ProfileValue, text: String, mmol: Boolean = true): String =
        (readValue(value, text, if (mmol) MMOL else MGDL) as Typed.Wrong).words

    // --- From the pump ----------------------------------------------------------------------------------------------------

    @Test
    fun thePumpsNumbersAreShownInWordsAPersonUses() {
        // The real segment in pumpX2's IDPSegmentResponseTest: carb ratio 6000 is 1:6, correction 30, target 120.
        assertEquals("1 u for 6 g", profileText(CARB_RATIO, 6000, MMOL).toString())
        assertEquals("1 u for 1.7 mmol/L", profileText(CORRECTION, 30, MMOL).toString())
        assertEquals("6.7 mmol/L", profileText(TARGET, 120, MMOL).toString())
        assertEquals("0.80 u/h", profileText(BASAL, 800, MMOL).toString())

        assertEquals("1 u for 30 mg/dL", profileText(CORRECTION, 30, MGDL).toString())
        assertEquals("120 mg/dL", profileText(TARGET, 120, MGDL).toString())
    }

    @Test
    fun noDigitThePumpHasIsLost() {
        assertEquals("0.825", numberText(BASAL, 825, MMOL))
        assertEquals("0.00", numberText(BASAL, 0, MMOL))
        assertEquals("12.50", numberText(BASAL, 12_500, MMOL))
        assertEquals("8.5", numberText(CARB_RATIO, 8_500, MMOL))
        assertEquals("100", numberText(CARB_RATIO, 100_000, MMOL))
        assertEquals("10.25", numberText(CARB_RATIO, 10_250, MMOL))
    }

    @Test
    fun aValueThatWasNeverSetSaysSo() {
        assertEquals("Not set", profileText(CARB_RATIO, 0, MMOL).toString())
        assertEquals("Not set", profileText(TARGET, 0, MMOL).toString())
        assertEquals("a rate of zero is a real rate", "0.00 u/h", profileText(BASAL, 0, MMOL).toString())
    }

    @Test
    fun glucoseReadsTheSameHereAsInTheRestOfTheApp() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            for (mgdl in 1..600) assertEquals(GlucoseConverter.format(mgdl, MMOL), numberText(TARGET, mgdl.toLong(), MMOL))
            Locale.setDefault(Locale.GERMANY)
            assertEquals("the input field only knows the point", "6.7", numberText(TARGET, 120, MMOL))
        } finally {
            Locale.setDefault(before)
        }
    }

    // --- To the pump ------------------------------------------------------------------------------------------------------

    @Test
    fun aCarbRatioOfTenGramsIsTenThousand() {
        assertEquals("the old page sent 10, which is a hundredth of a gram", 10_000, raw(CARB_RATIO, "10"))
        assertEquals(8_500, raw(CARB_RATIO, "8.5"))
        assertEquals(8_200, raw(CARB_RATIO, "8,2"))
        assertEquals(1_000, raw(CARB_RATIO, "1"))
        assertEquals(300_000, raw(CARB_RATIO, "300"))
    }

    @Test
    fun glucoseIsTypedInTheUsersUnitAndSentInThePumps() {
        assertEquals("the old page sent 6", 108, raw(TARGET, "6"))
        assertEquals("the old page sent 3, an 18 times larger correction", 54, raw(CORRECTION, "3"))
        assertEquals(110, raw(TARGET, "6.1"))
        assertEquals(99, raw(TARGET, "5.5"))
        assertEquals(126, raw(TARGET, "7.0"))
        assertEquals(50, raw(CORRECTION, "2.8"))
        assertEquals(27, raw(CORRECTION, "1.5"))

        assertEquals(110, raw(TARGET, "110", mmol = false))
        assertEquals(54, raw(CORRECTION, "54", mmol = false))
    }

    @Test
    fun basalIsRoundedNowhere() {
        // As a Float times a thousand these came out one too low.
        for ((text, milli) in listOf("8.03" to 8030L, "8.07" to 8070L, "8.11" to 8110L, "4.02" to 4020L, "2.01" to 2010L)) {
            assertEquals(text, milli, raw(BASAL, text))
        }
        for (milli in 100L..15_000L) assertEquals(milli, raw(BASAL, numberText(BASAL, milli, MMOL)))
        assertTrue(wrong(BASAL, "0.8005").contains("0.001"))
    }

    @Test
    fun whatWasTypedIsWhatIsShownAfterwards() {
        for (tenths in 39..139) {
            val text = "${tenths / 10}.${tenths % 10}"
            assertEquals(text, numberText(TARGET, raw(TARGET, text), MMOL))
        }
        for (tenths in 1..333) {
            val text = "${tenths / 10}.${tenths % 10}"
            assertEquals(text, numberText(CORRECTION, raw(CORRECTION, text), MMOL))
        }
    }

    // --- What cannot be ---------------------------------------------------------------------------------------------------

    @Test
    fun aMissingPointIsCaughtAndNotTurnedIntoAnotherRate() {
        // 70 u/h went over the wire as 4.464 u/h: only the last 16 bits of 70000 fit.
        assertEquals("Enter 0.1 to 15 u/h", wrong(BASAL, "70"))
        assertEquals("Enter 0.1 to 15 u/h", wrong(BASAL, "66"))
    }

    @Test
    fun theEndsOfEachRange() {
        assertEquals(100, raw(BASAL, "0.1"))
        assertEquals(15_000, raw(BASAL, "15"))
        assertEquals(70, raw(TARGET, "3.9"))
        assertEquals(250, raw(TARGET, "13.9"))
        assertEquals(2, raw(CORRECTION, "0.1"))
        assertEquals(600, raw(CORRECTION, "33.3"))
        for ((value, text) in listOf(
            BASAL to "0", BASAL to "0.099", BASAL to "15.001", CARB_RATIO to "0", CARB_RATIO to "0.9", CARB_RATIO to "301",
            TARGET to "0", TARGET to "3.8", TARGET to "14.0", CORRECTION to "0", CORRECTION to "33.4",
        )) assertTrue("$value $text", wrong(value, text).startsWith("Enter "))
        for ((value, text) in listOf(TARGET to "69", TARGET to "251", TARGET to "6", CORRECTION to "601", CORRECTION to "0")) {
            assertTrue("$value $text", wrong(value, text, mmol = false).startsWith("Enter "))
        }
    }

    @Test
    fun theRangeIsSaidInTheUsersUnit() {
        assertEquals("Enter 3.9 to 13.9 mmol/L", wrong(TARGET, "110"))
        assertEquals("Enter 70 to 250 mg/dL", wrong(TARGET, "6", mmol = false))
        assertEquals("Enter 0.1 to 33.3 mmol/L", wrong(CORRECTION, "50"))
    }

    @Test
    fun nothingTypedIsNeverANumber() {
        for (value in ProfileValue.values()) {
            assertTrue(readValue(value, "", MMOL) is Typed.Empty)
            assertTrue(readValue(value, "  ", MMOL) is Typed.Empty)
            assertTrue(readValue(value, ".", MMOL) is Typed.Wrong)
            assertTrue(readValue(value, "-1", MMOL) is Typed.Wrong)
            assertTrue(readValue(value, "abc", MMOL) is Typed.Wrong)
            assertTrue(readValue(value, "1e9", MMOL) is Typed.Wrong)
        }
    }

    @Test
    fun stepsThePumpDoesNotHave() {
        assertTrue(wrong(CARB_RATIO, "10.5").contains("whole grams"))
        assertTrue(wrong(CARB_RATIO, "8.55").contains("0.1 g"))
        assertTrue(wrong(TARGET, "110.5", mmol = false).contains("whole mg/dL"))
    }

    // --- Times ------------------------------------------------------------------------------------------------------------

    @Test
    fun times() {
        assertEquals("12:00 am", timeText(0, false))
        assertEquals("6:05 am", timeText(365, false))
        assertEquals("12:00 pm", timeText(720, false))
        assertEquals("11:59 pm", timeText(1439, false))
        assertEquals("00:00", timeText(1440, true))
        assertEquals("08:00", timeText(480, true))
        assertEquals("12:00 am to 6:00 am", timeRangeText(0, 360, false))
        assertEquals("9:00 pm to 12:00 am", timeRangeText(1260, 1440, false))
        assertEquals("All day", timeRangeText(0, 1440, false))
    }

    @Test
    fun durations() {
        assertEquals("5 hours", durationText(300))
        assertEquals("4 hours 30 minutes", durationText(270))
        assertEquals("1 hour 1 minute", durationText(61))
        assertEquals("0 hours", durationText(0))
    }
}
