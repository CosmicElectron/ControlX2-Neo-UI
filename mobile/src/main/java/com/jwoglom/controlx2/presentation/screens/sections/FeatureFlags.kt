package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.SettingsText
import com.jwoglom.controlx2.shared.FeatureFlag

/** Experimental switches. Each one says what it does before it is switched on. */
@Composable
fun FeatureFlags(
    innerPadding: PaddingValues = PaddingValues(),
    @Suppress("UNUSED_PARAMETER") navController: NavHostController? = null,
    navigateBack: () -> Unit,
) {
    val context = LocalContext.current
    CxPage(title = "Feature flags", onBack = navigateBack, innerPadding = innerPadding, showsLink = false) {
        item { CxBanner("Unfinished features", text = SettingsText.FLAGS_NOTE, tone = CxTone.WARNING) }
        item {
            CxRowCard {
                FeatureFlag.values().forEachIndexed { i, flag ->
                    if (i > 0) CxDivider(inset = CxRowTextInset)
                    var on by remember { mutableStateOf(FeatureFlag.enabled(context, flag)) }
                    CxSwitchRow(
                        title = SettingsText.flagTitle(flag),
                        subtitle = SettingsText.flagLine(flag),
                        checked = on,
                        icon = Icons.Rounded.Devices,
                        tone = CxTone.WARNING,
                        onCheckedChange = {
                            on = it
                            FeatureFlag.set(context, flag, it)
                        },
                    )
                }
            }
        }
    }
}
