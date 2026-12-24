package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusQuestionTest {
    /** The switch "Remove animations" in Android, for the tests that say so. */
    private object Motion : MotionDurationScale {
        override var scaleFactor = 1f
    }

    @OptIn(ExperimentalTestApi::class)
    @get:Rule
    val rule = createComposeRule(Motion)

    @After
    fun cleanUp() { Motion.scaleFactor = 1f }

    private val order = BolusOrder(BolusParameters(3.4, 34, 0), BolusCalcUnits.fromUser(3.4), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
    private var permission by mutableStateOf<BolusPermission>(BolusPermission.Granted(77))
    private var review by mutableStateOf<Rect?>(null)
    private val said = mutableListOf<String>()

    private fun show() = rule.setContent {
        CxPreview(dark = true) {
            BolusQuestionCard(
                order, permission, GlucoseUnit.MMOL, calculated = null, onConfirm = { said += "deliver" }, onBack = { said += "back" }, reviewButton = review,
            )
        }
    }

    private fun bounds(text: String = "Deliver 3.40 units") = rule.onNodeWithText(text).getUnclippedBoundsInRoot()
    private fun tap(y: Dp) = rule.onRoot().performTouchInput { click(Offset(centerX, y.toPx())) }

    @Test
    fun deliverTakesNoTapInTheMomentItAppears() = appears()

    /** It is counted, not animated. */
    @Test
    fun norDoesItWithTheAnimationsOfThePhoneSwitchedOff() {
        Motion.scaleFactor = 0f
        appears()
    }

    private fun appears() {
        permission = BolusPermission.Asking
        show()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(3000)
        rule.runOnUiThread {
            permission = BolusPermission.Granted(77)
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val at = bounds().let { (it.top + it.bottom) / 2 }
        repeat(3) {
            tap(at)
            rule.mainClock.advanceTimeBy(110)
        }
        rule.onNodeWithText("Deliver 3.40 units").assertIsNotEnabled()
        assertEquals(emptyList<String>(), said)
        // A finger that came down too early does not count when it goes up either.
        rule.onRoot().performTouchInput { down(Offset(centerX, at.toPx())) }
        rule.mainClock.advanceTimeBy(300)
        rule.onRoot().performTouchInput { up() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(emptyList<String>(), said)
        rule.onNodeWithText("Deliver 3.40 units").assertIsEnabled()
        tap(at)
        rule.mainClock.advanceTimeBy(100)
        assertEquals("a moment later it counts", listOf("deliver"), said)
    }

    /** Else a double tap on "Review" opens the question and closes it. */
    @Test
    fun aNewCardIsNotClosedByTheSecondTapOnReview() {
        rule.mainClock.autoAdvance = false
        show()
        rule.mainClock.advanceTimeByFrame()
        repeat(4) {
            rule.onRoot().performTouchInput { click(Offset(10.dp.toPx(), 40.dp.toPx())) }
            rule.onNodeWithText("Go back").performTouchInput { click() }
            rule.mainClock.advanceTimeBy(110)
        }
        assertEquals(emptyList<String>(), said)
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithText("Go back").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("back"), said)
    }

    /** With the keyboard up "Review" stands in the middle of the screen, just where the card comes up. */
    @Test
    fun deliverKeepsOutOfThePlaceOfReviewWhereverThatWas() {
        show()
        val height = rule.onRoot().getUnclippedBoundsInRoot().let { it.bottom - it.top }
        val middle = bounds("Deliver this bolus?").top
        var place = 60.dp
        while (place < height - 54.dp) {
            rule.runOnIdle { review = with(rule.density) { Rect(16.dp.toPx(), place.toPx(), 396.dp.toPx(), (place + 54.dp).toPx()) } }
            val deliver = bounds()
            assertTrue("Review at $place, Deliver at $deliver", deliver.bottom <= place || deliver.top >= place + 54.dp)
            assertTrue("the card is on the screen", bounds("Deliver this bolus?").top > 40.dp && bounds("Go back").bottom < height - 8.dp)
            place += 20.dp
        }
        assertEquals("nothing in the way, so it is in the middle", middle, bounds("Deliver this bolus?").top)
    }

    /** It is no window of its own, so a finger beside it must not reach the form below. */
    @Test
    fun beside_theCard_isTheWayBack() {
        show()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(NEW_FOR_MS)
        rule.onRoot().performTouchInput { click(Offset(10.dp.toPx(), 40.dp.toPx())) }
        rule.waitForIdle()
        assertEquals(listOf("back"), said)
        rule.onNodeWithText("Deliver this bolus?").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals("on the card itself nothing happens", listOf("back"), said)
    }
}
