package com.jwoglom.controlx2.shared.settings

import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.DailyUse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingCheckTest {
    private fun check(set: Int?, perDay: Double, days: Int = 14, estimate: Int? = null, where: SetWhere? = null) =
        dailyInsulinCheck(set, DailyInsulin(DailyUse(perDay, days), estimate), where)!!

    @Test
    fun itSaysBothNumbers() {
        val c = check(40, 51.2, estimate = 50)
        assertTrue(c.isOff)
        assertEquals("Set to 40 u, you use about 51 u", c.saysOff)
        assertEquals("You use about 51 u a day", c.says)
        assertEquals("14 days", c.source)
        assertEquals("The pump reckons with 50 u", c.aside)
        assertEquals("9 days", check(40, 51.2, days = 9).source)
        assertNull(check(40, 51.2).aside)
        assertTrue(check(40, 51.2, where = SetWhere.ON_PUMP).todo.endsWith("On the pump: Options, My Pump, Control-IQ."))
        assertTrue(check(40, 51.2, where = SetWhere.HERE).todo.endsWith("Tap the number above."))
        assertTrue("no way that is not there", c.todo.endsWith("after a word with your diabetes team."))
    }

    @Test
    fun aQuarterIsStillNear() {
        assertFalse(check(40, 50.0).isOff)
        assertTrue(check(40, 50.1).isOff)
        assertFalse(check(50, 40.0).isOff)
        assertTrue(check(51, 40.0).isOff)
        assertFalse(check(45, 45.0).isOff)
    }

    @Test
    fun whatIsNotKnownIsNotClaimed() {
        assertNull(dailyInsulinCheck(40, null, null))
        assertNull(dailyInsulinCheck(40, DailyInsulin(null, 50), null))
        assertNull(dailyInsulinCheck(40, DailyInsulin(DailyUse(0.0, 14), 50), null))
        assertFalse("the pump has not said what is set", check(null, 51.0).isOff)
        assertFalse(check(0, 51.0).isOff)
    }

    @Test
    fun putAwayUntilOneOfTheTwoHasMoved() {
        val seen = PutAway(40.0, 51.0)
        assertTrue(check(40, 51.0).isNews(null))
        assertFalse(check(40, 51.0).isNews(seen))
        assertFalse(check(40, 56.1).isNews(seen))
        assertTrue(check(40, 56.2).isNews(seen))
        assertFalse(check(36, 51.0).isNews(seen))
        assertTrue(check(35, 51.0).isNews(seen))
        assertFalse("right is no news", check(50, 51.0).isNews(null))
    }
}
