package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.snapshots.Edges
import com.jwoglom.controlx2.test.snapshots.PhoneEdges
import com.jwoglom.controlx2.test.snapshots.TurnableWindow
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bolus page on a phone on its side, where the keyboard takes more than half of the height. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w923dp-h923dp-xhdpi")
class BolusOnItsSideTest {
    @get:Rule
    val rule = createComposeRule()

    /** What has gone to the pump, apart from questions. */
    private val told = mutableListOf<String>()

    private inner class Port : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() { told += "permission" }
        override fun releasePermission(bolusId: Int) { told += "release" }
        override fun request(order: BolusOrder, bolusId: Int) { told += "bolus" }
        override fun cancel(bolusId: Int) { told += "cancel" }
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting() = true
    }

    private val session = BolusSession(MainScope(), Port()) {}
    private var width by mutableStateOf(915)
    private var height by mutableStateOf(412)
    private var scale by mutableStateOf(1f)
    private var edges by mutableStateOf(Edges())
    private lateinit var view: View
    private var isConnected by mutableStateOf(true)

    /** The page in a window whose size can change while it is open, as when the phone is turned. */
    private fun page(input: BolusInput) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(input)
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 182, 850, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        rule.setContent {
            view = LocalView.current
            CxPreview {
                TurnableWindow(width, height, scale) {
                    PhoneEdges(edges) { BolusScreen(session, onClose = {}, openSettings = {}, gate = BolusGate(connected = isConnected, deliveryActions = true), ownerCheck = null) }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun field(name: String) = rule.onNodeWithContentDescription(name, substring = true)
    private fun review() = rule.onNode(hasText("Review", substring = true) and hasClickAction())

    /** Dose, the field with the finger in it, and "Review", all of each, over the keyboard. */
    @Test
    fun whileANumberIsTypedNothingThatMattersIsOutOfSight() {
        page(BolusInput(units = "", carbs = "45", glucose = "12.4"))
        val hidden = mutableListOf<String>()
        for ((w, h, keyboards) in listOf(Triple(915, 412, 190..240), Triple(640, 320, 150..180))) for (text in listOf(1f, 1.3f, 2f)) for (keyboard in keyboards step 10) for (name in listOf("Carbs", "Glucose", "Dose")) {
            rule.runOnIdle { width = w; height = h; scale = text; edges = Edges(keyboard = keyboard.dp) }
            rule.waitForIdle()
            field(name).performClick()
            rule.mainClock.advanceTimeBy(1000)
            rule.waitForIdle()
            val from = 24.dp
            val to = h.dp - keyboard.dp
            fun look(what: String, node: SemanticsNodeInteraction) {
                val at = node.getUnclippedBoundsInRoot()
                if (at.top < from - 1.dp || at.bottom > to + 1.dp) hidden += "$w x $h, text x$text, keyboard $keyboard, typing $name: $what at ${at.top}..${at.bottom}, seen is $from..$to"
            }
            look("Dose", field("Dose"))
            look(name, field(name))
            look("Review", review())
        }
        assertTrue(hidden.joinToString("\n"), hidden.isEmpty())
    }

    private fun turn(name: String, more: String, get: (BolusInput) -> String, expected: String) {
        width = 412; height = 923
        page(BolusInput(carbs = "4", units = if (name == "Dose") "3" else ""))
        rule.runOnIdle { session.type { if (name == "Dose") it.copy(units = "") else it.copy(carbs = "") } }
        field(name).performClick()
        field(name).performTextInput(expected.dropLast(1))
        for ((w, h) in listOf(923 to 412, 412 to 923, 923 to 412)) {
            rule.runOnIdle { width = w; height = h }
            rule.waitForIdle()
            try { field(name).assertIsFocused() } catch (e: AssertionError) { throw AssertionError("$w x $h", e) }
            assertEquals("$w x $h", expected.dropLast(1), get(session.input))
        }
        field(name).performTextInput(more)
        assertEquals(expected, get(session.input))
    }

    /** The finger stays in the field and the keyboard stays up. */
    @Test fun aTurnedPhoneKeepsTheCarbsAndTheFinger() = turn("Carbs", "5", { it.carbs }, "45")
    @Test fun aTurnedPhoneKeepsTheDoseAndTheFinger() = turn("Dose", "5", { it.units }, "3.5")

    private fun ask() {
        session.deliver(session.plan(GlucoseUnit.MMOL, BolusGate(connected = true, deliveryActions = true)))
        session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
    }
    private fun send() { ask(); session.flow.confirm() }
    private fun run() {
        send()
        session.onPumpMessage(InitiateBolusResponse(0, 77, 0))
        session.onPumpMessage(CurrentBolusStatusResponse(1, 77, 1000, 5650, 0, 0))
    }
    private fun over(units: Long) = session.onPumpMessage(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0)).also { session.onPumpMessage(LastBolusStatusResponse(1, 77, 1000, units, BolusStatus.STOPPED_USER_TERMINATED.id(), 0, 0, 0, byteArrayOf(0, 0))) }

    /** From the question to the end: the phone is turned twice in every state, and nothing is lost, said twice or sent again. */
    @Test
    fun aTurnedPhoneChangesNothingAboutABolus() {
        width = 412; height = 923
        page(BolusInput(carbs = "45"))
        fun turnAt(what: String, step: () -> Unit) {
            rule.runOnIdle { step() }
            rule.mainClock.advanceTimeBy(1000)
            rule.waitForIdle()
            val stage = session.flow.stage
            val sent = told.toList()
            for ((w, h) in listOf(923 to 412, 412 to 923)) {
                rule.runOnIdle { width = w; height = h }
                rule.mainClock.advanceTimeBy(1000)
                rule.waitForIdle()
                rule.onNode(hasText(what, substring = true) and hasClickAction()).assertIsDisplayed()
                assertEquals("$what, $w x $h", stage::class, session.flow.stage::class)
                assertEquals("$what, $w x $h", sent, told)
            }
        }
        turnAt("Deliver 5.65 units") { ask() }
        turnAt("Cancel the bolus") { session.flow.confirm() }
        turnAt("Stop the bolus") {
            session.onPumpMessage(InitiateBolusResponse(0, 77, 0))
            session.onPumpMessage(CurrentBolusStatusResponse(1, 77, 1000, 5650, 0, 0))
        }
        turnAt("Close, keep trying") { session.flow.stop() }
        turnAt("Done") { over(1350) }
        assertEquals(listOf("permission", "bolus", "cancel"), told.distinct())
        assertEquals("one bolus", 1, told.count { it == "bolus" })
    }

    /** It is the same drop in another place. Made anew, it would grow up from a small one once more. */
    @Test
    fun theDropGoesOnWhenThePhoneIsTurned() {
        width = 412; height = 923
        page(BolusInput(carbs = "45"))
        rule.runOnIdle { run() }
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()
        fun heightOfDrop(): Int {
            val picture = Bitmap.createBitmap(view.rootView.width, view.rootView.height, Bitmap.Config.ARGB_8888)
            PixelCopy.request((view.context as Activity).window, picture, {}, Handler(Looper.getMainLooper()))
            shadowOf(Looper.getMainLooper()).idle()
            // Its outline in the middle of its column. The words and the buttons stand at the right.
            val x = with(rule.density) { (16 + (923 - 32 - 16) * 0.42f / 2).dp.roundToPx() } + (picture.width - with(rule.density) { width.dp.roundToPx() }) / 2
            val lit = (0 until picture.height).filter { y -> picture.getPixel(x, y).let { Color.blue(it) > 140 && Color.blue(it) > Color.red(it) + 30 } }
            return if (lit.isEmpty()) 0 else lit.last() - lit.first()
        }
        rule.mainClock.autoAdvance = false
        width = 923; height = 412
        val heights = List(12) { rule.mainClock.advanceTimeByFrame(); heightOfDrop() }
        rule.mainClock.advanceTimeBy(1500)
        val later = heightOfDrop()
        assertTrue("$heights, then $later", later > 100 && heights.min() > later * 0.9)
    }

    /** "The pump did not stop it" and the like are why the page is looked at. */
    @Test
    fun whatToDoAboutARunningBolusIsWhollyInSight() {
        page(BolusInput(carbs = "45"))
        rule.runOnIdle { run(); isConnected = false }
        val hidden = mutableListOf<String>()
        for ((w, h) in listOf(915 to 412, 640 to 320)) for (text in listOf(1f, 1.3f)) {
            rule.runOnIdle { width = w; height = h; scale = text; edges = Edges(camera = 46.dp) }
            rule.mainClock.advanceTimeBy(1000)
            rule.waitForIdle()
            val advice = rule.onNodeWithText("use the pump's own screen", substring = true, useUnmergedTree = true)
            val whole = advice.getUnclippedBoundsInRoot()
            val seen = advice.getBoundsInRoot()
            if (seen.bottom - seen.top < whole.bottom - whole.top - 1.dp) hidden += "$w x $h, text x$text: $seen of $whole"
            rule.onNodeWithText("Stop the bolus").assertIsDisplayed()
        }
        assertTrue(hidden.joinToString("\n"), hidden.isEmpty())
    }
}
