package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.StateChangesArrive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class WaitingScreenTest {
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val now = Instant.now()
    private var glucose by mutableStateOf(GlucoseNow(GlucoseReading.Value(130), null, now.minusSeconds(2 * 3600), GlucoseUnit.MMOL))

    /** Where the number stands. The row is in the middle of the screen, so an arrow moves it to the left. */
    private fun place() = rule.waitForIdle().let { rule.onNodeWithText("7.2").getBoundsInRoot().left }

    /** The watch keeps the arrow for its face. Next to the last known number it would say that glucose falls now. */
    @Test
    fun theLastKnownNumberStandsThereWithoutItsArrow() {
        rule.setContent {
            CompositionLocalProvider(LocalDataStore provides DataStore()) {
                WaitingContent(waitingText(Waiting.PUMP, PumpLink.RECONNECTING, false, now.minusSeconds(7200), null, now), glucose, now) {}
            }
        }
        for (minutes in listOf(1L, 120L)) {
            glucose = glucose.copy(trend = GlucoseTrend.FALLING_FAST, at = now.minusSeconds(minutes * 60))
            val with = place()
            glucose = glucose.copy(trend = null)
            assertEquals("$minutes min", place(), with)
        }
    }
}
