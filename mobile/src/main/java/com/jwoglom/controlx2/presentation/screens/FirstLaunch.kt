package com.jwoglom.controlx2.presentation.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.isLowAndWide
import com.jwoglom.controlx2.presentation.design.softEdges
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.screens.setup.UPDATE_CHECK_TEXT
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.util.AppVersionInfo
import kotlin.system.exitProcess
import com.jwoglom.controlx2.shared.R as SharedR

/** The first page ever: what this app is, and what the user takes on with it. Nothing starts before the yes. */
@Composable
fun FirstLaunch(
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val version = AppVersionInfo(context)
    val scroll = rememberScrollState()

    val name: @Composable () -> Unit = {
        // The lowest windows have only room for the words and the two answers.
        if (LocalConfiguration.current.screenHeightDp >= 380) {
            AppIcon()
            Spacer(Modifier.height(10.dp))
        }
        Text("ControlX2", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(2.dp))
        Text(
            "Your Tandem pump, on phone and watch",
            style = MaterialTheme.typography.bodyLarge,
            color = Cx.colors.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
    val terms: @Composable () -> Unit = {
        CxCard {
            Text("Read this before you start", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Warning(
                    CxIcons.Drop, "It can change your insulin",
                    "This app is for experimental use only. It can change the insulin your pump is giving you.",
                )
                Warning(
                    Icons.Rounded.Science, "It is not from Tandem",
                    "It is not affiliated with or supported by Tandem, Dexcom or any other manufacturer. It has not been " +
                        "officially approved for use and is provided as a research tool only.",
                )
                Warning(
                    Icons.Rounded.Gavel, "You use it at your own risk",
                    "There is no warranty, implied or expressed. You take on all risk for any malfunction, any bug and any " +
                        "insulin delivery action.",
                )
            }
        }
        Text(
            // Said here because the first check happens during the pairing, before its switch is on screen.
            "While it runs, the app looks for updates of itself. $UPDATE_CHECK_TEXT You can turn that off after the pairing.\n" +
                "Version ${version.version}, with PumpX2 ${version.pumpX2}",
            style = MaterialTheme.typography.bodySmall,
            color = Cx.colors.textMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        )
    }
    val answers: @Composable () -> Unit = {
        CxButton(
            "I understand, continue",
            onClick = {
                navController?.navigate(Screen.PumpSetup.route)
                Prefs(context).setTosAccepted(true)
                Prefs(context).setServiceEnabled(true)
                Prefs(context).setPumpFinderServiceEnabled(true)
                sendMessage(MessagePaths.TO_SERVER_START_PUMP_FINDER, "".toByteArray())
            },
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton(
            "Leave",
            onClick = {
                Prefs(context).setTosAccepted(false)
                exitProcess(0)
            },
            style = CxButtonStyle.TEXT,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    val page = Modifier.fillMaxSize().background(Cx.colors.background).safeDrawingPadding()
    // On its side what there is to read stands beside the name and the two answers.
    if (isLowAndWide()) Row(page.padding(horizontal = CxSpace.Screen), horizontalArrangement = Arrangement.spacedBy(CxSpace.Screen)) {
        Column(Modifier.weight(0.42f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { name() }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { answers() }
        }
        Column(Modifier.weight(0.58f).softEdges(scroll).verticalScroll(scroll).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { terms() }
    } else Column(page) {
        Column(
            Modifier.weight(1f).softEdges(scroll).verticalScroll(scroll).padding(horizontal = CxSpace.Screen),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            name()
            Spacer(Modifier.height(16.dp))
            terms()
        }
        Column(
            Modifier.fillMaxWidth().padding(start = CxSpace.Screen, end = CxSpace.Screen, top = 10.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { answers() }
    }
}

/** The launcher icon, put together as Android does it: two layers of which only the middle two thirds show. */
@Composable
private fun AppIcon() {
    val size = 76.dp
    Box(Modifier.size(size).clip(RoundedCornerShape(21.dp)), contentAlignment = Alignment.Center) {
        Image(painterResource(SharedR.drawable.ic_controlx2_background), null, Modifier.requiredSize(size * 1.5f))
        Image(painterResource(SharedR.drawable.ic_controlx2_foreground), null, Modifier.requiredSize(size * 1.5f))
    }
}

@Composable
private fun Warning(icon: ImageVector, title: String, text: String) {
    Row {
        CxIconTile(icon, tone = CxTone.WARNING)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
        }
    }
}

@Preview
@Composable
internal fun FirstLaunchDefaultPreview() = CxPreview {
    FirstLaunch(sendMessage = { _, _ -> })
}
