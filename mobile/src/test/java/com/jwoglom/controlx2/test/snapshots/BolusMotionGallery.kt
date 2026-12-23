package com.jwoglom.controlx2.test.snapshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusDrop
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/** The drop of a bolus in motion, picture by picture, from the real animation on a clock that is moved by hand. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w240dp-h240dp-xhdpi")
@OptIn(ExperimentalRoborazziApi::class)
class BolusMotionGallery {
    @get:Rule
    val rule = createComposeRule()

    private val order = BolusOrder(BolusParameters(6.0, 60, 0), BolusCalcUnits.fromUser(6.0), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
    private val sending = BolusStage.Sending(order, 77, needsApproval = true, approved = true, since = Instant.now())
    private val running = BolusStage.Running(order, 77, BolusPhase.DELIVERING, Instant.now())

    private fun film(name: String, dark: Boolean, from: BolusStage, share: Float?, warmUp: Long, to: BolusStage, every: Long, frames: Int) {
        var stage by mutableStateOf(from)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CxPreview(dark) { Box(Modifier.size(240.dp).background(Cx.colors.background), contentAlignment = Alignment.Center) { BolusDrop(stage, share) } }
        }
        rule.mainClock.advanceTimeBy(warmUp)
        stage = to
        rule.mainClock.advanceTimeByFrame()
        repeat(frames) { i ->
            val file = File("src/test/snapshots/gallery/motion-$name-${if (dark) "dark" else "light"}-%02d.png".format(i))
            file.parentFile?.mkdirs()
            rule.onRoot().captureRoboImage(file)
            rule.mainClock.advanceTimeBy(every)
        }
    }

    private val over = BolusStage.Finished(order, 77, BolusOutcome.Delivered(6.0))
    private val stopped = BolusStage.Finished(order, 77, BolusOutcome.StoppedEarly(2.4, BolusStatus.STOPPED_WIRELESS))

    @Test fun comesUp() = film("enter", true, sending, null, 0, sending, 48, 12)
    @Test fun drips() = film("drip", true, running, 0.35f, 1600, running, 96, 16)
    @Test fun dripsInTheLight() = film("drip", false, running, 0.35f, 1600, running, 96, 16)
    @Test fun isDone() = film("done", true, running, 0.8f, 2000, over, 64, 16)
    @Test fun isDoneInTheLight() = film("done", false, running, 0.8f, 2000, over, 64, 16)
    @Test fun isStopped() = film("stopped", true, running, 0.7f, 2000, stopped, 64, 12)
}
