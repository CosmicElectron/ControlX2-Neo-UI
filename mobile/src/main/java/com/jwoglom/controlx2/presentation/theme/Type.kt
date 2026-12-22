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
) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking,
    fontFeatureSettings = CxFonts.NUMBERS,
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
    val Hero = style(84, 84, FontWeight.SemiBold, (-0.045).em, CxFonts.Display)

    /** The dose about to be given. */
    val Dose = style(60, 64, FontWeight.SemiBold, (-0.035).em, CxFonts.Display)
    val Large = style(34, 40, FontWeight.SemiBold, (-0.025).em, CxFonts.Display)
    val Medium = style(24, 30, FontWeight.SemiBold, (-0.02).em, CxFonts.Display)
    val Small = style(18, 24, FontWeight.SemiBold, (-0.01).em)
}
