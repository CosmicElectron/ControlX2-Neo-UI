package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The pump's clock is the phone's clock face. Setting it from UTC would put it hours out, so the bytes are proven here. */
class PumpClockTest {
    private val jan2008 = LocalDateTime.of(2008, 1, 1, 0, 0)

    /** What the pump must receive: seconds from 1 January 2008, 00:00 on the clock face to the clock face now. */
    private fun expectedSeconds(face: LocalDateTime) = Duration.between(jan2008, face).seconds

    private fun littleEndian(v: Long) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun check(zoneId: String, instant: String, face: LocalDateTime) {
        val zone = ZoneId.of(zoneId)
        val now = Instant.parse(instant)
        val request = PumpClock.request(now, zone)
        assertEquals("$zoneId $instant", expectedSeconds(face), request.tandemEpochTime)
        assertArrayEquals("$zoneId $instant bytes", littleEndian(expectedSeconds(face)), request.getCargo())
        assertEquals(face, PumpClock.wallClock(now, zone))
    }

    @Test
    fun sydneySummerIsElevenHoursAheadOfUtc() {
        // 09:00 UTC is 20:00 on a Sydney wall in December. The old call sent 09:00.
        check("Australia/Sydney", "2026-12-22T09:00:00Z", LocalDateTime.of(2026, 12, 22, 20, 0))
        val wrong = Instant.parse("2026-12-22T09:00:00Z").epochSecond - 1199145600
        assertEquals(11 * 3600L, expectedSeconds(LocalDateTime.of(2026, 12, 22, 20, 0)) - wrong)
    }

    @Test
    fun singaporeHasNoDaylightSaving() {
        check("Asia/Singapore", "2026-12-22T04:00:00Z", LocalDateTime.of(2026, 12, 22, 12, 0))
        check("Asia/Singapore", "2026-06-22T04:00:00Z", LocalDateTime.of(2026, 6, 22, 12, 0))
    }

    @Test
    fun adelaideIsAHalfHourZone() {
        check("Australia/Adelaide", "2026-12-22T00:00:00Z", LocalDateTime.of(2026, 12, 22, 10, 30)) // summer, +10:30
        check("Australia/Adelaide", "2026-06-22T00:00:00Z", LocalDateTime.of(2026, 6, 22, 9, 30)) // winter, +9:30
    }

    @Test
    fun zonesWestOfGreenwichAreBehindUtc() {
        check("America/Los_Angeles", "2026-12-22T09:00:00Z", LocalDateTime.of(2026, 12, 22, 1, 0))
        check("America/Los_Angeles", "2026-07-22T09:00:00Z", LocalDateTime.of(2026, 7, 22, 2, 0))
    }

    @Test
    fun utcAndIndiaAreAsExpected() {
        check("UTC", "2026-12-22T09:00:00Z", LocalDateTime.of(2026, 12, 22, 9, 0))
        check("Asia/Kolkata", "2026-12-22T09:00:00Z", LocalDateTime.of(2026, 12, 22, 14, 30))
    }

    @Test
    fun theClockWallIsTheDaysOwnDaylightSavingNotTodays() {
        // Sydney clocks go forward on Sunday 4 October 2026 at 02:00. Just before and just after:
        check("Australia/Sydney", "2026-10-03T15:59:59Z", LocalDateTime.of(2026, 10, 4, 1, 59, 59))
        check("Australia/Sydney", "2026-10-03T16:00:00Z", LocalDateTime.of(2026, 10, 4, 3, 0, 0))
        // and back on Sunday 4 April 2027 at 03:00 to 02:00
        check("Australia/Sydney", "2027-04-03T15:59:59Z", LocalDateTime.of(2027, 4, 4, 2, 59, 59))
        check("Australia/Sydney", "2027-04-03T16:00:00Z", LocalDateTime.of(2027, 4, 4, 2, 0, 0))
    }

    @Test
    fun theRepeatedHourWhenClocksGoBackShowsTheSameFaceTwice() {
        // London, 25 October 2026: 01:30 is on the wall twice. The pump has no way to tell them apart, and does not need to.
        check("Europe/London", "2026-10-25T00:30:00Z", LocalDateTime.of(2026, 10, 25, 1, 30))
        check("Europe/London", "2026-10-25T01:30:00Z", LocalDateTime.of(2026, 10, 25, 1, 30))
    }

    @Test
    fun theNewRequestIsNeverTheUtcOne() {
        val zone = ZoneId.of("Australia/Sydney")
        val now = Instant.parse("2026-12-22T09:00:00Z")
        assertNotEquals(now, PumpClock.requestInstant(now, zone))
        assertEquals(now.plusSeconds(11 * 3600), PumpClock.requestInstant(now, zone))
    }

    @Test
    fun readingBackWhatWasSentGivesTheSameFace() {
        val zone = ZoneId.of("Australia/Adelaide")
        val now = Instant.parse("2026-12-22T00:00:00Z")
        val sent = PumpClock.request(now, zone)
        // the pump answers with the same seconds, which the app reads as if they were UTC
        assertEquals(PumpClock.wallClock(now, zone), PumpClock.pumpWallClock(sent.instant))
    }

    @Test
    fun gapWordsSaysWhichWay() {
        val phone = LocalDateTime.of(2026, 12, 22, 20, 0, 0)
        assertEquals("the same as the phone", PumpClock.gapWords(PumpClock.gap(phone.minusSeconds(3), phone)))
        assertEquals("3 min behind the phone", PumpClock.gapWords(PumpClock.gap(phone.minusMinutes(3), phone)))
        assertEquals("2 min ahead of the phone", PumpClock.gapWords(PumpClock.gap(phone.plusMinutes(2), phone)))
        assertEquals("11 h behind the phone", PumpClock.gapWords(PumpClock.gap(phone.minusHours(11), phone)))
        assertEquals("1 h 30 min ahead of the phone", PumpClock.gapWords(PumpClock.gap(phone.plusMinutes(90), phone)))
        assertEquals("40 s behind the phone", PumpClock.gapWords(PumpClock.gap(phone.minusSeconds(40), phone)))
    }

    @Test
    fun aBigGapIsFlagged() {
        assertFalse(PumpClock.isLargeChange(Duration.ofMinutes(119)))
        assertTrue(PumpClock.isLargeChange(Duration.ofHours(-2)))
        assertTrue(PumpClock.isLargeChange(Duration.ofHours(11)))
    }

    @Test
    fun faceReadsLikePeopleSayIt() {
        val t = LocalDateTime.of(2026, 12, 22, 20, 5, 9)
        assertEquals("8:05:09 pm", PumpClock.face(t))
        assertEquals("8:05:09 pm", PumpClock.face(t, t.plusHours(1)))
        assertEquals("Tue 22 Dec, 8:05:09 pm", PumpClock.face(t, t.plusDays(1)))
        assertEquals("12:00:00 am", PumpClock.face(LocalDateTime.of(2026, 12, 22, 0, 0, 0)))
    }

    @Test
    fun theZoneOffsetOfUtcIsNotUsedByTheWallClock() {
        // a guard on the helper itself: the UTC view of a Sydney instant must differ from its wall clock
        val now = Instant.parse("2026-12-22T09:00:00Z")
        assertEquals(LocalDateTime.of(2026, 12, 22, 9, 0), LocalDateTime.ofInstant(now, ZoneOffset.UTC))
        assertEquals(LocalDateTime.of(2026, 12, 22, 20, 0), PumpClock.wallClock(now, ZoneId.of("Australia/Sydney")))
    }
}
