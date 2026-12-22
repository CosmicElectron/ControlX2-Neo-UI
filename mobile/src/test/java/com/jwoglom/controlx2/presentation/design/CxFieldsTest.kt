package com.jwoglom.controlx2.presentation.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** No way of typing a number may make it ten times as large. */
class CxFieldsTest {
    /** Types one key after the other, the way a keyboard does. */
    private fun typed(keys: String, decimals: Int, typing: NumberTyping = NumberTyping(decimals), start: String = "") =
        keys.fold(start) { shown, key -> if (key == '<') typing.take(shown, shown.dropLast(1)) else typing.take(shown, shown + key) }

    @Test
    fun aPointEndsAWholeNumber() {
        assertEquals("12", filterNumber("12.5", 0))
        assertEquals("12", filterNumber("12,5", 0))
        assertEquals("", filterNumber(".5", 0))
        assertEquals("120", filterNumber("120 g", 0))
    }

    @Test
    fun aPointTypedKeyByKeyEndsItToo() {
        // The point was dropped at once, so the 5 came to stand right behind the 12: 125
        assertEquals("12", typed("12.5", 0))
        assertEquals("12", typed("12,55", 0))
        val typing = NumberTyping(0)
        typed("12.", 0, typing)
        assertTrue("and the field says why", typing.hasEnded)
        assertEquals("a deleted digit begins afresh", "15", typed("<5", 0, typing, "12"))
        assertFalse(typing.hasEnded)
        assertEquals("125", typed("125", 0))
    }

    @Test
    fun aWholeNumberIsPastedOverWhatStoodThere() {
        val typing = NumberTyping(0)
        assertEquals("12", typing.take("12", "12."))
        assertEquals("80", typing.take("12", "80"))
        assertEquals("80", typing.take("80", "80.4"))
    }

    @Test
    fun decimalsStayWhatTheyAre() {
        assertEquals("12.5", typed("12.5", 1))
        assertEquals("12.5", typed("12,55", 1))
        assertEquals("1.25", typed("1.2.5", 2))
        assertEquals(".5", typed(".5", 1))
        assertEquals("7.", typed("7.", 1))
    }
}
