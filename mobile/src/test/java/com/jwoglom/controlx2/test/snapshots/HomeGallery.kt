package com.jwoglom.controlx2.test.snapshots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.PumpCriticalErrorState
import com.jwoglom.controlx2.presentation.components.HistorySync
import com.jwoglom.controlx2.presentation.components.HistorySyncBar
import com.jwoglom.controlx2.presentation.components.ServiceDisabledBanner
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import org.junit.Test
import java.time.Instant

class HomeGallery : GalleryTest() {
    private fun home(name: String, change: () -> Unit = {}) = shoot("home-$name") {
        setUpPreviewState(dataStore)
        change()
        return@shoot { LandingForPreview(chart = previewDay()) }
    }

    @Test fun inRange() = home("in-range")

    /** What scrolls up goes under the top bar, and not through it. */
    @Test fun scrolled() = shoot("home-scrolled", act = {
        onNode(hasScrollAction() and hasScrollToIndexAction()).performTouchInput { swipeUp(startY = centerY, endY = centerY - 190.dp.toPx(), durationMillis = 900) }
    }) {
        setUpPreviewState(dataStore)
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        return@shoot { LandingForPreview(chart = previewDay()) }
    }

    @Test fun high() = home("high") {
        dataStore.cgmReading.value = 238
        dataStore.cgmDeltaArrow.value = "▲▲"
        dataStore.controlIQMode.value = UserMode.EXERCISE
        dataStore.cartridgeRemainingUnits.value = 34
    }

    @Test fun low() = home("low") {
        dataStore.cgmReading.value = 61
        dataStore.cgmDeltaArrow.value = "▼"
        dataStore.controlIQMode.value = UserMode.SLEEP
        dataStore.basalRate.value = "0.00u"
        dataStore.basalStatus.value = BasalStatus.CONTROLIQ_REDUCED
        dataStore.batteryPercent.value = 18
    }

    @Test fun belowScale() = home("below-scale") {
        dataStore.cgmReading.value = 0
        dataStore.cgmReadingStatus.value = EGVStatus.LOW
        dataStore.cgmDeltaArrow.value = "▼▼"
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        dataStore.basalRate.value = "0.00u"
    }

    @Test fun oldReading() = home("old-reading") {
        dataStore.cgmReadingTime.value = Instant.now().minusSeconds(26 * 60)
    }

    @Test fun disconnected() = home("disconnected") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(14 * 60)
        dataStore.cgmReadingTime.value = Instant.now().minusSeconds(16 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
    }

    @Test fun codeRefused() = home("code-refused") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(4 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE
    }

    @Test fun pumpError() = home("pump-error") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(4 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
        dataStore.pumpCriticalError.value = PumpCriticalErrorState(
            presentation = PumpCriticalErrorClassifier.classify(TandemError.SHARING_CONNECTION_WITH_TCONNECT_APP),
            firstSeenAt = Instant.now().minusSeconds(90), lastSeenAt = Instant.now(), occurrences = 3,
            errorStage = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED,
        )
    }

    @Test fun smallParts() = shoot("home-small-parts") {
        setUpPreviewState(dataStore)
        return@shoot {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ServiceDisabledBanner(serviceEnabled = false, onlySnoop = false) {}
                ServiceDisabledBanner(serviceEnabled = false, onlySnoop = false, turningOn = true) {}
                ServiceDisabledBanner(serviceEnabled = true, onlySnoop = true) {}
                HistorySyncBar(HistorySync(1840, 5000))
                HistorySyncBar(HistorySync(5000, 5000))
            }
        }
    }

    @Test fun nothingYet() = shoot("home-nothing-yet") {
        setUpPreviewState(dataStore)
        dataStore.cgmReading.value = null
        dataStore.cgmReadingTime.value = null
        dataStore.iobUnits.value = null
        dataStore.batteryPercent.value = null
        dataStore.cartridgeRemainingUnits.value = null
        dataStore.basalRate.value = null
        dataStore.basalStatus.value = null
        dataStore.lastBolusStatus.value = null
        dataStore.cgmSessionState.value = null
        dataStore.controlIQStatus.value = null
        dataStore.controlIQEnabled.value = null
        return@shoot { LandingForPreview() }
    }

    @Test fun mgdl() = home("mgdl") { dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL }

    @Test fun oldActions() = shoot("tab-pump") {
        setUpPreviewState(dataStore)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }
}
