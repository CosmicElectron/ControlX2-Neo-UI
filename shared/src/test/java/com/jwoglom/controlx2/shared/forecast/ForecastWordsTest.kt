package com.jwoglom.controlx2.shared.forecast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** What a person reads. Never surer than the estimate, and never later. */
class ForecastWordsTest {
    private val zone = ZoneId.of("Australia/Sydney")

    /** A Tuesday, 4:20 pm. */
    private val now = LocalDateTime.of(2026, 12, 22, 16, 20)
    private fun at(t: LocalDateTime): Instant = t.atZone(zone).toInstant()
    private fun words(at: LocalDateTime = now, is24h: Boolean = false) = ForecastWords(at(at), zone, is24h)
    private fun range(from: LocalDateTime, to: LocalDateTime) = EndRange(at(from), at(to))

    private fun insulin(end: LocalDateTime?, range: EndRange? = null, atLeast: Boolean = false, why: NoEstimate? = null, alone: LocalDateTime? = null) =
        InsulinForecast(
            InsulinNow(100, atLeast, at(now), 1.0, false),
            smart = if (why != null) null else LevelPath(emptyList(), end?.let(::at)),
            basalAlone = alone?.let { LevelPath(emptyList(), at(it)) },
            range = range,
            why = why,
        )

    private fun tile(end: LocalDateTime?, range: EndRange? = null, atLeast: Boolean = false) = words().insulinTile(insulin(end, range, atLeast))!!

    @Test
    fun theTileIsCoarseFarAwayAndFinerCloseBy() {
        assertEquals(ForecastLine("More than 2 weeks"), tile(null))
        assertEquals("never rounded up", ForecastLine("About 3 days"), tile(now.plusHours(95)))
        assertEquals(ForecastLine("Probably until Thursday afternoon"), tile(now.plusHours(47)))
        assertEquals(ForecastLine("Until about 6 pm tomorrow"), tile(now.plusHours(26), range(now.plusHours(22), now.plusHours(30))))
        assertEquals(ForecastLine("Until about midnight tomorrow night"), tile(now.plusHours(32), range(now.plusHours(28), now.plusHours(36))))
        assertEquals(ForecastLine("About 14 h, until 6 am", Urgency.TONIGHT), tile(now.plusHours(14).plusMinutes(30)))
        assertEquals(ForecastLine("Less than an hour", Urgency.TONIGHT), tile(now.plusMinutes(50)))
        assertEquals(ForecastLine("May be empty by now", Urgency.TONIGHT), tile(now.minusMinutes(5)))
        assertEquals("3 days or more", tile(now.plusHours(80), atLeast = true).text)
    }

    @Test
    fun amberUnderADayAndRedWhenTheNightIsNotCovered() {
        assertEquals(Urgency.NONE, tile(now.plusHours(25)).urgency)
        assertEquals(Urgency.SOON, tile(now.plusHours(20)).urgency)
        assertEquals(Urgency.TONIGHT, tile(now.plusHours(14)).urgency)
        // The answer is tomorrow evening, but the early end of the range lies in the night.
        assertEquals(Urgency.SOON, tile(now.plusHours(30), range(now.plusHours(13), now.plusHours(40))).urgency)
        // At two in the morning the night that counts is the one going on.
        val night = LocalDateTime.of(2026, 12, 22, 2, 0)
        assertEquals(at(night.withHour(7)), words(night).nightEnd)
        assertEquals(at(night.withHour(7).plusDays(1)), words(night.withHour(5)).nightEnd)
    }

    @Test
    fun momentsReadAsPeopleSayThem() {
        fun say(t: LocalDateTime, precise: Boolean = true) = words().moment(at(t), precise)
        val friday = LocalDateTime.of(2026, 12, 25, 14, 50)
        assertEquals("Friday, about 2 pm", say(friday))
        assertEquals("Friday afternoon", say(friday, false))
        assertEquals("early Friday", say(friday.withHour(3), false))
        assertEquals("late Friday", say(friday.withHour(22), false))
        assertEquals("Friday, about noon", say(friday.withHour(12)))
        assertEquals("Thursday night, about midnight", say(friday.withHour(0)))
        assertEquals("tonight, about midnight", say(now.plusDays(1).withHour(0)))
        assertEquals("tomorrow, about 9 am", say(now.plusDays(1).withHour(9)))
        assertEquals("this evening", say(now.withHour(20), false))
        assertEquals("a week on, the day alone would mislead", "Tuesday 29 December", say(now.plusDays(7).withHour(8), false))
        assertEquals("Friday, about 14:00", words(is24h = true).moment(at(friday), true))
        assertEquals("Friday, about 00:00", words(is24h = true).moment(at(friday.withHour(0)), true))
    }

    @Test
    fun thePageNamesAnHourOnlyWhenThePastAgrees() {
        val end = LocalDateTime.of(2026, 12, 25, 14, 50)
        val path = LevelPath(emptyList(), at(end))
        val narrow = range(end.minusHours(4), end.plusHours(5))
        val wide = range(end.minusHours(20), end.plusHours(18))
        assertEquals("Friday, about 2 pm", words().headline(path, narrow))
        assertEquals("Friday afternoon", words().headline(path, wide))
        assertEquals("Friday afternoon", words().headline(path, null))
        assertEquals("Friday afternoon or later", words().headline(path, null, atLeast = true))
        assertEquals("In about 2 days", words().inHowLong(path))
        assertEquals("In about 2 days or more", words().inHowLong(path, atLeast = true))
        assertEquals("Most likely between 10 am and 8 pm on Friday", words().range(narrow))
        assertEquals("Most likely between 6 pm and 11 pm today", words().range(range(now.withHour(18), now.withHour(22))))
        assertEquals("Most likely between Thursday, 10 pm and Friday, 4 am", words().range(range(end.withHour(22).minusDays(1), end.withHour(3))))
        assertEquals("Most likely between Thursday evening and Saturday morning", words().range(wide))
        assertEquals("Hardly before Thursday evening", words().range(wide.copy(to = null)))
        assertNull(words().range(null))
        assertEquals("Not in the next 2 weeks", words().headline(LevelPath(emptyList(), null), null))
    }

    @Test
    fun withoutAnAnswerItSaysWhy() {
        fun line(why: NoEstimate, alone: LocalDateTime? = null) = words().insulinTile(insulin(null, why = why, alone = alone))?.text
        assertEquals("Basal alone: 5 days", line(NoEstimate.TOO_LITTLE_HISTORY, now.plusHours(130)))
        assertEquals("Known after a day", line(NoEstimate.TOO_LITTLE_HISTORY))
        assertEquals("Not used while stopped", line(NoEstimate.STOPPED))
        assertNull("the tile says to change the cartridge", line(NoEstimate.EMPTY))
        fun battery(why: NoEstimate) = words().batteryTile(BatteryForecast(BatteryNow(50, false, at(now)), why = why))
        assertEquals(ForecastLine("Charging"), battery(NoEstimate.CHARGING))
        assertEquals(ForecastLine("Known after a day"), battery(NoEstimate.TOO_LITTLE_HISTORY))
        assertEquals(ForecastLine("Charge it now", Urgency.TONIGHT), battery(NoEstimate.CHARGE_NOW))
        assertEquals("9 of about 24 hours are known so far.", words().progress(9.8))
    }

    @Test
    fun nothingIsPromisedWhileTheHistoryIsNotRead() {
        val off = ForecastWords(at(now), zone, historyIsRead = false)
        assertEquals("Needs the history", off.insulinTile(insulin(null, why = NoEstimate.TOO_LITTLE_HISTORY))?.text)
        assertEquals("Needs the history", off.batteryTile(BatteryForecast(BatteryNow(50, false, at(now)), why = NoEstimate.TOO_LITTLE_HISTORY))?.text)
        assertEquals("basal alone needs none", "Basal alone: 5 days", off.insulinTile(insulin(null, why = NoEstimate.TOO_LITTLE_HISTORY, alone = now.plusHours(130)))?.text)
    }

    @Test
    fun itSaysWhatItStandsOn() {
        val usual = "Worked out from your basal, and the boluses you usually take and when, over"
        assertEquals("$usual the last 9 days. Recent days count more.", words().insulinBasis(UseBasis(9 * 24.0, 10)))
        assertEquals("$usual the last day. It gets surer with every day.", words().insulinBasis(UseBasis(25.0, 2)))
        assertTrue(words().insulinBasis(UseBasis(7 * 24.0, 9)).contains("over 7 of the last 9 days"))
        assertEquals(
            "At the basal rate of this moment, 0.85 u/h, that is about 20 u a day. This is about the longest it can last: every bolus makes it shorter.",
            words().basalAloneBasis(insulin(null, why = NoEstimate.TOO_LITTLE_HISTORY, alone = now.plusDays(5)).copy(basalPerDay = 20.4)),
        )
        val new = insulin(null, why = NoEstimate.TOO_LITTLE_HISTORY, alone = now.plusDays(5)).copy(basalPerDay = 20.4)
        assertTrue(words().basalAloneBasis(new.copy(basalFrom = BasalFrom.PROFILE_NOW))!!.startsWith("At your profile's rate of this moment, 0.85 u/h, that is about 20 u a day. "))
        assertTrue(words().basalAloneBasis(new.copy(basalFrom = BasalFrom.PROFILE))!!.startsWith("By your profile, about 20 u a day. "))
        assertEquals("It has been falling about 14 % a day while not charging, seen over 6 days.", words().batteryBasis(BatteryUse(14.4, knownHours = 150.0)))
    }

    // --- The glance ---

    private fun glance(end: LocalDateTime?, range: EndRange? = null, atLeast: Boolean = false) = words().insulinGlance(insulin(end, range, atLeast))

    @Test
    fun theGlanceIsAFewLettersAndNeverRoundedUp() {
        assertEquals("<1 h", glance(now.plusMinutes(59))?.text)
        assertEquals("~1 h", glance(now.plusMinutes(60))?.text)
        assertEquals("~14 h", glance(now.plusHours(14).plusMinutes(59))?.text)
        assertEquals("under 36 hours is hours", "~35 h", glance(now.plusHours(35).plusMinutes(59))?.text)
        assertEquals("~1.5 days", glance(now.plusHours(36))?.text)
        assertEquals("under 48 is one and a half", "~1.5 days", glance(now.plusHours(47).plusMinutes(59))?.text)
        assertEquals("~2 days", glance(now.plusHours(48))?.text)
        assertEquals("whole days, never rounded up", "~4 days", glance(now.plusHours(119).plusMinutes(59))?.text)
        assertEquals("~13 days", glance(now.plusDays(13).plusHours(23))?.text)
        assertEquals("2+ weeks", glance(now.plusDays(14))?.text)
        assertEquals("2+ weeks", glance(null)?.text)
    }

    @Test
    fun theGlanceSaysAtLeastWhenThePumpOnlyKnowsThat() {
        assertEquals("30+ h", glance(now.plusHours(30), atLeast = true)?.text)
        assertEquals("47+ h", glance(now.plusHours(47).plusMinutes(59), atLeast = true)?.text)
        assertEquals("2+ days", glance(now.plusHours(48), atLeast = true)?.text)
        assertEquals("6+ days", glance(now.plusHours(6 * 24 + 5), atLeast = true)?.text)
        assertEquals("2+ weeks", glance(null, atLeast = true)?.text)
    }

    @Test
    fun theGlanceHasTheUrgencyOfTheTile() {
        for (hours in listOf(1L, 14L, 20L, 25L, 80L)) {
            assertEquals("$hours h", words().insulinTile(insulin(now.plusHours(hours)))!!.urgency, glance(now.plusHours(hours))!!.urgency)
        }
        assertEquals(Urgency.TONIGHT, glance(now.plusHours(14))!!.urgency)
        assertEquals(Urgency.SOON, glance(now.plusHours(20))!!.urgency)
        assertEquals(Urgency.NONE, glance(now.plusHours(25))!!.urgency)
        // The early end of the range lies in the night.
        assertEquals(Urgency.SOON, glance(now.plusHours(30), range(now.plusHours(13), now.plusHours(40)))!!.urgency)
        assertEquals(ForecastLine("empty?", Urgency.TONIGHT), glance(now.minusMinutes(5)))
    }

    @Test
    fun theGlanceIsEmptyWhereNothingHonestCanBeSaid() {
        fun line(why: NoEstimate, alone: LocalDateTime? = null) = words().insulinGlance(insulin(null, why = why, alone = alone))
        assertNull("stopped", line(NoEstimate.STOPPED))
        assertNull("too little history", line(NoEstimate.TOO_LITTLE_HISTORY))
        assertNull("basal alone leaves out every bolus", line(NoEstimate.TOO_LITTLE_HISTORY, now.plusHours(130)))
        assertNull("a level that is too old", line(NoEstimate.LEVEL_TOO_OLD))
        assertNull(line(NoEstimate.EMPTY))
        assertNull(line(NoEstimate.NO_LEVEL))
        assertNull(words(is24h = true).insulinGlance(insulin(now.plusHours(5)).copy(smart = null, why = NoEstimate.STOPPED)))
    }

    private fun path(end: LocalDateTime?) = BatteryForecast(BatteryNow(50, false, at(now)), path = LevelPath(emptyList(), end?.let(::at)))
    private fun battery(why: NoEstimate) = words().batteryGlance(BatteryForecast(BatteryNow(50, false, at(now)), why = why))

    @Test
    fun theBatteryGlanceSaysTheSameForTheBattery() {
        assertEquals("~35 h", words().batteryGlance(path(now.plusHours(35).plusMinutes(59)))?.text)
        assertEquals("~1.5 days", words().batteryGlance(path(now.plusHours(36)))?.text)
        assertEquals("~2 days", words().batteryGlance(path(now.plusHours(48)))?.text)
        assertEquals("<1 h", words().batteryGlance(path(now.plusMinutes(30)))?.text)
        assertEquals("2+ weeks", words().batteryGlance(path(null))?.text)
        assertEquals(ForecastLine("empty?", Urgency.TONIGHT), words().batteryGlance(path(now.minusMinutes(1))))
        assertEquals(words().batteryTile(path(now.plusHours(14)))!!.urgency, words().batteryGlance(path(now.plusHours(14)))!!.urgency)
        assertEquals(Urgency.TONIGHT, words().batteryGlance(path(now.plusHours(14)))!!.urgency)
    }

    @Test
    fun theBatteryGlanceOnTheChargerAndWhenItIsTimeToCharge() {
        assertEquals(ForecastLine("charging"), battery(NoEstimate.CHARGING))
        assertEquals(ForecastLine("charge now", Urgency.TONIGHT), battery(NoEstimate.CHARGE_NOW))
        assertNull(battery(NoEstimate.TOO_LITTLE_HISTORY))
        assertNull(battery(NoEstimate.LEVEL_TOO_OLD))
        assertNull(battery(NoEstimate.NO_LEVEL))
    }
}
