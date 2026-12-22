package com.jwoglom.controlx2.presentation.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.shared.design.CxFonts

private fun style(
    size: Int,
    line: Int,
    weight: FontWeight,
    tracking: TextUnit = 0.sp,
    family: FontFamily = CxFonts.Text,
    features: String = CxFonts.WORDS,
) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking,
    fontFeatureSettings = features,
)

/** Nothing on screen is smaller than 12 sp. */
val CxTypography = Typography(
    displayLarge = style(56, 60, FontWeight.SemiBold, (-0.03).em, CxFonts.Display),
    displayMedium = style(44, 48, FontWeight.SemiBold, (-0.03).em, CxFonts.Display),
    displaySmall = style(34, 40, FontWeight.SemiBold, (-0.02).em, CxFonts.Display),
    headlineLarge = style(30, 36, FontWeight.SemiBold, (-0.02).em, CxFonts.Display),
    headlineMedium = style(26, 32, FontWeight.SemiBold, (-0.02).em, CxFonts.Display),
    headlineSmall = style(22, 28, FontWeight.SemiBold, (-0.015).em, CxFonts.Display),
    titleLarge = style(20, 26, FontWeight.SemiBold, (-0.01).em),
    titleMedium = style(16, 22, FontWeight.SemiBold, (-0.005).em),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(15, 22, FontWeight.Normal),
    bodySmall = style(13, 18, FontWeight.Normal),
    labelLarge = style(15, 20, FontWeight.SemiBold),
    labelMedium = style(13, 18, FontWeight.Medium),
    labelSmall = style(12, 16, FontWeight.Medium),
)

/** Styles for the figures people act on. Digits have equal widths, so a changing number does not jump about. */
object CxNumbers {
    /** The current glucose. */
    val Hero = figure(84, 84, (-0.045).em)

    /** The dose about to be given. */
    val Dose = figure(60, 64, (-0.035).em)
    val Large = figure(34, 40, (-0.025).em)
    val Medium = figure(24, 30, (-0.02).em)
    val Small = figure(18, 24, (-0.01).em, CxFonts.Text)

    private fun figure(size: Int, line: Int, tracking: TextUnit, family: FontFamily = CxFonts.Display) =
        style(size, line, FontWeight.SemiBold, tracking, family, CxFonts.NUMBERS)
}
