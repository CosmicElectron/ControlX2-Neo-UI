package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class PumpTimeTest {
    /** What the pump sends when its own clock shows this time. */
    private fun clockShows(text: String) = Instant.parse("${text}Z")

    @Test
    fun singapore_isEightHoursAheadAllYear() {
        assertEquals(Instant.parse("2026-01-10T04:00:00Z"), pumpTimeToLocalTz(clockShows("2026-01-10T12:00:00"), singapore))
        assertEquals(Instant.parse("2026-07-10T04:00:00Z"), pumpTimeToLocalTz(clockShows("2026-07-10T12:00:00"), singapore))
    }

    @Test
    fun daylightSaving_isTheOneOfThatDay() {
        val sydney = ZoneId.of("Australia/Sydney")
        assertEquals(Instant.parse("2026-01-10T01:00:00Z"), pumpTimeToLocalTz(clockShows("2026-01-10T12:00:00"), sydney))
        assertEquals(Instant.parse("2026-07-10T02:00:00Z"), pumpTimeToLocalTz(clockShows("2026-07-10T12:00:00"), sydney))
    }

    private val singapore = ZoneId.of("Asia/Singapore")
    private val noonInSingapore = Instant.parse("2026-01-10T04:00:00Z")

    @Test
    fun aClockThatIsRight_changesNothing() {
        val time = PumpTime(clockShows("2026-01-10T12:00:00"), noonInSingapore)
        assertEquals(Duration.ZERO, time.ahead(singapore))
        assertEquals(noonInSingapore.minusSeconds(300), time.real(clockShows("2026-01-10T11:55:00"), singapore))
    }

    /** The phone took over Sydney's time by itself, the pump still shows Singapore's. */
    @Test
    fun afterAFlight_aReadingKeepsItsRealAge() {
        val sydney = ZoneId.of("Australia/Sydney")
        val time = PumpTime(clockShows("2026-01-10T12:00:00"), noonInSingapore)
        assertEquals(Duration.ofHours(-3), time.ahead(sydney))
        assertEquals(noonInSingapore.minusSeconds(120), time.real(clockShows("2026-01-10T11:58:00"), sydney))
        assertEquals("taken at its word it would be three hours old", noonInSingapore.minusSeconds(120 + 3 * 3600), null.real(clockShows("2026-01-10T11:58:00"), sydney))
    }

    @Test
    fun aClockThatIsAhead_doesNotMakeOldReadingsNew() {
        val time = PumpTime(clockShows("2026-01-10T13:00:00"), noonInSingapore)
        assertEquals(Duration.ofHours(1), time.ahead(singapore))
        assertEquals(noonInSingapore.minusSeconds(40 * 60), time.real(clockShows("2026-01-10T12:20:00"), singapore))
    }

    @Test
    fun itIsReadFromThePumpsAnswer() {
        val answer = TimeSinceResetResponse(clockShows("2026-01-10T12:10:00").epochSecond - Dates.JANUARY_1_2008_UNIX_EPOCH, 1000)
        assertEquals(Duration.ofMinutes(10), PumpTime(answer, noonInSingapore).ahead(singapore))
    }
}
