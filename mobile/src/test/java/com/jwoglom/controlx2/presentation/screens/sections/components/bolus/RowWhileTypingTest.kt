package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.takeExtendedBolus
import com.jwoglom.controlx2.presentation.takePumpTime
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.test.snapshots.Edges
import com.jwoglom.controlx2.test.snapshots.PhoneEdges
import com.jwoglom.controlx2.test.snapshots.TurnableWindow
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A row that comes in above the field in which somebody is typing. The finger stays in it, so it has to stay in sight. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w923dp-h923dp-xhdpi")
class RowWhileTypingTest {
    @get:Rule
    val rule = createComposeRule()

    private val port = object : BolusPort {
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
    private var actions by mutableStateOf(true)
    private var width by mutableStateOf(915)
    private var height by mutableStateOf(412)
    private var scale by mutableStateOf(1f)
    private var keyboard by mutableStateOf(0)
    private var page by mutableStateOf(0)
    private fun pumpSeconds(ago: Long) = HistoryLogViewModel.estimateCurrentPumpTimeSec() - ago

    @After
    fun back() {
        dataStore.extendedBolus.value = null
        dataStore.pumpTime.value = null
    }

    @Test fun aLineAboveTheFields() = theFieldStaysInSight { dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(40 * 60), 2000, 7200, 1)) }
    @Test fun aBannerAboveTheFields() = theFieldStaysInSight { actions = false }

    private fun theFieldStaysInSight(come: () -> Unit) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        dataStore.extendedBolus.value = null
        dataStore.takePumpTime(TimeSinceResetResponse(pumpSeconds(0), 1000), cached = false)
        dataStore.pumpTime.value = dataStore.moments.time
        val session = BolusSession(MainScope(), port) {}
        rule.setContent {
            CxPreview {
                TurnableWindow(width, height, scale) {
                    PhoneEdges(Edges(keyboard = keyboard.dp)) {
                        key(page) { BolusScreen(session, onClose = {}, openSettings = {}, gate = BolusGate(connected = true, deliveryActions = actions), ownerCheck = null) }
                    }
                }
            }
        }
        fun settle() { rule.mainClock.advanceTimeBy(1000); rule.waitForIdle() }
        val wrong = mutableListOf<String>()
        for ((w, h, k) in listOf(Triple(915, 412, 190), Triple(915, 412, 240), Triple(640, 320, 180), Triple(412, 440, 0), Triple(412, 440, 160))) for (text in listOf(1f, 1.3f, 2f)) for (name in listOf("Carbs", "Glucose", "Dose")) {
            rule.runOnIdle { actions = true; dataStore.extendedBolus.value = null; page++; width = w; height = h; scale = text; keyboard = 0 }
            settle()
            rule.runOnIdle {
                session.open(BolusInput(carbs = "4"))
                session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 230, 850, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
                session.onPumpMessage(LastBGResponse(0, 0, 0))
                session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
            }
            settle()
            val field = rule.onNodeWithContentDescription(name, substring = true)
            if (name != "Dose") rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription(name, substring = true))
            field.performClick()
            rule.runOnIdle { keyboard = k }
            settle()
            fun at() = field.getUnclippedBoundsInRoot()
            fun isSeen() = at().let { it.top >= 23.dp && it.bottom <= (h - k + 1).dp }
            val before = at()
            val wasSeen = isSeen()
            rule.runOnIdle { come() }
            settle()
            if (wasSeen && !isSeen()) wrong += "$w x $h, text x$text, keyboard $k, $name: was at ${before.top}..${before.bottom}, is at ${at().top}..${at().bottom}"
            field.assertIsFocused()
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
