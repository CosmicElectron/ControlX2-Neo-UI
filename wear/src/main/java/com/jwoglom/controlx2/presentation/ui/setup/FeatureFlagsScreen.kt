package com.jwoglom.controlx2.presentation.ui.setup

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Science
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxSwitchRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.FeatureFlag

/**
 * Switches for what is not finished. Each device keeps its own: flipping one here does not touch the phone, by design.
 * Every flag says what it does before it is switched on.
 */
@Composable
fun FeatureFlagsScreen() {
    val context = LocalContext.current
    WxList(title = "Feature flags") {
        item { WxRow(FlagText.UNFINISHED, icon = Icons.Rounded.Science, note = FlagText.NOTE, tone = WxTone.WARNING) }
        FeatureFlag.values().forEach { flag ->
            item(key = flag.slug) {
                var on by remember { mutableStateOf(FeatureFlag.enabled(context, flag)) }
                WxSwitchRow(
                    FlagText.title(flag), on,
                    { on = it; FeatureFlag.set(context, flag, it) },
                    icon = Icons.Rounded.Devices, note = FlagText.line(flag),
                )
            }
        }
    }
}
