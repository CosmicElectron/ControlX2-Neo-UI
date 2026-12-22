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
        assertEquals("Needs the pump's history", off.insulinTile(insulin(null, why = NoEstimate.TOO_LITTLE_HISTORY))?.text)
        assertEquals("Needs the pump's history", off.batteryTile(BatteryForecast(BatteryNow(50, false, at(now)), why = NoEstimate.TOO_LITTLE_HISTORY))?.text)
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
        assertEquals("It has been falling about 14 % a day while not charging, seen over 6 days.", words().batteryBasis(BatteryUse(14.4, knownHours = 150.0)))
    }
}
