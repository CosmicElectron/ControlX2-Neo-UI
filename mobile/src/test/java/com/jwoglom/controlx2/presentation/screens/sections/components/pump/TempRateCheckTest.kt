package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import com.jwoglom.controlx2.shared.pump.tempRateCaveat

/** What is typed must never become another number, and nothing half filled in may be sent. */
class TempRateCheckTest {
    private val profile = 850L // 0.85 u/h
    private val now = Instant.parse("2026-03-02T15:00:00Z")

    private fun percent(p: String?, h: String? = "1", m: String? = "0") = checkTempRate(TempRateInput(TempRateMode.PERCENT, percent = p, hours = h, minutes = m), profile)
    private fun units(u: String?, rate: Long? = profile) = checkTempRate(TempRateInput(TempRateMode.UNITS, units = u, hours = "1", minutes = "0"), rate)

    @Test
    fun whatIsSentIsWhatWasTyped() {
        val r = percent("120", "1", "30").request!!
        assertEquals(120, r.percent)
        assertEquals(90, r.minutes)
    }

    @Test
    fun anEmptyPercentIsNotZero() {
        for (empty in listOf(null, "", " ")) {
            val c = percent(empty)
            assertNull(c.request)
            assertNull("nothing was typed, so nothing is wrong yet", c.amountError)
        }
        assertEquals("but a typed zero is", 0, percent("0").request!!.percent)
    }

    @Test
    fun hugeNumbersAreRefusedAndNotReadAsNothing() {
        assertNotNull(percent("99999999999999").amountError)
        assertNull(percent("99999999999999").request)
        val hours = percent("120", "99999999999999", "30")
        assertEquals("At most 72 hours.", hours.timeError)
        assertNull(hours.request)
        assertNotNull(percent("120", "1", "99999999999999").timeError)
    }

    @Test
    fun percentLimits() {
        assertEquals(250, percent("250").request!!.percent)
        assertEquals("Anything from 0 to 250 %.", percent("251").amountError)
        assertNull(percent("251").request)
    }

    @Test
    fun timeLimits() {
        assertEquals("At least 15 minutes.", percent("120", null, "14").timeError)
        assertEquals("At least 15 minutes.", percent("120", "0", "0").timeError)
        assertEquals(15, percent("120", "", "15").request!!.minutes)
        assertEquals(72 * 60, percent("120", "72", "0").request!!.minutes)
        assertEquals(72 * 60, percent("120", "72", "").request!!.minutes)
        assertEquals("At most 72 hours.", percent("120", "72", "1").timeError)
        assertEquals("At most 72 hours.", percent("120", "73", "0").timeError)
        assertEquals("Minutes go from 0 to 59.", percent("120", "1", "60").timeError)
        assertNull("no time at all is not an error yet", percent("120", "", null).timeError)
        assertNull(percent("120", "", null).request)
    }

    @Test
    fun unitsAreWorkedOutFromTheProfileRate() {
        assertEquals(118, units("1").request!!.percent)
        assertEquals(118, units("1.0").request!!.percent)
        assertEquals(0, units("0").request!!.percent)
        assertEquals("half rounds up", 13, checkTempRate(TempRateInput(TempRateMode.UNITS, units = "0.25", hours = "1"), 2000).percent)
    }

    @Test
    fun aCommaIsAPoint() {
        assertEquals(units("1.5").percent, units("1,5").percent)
        assertEquals(176, units("1,5").percent)
    }

    @Test
    fun unitsLimits() {
        assertEquals("Either 0, or at least 0.05 u/h.", units("0.04").amountError)
        assertNotNull(units("0.05").request)
        assertEquals("At most 2.12 u/h, which is 250 % of your profile's rate.", units("2.14").amountError)
        assertEquals(249, units("2.12").percent)
        assertNotNull(units("999999999999999999999999").amountError)
        assertNull("nothing typed yet", units("").amountError)
        assertNotNull(units(".").amountError)
    }

    @Test
    fun withoutAProfileRateUnitsMeanNothing() {
        for (rate in listOf(null, 0L)) {
            assertNull(units("1", rate).request)
            assertEquals("Your profile's rate is not known right now. Enter a percentage.", units("1", rate).amountError)
        }
    }

    private fun meaning(c: TempRateCheck, rate: Long? = profile) = tempRateMeaning(c, rate, now, ZoneOffset.UTC)

    @Test
    fun meaningInWords() {
        assertEquals(TempRateMeaning("0.85 becomes 1.02 u/h", "until 4:30 pm"), meaning(percent("120", "1", "30")))
        assertEquals(TempRateMeaning("No basal insulin", "until 4:00 pm"), meaning(percent("0")))
        assertEquals(TempRateMeaning("0.85 u/h", "Nothing changes, until 4:00 pm"), meaning(percent("100")))
        assertEquals(TempRateMeaning("120 % of your profile's rate", "until tomorrow at 3:00 pm"), meaning(percent("120", "24"), null))
        assertEquals(TempRateMeaning("0.85 becomes 1.02 u/h", "Now choose for how long."), meaning(percent("120", null, null)))
        assertEquals(TempRateMeaning(null, "Now choose how much."), meaning(percent("")))
        assertEquals(TempRateMeaning(null, "Choose how much and for how long."), meaning(percent(null, null, null)))
        assertEquals("A number needs a look first.", meaning(percent("120", "80")).words)
    }

    @Test
    fun whatThePumpMayDoDifferently() {
        assertNull(tempRateCaveat(120, profile, 3000))
        assertNull("none at all is always possible", tempRateCaveat(0, profile, 3000))
        assertEquals("This is less than 0.10 u/h. The pump may raise it to that.", tempRateCaveat(10, profile, 3000))
        assertEquals("This is over the pump's basal limit of 1.50 u/h. The pump may hold it there or refuse.", tempRateCaveat(200, profile, 1500))
        assertNull("limit not known", tempRateCaveat(200, profile, null))
    }

    @Test
    fun theQuestionShowsTheRequest() {
        val asked = AskedTempRate(percent("120", "1", "30").request!!, profile, now)
        assertEquals("120 %, 1.02 units per hour", asked.lines.first { it.first == "Rate" }.second)
        assertEquals("1 h 30 min", asked.lines.first { it.first == "For" }.second)
        assertEquals("None, 0 %", AskedTempRate(percent("0").request!!, profile, now).lines[0].second)
        assertEquals("120 % of your profile's rate", AskedTempRate(percent("120").request!!, null, now).lines[0].second)
    }

    @Test
    fun controlIqIsNotForgottenInTheQuestion() {
        val asked = AskedTempRate(percent("120").request!!, profile, now)
        assertNull(questionWords(asked, false))
        assertEquals("Control-IQ is on and may still change the rate.", questionWords(asked, true))
        assertEquals(true, questionWords(AskedTempRate(percent("0").request!!, profile, now), null)!!.startsWith("The rate is zero until "))
    }

    @Test
    fun whatAnotherAppAskedFor() {
        assertEquals("120 % for 1 h", askedForWords(TempRateInput(percent = "120", hours = "1")))
        assertEquals("120 %", askedForWords(TempRateInput(percent = "120")))
        assertNull(askedForWords(TempRateInput()))
    }

    @Test
    fun aRateStaysOnOneLine() {
        assertEquals("0.85\u00A0becomes 1.02\u00A0u/\u2060h", "0.85 becomes 1.02 u/h".glued())
    }
}
