package com.jwoglom.controlx2.presentation.ui.profiles

import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.makeActive
import com.jwoglom.pumpx2.pump.messages.request.control.SetActiveIDPRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTextTest {
    private fun seg(start: Int, basal: Int) = SegmentValues(start, basal, 10_000, 110, 40_000)

    private val weekday = PumpProfile(
        id = 7, slot = 0, name = "Weekday", isActive = true, insulinDuration = 300, carbsOn = true,
        segments = listOf(seg(0, 800), seg(6 * 60, 900), seg(21 * 60, 700)),
    )
    private val weekend = PumpProfile(
        id = 9, slot = 1, name = "Weekend", isActive = false, insulinDuration = 300, carbsOn = true,
        segments = listOf(seg(0, 750)),
    )

    @Test
    fun aProfileShowsItsRatesByStretchOfTheDay() {
        val line = profileLine(weekday, is24h = false)
        assertEquals("Weekday", line.name)
        assertEquals(
            listOf(
                SegmentLine("12:00 am to 6:00 am", "0.80"),
                SegmentLine("6:00 am to 9:00 pm", "0.90"),
                SegmentLine("9:00 pm to 12:00 am", "0.70"),
            ),
            line.segments,
        )
        // 0.8*6 + 0.9*15 + 0.7*3 = 20.4
        assertEquals("20.40", line.perDay)
    }

    @Test
    fun aWholeDayIsSaidAsAllDayAndA24HourClockIsHonoured() {
        assertEquals("All day", profileLine(weekend, false).segments.single().range)
        assertEquals("06:00 to 21:00", profileLine(weekday, true).segments[1].range)
    }

    @Test
    fun theActiveProfileComesFirst() {
        val (active, others) = activeAndOthers(listOf(weekend, weekday))
        assertEquals("Weekday", active!!.name)
        assertEquals(listOf("Weekend"), others.map { it.name })
        assertNull(activeAndOthers(listOf(weekend)).first)
    }

    @Test
    fun theQuestionSaysWhatChanges() {
        val q = switchQuestion(weekday, weekend)
        assertEquals("Switch to Weekend?", q.title)
        assertEquals("Switch profile", q.confirm)
        assertEquals("The pump uses its rates from now on: 18.00 u of basal a day, instead of 20.40 u.", q.text)
        assertTrue(switchQuestion(null, weekend).text.contains("18.00 u of basal a day."))
    }

    @Test
    fun theRequestIsTheSameAsTheOldPageSent() {
        val r = weekend.makeActive()
        assertTrue(r is SetActiveIDPRequest)
        assertEquals(9, r.idpId)
        assertEquals(1, r.profileIndex)
    }

    @Test
    fun aSwitchIsAskedForOnlyWhereItCanBeDone() {
        assertTrue(mayAskSwitch(true, true, false, weekend))
        assertFalse(mayAskSwitch(false, true, false, weekend))
        assertFalse(mayAskSwitch(true, false, false, weekend))
        assertFalse(mayAskSwitch(true, true, true, weekend))
        assertFalse(mayAskSwitch(true, true, false, weekday))
    }

    @Test
    fun theEmptyStatesAreToldApart() {
        assertNull(profilesEmpty(true, true, false, false))
        assertEquals(ProfilesEmpty.OUT_OF_REACH, profilesEmpty(false, false, false, false))
        assertEquals(ProfilesEmpty.NO_ANSWER, profilesEmpty(false, false, true, true))
        assertEquals(ProfilesEmpty.READING, profilesEmpty(false, true, false, true))
        ProfilesEmpty.values().forEach { assertTrue(profilesEmptyWords(it).first.isNotBlank()) }
    }

    @Test
    fun aT_slimX2SaysWhereProfilesAreSwitched() {
        assertEquals("Profiles are switched on the pump.", profilesFootnote(false))
        assertNull(profilesFootnote(true))
    }

    @Test
    fun theScreenReaderHearsTheActiveProfileAndTheCountOfOthers() {
        val line = profileLine(weekday, false)
        assertEquals("Profile Weekday, 20.40 units of basal a day. 1 other profile.", profilesSpoken(line, 1))
        assertEquals("Profile Weekday, 20.40 units of basal a day. 2 other profiles.", profilesSpoken(line, 2))
        assertEquals("Profile Weekday, 20.40 units of basal a day. No other profile.", profilesSpoken(line, 0))
        assertEquals("Profiles not known yet", profilesSpoken(null, 0))
    }
}
