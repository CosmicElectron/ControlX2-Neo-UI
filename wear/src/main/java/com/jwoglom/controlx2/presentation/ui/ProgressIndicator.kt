package com.jwoglom.controlx2.presentation.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jwoglom.controlx2.presentation.design.WxLoading

/** Something is on its way and there is nothing to do but wait: [text] says what. A light runs round the edge of the screen. */
@Composable
fun IndeterminateProgressIndicator(
    text: String = "",
    modifier: Modifier = Modifier,
) {
    WxLoading(text, modifier)
}
