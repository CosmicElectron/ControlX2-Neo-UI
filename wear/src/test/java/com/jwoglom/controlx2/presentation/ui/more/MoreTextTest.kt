package com.jwoglom.controlx2.presentation.ui.more

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoreTextTest {
    private fun ids(mobi: Boolean, host: Boolean, roleSwitch: Boolean = false) =
        moreGroups(mobi, host, roleSwitch).flatMap { it.entries }.map { it.id }

    @Test
    fun aT_slimX2WithThePhoneHoldingTheLinkGetsAShortList() {
        val list = ids(mobi = false, host = false)
        assertEquals(
            listOf(MoreId.CHART, MoreId.ALERTS, MoreId.BASAL, MoreId.SENSOR, MoreId.PROFILES, MoreId.OPEN_ON_PHONE, MoreId.RESTART_PHONE_APP, MoreId.FEATURE_FLAGS),
            list,
        )
        assertFalse(MoreId.TEMP_RATE in list)
        assertFalse(MoreId.HISTORY in list)
    }

    @Test
    fun aMobiGetsTheTempRate() {
        assertTrue(MoreId.TEMP_RATE in ids(mobi = true, host = false))
        assertFalse(MoreId.TEMP_RATE in ids(mobi = false, host = true))
    }

    @Test
    fun onlyAWatchThatHoldsTheLinkHasHistoryAndTheUploads() {
        val host = ids(mobi = false, host = true)
        assertTrue(MoreId.HISTORY in host)
        assertTrue(MoreId.NIGHTSCOUT in host)
        assertTrue(MoreId.XDRIP in host)
        val client = ids(mobi = true, host = false)
        assertFalse(MoreId.HISTORY in client)
        assertFalse(MoreId.NIGHTSCOUT in client)
        assertFalse(MoreId.XDRIP in client)
    }

    @Test
    fun theRoleIsOfferedOnlyWithItsSwitch() {
        assertFalse(MoreId.ROLE in ids(true, false, roleSwitch = false))
        assertTrue(MoreId.ROLE in ids(true, false, roleSwitch = true))
    }

    @Test
    fun nothingEndsInNotPossible() {
        for (mobi in listOf(false, true)) for (host in listOf(false, true)) for (flag in listOf(false, true)) {
            moreGroups(mobi, host, flag).flatMap { it.entries }.forEach {
                assertFalse(it.name, it.name.contains("possible", ignoreCase = true) || it.note.orEmpty().contains("possible", ignoreCase = true))
            }
        }
    }

    @Test
    fun everyGroupHasSomethingInIt() {
        for (mobi in listOf(false, true)) for (host in listOf(false, true)) moreGroups(mobi, host, false).forEach { assertTrue(it.entries.isNotEmpty()) }
    }

    @Test
    fun thePhoneAppIsNotRestartedUnderARunningBolus() {
        assertNull("over the phone's link it can be stopped, and without it not", restartQuestion(host = false, bolusUnderWay = true).does)
        assertEquals("Restart", restartQuestion(host = false, bolusUnderWay = false).does)
        assertEquals("the watch has the link itself", "Restart", restartQuestion(host = true, bolusUnderWay = true).does)
    }

    @Test
    fun theVersionIsAFewShortLines() {
        assertEquals("ControlX2 1.2\nPumpX2 1.9.0\nBuild 77\n2031-03-04", versionLines("1.2", "1.9.0", "77", "2031-03-04T10:11:12Z"))
        assertEquals("ControlX2 1.2\nPumpX2 1.9.0", versionLines("1.2", "1.9.0", null, null))
    }
}
