package com.jwoglom.controlx2.presentation.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LaunchNumbersTest {
    @Test
    fun units() {
        assertEquals("1.5", readLaunchNumber("1.5", 2))
        assertEquals("BOL-D24: this was 15 units", "1.5", readLaunchNumber("1,5", 2))
        assertEquals("1.23", readLaunchNumber("1.239", 2))
        assertEquals("2", readLaunchNumber(" 2. ", 2))
        assertEquals("0.05", readLaunchNumber("0.05", 2))
    }

    @Test
    fun whatIsNotANumberIsDropped() {
        for (raw in listOf(null, "", "-2", "1.2.3", "1e3", "4u", "NaN", ".5", "12345678", "1 2")) assertNull(raw, readLaunchNumber(raw, 2))
    }

    @Test
    fun wholeNumbers() {
        assertEquals("45", readLaunchNumber("45", 0))
        assertEquals("a number from another app may arrive as 45.0", "45", readLaunchNumber("45.0", 0))
        assertEquals("this was 456", "46", readLaunchNumber("45.6", 0))
        assertEquals("7", readLaunchNumber("007", 0))
    }

    @Test
    fun glucoseKeepsItsDecimal() {
        assertEquals("BOL-T5: this was 72", "7.2", readLaunchNumber("7.2", 1))
        assertEquals("130", readLaunchNumber("130", 1))
    }
}
