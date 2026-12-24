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

    private val newYork = ZoneId.of("America/New_York")
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun theHoursAroundAClockChangeAreRight() {
        fun check(zone: ZoneId, clock: String, real: String) = assertEquals("$clock $zone", Instant.parse(real), pumpTimeToLocalTz(clockShows(clock), zone))
        check(newYork, "2026-03-08T01:59:00", "2026-03-08T06:59:00Z")
        check(newYork, "2026-03-08T03:00:00", "2026-03-08T07:00:00Z")
        check(newYork, "2026-03-08T05:30:00", "2026-03-08T09:30:00Z")
        check(newYork, "2026-11-01T00:59:00", "2026-11-01T04:59:00Z")
        check(newYork, "2026-11-01T02:00:00", "2026-11-01T07:00:00Z")
        check(newYork, "2026-11-01T04:30:00", "2026-11-01T09:30:00Z")
        check(berlin, "2026-03-29T01:59:00", "2026-03-29T00:59:00Z")
        check(berlin, "2026-03-29T03:00:00", "2026-03-29T01:00:00Z")
        check(berlin, "2026-10-25T01:59:00", "2026-10-24T23:59:00Z")
        check(berlin, "2026-10-25T03:00:00", "2026-10-25T02:00:00Z")
        // A clock that shows the hour that is left out in spring moves on by what was left out.
        check(newYork, "2026-03-08T02:30:00", "2026-03-08T07:30:00Z")
    }

    /** At half past one the pump shows the same at 05:30 and at 06:30 UTC. It is right both times. */
    @Test
    fun inTheHourThatComesTwice_aClockThatIsRightIsNotAnHourBehind() {
        for (at in listOf("2026-11-01T05:30:00Z", "2026-11-01T06:30:00Z").map(Instant::parse)) {
            val time = PumpTime(clockShows("2026-11-01T01:30:00"), at)
            assertEquals("$at", Duration.ZERO, time.ahead(newYork))
            assertEquals("$at", newYork, time.clockZone(newYork))
            assertEquals("a reading of two minutes ago", at.minusSeconds(120), time.real(clockShows("2026-11-01T01:28:00"), newYork))
            assertEquals(Duration.ofMinutes(20), PumpTime(clockShows("2026-11-01T01:50:00"), at).ahead(newYork))
        }
        assertEquals("not set back yet", Duration.ofHours(1), PumpTime(clockShows("2026-11-01T02:30:00"), Instant.parse("2026-11-01T06:30:00Z")).ahead(newYork))
    }

    /** The sensor fell silent an hour ago, the clock was put back, and the pump repeats its last reading. */
    @Test
    fun inTheHourThatComesTwice_anOldReadingStaysOld() {
        val taken = Instant.parse("2026-11-01T05:30:00Z")
        assertEquals("before the pump has said its time", taken, null.real(clockShows("2026-11-01T01:30:00"), newYork))
        val before = PumpTime(clockShows("2026-11-01T01:32:00"), taken.plusSeconds(120))
        val moments = PumpMoments(before)
        assertEquals(taken, moments.put("reading", clockShows("2026-11-01T01:30:00"), taken.plusSeconds(120)))
        moments.clockShows(PumpTime(clockShows("2026-11-01T01:32:00"), taken.plusSeconds(3720)))
        assertEquals(taken, moments.put("reading", clockShows("2026-11-01T01:30:00"), taken.plusSeconds(3720)))
        val next = clockShows("2026-11-01T01:35:00")
        assertEquals(taken.plusSeconds(3900), moments.put("reading", next, taken.plusSeconds(4020)))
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

    private val fiveBefore = noonInSingapore.minusSeconds(300)

    /** Three hours behind, as after a flight. */
    private fun behind(at: Instant) = PumpTime(Instant.parse("2026-01-10T09:00:00Z").plus(Duration.between(noonInSingapore, at)), at)
    private fun right(at: Instant) = PumpTime(Instant.parse("2026-01-10T12:00:00Z").plus(Duration.between(noonInSingapore, at)), at)

    @Test
    fun aTimeThatCameBeforeThePumpSaidItsOwn_isPutRight() {
        val moments = PumpMoments()
        moments.put("reading", clockShows("2026-01-10T08:58:00"), noonInSingapore)
        moments.clockShows(behind(noonInSingapore))
        assertEquals(noonInSingapore.minusSeconds(120), moments["reading"])
    }

    @Test
    fun settingTheClock_doesNotMoveWhatHappenedBefore() {
        val moments = PumpMoments()
        moments.clockShows(behind(fiveBefore))
        val bolus = clockShows("2026-01-10T08:50:00")
        assertEquals(noonInSingapore.minusSeconds(600), moments.put("bolus", bolus, fiveBefore))
        // One of each kind between the last answer and the next: before the clock was set, and after.
        moments.put("old", clockShows("2026-01-10T08:57:00"), noonInSingapore.minusSeconds(170))
        moments.put("new", clockShows("2026-01-10T11:59:00"), noonInSingapore.minusSeconds(50))
        moments.clockShows(right(noonInSingapore))
        assertEquals(noonInSingapore.minusSeconds(600), moments["bolus"])
        assertEquals("the pump repeats it", noonInSingapore.minusSeconds(600), moments.put("bolus", bolus, noonInSingapore.plusSeconds(60)))
        assertEquals(noonInSingapore.minusSeconds(180), moments["old"])
        assertEquals(noonInSingapore.minusSeconds(60), moments["new"])
        assertEquals("the next one is taken as it comes", noonInSingapore, moments.put("bolus", clockShows("2026-01-10T12:00:00"), noonInSingapore))
    }

    @Test
    fun aClockThatWasSetBack_doesNotPutTheLastBolusIntoTheFuture() {
        val moments = PumpMoments()
        moments.clockShows(right(fiveBefore))
        moments.put("bolus", clockShows("2026-01-10T11:58:00"), noonInSingapore.minusSeconds(100))
        moments.clockShows(behind(noonInSingapore))
        assertEquals(noonInSingapore.minusSeconds(120), moments["bolus"])
    }

    @Test
    fun aFewSecondsOfDelay_moveNothing() {
        val moments = PumpMoments()
        moments.clockShows(right(noonInSingapore))
        val first = moments.time
        moments.clockShows(PumpTime(clockShows("2026-01-10T12:00:55"), noonInSingapore.plusSeconds(60)))
        assertEquals(first, moments.time)
        assertEquals(null, moments.put("sensor", null))
    }

    @Test
    fun afterANewStartItGoesOnFromWhatWasKept() {
        val before = PumpMoments()
        before.clockShows(behind(fiveBefore))
        val sent = clockShows("2026-01-10T08:57:00")
        before.put("reading", sent, noonInSingapore.minusSeconds(170))

        val moments = PumpMoments(before.time, before.confirmed)
        moments.restore("reading", sent, before.heard("reading")!!, before["reading"]!!)
        assertEquals("the same time is the same moment", noonInSingapore.minusSeconds(180), moments.put("reading", sent, noonInSingapore))
        moments.clockShows(right(noonInSingapore))
        assertEquals("and stays it when the clock is set", noonInSingapore.minusSeconds(180), moments["reading"])
    }

    @Test
    fun habitsStayOnThePumpsClock() {
        assertEquals(singapore, right(noonInSingapore).clockZone(singapore))
        assertEquals(singapore, null.clockZone(singapore))
        val zone = behind(noonInSingapore).clockZone(singapore)
        assertEquals("what its clock shows", 9, noonInSingapore.atZone(zone).hour)
        assertEquals("a wrong day is no time zone", singapore, PumpTime(clockShows("2026-01-08T12:00:00"), noonInSingapore).clockZone(singapore))
        assertEquals(clockShows("2026-01-10T08:50:00"), behind(noonInSingapore).shows(noonInSingapore.minusSeconds(600), singapore))
        assertEquals(clockShows("2026-01-10T11:50:00"), null.shows(noonInSingapore.minusSeconds(600), singapore))
    }
}
