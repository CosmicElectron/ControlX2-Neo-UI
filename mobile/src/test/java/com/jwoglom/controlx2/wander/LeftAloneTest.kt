package com.jwoglom.controlx2.wander

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A page that nobody touches asks the pump about once a minute, and changes nothing. Each question costs battery on both
 * sides. The two pumps are one that answers and one that has stopped answering.
 *
 * In the environment: WANDER_MINUTES leaves the pages alone for longer, and WANDER_ONE_BY_ONE leaves out the answer to each
 * single question in turn as well (eight minutes for ten of the test's clock).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.for.leaving.alone"], shadows = [NoMagnifier::class])
class LeftAloneTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    @Test
    fun noPageAsksForEver() {
        val minutes = System.getenv("WANDER_MINUTES")?.toInt() ?: 3
        val report = WanderReport("left-alone")
        /** One pump after the other, so that each page is opened once. */
        fun leave(place: List<String>, manners: List<PumpManner>, never: Set<Class<*>> = emptySet()): Set<Class<*>> {
            val w = Wanderer(rule, Setting("left-alone"), 1, report)
            try {
                w.service.never = never
                w.open()
                w.goTo(place)
                for (manner in manners) {
                    w.service.manner = manner
                    val name = "$place $manner ${never.map { it.simpleName }}"
                    val counts = w.leaveAlone(minutes).toSortedMap()
                    report.alone[name] = counts
                    // Where something waits for the answer, a silent pump is asked again and again: a dose, and each of five segments.
                    val eager = manner == PumpManner.SILENT && (place == listOf("Bolus") || "Profiles" in place)
                    val limit = minutes * if (eager) 30 else 4
                    counts.filterValues { it > limit }.forEach { (question, times) -> w.found("asks for ever", "$name: $question $times times in $minutes minutes") }
                }
            } catch (e: Throwable) {
                report.crash(e, "$place", Setting("left-alone"), 1, w.trail)
            } finally {
                w.close()
                report.write()
            }
            return w.askedFor.toSet()
        }
        for (place in PLACES) {
            if (report.crashed) break
            val asked = leave(place, listOf(PumpManner.PROMPT, PumpManner.SILENT))
            if (System.getenv("WANDER_ONE_BY_ONE") != null) asked.forEach { leave(place, listOf(PumpManner.PROMPT), setOf(it)) }
        }
        assertEquals("", if (report.isEmpty) "" else report.toString())
    }
}
