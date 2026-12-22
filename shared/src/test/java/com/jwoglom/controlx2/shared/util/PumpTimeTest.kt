package com.jwoglom.controlx2.shared.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class PumpTimeTest {
    /** What the pump sends when its own clock shows this time. */
    private fun clockShows(text: String) = Instant.parse("${text}Z")

    @Test
    fun singapore_isEightHoursAheadAllYear() {
        val singapore = ZoneId.of("Asia/Singapore")
        assertEquals(Instant.parse("2026-01-10T04:00:00Z"), pumpTimeToLocalTz(clockShows("2026-01-10T12:00:00"), singapore))
        assertEquals(Instant.parse("2026-07-10T04:00:00Z"), pumpTimeToLocalTz(clockShows("2026-07-10T12:00:00"), singapore))
    }

    @Test
    fun daylightSaving_isTheOneOfThatDay() {
        val sydney = ZoneId.of("Australia/Sydney")
        assertEquals(Instant.parse("2026-01-10T01:00:00Z"), pumpTimeToLocalTz(clockShows("2026-01-10T12:00:00"), sydney))
        assertEquals(Instant.parse("2026-07-10T02:00:00Z"), pumpTimeToLocalTz(clockShows("2026-07-10T12:00:00"), sydney))
    }
}
