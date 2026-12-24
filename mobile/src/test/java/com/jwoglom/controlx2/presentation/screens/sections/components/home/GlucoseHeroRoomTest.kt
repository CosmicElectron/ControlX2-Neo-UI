package com.jwoglom.controlx2.presentation.screens.sections.components.home

import android.graphics.Color
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.snapshots.windowPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** On a small phone on its side the number has 180 dp or less. "28" for "288" would be another glucose. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-xhdpi")
class GlucoseHeroRoomTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var view: View
    private var room by mutableStateOf(400)

    /** How wide each of the digits and the arrow is, in pixels. */
    private fun widths(): List<Int> {
        rule.waitForIdle()
        val picture = view.windowPicture()
        val lit = (0 until picture.width).map { x -> (20 until 140).any { y -> Color.red(picture.getPixel(x, y)) > 150 } } + false
        val found = mutableListOf<Int>()
        var from = -1
        lit.forEachIndexed { x, on -> if (on && from < 0) from = x else if (!on && from >= 0) { found += x - from; from = -1 } }
        return found
    }

    @Test
    fun theWholeNumberAndItsArrowAreThereInEveryRoom() {
        rule.setContent {
            view = LocalView.current
            CxPreview(dark = true) {
                Box(Modifier.width(room.dp)) { GlucoseHero(GlucoseNow(GlucoseReading.Value(288), GlucoseTrend.RISING, Instant.now(), GlucoseUnit.MGDL, null), 1.85, connected = true) }
            }
        }
        val whole = widths()
        assertEquals("three digits and an arrow", 4, whole.size)
        for (width in listOf(220, 182, 150)) {
            room = width
            val now = widths()
            assertEquals("$width dp: $now, whole $whole", 4, now.size)
            assertEquals("$width dp: the last digit, $now, whole $whole", whole[2] / whole[0].toFloat(), now[2] / now[0].toFloat(), 0.06f)
            assertTrue("$width dp: the arrow, $now, whole $whole", now[3] >= whole[3] * 0.6)
        }
    }
}
