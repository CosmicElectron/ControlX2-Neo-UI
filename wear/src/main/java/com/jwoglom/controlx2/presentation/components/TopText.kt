package com.jwoglom.controlx2.presentation.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.curvedText
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.ReadingState
import com.jwoglom.controlx2.presentation.ui.home.glucoseColor
import com.jwoglom.controlx2.presentation.ui.home.rememberGlucoseNow
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.presentation.intervalOf
import java.time.Instant

/** Glucose for the arc next to the clock: short, and never without its age once it is not current. */
internal fun arcGlucose(g: GlucoseNow, link: PumpLink, now: Instant): String = when {
    !g.hasFigure -> g.note ?: ""
    g.isCurrent(link, now) -> listOfNotNull(g.text, g.trendAt(now)?.arrowText()).joinToString(" ")
    g.state(now) == ReadingState.TIME_UNCLEAR || g.at == null -> "${g.text}, time unclear"
    else -> "${g.text}, ${ReadingAge.words(g.at, now)}"
}

private fun GlucoseTrend.arrowText(): String = when (this) {
    GlucoseTrend.RISING_FAST -> "↑↑"
    GlucoseTrend.RISING -> "↑"
    GlucoseTrend.RISING_SLOWLY -> "↗"
    GlucoseTrend.STEADY -> "→"
    GlucoseTrend.FALLING_SLOWLY -> "↘"
    GlucoseTrend.FALLING -> "↓"
    GlucoseTrend.FALLING_FAST -> "↓↓"
}

/** The clock with the glucose beside it, along the top edge. For the screens whose frame is the Scaffold in WearApp. */
@Composable
fun TopText(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        intervalOf(10)
        val now = Instant.now()
        val link = rememberPumpLink()
        val glucose = rememberGlucoseNow()
        val text = arcGlucose(glucose, link, now)
        val color: Color = glucoseColor(glucose, link, now)
        val style = WxType.Note.copy(fontSize = 13.sp, color = Wx.colors.textSecondary)
        TimeText(
            modifier = modifier,
            timeTextStyle = style,
            endCurvedContent = if (text.isEmpty()) null else ({ curvedText(text, style = CurvedTextStyle(style.copy(color = color))) }),
            endLinearContent = if (text.isEmpty()) null else ({ Text(text, style = style, color = color) }),
        )
    }
}
