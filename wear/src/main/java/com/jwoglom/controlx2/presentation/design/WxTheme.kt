package com.jwoglom.controlx2.presentation.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxFonts

/**
 * The watch's look. The colours are the phone's dark ones on pure black: the screen is an OLED, so black costs no
 * power and the round edge disappears. There is no light theme on a watch.
 *
 * See docs/redesign/DESIGN-WATCH.md for how the parts in this package are used.
 */
object Wx {
    val colors: CxColors = CxDarkColors.copy(background = Color.Black)

    /** Space kept free at the sides of anything that is not a list row. The edge is round, so text needs room. */
    val Side = 20.dp

    /** The least height of anything that can be tapped. */
    val Touch = 48.dp
}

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

/** Words. Nothing on the watch is smaller than 12 sp. */
object WxType {
    /** The question, or the name of a page. */
    val Title = style(17, 21, FontWeight.SemiBold, (-0.01).em)

    /** The name of a row, the word on a button. */
    val Label = style(15, 19, FontWeight.SemiBold)
    val Body = style(14, 18, FontWeight.Normal)

    /** What explains something else. */
    val Note = style(12, 15, FontWeight.Medium)
}

/** Figures. Digits have equal widths, so a changing number does not jump about. */
object WxNumbers {
    /** Glucose. Drawn at a size that follows the screen, see WatchDial. */
    val Hero = figure(60, 60, (-0.045).em)

    /** A figure being chosen, on a number wheel. */
    val Wheel = figure(40, 44, (-0.03).em)
    val Large = figure(22, 26, (-0.02).em)
    val Row = figure(15, 19, (-0.01).em, CxFonts.Text)

    private fun figure(size: Int, line: Int, tracking: TextUnit, family: FontFamily = CxFonts.Display) =
        style(size, line, FontWeight.SemiBold, tracking, family, CxFonts.NUMBERS)
}

/** What a part is about. Never the only sign: there is a word or an icon as well. */
enum class WxTone {
    NEUTRAL, ACCENT, OK, WARNING, DANGER, SLEEP, EXERCISE, CARBS;

    /** For icons, arcs and short words. */
    val strong: Color
        get() = when (this) {
            NEUTRAL -> Wx.colors.textSecondary
            ACCENT -> Wx.colors.accent
            OK -> Wx.colors.glucoseInRange
            WARNING -> Wx.colors.glucoseHigh
            DANGER -> Wx.colors.danger
            SLEEP -> Wx.colors.sleep
            EXERCISE -> Wx.colors.exercise
            CARBS -> Wx.colors.carbs
        }

    /** A quiet background, with [onSoft] on it. */
    val soft: Color
        get() = when (this) {
            NEUTRAL, SLEEP, EXERCISE, CARBS -> Wx.colors.surface
            ACCENT -> Wx.colors.accentSoft
            OK -> Wx.colors.okSoft
            WARNING -> Wx.colors.warningSoft
            DANGER -> Wx.colors.dangerSoft
        }

    val onSoft: Color
        get() = when (this) {
            NEUTRAL, SLEEP, EXERCISE, CARBS -> Wx.colors.text
            ACCENT -> Wx.colors.onAccentSoft
            OK -> Wx.colors.onOkSoft
            WARNING -> Wx.colors.onWarningSoft
            DANGER -> Wx.colors.onDangerSoft
        }
}
