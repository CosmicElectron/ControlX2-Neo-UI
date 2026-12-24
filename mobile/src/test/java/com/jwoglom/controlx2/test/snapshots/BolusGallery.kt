package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.OwnerCheck
import com.jwoglom.controlx2.presentation.screens.BottomScaffoldState
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusApprovalDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusScreen
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.testutil.FakeOwnerCheck
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

class BolusGallery : GalleryTest() {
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

    private val open = BolusGate(connected = true, deliveryActions = true)

    private fun session(
        input: BolusInput = BolusInput(), cgm: Int = 130, iob: Long = 0, answered: Boolean = true, carbs: Boolean = true,
        then: BolusSession.() -> Unit = {},
    ): BolusSession = BolusSession(MainScope(), Port, { java.time.Instant.now().plusSeconds(later) }) {}.apply {
        open(input)
        if (answered) {
            onPumpMessage(BolusCalcDataSnapshotResponse(false, cgm, iob, 142, 110, 36, carbs, 10_000, 10_000, 0, false, false, true))
            onPumpMessage(LastBGResponse(0, 0, 0))
            onPumpMessage(TimeSinceResetResponse(1000, 1000))
        }
        then()
    }

    /** Seconds that the clock of the bolus is ahead. */
    private var later = 0L
    /** Nobody has said yes for a minute. Then the pump has answered the form again. */
    private fun BolusSession.runOut() {
        later = 0; deliver(); granted(); later = 61; flow.confirm()
        onPumpMessage(BolusCalcDataSnapshotResponse(false, 182, 850, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        onPumpMessage(LastBGResponse(0, 0, 0))
        onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }

    private fun BolusSession.deliver() = deliver(plan(GlucoseUnit.MMOL, open))
    private fun BolusSession.granted() = onPumpMessage(BolusPermissionResponse(0, 77, 0))
    private fun BolusSession.toRunning() {
        deliver(); granted(); flow.confirm()
        onPumpMessage(InitiateBolusResponse(0, 77, 0))
        onPumpMessage(CurrentBolusStatusResponse(1, 77, 1000 - 65, 4100, 0, 0))
    }
    private fun BolusSession.over() = onPumpMessage(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
    private fun BolusSession.result(given: Long, status: BolusStatus) =
        onPumpMessage(LastBolusStatusResponse(1, 77, 100, given, status.id(), 0, 0, 0, byteArrayOf(0, 0)))

    private fun page(name: String, gate: BolusGate = open, make: () -> BolusSession) = shoot("bolus-$name") {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = gate.connected
        val session = make()
        val screen: @Composable () -> Unit = { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate) }
        return@shoot screen
    }

    private val meal = BolusInput(carbs = "45")

    // --- Form ---------------------------------------------------------------------------------------------------------------

    @Test fun empty() = page("empty") { session() }
    @Test fun meal() = page("meal") { session(meal) }
    /**
     * The README's pictures: the moment of the home page of the gallery (7.2 mmol/L, 1.85 u on board), so that the home page and the
     * bolus page beside it say the same.
     */
    @Test fun readmeMeal() = page("readme-meal") { session(meal, cgm = 130, iob = 1850) }
    @Test fun readmeDelivering() = page("readme-delivering") { session(meal, cgm = 130, iob = 1850) { toRunning() } }
    @Test fun readmeDelivered() = page("readme-delivered") { session(meal, cgm = 130, iob = 1850) { toRunning(); over(); result(4500, BolusStatus.COMPLETE) } }
    @Test fun mealWithHigh() = page("meal-high") { session(meal, cgm = 182, iob = 850) }
    @Test fun covered() = page("covered") { session(meal, cgm = 182, iob = 3200) }
    @Test fun low() = page("low") { session(meal, cgm = 74) }
    @Test fun lowDeclined() = page("low-declined") { session(meal, cgm = 74) { useCorrection(CorrectionKind.LESS, false) } }
    @Test fun ownDose() = page("own-dose") { session(meal.copy(units = "3.5"), cgm = 182, iob = 850) }
    @Test fun typedGlucose() = page("typed-glucose") { session(meal.copy(glucose = "12.4")) }
    @Test fun wrongGlucose() = page("wrong-glucose") { session(meal.copy(glucose = "74")) }
    @Test fun noSensor() = page("no-sensor") { session(meal, cgm = 0, iob = 850) }
    @Test fun halfGrams() = page("half-grams") { session(BolusInput(carbs = "12.5"), cgm = 126) }
    @Test fun tooMuch() = page("too-much") { session(BolusInput(carbs = "120")) }
    @Test fun carbsOff() = page("carbs-off") { session(meal, carbs = false) }
    @Test fun waiting() = page("waiting") { session(meal, answered = false) }
    @Test fun disconnected() = page("disconnected", open.copy(connected = false)) { session(meal, cgm = 182) }
    @Test fun disconnectedForLong() = page("disconnected-long", open.copy(connected = false)) { session(meal, answered = false) }
    @Test fun coveredGlucose() = page("covered-glucose") { session(BolusInput(glucose = "10"), iob = 3000) }
    @Test fun switchedOff() = page("switched-off", open.copy(deliveryActions = false)) { session(meal) }

    @Test fun largeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("large-font") { session(meal, cgm = 182, iob = 850) }
    }

    /** The largest text of Android on the smallest phone. */
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun tightest() {
        RuntimeEnvironment.setFontScale(2f)
        page("tightest-own-dose") { session(meal.copy(units = "3.5"), cgm = 182, iob = 850) }
    }
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun tightestUnreadable() {
        RuntimeEnvironment.setFontScale(2f)
        page("tightest-unreadable") { session(meal.copy(units = "."), cgm = 182, iob = 850) }
    }

    // --- Questions -------------------------------------------------------------------------------------------------------------

    @Test fun confirmAsking() = page("confirm-asking") { session(meal, cgm = 182, iob = 850) { deliver() } }
    @Test fun confirm() = page("confirm") { session(meal, cgm = 182, iob = 850) { deliver(); granted() } }
    @Test fun confirmOwnDose() = page("confirm-own-dose") { session(meal.copy(units = "7.5"), cgm = 182, iob = 850) { deliver(); granted() } }
    /** No room to go up or down from where "Review" was, so "Deliver" is the lower button. */
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi") fun confirmOnItsSide() {
        lateinit var made: BolusSession
        shoot("bolus-confirm-on-its-side", act = {
            onNode(hasText("Review", substring = true) and hasClickAction()).performClick()
            runOnUiThread { made.granted() }
        }) {
            setUpPreviewState(dataStore)
            made = session(meal.copy(units = "7.5"), cgm = 182, iob = 850)
            val shown = made
            return@shoot { BolusScreen(shown, onClose = {}, openSettings = {}, gate = open) }
        }
    }
    @Test fun confirmRefused() = page("confirm-refused") { session(meal) { deliver(); onPumpMessage(BolusPermissionResponse(1, 0, 3)) } }
    /** The pump says something new while the question stands. */
    private fun BolusSession.hears(cgm: Int, iob: Long) {
        onPumpMessage(BolusCalcDataSnapshotResponse(false, cgm, iob, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        onPumpMessage(LastBGResponse(0, 0, 0))
        onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }
    @Test fun ranOut() = page("ran-out") { session(meal, cgm = 182, iob = 850) { runOut() } }
    @Test fun ranOutTyped() = page("ran-out-typed") { session(meal.copy(units = "3.5"), cgm = 182, iob = 850) { runOut() } }
    @Test fun changedByInsulin() = page("changed-by-insulin") { session(meal) { deliver(); granted(); hears(130, 2000) } }
    @Test fun changedByGlucose() = page("changed-by-glucose") { session(meal, cgm = 182) { deliver(); granted(); hears(164, 0) } }
    @Test fun changedByOnBoard() = page("changed-by-on-board") { session(meal, cgm = 182, iob = 850) { deliver(); granted(); hears(182, 950) } }
    @Test fun confirmOwnDoseOtherInsulin() = page("confirm-own-dose-other-insulin") {
        session(meal.copy(units = "3.5"), cgm = 182, iob = 850) { deliver(); granted(); hears(182, 2850) }
    }
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun changedTightest() {
        RuntimeEnvironment.setFontScale(2f)
        page("changed-tightest") { session(meal, cgm = 182, iob = 850) { deliver(); granted(); hears(182, 950) } }
    }
    @Test fun confirmLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("confirm-large-font") { session(meal, cgm = 182, iob = 850) { deliver(); onPumpMessage(BolusPermissionResponse(1, 0, 3)) } }
    }

    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun confirmTightest() {
        RuntimeEnvironment.setFontScale(2f)
        page("confirm-tightest") { session(meal, cgm = 182, iob = 850) { deliver(); granted() } }
    }

    /** The finger is asked for before a bolus, and the phone has lost its screen lock. */
    private fun withoutLock(name: String) = shoot("bolus-$name", act = { onAllNodes(hasText("Deliver", substring = true) and hasClickAction()).onLast().performClick() }) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        val session = session(meal, cgm = 182, iob = 850) { deliver(); granted() }
        val check = FakeOwnerCheck(OwnerCheck.State.NO_SCREEN_LOCK)
        return@shoot { BolusScreen(session, onClose = {}, openSettings = {}, gate = open, ownerCheck = check) }
    }
    @Test fun confirmWithoutLock() = withoutLock("confirm-without-lock")
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun confirmWithoutLockLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        withoutLock("confirm-without-lock-large-font")
    }

    private fun approval(name: String, watch: Boolean, auto: Int) = shoot("bolus-$name") {
        setUpPreviewState(dataStore)
        val asked = BolusApproval(InitiateBolusRequest(4100, 77, 1, 4100, 0, 45, 130, 0), watch, auto, 60, Instant.now().minusSeconds(17))
        val screen: @Composable () -> Unit = {
            LandingForPreview(chart = previewDay())
            BolusApprovalDialog(asked, Instant.now(), {}, {})
        }
        return@shoot screen
    }

    @Test fun approve() = approval("approve", watch = false, auto = 0)
    @Test fun approveWatch() = approval("approve-watch", watch = true, auto = 30)

    // --- Under way ----------------------------------------------------------------------------------------------------------------

    @Test fun sending() = page("sending") { session(meal) { deliver(); granted(); flow.confirm(); flow.approved() } }
    @Test fun resumed() = page("resumed") { session(meal) { close(); flow.follow(4.1, 77, resumed = true) } }
    @Test fun runningLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("running-large-font", open.copy(connected = false)) { session(meal) { toRunning(); flow.stop() } }
    }
    @Test fun delivering() = page("delivering") { session(meal) { toRunning() } }
    @Test fun deliveringOutOfReach() = page("delivering-out-of-reach", open.copy(connected = false)) { session(meal) { toRunning() } }
    @Test fun stopRefused() = page("stop-refused") {
        session(meal) { toRunning(); flow.stop(); onPumpMessage(CancelBolusResponse(1, 77, 2)); onPumpMessage(CurrentBolusStatusResponse(1, 77, 1000 - 65, 4100, 0, 0)) }
    }
    @Test fun stopping() = page("stopping", open.copy(connected = false)) { session(meal) { toRunning(); flow.stop() } }
    @Test fun delivered() = page("delivered") { session(meal) { toRunning(); over(); result(5060, BolusStatus.COMPLETE) } }
    @Test fun stoppedEarly() = page("stopped-early") { session(meal) { toRunning(); over(); result(1350, BolusStatus.STOPPED_USER_TERMINATED) } }
    @Test fun refused() = page("refused") { session(meal) { deliver(); granted(); flow.confirm(); onPumpMessage(InitiateBolusResponse(1, 77, 0)) } }

    private fun bar(name: String, make: BolusSession.() -> Unit) = shoot("bolus-bar-$name") {
        setUpPreviewState(dataStore)
        val session = session(meal) { make(); close() }
        val screen: @Composable () -> Unit = { LandingForPreview(sheet = BottomScaffoldState.NONE, chart = previewDay(), bolus = session) }
        return@shoot screen
    }

    @Test fun barRunning() = bar("running") { toRunning() }
    @Test fun barStoppedEarly() = shoot("bolus-bar-stopped-early") {
        setUpPreviewState(dataStore)
        val session = session(meal) { toRunning(); close(); over(); result(1350, BolusStatus.STOPPED_ALARM) }
        val screen: @Composable () -> Unit = { LandingForPreview(chart = previewDay(), bolus = session) }
        return@shoot screen
    }
}
