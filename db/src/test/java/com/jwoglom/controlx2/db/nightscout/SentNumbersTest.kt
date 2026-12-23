package com.jwoglom.controlx2.db.nightscout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SentNumbersTest {
    @Test
    fun `gaps are kept until they are filled`() {
        var sent = SentNumbers(10).plus(listOf(15, 16, 20))
        assertEquals("10,15-16,20-20", sent.toText())
        assertEquals(listOf(11L, 12L, 13L, 14L, 17L, 18L, 19L, 21L), (0L..21L).filter { it !in sent })
        sent = sent.plus(listOf(11, 12, 13, 14, 17))
        assertEquals("17,20-20", sent.toText())
        assertEquals("20", sent.upTo(18).plus(listOf(19)).toText())
        assertEquals("20", sent.upTo(19).toText())
        assertEquals("17,20-20", sent.upTo(3).toText())
        assertEquals(sent.toText(), SentNumbers.of(sent.toText()).toText())
        assertEquals("-1", SentNumbers.of(SentNumbers().toText()).toText())
        assertFalse(0 in SentNumbers())
        assertTrue(0 in SentNumbers().plus(listOf(0)))
    }

    @Test
    fun `in any order each number is counted once`() {
        val random = Random(1)
        repeat(50) {
            var sent = SentNumbers()
            val done = mutableSetOf<Long>()
            repeat(20) {
                val some = List(random.nextInt(30)) { random.nextLong(200) }.toSet().sorted()
                sent = SentNumbers.of(sent.plus(some).toText())
                done += some
                assertEquals(done, (0L..210L).filter { it in sent }.toSet())
            }
        }
    }
}
