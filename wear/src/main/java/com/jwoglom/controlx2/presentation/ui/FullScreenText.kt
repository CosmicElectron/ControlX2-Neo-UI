package com.jwoglom.controlx2.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxType

/** A message on the whole screen. It scrolls when it is long. */
@Composable
fun FullScreenText(
    text: String = "",
    modifier: Modifier = Modifier,
) {
    WxStill(modifier, clock = false) {
        Text(text, style = WxType.Body, color = Wx.colors.text, textAlign = TextAlign.Center)
    }
}
