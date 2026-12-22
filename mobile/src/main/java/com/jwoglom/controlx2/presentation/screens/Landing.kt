package com.jwoglom.controlx2.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxNoticeHost
import com.jwoglom.controlx2.presentation.navigation.BolusInputPrefill
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchRequest
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchTarget
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.screens.sections.Actions
import com.jwoglom.controlx2.presentation.screens.sections.BolusWindow
import com.jwoglom.controlx2.presentation.screens.sections.CGMActions
import com.jwoglom.controlx2.presentation.screens.sections.CartridgeActions
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.Dashboard
import com.jwoglom.controlx2.presentation.screens.sections.Debug
import com.jwoglom.controlx2.presentation.screens.sections.FeatureFlags
import com.jwoglom.controlx2.presentation.screens.sections.NightscoutSettings
import com.jwoglom.controlx2.presentation.screens.sections.Notifications
import com.jwoglom.controlx2.presentation.screens.sections.ProfileActions
import com.jwoglom.controlx2.presentation.screens.sections.QuickBolusSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.SafetyLimitsActions
import com.jwoglom.controlx2.presentation.screens.sections.Settings
import com.jwoglom.controlx2.presentation.screens.sections.SoundSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.TempRateWindow
import com.jwoglom.controlx2.presentation.screens.sections.XdripSettings
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartPreviewData
import com.jwoglom.controlx2.presentation.screens.sections.components.home.glucoseGlow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.presentation.screens.sections.resetBolusDataStoreState
import com.jwoglom.controlx2.presentation.screens.sections.resetTempRateDataStoreState
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import timber.log.Timber
import java.time.Instant

/**
 * The app after setup: four tabs, their pages, and the two things that open on top of everything, a bolus and a temp
 * rate. Both open full screen and close only on purpose, so a stray swipe can never leave half a bolus behind.
 */
@Composable
fun Landing(
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    sendServiceBolusRequest: (Int, BolusParameters, BolusCalcUnits, BolusCalcDataSnapshotResponse, TimeSinceResetResponse) -> Unit,
    sendServiceBolusCancel: () -> Unit,
    sectionState: LandingSection = LandingSection.DASHBOARD,
    _bottomScaffoldState: BottomScaffoldState = BottomScaffoldState.NONE,
    historyLogViewModel: HistoryLogViewModel? = null,
    sheetLaunchRequest: SheetLaunchRequest? = null,
    onSheetLaunchHandled: (Long) -> Unit = {},
    chartPreview: ChartPreviewData? = null,
) {
    val ds = LocalDataStore.current
    val pumpConnected = ds.pumpConnected.observeAsState()
    val notificationBundle = ds.notificationBundle.observeAsState()

    // Local state owns user-driven tab changes, but must reset when parent route changes.
    var selectedItem by remember(sectionState) { mutableStateOf(sectionState) }
    // Local state owns in-screen sheet toggles, while parent can still force a new initial sheet.
    var sheet by remember(_bottomScaffoldState) { mutableStateOf(_bottomScaffoldState) }
    var bolusPrefill by remember { mutableStateOf<BolusInputPrefill?>(null) }
    var tempRatePrefill by remember { mutableStateOf<TempRateInputPrefill?>(null) }

    LaunchedEffect(sheet) {
        Timber.i("Landing: sheet=%s", sheet)
        if (sheet != BottomScaffoldState.BOLUS_WINDOW) {
            resetBolusDataStoreState(ds)
        }
        if (sheet != BottomScaffoldState.TEMP_RATE_WINDOW) {
            resetTempRateDataStoreState(ds)
        }
    }

    LaunchedEffect(sheetLaunchRequest?.requestId) {
        val request = sheetLaunchRequest ?: return@LaunchedEffect
        Timber.i("Landing: handling sheet launch request id=%s target=%s", request.requestId, request.target)
        when (val target = request.target) {
            is SheetLaunchTarget.Bolus -> {
                selectedItem = LandingSection.DASHBOARD
                bolusPrefill = target.prefill
                tempRatePrefill = null
                sheet = BottomScaffoldState.BOLUS_WINDOW
            }
            is SheetLaunchTarget.TempRate -> {
                selectedItem = LandingSection.ACTIONS
                tempRatePrefill = target.prefill
                bolusPrefill = null
                sheet = BottomScaffoldState.TEMP_RATE_WINDOW
            }
        }
        onSheetLaunchHandled(request.requestId)
    }

    // Back goes up one level, and from another tab to the home page, before it leaves the app.
    BackHandler(enabled = sheet == BottomScaffoldState.NONE && selectedItem != LandingSection.DASHBOARD) {
        selectedItem = selectedItem.parent
    }

    val glow = if (selectedItem == LandingSection.DASHBOARD) glucoseGlow(rememberGlucoseNow(), pumpConnected.value == true) else null
    val glowStrength = if (Cx.colors.isDark) 0.17f else 0.13f

    Box(Modifier.fillMaxSize().background(Cx.colors.background)) {
        Scaffold(
            modifier = Modifier.drawBehind {
                // The home page takes a breath of colour from the glucose, so its state is felt before it is read.
                if (glow != null) {
                    val height = 330.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(glow.copy(alpha = glowStrength), glow.copy(alpha = 0f)), startY = 0f, endY = height),
                        size = Size(size.width, height),
                    )
                }
            },
            containerColor = Color.Transparent,
            contentColor = Cx.colors.text,
            topBar = {
                when {
                    selectedItem == LandingSection.DASHBOARD -> PumpHeader(onRefresh = {
                        // The old figures stay up until the pump has answered.
                        sendPumpCommands(SendType.BUST_CACHE, dashboardCommands)
                    })
                    selectedItem.showInNav -> TabHeader(selectedItem.label)
                    // Pages inside a tab bring their own title line with a way back.
                    else -> {}
                }
            },
            bottomBar = {
                LandingBottomBar(
                    selected = selectedItem,
                    alertCount = notificationBundle.value?.get()?.count() ?: 0,
                    onSelect = { selectedItem = it },
                    onBolus = {
                        bolusPrefill = null
                        sheet = BottomScaffoldState.BOLUS_WINDOW
                    },
                )
            },
        ) { innerPadding ->
            Box(Modifier.fillMaxSize()) {
                when (selectedItem) {
                    LandingSection.DASHBOARD -> {
                        Dashboard(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                            openAlerts = { selectedItem = LandingSection.NOTIFICATIONS },
                            openPump = { selectedItem = LandingSection.ACTIONS },
                            chartPreview = chartPreview,
                        )
                    }

                    LandingSection.NOTIFICATIONS -> {
                        Notifications(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                        )
                    }

                    LandingSection.ACTIONS -> {
                        Actions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                            openTempRateWindow = {
                                tempRatePrefill = null
                                sheet = BottomScaffoldState.TEMP_RATE_WINDOW
                            },
                            navigateToSection = { section -> selectedItem = section }
                        )
                    }

                    LandingSection.CGM_ACTIONS -> {
                        CGMActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }

                    LandingSection.CARTRIDGE_ACTIONS -> {
                        CartridgeActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }

                    LandingSection.PROFILE_ACTIONS -> {
                        ProfileActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }
                    LandingSection.SOUND_SETTINGS_ACTIONS -> {
                        SoundSettingsActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }
                    LandingSection.QUICK_BOLUS_SETTINGS_ACTIONS -> {
                        QuickBolusSettingsActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }
                    LandingSection.CONTROLIQ_SETTINGS_ACTIONS -> {
                        ControlIQSettingsActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }
                    LandingSection.SAFETY_LIMITS_ACTIONS -> {
                        SafetyLimitsActions(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            navigateBack = {
                                selectedItem = LandingSection.ACTIONS
                            },
                        )
                    }
                    LandingSection.DEBUG -> {
                        Debug(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            historyLogViewModel = historyLogViewModel,
                            navigateToFeatureFlags = {
                                selectedItem = LandingSection.FEATURE_FLAGS
                            },
                            navigateBack = { selectedItem = LandingSection.SETTINGS },
                        )
                    }
                    LandingSection.FEATURE_FLAGS -> {
                        FeatureFlags(
                            innerPadding = innerPadding,
                            navController = navController,
                            navigateBack = {
                                selectedItem = LandingSection.DEBUG
                            },
                        )
                    }
                    LandingSection.SETTINGS -> {
                        Settings(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            sendPumpCommands = sendPumpCommands,
                            navigateToDebugOptions = {
                                selectedItem = LandingSection.DEBUG
                            },
                            navigateToNightscoutSettings = {
                                selectedItem = LandingSection.NIGHTSCOUT_SETTINGS
                            },
                            navigateToXdripSettings = {
                                selectedItem = LandingSection.XDRIP_SETTINGS
                            }
                        )
                    }
                    LandingSection.NIGHTSCOUT_SETTINGS -> {
                        NightscoutSettings(
                            innerPadding = innerPadding,
                            navController = navController,
                            pumpSid = ds.pumpSid.observeAsState().value ?: 0,
                            navigateBack = { selectedItem = LandingSection.SETTINGS }
                        )
                    }
                    LandingSection.XDRIP_SETTINGS -> {
                        XdripSettings(
                            innerPadding = innerPadding,
                            navController = navController,
                            sendMessage = sendMessage,
                            navigateBack = { selectedItem = LandingSection.SETTINGS }
                        )
                    }
                }
            }
        }

        CxNoticeHost(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 88.dp)
        )

        AnimatedContent(
            targetState = sheet,
            transitionSpec = {
                (slideInVertically(tween(260)) { it / 6 } + fadeIn(tween(200))) togetherWith
                    (slideOutVertically(tween(200)) { it / 6 } + fadeOut(tween(160)))
            },
            label = "sheet",
        ) { shown ->
            when (shown) {
                BottomScaffoldState.NONE -> {}
                BottomScaffoldState.BOLUS_WINDOW -> BolusWindow(
                    sendPumpCommands = sendPumpCommands,
                    sendServiceBolusRequest = sendServiceBolusRequest,
                    sendServiceBolusCancel = sendServiceBolusCancel,
                    prefill = bolusPrefill,
                    onPrefillConsumed = { bolusPrefill = null },
                    closeWindow = {
                        resetBolusDataStoreState(ds)
                        sheet = BottomScaffoldState.NONE
                    },
                )
                BottomScaffoldState.TEMP_RATE_WINDOW -> TempRateWindow(
                    sendPumpCommands = sendPumpCommands,
                    prefill = tempRatePrefill,
                    onPrefillConsumed = { tempRatePrefill = null },
                    closeWindow = {
                        sheet = BottomScaffoldState.NONE
                        resetTempRateDataStoreState(ds)
                    },
                )
            }
        }
    }
}

/** The four tabs, and the pages inside them. */
enum class LandingSection(val label: String, val icon: ImageVector, val showInNav: Boolean) {
    DASHBOARD("Home", Icons.Rounded.Home, true),

    NOTIFICATIONS("Alerts", Icons.Rounded.Notifications, true),

    ACTIONS("Pump", CxIcons.Pump, true),
    CGM_ACTIONS("Pump", CxIcons.Pump, false),
    CARTRIDGE_ACTIONS("Pump", CxIcons.Pump, false),
    PROFILE_ACTIONS("Pump", CxIcons.Pump, false),
    SOUND_SETTINGS_ACTIONS("Pump", CxIcons.Pump, false),
    QUICK_BOLUS_SETTINGS_ACTIONS("Pump", CxIcons.Pump, false),
    CONTROLIQ_SETTINGS_ACTIONS("Pump", CxIcons.Pump, false),
    SAFETY_LIMITS_ACTIONS("Pump", CxIcons.Pump, false),

    SETTINGS("Settings", Icons.Rounded.Settings, true),
    DEBUG("Settings", Icons.Rounded.Settings, false),
    NIGHTSCOUT_SETTINGS("Settings", Icons.Rounded.Settings, false),
    XDRIP_SETTINGS("Settings", Icons.Rounded.Settings, false),
    FEATURE_FLAGS("Settings", Icons.Rounded.Settings, false),
    ;

    /** The page one level up. */
    val parent: LandingSection
        get() = when (this) {
            CGM_ACTIONS, CARTRIDGE_ACTIONS, PROFILE_ACTIONS, SOUND_SETTINGS_ACTIONS, QUICK_BOLUS_SETTINGS_ACTIONS,
            CONTROLIQ_SETTINGS_ACTIONS, SAFETY_LIMITS_ACTIONS -> ACTIONS
            DEBUG, NIGHTSCOUT_SETTINGS, XDRIP_SETTINGS -> SETTINGS
            FEATURE_FLAGS -> DEBUG
            DASHBOARD, NOTIFICATIONS, ACTIONS, SETTINGS -> DASHBOARD
        }

    /** The tab this page belongs to. */
    val tab: LandingSection
        get() = if (showInNav) this else parent.tab
}

enum class BottomScaffoldState {
    NONE,
    BOLUS_WINDOW,
    TEMP_RATE_WINDOW
}
