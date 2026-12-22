package com.jwoglom.controlx2.presentation

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Typography
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.shared.design.CxFonts

internal data class ThemeValues(val description: String, val colors: Colors)

/** The app's colours, for the Material parts of screens that are not built from presentation/design yet. */
internal val defaultTheme = ThemeValues(
    "Obsidian",
    with(Wx.colors) {
        Colors(
            primary = accent,
            primaryVariant = basal,
            secondary = accentSoft,
            secondaryVariant = accentSoft,
            background = Color.Black,
            surface = surfaceInput,
            error = danger,
            onPrimary = onAccent,
            onSecondary = onAccentSoft,
            onBackground = text,
            onSurface = text,
            onSurfaceVariant = textSecondary,
            onError = onDanger,
        )
    },
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: TextUnit = 0.sp) = TextStyle(
    fontFamily = CxFonts.Text,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    letterSpacing = tracking,
    fontFeatureSettings = CxFonts.NUMBERS,
)

val WearTypography = Typography(
    defaultFontFamily = CxFonts.Text,
    title1 = style(22, 26, FontWeight.SemiBold),
    title2 = style(19, 23, FontWeight.SemiBold),
    title3 = style(17, 21, FontWeight.SemiBold),
    body1 = style(16, 20, FontWeight.Normal),
    body2 = style(14, 18, FontWeight.Normal),
    button = style(15, 19, FontWeight.SemiBold),
    caption1 = style(14, 18, FontWeight.Medium),
    caption2 = style(12, 16, FontWeight.Medium),
    caption3 = style(12, 15, FontWeight.Medium),
)

@Composable
fun WearAppTheme(
    colors: Colors = defaultTheme.colors,
    content: @Composable () -> Unit
) {
    MaterialTheme(colors = colors, typography = WearTypography, content = content)
}
