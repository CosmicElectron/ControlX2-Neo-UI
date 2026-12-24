package com.jwoglom.controlx2.test.snapshots

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusScreen
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The way of a bolus through its page, picture by picture: what stands on the screen between one step and the next. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-xhdpi")
@OptIn(ExperimentalRoborazziApi::class)
class BolusFlowFilm {
    @get:Rule
    val rule = createComposeRule()

    private object Port : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() {}
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) {}
        override fun cancel(bolusId: Int) {}
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting() = true
    }

    private val gate = BolusGate(connected = true, deliveryActions = true)
    private val session = BolusSession(MainScope(), Port) {}

    private fun shoot(name: String, i: Int) {
        val file = File("src/test/snapshots/gallery/flow-$name-%02d.png".format(i))
        file.parentFile?.mkdirs()
        rule.onRoot().captureRoboImage(file)
    }

    private fun open() {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(BolusInput(carbs = "45"))
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 130, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        rule.setContent {
            CxPreview(dark = true) {
                LandingForPreview(chart = previewDay())
                BolusScreen(session, onClose = {}, openSettings = {}, gate = gate)
            }
        }
        rule.waitForIdle()
    }

    /** @param late how many frames the service needs to pass it on */
    private fun film(name: String, late: Int) {
        open()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Review 5.06 units").performClick()
        repeat(36) {
            if (it == late) session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
            shoot("$name-a", it)
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.advanceTimeBy(1500)
        rule.onNodeWithText("Deliver 5.06 units").performClick()
        repeat(28) {
            if (it == late) session.flow.approved()
            shoot("$name-b", it)
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test fun atOnce() = film("soon", 0)
    @Test fun aLittleLater() = film("late", 6)
}
