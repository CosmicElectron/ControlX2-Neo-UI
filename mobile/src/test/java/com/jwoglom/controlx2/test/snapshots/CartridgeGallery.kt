package com.jwoglom.controlx2.test.snapshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.LandingBottomBar
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.sections.CartridgeActions
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.CartridgeRuns
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.FillEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.FillKind
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.Workflow
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.response.control.EnterChangeCartridgeModeResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.DetectingCartridgeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.ExitFillTubingModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillTubingStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse.LoadState
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.math.BigInteger
import java.time.Instant

/**
 * Every state of the cartridge page, as a picture. A t:slim X2 first, then the Mobi: menu and the three workflows.
 * Record: `./gradlew :mobile:recordRoborazziDebug --tests "*CartridgeGallery*"`
 */
class CartridgeGallery : GalleryTest() {
    private val now = Instant.now()
    private val fills = listOf(
        FillEvent(FillKind.CARTRIDGE, now.minusSeconds(2 * 86400 + 5 * 3600), 287f),
        FillEvent(FillKind.TUBING, now.minusSeconds(2 * 86400 + 5 * 3600 - 300), 9.5f),
        FillEvent(FillKind.CANNULA, now.minusSeconds(2 * 86400 + 5 * 3600 - 700), 0.3f),
    )

    @Before
    fun clean() {
        CartridgeRuns.clearAll()
        Prefs(RuntimeEnvironment.getApplication()).setInsulinDeliveryActions(true)
    }

    private fun base(mobi: Boolean) {
        val ds = dataStore
        setUpPreviewState(ds)
        ds.setupDeviceName.value = if (mobi) "Tandem Mobi 123" else "tslim X2 ***789"
        ds.cartridgeRemainingUnits.value = 142
        ds.basalStatus.value = BasalStatus.CONTROLIQ_INCREASED
        ds.loadStatusResponse.value = LoadStatusResponse(false, LoadState.PRIME_NUDGE, 1)
        ds.inChangeCartridgeMode.value = false
        ds.inFillTubingMode.value = false
        listOf(ds.enterChangeCartridgeState, ds.detectingCartridgeState, ds.fillTubingState, ds.exitFillTubingState, ds.fillCannulaState)
            .forEach { it.value = null }
        // the pump has been asked about alerts, and has none
        noAlerts()
    }

    private fun noAlerts() {
        dataStore.notificationBundle.value = PumpAlerts().apply {
            add(AlertStatusResponse(BigInteger.ZERO))
            add(AlarmStatusResponse(BigInteger.ZERO))
            add(CGMAlertStatusResponse(0L))
            add(ReminderStatusResponse(BigInteger.ZERO))
            add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO))
            add(HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)))
        }
    }

    private fun alert() {
        dataStore.notificationBundle.value = PumpAlerts().apply {
            add(AlertStatusResponse(BigInteger.ONE))
            add(AlarmStatusResponse(AlarmStatusResponse.AlarmResponseType.RESUME_PUMP_ALARM))
            add(CGMAlertStatusResponse(0L))
            add(ReminderStatusResponse(BigInteger.ZERO))
            add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO))
            add(HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)))
        }
    }

    private fun stopped() { dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED }

    /** A run that started before the messages came, as in life. */
    private fun run(w: Workflow, body: com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.WorkflowRun.() -> Unit = {}) {
        val baseline = when (w) {
            Workflow.CHANGE_CARTRIDGE -> listOf(null, null)
            Workflow.FILL_TUBING -> listOf(null, null)
            Workflow.FILL_CANNULA -> listOf(null)
        }
        CartridgeRuns.open(w) { baseline }.body()
    }

    @Composable
    private fun Page(
        open: Workflow? = null,
        fills: List<FillEvent>? = this.fills,
    ) {
        Box(Modifier.fillMaxSize()) {
            CartridgeActions(
                innerPadding = PaddingValues(bottom = 67.dp),
                sendPumpCommands = { _, _ -> },
                _changeCartridgeMenuState = open == Workflow.CHANGE_CARTRIDGE,
                _fillTubingMenuState = open == Workflow.FILL_TUBING,
                _fillCannulaMenuState = open == Workflow.FILL_CANNULA,
                previewFills = fills,
                navigateBack = {},
            )
            Box(Modifier.align(Alignment.BottomCenter)) {
                LandingBottomBar(LandingSection.ACTIONS, 0, {}, {})
            }
        }
    }

    private fun page(
        name: String,
        mobi: Boolean = true,
        open: Workflow? = null,
        fills: List<FillEvent>? = this.fills,
        act: ComposeContentTestRule.() -> Unit = {},
        setup: () -> Unit = {},
    ) = shoot(name, act = act) {
        CartridgeRuns.clearAll()
        base(mobi)
        setup()
        return@shoot { Page(open, fills) }
    }

    private val scrollDown: ComposeContentTestRule.() -> Unit = {
        onNode(hasScrollAction()).performScrollToIndex(4)
    }

    // --- t:slim X2 ------------------------------------------------------------------------------------------------------

    @Test fun tslimGuide() = page("cartridge-x2-guide", mobi = false)

    @Test fun tslimScrolled() = page("cartridge-x2-open", mobi = false, act = { onNodeWithText("How to change it").performClick() })

    @Test fun tslimLowAndStopped() = page("cartridge-x2-low-stopped", mobi = false) {
        dataStore.cartridgeRemainingUnits.value = 18
        dataStore.cartridgeRemainingEstimate.value = true
        stopped()
    }

    @Test fun tslimNoHistory() = page("cartridge-x2-no-history", mobi = false, fills = emptyList())

    @Test fun tslimLoading() = page("cartridge-x2-loading", mobi = false, fills = null) {
        dataStore.cartridgeRemainingUnits.value = null
    }

    @Test fun tslimDisconnected() = page("cartridge-x2-disconnected", mobi = false) {
        dataStore.pumpConnected.value = false
    }

    @Test fun tslimLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("cartridge-x2-large-font", mobi = false)
    }

    // --- Mobi: menu -----------------------------------------------------------------------------------------------------

    @Test fun menuIdle() = page("cartridge-menu-idle")

    @Test fun menuStopped() = page("cartridge-menu-stopped") { stopped() }

    @Test fun menuPumpWaitsForTubing() = page("cartridge-menu-pump-waits") {
        stopped()
        dataStore.loadStatusResponse.value = LoadStatusResponse(true, LoadState.PRIME_TUBING, 2)
    }

    @Test fun menuDeliveryOff() = page("cartridge-menu-delivery-off") {
        Prefs(RuntimeEnvironment.getApplication()).setInsulinDeliveryActions(false)
    }

    @Test fun menuDisconnected() = page("cartridge-menu-disconnected") { dataStore.pumpConnected.value = false }

    @Test fun menuLoading() = page("cartridge-menu-loading", fills = null) {
        dataStore.cartridgeRemainingUnits.value = null
        dataStore.basalStatus.value = null
        dataStore.loadStatusResponse.value = null
    }

    @Test fun menuStartInsulinDialog() = page("cartridge-menu-start-insulin", act = { onNodeWithText("Start insulin").performClick() }) { stopped() }

    // --- Change cartridge -----------------------------------------------------------------------------------------------

    private fun change(name: String, act: ComposeContentTestRule.() -> Unit = {}, setup: () -> Unit = {}) =
        page("cartridge-change-$name", open = Workflow.CHANGE_CARTRIDGE, act = act, setup = setup)

    @Test fun change1Stop() = change("1-stop")

    @Test fun change1BasalIq() = change("1-basal-iq") { dataStore.basalStatus.value = BasalStatus.BASALIQ_SUSPENDED }

    @Test fun change1StopDialog() = change("1-stop-dialog", { onAllNodesWithText("Stop insulin")[0].performClick() })

    @Test fun change2Start() = change("2-start") { stopped() }

    @Test fun change2AlertsBlock() = change("2-alerts") { stopped(); alert() }

    @Test fun change2AlertsUnknown() = change("2-alerts-unknown") { stopped(); dataStore.notificationBundle.value = null }

    @Test fun change2Refused() = change("2-refused", {
        onNodeWithText("Start cartridge change").performClick()
        waitForIdle()
        PumpAnswers.deliver(EnterChangeCartridgeModeResponse(1))
    }) { stopped() }

    @Test fun change2DeliveryOff() = change("2-delivery-off", { onNodeWithText("Start cartridge change").performClick() }) {
        stopped()
        Prefs(RuntimeEnvironment.getApplication()).setInsulinDeliveryActions(false)
    }

    @Test fun change2Disconnected() = change("2-disconnected", { onNodeWithText("Start cartridge change").performClick() }) {
        stopped()
        dataStore.pumpConnected.value = false
    }

    @Test fun change3Waiting() = change("3-waiting") {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true }
    }

    @Test fun change3NoWord() = change("3-no-word") {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true; waitFor(0) }
    }

    @Test fun change1Broken() = change("1-insulin-runs-again") {
        run(Workflow.CHANGE_CARTRIDGE) { entered = true }
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
    }

    @Test fun change4Swap() = change("4-swap") {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true }
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
    }

    @Test fun change4SwapLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        change("4-swap-large-font") {
            stopped()
            run(Workflow.CHANGE_CARTRIDGE) { entered = true }
            dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
        }
    }

    @Test fun change4Blocked() = change("4-swap-alert") {
        stopped(); alert()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true }
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
    }

    @Test fun change4OldReadyIsNotTrusted() = change("4-old-ready-ignored") {
        // a "ready" from an earlier change is already in the store when the page opens
        stopped()
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
    }

    @Test fun change4Leave() = change("4-leave-dialog", { onNodeWithText("End cartridge change").performClick() }) {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true }
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
    }

    @Test fun change5Detecting() = change("5-detecting") {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true; exitAsked = true }
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
        dataStore.detectingCartridgeState.value = DetectingCartridgeStateStreamResponse(60)
    }

    @Test fun change5NoWord() = change("5-no-word") {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true; exitAsked = true; waitFor(0) }
    }

    @Test fun change6Done() = change("6-done") {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true; exitAsked = true }
        dataStore.detectingCartridgeState.value = DetectingCartridgeStateStreamResponse(100)
    }

    @Test fun change6DoneScrolled() = change("6-done-scrolled", scrollDown) {
        stopped()
        run(Workflow.CHANGE_CARTRIDGE) { entered = true; exitAsked = true }
        dataStore.detectingCartridgeState.value = DetectingCartridgeStateStreamResponse(100)
    }

    // --- Fill tubing ----------------------------------------------------------------------------------------------------

    private fun tubing(name: String, act: ComposeContentTestRule.() -> Unit = {}, setup: () -> Unit = {}) =
        page("cartridge-tubing-$name", open = Workflow.FILL_TUBING, act = act, setup = setup)

    private fun button(down: Boolean) {
        dataStore.fillTubingState.value = FillTubingStateStreamResponse(FillTubingStateStreamResponse.buildCargo(if (down) 1 else 0))
    }

    @Test fun tubing1Stop() = tubing("1-stop")

    @Test fun tubing2Start() = tubing("2-start") { stopped() }

    @Test fun tubing2Disconnect() = tubing("2-disconnect-dialog", { onNodeWithText("Start tubing fill").performClick() }) { stopped() }

    @Test fun tubing3NotYet() = tubing("3-not-pressed") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true }
    }

    @Test fun tubing3Holding() = tubing("3-holding") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true }
        button(true)
    }

    @Test fun tubing3Released() = tubing("3-released") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true }
        button(false)
    }

    @Test fun tubing3ReleasedAlert() = tubing("3-released-alert") {
        stopped(); alert()
        run(Workflow.FILL_TUBING) { entered = true }
        button(false)
    }

    @Test fun tubing3ReleasedScrolled() = tubing("3-released-scrolled", scrollDown) {
        stopped(); alert()
        run(Workflow.FILL_TUBING) { entered = true }
        button(false)
    }

    @Test fun tubing3AfterRestart() = tubing("3-after-restart") {
        // the app was restarted: it has no run, but the pump says it is in fill mode
        stopped()
        dataStore.loadStatusResponse.value = LoadStatusResponse(true, LoadState.PRIME_TUBING, 2)
    }

    @Test fun tubing3Leave() = tubing("3-leave-dialog", { onNodeWithText("End tubing fill and leave").performClick() }) {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true }
        button(true)
    }

    @Test fun tubing4Exiting() = tubing("4-finishing") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true; exitAsked = true; waitFor(60) }
        button(false)
    }

    @Test fun tubing4Unconfirmed() = tubing("4-not-confirmed") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true; exitAsked = true; exitAccepted = true; waitFor(0) }
        button(false)
    }

    @Test fun tubing4PumpStateMessageIsNotDone() = tubing("4-pump-state-message") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true; exitAsked = true; waitFor(60) }
        // the long form of the message: general pump state, whose first byte means something else
        dataStore.exitFillTubingState.value = ExitFillTubingModeStateStreamResponse(true, 16L)
        button(false)
    }

    @Test fun tubing5Done() = tubing("5-done") {
        stopped()
        run(Workflow.FILL_TUBING) { entered = true; exitAsked = true; exitAccepted = true }
        dataStore.exitFillTubingState.value = ExitFillTubingModeStateStreamResponse(1)
    }

    // --- Fill cannula ---------------------------------------------------------------------------------------------------

    private fun cannula(name: String, act: ComposeContentTestRule.() -> Unit = {}, setup: () -> Unit = {}) =
        page("cartridge-cannula-$name", open = Workflow.FILL_CANNULA, act = act, setup = setup)

    @Test fun cannula3NoWord() = page("cartridge-cannula-3-no-word", open = Workflow.FILL_CANNULA) {
        stopped()
        run(Workflow.FILL_CANNULA) { sentTenths = 5; waitFor(0) }
    }

    @Test fun cannula1Stop() = cannula("1-stop")

    @Test fun cannula2Amount() = cannula("2-amount") { stopped() }

    @Test fun cannula2Largest() = cannula("2-amount-largest", { repeat(17) { onNodeWithContentDescription("More").performClick() } }) { stopped() }

    @Test fun cannula2Confirm() = cannula("2-confirm-dialog", { onNodeWithText("Fill with 0.3 units").performClick() }) { stopped() }

    @Test fun cannula2LargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        cannula("2-amount-large-font") { stopped() }
    }

    @Test fun cannula3Filling() = cannula("3-filling") {
        stopped()
        run(Workflow.FILL_CANNULA) { sentTenths = 5 }
    }

    @Test fun cannula4DoneStopped() = cannula("4-done-stopped") {
        stopped()
        run(Workflow.FILL_CANNULA) { sentTenths = 5 }
        dataStore.fillCannulaState.value = FillCannulaStateStreamResponse(2)
    }

    @Test fun cannula4Resumed() = cannula("4-done-running") {
        run(Workflow.FILL_CANNULA) { sentTenths = 5; resumed = true }
        dataStore.fillCannulaState.value = FillCannulaStateStreamResponse(2)
    }

    @Test fun cannulaOldFilledIsNotTrusted() = cannula("2-old-filled-ignored") {
        // "cannula filled" from last week is still in the store
        stopped()
        dataStore.fillCannulaState.value = FillCannulaStateStreamResponse(2)
    }

    @Test fun cannula4StartDialog() = cannula("4-start-insulin-dialog", { onAllNodesWithText("Start insulin")[0].performClick() }) {
        stopped()
        run(Workflow.FILL_CANNULA) { sentTenths = 5 }
        dataStore.fillCannulaState.value = FillCannulaStateStreamResponse(2)
    }
}
