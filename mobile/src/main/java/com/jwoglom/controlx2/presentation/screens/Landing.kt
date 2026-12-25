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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxNoticeHost
import com.jwoglom.controlx2.presentation.design.isLowAndWide
import com.jwoglom.controlx2.presentation.design.isVeryLow
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchRequest
import com.jwoglom.controlx2.presentation.navigation.SheetLaunchTarget
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.pump.SettingChecks
import com.jwoglom.controlx2.presentation.screens.sections.Actions
import com.jwoglom.controlx2.presentation.screens.sections.CGMActions
import com.jwoglom.controlx2.presentation.screens.sections.CartridgeActions
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.Dashboard
import com.jwoglom.controlx2.presentation.screens.sections.Debug
import com.jwoglom.controlx2.presentation.screens.sections.FeatureFlags
import com.jwoglom.controlx2.presentation.screens.sections.NightscoutSettings
import com.jwoglom.controlx2.presentation.screens.sections.NightAlertsSettings
import com.jwoglom.controlx2.presentation.screens.sections.Notifications
import com.jwoglom.controlx2.presentation.screens.sections.ProfileActions
import com.jwoglom.controlx2.presentation.screens.sections.QuickBolusSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.SafetyLimitsActions
import com.jwoglom.controlx2.presentation.screens.sections.Settings
import com.jwoglom.controlx2.presentation.screens.sections.SoundSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.TempRateWindow
import com.jwoglom.controlx2.presentation.screens.sections.XdripSettings
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartPreviewData
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusMiniBar
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusScreen
import com.jwoglom.controlx2.presentation.screens.sections.components.home.glucoseGlow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.pumpAlerts
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.presentation.screens.sections.resetTempRateDataStoreState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import timber.log.Timber

/**
 * The app after setup: four tabs, their pages, and the two things that open on top of everything, a bolus and a temp
 * rate. Both open full screen and close only on purpose, so a stray swipe can never leave half a bolus behind.
 */
@Composable
fun Landing(
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    sectionState: LandingSection = LandingSection.DASHBOARD,
    _bottomScaffoldState: BottomScaffoldState = BottomScaffoldState.NONE,
    historyLogViewModel: HistoryLogViewModel? = null,
    sheetLaunchRequest: SheetLaunchRequest? = null,
    onSheetLaunchHandled: (Long) -> Unit = {},
    chartPreview: ChartPreviewData? = null,
    bolus: BolusSession = PhoneBolus.session,
) {
    val ds = LocalDataStore.current
    val pumpConnected = ds.pumpConnected.observeAsState()
    val notificationBundle = ds.notificationBundle.observeAsState()

    // Local state owns user-driven tab changes, but must reset when parent route changes.
    var selectedItem by remember(sectionState) { mutableStateOf(sectionState) }
    // Local state owns in-screen sheet toggles, while parent can still force a new initial sheet.
    var sheet by remember(_bottomScaffoldState) { mutableStateOf(_bottomScaffoldState) }
    var tempRatePrefill by remember { mutableStateOf<TempRateInputPrefill?>(null) }

    LaunchedEffect(sheet) {
        Timber.i("Landing: sheet=%s", sheet)
        if (sheet != BottomScaffoldState.TEMP_RATE_WINDOW) {
            resetTempRateDataStoreState(ds)
        }
    }

    LaunchedEffect(pumpConnected.value) {
        if (pumpConnected.value == true && bolus === PhoneBolus.session) PhoneBolus.lookForRunning()
    }

    LaunchedEffect(sheetLaunchRequest?.requestId) {
        val request = sheetLaunchRequest ?: return@LaunchedEffect
        Timber.i("Landing: handling sheet launch request id=%s target=%s", request.requestId, request.target)
        when (val target = request.target) {
            is SheetLaunchTarget.Bolus -> {
                selectedItem = LandingSection.DASHBOARD
                bolus.open(target.prefill?.let { BolusInput(it.unitsRawValue ?: "", it.carbsRawValue ?: "", it.glucoseRawValue ?: "") })
                tempRatePrefill = null
                sheet = BottomScaffoldState.BOLUS_WINDOW
            }
            is SheetLaunchTarget.TempRate -> {
                selectedItem = LandingSection.ACTIONS
                tempRatePrefill = target.prefill
                bolus.close()
                sheet = BottomScaffoldState.TEMP_RATE_WINDOW
            }
        }
        onSheetLaunchHandled(request.requestId)
    }

    fun openBolus() {
        bolus.open()
        sheet = BottomScaffoldState.BOLUS_WINDOW
    }

    // Back goes up one level, and from another tab to the home page, before it leaves the app.
    BackHandler(enabled = sheet == BottomScaffoldState.NONE && selectedItem != LandingSection.DASHBOARD) {
        selectedItem = selectedItem.parent
    }

    val glow = if (selectedItem == LandingSection.DASHBOARD) glucoseGlow(rememberGlucoseNow(), pumpConnected.value == true) else null
    val glowStrength = if (Cx.colors.isDark) 0.17f else 0.13f

    // On its side a phone has no height for a bar of tabs, so they stand one above the other at the edge.
    val isLow = isLowAndWide()
    val tabs: @Composable (Boolean) -> Unit = { upright ->
        // Five names side by side have no room for larger letters than this. They would be cut off.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(if (isVeryLow()) 1.2f else 1.5f))) {
            val alertCount = pumpAlerts(notificationBundle.value).size
            if (upright) LandingRail(selectedItem, alertCount, onSelect = { selectedItem = it }, onBolus = { openBolus() })
            else LandingBottomBar(selectedItem, alertCount, onSelect = { selectedItem = it }, onBolus = { openBolus() })
        }
    }

    Box(Modifier.fillMaxSize().background(Cx.colors.background)) {
        BesideTabs(isLow, tabs = { tabs(true) }) { Scaffold(
            // The home page takes a breath of colour from the glucose, so its state is felt before it is read.
            modifier = Modifier.drawBehind { if (glow != null) drawGlow(glow, glowStrength, GLOW_HEIGHT.toPx()) },
            containerColor = Color.Transparent,
            contentColor = Cx.colors.text,
            topBar = {
                val cover = Modifier.coversWhatScrollsUnderIt(Cx.colors.background, glow, glowStrength)
                when {
                    selectedItem == LandingSection.DASHBOARD -> Box(cover) {
                        PumpHeader(onRefresh = {
                            // The old figures stay up until the pump has answered.
                            sendPumpCommands(SendType.BUST_CACHE, dashboardCommands)
                        })
                    }
                    selectedItem.showInNav -> Box(cover) { TabHeader(selectedItem.label) }
                    // Pages inside a tab bring their own title line with a way back.
                    else -> {}
                }
            },
            bottomBar = {
                Column {
                    // A bolus that goes on after its page was closed stays in sight, and in reach, on every tab.
                    BolusMiniBar(bolus, visible = sheet != BottomScaffoldState.BOLUS_WINDOW, isLowest = isLow, onOpen = { openBolus() })
                    if (!isLow) tabs(false)
                }
            },
        ) { innerPadding ->
            // Beside the camera, and beside the buttons of Android on some phones
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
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
                            openSettings = { selectedItem = LandingSection.SETTINGS },
                            openControlIq = { selectedItem = LandingSection.CONTROLIQ_SETTINGS_ACTIONS },
                            openNightAlerts = { selectedItem = LandingSection.NIGHT_ALERTS },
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
                            historyLogViewModel = historyLogViewModel,
                            moreChecks = SettingChecks.more,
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
                            },
                            navigateToNightAlerts = { selectedItem = LandingSection.NIGHT_ALERTS },
                        )
                    }
                    LandingSection.NIGHT_ALERTS -> {
                        NightAlertsSettings(
                            innerPadding = innerPadding,
                            sendMessage = sendMessage,
                            navigateBack = { selectedItem = LandingSection.SETTINGS },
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
        } }

        CxNoticeHost(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = if (isLow) 16.dp else 88.dp)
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
                BottomScaffoldState.BOLUS_WINDOW -> OnTop("Bolus") { BolusScreen(
                    session = bolus,
                    onClose = {
                        bolus.close()
                        sheet = BottomScaffoldState.NONE
                    },
                    openSettings = {
                        bolus.close()
                        sheet = BottomScaffoldState.NONE
                        selectedItem = LandingSection.SETTINGS
                    },
                    history = historyLogViewModel,
                ) }
                BottomScaffoldState.TEMP_RATE_WINDOW -> OnTop("Temp rate") { TempRateWindow(
                    sendPumpCommands = sendPumpCommands,
                    prefill = tempRatePrefill,
                    onPrefillConsumed = { tempRatePrefill = null },
                    closeWindow = {
                        sheet = BottomScaffoldState.NONE
                        resetTempRateDataStoreState(ds)
                    },
                ) }
            }
        }
    }
}

/** The pages, and at their start edge the tabs where they stand there. One layout for both, so that a page keeps what was typed when the phone is turned. */
@Composable
private fun BesideTabs(isBeside: Boolean, tabs: @Composable () -> Unit, pages: @Composable () -> Unit) = Layout(
    contents = listOf(
        { if (isBeside) tabs() },
        { Box(if (isBeside) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier) { pages() } },
    ),
    modifier = Modifier.fillMaxSize(),
) { (rail, rest), constraints ->
    val edge = rail.map { it.measure(constraints.copy(minWidth = 0)) }
    val used = edge.sumOf { it.width }
    val page = rest.map { it.measure(Constraints.fixed(constraints.maxWidth - used, constraints.maxHeight)) }
    layout(constraints.maxWidth, constraints.maxHeight) {
        page.forEach { it.placeRelative(used, 0) }
        edge.forEach { it.placeRelative(0, 0) }
    }
}

/**
 * A page that covers the tabs takes every touch, also on its empty places. Otherwise it would reach what lies below. The same
 * goes for TalkBack: with a [title] of its own the page hides what it covers.
 */
@Composable
private fun OnTop(title: String, content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().pointerInput(Unit) {}.semantics { paneTitle = title }) { content() }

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
    NIGHT_ALERTS("Settings", Icons.Rounded.Settings, false),
    FEATURE_FLAGS("Settings", Icons.Rounded.Settings, false),
    ;

    /** The page one level up. */
    val parent: LandingSection
        get() = when (this) {
            CGM_ACTIONS, CARTRIDGE_ACTIONS, PROFILE_ACTIONS, SOUND_SETTINGS_ACTIONS, QUICK_BOLUS_SETTINGS_ACTIONS,
            CONTROLIQ_SETTINGS_ACTIONS, SAFETY_LIMITS_ACTIONS -> ACTIONS
            DEBUG, NIGHTSCOUT_SETTINGS, XDRIP_SETTINGS, NIGHT_ALERTS -> SETTINGS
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

private val GLOW_HEIGHT = 330.dp

/** Ends at [height] below the top of the screen, however little of it is drawn. */
private fun DrawScope.drawGlow(color: Color, strength: Float, height: Float) = drawRect(
    Brush.verticalGradient(listOf(color.copy(alpha = strength), color.copy(alpha = 0f)), startY = 0f, endY = height),
    size = Size(size.width, minOf(height, size.height)),
)

/** For the bar at the top: looks like the page behind it, glow and all, and ends in a soft edge. */
private fun Modifier.coversWhatScrollsUnderIt(page: Color, glow: Color?, strength: Float) = drawBehind {
    val height = GLOW_HEIGHT.toPx()
    val edge = 8.dp.toPx()
    drawRect(page)
    if (glow != null) drawGlow(glow, strength, height)
    val last = glow?.copy(alpha = strength * (1 - size.height / height))?.compositeOver(page) ?: page
    drawRect(
        Brush.verticalGradient(listOf(last, last.copy(alpha = 0f)), startY = size.height, endY = size.height + edge),
        topLeft = Offset(0f, size.height), size = Size(size.width, edge),
    )
}
