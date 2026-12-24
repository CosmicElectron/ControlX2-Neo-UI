package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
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
import com.jwoglom.controlx2.test.snapshots.Edges
import com.jwoglom.controlx2.test.snapshots.PhoneEdges
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bolus page on a phone on its side, where the keyboard takes more than half of the height. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w923dp-h923dp-xhdpi")
class BolusOnItsSideTest {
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

    private val session = BolusSession(MainScope(), Port) {}
    private var width by mutableStateOf(915)
    private var height by mutableStateOf(412)
    private var scale by mutableStateOf(1f)
    private var edges by mutableStateOf(Edges())

    /** The page in a window whose size can change while it is open, as when the phone is turned. */
    private fun page(input: BolusInput) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(input)
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 182, 850, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        rule.setContent {
            val turned = Configuration(LocalConfiguration.current).apply { screenWidthDp = width; screenHeightDp = height }
            CompositionLocalProvider(LocalConfiguration provides turned, LocalDensity provides Density(LocalDensity.current.density, scale)) {
                CxPreview {
                    Box(Modifier.requiredSize(width.dp, height.dp)) {
                        PhoneEdges(edges) { BolusScreen(session, onClose = {}, openSettings = {}, gate = BolusGate(connected = true, deliveryActions = true)) }
                    }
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
            field(name).assertIsFocused()
            assertEquals("$w x $h", expected.dropLast(1), get(session.input))
        }
        field(name).performTextInput(more)
        assertEquals(expected, get(session.input))
    }

    /** The finger stays in the field and the keyboard stays up. */
    @Test fun aTurnedPhoneKeepsTheCarbsAndTheFinger() = turn("Carbs", "5", { it.carbs }, "45")
    @Test fun aTurnedPhoneKeepsTheDoseAndTheFinger() = turn("Dose", "5", { it.units }, "3.5")
}
