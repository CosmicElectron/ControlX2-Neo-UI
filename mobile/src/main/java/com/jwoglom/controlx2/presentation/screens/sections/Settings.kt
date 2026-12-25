package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.screens.setup.AppOptions
import com.jwoglom.controlx2.presentation.screens.setup.GlucoseUnitOption
import com.jwoglom.controlx2.presentation.screens.setup.InsulinDeliveryOptions
import com.jwoglom.controlx2.presentation.screens.setup.PumpLinkOptions
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.AboutGroup
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.ConnectionsGroup
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.LookGroup
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.PumpGroup
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message

/**
 * The Settings tab. The frame draws its title. Groups, in the order a person looks for things: the pump, what the app
 * may do to it, how glucose is shown, how the app talks to the pump, what it says by itself, how it looks, where it sends data, and about.
 */
@Composable
fun Settings(
    innerPadding: PaddingValues = PaddingValues(),
    @Suppress("UNUSED_PARAMETER") navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    navigateToDebugOptions: () -> Unit = {},
    navigateToNightscoutSettings: () -> Unit = {},
    navigateToXdripSettings: () -> Unit = {},
    navigateToNightAlerts: () -> Unit = {},
) {
    LazyColumn(
        contentPadding = PaddingValues(
            start = CxSpace.Screen,
            end = CxSpace.Screen,
            top = innerPadding.calculateTopPadding() + 2.dp,
            bottom = innerPadding.calculateBottomPadding() + 24.dp,
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            CxSectionTitle("Pump", place = CxTitlePlace.FIRST)
            PumpGroup(sendMessage, sendPumpCommands)
        }
        item {
            CxSectionTitle("Insulin delivery")
            InsulinDeliveryOptions(sendMessage)
        }
        item {
            CxSectionTitle("Glucose")
            GlucoseUnitOption(sendMessage)
        }
        item {
            CxSectionTitle("History and pump link")
            PumpLinkOptions(sendMessage, withRestart = true)
        }
        item {
            CxSectionTitle("Notifications and updates")
            NightAlertsRow(navigateToNightAlerts)
            Spacer(Modifier.height(CxSpace.Cards))
            AppOptions(sendMessage)
        }
        item {
            CxSectionTitle("Appearance")
            LookGroup()
        }
        item {
            CxSectionTitle("Connections")
            ConnectionsGroup(navigateToNightscoutSettings, navigateToXdripSettings)
        }
        item {
            CxSectionTitle("About")
            AboutGroup(navigateToDebugOptions)
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun SettingsDefaultPreview() = com.jwoglom.controlx2.presentation.screens.CxPreview {
    com.jwoglom.controlx2.presentation.screens.setUpPreviewState(com.jwoglom.controlx2.LocalDataStore.current)
    Settings(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> })
}
