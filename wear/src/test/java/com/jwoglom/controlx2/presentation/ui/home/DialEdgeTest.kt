package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.presentation.WearAppTheme
import com.jwoglom.controlx2.presentation.design.WxEdgeMargin
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.edgeInset
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.controlx2.test.snapshots.edgeSpots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val W192 = "w192dp-h192dp-small-notlong-round-watch-xhdpi"
private const val W216 = "w216dp-h216dp-small-notlong-round-watch-xhdpi"
private const val W240 = "w240dp-h240dp-small-notlong-round-watch-xhdpi"

/** The two levels at the lower edge of the home page stay inside the round edge by [WxEdgeMargin], on every watch size and at large text. */
@RunWith(RobolectricTestRunner::class)
class DialEdgeTest {
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private fun clearances(): List<Pair<String, Float>> {
        rule.setContent {
            WearAppTheme {
                Box(Modifier.fillMaxSize().background(Color.Black).clip(CircleShape)) {
                    DialEdge(Gauge(0.72f, "72%", WxTone.OK), Gauge(0.47f, "142 u", WxTone.ACCENT), dimmed = false)
                }
            }
        }
        rule.waitForIdle()
        val density = ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density
        // Everything that stands closer than 100 dp: nothing may be reported.
        val near = rule.edgeSpots(100f, density).filter { it.text == "72%" || it.text == "142 u" }
        assertEquals("both figures are found", 2, near.size)
        return near.map { it.text to it.gapDp }
    }

    private fun assertClear() = clearances().forEach { (text, gap) ->
        assertTrue("$text is ${gap}dp from the edge, the least is ${WxEdgeMargin.value}", gap >= WxEdgeMargin.value)
    }

    @Test @Config(qualifiers = W240) fun at44mm() = assertClear()
    @Test @Config(qualifiers = W216) fun at40mm() = assertClear()
    @Test @Config(qualifiers = W192) fun onTheSmallestWatch() = assertClear()
    @Test @Config(qualifiers = W240) fun atLargeText() { RuntimeEnvironment.setFontScale(1.3f); assertClear() }

    @Test
    fun theInsetFollowsTheCircle() {
        // Lower on the screen the circle is narrower, so a thing must stand farther in.
        assertTrue(edgeInset(240.dp, 60.dp, 20.dp) > edgeInset(240.dp, 20.dp, 20.dp))
        // At the middle height it may come close to the edge.
        assertEquals(WxEdgeMargin.value, edgeInset(240.dp, 0.dp, 0.dp).value, 0.01f)
        // The same thing, below and above the middle.
        assertEquals(edgeInset(240.dp, 50.dp, 20.dp).value, edgeInset(240.dp, (-50).dp, 20.dp).value, 0.01f)
    }
}
