package com.jwoglom.controlx2.presentation.ui.setup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxEdgeWait
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isSmallScreen

/** A way on along the lower edge of a [SetupNote]. */
internal class NoteEdge(val text: String, val onClick: () -> Unit, val style: WxButtonStyle = WxButtonStyle.QUIET)

/**
 * One thing said on the whole screen: what it is, a line about it, and at most one way on along the lower edge. The
 * pairing pages that are not lists all use it, so they sit alike. The icon gives way first when room is short, as on
 * the design's own question page.
 *
 * @param waiting an arc runs along the edge while something is being waited for
 */
@Composable
internal fun SetupNote(
    icon: ImageVector,
    tone: WxTone,
    title: String,
    line: String,
    modifier: Modifier = Modifier,
    edge: NoteEdge? = null,
    waiting: Boolean = false,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val c = Wx.colors
    Box(modifier.fillMaxSize()) {
        WxStill(
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            bottomSpace = if (edge != null) WxEdgeButtonHeight + 4.dp else 26.dp,
            bottom = {
                if (waiting) WxEdgeWait(tone.strong)
                if (edge != null) WxEdgeButton(edge.text, edge.onClick, Modifier.align(Alignment.BottomCenter), style = edge.style)
            },
        ) {
            if (!isSmallScreen() && LocalDensity.current.fontScale < 1.3f) {
                WxBadge(icon, tone, size = 34.dp)
                Spacer(Modifier.height(6.dp))
            }
            Text(title, style = WxType.Title, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(3.dp))
            Text(line, style = WxType.Body, color = c.textSecondary, textAlign = TextAlign.Center)
            extra()
        }
    }
}
