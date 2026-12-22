package com.jwoglom.controlx2.shared.bolus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class BolusTimeTest {
    private val start = Instant.parse("2026-12-22T04:00:00Z")
    private fun after(seconds: Long) = start.plusSeconds(seconds)

    @Test
    fun theTwoTimesOfTheUserGuide() {
        assertEquals("1 min 45 s", 105.0, usualBolusTime(2.5).seconds.toDouble(), 1.0)
        assertEquals("8 min 26 s", 506.0, usualBolusTime(25.0).seconds.toDouble(), 1.0)
        assertTrue(usualBolusTime(4.0) > usualBolusTime(3.9))
    }

    @Test
    fun theWordsCountDownAndThenSayNothing() {
        assertEquals("about 2 min left", timeLeftWords(4.1, start, after(1)))
        assertEquals("about 1 min left", timeLeftWords(4.1, start, after(60)))
        assertEquals("less than a minute left", timeLeftWords(4.1, start, after(100)))
        assertEquals("almost done", timeLeftWords(4.1, start, after(120)))
        assertNull("longer than usual, so nothing is known", timeLeftWords(4.1, start, after(140)))
    }

    /** Only the pump can say that it is over. */
    @Test
    fun itNeverFillsUpByItself() {
        assertEquals(0f, guessedShare(4.1, start, start.minusSeconds(5)), 0f)
        assertEquals(0.5f, guessedShare(4.1, start, start.plus(usualBolusTime(4.1).dividedBy(2))), 0.01f)
        assertTrue(guessedShare(4.1, start, start.plus(Duration.ofHours(1))) < 1f)
    }
}
