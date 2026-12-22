package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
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
class BolusProgressTest {
    @get:Rule
    val rule = createComposeRule()

    private val order = BolusOrder(BolusParameters(3.4, 34, 0), BolusCalcUnits.fromUser(3.4), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())

    /** The pump takes a bolus a second or two after it was approved: just when someone who sees a mistake reaches for the button. */
    @Test
    fun aTapToCancelNeverLetsItRun() {
        var stage by mutableStateOf<BolusStage>(BolusStage.Sending(order, 77, needsApproval = false, approved = true, since = Instant.now()))
        var stopped = 0
        var closed = 0
        rule.setContent { CxPreview(dark = true) { BolusProgress(stage, connected = true, onStop = { stopped++ }, onClose = { closed++ }) } }
        val cancel = rule.onNodeWithText("Cancel the bolus").getUnclippedBoundsInRoot()
        stage = BolusStage.Running(order, 77, BolusPhase.DELIVERING, Instant.now())
        rule.waitForIdle()
        assertEquals(cancel, rule.onNodeWithText("Stop the bolus").getUnclippedBoundsInRoot())
        rule.onRoot().performTouchInput { click(center.copy(y = ((cancel.top + cancel.bottom) / 2).toPx())) }
        assertEquals("stopped and closed", 1 to 0, stopped to closed)
    }
}
