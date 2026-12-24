package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.WearAppTheme
import com.jwoglom.controlx2.presentation.design.WxEdgeMargin
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.controlx2.test.snapshots.LARGE_WATCH
import com.jwoglom.controlx2.test.snapshots.MID_WATCH
import com.jwoglom.controlx2.test.snapshots.SMALL_WATCH
import com.jwoglom.controlx2.test.snapshots.alerts
import com.jwoglom.controlx2.test.snapshots.ordinary
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import kotlin.math.hypot

/** The first view of the home page: with every number nothing written comes near the round edge, and no line runs into another one or into the button. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = LARGE_WATCH)
class HomeRoomTest {
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val dataStore = DataStore()
    private val now: Instant = Instant.now()

    private val states = listOf<Pair<String, () -> Unit>>(
        "ordinary" to {},
        "the widest numbers" to { dataStore.cgmReading.value = 404; dataStore.cgmDeltaArrow.value = "\u25b2\u25b2"; dataStore.iobUnits.value = 20.0; dataStore.batteryPercent.value = 100; dataStore.cartridgeRemainingUnits.value = 300; dataStore.cartridgeRemainingEstimate.value = true },
        "LOW" to { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.LOW; dataStore.cgmDeltaArrow.value = "\u25bc\u25bc"; dataStore.alerts(2) },
        "no reading" to { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.UNAVAILABLE; dataStore.cgmStatusText.value = "Calibration Needed" },
        "old" to { dataStore.phoneAnswers.value = false; dataStore.cgmReadingTime.value = now.minusSeconds(65 * 60); dataStore.iobUnits.value = 20.0; dataStore.iobHeardAt.value = now.minusSeconds(65 * 60) },
        "mg/dL" to { dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL; dataStore.cgmReading.value = 288; dataStore.cgmDeltaArrow.value = "\u25b2\u25b2"; dataStore.alerts(2, AlarmResponseType.OCCLUSION_ALARM) },
        "the unit is not known" to { dataStore.glucoseUnitPreference.value = null },
    )

    /** The line of the large number has much air above and below it. Its digits have three fifths of the height, in the middle. */
    private fun Rect.letters(density: Float) = if (height > 45 * density) Rect(left, top + height / 5, right, bottom - height / 5) else this

    private fun texts(density: Float): List<Pair<String, Rect>> {
        val root = rule.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val found = mutableListOf<Pair<String, Rect>>()
        fun walk(n: SemanticsNode) {
            val words = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            if (!words.isNullOrBlank() && n.boundsInRoot.bottom <= root.boundsInRoot.bottom && n.boundsInRoot.height > 0) found += words to n.boundsInRoot.letters(density)
            n.children.forEach(::walk)
        }
        walk(root)
        return found
    }

    private fun check(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        dataStore.ordinary(now)
        rule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true, LocalDataStore provides dataStore) {
                WearAppTheme { Box(Modifier.fillMaxSize()) { WatchHome(onOpen = {}, onBolus = {}, onTurnLinkOn = {}, sendPumpCommands = { _, _ -> }) } }
            }
        }
        val density = ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density
        val wrong = mutableListOf<String>()
        for ((name, change) in states) {
            rule.runOnIdle { dataStore.ordinary(now); change() }
            rule.waitForIdle()
            val all = texts(density)
            val middle = rule.onRoot().fetchSemanticsNode().boundsInRoot.center
            for ((text, box) in all.filter { it.first != "Bolus" && !it.first.contains(':') }) {
                val far = maxOf(hypot(box.left - middle.x, box.top - middle.y), hypot(box.right - middle.x, box.top - middle.y), hypot(box.left - middle.x, box.bottom - middle.y), hypot(box.right - middle.x, box.bottom - middle.y))
                val gap = (middle.x - far) / density
                if (gap < WxEdgeMargin.value - 0.5f) wrong += "$name: \"$text\" is $gap dp from the edge"
            }
            // The words in a line of text have air above and below them, so lines may lie a little over each other.
            fun lower(box: Rect) = box.bottom - 3 * density
            fun upper(box: Rect) = box.top + 3 * density
            for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) {
                if (minOf(a.second.right, b.second.right) > maxOf(a.second.left, b.second.left) && minOf(lower(a.second), lower(b.second)) > maxOf(upper(a.second), upper(b.second))) wrong += "$name: \"${a.first}\" and \"${b.first}\" lie over each other"
            }
            val button = rule.onRoot().fetchSemanticsNode().boundsInRoot.bottom - (if (rule.onRoot().fetchSemanticsNode().boundsInRoot.width / density >= 225) 54 else 49) * density
            val levels = all.filter { it.first.endsWith("%") || it.first.matches(Regex("[0-9]+[+]? u")) }
            assertEquals("$name: both levels are there", 2, levels.size)
            levels.forEach { if (it.second.bottom > button - 1.5f * density) wrong += "$name: \"${it.first}\" is ${(button - it.second.bottom) / density} dp above the button" }
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun at44mm() = check(1f)
    @Test fun at44mmLargeText() = check(1.3f)
    @Test @Config(qualifiers = MID_WATCH) fun at40mm() = check(1f)
    @Test @Config(qualifiers = MID_WATCH) fun at40mmLargeText() = check(1.3f)
    @Test @Config(qualifiers = SMALL_WATCH) fun onTheSmallestWatch() = check(1f)
    @Test @Config(qualifiers = SMALL_WATCH) fun onTheSmallestWatchLargeText() = check(1.3f)
}
