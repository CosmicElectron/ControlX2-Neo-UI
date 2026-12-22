@file:OptIn(ExperimentalMaterialApi::class, ExperimentalMaterialApi::class)

package com.jwoglom.controlx2.presentation

import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchRequest
import com.jwoglom.controlx2.presentation.screens.AppSetup
import com.jwoglom.controlx2.presentation.screens.FirstLaunch
import com.jwoglom.controlx2.presentation.screens.Landing
import com.jwoglom.controlx2.presentation.screens.PumpSetup
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusApprovalHost
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.jwoglom.controlx2.shared.util.SendType

@Composable
fun MobileApp(
    navController: NavHostController = rememberNavController(),
    startDestination: String = Screen.FirstLaunch.route,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    sheetLaunchRequest: SheetLaunchRequest? = null,
    onSheetLaunchHandled: (Long) -> Unit = {},
) {
    ControlX2Theme {
        NavHost(
            navController = navController,
            startDestination = startDestination,
        ) {
            composable(Screen.FirstLaunch.route) {
                FirstLaunch(
                    navController = navController,
                    sendMessage = sendMessage,
                )
            }

            composable(Screen.PumpSetup.route) {
                PumpSetup(
                    navController = navController,
                    sendMessage = sendMessage,
                )
            }

            composable(Screen.AppSetup.route) {
                AppSetup(
                    navController = navController,
                    sendMessage = sendMessage,
                )
            }

            composable(Screen.Landing.route) {
                Landing(
                    navController = navController,
                    sendMessage = sendMessage,
                    sendPumpCommands = sendPumpCommands,
                    historyLogViewModel = historyLogViewModel,
                    sheetLaunchRequest = sheetLaunchRequest,
                    onSheetLaunchHandled = onSheetLaunchHandled,
                )
            }
        }

        // A bolus from the watch can ask for approval on any page.
        BolusApprovalHost()
    }
}

@Preview(showBackground = true)
@Composable
fun DefaultPreview() {
    MobileApp(
        startDestination = Screen.FirstLaunch.route,
        sendMessage = {_, _ -> },
        sendPumpCommands = {_, _ -> },
        onSheetLaunchHandled = {},
    )
}
