package com.jwoglom.controlx2.shared.design

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.jwoglom.controlx2.shared.R

/**
 * Inter (SIL Open Font License, see docs/licenses/Inter-OFL.txt). One variable file serves every weight and
 * both optical sizes: "text" for reading sizes and "display" for the large numbers.
 */
object CxFonts {
    @OptIn(ExperimentalTextApi::class)
    private fun inter(weight: Int, opticalSize: Float) = Font(
        resId = R.font.inter,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight),
            FontVariation.Setting("opsz", opticalSize),
        ),
    )

    val Text = FontFamily(inter(400, 14f), inter(500, 14f), inter(600, 14f), inter(700, 14f))
    val Display = FontFamily(inter(400, 32f), inter(500, 32f), inter(600, 32f), inter(700, 32f))

    /** Digits with open shapes, so 3, 6, 8 and 9 stay apart at a glance. */
    const val WORDS = "ss01"

    /**
     * The same with equal widths, so that columns line up and a changing number does not jump about. Only for figures: it
     * widens hyphens and brackets as well, and "Control-IQ" falls apart.
     */
    const val NUMBERS = "tnum, ss01"
}

/** For a value that may be a figure or a word. */
fun TextStyle.forValue(text: String): TextStyle = if (text.any(Char::isDigit)) copy(fontFeatureSettings = CxFonts.NUMBERS) else this
