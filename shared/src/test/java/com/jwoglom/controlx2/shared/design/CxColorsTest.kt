package com.jwoglom.controlx2.shared.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class CxColorsTest {
    private val themes = listOf("dark" to CxDarkColors, "light" to CxLightColors)

    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private fun check(theme: String, name: String, text: Color, on: Color, atLeast: Float = 4.5f) {
        val ratio = contrast(text, on)
        assertTrue("$theme: $name has contrast $ratio, needs $atLeast", ratio >= atLeast)
    }

    @Test
    fun everyTextColourIsReadableOnEverySurface() {
        for ((theme, c) in themes) {
            val surfaces = listOf(c.background, c.surface, c.surfaceRaised, c.surfaceInput)
            val texts = mapOf(
                "text" to c.text, "textSecondary" to c.textSecondary, "textMuted" to c.textMuted, "accent" to c.accent,
                "urgentLow" to c.glucoseUrgentLow, "low" to c.glucoseLow, "inRange" to c.glucoseInRange,
                "high" to c.glucoseHigh, "veryHigh" to c.glucoseVeryHigh,
                "bolus" to c.bolus, "carbs" to c.carbs, "sleep" to c.sleep, "exercise" to c.exercise,
            )
            for ((name, colour) in texts) for (s in surfaces) check(theme, name, colour, s)
        }
    }

    /** What is there to be filled in or tapped must not melt into the page around it. */
    @Test
    fun fieldsAndQuietButtonsStandOutFromThePage() {
        for ((theme, c) in themes) check(theme, "surfaceInput", c.surfaceInput, c.background, atLeast = 1.12f)
    }

    @Test
    fun messageAndButtonTextIsReadable() {
        for ((theme, c) in themes) {
            check(theme, "onAccent", c.onAccent, c.accent)
            check(theme, "onAccentSoft", c.onAccentSoft, c.accentSoft)
            check(theme, "onDanger", c.onDanger, c.danger)
            check(theme, "onDangerSoft", c.onDangerSoft, c.dangerSoft)
            check(theme, "onWarningSoft", c.onWarningSoft, c.warningSoft)
            check(theme, "onOkSoft", c.onOkSoft, c.okSoft)
            check(theme, "onInfoSoft", c.onInfoSoft, c.infoSoft)
        }
    }

    @Test
    fun chartMarksStandOutFromTheBackground() {
        for ((theme, c) in themes) {
            for ((name, colour) in mapOf("basal" to c.basal, "basalTemp" to c.basalTemp, "bolusAuto" to c.bolusAuto)) {
                check(theme, name, colour, c.background, atLeast = 3f)
                check(theme, name, colour, c.surface, atLeast = 3f)
            }
        }
    }
}
