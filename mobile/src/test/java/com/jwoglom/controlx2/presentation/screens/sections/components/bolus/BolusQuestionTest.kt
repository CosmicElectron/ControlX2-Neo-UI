package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusQuestionTest {
    @get:Rule
    val rule = createComposeRule()

    private val order = BolusOrder(BolusParameters(3.4, 34, 0), BolusCalcUnits.fromUser(3.4), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
    private var question by mutableStateOf<BolusQuestion>(BolusQuestion.First(order, BolusPermission.Granted(77)))
    private val second = BolusQuestion.Second(order, BolusApproval(InitiateBolusRequest(3400, 77, 0, 0, 0, 0, 0, 0), false, 0, 60, isOwn = true))
    private val said = mutableListOf<String>()

    private fun show() = rule.setContent {
        CxPreview(dark = true) {
            BolusQuestionCard(
                question, Instant.now(), GlucoseUnit.MMOL, calculated = null,
                onConfirm = { said += "deliver"; question = second }, onApprove = { said += "approve" }, onBack = { said += "back" },
            )
        }
    }

    /** The second button comes up right where the first one was. */
    @Test
    fun aDoubleTapDoesNotAnswerBothQuestions() {
        show()
        val at = rule.onNodeWithText("Deliver 3.40 units").getUnclippedBoundsInRoot().let { Offset(206f, (it.top + it.bottom).value / 2) }
        fun tap() = rule.onRoot().performTouchInput { click(Offset(at.x.dp.toPx(), at.y.dp.toPx())) }
        rule.mainClock.autoAdvance = false
        tap()
        repeat(3) {
            rule.mainClock.advanceTimeBy(120)
            tap()
        }
        assertEquals(listOf("deliver"), said)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        tap()
        rule.waitForIdle()
        assertEquals("a moment later it counts", listOf("deliver", "approve"), said)
    }

    @Test
    fun theDoseStandsStillBetweenTheTwo() {
        show()
        val before = rule.onNodeWithText("3.40 units").getUnclippedBoundsInRoot()
        rule.runOnIdle { question = second }
        rule.onNodeWithText("Approve this bolus?").assertIsDisplayed()
        assertEquals(before, rule.onNodeWithText("3.40 units").getUnclippedBoundsInRoot())
    }

    /** It is no window of its own, so a finger beside it must not reach the form below. */
    @Test
    fun beside_theCard_isTheWayBack() {
        show()
        rule.onRoot().performTouchInput { click(Offset(10.dp.toPx(), 40.dp.toPx())) }
        rule.waitForIdle()
        assertEquals(listOf("back"), said)
        rule.onNodeWithText("Deliver this bolus?").performTouchInput { click() }
        rule.waitForIdle()
        assertEquals("on the card itself nothing happens", listOf("back"), said)
    }
}
