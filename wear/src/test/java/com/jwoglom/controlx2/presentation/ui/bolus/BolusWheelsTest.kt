package com.jwoglom.controlx2.presentation.ui.bolus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performTouchInput
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.PretendPhone
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SMALL = "w192dp-h192dp-small-notlong-round-watch-xhdpi"

/**
 * The wheels as they are drawn. NumberWheelTest holds the numbers together; this holds the drawing to the numbers. What a
 * picker shows and what its state says are two things, and a wheel that is too low really showed 0.00 over "Keep 12.35 u".
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class BolusWheelsTest {
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val phone = PretendPhone()
    private val dataStore = DataStore().apply { glucoseUnitPreference.value = GlucoseUnit.MMOL }
    private var done = 0

    private fun ready(cgm: Int = 182) {
        phone.pump.snapshot = BolusCalcDataSnapshotResponse(false, cgm, 850, 142, 110, 36, true, 10_000, 25_000, 0, false, false, cgm > 0)
        phone.form()
    }

    private var opened by mutableStateOf(0)
    private fun show(wheel: @Composable () -> Unit) = rule.setContent {
        CompositionLocalProvider(LocalDataStore provides dataStore) { key(opened) { wheel() } }
    }
    private fun reopen() { rule.runOnUiThread { opened++ }; rule.waitForIdle() }

    private fun SemanticsNode.words() = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }

    /** The digits that can be seen in the middle line, from left to right. */
    private fun drawn(): String {
        val root = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val middle = root.boundsInRoot.center.y - root.boundsInRoot.height * 4f / root.layoutInfo.height * root.layoutInfo.density.density / 2
        val found = mutableListOf<Pair<Rect, String>>()
        fun walk(node: SemanticsNode) {
            val text = node.words()
            if (text != null && (text == "." || text.all { it.isDigit() }) && node.boundsInRoot.let { it.height > 0 && it.top < middle && it.bottom > middle }) found += node.boundsInRoot to text
            node.children.forEach(::walk)
        }
        walk(root)
        return found.sortedBy { it.first.left }.joinToString("") { it.second }
    }

    private fun button(): String {
        val node = rule.onNode(hasClickAction() and (hasText("Keep", true) or hasText("Set", true) or hasText("No carbs") or hasText("Turn", true) or hasText("At least", true))).fetchSemanticsNode()
        return node.words()!!
    }

    private fun check(expected: String? = null): String {
        rule.waitForIdle()
        val number = drawn()
        val words = button()
        val plain = if ('.' in number) number else number.trimStart('0').ifEmpty { "0" }
        assertTrue("drawn is $number, the button says $words", words.contains(plain) || (plain == "0" && words == "No carbs"))
        if (expected != null) assertEquals(expected, plain)
        return plain
    }

    private fun press() { rule.onNodeWithText(button()).performClick(); rule.waitForIdle() }

    private fun drag(x: Float, lines: Float) {
        rule.onRoot().performTouchInput {
            down(Offset(width * x, height * 0.49f))
            moveBy(Offset(0f, if (lines > 0) -viewConfiguration.touchSlop else viewConfiguration.touchSlop))
            repeat(12) { moveBy(Offset(0f, -lines * height * 0.18f / 12), delayMillis = 30) }
            advanceEventTime(300)
            up()
        }
        rule.waitForIdle()
    }

    private fun doses() {
        ready()
        show { DoseWheel(phone.bridge) { done++ } }
        check("1.15")
        for (dose in listOf("0.05", "1.00", "4.10", "9.99", "10.00", "12.35", "20.06", "24.99")) {
            rule.runOnUiThread { phone.bridge.setUnits(dose) }
            reopen()
            check(dose)
        }
    }

    @Test fun everyDoseIsDrawnAsItIs() = doses()
    @Test @Config(qualifiers = SMALL) fun everyDoseIsDrawnAsItIsOnASmallWatch() = doses()

    private fun carbsAndGlucose() {
        ready()
        var glucose by mutableStateOf(false)
        show { if (glucose) GlucoseWheel(phone.bridge) { done++ } else CarbsWheel(phone.bridge) { done++ } }
        for (grams in listOf("", "5", "40", "45", "99", "100", "185", "250")) {
            rule.runOnUiThread { phone.bridge.setCarbs(grams) }
            reopen()
            check(grams.ifEmpty { "0" })
        }
        glucose = true
        reopen()
        check("10.1")
        for (number in listOf("1.1", "3.9", "7.2", "12.0", "20.5", "33.3")) {
            rule.runOnUiThread { phone.bridge.setGlucose(number, GlucoseUnit.MMOL) }
            reopen()
            check(number)
        }
    }

    @Test fun carbsAndGlucoseAreDrawnAsTheyAre() = carbsAndGlucose()
    @Test @Config(qualifiers = SMALL) fun carbsAndGlucoseAreDrawnAsTheyAreOnASmallWatch() = carbsAndGlucose()

    private fun turning() {
        ready()
        rule.runOnUiThread { phone.bridge.setGlucose("7.2", GlucoseUnit.MMOL) }
        show { GlucoseWheel(phone.bridge) { done++ } }
        check("7.2")
        val seen = mutableSetOf<String>()
        for ((x, lines) in listOf(0.38f to 1f, 0.38f to 3f, 0.68f to 2f, 0.68f to -5f, 0.38f to -2f)) {
            drag(x, lines)
            seen += check()
        }
        assertTrue("it turned: $seen", seen.size >= 4)
        val number = check()
        press()
        assertEquals("stored is what was drawn", number, phone.bridge.session.input.glucose)
    }

    @Test fun afterTurningByFinger() = turning()
    @Test @Config(qualifiers = SMALL) fun afterTurningByFingerOnASmallWatch() = turning()

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theCrownTurnsTheChosenColumn() {
        ready()
        rule.runOnUiThread { phone.bridge.setCarbs("45") }
        show { CarbsWheel(phone.bridge) { done++ } }
        check("45")
        rule.onRoot().performRotaryScrollInput { repeat(3) { rotateToScrollVertically(120f); advanceEventTime(80) } }
        val tens = check()
        assertTrue("the tens first: $tens", tens.endsWith("5") && tens != "45")
        // A touch on the other digit gives it the crown.
        rule.onRoot().performTouchInput { down(Offset(width * 0.62f, height * 0.49f)); advanceEventTime(60); up() }
        rule.waitForIdle()
        rule.onRoot().performRotaryScrollInput { repeat(2) { rotateToScrollVertically(120f); advanceEventTime(80) } }
        val both = check()
        assertTrue("then the ones: $both", both.dropLast(1) == tens.dropLast(1) && both.last() != '5')
    }

    @Test
    fun lookingChangesNothing() {
        // WBL-D15
        ready()
        rule.runOnUiThread { phone.bridge.setCarbs("45") }
        show { DoseWheel(phone.bridge) { done++ } }
        check("5.65")
        press()
        assertEquals(1, done)
        assertEquals("still calculated", "", phone.bridge.session.input.units)
        assertEquals(5.65, phone.plan()!!.units, 0.0)

        drag(0.62f, 1f)
        val own = check()
        press()
        assertEquals(own, phone.bridge.session.input.units)
        reopen()
        rule.onNodeWithText("Use calculated, 5.65 u").performClick()
        assertEquals("and there is a way back", "", phone.bridge.session.input.units)
    }

    @Test
    fun withoutAGlucoseNothingIsSetByChance() {
        ready(cgm = 0)
        show { GlucoseWheel(phone.bridge) { done++ } }
        assertEquals("Turn to choose", button())
        rule.onNodeWithText("Turn to choose").performClick()
        assertEquals("", phone.bridge.session.input.glucose)
        assertEquals(0, done)
        drag(0.38f, 1f)
        val number = check()
        press()
        assertEquals(number, phone.bridge.session.input.glucose)
    }

    @Test
    fun theUnitIsAskedForAndNotGuessed() {
        dataStore.glucoseUnitPreference.value = null
        ready()
        show { GlucoseWheel(phone.bridge) { done++ } }
        rule.onNodeWithText("mmol/L").performClick()
        rule.waitForIdle()
        assertEquals(GlucoseUnit.MMOL, dataStore.glucoseUnitPreference.value)
        check("10.1")
    }
}
