package com.jwoglom.controlx2.wander

import android.widget.Magnifier
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * The whole app, used at random. See [Wanderer] for what it does and [Screen] for the rules it looks after.
 *
 * In the environment: WANDER_STEPS makes it walk further in each setting, WANDER_SEED somewhere else, WANDER_ONLY=dark,mobi in
 * these settings only, WANDER_FROM=Pump/Profiles always from that page. What it did and saw is in build/wander: a report for
 * each setting with the way that led to each finding, a picture of it, and the whole way of every walk.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.for.wandering"], shadows = [NoMagnifier::class])
class AppWanderTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val steps = System.getenv("WANDER_STEPS")?.toInt() ?: 40
    private val seed = System.getenv("WANDER_SEED")?.toLong() ?: 20261223L

    /** WANDER_FROM=Pump/Profiles starts every walk on that page. */
    private val places = System.getenv("WANDER_FROM")?.let { listOf(it.split("/")) } ?: PLACES

    private fun walk(setting: Setting): WanderReport {
        val report = WanderReport(setting.name)
        // Several short walks and not one long one: each can be repeated alone, and starts with another pump.
        for (i in 0 until (steps + 119) / 120) {
            if (report.crashed) break
            val w = Wanderer(rule, setting, seed + i, report)
            try {
                w.open()
                w.goTo(places[i % places.size])
                w.wander(minOf(120, steps - i * 120))
            } catch (e: Throwable) {
                report.crash(e, "on the way to ${places[i % places.size]}", setting, seed + i, w.trail)
            } finally {
                w.close()
                report.write()
            }
        }
        println(report)
        return report
    }

    /**
     * One test and not one for each setting: Compose keeps a listener for the whole process, and a second test with a rule
     * in the same sandbox would wait for ever.
     */
    @Test
    fun wandersWithoutBreakingARule() {
        val only = System.getenv("WANDER_ONLY")?.split(",")
        val reports = mutableListOf<WanderReport>()
        for (setting in SETTINGS) if ((only == null || setting.name in only) && reports.none { it.crashed }) reports += walk(setting)
        val bad = reports.filterNot { it.isEmpty }
        assertTrue(bad.joinToString("\n\n"), bad.isEmpty())
    }
}

/** The glass over the text that a finger is on. It looks at the pixels of a real screen, and falls over without one. */
@Implements(Magnifier::class)
internal class NoMagnifier {
    @Implementation fun show(x: Float, y: Float) {}
    @Implementation fun show(x: Float, y: Float, atX: Float, atY: Float) {}
    @Implementation fun update() {}
    @Implementation fun dismiss() {}
}

private val SETTINGS = listOf(
    Setting("dark"),
    Setting("light-small", "w320dp-h569dp", "320dpi", dark = false),
    Setting("large-font", fontScale = 2f),
    Setting("small-large-font", "w320dp-h569dp", "320dpi", fontScale = 2f, dark = false),
    Setting("on-its-side", "w923dp-h412dp-land"),
    Setting("mobi", mobi = true),
)

/** Every page, by what is pressed to get there. */
internal val PLACES = listOf(
    listOf("Pump", "Profiles", "Weekday"), listOf("Pump", "CGM sensor"), listOf(), listOf("Pump", "Cartridge"), listOf("Settings", "Nightscout"),
    listOf("Pump", "Control-IQ"), listOf("Alerts"), listOf("Pump", "Safety limits"), listOf("Settings", "xDrip+"), listOf("Settings", "Night alerts"), listOf("Pump", "Profiles"),
    listOf("Bolus"), listOf("Pump", "Sounds"), listOf("Settings", "Debug tools"), listOf("Pump", "Quick bolus"), listOf("Settings"), listOf("Pump"),
)
