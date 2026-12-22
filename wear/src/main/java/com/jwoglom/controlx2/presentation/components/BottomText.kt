package com.jwoglom.controlx2.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.AnchorType
import androidx.wear.compose.foundation.CurvedDirection
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.CurvedModifier
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.foundation.background
import androidx.wear.compose.foundation.padding
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.curvedText
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.ui.home.pumpError

/** What stands at the lower edge of a screen that has no other place for it, or null while all is well. */
internal fun edgeNotice(link: PumpLink, connectionStatus: String?): String? = when {
    link == PumpLink.NO_PHONE || link == PumpLink.OFF -> link.words
    // The whole error is on the home page. An arc has no room for it.
    pumpError(connectionStatus) != null -> "Pump error"
    !connectionStatus.isNullOrBlank() -> connectionStatus
    else -> null
}

/** The state of the pump link along the lower edge. Nothing at all while the pump is connected. */
@Composable
fun BottomText() {
    val status by LocalDataStore.current.connectionStatus.observeAsState()
    val text = edgeNotice(rememberPumpLink(), status) ?: return
    val style = WxType.Note.copy(fontSize = 13.sp, color = if (text == "Pump error") Wx.colors.danger else Wx.colors.glucoseHigh)
    if (LocalConfiguration.current.isScreenRound) {
        CurvedLayout(anchor = 90f, anchorType = AnchorType.Center, modifier = Modifier.fillMaxSize()) {
            curvedText(
                text,
                angularDirection = CurvedDirection.Angular.CounterClockwise,
                style = CurvedTextStyle(style),
                modifier = CurvedModifier.background(Wx.colors.background).padding(3.dp),
            )
        }
    } else {
        Box(Modifier.fillMaxSize().padding(bottom = 2.dp), contentAlignment = Alignment.BottomCenter) { Text(text, style = style) }
    }
}
