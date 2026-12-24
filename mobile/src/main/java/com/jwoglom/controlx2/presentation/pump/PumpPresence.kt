package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** Most drops of the link heal within this time, before anyone could read what is said about them. */
internal const val MOMENT_WITHOUT_PUMP_SECONDS = 15

/**
 * Whether the pump is in reach, or was a moment ago. For what would make the page jump if it came and went with every short drop of the link.
 * Not for numbers, nor for what sends something to the pump.
 */
@Composable
internal fun rememberIsThereOrWasJustNow(connected: Boolean): Boolean {
    var isThere by remember { mutableStateOf(connected) }
    LaunchedEffect(connected) {
        if (!connected) delay(MOMENT_WITHOUT_PUMP_SECONDS * 1000L)
        isThere = connected
    }
    return connected || isThere
}
