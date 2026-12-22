package com.jwoglom.controlx2.presentation.ui.setup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.runtime.Composable
import com.jwoglom.controlx2.presentation.design.WxTone

/**
 * A pump on older software asks for a 16-character code, which cannot be typed on a watch. The way out is to let the phone
 * hold the pump: [onUsePhone] leads to the page that hands the pump back.
 */
@Composable
fun PairingUnsupportedOnWatchScreen(onUsePhone: () -> Unit) {
    SetupNote(
        Icons.Rounded.Block, WxTone.WARNING, UnsupportedText.TITLE, UnsupportedText.LINE,
        edge = NoteEdge(UnsupportedText.HAND_BACK, onUsePhone),
    )
}
