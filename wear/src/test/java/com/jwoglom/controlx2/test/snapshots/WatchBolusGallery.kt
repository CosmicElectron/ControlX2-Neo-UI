package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.ui.bolus.AskUnit
import com.jwoglom.controlx2.presentation.ui.bolus.BolusPage
import com.jwoglom.controlx2.presentation.ui.bolus.CarbsWheel
import com.jwoglom.controlx2.presentation.ui.bolus.DoseWheel
import com.jwoglom.controlx2.presentation.ui.bolus.GlucoseWheel
import com.jwoglom.controlx2.presentation.ui.home.WatchHome
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.PretendPhone
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

/** The bolus on the watch: form, wheels, question, every stage and every end, and what the home page shows meanwhile. */
class WatchBolusGallery : WatchGalleryTest() {
    private val phone = PretendPhone(Instant.now())

    private fun snapshot(cgm: Int = 182, iob: Long = 850, left: Int = 142, max: Int = 10_000, carbs: Boolean = true) =
        BolusCalcDataSnapshotResponse(false, cgm, iob, left, 110, 36, carbs, 10_000, max, 0, false, false, cgm > 0)

    private fun ready(cgm: Int = 182, iob: Long = 850, left: Int = 142, max: Int = 10_000, carbs: Boolean = true) {
        dataStore.ordinary(phone.now)
        dataStore.cgmReading.value = cgm
        phone.pump.snapshot = snapshot(cgm, iob, left, max, carbs)
    }

    private fun page(name: String, link: PumpLink = PumpLink.CONNECTED, holdsLink: Boolean = false, act: ComposeContentTestRule.() -> Unit = {}) =
        shoot("bolus-$name", act) { BolusPage({}, {}, phone.bridge, link, holdsLink) }

    private fun small(name: String, link: PumpLink = PumpLink.CONNECTED, act: ComposeContentTestRule.() -> Unit = {}) = page("small-$name", link, act = act)
    private fun large(name: String, act: ComposeContentTestRule.() -> Unit = {}) {
        RuntimeEnvironment.setFontScale(1.6f)
        page("large-$name", act = act)
    }

    private fun ComposeContentTestRule.scroll(screens: Float) {
        onRoot().performTouchInput {
            val total = height * screens
            var moved = 0f
            down(center.copy(y = height * 0.8f))
            moveBy(Offset(0f, -viewConfiguration.touchSlop))
            while (moved < total) {
                val step = minOf(24f, total - moved)
                moveBy(Offset(0f, -step), delayMillis = 40)
                moved += step
            }
            advanceEventTime(400)
            up()
        }
        waitForIdle()
    }

    // --- The form -------------------------------------------------------------------------------------------------------------

    @Test fun form() { ready(); phone.form(carbs = "45"); page("form") }
    @Test fun formEmpty() { ready(); phone.form(); page("form-empty") }
    @Test fun formAsking() { ready(); phone.bridge.open(); page("form-asking") }
    @Test fun formTyped() { ready(); phone.form(units = "4.1", carbs = "45", glucose = "12.4"); page("form-typed") }
    @Test fun formDeclined() { ready(); phone.form(carbs = "45"); phone.bridge.session.useCorrection(CorrectionKind.MORE, false); page("form-declined") }
    @Test fun formLow() { ready(cgm = 61); phone.form(carbs = "60"); page("form-low") }
    @Test fun formNoGlucose() { ready(cgm = 0); phone.form(carbs = "45"); page("form-no-glucose") }
    @Test fun formTooLarge() { ready(); phone.form(carbs = "112"); page("form-too-large") }
    @Test fun formNotNeeded() { ready(cgm = 0, iob = 3000); phone.form(glucose = "8.0"); page("form-not-needed") }
    @Test fun formCarbsOff() { ready(carbs = false); phone.form(carbs = "45"); page("form-carbs-off") }
    @Test fun formOldReading() { ready(); dataStore.cgmReadingTime.value = phone.now.minusSeconds(26 * 60); phone.form(carbs = "45"); page("form-old-reading") }
    @Test fun formTimeUnclear() { ready(); dataStore.cgmReadingTime.value = phone.now.plusSeconds(3 * 60 * 60); phone.form(carbs = "45"); page("form-time-unclear") }
    @Test @Config(qualifiers = SMALL_WATCH) fun formSmallTimeUnclear() { ready(); dataStore.cgmReadingTime.value = phone.now.plusSeconds(3 * 60 * 60); phone.form(carbs = "45"); page("small-form-time-unclear") }
    @Test fun formNoPump() { ready(); phone.form(carbs = "45"); phone.pumpIsThere = false; page("form-no-pump", PumpLink.RECONNECTING) }
    @Test fun formNoPhone() { ready(); phone.form(carbs = "45"); page("form-no-phone", PumpLink.NO_PHONE) }
    @Test fun formNoUnit() { ready(); dataStore.glucoseUnitPreference.value = null; phone.form(carbs = "45"); page("form-no-unit") }
    @Test fun formMgdl() { ready(cgm = 238); dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL; phone.form(carbs = "45"); page("form-mgdl") }
    @Test fun ownLink() { ready(); page("own-link", holdsLink = true) }

    @Test fun sum() { ready(); phone.form(carbs = "45"); page("sum", act = { scroll(0.95f) }) }
    @Test fun sumBelow() { ready(); phone.form(carbs = "45"); page("sum-below", act = { scroll(1.7f) }) }
    @Test fun sumTyped() { ready(); phone.form(units = "4.1", carbs = "45"); page("sum-typed", act = { scroll(0.95f) }) }
    @Test fun sumLowDeclined() { ready(cgm = 61); phone.form(carbs = "60"); phone.bridge.session.useCorrection(CorrectionKind.LESS, false); page("sum-low", act = { scroll(1.8f) }) }
    @Test fun sumTooLarge() { ready(); phone.form(carbs = "112"); page("sum-too-large", act = { scroll(0.8f) }) }

    // --- The wheels ------------------------------------------------------------------------------------------------------------

    private fun wheel(name: String, act: ComposeContentTestRule.() -> Unit = {}, which: @Composable () -> Unit) = shoot("bolus-wheel-$name", act, which)
    private fun ComposeContentTestRule.turn(x: Float, up: Float) {
        onRoot().performTouchInput {
            down(Offset(width * x, height * 0.55f))
            moveBy(Offset(0f, -viewConfiguration.touchSlop))
            repeat(10) { moveBy(Offset(0f, -height * up / 10), delayMillis = 40) }
            advanceEventTime(400)
            up()
        }
        waitForIdle()
    }

    @Test fun wheelDose() { ready(); phone.form(carbs = "45"); wheel("dose") { DoseWheel(phone.bridge) {} } }
    @Test fun wheelDoseTurned() { ready(); phone.form(carbs = "45"); wheel("dose-turned", { turn(0.72f, 0.2f) }) { DoseWheel(phone.bridge) {} } }
    @Test fun wheelDoseTyped() { ready(); phone.form(units = "4.1", carbs = "45"); wheel("dose-typed") { DoseWheel(phone.bridge) {} } }
    @Test fun wheelDoseLarge() { ready(max = 25_000); phone.form(units = "12.35"); wheel("dose-two-digits") { DoseWheel(phone.bridge) {} } }
    @Test fun wheelDoseZero() { ready(cgm = 0); phone.form(); wheel("dose-zero") { DoseWheel(phone.bridge) {} } }
    @Test fun wheelCarbs() { ready(); phone.form(carbs = "45"); wheel("carbs") { CarbsWheel(phone.bridge) {} } }
    @Test fun wheelCarbsNone() { ready(); phone.form(); wheel("carbs-none") { CarbsWheel(phone.bridge) {} } }
    @Test fun wheelCarbsMany() { ready(max = 25_000); phone.form(carbs = "185"); wheel("carbs-many") { CarbsWheel(phone.bridge) {} } }
    @Test fun wheelGlucose() { ready(); phone.form(); wheel("glucose") { GlucoseWheel(phone.bridge) {} } }
    @Test fun wheelGlucoseSet() { ready(); phone.form(glucose = "12.4"); wheel("glucose-set") { GlucoseWheel(phone.bridge) {} } }
    @Test fun wheelGlucoseNone() { ready(cgm = 0); phone.form(); wheel("glucose-none") { GlucoseWheel(phone.bridge) {} } }
    @Test fun wheelGlucoseMgdl() { ready(); dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL; phone.form(glucose = "185", unit = GlucoseUnit.MGDL); wheel("glucose-mgdl") { GlucoseWheel(phone.bridge) {} } }
    @Test fun wheelUnit() = shoot("bolus-wheel-unit") { AskUnit {} }
    @Test @Config(qualifiers = SMALL_WATCH) fun wheelSmallDose() { ready(max = 25_000); phone.form(units = "12.35"); wheel("small-dose") { DoseWheel(phone.bridge) {} } }
    @Test @Config(qualifiers = SMALL_WATCH) fun wheelSmallCarbs() { ready(); phone.form(carbs = "45"); wheel("small-carbs") { CarbsWheel(phone.bridge) {} } }
    @Test @Config(qualifiers = SMALL_WATCH) fun wheelSmallGlucose() { ready(); phone.form(glucose = "12.4"); wheel("small-glucose") { GlucoseWheel(phone.bridge) {} } }
    @Test @Config(qualifiers = SMALL_WATCH) fun wheelSmallUnit() = shoot("bolus-wheel-small-unit") { AskUnit {} }
    @Test fun wheelLargeText() { RuntimeEnvironment.setFontScale(1.6f); ready(); phone.form(units = "4.1", carbs = "45"); wheel("large-dose") { DoseWheel(phone.bridge) {} } }

    // --- The question ------------------------------------------------------------------------------------------------------------

    @Test fun question() { ready(); phone.question(); page("question") }
    @Test fun questionAsking() { ready(); phone.bridge.session.deliver(phone.form(carbs = "45")); page("question-asking") }
    @Test fun questionTyped() { ready(); phone.question(units = "4.1", carbs = "45", glucose = "12.4"); page("question-typed") }
    @Test fun questionLittleLeft() { ready(left = 3); phone.question(); page("question-little-left") }
    @Test fun questionLow() { ready(cgm = 61); phone.form(carbs = "60"); phone.bridge.session.useCorrection(CorrectionKind.LESS, false); phone.bridge.session.deliver(phone.plan()); phone.moment(); page("question-low") }
    private fun hears(cgm: Int, iob: Long) {
        phone.pump.snapshot = com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse(false, cgm, iob, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true)
        phone.wait(6)
    }
    @Test fun formChanged() { ready(); phone.question(); hears(300, 0); page("form-changed") }
    @Test @Config(qualifiers = SMALL_WATCH) fun formSmallChanged() { ready(); phone.question(); hears(300, 0); page("small-form-changed") }
    @Test fun formRanOut() { ready(); phone.question(); phone.wait(63); page("form-ran-out") }
    @Test @Config(qualifiers = SMALL_WATCH) fun formSmallRanOut() { ready(); phone.question(); phone.wait(63); page("small-form-ran-out") }
    @Test fun questionTypedOtherInsulin() { ready(); phone.question(units = "4.1", carbs = "45", glucose = "12.4"); hears(130, 4000); page("question-typed-other-insulin") }
    @Test @Config(qualifiers = SMALL_WATCH) fun questionSmallTypedOtherInsulin() { ready(); phone.question(units = "4.1", carbs = "45", glucose = "12.4"); hears(130, 4000); page("small-question-typed-other-insulin") }
    @Test fun outdated() { ready(); phone.request(); hears(70, 0); page("outdated") }
    @Test @Config(qualifiers = SMALL_WATCH) fun outdatedSmall() { ready(); phone.request(); hears(70, 0); page("small-outdated") }
    @Test fun questionRefused() { ready(); phone.pump.refuses = true; phone.question(); page("question-refused") }
    @Test fun questionSilent() { ready(); phone.form(carbs = "45").let { phone.pumpIsThere = false; phone.bridge.session.deliver(it) }; phone.wait(12); page("question-silent") }

    // --- On its way ----------------------------------------------------------------------------------------------------------------

    @Test fun askingPhone() { ready(); phone.question(); phone.isThere = false; phone.bridge.session.flow.confirm(); phone.wait(2); page("asking-phone") }
    @Test fun approve() { ready(); phone.request(); phone.wait(8); page("approve") }
    @Test fun byItself() { ready(); phone.autoSeconds = 30; phone.request(); phone.wait(18); page("by-itself") }
    @Test fun approveNoPhone() { ready(); phone.request(); phone.wait(8); page("approve-no-phone", PumpLink.NO_PHONE) }
    @Test fun sending() { ready(); phone.request(); phone.pumpIsThere = false; phone.approve(); phone.wait(1); page("sending") }
    @Test fun delivering() { ready(); phone.running(); phone.wait(50); page("delivering") }
    @Test fun deliveringMobi() { ready(); dataStore.pumpModel.value = KnownDeviceModel.MOBI; phone.running(); phone.wait(50); page("delivering-mobi") }
    @Test fun deliveringNoPhone() { ready(); phone.running(); page("delivering-no-phone", PumpLink.NO_PHONE) }
    @Test fun checking() { ready(); phone.running(units = "0.3", carbs = ""); phone.pumpIsThere = false; page("starting") }
    @Test fun stopping() { ready(); phone.running(); phone.pumpIsThere = false; phone.bridge.stop(); page("stopping") }
    @Test fun stoppingSilent() { ready(); phone.running(); phone.pumpIsThere = false; phone.bridge.stop(); phone.wait(10); page("stopping-silent") }
    @Test fun stopRefused() { ready(); phone.pump.stopsWhenTold = false; phone.running(); phone.bridge.stop(); phone.wait(3); page("stop-refused") }

    // --- How it ended -----------------------------------------------------------------------------------------------------------------

    @Test fun delivered() { ready(); phone.running(units = "5.65"); phone.wait(130); page("delivered") }
    @Test fun stopped() { ready(); phone.running(units = "5.65"); phone.wait(20); phone.bridge.stop(); phone.wait(3); page("stopped") }
    @Test fun rejected() { ready(); phone.request(); phone.reject(); phone.moment(); page("rejected") }
    @Test fun cancelled() { ready(); phone.request(); phone.bridge.stop(); page("cancelled") }
    @Test fun tooLate() { ready(); phone.request(); phone.wait(70); page("too-late") }
    @Test fun phoneSilent() { ready(); phone.question(); phone.isThere = false; phone.bridge.session.flow.confirm(); phone.wait(16); page("phone-silent") }
    @Test fun switchedOff() { ready(); phone.deliveryActions = false; phone.request(); phone.approve(); phone.moment(); page("switched-off") }
    @Test fun different() {
        ready()
        phone.request()
        phone.approve(instead = phone.waiting!!.let { InitiateBolusRequest(9000, it.bolusID, it.bolusTypeBitmask, it.foodVolume, it.correctionVolume, it.bolusCarbs, it.bolusBG, it.bolusIOB) })
        phone.moment()
        page("different")
    }
    @Test fun refused() { ready(); phone.pump.takesBolus = false; phone.request(); phone.approve(); phone.wait(1); page("refused") }
    @Test fun unknown() { ready(); phone.request(); phone.pumpIsThere = false; phone.approve(); phone.wait(1); phone.pumpIsThere = true; phone.wait(25 * 60); page("unknown") }

    // --- The README: the moment of the home page of the gallery (7.2 mmol/L, 1.85 u on board) ----------------------------------

    @Test fun readmeForm() { ready(cgm = 130, iob = 1850); phone.form(carbs = "45"); page("readme-form") }
    @Test fun readmeQuestion() { ready(cgm = 130, iob = 1850); phone.question(); page("readme-question") }
    @Test fun readmeDelivering() { ready(cgm = 130, iob = 1850); phone.running(); phone.wait(50); page("readme-delivering") }
    @Test fun readmeDelivered() { ready(cgm = 130, iob = 1850); phone.running(); phone.wait(130); page("readme-delivered") }

    // --- 216 dp (40 mm) ------------------------------------------------------------------------------------------------------------

    private fun mid(name: String, link: PumpLink = PumpLink.CONNECTED, act: ComposeContentTestRule.() -> Unit = {}) = page("mid-$name", link, act = act)
    @Test @Config(qualifiers = MID_WATCH) fun midForm() { ready(); phone.form(carbs = "45"); mid("form") }
    @Test @Config(qualifiers = MID_WATCH) fun midFormProblem() { ready(); phone.form(carbs = "112"); mid("form-too-large") }
    @Test @Config(qualifiers = MID_WATCH) fun midQuestion() { ready(); phone.question(); mid("question") }
    @Test @Config(qualifiers = MID_WATCH) fun midApprove() { ready(); phone.request(); phone.wait(8); mid("approve") }
    @Test @Config(qualifiers = MID_WATCH) fun midDelivering() { ready(); phone.running(); phone.wait(50); mid("delivering") }
    @Test @Config(qualifiers = MID_WATCH) fun midDelivered() { ready(); phone.running(); phone.wait(130); mid("delivered") }
    @Test @Config(qualifiers = MID_WATCH) fun midUnknown() { ready(); phone.request(); phone.pumpIsThere = false; phone.approve(); phone.wait(1); phone.pumpIsThere = true; phone.wait(60); mid("unknown") }

    // --- 192 dp, large text -------------------------------------------------------------------------------------------------------------

    @Test @Config(qualifiers = SMALL_WATCH) fun smallForm() { ready(); phone.form(carbs = "45"); small("form") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallFormProblem() { ready(); phone.form(units = "12.35", carbs = "112", glucose = "12.4"); small("form-too-large") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallFormOld() { ready(); dataStore.cgmReadingTime.value = phone.now.minusSeconds(26 * 60); phone.form(); small("form-empty") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallSum() { ready(); phone.form(carbs = "45"); small("sum", act = { scroll(1.0f) }) }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallQuestion() { ready(); phone.question(); small("question") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallQuestionTyped() { ready(max = 25_000); phone.question(units = "12.35", glucose = "12.4"); small("question-typed") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallQuestionRefused() { ready(); phone.pump.refuses = true; phone.question(); small("question-refused") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallApprove() { ready(); phone.request(); phone.wait(8); small("approve") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallByItself() { ready(); phone.autoSeconds = 30; phone.request(); phone.wait(18); small("by-itself") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallDelivering() { ready(); phone.running(); phone.wait(50); small("delivering") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallNoPhone() { ready(); phone.running(); small("delivering-no-phone", PumpLink.NO_PHONE) }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallDelivered() { ready(); phone.running(); phone.wait(130); small("delivered") }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallUnknown() { ready(); phone.request(); phone.pumpIsThere = false; phone.approve(); phone.wait(1); phone.pumpIsThere = true; phone.wait(60); small("unknown") }
    @Test fun largeForm() { ready(); phone.form(carbs = "45"); large("form") }
    @Test fun largeSum() { ready(); phone.form(carbs = "45"); large("sum", act = { scroll(1.0f) }) }
    @Test fun largeQuestion() { ready(); phone.question(units = "4.1", glucose = "12.4"); large("question") }
    @Test fun largeApprove() { ready(); phone.request(); phone.wait(8); large("approve") }
    @Test fun largeStopSilent() { ready(); phone.running(); phone.pumpIsThere = false; phone.bridge.stop(); phone.wait(10); large("stopping-silent") }
    @Test fun largeUnknown() { ready(); phone.request(); phone.pumpIsThere = false; phone.approve(); phone.wait(1); phone.pumpIsThere = true; phone.wait(60); large("unknown") }

    // --- The home page meanwhile --------------------------------------------------------------------------------------------------------

    private fun home(name: String) = shoot("bolus-home-$name") { WatchHome({}, {}, {}, { _, _ -> }, bolus = phone.bridge) }

    @Test fun homeWaiting() { ready(); phone.request(); home("waiting") }
    @Test fun homeDelivering() { ready(); phone.running(); home("delivering") }
    @Test fun homeStopped() { ready(); phone.running(); phone.wait(20); phone.bridge.stop(); phone.wait(3); home("stopped") }
    @Test fun homeUnknown() { ready(); phone.request(); phone.reject(); phone.moment(); home("not-given") }
    @Test @Config(qualifiers = SMALL_WATCH) fun homeSmall() { ready(max = 25_000); phone.running(units = "12.35"); home("small") }
    @Test @Config(qualifiers = SMALL_WATCH) fun homeSmallStopped() { ready(max = 25_000); phone.running(units = "22.35"); phone.wait(250); phone.bridge.stop(); phone.wait(3); home("small-stopped") }
}
