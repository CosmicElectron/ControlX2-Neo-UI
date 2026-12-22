package com.jwoglom.controlx2.presentation.ui.setup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType

/**
 * A pump on older software asks for a 16-character code, which cannot be typed on a watch. The way out is to let the phone
 * hold the pump: [onUsePhone] leads to the page that hands the pump back.
 */
@Composable
fun PairingUnsupportedOnWatchScreen(onUsePhone: () -> Unit) {
    val c = Wx.colors
    Box(Modifier.fillMaxSize()) {
        WxStill(
            bottomSpace = WxEdgeButtonHeight + 4.dp,
            bottom = { WxEdgeButton(UnsupportedText.HAND_BACK, onUsePhone, Modifier.align(Alignment.BottomCenter), style = WxButtonStyle.QUIET) },
        ) {
            WxBadge(Icons.Rounded.Block, WxTone.WARNING)
            Spacer(Modifier.height(8.dp))
            Text(UnsupportedText.TITLE, style = WxType.Title, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(3.dp))
            Text(UnsupportedText.LINE, style = WxType.Body, color = c.textSecondary, textAlign = TextAlign.Center)
        }
    }
}
