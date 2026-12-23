package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.Composable
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusScreen
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.takeExtendedBolus
import com.jwoglom.controlx2.presentation.takePumpTime
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The bolus page, with a line about an extended bolus that was started on the pump and is still to come. */
class BolusExtendedGallery : GalleryTest() {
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

    private fun page(name: String, scale: Float = 1f, running: Boolean = true) {
        if (scale != 1f) RuntimeEnvironment.setFontScale(scale)
        shoot("bolus-$name") {
            setUpPreviewState(dataStore)
            val now = HistoryLogViewModel.estimateCurrentPumpTimeSec()
            dataStore.takePumpTime(TimeSinceResetResponse(now, 1000), cached = false)
            dataStore.pumpTime.value = dataStore.moments.time
            if (running) dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, now - 40 * 60, 2000, 7200, 1))
            val session = BolusSession(MainScope(), Port) {}.apply {
                open(BolusInput(carbs = "45"))
                onPumpMessage(BolusCalcDataSnapshotResponse(false, 182, 850, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
                onPumpMessage(LastBGResponse(0, 0, 0))
                onPumpMessage(TimeSinceResetResponse(1000, 1000))
            }
            val gate = BolusGate(connected = true, deliveryActions = true)
            val screen: @Composable () -> Unit = { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate) }
            return@shoot screen
        }
    }

    @Test fun extended() = page("extended")
    @Test fun extendedLarge() = page("extended-large", 1.3f)
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun extendedTightest() = page("extended-tightest", 2f)
}
