package com.jwoglom.controlx2.presentation.ui.bolus

import com.jwoglom.controlx2.shared.bolus.Typed
import com.jwoglom.controlx2.shared.bolus.readCarbs
import com.jwoglom.controlx2.shared.bolus.readGlucose
import com.jwoglom.controlx2.shared.bolus.readUnits
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every position of every wheel: what it shows, what the button says and what is stored is one number. */
class NumberWheelTest {
    private fun snapshot(max: Int = 10_000, ratio: Long = 10_000) = BolusCalcDataSnapshotResponse(false, 126, 0, 142, 110, 36, true, ratio, max, 0, false, false, true)

    private fun NumberWheel.everyPosition(): List<List<Int>> =
        columns.fold(listOf(emptyList())) { before, c -> before.flatMap { b -> (0 until c.count).map { b + it } } }

    /** The digits as they stand on the screen, column by column. */
    private fun NumberWheel.shown(positions: List<Int>) = columns.zip(positions) { c, p -> "${c.first + p}" }

    private fun NumberWheel.check(settable: Int, button: (String) -> WheelButton, read: (String) -> Double?) {
        val seen = mutableSetOf<String>()
        for (at in everyPosition()) {
            val text = text(at)
            val digits = shown(at)
            assertEquals("what is shown", digits.joinToString("").toInt(), text.replace(".", "").toInt())
            assertEquals("the same place again", at, positions(text))
            assertTrue("no number twice", seen.add(text))
            val b = button(text)
            if (b.store == null) continue
            assertTrue("${b.words} for $text", b.words.contains(text) || (text == "0" && b.words == "No carbs"))
            if (b.store.isNotEmpty()) {
                assertEquals("what is stored", text, b.store)
                assertEquals("what is read from it", text.toDouble(), read(b.store)!!, 0.0)
            }
        }
        assertEquals(settable, seen.count { button(it).store != null })
    }

    @Test
    fun everyHundredthOfAUnit() {
        doseWheel(10.0).check(settable = 995, { doseButton(it, null, snapshot()) }) { (readUnits(it) as Typed.Value).value }
        doseWheel(25.0).check(settable = 2495, { doseButton(it, null, null) }) { (readUnits(it) as Typed.Value).value }
        // WBL-D17: a limit of 7.5 was cut to 7.
        doseWheel(7.5).check(settable = 745, { doseButton(it, null, snapshot(max = 7_500)) }) { (readUnits(it) as Typed.Value).value }
        assertEquals(WheelButton("Below 10 u", null), doseButton("10.00", null, snapshot()))
        assertEquals(WheelButton("Set 9.99 u", "9.99"), doseButton("9.99", null, snapshot()))
        assertEquals(WheelButton("At least 0.05 u", null), doseButton("0.04", null, snapshot()))
        assertEquals(WheelButton("Set 0.05 u", "0.05"), doseButton("0.05", null, snapshot()))
    }

    @Test
    fun everyGram() {
        assertEquals(100, maxCarbs(null))
        assertEquals("the pump's largest bolus times the ratio, as before", 250, maxCarbs(snapshot(max = 25_000)))
        assertEquals(188, maxCarbs(snapshot(max = 25_000, ratio = 7_500)))
        assertEquals("a pump that counts no carbs", 100, maxCarbs(snapshot(ratio = 0)))
        assertEquals("no more than the reader takes", 999, maxCarbs(snapshot(max = 25_000, ratio = 100_000)))
        for (max in listOf(100, 188, 250, 999)) {
            carbsWheel(max).check(settable = max + 1, { carbsButton(it, null, max) }) { (readCarbs(it) as Typed.Value).value.toDouble() }
        }
        assertEquals("clears it", WheelButton("No carbs", ""), carbsButton("0", "45", 250))
        assertEquals(WheelButton("Up to 188 g", null), carbsButton("189", null, 188))
    }

    @Test
    fun everyGlucoseInTheUsersOwnUnit() {
        // WBL-D01, D02: 126 stood on a wheel called mmol/L, and 401 to 440 were stored as 0.
        fun shownAfterwards(unit: GlucoseUnit): (String) -> Double? = { text ->
            val mgdl = (readGlucose(text, unit) as Typed.Value).value
            assertTrue(mgdl in 20..600)
            GlucoseConverter.format(mgdl, unit).toDouble()
        }
        glucoseWheel(GlucoseUnit.MMOL).check(settable = 323, { glucoseButton(it, null, GlucoseUnit.MMOL, true) }, shownAfterwards(GlucoseUnit.MMOL))
        glucoseWheel(GlucoseUnit.MGDL).check(settable = 581, { glucoseButton(it, null, GlucoseUnit.MGDL, true) }, shownAfterwards(GlucoseUnit.MGDL))
        assertEquals(216, (readGlucose("12.0", GlucoseUnit.MMOL) as Typed.Value).value)
        assertNull(glucoseButton("1.0", null, GlucoseUnit.MMOL, true).store)
        assertNull(glucoseButton("33.4", null, GlucoseUnit.MMOL, true).store)
        assertNull(glucoseButton("601", null, GlucoseUnit.MGDL, true).store)
    }

    @Test
    fun aStartThatNobodyChoseCannotBeSet() {
        assertEquals(WheelButton("Turn to choose", null), glucoseButton("6.1", null, GlucoseUnit.MMOL, chosen = false))
        assertEquals(WheelButton("Set 6.1", "6.1"), glucoseButton("6.1", null, GlucoseUnit.MMOL, chosen = true))
    }

    @Test
    fun theWheelOpensOnWhatTheFormSays() {
        // WBL-D15, D17: 3.47 calculated opened as 3.5, and became the user's own dose with one tap.
        val wheel = doseWheel(25.0)
        for (hundredths in 5 until 2500) {
            val form = unitsText(hundredths / 100.0)
            assertEquals(form, wheel.text(wheel.positions(form)))
            assertEquals("Keep $form u", doseButton(wheel.text(wheel.positions(form)), form, null).words)
        }
        for (mgdl in 20..600) {
            val form = GlucoseConverter.format(mgdl, GlucoseUnit.MMOL)
            val w = glucoseWheel(GlucoseUnit.MMOL)
            assertEquals("the sensor's $mgdl", form, w.text(w.positions(form)))
        }
    }

    @Test
    fun outOfReachItStandsAtTheEnd() {
        assertEquals("9.99", doseWheel(10.0).let { it.text(it.positions("12.36")) })
        assertEquals("a dose the wheel does not have is not called kept", "Set 9.99 u", doseButton("9.99", "12.36", snapshot()).words)
        assertEquals("0.00", doseWheel(10.0).let { it.text(it.positions("")) })
        assertEquals("1.0", glucoseWheel(GlucoseUnit.MMOL).let { it.text(it.positions("0.4")) })
    }
}
