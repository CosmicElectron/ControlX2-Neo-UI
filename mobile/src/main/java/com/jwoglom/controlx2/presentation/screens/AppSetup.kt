package com.jwoglom.controlx2.presentation.screens

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.components.ServiceDisabledMessage
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.screens.setup.AppOptions
import com.jwoglom.controlx2.presentation.screens.setup.GlucoseUnitOption
import com.jwoglom.controlx2.presentation.screens.setup.Headline
import com.jwoglom.controlx2.presentation.screens.setup.InsulinDeliveryOptions
import com.jwoglom.controlx2.presentation.screens.setup.PumpLinkOptions
import com.jwoglom.controlx2.shared.MessagePaths
import kotlinx.coroutines.launch

/** The last page of the setup: the app's own choices. The same groups are in the Settings tab. */
@Composable
fun AppSetup(
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var unitMissing by remember { mutableStateOf(false) }

    // Opened from the running app, the setup is complete and stays so, whichever way the user leaves this page.
    val openedFromApp = remember { navController?.previousBackStackEntry?.destination?.route == Screen.Landing.route }
    LaunchedEffect(openedFromApp) {
        if (openedFromApp) Prefs(context).setAppSetupComplete(true)
    }

    CxPage(
        title = "Set up the app",
        onBack = {
            if (navController?.popBackStack() == false) navController.navigate(Screen.PumpSetup.route)
        },
        innerPadding = WindowInsets.navigationBars.asPaddingValues(),
        listState = list,
        bottomBar = {
            CxButton(
                "Done",
                onClick = {
                    if (Prefs(context).glucoseUnit() == null) {
                        // Without a choice the app would silently read every number as mg/dL.
                        unitMissing = true
                        scope.launch { list.animateScrollToItem(0) }
                    } else {
                        Prefs(context).setAppSetupComplete(true)
                        sendMessage(MessagePaths.TO_SERVER_REFRESH_HISTORY_LOG_SYNC, "".toByteArray())
                        // Do not restart the app at the end of the setup. A restart here can race the pump's first
                        // connection and leave CommService in a loop without a pump.
                        sendMessage(MessagePaths.TO_SERVER_REQUEST_SERVICE_STATUS, "".toByteArray())
                        navController?.navigate(Screen.Landing.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        item("head") {
            Headline("A few choices", "They are saved as you make them. You can change them later in Settings.")
        }
        if (!Prefs(context).serviceEnabled()) item("service") { ServiceDisabledMessage(sendMessage = sendMessage) }
        item("unit") { GlucoseUnitOption(sendMessage, askNow = unitMissing) }
        item("delivery-title") { CxSectionTitle("Insulin from the phone and watch", place = CxTitlePlace.OWN_ITEM) }
        item("delivery") { InsulinDeliveryOptions(sendMessage) }
        item("link-title") { CxSectionTitle("Pump link", place = CxTitlePlace.OWN_ITEM) }
        item("link") { PumpLinkOptions(sendMessage) }
        item("app-title") { CxSectionTitle("Notifications and updates", place = CxTitlePlace.OWN_ITEM) }
        item("app") { AppOptions(sendMessage) }
    }
}

@Preview
@Composable
internal fun AppSetupDefaultPreview() = CxPreview {
    AppSetup(sendMessage = { _, _ -> })
}
