package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * A phone on its side: there is no height to stack things in, and more width than one column can use. So what is read or typed and the
 * buttons stand beside each other there. [CxPage] and [CxDialogCard] do that by themselves.
 *
 * It is one arrangement of the same parts. Nothing that was typed may go when the phone is turned, so a part that holds input must not be
 * taken out of the page and put in again: change where it is placed, not whether it is composed.
 */
@Composable
@ReadOnlyComposable
fun isLowAndWide(): Boolean = LocalConfiguration.current.let { it.screenHeightDp < 480 && it.screenWidthDp >= 560 }

/** A small phone on its side. What has to be seen at once (a dose, its button, a question) fits here only with letters that stop growing, see [LessTextWhile]. */
@Composable
@ReadOnlyComposable
fun isVeryLow(): Boolean = isLowAndWide() && LocalConfiguration.current.screenHeightDp < 380

/** Where there is no room for the largest letters. They come back with the room. */
@Composable
internal fun LessTextWhile(isTight: Boolean, content: @Composable () -> Unit) {
    val now = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides if (isTight) Density(now.density, now.fontScale.coerceAtMost(1.3f)) else now, content = content)
}

/** The keyboard is there. On a phone on its side it takes more than half of the height. */
@Composable
internal fun isKeyboardUp(): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val isUp by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return isUp
}
