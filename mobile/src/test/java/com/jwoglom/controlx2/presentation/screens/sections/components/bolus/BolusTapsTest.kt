package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A finger that taps the same place again and again, on the real page of a bolus. The next button must not come up under it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusTapsTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Double>()
    private var cancelled = 0
    private val port = object : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() {}
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) { sent += order.units }
        override fun cancel(bolusId: Int) { cancelled++ }
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting() = true
    }
    private val gate = BolusGate(connected = true, deliveryActions = true)
    private val session = BolusSession(MainScope(), port) {}
    private val line = object : PhoneBolus.Line {
        override fun isConnected() = true
        override fun send(type: SendType, messages: List<Message>) {}
        override fun requestBolus(request: InitiateBolusRequest) {}
        override fun forgetRequest(bolusId: Int) {}
    }

    @After
    fun cleanUp() {
        PhoneBolus.disconnect(line)
        PhoneBolus.approval = null
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun answer(glucose: Int) {
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, glucose, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }

    private fun page(input: BolusInput, withHost: Boolean = false) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(input)
        answer(130)
        rule.setContent {
            CxPreview(dark = true) {
                Box(Modifier.fillMaxSize()) {
                    BolusScreen(session, onClose = {}, openSettings = {}, gate = gate)
                    if (withHost) BolusApprovalHost()
                }
            }
        }
        rule.waitForIdle()
    }

    private fun at(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot()
    /** How far the two lie over each other, in the direction in which that is less. */
    private fun DpRect.over(o: DpRect): Dp = minOf(minOf(bottom, o.bottom) - maxOf(top, o.top), minOf(right, o.right) - maxOf(left, o.left)).coerceAtLeast(0.dp)
    private val DpRect.mid get() = (top + bottom) / 2
    private fun tap(on: DpRect) { rule.onRoot().performTouchInput { click(Offset(((on.left + on.right) / 2).toPx(), on.mid.toPx())) }; rule.waitForIdle() }

    /** The same place is tapped again and again, a second apart: "Review", and then whatever has come there. */
    private fun samePlace(name: String, scale: Float, input: BolusInput, dose: String = "1.50") {
        RuntimeEnvironment.setFontScale(scale)
        page(input)
        val review = at("Review $dose units")
        tap(review)
        rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
        rule.waitForIdle()
        val deliver = at("Deliver $dose units")
        rule.mainClock.advanceTimeBy(1000)
        tap(review)
        val gave = sent.toList()
        assertTrue("$name: the second tap on the place of Review, $review, gave $gave", gave.isEmpty())
        assertEquals("$name: Deliver at $deliver lies on Review at $review", 0.dp, review.over(deliver))
        // The way on is still there.
        if (session.flow.stage is BolusStage.Confirming) tap(deliver) else return
        assertEquals("$name: Deliver itself", listOf(dose.toDouble()), sent)
    }

    private val short = BolusInput(units = "1.5")
    private val long = BolusInput(units = "1.5", carbs = "45", glucose = "9.1")

    @Test fun pixel() = samePlace("pixel short", 1f, short)
    @Test fun pixelLong() = samePlace("pixel long", 1f, long)
    @Test fun pixelLong13() = samePlace("pixel long", 1.3f, long)
    @Test fun pixelLong20() = samePlace("pixel long", 2f, long)
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi") fun landscape() = samePlace("landscape short", 1f, short)
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi") fun landscapeLong() = samePlace("landscape long", 1f, long)
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi") fun landscapeMeal() = samePlace("landscape meal", 1f, BolusInput(carbs = "45"), "5.06")
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi") fun landscapeTypedOverMeal() = samePlace("landscape typed over meal", 1f, BolusInput(units = "1.5", carbs = "45"))
    @Test @Config(qualifiers = "w360dp-h640dp-320dpi") fun small() = samePlace("360x640 short", 1f, short)
    @Test @Config(qualifiers = "w360dp-h640dp-320dpi") fun smallLong() = samePlace("360x640 long", 1f, long)
    @Test @Config(qualifiers = "w360dp-h640dp-320dpi") fun smallLong13() = samePlace("360x640 long", 1.3f, long)
    @Test @Config(qualifiers = "w320dp-h569dp-320dpi") fun tinyLong() = samePlace("320x569 long", 1f, long)
    @Test @Config(qualifiers = "w412dp-h440dp-420dpi") fun splitLong() = samePlace("split 412x440 long", 1f, long)
    @Test @Config(qualifiers = "w412dp-h440dp-420dpi") fun splitShort() = samePlace("split 412x440 short", 1f, short)

    /** The finger is on its way to "Deliver 1.50 units" when the watch asks for 6 units. */
    @Test
    fun aTapMeantForDeliverDoesNotApproveABolusOfTheWatch() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        PhoneBolus.connect(app, line)
        page(short, withHost = true)
        tap(at("Review 1.50 units"))
        rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1000)
        val deliver = at("Deliver 1.50 units")
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            PhoneBolus.approval = BolusApproval(InitiateBolusRequest(6000, 78, 0, 0, 0, 0, 0, 0), true, 0, 60)
            Snapshot.sendApplyNotifications()
        }
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        val approve = at("Approve 6.00 units")
        rule.onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(centerX, minOf(maxOf(deliver.mid, approve.top + 2.dp), approve.bottom - 2.dp).toPx())) }
        repeat(8) { rule.mainClock.advanceTimeByFrame() }
        fun yes() = shadowOf(app).broadcastIntents.count { it.getStringExtra("action") == "INITIATE" }
        assertEquals("approved after 4 frames", 0, yes())
        rule.mainClock.advanceTimeBy(NEW_FOR_MS)
        // A second request takes the place of the first, and is as new.
        rule.runOnUiThread {
            PhoneBolus.approval = BolusApproval(InitiateBolusRequest(7000, 79, 0, 0, 0, 0, 0, 0), true, 0, 60)
            Snapshot.sendApplyNotifications()
        }
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithText("Approve 7.00 units").performTouchInput { click() }
        repeat(8) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("the second one after 4 frames", 0, yes())
        rule.mainClock.advanceTimeBy(NEW_FOR_MS)
        rule.onNodeWithText("Approve 7.00 units").performTouchInput { click() }
        repeat(8) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("a moment later it counts", 1, yes())
    }

    /** The dose has changed, and the card goes away under the finger that was on its way to "Deliver". The form lies below it. */
    @Test
    fun aTapMeantForDeliverChangesNothingInTheForm() {
        var hit = 0
        for (after in listOf(0L, 100L, 200L, 300L, 450L)) for (y in 100..800 step 50) {
            if (after == 0L && y == 100) page(BolusInput(carbs = "45")) else rule.runOnIdle { session.open(BolusInput(carbs = "45")); answer(130) }
            rule.waitForIdle()
            tap(at("Review 5.06 units"))
            rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(1000)
            rule.mainClock.autoAdvance = false
            rule.runOnUiThread { answer(180); Snapshot.sendApplyNotifications() }
            assertEquals(BolusStage.Editing, session.flow.stage)
            rule.mainClock.advanceTimeBy(after)
            // Right, where the switch of the correction is
            for (x in listOf(206, 360)) rule.onRoot().performTouchInput { click(Offset(x.dp.toPx(), y.dp.toPx())) }
            rule.mainClock.advanceTimeBy(100)
            if (session.declined.isNotEmpty() || session.flow.change == null || session.flow.stage != BolusStage.Editing) hit++
            rule.mainClock.autoAdvance = true
            rule.mainClock.advanceTimeBy(1000)
            rule.runOnIdle { session.close() }
        }
        assertEquals("taps that changed the form or its note", 0, hit)
        rule.runOnIdle { session.open(BolusInput(carbs = "45")); answer(130) }
        rule.onNodeWithText("Correct down to target").performTouchInput { click() }
        rule.runOnIdle { assertEquals("and the form works as ever", 1, session.declined.size) }
    }

    /** The question about a bolus of the watch lay over "Deliver", and the watch took it back in the moment of the "Approve". */
    @Test
    fun aTapMeantForApproveDoesNotDeliverWhatLiesBelow() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        PhoneBolus.connect(app, line)
        page(short, withHost = true)
        tap(at("Review 1.50 units"))
        rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1000)
        val deliver = at("Deliver 1.50 units")
        rule.runOnIdle { PhoneBolus.approval = BolusApproval(InitiateBolusRequest(6000, 78, 0, 0, 0, 0, 0, 0), true, 0, 60) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(2000)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { PhoneBolus.withdrawn(78); Snapshot.sendApplyNotifications() }
        repeat(4) { rule.mainClock.advanceTimeByFrame() }
        fun tapDeliver() = rule.onRoot().performTouchInput { click(Offset(((deliver.left + deliver.right) / 2).toPx(), deliver.mid.toPx())) }
        tapDeliver()
        repeat(8) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("delivered by a tap for another bolus", emptyList<Double>(), sent)
        rule.mainClock.advanceTimeBy(NEW_FOR_MS)
        tapDeliver()
        repeat(8) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("a moment later it counts", listOf(1.5), sent)
    }

    /** With the keyboard up, "Review" of a Pixel 9 stands at about 480 to 600 dp. Every kind of question, with larger text. */
    @Test
    fun withTheKeyboardUpAndLargerText() = wherever(440..600)

    /** Wherever "Review" was in a window that has no room for the card to go up or down. */
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi")
    fun inALowWindow() = wherever(60..350, width = 16..907)

    /** Where it stands on a phone on its side: at the left, with "Deliver" at the right of the card. The card stays in the middle then. */
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi")
    fun besideTheCardInALowWindow() = wherever(60..350, width = 62..430)

    private fun wherever(where: IntRange, width: IntRange = 16..396) {
        setUpPreviewState(dataStore)
        session.open(long)
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 130, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        val plan = session.plan(GlucoseUnit.MMOL, gate)
        val order = BolusOrder.from(plan, session.answers)!!
        val scale = mutableStateOf(1f)
        val review = mutableStateOf<Rect?>(null)
        rule.setContent {
            CxPreview {
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density, scale.value)) {
                    BolusQuestionCard(order, BolusPermission.Granted(1), GlucoseUnit.MMOL,
                        calculated = 6.2, onConfirm = {}, onBack = {}, reviewButton = review.value)
                }
            }
        }
        val bad = mutableListOf<String>()
        for (f in listOf(1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)) for (top in where step 10) {
            rule.runOnIdle { scale.value = f; review.value = with(rule.density) { Rect(width.first.dp.toPx(), top.dp.toPx(), width.last.dp.toPx(), (top + 54).dp.toPx()) } }
            rule.waitForIdle()
            val b = at("Deliver 1.50 units")
            val over = b.over(DpRect(width.first.dp, top.dp, width.last.dp, (top + 54).dp))
            if (over > 0.dp) bad += "x$f review=$top deliver=${b.top}..${b.bottom} over=$over"
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    /** Two quick taps on "Deliver" on a phone lying on its side. */
    @Test @Config(qualifiers = "w923dp-h412dp-land-420dpi")
    fun aDoubleTapOnDeliverDoesNotCancelTheBolus() {
        page(short)
        tap(at("Review 1.50 units"))
        rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1000)
        val deliver = at("Deliver 1.50 units")
        rule.mainClock.autoAdvance = false
        repeat(2) {
            rule.onRoot().performTouchInput { click(Offset(((deliver.left + deliver.right) / 2).toPx(), deliver.mid.toPx())) }
            rule.mainClock.advanceTimeBy(160)
        }
        assertEquals(listOf(1.5), sent)
        assertEquals("the second tap was a cancel: ${session.flow.stage}", 0, cancelled)
        rule.mainClock.advanceTimeBy(NEW_FOR_MS)
        rule.onNodeWithText("Cancel the bolus").performTouchInput { click() }
        rule.mainClock.advanceTimeBy(160)
        assertTrue("a moment later it is one: ${session.flow.stage}", session.flow.stage !is BolusStage.Sending)
    }
}
